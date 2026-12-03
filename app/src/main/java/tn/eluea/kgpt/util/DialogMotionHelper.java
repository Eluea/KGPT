/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.util;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.ActionMode;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

import tn.eluea.kgpt.R;

/**
 * KGPT Pendulum-Spring Focal Modal Engine — 100% original KGPT dialog choreography
 * driven by AndroidX {@link SpringAnimation} physics around an upper-hinge pivot (18% height)
 * with zero artificial launch delay, Material 3 Expressive release, and full Reduced-Motion
 * / Battery-Saver compliance.
 */
public final class DialogMotionHelper {

    private static final long BACKDROP_FADE_MS = 200L;
    private static final long OPACITY_ENTER_MS = 180L;
    private static final long EXIT_DURATION_MS = 220L;
    private static final long REDUCED_FADE_MS = 120L;

    private static final float INITIAL_SCALE = 0.91f;
    private static final float RELEASE_SCALE = 0.93f;
    private static final float INITIAL_HINGE_DEG = 12f;
    private static final float RELEASE_HINGE_DEG = -9f;
    private static final float INITIAL_DROP_DP = -20f;
    private static final float RELEASE_DROP_DP = 22f;
    private static final float MAX_DEFOCUS_DP = 6f;

    private DialogMotionHelper() {
    }

    public static void attach(@Nullable Dialog dialog) {
        if (dialog == null) return;
        if (dialog instanceof tn.eluea.kgpt.ui.main.FloatingBottomSheet
                || dialog instanceof com.google.android.material.bottomsheet.BottomSheetDialog) {
            return;
        }

        Window window = dialog.getWindow();
        if (window == null) return;

        window.setWindowAnimations(R.style.NoAnimation);
        View decorView = window.getDecorView();
        if (decorView == null) return;

        if (Boolean.TRUE.equals(decorView.getTag(R.id.tag_dialog_motion_attached))) {
            return;
        }
        decorView.setTag(R.id.tag_dialog_motion_attached, Boolean.TRUE);

        View animTarget = prepareUnclippedTarget(decorView);

        final StateHolder holder = new StateHolder(dialog, window, decorView, animTarget);
        WindowManager.LayoutParams lp = window.getAttributes();
        holder.targetDim = lp.dimAmount;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            holder.targetBlurBehind = lp.getBlurBehindRadius();
        }
        decorView.setTag(R.id.tag_dialog_dismiss_hook, holder);

        holder.setBackdropImmediate(0f, 0);

        Window.Callback existingCallback = window.getCallback();
        if (existingCallback != null && !(existingCallback instanceof ModalWindowCallback)) {
            window.setCallback(new ModalWindowCallback(existingCallback, holder));
        }

        holder.registerPredictiveBack();

        OneShotPreDrawListener.add(decorView, () -> {
            if (!dialog.isShowing()) return;
            holder.playEnter();
        });
    }

    private static View prepareUnclippedTarget(View decorView) {
        float density = decorView.getResources().getDisplayMetrics().density;
        Drawable bg = decorView.getBackground();
        boolean isDecorTransparent = (bg == null)
                || (bg instanceof ColorDrawable && Color.alpha(((ColorDrawable) bg).getColor()) == 0);

        if (decorView instanceof ViewGroup) {
            ViewGroup dg = (ViewGroup) decorView;
            dg.setClipChildren(false);
            dg.setClipToPadding(false);

            if (isDecorTransparent && dg.getChildCount() > 0) {
                int padH = Math.round(10f * density);
                int padV = Math.round(28f * density);
                if (decorView.getPaddingTop() < padV) {
                    decorView.setPadding(padH, padV, padH, padV);
                }
                View child = dg.getChildAt(0);
                if (child instanceof ViewGroup) {
                    ((ViewGroup) child).setClipChildren(false);
                    ((ViewGroup) child).setClipToPadding(false);
                }
                return child;
            }
        }
        return decorView;
    }

    public static void setCancelable(@Nullable Dialog dialog, boolean cancelable) {
        if (dialog == null || dialog.getWindow() == null) return;
        View decorView = dialog.getWindow().peekDecorView();
        if (decorView != null) {
            Object tag = decorView.getTag(R.id.tag_dialog_dismiss_hook);
            if (tag instanceof StateHolder) {
                ((StateHolder) tag).cancelable = cancelable;
            }
        }
    }

    public static void dismiss(@Nullable Dialog dialog) {
        if (dialog == null || !dialog.isShowing()) return;

        Window window = dialog.getWindow();
        View decorView = window != null ? window.getDecorView() : null;
        if (decorView != null) {
            Object tag = decorView.getTag(R.id.tag_dialog_dismiss_hook);
            if (tag instanceof StateHolder) {
                ((StateHolder) tag).playExitAndDismiss();
                return;
            }
        }
        try {
            dialog.dismiss();
        } catch (Throwable ignored) {
        }
    }

    public static void bindAlertButton(@Nullable androidx.appcompat.app.AlertDialog dialog,
                                       int whichButton,
                                       @Nullable Runnable action) {
        if (dialog == null) return;
        android.widget.Button btn = dialog.getButton(whichButton);
        if (btn != null) {
            btn.setOnClickListener(v -> {
                if (action != null) {
                    action.run();
                }
                dismiss(dialog);
            });
        }
    }

    private static boolean isHostDestroyed(Context context) {
        Context c = context;
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) {
                Activity a = (Activity) c;
                return a.isFinishing() || a.isDestroyed();
            }
            c = ((ContextWrapper) c).getBaseContext();
        }
        return false;
    }

    private static final class StateHolder {
        final Dialog dialog;
        final Window window;
        final View decorView;
        final View targetView;
        final float density;
        final float maxBlurPx;

        float targetDim = 0.35f;
        int targetBlurBehind = 0;
        int lastAppliedBlurBehind = -1;

        float openFraction = 0f;
        boolean cancelable = true;
        boolean isExiting = false;

        SpringAnimation springY;
        SpringAnimation springScaleX;
        SpringAnimation springScaleY;
        SpringAnimation springRotX;
        ValueAnimator opacityAnim;
        ValueAnimator exitAnim;
        ValueAnimator backdropAnim;
        OnBackInvokedCallback predictiveBackCallback;

        StateHolder(Dialog dialog, Window window, View decorView, View targetView) {
            this.dialog = dialog;
            this.window = window;
            this.decorView = decorView;
            this.targetView = targetView;
            this.density = decorView.getResources().getDisplayMetrics().density;
            this.maxBlurPx = MAX_DEFOCUS_DP * density;
        }

        void registerPredictiveBack() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
            try {
                if (predictiveBackCallback == null) {
                    predictiveBackCallback = () -> {
                        if (cancelable && dialog.isShowing() && !isExiting) {
                            playExitAndDismiss();
                        }
                    };
                    dialog.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                            OnBackInvokedDispatcher.PRIORITY_OVERLAY,
                            predictiveBackCallback);
                }
            } catch (Throwable ignored) {
            }
        }

        void unregisterPredictiveBack() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
            if (predictiveBackCallback != null) {
                try {
                    dialog.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(predictiveBackCallback);
                } catch (Throwable ignored) {
                }
                predictiveBackCallback = null;
            }
        }

        private void prepareUpperHingePivot() {
            targetView.setCameraDistance(1400f * density);
            targetView.setPivotX(targetView.getWidth() * 0.5f);
            targetView.setPivotY(targetView.getHeight() * 0.18f);
        }

        private void cancelRunningAnimations() {
            if (springY != null) springY.cancel();
            if (springScaleX != null) springScaleX.cancel();
            if (springScaleY != null) springScaleY.cancel();
            if (springRotX != null) springRotX.cancel();
            if (opacityAnim != null) opacityAnim.cancel();
            if (exitAnim != null) exitAnim.cancel();
            if (backdropAnim != null) backdropAnim.cancel();
        }

        private SpringAnimation makeModalSpring(DynamicAnimation.ViewProperty prop, float finalPos) {
            SpringAnimation s = new SpringAnimation(targetView, prop, finalPos);
            SpringForce force = new SpringForce(finalPos);
            force.setStiffness(MotionSystem.MODAL_SPRING_STIFFNESS);
            force.setDampingRatio(MotionSystem.MODAL_SPRING_DAMPING);
            s.setSpring(force);
            return s;
        }

        void playEnter() {
            if (isExiting || isHostDestroyed(dialog.getContext())) return;
            cancelRunningAnimations();

            boolean reduceMotion = MotionSystem.shouldReduceMotion(dialog.getContext());
            if (reduceMotion) {
                setBackdropImmediate(targetDim, 0);
                targetView.setAlpha(0f);
                targetView.setScaleX(1f);
                targetView.setScaleY(1f);
                targetView.setTranslationY(0f);
                targetView.setRotationX(0f);
                openFraction = 1f;
                opacityAnim = ValueAnimator.ofFloat(0f, 1f);
                opacityAnim.setDuration(REDUCED_FADE_MS);
                opacityAnim.addUpdateListener(a -> targetView.setAlpha((float) a.getAnimatedValue()));
                opacityAnim.start();
                return;
            }

            MotionBlurTransitionHelper.promoteHardwareLayer(targetView);
            prepareUpperHingePivot();

            float startY = INITIAL_DROP_DP * density;
            targetView.setAlpha(0f);
            targetView.setTranslationY(startY);
            targetView.setScaleX(INITIAL_SCALE);
            targetView.setScaleY(INITIAL_SCALE);
            targetView.setRotationX(INITIAL_HINGE_DEG);
            MotionBlurTransitionHelper.setBlurSafe(targetView, maxBlurPx);

            if (targetDim > 0.001f || targetBlurBehind > 0) {
                backdropAnim = ValueAnimator.ofFloat(0f, 1f);
                backdropAnim.setDuration(BACKDROP_FADE_MS);
                backdropAnim.setInterpolator(MotionSystem.M3_STANDARD_DECEL);
                backdropAnim.addUpdateListener(a -> {
                    float f = a.getAnimatedFraction();
                    setBackdropSafe(targetDim * f, Math.round(targetBlurBehind * f));
                });
                backdropAnim.start();
            }

            opacityAnim = ValueAnimator.ofFloat(0f, 1f);
            opacityAnim.setDuration(OPACITY_ENTER_MS);
            opacityAnim.setInterpolator(MotionSystem.M3_STANDARD_DECEL);
            opacityAnim.addUpdateListener(a -> {
                float f = (float) a.getAnimatedValue();
                openFraction = f;
                targetView.setAlpha(f);
                MotionBlurTransitionHelper.setBlurSafe(targetView, maxBlurPx * (1f - f));
            });
            opacityAnim.start();

            springY = makeModalSpring(DynamicAnimation.TRANSLATION_Y, 0f);
            springScaleX = makeModalSpring(DynamicAnimation.SCALE_X, 1f);
            springScaleY = makeModalSpring(DynamicAnimation.SCALE_Y, 1f);
            springRotX = makeModalSpring(DynamicAnimation.ROTATION_X, 0f);

            springY.addEndListener((anim, canceled, val, vel) -> {
                if (!canceled && !isExiting) {
                    openFraction = 1f;
                    MotionBlurTransitionHelper.setBlurSafe(targetView, 0f);
                    MotionBlurTransitionHelper.restoreHardwareLayer(targetView);
                }
            });

            springY.start();
            springScaleX.start();
            springScaleY.start();
            springRotX.start();
        }

        void playExitAndDismiss() {
            if (isExiting) return;
            isExiting = true;
            cancelRunningAnimations();

            if (!decorView.isAttachedToWindow() || isHostDestroyed(dialog.getContext())) {
                safeDismissNow();
                return;
            }

            if (MotionSystem.shouldReduceMotion(dialog.getContext())) {
                setBackdropSafe(0f, 0);
                safeDismissNow();
                return;
            }

            MotionBlurTransitionHelper.promoteHardwareLayer(targetView);
            prepareUpperHingePivot();

            final float startAlpha = Math.max(0.15f, targetView.getAlpha());
            final float startScaleX = targetView.getScaleX();
            final float startScaleY = targetView.getScaleY();
            final float startTransY = targetView.getTranslationY();
            final float startRotX = targetView.getRotationX();
            final float endTransY = RELEASE_DROP_DP * density;
            final float startDim = window.getAttributes().dimAmount;
            final int startBlur = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                    ? window.getAttributes().getBlurBehindRadius()
                    : 0;
            final long dur = Math.max(150L, Math.round(EXIT_DURATION_MS * Math.max(0.4f, openFraction)));

            if (startDim > 0.001f || startBlur > 0) {
                backdropAnim = ValueAnimator.ofFloat(1f, 0f);
                backdropAnim.setDuration(dur);
                backdropAnim.setInterpolator(MotionSystem.M3_STANDARD);
                backdropAnim.addUpdateListener(a -> {
                    float remain = (float) a.getAnimatedValue();
                    setBackdropSafe(startDim * remain, Math.round(startBlur * remain));
                });
                backdropAnim.start();
            }

            exitAnim = ValueAnimator.ofFloat(0f, 1f);
            exitAnim.setDuration(dur);
            exitAnim.setInterpolator(MotionSystem.M3_EMPHASIZED_ACCEL);
            exitAnim.addUpdateListener(a -> {
                float e = a.getAnimatedFraction();
                targetView.setAlpha(Math.max(0f, startAlpha * (1f - e)));
                targetView.setScaleX(startScaleX + (RELEASE_SCALE - startScaleX) * e);
                targetView.setScaleY(startScaleY + (RELEASE_SCALE - startScaleY) * e);
                targetView.setTranslationY(startTransY + (endTransY - startTransY) * e);
                targetView.setRotationX(startRotX + (RELEASE_HINGE_DEG - startRotX) * e);
                MotionBlurTransitionHelper.setBlurSafe(targetView, maxBlurPx * e);
            });
            exitAnim.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    targetView.setAlpha(0f);
                    MotionBlurTransitionHelper.setBlurSafe(targetView, 0f);
                    MotionBlurTransitionHelper.restoreHardwareLayer(targetView);
                    setBackdropSafe(0f, 0);
                    safeDismissNow();
                }
            });
            exitAnim.start();
        }

        void setBackdropImmediate(float dim, int blurRadiusPx) {
            try {
                WindowManager.LayoutParams lp = window.getAttributes();
                lp.dimAmount = dim;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    lp.setBlurBehindRadius(Math.max(0, blurRadiusPx));
                    lastAppliedBlurBehind = Math.max(0, blurRadiusPx);
                }
                window.setAttributes(lp);
            } catch (Throwable ignored) {
            }
        }

        void setBackdropSafe(float dim, int blurRadiusPx) {
            if (!decorView.isAttachedToWindow()) return;
            try {
                WindowManager.LayoutParams lp = window.getAttributes();
                boolean changed = false;
                if (Math.abs(lp.dimAmount - dim) > 0.005f || (dim == 0f && lp.dimAmount != 0f)) {
                    lp.dimAmount = dim;
                    changed = true;
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    int clamped = Math.max(0, blurRadiusPx);
                    int stepped = clamped == 0 ? 0 : Math.max(1, (clamped / 3) * 3);
                    if (stepped != lastAppliedBlurBehind) {
                        lp.setBlurBehindRadius(stepped);
                        lastAppliedBlurBehind = stepped;
                        changed = true;
                    }
                }
                if (changed) {
                    window.setAttributes(lp);
                }
            } catch (Throwable ignored) {
            }
        }

        void safeDismissNow() {
            unregisterPredictiveBack();
            MotionBlurTransitionHelper.setBlurSafe(targetView, 0f);
            MotionBlurTransitionHelper.restoreHardwareLayer(targetView);
            try {
                if (dialog.isShowing()) {
                    dialog.dismiss();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static final class ModalWindowCallback implements Window.Callback {
        private final Window.Callback wrapped;
        private final StateHolder holder;
        private final Rect outBounds = new Rect();
        private boolean backDownSeen = false;

        ModalWindowCallback(Window.Callback wrapped, StateHolder holder) {
            this.wrapped = wrapped;
            this.holder = holder;
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent event) {
            if (event != null && event.getKeyCode() == KeyEvent.KEYCODE_BACK && holder.cancelable) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    backDownSeen = true;
                    return true;
                }
                if (event.getAction() == KeyEvent.ACTION_UP && backDownSeen) {
                    backDownSeen = false;
                    if (holder.dialog.isShowing()) {
                        holder.playExitAndDismiss();
                        return true;
                    }
                }
            }
            return wrapped.dispatchKeyEvent(event);
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            if (event != null && holder.cancelable && holder.dialog.isShowing()) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_OUTSIDE) {
                    holder.playExitAndDismiss();
                    return true;
                }
                if (action == MotionEvent.ACTION_DOWN) {
                    holder.targetView.getHitRect(outBounds);
                    if (!outBounds.contains(Math.round(event.getX()), Math.round(event.getY()))) {
                        holder.playExitAndDismiss();
                        return true;
                    }
                }
            }
            return wrapped.dispatchTouchEvent(event);
        }

        @Override public boolean dispatchKeyShortcutEvent(KeyEvent event) { return wrapped.dispatchKeyShortcutEvent(event); }
        @Override public boolean dispatchTrackballEvent(MotionEvent event) { return wrapped.dispatchTrackballEvent(event); }
        @Override public boolean dispatchGenericMotionEvent(MotionEvent event) { return wrapped.dispatchGenericMotionEvent(event); }
        @Override public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent event) { return wrapped.dispatchPopulateAccessibilityEvent(event); }
        @Nullable @Override public View onCreatePanelView(int featureId) { return wrapped.onCreatePanelView(featureId); }
        @Override public boolean onCreatePanelMenu(int featureId, @NonNull Menu menu) { return wrapped.onCreatePanelMenu(featureId, menu); }
        @Override public boolean onPreparePanel(int featureId, @Nullable View view, @NonNull Menu menu) { return wrapped.onPreparePanel(featureId, view, menu); }
        @Override public boolean onMenuOpened(int featureId, @NonNull Menu menu) { return wrapped.onMenuOpened(featureId, menu); }
        @Override public boolean onMenuItemSelected(int featureId, @NonNull MenuItem item) { return wrapped.onMenuItemSelected(featureId, item); }
        @Override public void onWindowAttributesChanged(WindowManager.LayoutParams attrs) { wrapped.onWindowAttributesChanged(attrs); }
        @Override public void onContentChanged() { wrapped.onContentChanged(); }
        @Override public void onWindowFocusChanged(boolean hasFocus) { wrapped.onWindowFocusChanged(hasFocus); }
        @Override public void onAttachedToWindow() { wrapped.onAttachedToWindow(); }
        @Override public void onDetachedFromWindow() { wrapped.onDetachedFromWindow(); }
        @Override public void onPanelClosed(int featureId, @NonNull Menu menu) { wrapped.onPanelClosed(featureId, menu); }
        @Override public boolean onSearchRequested() { return wrapped.onSearchRequested(); }
        @Override public boolean onSearchRequested(SearchEvent searchEvent) { return wrapped.onSearchRequested(searchEvent); }
        @Nullable @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback callback) { return wrapped.onWindowStartingActionMode(callback); }
        @Nullable @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback callback, int type) { return wrapped.onWindowStartingActionMode(callback, type); }
        @Override public void onActionModeStarted(ActionMode mode) { wrapped.onActionModeStarted(mode); }
        @Override public void onActionModeFinished(ActionMode mode) { wrapped.onActionModeFinished(mode); }
    }
}
