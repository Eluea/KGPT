/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.ui.main;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.ScrollView;

import androidx.annotation.NonNull;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;

import tn.eluea.kgpt.R;
import tn.eluea.kgpt.util.MaterialYouManager;
import tn.eluea.kgpt.util.MotionBlurTransitionHelper;
import tn.eluea.kgpt.util.MotionSystem;

/**
 * KGPT Levitation & Sentinel Floating Bottom Sheet — 100% original KGPT RenderNode sheet
 * choreography with zero main-thread software Bitmap snapshots:
 * - Standard mode: Bottom-hinged SpringAnimation rise (+68dp -> 0dp) with subtle optical
 *   unfold (+8° -> 0°, 0.93 -> 1.0) and automatic {@link NestedScrollView} wrapping for
 *   landscape / large-font accessibility.
 * - Destructive Sentinel mode: Calm host depth pushback (0.965x), single theme-colored
 *   horizon warning vignette + damped ripple ring, and a 2-cycle tactile deterrence micro-shake.
 */
public class FloatingBottomSheet extends Dialog {

    private static final long BACKDROP_FADE_MS = 220L;
    private static final long ENTER_OPTICAL_MS = 240L;
    private static final long CLOSE_DURATION_MS = 220L;
    private static final long REDUCED_FADE_MS = 120L;

    private static final float RISE_OFFSET_DP = 68f;
    private static final float START_SCALE = 0.93f;
    private static final float HINGE_ENTER_DEG = 8f;
    private static final float HINGE_EXIT_DEG = -6f;
    private static final float MAX_DEFOCUS_DP = 5f;

    private View contentView;
    private View sheetContainerView;
    private View backdropOverlayView;
    private SentinelVignetteView sentinelVignetteView;
    private FrameLayout wrapper;
    private tn.eluea.kgpt.ui.view.SnowfallView ambientSnowView;
    private android.view.ViewTreeObserver.OnGlobalLayoutListener snowObstacleLayoutListener;

    private SpringAnimation riseSpring;
    private ValueAnimator activeAnimator;
    private boolean isDismissing = false;
    private boolean manageOwnBlur = true;
    private boolean destructiveDeleteMode = false;

    public FloatingBottomSheet setDestructiveDeleteMode(boolean enabled) {
        this.destructiveDeleteMode = enabled;
        return this;
    }

    public FloatingBottomSheet(@NonNull Context context) {
        this(context, R.style.FloatingBottomSheetTheme);
    }

    public FloatingBottomSheet(@NonNull Context context, int themeResId) {
        super(createThemedContext(context, themeResId), 0);
        if (context instanceof tn.eluea.kgpt.core.ui.DialogActivity) {
            manageOwnBlur = false;
        } else if (context instanceof ContextThemeWrapper) {
            Context baseContext = ((ContextThemeWrapper) context).getBaseContext();
            if (baseContext instanceof tn.eluea.kgpt.core.ui.DialogActivity) {
                manageOwnBlur = false;
            }
        }
    }

    private static Context createThemedContext(Context context, int themeResId) {
        Context baseContext = new ContextThemeWrapper(context, themeResId);
        return MaterialYouManager.getInstance(context).wrapContext(baseContext);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Window window = getWindow();
        if (window != null) {
            window.setWindowAnimations(0);

            WindowManager.LayoutParams params = window.getAttributes();
            params.width = WindowManager.LayoutParams.MATCH_PARENT;
            params.height = WindowManager.LayoutParams.MATCH_PARENT;
            params.gravity = Gravity.CENTER;
            window.setAttributes(params);

            if (manageOwnBlur) {
                BottomSheetHelper.applyBlurToWindow(window, getContext(), true, false);
            } else {
                BottomSheetHelper.prepareEdgeToEdgeWindow(window, getContext());
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                WindowManager.LayoutParams lp = window.getAttributes();
                lp.dimAmount = 0f;
                window.setAttributes(lp);
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            }
        }
    }

    @Override
    public void setContentView(int layoutResID) {
        FrameLayout tempParent = new FrameLayout(getContext());
        View inflated = LayoutInflater.from(getContext()).inflate(layoutResID, tempParent, false);
        setContentView(inflated);
    }

    private static boolean hasScrollableDescendant(@NonNull View root, int depth) {
        if (root instanceof ScrollView
                || root instanceof NestedScrollView
                || root instanceof RecyclerView
                || root instanceof WebView) {
            return true;
        }
        if (depth >= 3 || !(root instanceof ViewGroup)) {
            return false;
        }
        ViewGroup vg = (ViewGroup) root;
        for (int i = 0; i < vg.getChildCount(); i++) {
            if (hasScrollableDescendant(vg.getChildAt(i), depth + 1)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void setContentView(@NonNull View view) {
        this.contentView = view;

        BottomSheetHelper.applyTheme(getContext(), view);

        Context context = getContext();
        float density = context.getResources().getDisplayMetrics().density;
        int margin = Math.round(16f * density);

        wrapper = new FrameLayout(context);
        wrapper.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        wrapper.setClipChildren(false);
        wrapper.setClipToPadding(false);

        backdropOverlayView = new View(context);
        backdropOverlayView.setBackgroundColor(manageOwnBlur ? 0x80000000 : Color.TRANSPARENT);
        backdropOverlayView.setAlpha(0f);
        backdropOverlayView.setOnClickListener(v -> dismiss());
        wrapper.addView(backdropOverlayView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        view.setClickable(true);

        // Wrap non-scrolling sheets in NestedScrollView so landscape / large font scales never clip buttons
        if (!hasScrollableDescendant(view, 0)) {
            NestedScrollView scrollHost = new NestedScrollView(context);
            scrollHost.setFillViewport(false);
            scrollHost.setClipToPadding(false);
            scrollHost.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
            scrollHost.setVerticalScrollBarEnabled(false);
            scrollHost.addView(view, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            this.sheetContainerView = scrollHost;
        } else {
            this.sheetContainerView = view;
        }

        sheetContainerView.setCameraDistance(1300f * density);

        FrameLayout.LayoutParams contentParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        contentParams.gravity = Gravity.BOTTOM;
        contentParams.setMargins(margin, margin, margin, margin);
        wrapper.addView(sheetContainerView, contentParams);

        ViewCompat.setOnApplyWindowInsetsListener(wrapper, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());

            int left = bars.left + margin;
            int top = bars.top + margin;
            int right = bars.right + margin;
            int bottom = Math.max(bars.bottom, ime.bottom) + margin;

            if (contentParams.leftMargin != left
                    || contentParams.topMargin != top
                    || contentParams.rightMargin != right
                    || contentParams.bottomMargin != bottom) {
                contentParams.setMargins(left, top, right, bottom);
                sheetContainerView.setLayoutParams(contentParams);
            }
            return WindowInsetsCompat.CONSUMED;
        });
        wrapper.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(@NonNull View v) {
                ViewCompat.requestApplyInsets(v);
            }

            @Override
            public void onViewDetachedFromWindow(@NonNull View v) {
            }
        });

        if (tn.eluea.kgpt.ui.view.WinterModeHelper.isWinterModeEnabled(context)
                && !MotionSystem.shouldReduceMotion(context)) {
            ambientSnowView = new tn.eluea.kgpt.ui.view.SnowfallView(context);
            ambientSnowView.setAmbientMode(true);
            ambientSnowView.setClickable(false);
            ambientSnowView.setFocusable(false);
            wrapper.addView(ambientSnowView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));

            snowObstacleLayoutListener = () -> {
                if (!isDismissing) {
                    refreshAmbientSnowObstacles();
                }
            };
            sheetContainerView.getViewTreeObserver().addOnGlobalLayoutListener(snowObstacleLayoutListener);
        } else {
            ambientSnowView = null;
        }

        super.setContentView(wrapper);
    }

    /**
     * Smoothly morphs the outer floating sheet card bounds whenever async content replaces
     * a loading placeholder or toggles collapsible sections (matching Add AI Provider feel).
     * Uses ChangeBounds only (without Fade.OUT) so outgoing child views are never detached into
     * wrapper.getOverlay() where they could overlap incoming views.
     */
    public void beginSmoothResizeTransition() {
        if (wrapper == null || MotionSystem.shouldReduceMotion(getContext())) {
            return;
        }
        androidx.transition.TransitionManager.endTransitions(wrapper);
        if (sheetContainerView instanceof ViewGroup) {
            androidx.transition.TransitionManager.endTransitions((ViewGroup) sheetContainerView);
        }
        androidx.transition.ChangeBounds changeBounds = new androidx.transition.ChangeBounds();
        changeBounds.setDuration(240L);
        changeBounds.setInterpolator(MotionSystem.M3_EMPHASIZED_DECEL);
        androidx.transition.TransitionManager.beginDelayedTransition(wrapper, changeBounds);
        if (ambientSnowView != null) {
            ambientSnowView.shakeOff(-55f);
            sheetContainerView.postDelayed(this::refreshAmbientSnowObstacles, 260L);
        }
    }

    private void refreshAmbientSnowObstacles() {
        if (ambientSnowView == null || sheetContainerView == null || !sheetContainerView.isAttachedToWindow()) {
            return;
        }
        android.graphics.Rect rect = new android.graphics.Rect();
        if (sheetContainerView.getGlobalVisibleRect(rect) && rect.width() > 40 && rect.height() > 24) {
            ambientSnowView.updateObstacles(java.util.Collections.singletonList(rect), null);
        }
    }

    private void resetSheetTransforms() {
        if (sheetContainerView == null) return;
        sheetContainerView.setAlpha(1f);
        sheetContainerView.setScaleX(1f);
        sheetContainerView.setScaleY(1f);
        sheetContainerView.setTranslationX(0f);
        sheetContainerView.setTranslationY(0f);
        sheetContainerView.setRotationX(0f);
        sheetContainerView.setRotationY(0f);
        MotionBlurTransitionHelper.setBlurSafe(sheetContainerView, 0f);
    }

    private View resolveHostActivityContentView() {
        Context c = getContext();
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) {
                return ((Activity) c).findViewById(android.R.id.content);
            }
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }

    private void animateHostDepthRecede(boolean recede) {
        if (MotionSystem.shouldReduceMotion(getContext())) return;
        View host = resolveHostActivityContentView();
        if (host == null || !host.isAttachedToWindow()) return;

        host.animate().cancel();
        host.setPivotX(host.getWidth() * 0.5f);
        host.setPivotY(host.getHeight() * 0.5f);
        if (recede) {
            host.animate()
                    .scaleX(0.965f)
                    .scaleY(0.965f)
                    .alpha(0.88f)
                    .setDuration(240L)
                    .setInterpolator(MotionSystem.M3_EMPHASIZED_DECEL)
                    .start();
        } else {
            host.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(200L)
                    .setInterpolator(MotionSystem.M3_STANDARD_DECEL)
                    .start();
        }
    }

    private void resetHostDepthImmediate() {
        View host = resolveHostActivityContentView();
        if (host != null) {
            host.animate().cancel();
            host.setScaleX(1f);
            host.setScaleY(1f);
            host.setAlpha(1f);
            host.setRotationX(0f);
            host.setTranslationY(0f);
        }
    }

    @Override
    public void show() {
        isDismissing = false;
        if (activeAnimator != null) {
            activeAnimator.cancel();
            activeAnimator = null;
        }
        if (riseSpring != null) {
            riseSpring.cancel();
            riseSpring = null;
        }

        if (destructiveDeleteMode) {
            showSentinelDestructiveSheet();
            return;
        }

        boolean reduce = MotionSystem.shouldReduceMotion(getContext());
        if (sheetContainerView != null) {
            resetSheetTransforms();
            sheetContainerView.setVisibility(reduce ? View.VISIBLE : View.INVISIBLE);
            if (reduce) sheetContainerView.setAlpha(0f);
        }
        if (backdropOverlayView != null) {
            backdropOverlayView.setVisibility(View.VISIBLE);
            backdropOverlayView.setAlpha(0f);
        }

        super.show();

        if (backdropOverlayView != null) {
            backdropOverlayView.animate()
                    .alpha(1f)
                    .setDuration(reduce ? REDUCED_FADE_MS : BACKDROP_FADE_MS)
                    .setInterpolator(MotionSystem.M3_STANDARD_DECEL)
                    .start();
        }

        if (sheetContainerView == null) return;

        if (reduce) {
            sheetContainerView.animate()
                    .alpha(1f)
                    .setDuration(REDUCED_FADE_MS)
                    .start();
            return;
        }

        final float density = getContext().getResources().getDisplayMetrics().density;
        final float maxBlurPx = MAX_DEFOCUS_DP * density;

        sheetContainerView.post(() -> {
            if (isDismissing || sheetContainerView == null) return;

            MotionBlurTransitionHelper.promoteHardwareLayer(sheetContainerView);
            sheetContainerView.setVisibility(View.VISIBLE);
            sheetContainerView.setPivotX(sheetContainerView.getWidth() * 0.5f);
            sheetContainerView.setPivotY(sheetContainerView.getHeight());
            sheetContainerView.setAlpha(0f);
            sheetContainerView.setTranslationY(RISE_OFFSET_DP * density);
            sheetContainerView.setScaleX(START_SCALE);
            sheetContainerView.setScaleY(START_SCALE);
            sheetContainerView.setRotationX(HINGE_ENTER_DEG);
            MotionBlurTransitionHelper.setBlurSafe(sheetContainerView, maxBlurPx);

            SpringAnimation spring = new SpringAnimation(
                    sheetContainerView, DynamicAnimation.TRANSLATION_Y, 0f);
            SpringForce force = new SpringForce(0f);
            force.setStiffness(MotionSystem.SHEET_SPRING_STIFFNESS);
            force.setDampingRatio(MotionSystem.SHEET_SPRING_DAMPING);
            spring.setSpring(force);
            riseSpring = spring;
            spring.start();

            ValueAnimator optical = ValueAnimator.ofFloat(0f, 1f);
            optical.setDuration(ENTER_OPTICAL_MS);
            optical.setInterpolator(MotionSystem.M3_EMPHASIZED_DECEL);
            optical.addUpdateListener(anim -> {
                float f = anim.getAnimatedFraction();
                float scale = START_SCALE + (1f - START_SCALE) * f;
                sheetContainerView.setAlpha(Math.min(1f, f / 0.65f));
                sheetContainerView.setScaleX(scale);
                sheetContainerView.setScaleY(scale);
                sheetContainerView.setRotationX(HINGE_ENTER_DEG * (1f - f));
                MotionBlurTransitionHelper.setBlurSafe(sheetContainerView, maxBlurPx * (1f - f));
            });
            optical.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (!isDismissing && sheetContainerView != null) {
                        sheetContainerView.setAlpha(1f);
                        sheetContainerView.setScaleX(1f);
                        sheetContainerView.setScaleY(1f);
                        sheetContainerView.setRotationX(0f);
                        MotionBlurTransitionHelper.setBlurSafe(sheetContainerView, 0f);
                        MotionBlurTransitionHelper.restoreHardwareLayer(sheetContainerView);
                        refreshAmbientSnowObstacles();
                    }
                }
            });
            activeAnimator = optical;
            optical.start();
        });
    }

    private void ensureSentinelVignetteAttached() {
        if (wrapper == null) return;
        if (backdropOverlayView != null) {
            backdropOverlayView.setVisibility(View.GONE);
        }
        if (sentinelVignetteView == null) {
            int errorColor = MaterialColors.getColor(getContext(),
                    androidx.appcompat.R.attr.colorError, 0xFFDC2626);
            sentinelVignetteView = new SentinelVignetteView(getContext(), errorColor);
            sentinelVignetteView.setOnClickListener(v -> dismiss());
            wrapper.addView(sentinelVignetteView, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
        sentinelVignetteView.setVisibility(View.VISIBLE);
    }

    private void showSentinelDestructiveSheet() {
        ensureSentinelVignetteAttached();
        boolean reduce = MotionSystem.shouldReduceMotion(getContext());

        if (sheetContainerView != null) {
            resetSheetTransforms();
            sheetContainerView.setVisibility(reduce ? View.VISIBLE : View.INVISIBLE);
            if (reduce) sheetContainerView.setAlpha(0f);
        }

        super.show();

        animateHostDepthRecede(true);
        if (sentinelVignetteView != null) {
            sentinelVignetteView.playEnter(reduce);
        }

        if (sheetContainerView == null) return;

        if (reduce) {
            sheetContainerView.animate()
                    .alpha(1f)
                    .setDuration(REDUCED_FADE_MS)
                    .start();
            return;
        }

        final float density = getContext().getResources().getDisplayMetrics().density;
        final float maxBlurPx = 4f * density;
        final float shakeAmpPx = 5f * density;

        sheetContainerView.post(() -> {
            if (isDismissing || sheetContainerView == null) return;

            MotionBlurTransitionHelper.promoteHardwareLayer(sheetContainerView);
            sheetContainerView.setVisibility(View.VISIBLE);
            sheetContainerView.setPivotX(sheetContainerView.getWidth() * 0.5f);
            sheetContainerView.setPivotY(sheetContainerView.getHeight());
            sheetContainerView.setAlpha(0f);
            sheetContainerView.setTranslationY(76f * density);
            sheetContainerView.setScaleX(0.94f);
            sheetContainerView.setScaleY(0.94f);
            MotionBlurTransitionHelper.setBlurSafe(sheetContainerView, maxBlurPx);

            SpringAnimation spring = new SpringAnimation(
                    sheetContainerView, DynamicAnimation.TRANSLATION_Y, 0f);
            SpringForce force = new SpringForce(0f);
            force.setStiffness(440f);
            force.setDampingRatio(0.80f);
            spring.setSpring(force);
            riseSpring = spring;
            spring.start();

            // Original KGPT 2-cycle damped deterrence horizontal micro-shake + crisp settle
            ValueAnimator enter = ValueAnimator.ofFloat(0f, 1f);
            enter.setDuration(300L);
            enter.setInterpolator(MotionSystem.M3_STANDARD_DECEL);
            enter.addUpdateListener(anim -> {
                float t = anim.getAnimatedFraction();
                float scale = 0.94f + 0.06f * t;
                float shake = (float) (Math.sin(t * Math.PI * 4.0) * (1f - t) * shakeAmpPx);
                sheetContainerView.setAlpha(Math.min(1f, t / 0.55f));
                sheetContainerView.setScaleX(scale);
                sheetContainerView.setScaleY(scale);
                sheetContainerView.setTranslationX(shake);
                MotionBlurTransitionHelper.setBlurSafe(sheetContainerView, maxBlurPx * (1f - t));
            });
            enter.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (!isDismissing && sheetContainerView != null) {
                        resetSheetTransforms();
                        MotionBlurTransitionHelper.restoreHardwareLayer(sheetContainerView);
                    }
                }
            });
            activeAnimator = enter;
            enter.start();
        });
    }

    @Override
    public void dismiss() {
        if (isDismissing) {
            return;
        }
        isDismissing = true;

        if (activeAnimator != null) {
            activeAnimator.cancel();
            activeAnimator = null;
        }
        if (riseSpring != null) {
            riseSpring.cancel();
            riseSpring = null;
        }

        if (destructiveDeleteMode) {
            animateHostDepthRecede(false);
            if (sentinelVignetteView != null) {
                sentinelVignetteView.playExit();
            }
        } else if (backdropOverlayView != null) {
            backdropOverlayView.animate()
                    .alpha(0f)
                    .setDuration(CLOSE_DURATION_MS)
                    .setInterpolator(MotionSystem.M3_STANDARD)
                    .start();
        }

        if (sheetContainerView == null
                || !sheetContainerView.isAttachedToWindow()
                || MotionSystem.shouldReduceMotion(getContext())) {
            finishDismissImmediate();
            return;
        }

        final float density = getContext().getResources().getDisplayMetrics().density;
        final float maxBlurPx = MAX_DEFOCUS_DP * density;
        final float startAlpha = sheetContainerView.getAlpha();
        final float startScaleX = sheetContainerView.getScaleX();
        final float startScaleY = sheetContainerView.getScaleY();
        final float startTransY = sheetContainerView.getTranslationY();
        final float endTransY = 64f * density;

        MotionBlurTransitionHelper.promoteHardwareLayer(sheetContainerView);
        sheetContainerView.setPivotX(sheetContainerView.getWidth() * 0.5f);
        sheetContainerView.setPivotY(sheetContainerView.getHeight());

        ValueAnimator exit = ValueAnimator.ofFloat(0f, 1f);
        exit.setDuration(CLOSE_DURATION_MS);
        exit.setInterpolator(MotionSystem.M3_EMPHASIZED_ACCEL);
        exit.addUpdateListener(anim -> {
            float f = anim.getAnimatedFraction();
            sheetContainerView.setAlpha(startAlpha * (1f - f));
            sheetContainerView.setScaleX(startScaleX + (START_SCALE - startScaleX) * f);
            sheetContainerView.setScaleY(startScaleY + (START_SCALE - startScaleY) * f);
            sheetContainerView.setTranslationY(startTransY + (endTransY - startTransY) * f);
            sheetContainerView.setRotationX(HINGE_EXIT_DEG * f);
            MotionBlurTransitionHelper.setBlurSafe(sheetContainerView, maxBlurPx * f);
        });
        exit.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                finishDismissImmediate();
            }
        });
        activeAnimator = exit;
        exit.start();
    }

    private void finishDismissImmediate() {
        if (sentinelVignetteView != null) {
            sentinelVignetteView.stopAll();
        }
        if (ambientSnowView != null) {
            ambientSnowView.shakeOff(-85f);
        }
        if (sheetContainerView != null && snowObstacleLayoutListener != null) {
            android.view.ViewTreeObserver vto = sheetContainerView.getViewTreeObserver();
            if (vto.isAlive()) {
                vto.removeOnGlobalLayoutListener(snowObstacleLayoutListener);
            }
            snowObstacleLayoutListener = null;
        }
        resetHostDepthImmediate();
        if (sheetContainerView != null) {
            MotionBlurTransitionHelper.setBlurSafe(sheetContainerView, 0f);
            MotionBlurTransitionHelper.restoreHardwareLayer(sheetContainerView);
        }
        try {
            super.dismiss();
        } catch (Throwable ignored) {
        }
    }

    public void dismissInstant() {
        if (isDismissing) {
            return;
        }
        isDismissing = true;
        if (activeAnimator != null) {
            activeAnimator.cancel();
            activeAnimator = null;
        }
        if (riseSpring != null) {
            riseSpring.cancel();
            riseSpring = null;
        }
        finishDismissImmediate();
    }

    /**
     * Original KGPT Sentinel Warning Backdrop: clean dark scrim with a subtle theme-error
     * bottom horizon glow and a single damped caution ring (zero continuous loop).
     */
    private static final class SentinelVignetteView extends View {

        private final Paint scrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint horizonPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int errorRgb;

        private int cachedW = -1;
        private int cachedH = -1;
        private float alphaProgress = 0f;
        private float ringProgress = 0f;

        private ValueAnimator anim;

        SentinelVignetteView(Context context, int errorColor) {
            super(context);
            this.errorRgb = errorColor & 0x00FFFFFF;
            setClickable(true);
            setFocusable(false);
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(2.5f * context.getResources().getDisplayMetrics().density);
        }

        private void ensureHorizonShader(int w, int h) {
            if (w <= 0 || h <= 0 || (w == cachedW && h == cachedH)) return;
            cachedW = w;
            cachedH = h;
            float radius = Math.max(w, h) * 0.65f;
            horizonPaint.setShader(new RadialGradient(
                    w * 0.5f, h * 0.95f, radius,
                    new int[]{(0x55 << 24) | errorRgb, (0x1E << 24) | errorRgb, Color.TRANSPARENT},
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP));
        }

        void playEnter(boolean reduceMotion) {
            stopAll();
            if (reduceMotion) {
                alphaProgress = 1f;
                ringProgress = 1f;
                invalidate();
                return;
            }
            alphaProgress = 0f;
            ringProgress = 0f;
            anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(520L);
            anim.setInterpolator(MotionSystem.M3_EMPHASIZED_DECEL);
            anim.addUpdateListener(a -> {
                float f = a.getAnimatedFraction();
                alphaProgress = Math.min(1f, f / 0.45f);
                ringProgress = f;
                invalidate();
            });
            anim.start();
        }

        void playExit() {
            stopAll();
            final float startA = alphaProgress;
            anim = ValueAnimator.ofFloat(1f, 0f);
            anim.setDuration(CLOSE_DURATION_MS);
            anim.setInterpolator(MotionSystem.M3_STANDARD);
            anim.addUpdateListener(a -> {
                alphaProgress = startA * (float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        void stopAll() {
            if (anim != null) {
                anim.cancel();
                anim = null;
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            stopAll();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0 || alphaProgress <= 0.005f) return;

            ensureHorizonShader(w, h);

            scrimPaint.setColor(Color.argb(Math.round(148 * alphaProgress), 6, 8, 12));
            canvas.drawRect(0f, 0f, w, h, scrimPaint);

            horizonPaint.setAlpha(Math.round(255 * alphaProgress));
            canvas.drawRect(0f, 0f, w, h, horizonPaint);

            if (ringProgress > 0.01f && ringProgress < 0.99f) {
                float maxR = w * 0.62f;
                float r = w * 0.14f + (maxR - w * 0.14f) * ringProgress;
                int ringAlpha = Math.round(120 * (1f - ringProgress) * alphaProgress);
                ringPaint.setColor((ringAlpha << 24) | errorRgb);
                canvas.drawCircle(w * 0.5f, h * 0.82f, r, ringPaint);
            }
        }
    }
}
