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
import android.annotation.SuppressLint;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import androidx.transition.ChangeBounds;
import androidx.transition.TransitionManager;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.tabs.TabLayout;

import java.util.WeakHashMap;

/**
 * KGPT Magnetic Capsule & Shared-Axis Z/X Glide Engine — 100% original KGPT navigation
 * choreography built on AndroidX {@link SpringAnimation} velocity-driven capsule deformation
 * and Material 3 Expressive Shared-Axis spatial transitions, with quantized GPU blur buckets
 * and full Reduced-Motion / Power-Saver support.
 */
public final class MotionBlurTransitionHelper {

    public interface SpringProgressListener {
        void onSpringX(float currentX);
    }

    private static final float PRESS_SCALE = 0.94f;
    private static final long BOUNDS_MORPH_MS = 200L;

    private static final long GLIDE_EXIT_MS = 110L;
    private static final long GLIDE_ENTER_MS = 260L;
    private static final float GLIDE_EXIT_DRIFT_DP = 24f;
    private static final float GLIDE_ENTER_DRIFT_DP = 28f;
    private static final float GLIDE_EXIT_SCALE = 0.975f;
    private static final float GLIDE_ENTER_SCALE = 0.985f;
    private static final float GLIDE_DEFOCUS_DP = 3f;

    private static final float BLUR_STEP_PX = 2.0f;
    private static final int MAX_BLUR_STEPS = 20;
    private static final RenderEffect[] BLUR_EFFECT_CACHE = new RenderEffect[MAX_BLUR_STEPS + 1];

    private static final WeakHashMap<View, SpringAnimation> ACTIVE_X_SPRINGS = new WeakHashMap<>();
    private static final WeakHashMap<View, SpringProgressListener> ACTIVE_X_LISTENERS = new WeakHashMap<>();

    private MotionBlurTransitionHelper() {
    }

    @SuppressLint("ClickableViewAccessibility")
    public static void attachTapSpring(@Nullable View trigger) {
        if (trigger == null) return;
        trigger.setOnTouchListener((v, event) -> {
            if (MotionSystem.shouldReduceMotion(v.getContext())) {
                return false;
            }
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                v.animate().cancel();
                v.animate()
                        .scaleX(PRESS_SCALE)
                        .scaleY(PRESS_SCALE)
                        .setDuration(80L)
                        .setInterpolator(MotionSystem.M3_STANDARD_DECEL)
                        .start();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                v.animate().cancel();
                springPropertyTo(v, DynamicAnimation.SCALE_X, 1f, 0.72f, 680f);
                springPropertyTo(v, DynamicAnimation.SCALE_Y, 1f, 0.72f, 680f);
            }
            return false;
        });
    }

    private static void springPropertyTo(View view, DynamicAnimation.ViewProperty property,
                                         float finalPos, float damping, float stiffness) {
        SpringAnimation anim = new SpringAnimation(view, property, finalPos);
        SpringForce force = new SpringForce(finalPos);
        force.setDampingRatio(damping);
        force.setStiffness(stiffness);
        anim.setSpring(force);
        anim.start();
    }

    public static void setBlurSafe(@Nullable View view, float blurPx) {
        if (view == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        if (MotionSystem.shouldReduceMotion(view.getContext())) {
            blurPx = 0f;
        }
        int step = blurPx <= 0.45f
                ? 0
                : Math.min(MAX_BLUR_STEPS, Math.max(1, Math.round(blurPx / BLUR_STEP_PX)));

        Object lastTag = view.getTag(tn.eluea.kgpt.R.id.tag_last_blur_step);
        if (lastTag instanceof Integer && ((Integer) lastTag) == step) {
            return;
        }
        view.setTag(tn.eluea.kgpt.R.id.tag_last_blur_step, step);

        try {
            if (step <= 0) {
                view.setRenderEffect(null);
            } else {
                RenderEffect cached = BLUR_EFFECT_CACHE[step];
                if (cached == null) {
                    float radius = step * BLUR_STEP_PX;
                    cached = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP);
                    BLUR_EFFECT_CACHE[step] = cached;
                }
                view.setRenderEffect(cached);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void promoteHardwareLayer(@Nullable View view) {
        if (view == null) return;
        if (view.getTag(tn.eluea.kgpt.R.id.tag_tab_prev_layer) == null) {
            view.setTag(tn.eluea.kgpt.R.id.tag_tab_prev_layer, view.getLayerType());
        }
        if (view.getLayerType() != View.LAYER_TYPE_HARDWARE) {
            view.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }
    }

    public static void restoreHardwareLayer(@Nullable View view) {
        if (view == null) return;
        Object prevTag = view.getTag(tn.eluea.kgpt.R.id.tag_tab_prev_layer);
        if (prevTag instanceof Integer) {
            view.setTag(tn.eluea.kgpt.R.id.tag_tab_prev_layer, null);
            int prev = (Integer) prevTag;
            if (view.getLayerType() != prev) {
                view.setLayerType(prev, null);
            }
        }
    }

    public static void cancelTabAnimator(@Nullable View view) {
        if (view == null) return;
        view.animate().cancel();
        Object tag = view.getTag(tn.eluea.kgpt.R.id.tag_tab_animator);
        if (tag instanceof ValueAnimator) {
            view.setTag(tn.eluea.kgpt.R.id.tag_tab_animator, null);
            ((ValueAnimator) tag).cancel();
        }
    }

    public static void animateSpringX(@Nullable View indicator, float targetX) {
        animateSpringX(indicator, targetX, null);
    }

    /**
     * KGPT Magnetic Capsule Glide: spring-drives the dock indicator to {@code targetX}
     * while applying subtle velocity-proportional horizontal capsule stretch.
     */
    public static void animateSpringX(@Nullable View indicator, float targetX,
                                      @Nullable SpringProgressListener progressListener) {
        if (indicator == null) return;
        indicator.animate().cancel();

        if (MotionSystem.shouldReduceMotion(indicator.getContext())) {
            SpringAnimation running = ACTIVE_X_SPRINGS.get(indicator);
            if (running != null) running.cancel();
            indicator.setX(targetX);
            indicator.setScaleX(1f);
            indicator.setScaleY(1f);
            if (progressListener != null) {
                progressListener.onSpringX(targetX);
            }
            return;
        }

        if (progressListener != null) {
            ACTIVE_X_LISTENERS.put(indicator, progressListener);
            progressListener.onSpringX(indicator.getX());
        } else {
            ACTIVE_X_LISTENERS.remove(indicator);
        }

        SpringAnimation existing = ACTIVE_X_SPRINGS.get(indicator);
        if (existing != null) {
            if (existing.getSpring() != null) {
                existing.getSpring().setDampingRatio(MotionSystem.CAPSULE_SPRING_DAMPING);
                existing.getSpring().setStiffness(MotionSystem.CAPSULE_SPRING_STIFFNESS);
            }
            existing.animateToFinalPosition(targetX);
            if (!existing.isRunning() && progressListener != null) {
                progressListener.onSpringX(targetX);
            }
            return;
        }

        SpringAnimation spring = new SpringAnimation(indicator, DynamicAnimation.X, targetX);
        SpringForce force = new SpringForce(targetX);
        force.setDampingRatio(MotionSystem.CAPSULE_SPRING_DAMPING);
        force.setStiffness(MotionSystem.CAPSULE_SPRING_STIFFNESS);
        spring.setSpring(force);
        spring.addUpdateListener((animation, value, velocity) -> {
            // Original KGPT liquid capsule stretch proportional to instantaneous velocity
            float stretch = Math.min(0.10f, Math.abs(velocity) / 4200f);
            indicator.setScaleX(1f + stretch);
            indicator.setScaleY(1f - stretch * 0.35f);

            SpringProgressListener l = ACTIVE_X_LISTENERS.get(indicator);
            if (l != null) {
                l.onSpringX(value);
            }
        });
        spring.addEndListener((animation, canceled, value, velocity) -> {
            indicator.setScaleX(1f);
            indicator.setScaleY(1f);
            SpringProgressListener l = ACTIVE_X_LISTENERS.get(indicator);
            if (l != null && !canceled) {
                l.onSpringX(value);
            }
        });
        ACTIVE_X_SPRINGS.put(indicator, spring);
        spring.start();
    }

    @NonNull
    public static ValueAnimator animateTabExit(@NonNull View view, float direction,
                                               @Nullable Runnable onComplete) {
        cancelTabAnimator(view);

        if (MotionSystem.shouldReduceMotion(view.getContext())) {
            ValueAnimator instant = ValueAnimator.ofFloat(0f, 1f);
            instant.setDuration(1L);
            if (onComplete != null) {
                onComplete.run();
            }
            return instant;
        }

        float density = view.getResources().getDisplayMetrics().density;
        float maxOffsetPx = GLIDE_EXIT_DRIFT_DP * density;
        float maxBlurPx = GLIDE_DEFOCUS_DP * density;
        float startX = view.getTranslationX();
        float targetX = -direction * maxOffsetPx;
        float startAlpha = view.getAlpha();

        promoteHardwareLayer(view);

        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(GLIDE_EXIT_MS);
        anim.setInterpolator(MotionSystem.M3_EMPHASIZED_ACCEL);
        view.setTag(tn.eluea.kgpt.R.id.tag_tab_animator, anim);

        anim.addUpdateListener(a -> {
            float f = a.getAnimatedFraction();
            float scale = 1f - (1f - GLIDE_EXIT_SCALE) * f;
            view.setTranslationX(startX + (targetX - startX) * f);
            view.setScaleX(scale);
            view.setScaleY(scale);
            view.setAlpha(startAlpha * (1f - f));
            setBlurSafe(view, maxBlurPx * f);
        });
        anim.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled = false;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
                if (view.getTag(tn.eluea.kgpt.R.id.tag_tab_animator) == animation) {
                    view.setTag(tn.eluea.kgpt.R.id.tag_tab_animator, null);
                }
                view.setScaleX(1f);
                view.setScaleY(1f);
                setBlurSafe(view, 0f);
                restoreHardwareLayer(view);
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (view.getTag(tn.eluea.kgpt.R.id.tag_tab_animator) == animation) {
                    view.setTag(tn.eluea.kgpt.R.id.tag_tab_animator, null);
                }
                view.setScaleX(1f);
                view.setScaleY(1f);
                if (!cancelled) {
                    setBlurSafe(view, 0f);
                    restoreHardwareLayer(view);
                    if (onComplete != null) {
                        onComplete.run();
                    }
                }
            }
        });
        anim.start();
        return anim;
    }

    public static void animateTabEnterOnPreDraw(@NonNull View view, float direction) {
        animateTabEnterOnPreDraw(view, direction, null);
    }

    public static void animateTabEnterOnPreDraw(@NonNull View view, float direction,
                                                @Nullable Runnable onEnd) {
        cancelTabAnimator(view);

        if (MotionSystem.shouldReduceMotion(view.getContext())) {
            view.setAlpha(1f);
            view.setTranslationX(0f);
            view.setScaleX(1f);
            view.setScaleY(1f);
            setBlurSafe(view, 0f);
            if (onEnd != null) onEnd.run();
            return;
        }

        float density = view.getResources().getDisplayMetrics().density;
        float startOffsetPx = direction * GLIDE_ENTER_DRIFT_DP * density;
        float maxBlurPx = GLIDE_DEFOCUS_DP * density;

        promoteHardwareLayer(view);
        view.setAlpha(0f);
        view.setTranslationX(startOffsetPx);
        view.setScaleX(GLIDE_ENTER_SCALE);
        view.setScaleY(GLIDE_ENTER_SCALE);
        setBlurSafe(view, maxBlurPx);

        Runnable startEnter = () -> {
            if (!view.isAttachedToWindow()) {
                view.setScaleX(1f);
                view.setScaleY(1f);
                setBlurSafe(view, 0f);
                restoreHardwareLayer(view);
                return;
            }
            cancelTabAnimator(view);
            promoteHardwareLayer(view);
            ValueAnimator enter = ValueAnimator.ofFloat(0f, 1f);
            enter.setDuration(GLIDE_ENTER_MS);
            enter.setInterpolator(MotionSystem.M3_EMPHASIZED_DECEL);
            view.setTag(tn.eluea.kgpt.R.id.tag_tab_animator, enter);

            enter.addUpdateListener(a -> {
                float f = a.getAnimatedFraction();
                float scale = GLIDE_ENTER_SCALE + (1f - GLIDE_ENTER_SCALE) * f;
                view.setTranslationX(startOffsetPx * (1f - f));
                view.setScaleX(scale);
                view.setScaleY(scale);
                view.setAlpha(f);
                setBlurSafe(view, maxBlurPx * (1f - f));
            });
            enter.addListener(new AnimatorListenerAdapter() {
                private boolean cancelled = false;

                @Override
                public void onAnimationCancel(Animator animation) {
                    cancelled = true;
                    if (view.getTag(tn.eluea.kgpt.R.id.tag_tab_animator) == animation) {
                        view.setTag(tn.eluea.kgpt.R.id.tag_tab_animator, null);
                    }
                    view.setScaleX(1f);
                    view.setScaleY(1f);
                    setBlurSafe(view, 0f);
                    restoreHardwareLayer(view);
                }

                @Override
                public void onAnimationEnd(Animator animation) {
                    if (view.getTag(tn.eluea.kgpt.R.id.tag_tab_animator) == animation) {
                        view.setTag(tn.eluea.kgpt.R.id.tag_tab_animator, null);
                    }
                    if (!cancelled) {
                        view.setTranslationX(0f);
                        view.setScaleX(1f);
                        view.setScaleY(1f);
                        view.setAlpha(1f);
                        setBlurSafe(view, 0f);
                        restoreHardwareLayer(view);
                        if (onEnd != null) {
                            onEnd.run();
                        }
                    }
                }
            });
            enter.start();
        };

        if (view.isAttachedToWindow() && view.isLaidOut() && view.getWidth() > 0) {
            startEnter.run();
        } else {
            OneShotPreDrawListener.add(view, startEnter);
        }
    }

    public static void attachToTabLayout(@Nullable TabLayout tabLayout) {
        if (tabLayout == null) return;
        tabLayout.setTabIndicatorAnimationMode(TabLayout.INDICATOR_ANIMATION_MODE_ELASTIC);

        Runnable wireChildren = () -> {
            if (tabLayout.getChildCount() <= 0) return;
            View first = tabLayout.getChildAt(0);
            if (!(first instanceof ViewGroup)) return;
            ViewGroup strip = (ViewGroup) first;
            for (int i = 0; i < strip.getChildCount(); i++) {
                attachTapSpring(strip.getChildAt(i));
            }
            strip.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
                @Override
                public void onChildViewAdded(View parent, View child) {
                    attachTapSpring(child);
                }

                @Override
                public void onChildViewRemoved(View parent, View child) {
                }
            });
        };

        wireChildren.run();
        tabLayout.post(wireChildren);
    }

    public static void attachToViewPager(@Nullable ViewPager2 viewPager, @Nullable TabLayout tabLayout) {
        attachToViewPager(viewPager, tabLayout, true);
    }

    public static void attachToViewPager(@Nullable ViewPager2 viewPager, @Nullable TabLayout tabLayout,
                                         boolean preloadOffscreen) {
        if (tabLayout != null) {
            attachToTabLayout(tabLayout);
        }
        if (viewPager == null) return;

        if (preloadOffscreen && viewPager.getOffscreenPageLimit() < 1) {
            viewPager.setOffscreenPageLimit(1);
        }

        final float density = viewPager.getResources().getDisplayMetrics().density;
        final float maxBlurPx = GLIDE_DEFOCUS_DP * density;

        viewPager.setPageTransformer((page, position) -> {
            if (MotionSystem.shouldReduceMotion(page.getContext())) {
                page.setAlpha(Math.abs(position) >= 1f ? 0f : 1f);
                page.setScaleX(1f);
                page.setScaleY(1f);
                page.setTranslationX(0f);
                setBlurSafe(page, 0f);
                return;
            }
            float absPos = Math.abs(position);
            if (absPos >= 1f) {
                page.setAlpha(0f);
                page.setScaleX(1f);
                page.setScaleY(1f);
                page.setTranslationX(0f);
                setBlurSafe(page, 0f);
                return;
            }
            if (absPos <= 0.015f) {
                page.setAlpha(1f);
                page.setScaleX(1f);
                page.setScaleY(1f);
                page.setTranslationX(0f);
                setBlurSafe(page, 0f);
                return;
            }

            float eased = MotionSystem.M3_STANDARD.getInterpolation(absPos);
            float scale = 1f - 0.025f * eased;
            page.setScaleX(scale);
            page.setScaleY(scale);
            page.setTranslationX(position * page.getWidth() * 0.05f);
            page.setAlpha(Math.max(0f, 1f - eased * 0.90f));
            setBlurSafe(page, maxBlurPx * eased);
        });
    }

    public static void runSequentialBlurTransition(@Nullable View target,
                                                   @Nullable ViewGroup layoutContainer,
                                                   @NonNull Runnable swapContentAction) {
        boolean reduce = (target != null && MotionSystem.shouldReduceMotion(target.getContext()))
                || (layoutContainer != null && MotionSystem.shouldReduceMotion(layoutContainer.getContext()));

        if (!reduce && layoutContainer != null) {
            TransitionManager.endTransitions(layoutContainer);
            ChangeBounds cb = new ChangeBounds();
            cb.setDuration(BOUNDS_MORPH_MS);
            cb.setInterpolator(MotionSystem.M3_EMPHASIZED_DECEL);
            TransitionManager.beginDelayedTransition(layoutContainer, cb);
        }

        swapContentAction.run();

        if (!reduce && target != null) {
            float density = target.getResources().getDisplayMetrics().density;
            target.animate().cancel();
            target.setAlpha(0.35f);
            target.setTranslationY(8f * density);
            target.setScaleX(0.985f);
            target.setScaleY(0.985f);
            target.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(240L)
                    .setInterpolator(MotionSystem.M3_EMPHASIZED_DECEL)
                    .start();
        }
    }

    public static void switchTabPanels(@Nullable ViewGroup layoutContainer,
                                       int selectedIndex,
                                       @NonNull View... panels) {
        if (panels.length == 0 || selectedIndex < 0 || selectedIndex >= panels.length) {
            return;
        }
        final View targetPanel = panels[selectedIndex];
        int previousIndex = -1;
        for (int i = 0; i < panels.length; i++) {
            if (panels[i] != null && panels[i].getVisibility() == View.VISIBLE) {
                previousIndex = i;
                break;
            }
        }

        if (previousIndex == selectedIndex && targetPanel != null) {
            targetPanel.setAlpha(1f);
            targetPanel.setTranslationX(0f);
            targetPanel.setScaleX(1f);
            targetPanel.setScaleY(1f);
            setBlurSafe(targetPanel, 0f);
            return;
        }

        if (layoutContainer != null && !MotionSystem.shouldReduceMotion(layoutContainer.getContext())) {
            TransitionManager.endTransitions(layoutContainer);
            ChangeBounds cb = new ChangeBounds();
            cb.setDuration(BOUNDS_MORPH_MS);
            cb.setInterpolator(MotionSystem.M3_EMPHASIZED_DECEL);
            TransitionManager.beginDelayedTransition(layoutContainer, cb);
        }

        for (int i = 0; i < panels.length; i++) {
            View p = panels[i];
            if (p != null) {
                cancelTabAnimator(p);
                setBlurSafe(p, 0f);
                restoreHardwareLayer(p);
                p.setVisibility(i == selectedIndex ? View.VISIBLE : View.GONE);
            }
        }

        if (targetPanel != null) {
            boolean isRtl = targetPanel.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            float dir = (previousIndex < 0 || selectedIndex > previousIndex) ? 1f : -1f;
            if (isRtl) dir = -dir;
            animateTabEnterOnPreDraw(targetPanel, dir);
        }
    }

    /**
     * Smoothly morphs the bounds of an expanding/shrinking container (e.g. a bottom sheet
     * switching from a compact loading spinner to loaded content) and reveals any newly
     * shown child using the same M3 Emphasized Deceleration curve as Add AI Provider.
     */
    public static void animateSheetBoundsChange(@Nullable ViewGroup layoutContainer,
                                                @Nullable View incomingView,
                                                @NonNull Runnable swapAction) {
        if (layoutContainer == null || MotionSystem.shouldReduceMotion(layoutContainer.getContext())) {
            swapAction.run();
            return;
        }
        TransitionManager.endTransitions(layoutContainer);
        ChangeBounds cb = new ChangeBounds();
        cb.setDuration(240L);
        cb.setInterpolator(MotionSystem.M3_EMPHASIZED_DECEL);
        TransitionManager.beginDelayedTransition(layoutContainer, cb);
        swapAction.run();
        revealIncomingView(incomingView);
    }

    /**
     * Reveals a newly shown sheet panel using M3 Emphasized Deceleration without starting
     * a nested TransitionManager transition (safe to pair with {@code FloatingBottomSheet.beginSmoothResizeTransition()}).
     */
    public static void revealIncomingView(@Nullable View incomingView) {
        if (incomingView == null) return;
        incomingView.animate().cancel();
        if (MotionSystem.shouldReduceMotion(incomingView.getContext())) {
            incomingView.setAlpha(1f);
            incomingView.setTranslationY(0f);
            incomingView.setScaleX(1f);
            incomingView.setScaleY(1f);
            return;
        }
        float density = incomingView.getResources().getDisplayMetrics().density;
        incomingView.setAlpha(0f);
        incomingView.setTranslationY(10f * density);
        incomingView.setScaleX(0.985f);
        incomingView.setScaleY(0.985f);
        incomingView.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(240L)
                .setInterpolator(MotionSystem.M3_EMPHASIZED_DECEL)
                .start();
    }
}
