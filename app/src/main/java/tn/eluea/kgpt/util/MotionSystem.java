/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.util;

import android.animation.ValueAnimator;
import android.content.Context;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.animation.PathInterpolator;

import androidx.annotation.Nullable;

/**
 * KGPT Aero Kinetic Motion System — clean-room original physical motion constants
 * and accessibility / power-saver guards built on standard Android & Apache-2.0
 * Material 3 Expressive specifications.
 */
public final class MotionSystem {

    /** Material 3 Expressive Emphasized Decelerate (open Apache-2.0 spec). */
    public static final PathInterpolator M3_EMPHASIZED_DECEL =
            new PathInterpolator(0.05f, 0.70f, 0.10f, 1.00f);

    /** Material 3 Expressive Emphasized Accelerate (open Apache-2.0 spec). */
    public static final PathInterpolator M3_EMPHASIZED_ACCEL =
            new PathInterpolator(0.30f, 0.00f, 0.80f, 0.15f);

    /** Material 3 Standard spatial curve (open Apache-2.0 spec). */
    public static final PathInterpolator M3_STANDARD =
            new PathInterpolator(0.20f, 0.00f, 0.00f, 1.00f);

    /** Material 3 Standard Decelerate curve (open Apache-2.0 spec). */
    public static final PathInterpolator M3_STANDARD_DECEL =
            new PathInterpolator(0.00f, 0.00f, 0.00f, 1.00f);

    // KGPT original physical spring presets
    public static final float CAPSULE_SPRING_STIFFNESS = 640f;
    public static final float CAPSULE_SPRING_DAMPING = 0.86f;

    public static final float MODAL_SPRING_STIFFNESS = 380f;
    public static final float MODAL_SPRING_DAMPING = 0.82f;

    public static final float SHEET_SPRING_STIFFNESS = 420f;
    public static final float SHEET_SPRING_DAMPING = 0.84f;

    private MotionSystem() {
    }

    /**
     * Returns {@code true} when system animations are disabled, animator duration scale is zero,
     * or Battery Saver mode is active — signaling callers to skip continuous particles, 3D transforms,
     * and GPU blur in favor of instant/minimal state updates.
     */
    public static boolean shouldReduceMotion(@Nullable Context context) {
        if (!ValueAnimator.areAnimatorsEnabled()) {
            return true;
        }
        if (context == null) {
            return false;
        }
        try {
            float scale = Settings.Global.getFloat(
                    context.getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1.0f);
            if (scale <= 0.05f) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (pm != null && pm.isPowerSaveMode()) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }
}
