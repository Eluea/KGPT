/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.features.vision.service;

import android.app.Service;
import android.content.Intent;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.text.TextUtils;
import android.util.Log;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import tn.eluea.kgpt.SPManager;
import tn.eluea.kgpt.features.vision.VisionConfig;
import tn.eluea.kgpt.features.vision.VisionGalleryStore;
import tn.eluea.kgpt.features.vision.VisionGeminiClient;
import tn.eluea.kgpt.features.vision.VisionImageProcessor;
import tn.eluea.kgpt.features.vision.VisionIntentClassifier;
import tn.eluea.kgpt.features.vision.VisionScreenshotCapturer;
import tn.eluea.kgpt.security.CallerSecurityValidator;

/**
 * Bound IPC Service running in KGPT's own process (:main / tn.eluea.kgpt).
 * Performs silent Root screenshot capture -> crop/scale/WebP compression ->
 * Gemini Files API binary upload -> Smart Intent Router (Text vs Image) ->
 * Interactions API -> returns either text answer or granted FileProvider PNG URI to Gboard.
 */
public class VisionService extends Service {

    private static final String TAG = "KGPT_VisionService";

    public static final int MSG_PROCESS_VISION = 1;
    public static final int MSG_PROGRESS = 10;
    public static final int MSG_RESULT_TEXT = 11;
    public static final int MSG_RESULT_IMAGE = 12;
    public static final int MSG_RESULT_ERROR = 13;

    public static final int STATUS_CAPTURING = 1;
    public static final int STATUS_CAPTURED = 2;
    public static final int STATUS_GENERATING_IMAGE = 3;

    public static final String EXTRA_PROMPT = "prompt";
    public static final String EXTRA_CROP_TOP_PX = "crop_top_px";
    public static final String EXTRA_CROP_BOTTOM_PX = "crop_bottom_px";
    public static final String EXTRA_IS_CROP_MODE = "is_crop_mode";
    public static final String EXTRA_STATUS = "status";
    public static final String EXTRA_PREDICTED_INTENT = "predicted_intent";
    public static final String EXTRA_TEXT = "text";
    public static final String EXTRA_IMAGE_URI = "image_uri";
    public static final String EXTRA_FALLBACK_IMAGE_URI = "fallback_image_uri";
    public static final String EXTRA_IMAGE_MIME = "image_mime";
    public static final String EXTRA_MODEL = "model";
    public static final String EXTRA_RESOLUTION = "resolution";
    public static final String EXTRA_ERROR = "error";

    private Messenger mMessenger;
    private ExecutorService mExecutor;
    private final VisionGeminiClient mGeminiClient = new VisionGeminiClient();

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            if (!SPManager.isReady()) {
                SPManager.init(getApplicationContext());
            }
        } catch (Throwable t) {
            Log.w(TAG, "SPManager init note: " + t.getMessage());
        }
        mExecutor = Executors.newSingleThreadExecutor();
        mMessenger = new Messenger(new IncomingHandler(Looper.getMainLooper()));
    }

    @Override
    public IBinder onBind(Intent intent) {
        return mMessenger.getBinder();
    }

    @Override
    public void onDestroy() {
        if (mExecutor != null) {
            mExecutor.shutdownNow();
        }
        super.onDestroy();
    }

    private class IncomingHandler extends Handler {
        IncomingHandler(Looper looper) {
            super(looper);
        }

        @Override
        public void handleMessage(Message msg) {
            int callingUid = msg.sendingUid > 0 ? msg.sendingUid : Binder.getCallingUid();
            if (!CallerSecurityValidator.isAuthorizedForInternetProxy(VisionService.this, callingUid)) {
                Log.w(TAG, "Blocked unauthorized VisionService request from uid=" + callingUid);
                return;
            }
            if (msg.what == MSG_PROCESS_VISION && msg.replyTo != null) {
                Bundle data = msg.getData();
                final String prompt = data != null ? data.getString(EXTRA_PROMPT, "") : "";
                final int cropTopPx = data != null ? data.getInt(EXTRA_CROP_TOP_PX, 0) : 0;
                final int cropBottomPx = data != null ? data.getInt(EXTRA_CROP_BOTTOM_PX, 0) : 0;
                final boolean isCropMode = data != null && data.getBoolean(EXTRA_IS_CROP_MODE, false);
                final Messenger replyTo = msg.replyTo;

                mExecutor.execute(() -> handleVisionRequest(
                        replyTo, prompt, cropTopPx, cropBottomPx, isCropMode));
            }
        }
    }

    private void handleVisionRequest(
            Messenger replyTo,
            String prompt,
            int cropTopPx,
            int cropBottomPx,
            boolean isCropMode) {
        File rawPng = null;
        File compressedWebp = null;
        try {
            if (!VisionConfig.isVisionEnabled(this)) {
                sendError(replyTo, "Gboard Vision is disabled");
                return;
            }
            String apiKey = VisionConfig.getGeminiApiKey();
            if (TextUtils.isEmpty(apiKey)) {
                sendError(replyTo, "Gemini API key is not configured");
                return;
            }
            String baseUrl = VisionConfig.getGeminiBaseUrl();

            // 1. Pre-classify deterministically so Gboard knows whether to show typing placeholder after capture
            VisionIntentClassifier.Decision deterministic = VisionIntentClassifier.classifyDeterministic(prompt);

            // 2. Capture screenshot silently as raw PNG (skip capture/upload if standalone text-to-image prompt)
            VisionIntentClassifier.OutputIntent finalIntent = deterministic.intent;
            if (!deterministic.confident && VisionConfig.isSmartRouterLlmFallback(this)) {
                finalIntent = mGeminiClient.classifyWithFlashLite(apiKey, baseUrl, prompt);
            }

            boolean needsScreenshot = finalIntent == VisionIntentClassifier.OutputIntent.TEXT
                    || VisionIntentClassifier.needsScreenshotReference(prompt);

            sendProgress(replyTo, STATUS_CAPTURING, finalIntent.name(), isCropMode);

            String fileUri = null;
            if (needsScreenshot) {
                File scratchDir = new File(getCacheDir(), "vision_tmp");
                if (!scratchDir.exists()) {
                    scratchDir.mkdirs();
                }
                long stamp = System.currentTimeMillis();
                rawPng = new File(scratchDir, "raw_" + stamp + ".png");
                VisionScreenshotCapturer.captureScreenToRawPng(rawPng);

                // Signal CAPTURED immediately before compression/network so Gboard reopens / shows placeholder
                sendProgress(replyTo, STATUS_CAPTURED, finalIntent.name(), isCropMode);

                // 3. Crop + resize + WebP lossy compression (strictly image-based, zero hierarchy text scraping)
                compressedWebp = new File(scratchDir, "screen_" + stamp + ".webp");
                int maxEdge = VisionConfig.getMaxEdgePx(this);
                int webpQuality = VisionConfig.getWebpQuality(this);
                VisionImageProcessor.ProcessedImage processed = VisionImageProcessor.processRawScreenshotToWebp(
                        rawPng, compressedWebp, cropTopPx, cropBottomPx, maxEdge, webpQuality);

                rawPng.delete();
                rawPng = null;

                // 4. Binary upload to Gemini Files API (zero Base64 upload)
                fileUri = mGeminiClient.uploadWebpBinary(
                        apiKey, baseUrl, processed.webpFile, processed.sha256Hex);
                processed.webpFile.delete();
                compressedWebp = null;
            } else {
                // Standalone image generation doesn't need screen pixels at all; unblock Gboard immediately
                sendProgress(replyTo, STATUS_CAPTURED, finalIntent.name(), isCropMode);
            }

            String configuredRes = VisionConfig.getResolutionMode(this);

            if (finalIntent == VisionIntentClassifier.OutputIntent.IMAGE) {
                sendProgress(replyTo, STATUS_GENERATING_IMAGE, "IMAGE", isCropMode);
                File stagingOut = VisionGalleryStore.createStagingOutputFile(this, "png");
                String imgOverride = VisionConfig.getImageModelOverride(this);
                VisionGeminiClient.VisionResult result = mGeminiClient.executeImageGeneration(
                        apiKey, baseUrl, fileUri, prompt, configuredRes, isCropMode, imgOverride, stagingOut);

                if (result.generatedImageFile != null && result.generatedImageFile.exists()
                        && result.generatedImageFile.length() > 0) {
                    boolean saveGallery = VisionConfig.isSaveGalleryLocally(this);
                    VisionGalleryStore.FinalizedImage finalized = VisionGalleryStore.finalizeImageAndSaveCopies(
                            this, result.generatedImageFile, result.imageMimeType,
                            prompt, result.usedModel, saveGallery);
                    sendImageResult(replyTo, finalized.primaryUri, finalized.fallbackFileProviderUri,
                            finalized.mimeType, result.textResult, result.usedModel);
                    return;
                }
                if (result.textResult != null && !result.textResult.isEmpty()) {
                    sendTextResult(replyTo, result.textResult, result.usedModel, result.effectiveResolution);
                    return;
                }
                sendError(replyTo, "Image model returned empty output");
            } else {
                String thinkingLevel = VisionConfig.getThinkingLevel(this);
                String textOverride = VisionConfig.getTextModelOverride(this);
                String configuredSub = VisionConfig.getConfiguredGeminiSubModel();

                VisionGeminiClient.VisionResult result = mGeminiClient.executeTextVision(
                        apiKey, baseUrl, fileUri, prompt, configuredRes, isCropMode,
                        thinkingLevel, textOverride, configuredSub);

                sendTextResult(replyTo, result.textResult, result.usedModel, result.effectiveResolution);
            }
        } catch (Throwable t) {
            Log.e(TAG, "Vision request failed", t);
            String msg = t.getMessage();
            sendError(replyTo, msg != null && !msg.isEmpty() ? msg : "Vision processing failed");
        } finally {
            if (rawPng != null && rawPng.exists()) {
                rawPng.delete();
            }
            if (compressedWebp != null && compressedWebp.exists()) {
                compressedWebp.delete();
            }
        }
    }

    private void sendProgress(Messenger replyTo, int status, String predictedIntent, boolean isCropMode) {
        Bundle b = new Bundle();
        b.putInt(EXTRA_STATUS, status);
        b.putString(EXTRA_PREDICTED_INTENT, predictedIntent);
        b.putBoolean(EXTRA_IS_CROP_MODE, isCropMode);
        sendMessage(replyTo, MSG_PROGRESS, b);
    }

    private void sendTextResult(Messenger replyTo, String text, String model, String resolution) {
        Bundle b = new Bundle();
        b.putString(EXTRA_TEXT, text);
        b.putString(EXTRA_MODEL, model);
        b.putString(EXTRA_RESOLUTION, resolution);
        sendMessage(replyTo, MSG_RESULT_TEXT, b);
    }

    private void sendImageResult(
            Messenger replyTo, Uri primaryUri, Uri fallbackUri,
            String mimeType, String caption, String model) {
        Bundle b = new Bundle();
        b.putString(EXTRA_IMAGE_URI, primaryUri != null ? primaryUri.toString() : "");
        b.putString(EXTRA_FALLBACK_IMAGE_URI, fallbackUri != null ? fallbackUri.toString() : "");
        b.putString(EXTRA_IMAGE_MIME, mimeType != null ? mimeType : "image/png");
        b.putString(EXTRA_TEXT, caption != null ? caption : "");
        b.putString(EXTRA_MODEL, model);
        sendMessage(replyTo, MSG_RESULT_IMAGE, b);
    }

    private void sendError(Messenger replyTo, String error) {
        Bundle b = new Bundle();
        b.putString(EXTRA_ERROR, error);
        sendMessage(replyTo, MSG_RESULT_ERROR, b);
    }

    private void sendMessage(Messenger replyTo, int what, Bundle data) {
        if (replyTo == null) return;
        Message msg = Message.obtain(null, what);
        msg.setData(data);
        try {
            replyTo.send(msg);
        } catch (RemoteException e) {
            Log.w(TAG, "Failed to reply to Gboard: " + e.getMessage());
        }
    }
}
