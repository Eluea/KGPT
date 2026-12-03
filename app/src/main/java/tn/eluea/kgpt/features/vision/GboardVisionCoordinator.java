/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.features.vision;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Rect;
import android.inputmethodservice.InputMethodService;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;

import tn.eluea.kgpt.R;
import tn.eluea.kgpt.features.vision.service.VisionService;
import tn.eluea.kgpt.text.parse.PatternType;
import tn.eluea.kgpt.text.parse.result.VisionParseResult;
import tn.eluea.kgpt.ui.IMSController;
import tn.eluea.kgpt.ui.UiInteractor;
import tn.eluea.kgpt.util.Logger;

/**
 * Coordinates Gboard Vision inside Google Keyboard's hooked IME process:
 *  - Tracks live InputMethodService.onComputeInsets top bounds for pixel-exact cropping
 *  - Closes Gboard for Full Screen (/vfull) or keeps Gboard open + crops StatusBar/IME (/vs)
 *  - Shows text placeholder ONLY after screenshot capture completes (never pollutes screenshot)
 *  - Commits text responses directly or injects+pins AI-generated images via GboardClipboardBridge
 */
public final class GboardVisionCoordinator {

    private static final String VISION_SERVICE_CLASS = "tn.eluea.kgpt.features.vision.service.VisionService";
    private static final long HIDE_IME_CAPTURE_DELAY_MS = 320L;
    private static final String GENERATING_PLACEHOLDER = "Generating…";

    private static GboardVisionCoordinator sInstance;

    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private volatile int mLastImeVisibleTopScreenY = -1;
    private volatile int mLastDisplayHeightPx = -1;

    private Messenger mServiceMessenger;
    private boolean mServiceBound = false;
    private final Object mBindLock = new Object();
    private PendingRequest mPendingBindRequest = null;

    private boolean mPlaceholderCommitted = false;

    private static final class PendingRequest {
        final String prompt;
        final int cropTopPx;
        final int cropBottomPx;
        final boolean isCropMode;

        PendingRequest(String prompt, int cropTopPx, int cropBottomPx, boolean isCropMode) {
            this.prompt = prompt;
            this.cropTopPx = cropTopPx;
            this.cropBottomPx = cropBottomPx;
            this.isCropMode = isCropMode;
        }
    }

    private final ServiceConnection mServiceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            PendingRequest pending;
            synchronized (mBindLock) {
                mServiceMessenger = new Messenger(service);
                mServiceBound = true;
                pending = mPendingBindRequest;
                mPendingBindRequest = null;
            }
            if (pending != null) {
                dispatchToVisionService(pending);
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            synchronized (mBindLock) {
                mServiceMessenger = null;
                mServiceBound = false;
            }
        }
    };

    private GboardVisionCoordinator() {
    }

    public static synchronized GboardVisionCoordinator getInstance() {
        if (sInstance == null) {
            sInstance = new GboardVisionCoordinator();
        }
        return sInstance;
    }

    /**
     * Called from MainHook InputMethodService.onComputeInsets(Insets) after-hook.
     */
    public void onComputeInsets(Object imsObj, Object insetsObj) {
        if (!(imsObj instanceof InputMethodService) || !(insetsObj instanceof InputMethodService.Insets)) {
            return;
        }
        InputMethodService ims = (InputMethodService) imsObj;
        if (!VisionConfig.GBOARD_PACKAGE.equals(ims.getPackageName())) {
            return;
        }
        InputMethodService.Insets insets = (InputMethodService.Insets) insetsObj;
        try {
            if (ims.getWindow() != null && ims.getWindow().getWindow() != null) {
                View decor = ims.getWindow().getWindow().getDecorView();
                int[] loc = new int[2];
                decor.getLocationOnScreen(loc);
                int topY = loc[1] + insets.visibleTopInsets;
                int displayH = getDisplayHeightPx(ims);
                if (topY > 0 && topY < displayH) {
                    mLastImeVisibleTopScreenY = topY;
                    mLastDisplayHeightPx = displayH;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public void onStartInput(InputMethodService ims) {
        if (ims == null || !VisionConfig.GBOARD_PACKAGE.equals(ims.getPackageName())) {
            return;
        }
        GboardClipboardBridge.flushPendingInjectionIfAny(ims);
    }

    public void handleParseResult(VisionParseResult result) {
        if (result == null) return;
        Context appCtx = UiInteractor.getInstance().getContext();
        if (appCtx == null || !VisionConfig.isFeatureReadyForTrigger(appCtx)) {
            showToastSafe(appCtx, R.string.vision_err_disabled);
            return;
        }

        if (result.type == PatternType.VisionGallery) {
            UiInteractor.getInstance().showVisionGalleryDialog();
            return;
        }

        IMSController imsController = UiInteractor.getInstance().getIMSController();
        InputMethodService ims = imsController != null ? imsController.getInputMethodService() : null;

        if (result.type == PatternType.VisionFull) {
            Logger.log("GboardVisionCoordinator: handling VisionFull");
            if (imsController != null) {
                imsController.hideKeyboard();
            }
            mMainHandler.postDelayed(() ->
                    sendVisionRequest(appCtx, result.prompt, 0, 0, false), HIDE_IME_CAPTURE_DELAY_MS);
        } else if (result.type == PatternType.VisionCrop) {
            Logger.log("GboardVisionCoordinator: handling VisionCrop (/vs)");
            int cropTopPx = measureTopStatusAndCutoutPx(ims, appCtx);
            int cropBottomPx = measureImeBottomHeightPx(ims, appCtx);
            sendVisionRequest(appCtx, result.prompt, cropTopPx, cropBottomPx, true);
        }
    }

    public void onGalleryImageSelectedFromDialog(String uriString) {
        if (uriString == null || uriString.isEmpty()) {
            return;
        }
        Context appCtx = UiInteractor.getInstance().getContext();
        if (appCtx == null || !VisionConfig.GBOARD_PACKAGE.equals(appCtx.getPackageName())) {
            return;
        }
        mMainHandler.post(() -> {
            if (GboardClipboardBridge.injectAndPinAiImage(appCtx, Uri.parse(uriString))) {
                showToastSafe(appCtx, R.string.vision_toast_pinned);
            }
        });
    }

    private void sendVisionRequest(
            Context appCtx, String prompt, int cropTopPx, int cropBottomPx, boolean isCropMode) {
        PendingRequest req = new PendingRequest(prompt, cropTopPx, cropBottomPx, isCropMode);
        synchronized (mBindLock) {
            if (mServiceBound && mServiceMessenger != null) {
                dispatchToVisionService(req);
                return;
            }
            mPendingBindRequest = req;
            Intent intent = new Intent();
            intent.setComponent(new ComponentName("tn.eluea.kgpt", VISION_SERVICE_CLASS));
            try {
                boolean bound = appCtx.getApplicationContext().bindService(
                        intent, mServiceConnection, Context.BIND_AUTO_CREATE);
                if (!bound) {
                    mPendingBindRequest = null;
                    showToastSafe(appCtx, R.string.vision_err_disabled);
                }
            } catch (Throwable t) {
                mPendingBindRequest = null;
                Logger.log("Failed to bind VisionService: " + t.getMessage());
                UiInteractor.getInstance().toastLong("Vision bind error: " + t.getMessage());
            }
        }
    }

    private void dispatchToVisionService(PendingRequest req) {
        Messenger service;
        synchronized (mBindLock) {
            service = mServiceMessenger;
        }
        if (service == null) return;

        Message msg = Message.obtain(null, VisionService.MSG_PROCESS_VISION);
        Bundle b = new Bundle();
        b.putString(VisionService.EXTRA_PROMPT, req.prompt);
        b.putInt(VisionService.EXTRA_CROP_TOP_PX, req.cropTopPx);
        b.putInt(VisionService.EXTRA_CROP_BOTTOM_PX, req.cropBottomPx);
        b.putBoolean(VisionService.EXTRA_IS_CROP_MODE, req.isCropMode);
        msg.setData(b);
        msg.replyTo = new Messenger(new ReplyHandler(Looper.getMainLooper()));
        try {
            service.send(msg);
        } catch (RemoteException e) {
            synchronized (mBindLock) {
                mServiceMessenger = null;
                mServiceBound = false;
            }
            Logger.log("VisionService remote send failed: " + e.getMessage());
        }
    }

    private final class ReplyHandler extends Handler {
        ReplyHandler(Looper looper) {
            super(looper);
        }

        @Override
        public void handleMessage(Message msg) {
            Bundle data = msg.getData();
            Context appCtx = UiInteractor.getInstance().getContext();
            IMSController imsController = UiInteractor.getInstance().getIMSController();

            switch (msg.what) {
                case VisionService.MSG_PROGRESS: {
                    int status = data.getInt(VisionService.EXTRA_STATUS, 0);
                    String predicted = data.getString(VisionService.EXTRA_PREDICTED_INTENT, "TEXT");
                    boolean isCropMode = data.getBoolean(VisionService.EXTRA_IS_CROP_MODE, true);
                    if (status == VisionService.STATUS_CAPTURING) {
                        clearPlaceholderIfAny(imsController);
                    } else if (status == VisionService.STATUS_CAPTURED) {
                        if (!isCropMode) {
                            reopenKeyboardOnSameField(imsController);
                        }
                        if ("TEXT".equals(predicted) && imsController != null) {
                            Runnable showPlaceholder = () -> {
                                imsController.flush();
                                imsController.stopNotifyInput();
                                imsController.commit(GENERATING_PLACEHOLDER);
                                imsController.startNotifyInput();
                                imsController.flush();
                                imsController.startInputLock();
                                mPlaceholderCommitted = true;
                            };
                            if (!isCropMode) {
                                mMainHandler.postDelayed(showPlaceholder, 140L);
                            } else {
                                showPlaceholder.run();
                            }
                        } else if ("IMAGE".equals(predicted)) {
                            showToastSafe(appCtx, R.string.vision_toast_generating_img);
                        }
                    } else if (status == VisionService.STATUS_GENERATING_IMAGE) {
                        clearPlaceholderIfAny(imsController);
                        showToastSafe(appCtx, R.string.vision_toast_generating_img);
                    }
                    break;
                }
                case VisionService.MSG_RESULT_TEXT: {
                    String text = data.getString(VisionService.EXTRA_TEXT, "");
                    clearPlaceholderIfAny(imsController);
                    reopenKeyboardOnSameField(imsController);
                    if (imsController != null && text != null && !text.isEmpty()) {
                        imsController.flush();
                        imsController.stopNotifyInput();
                        imsController.commit(text);
                        imsController.startNotifyInput();
                        imsController.flush();
                    } else if (appCtx != null && text != null && !text.isEmpty()) {
                        copyTextFallback(appCtx, text);
                    }
                    break;
                }
                case VisionService.MSG_RESULT_IMAGE: {
                    clearPlaceholderIfAny(imsController);
                    reopenKeyboardOnSameField(imsController);
                    String uriStr = data.getString(VisionService.EXTRA_IMAGE_URI, "");
                    String fallbackUriStr = data.getString(VisionService.EXTRA_FALLBACK_IMAGE_URI, "");
                    String mimeType = data.getString(VisionService.EXTRA_IMAGE_MIME, "image/png");
                    if (appCtx != null && uriStr != null && !uriStr.isEmpty()) {
                        Uri primaryUri = Uri.parse(uriStr);
                        Uri fallbackUri = (fallbackUriStr != null && !fallbackUriStr.isEmpty())
                                ? Uri.parse(fallbackUriStr) : null;
                        // Post slightly so Gboard's inputView is already attached/focused after requestShowSelf
                        mMainHandler.postDelayed(() -> {
                            if (GboardClipboardBridge.injectAndPinAiImage(appCtx, primaryUri, fallbackUri, mimeType)) {
                                showToastSafe(appCtx, R.string.vision_toast_pinned);
                            }
                        }, 180L);
                    }
                    break;
                }
                case VisionService.MSG_RESULT_ERROR: {
                    clearPlaceholderIfAny(imsController);
                    reopenKeyboardOnSameField(imsController);
                    String err = data.getString(VisionService.EXTRA_ERROR, "Vision error");
                    Logger.log("GboardVisionCoordinator error: " + err);
                    if (err.toLowerCase().contains("root") || err.toLowerCase().contains("su")) {
                        showToastSafe(appCtx, R.string.vision_err_root_denied);
                    } else {
                        UiInteractor.getInstance().toastLong(err);
                    }
                    break;
                }
            }
        }
    }

    private void reopenKeyboardOnSameField(IMSController imsController) {
        if (imsController == null) return;
        try {
            InputMethodService ims = imsController.getInputMethodService();
            if (ims != null && !ims.isInputViewShown()) {
                ims.requestShowSelf(0);
            }
        } catch (Throwable t) {
            Logger.log("reopenKeyboardOnSameField note: " + t.getMessage());
        }
    }

    private void clearPlaceholderIfAny(IMSController imsController) {
        if (mPlaceholderCommitted && imsController != null) {
            mPlaceholderCommitted = false;
            try {
                imsController.endInputLock();
                imsController.flush();
                imsController.stopNotifyInput();
                imsController.delete(GENERATING_PLACEHOLDER.length());
                imsController.startNotifyInput();
                imsController.flush();
            } catch (Throwable ignored) {
            }
        } else if (imsController != null) {
            try {
                imsController.endInputLock();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void copyTextFallback(Context ctx, String text) {
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("KGPT Vision", text));
                UiInteractor.getInstance().toastShort("Copied response to clipboard");
            }
        } catch (Throwable ignored) {
        }
    }

    private static void showToastSafe(Context ctx, int stringRes) {
        if (ctx == null) return;
        try {
            UiInteractor.getInstance().toastShort(ctx.getString(stringRes));
        } catch (Throwable ignored) {
        }
    }

    private static int measureTopStatusAndCutoutPx(InputMethodService ims, Context fallbackCtx) {
        Context ctx = ims != null ? ims : fallbackCtx;
        int statusHeight = 0;
        if (ctx != null) {
            int resId = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (resId > 0) {
                statusHeight = ctx.getResources().getDimensionPixelSize(resId);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
                    if (wm != null) {
                        WindowMetrics metrics = wm.getCurrentWindowMetrics();
                        int insetTop = metrics.getWindowInsets().getInsets(
                                WindowInsets.Type.statusBars() | WindowInsets.Type.displayCutout()).top;
                        if (insetTop > statusHeight) {
                            statusHeight = insetTop;
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return Math.max(0, statusHeight);
    }

    private int measureImeBottomHeightPx(InputMethodService ims, Context fallbackCtx) {
        int displayH = getDisplayHeightPx(ims != null ? ims : fallbackCtx);
        if (mLastImeVisibleTopScreenY > 0 && mLastImeVisibleTopScreenY < displayH) {
            int diff = displayH - mLastImeVisibleTopScreenY;
            if (diff > 100 && diff < (int) (displayH * 0.72f)) {
                return diff;
            }
        }
        if (ims != null) {
            try {
                if (ims.getWindow() != null && ims.getWindow().getWindow() != null) {
                    View decor = ims.getWindow().getWindow().getDecorView();
                    if (decor.isShown() && decor.getHeight() > 100) {
                        int[] loc = new int[2];
                        decor.getLocationOnScreen(loc);
                        int candidate = loc[1] > 0 && loc[1] < displayH
                                ? (displayH - loc[1])
                                : decor.getHeight();
                        if (candidate > 100 && candidate < (int) (displayH * 0.72f)) {
                            return candidate;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        // Safe conservative fallback (~34% of display height when insets haven't fired)
        return Math.round(displayH * 0.34f);
    }

    private static int getDisplayHeightPx(Context ctx) {
        if (ctx == null) return 2400;
        try {
            WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
            if (wm != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Rect bounds = wm.getMaximumWindowMetrics().getBounds();
                    if (bounds.height() > 0) {
                        return bounds.height();
                    }
                }
                DisplayMetrics dm = new DisplayMetrics();
                wm.getDefaultDisplay().getRealMetrics(dm);
                if (dm.heightPixels > 0) {
                    return dm.heightPixels;
                }
            }
        } catch (Throwable ignored) {
        }
        return ctx.getResources().getDisplayMetrics().heightPixels;
    }
}
