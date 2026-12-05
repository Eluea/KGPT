/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;

import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * High-performance, zero-allocation 3D Winter Mode overlay featuring:
 * - 3 Depth-of-field parallax layers (Far micro-snow, Mid rotating 6-branch crystals, Foreground soft Bokeh)
 * - Dynamic Material You ice tinting + subtle top frost aurora vignette
 * - Smooth melt-out physics & velocity-driven scroll puff-off
 * - Interactive touch wind swirl/repulsion & gravity tilt / shake-to-dust-off sensor integration
 * - Strict visibility/window lifecycle management (0% CPU/sensor drain when hidden or paused)
 */
public class SnowfallView extends View implements SensorEventListener {

    private static final int LAYER_FAR = 0;
    private static final int LAYER_MID_CRYSTAL = 1;
    private static final int LAYER_NEAR_BOKEH = 2;

    private static final int FULL_FLAKE_COUNT = 185;
    private static final int AMBIENT_FLAKE_COUNT = 42;
    private static final float MELT_DURATION_SEC = 1.25f;
    private static final float RAMP_UP_TOGGLE_SEC = 4.4f;
    private static final float RAMP_UP_LAUNCH_SEC = 2.0f;
    private static final float DISSIPATE_DURATION_SEC = 4.6f;

    private final List<SnowFlake> flakes = new ArrayList<>();
    private final List<Rect> obstacles = new ArrayList<>();
    private final Random random = new Random();

    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint vignettePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private PorterDuffColorFilter snowColorFilter;
    private PorterDuffColorFilter iceTintColorFilter;

    private Bitmap crystalBitmap;
    private Bitmap bokehBitmap;

    private int baseSnowColor = Color.WHITE;
    private int iceAccentColor = 0xFFB3E5FC;
    private boolean isDarkTheme = true;
    private boolean ambientMode = false;

    private float density = 1f;
    private int width, height;
    private ValueAnimator animator;
    private long lastFrameNanos = 0L;

    // Gradual start / medium-long fade-out dissipation state
    private boolean spawningEnabled = true;
    private boolean dissipating = false;
    private float rampElapsedSec = 0f;
    private float rampDurationSec = RAMP_UP_LAUNCH_SEC;
    private float emissionIntensity = 1f;
    private float dissipateElapsedSec = 0f;
    private float dissipateAlphaMultiplier = 1f;
    private float vignetteAlphaMultiplier = 1f;
    private boolean pendingGradualTopStart = false;
    private boolean hostPaused = false;

    // Periodic winter wind gusts state
    private float gustCooldownSec = 4.5f;
    private float gustElapsedSec = 0f;
    private float gustDurationSec = 0f;
    private float gustPeakPxPerSec = 0f;
    private float currentGustPxPerSec = 0f;
    private float prevGustDirection = 1f;

    // Obstacle & scroll state
    private float shakeCooldownSec = 0f;
    private Rect dockObstacle = null;

    // Interactive touch wind vortex state
    private boolean fingerActive = false;
    private float fingerX, fingerY;
    private float fingerVx, fingerVy;
    private long lastFingerTimeMs = 0L;

    // Gravity tilt & shake sensor state
    private SensorManager sensorManager;
    private Sensor gravityOrAccelSensor;
    private boolean sensorRegistered = false;
    private float tiltWindPxPerSec = 0f;
    private long lastShakeMs = 0L;

    public SnowfallView(Context context) {
        this(context, null);
    }

    public SnowfallView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public SnowfallView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = Math.max(1f, context.getResources().getDisplayMetrics().density);
        dotPaint.setStyle(Paint.Style.FILL);

        try {
            sensorManager = (SensorManager) context.getApplicationContext().getSystemService(Context.SENSOR_SERVICE);
            if (sensorManager != null) {
                gravityOrAccelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY);
                if (gravityOrAccelSensor == null) {
                    gravityOrAccelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                }
            }
        } catch (Throwable ignored) {
        }

        ensureProceduralBitmaps();
        refreshThemeColors();
    }

    /**
     * Enables lightweight ambient snowfall (fewer flakes, no sensor registration)
     * ideal for FloatingBottomSheet overlays.
     */
    public void setAmbientMode(boolean ambient) {
        if (this.ambientMode != ambient) {
            this.ambientMode = ambient;
            if (ambient) {
                spawningEnabled = true;
                dissipating = false;
                emissionIntensity = 1f;
                dissipateAlphaMultiplier = 1f;
                vignetteAlphaMultiplier = 1f;
            }
            if (width > 0 && height > 0) {
                initFlakes();
            }
            syncRunningState();
        }
    }

    /**
     * Starts or resumes snowfall smoothly from zero/low density without bursting at once.
     *
     * @param fromUserToggle true when re-enabled interactively (starts gently from the top
     *                       over ~4.4s); false for initial launch settle (~2.0s).
     */
    public void startGradually(boolean fromUserToggle) {
        boolean wasHidden = getVisibility() != VISIBLE;
        spawningEnabled = true;
        dissipating = false;
        dissipateElapsedSec = 0f;
        rampDurationSec = fromUserToggle ? RAMP_UP_TOGGLE_SEC : RAMP_UP_LAUNCH_SEC;

        if (wasHidden || dissipateAlphaMultiplier <= 0.12f) {
            emissionIntensity = fromUserToggle ? 0.04f : 0.28f;
            vignetteAlphaMultiplier = fromUserToggle ? 0f : 0.45f;
            dissipateAlphaMultiplier = 1f;
            rampElapsedSec = fromUserToggle ? 0f : (rampDurationSec * 0.25f);
            pendingGradualTopStart = fromUserToggle;
            if (width > 0 && height > 0 && fromUserToggle) {
                retireAllForTopEntry();
            }
        } else {
            // Re-enabled mid-dissipation: pick up smoothly from remaining visibility
            float curLevel = Math.max(0.06f, Math.min(1f, emissionIntensity * dissipateAlphaMultiplier));
            dissipateAlphaMultiplier = 1f;
            emissionIntensity = curLevel;
            rampElapsedSec = rampDurationSec * (float) Math.sqrt(curLevel);
            pendingGradualTopStart = false;
            int activeLimit = Math.max(1, Math.round(flakes.size() * curLevel));
            for (int i = 0, n = flakes.size(); i < n; i++) {
                SnowFlake f = flakes.get(i);
                if (f.retired && i >= activeLimit) {
                    placeAtStaggeredTop(f, 0.35f);
                } else {
                    f.retired = false;
                }
            }
        }

        if (getVisibility() != VISIBLE) {
            setVisibility(VISIBLE);
        }
        lastFrameNanos = System.nanoTime();
        syncRunningState();
    }

    /**
     * Stops spawning new snow at the top and lets existing flakes drift down, shrink,
     * and dissolve over a calm medium-long period (~4.6s) before hiding the view.
     */
    public void stopGradually() {
        if (getVisibility() != VISIBLE) {
            return;
        }
        spawningEnabled = false;
        dissipating = true;
        dissipateElapsedSec = 0f;
        syncRunningState();
    }

    private void retireAllForTopEntry() {
        for (int i = 0, n = flakes.size(); i < n; i++) {
            SnowFlake f = flakes.get(i);
            placeAtStaggeredTop(f, 0.45f);
            f.retired = i > 6;
        }
    }

    private void placeAtStaggeredTop(SnowFlake f, float heightFractionSpread) {
        configureFlake(f, f.layer, false);
        f.y = -f.sizePx - random.nextFloat() * Math.max(40f * density, height * heightFractionSpread);
        f.retired = false;
    }

    public void refreshThemeColors() {
        Context ctx = getContext();
        int nightFlags = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        isDarkTheme = (nightFlags == Configuration.UI_MODE_NIGHT_YES);

        int primary = MaterialColors.getColor(ctx, androidx.appcompat.R.attr.colorPrimary, 0xFF4285F4);
        int tertiary = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorTertiary, primary);

        if (isDarkTheme) {
            baseSnowColor = 0xFFF5FAFF;
            iceAccentColor = ColorUtils.blendARGB(0xFFFFFFFF, primary, 0.30f);
        } else {
            // Crisp glacier tones so snow stands out cleanly against light backgrounds
            baseSnowColor = ColorUtils.blendARGB(0xFF6E8EA8, primary, 0.22f);
            iceAccentColor = ColorUtils.blendARGB(0xFF4A789C, tertiary, 0.40f);
        }

        snowColorFilter = new PorterDuffColorFilter(baseSnowColor, PorterDuff.Mode.SRC_IN);
        iceTintColorFilter = new PorterDuffColorFilter(iceAccentColor, PorterDuff.Mode.SRC_IN);
        rebuildTopFrostShader();
        invalidate();
    }

    private void rebuildTopFrostShader() {
        if (width <= 0) return;
        float vignetteHeight = (ambientMode ? 44f : 76f) * density;
        int topAlpha = ambientMode ? (isDarkTheme ? 22 : 16) : (isDarkTheme ? 34 : 24);
        int topColor = ColorUtils.setAlphaComponent(iceAccentColor, topAlpha);
        int midColor = ColorUtils.setAlphaComponent(baseSnowColor, topAlpha / 3);
        vignettePaint.setShader(new LinearGradient(
                0f, 0f, 0f, vignetteHeight,
                new int[]{topColor, midColor, Color.TRANSPARENT},
                new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP
        ));
    }

    /**
     * Generates cached 64x64 procedural bitmaps for the 6-branch dendritic snow crystal
     * and the radial bokeh glow once in memory (0 KB APK size cost, ultra-fast GPU blitting).
     */
    private void ensureProceduralBitmaps() {
        if (crystalBitmap == null || crystalBitmap.isRecycled()) {
            int sz = 64;
            crystalBitmap = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(crystalBitmap);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(Color.WHITE);
            p.setStrokeCap(Paint.Cap.ROUND);

            float cx = sz * 0.5f;
            float cy = sz * 0.5f;
            float armLen = sz * 0.40f;

            // Soft center glow
            p.setStyle(Paint.Style.FILL);
            p.setAlpha(90);
            c.drawCircle(cx, cy, sz * 0.14f, p);

            p.setStyle(Paint.Style.STROKE);
            p.setAlpha(245);
            p.setStrokeWidth(2.6f);

            for (int i = 0; i < 6; i++) {
                c.save();
                c.rotate(i * 60f, cx, cy);
                // Main crystal branch
                c.drawLine(cx, cy, cx, cy - armLen, p);
                // Inner & outer V-chevrons
                p.setStrokeWidth(2.0f);
                float b1 = cy - armLen * 0.52f;
                c.drawLine(cx, b1, cx - armLen * 0.22f, b1 - armLen * 0.18f, p);
                c.drawLine(cx, b1, cx + armLen * 0.22f, b1 - armLen * 0.18f, p);

                float b2 = cy - armLen * 0.78f;
                c.drawLine(cx, b2, cx - armLen * 0.15f, b2 - armLen * 0.13f, p);
                c.drawLine(cx, b2, cx + armLen * 0.15f, b2 - armLen * 0.13f, p);
                p.setStrokeWidth(2.6f);
                c.restore();
            }
        }

        if (bokehBitmap == null || bokehBitmap.isRecycled()) {
            int sz = 64;
            bokehBitmap = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bokehBitmap);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            float r = sz * 0.5f;
            p.setShader(new RadialGradient(
                    r, r, r,
                    new int[]{0xEEFFFFFF, 0x77FFFFFF, 0x18FFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.42f, 0.78f, 1f},
                    Shader.TileMode.CLAMP
            ));
            c.drawCircle(r, r, r, p);
        }
    }

    @Override
    protected void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        refreshThemeColors();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        width = w;
        height = h;
        if (width > 0 && height > 0) {
            rebuildTopFrostShader();
            initFlakes();
            syncRunningState();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ensureProceduralBitmaps();
        syncRunningState();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopEngine();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        syncRunningState();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        syncRunningState();
    }

    public void setHostPaused(boolean paused) {
        if (this.hostPaused != paused) {
            this.hostPaused = paused;
            syncRunningState();
        }
    }

    private void syncRunningState() {
        boolean shouldRun = isAttachedToWindow()
                && !hostPaused
                && getVisibility() == VISIBLE
                && getWindowVisibility() == VISIBLE
                && width > 0
                && height > 0
                && !tn.eluea.kgpt.util.MotionSystem.shouldReduceMotion(getContext());
        if (shouldRun) {
            startEngine();
        } else {
            stopEngine();
        }
    }

    private void startEngine() {
        if (animator == null) {
            lastFrameNanos = System.nanoTime();
            animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(1000L);
            animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.setInterpolator(new LinearInterpolator());
            animator.addUpdateListener(a -> {
                long now = System.nanoTime();
                float dt = (now - lastFrameNanos) * 1e-9f;
                lastFrameNanos = now;
                if (dt <= 0f || dt > 0.05f) {
                    dt = 0.016f;
                }
                updateFlakes(dt);
                invalidate();
            });
            animator.start();
        }
        if (!ambientMode && !sensorRegistered && sensorManager != null && gravityOrAccelSensor != null) {
            try {
                sensorManager.registerListener(this, gravityOrAccelSensor, SensorManager.SENSOR_DELAY_UI);
                sensorRegistered = true;
            } catch (Throwable ignored) {
            }
        }
    }

    private void stopEngine() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        if (sensorRegistered && sensorManager != null) {
            try {
                sensorManager.unregisterListener(this);
            } catch (Throwable ignored) {
            }
            sensorRegistered = false;
        }
        fingerActive = false;
    }

    private void initFlakes() {
        flakes.clear();
        int count = ambientMode ? AMBIENT_FLAKE_COUNT : FULL_FLAKE_COUNT;
        // Draw Far first, then Mid Crystals, then Foreground Bokeh for natural painter's order
        int farCount = (int) (count * 0.54f);
        int midCount = (int) (count * 0.38f);
        int nearCount = Math.max(3, count - farCount - midCount);

        boolean randomY = !pendingGradualTopStart;
        for (int i = 0; i < farCount; i++) {
            flakes.add(configureFlake(new SnowFlake(), LAYER_FAR, randomY));
        }
        for (int i = 0; i < midCount; i++) {
            flakes.add(configureFlake(new SnowFlake(), LAYER_MID_CRYSTAL, randomY));
        }
        for (int i = 0; i < nearCount; i++) {
            flakes.add(configureFlake(new SnowFlake(), LAYER_NEAR_BOKEH, randomY));
        }
        if (pendingGradualTopStart) {
            retireAllForTopEntry();
            pendingGradualTopStart = false;
        }
    }

    private SnowFlake configureFlake(SnowFlake f, int layer, boolean randomY) {
        f.layer = layer;
        f.iceTinted = random.nextFloat() < 0.34f;
        f.phase = random.nextFloat() * 6.283f;
        f.vx = 0f;
        f.vy = 0f;
        f.landed = false;
        f.landedLifeSec = 0f;
        f.maxLandedLifeSec = 1f;
        f.retired = false;

        if (layer == LAYER_FAR) {
            f.sizePx = (2.0f + random.nextFloat() * 2.6f) * density;
            f.fallSpeedPx = (28f + random.nextFloat() * 34f) * density;
            f.baseWindPx = (-8f + random.nextFloat() * 16f) * density;
            f.swayAmpPx = (6f + random.nextFloat() * 10f) * density;
            f.swayFreq = 0.9f + random.nextFloat() * 0.9f;
            f.baseAlpha = 0.24f + random.nextFloat() * 0.24f;
            f.rotation = 0f;
            f.rotationSpeed = 0f;
        } else if (layer == LAYER_MID_CRYSTAL) {
            f.sizePx = (6.5f + random.nextFloat() * 6.5f) * density;
            f.fallSpeedPx = (58f + random.nextFloat() * 48f) * density;
            f.baseWindPx = (-16f + random.nextFloat() * 32f) * density;
            f.swayAmpPx = (12f + random.nextFloat() * 16f) * density;
            f.swayFreq = 1.1f + random.nextFloat() * 1.1f;
            f.baseAlpha = 0.55f + random.nextFloat() * 0.38f;
            f.rotation = random.nextFloat() * 360f;
            f.rotationSpeed = (-48f + random.nextFloat() * 96f);
        } else {
            // LAYER_NEAR_BOKEH
            f.sizePx = (14f + random.nextFloat() * 12f) * density;
            f.fallSpeedPx = (105f + random.nextFloat() * 58f) * density;
            f.baseWindPx = (-22f + random.nextFloat() * 44f) * density;
            f.swayAmpPx = (16f + random.nextFloat() * 20f) * density;
            f.swayFreq = 0.8f + random.nextFloat() * 0.8f;
            f.baseAlpha = ambientMode
                    ? (0.18f + random.nextFloat() * 0.16f)
                    : (0.26f + random.nextFloat() * 0.24f);
            f.rotation = 0f;
            f.rotationSpeed = 0f;
        }

        f.x = width > 0 ? random.nextFloat() * width : 0f;
        f.y = randomY && height > 0 ? random.nextFloat() * height : -f.sizePx - random.nextFloat() * 30f * density;
        return f;
    }

    private void recycleToTop(SnowFlake f) {
        if (!spawningEnabled) {
            f.retired = true;
            f.landed = false;
            return;
        }
        configureFlake(f, f.layer, false);
    }

    public void updateObstacles(List<Rect> newObstacles) {
        updateObstacles(newObstacles, this.dockObstacle);
    }

    public void updateObstacles(List<Rect> newObstacles, Rect globalDockRect) {
        obstacles.clear();
        int[] location = new int[2];
        getLocationInWindow(location);
        int dx = location[0];
        int dy = location[1];

        if (newObstacles != null) {
            for (Rect r : newObstacles) {
                if (r == null || r.width() <= 0 || r.height() <= 0) continue;
                Rect localRect = new Rect(r);
                localRect.offset(-dx, -dy);
                if (localRect.top > 12 * density && localRect.top < height - 6 * density) {
                    obstacles.add(localRect);
                }
            }
        }

        if (globalDockRect != null && globalDockRect.width() > 0) {
            Rect localDock = new Rect(globalDockRect);
            localDock.offset(-dx, -dy);
            this.dockObstacle = localDock;
            obstacles.add(localDock);
        }
    }

    public void shakeOff() {
        shakeOff(-75f * density);
    }

    /**
     * Scatters accumulated snow off obstacles with a realistic physical puff impulse.
     */
    public void shakeOff(float verticalImpulsePxPerSec) {
        shakeCooldownSec = 0.38f;
        for (SnowFlake f : flakes) {
            if (f.landed) {
                f.landed = false;
                f.vy = verticalImpulsePxPerSec * (0.5f + random.nextFloat() * 0.7f);
                f.vx = (-65f + random.nextFloat() * 130f) * density;
            }
        }
    }

    public void updateFinger(float x, float y, boolean active) {
        long now = android.os.SystemClock.uptimeMillis();
        if (active) {
            if (fingerActive && now > lastFingerTimeMs) {
                float dtSec = Math.max(0.004f, (now - lastFingerTimeMs) * 0.001f);
                fingerVx = (x - fingerX) / dtSec;
                fingerVy = (y - fingerY) / dtSec;
            } else {
                fingerVx = 0f;
                fingerVy = 0f;
            }
            fingerX = x;
            fingerY = y;
            fingerActive = true;
            lastFingerTimeMs = now;
        } else {
            fingerActive = false;
            fingerVx = 0f;
            fingerVy = 0f;
        }
    }

    private void updateFlakes(float dt) {
        if (width <= 0 || height <= 0) return;

        if (shakeCooldownSec > 0f) {
            shakeCooldownSec = Math.max(0f, shakeCooldownSec - dt);
        }

        // Smooth gradual acceleration & density ramp-up vs calm medium-long dissipation
        if (spawningEnabled) {
            if (emissionIntensity < 1f || vignetteAlphaMultiplier < 1f) {
                rampElapsedSec = Math.min(rampDurationSec, rampElapsedSec + dt);
                float t = Math.min(1f, rampElapsedSec / Math.max(0.2f, rampDurationSec));
                // Slow-start quadratic acceleration so snow enters delicately then builds up
                emissionIntensity = 0.04f + 0.96f * (t * t);
                vignetteAlphaMultiplier = Math.min(1f, t * 1.15f);
            } else {
                emissionIntensity = 1f;
                vignetteAlphaMultiplier = 1f;
            }
            dissipateAlphaMultiplier = 1f;
        } else if (dissipating) {
            dissipateElapsedSec += dt;
            float p = Math.min(1f, dissipateElapsedSec / DISSIPATE_DURATION_SEC);
            float easeFade = p * p * (3f - 2f * p);
            dissipateAlphaMultiplier = 1f - easeFade;
            vignetteAlphaMultiplier = 1f - Math.min(1f, p / 0.72f);

            if (p >= 1f) {
                dissipating = false;
                dissipateAlphaMultiplier = 0f;
                vignetteAlphaMultiplier = 0f;
                currentGustPxPerSec = 0f;
                gustDurationSec = 0f;
                stopEngine();
                setVisibility(GONE);
                return;
            }
        }

        // Periodic winter wind gusts with smooth envelope & gusty snow sweeps
        if (!ambientMode) {
            if (gustDurationSec > 0f) {
                gustElapsedSec += dt;
                float gt = gustElapsedSec / gustDurationSec;
                if (gt >= 1f) {
                    gustDurationSec = 0f;
                    currentGustPxPerSec = 0f;
                    gustCooldownSec = 7.5f + random.nextFloat() * 6.5f;
                } else {
                    float env = (float) Math.pow(Math.sin(gt * Math.PI), 1.35);
                    currentGustPxPerSec = gustPeakPxPerSec * env;
                }
            } else if (spawningEnabled) {
                gustCooldownSec -= dt;
                if (gustCooldownSec <= 0f) {
                    gustDurationSec = 3.2f + random.nextFloat() * 1.6f;
                    gustElapsedSec = 0f;
                    float dir = (random.nextFloat() < 0.72f ? -prevGustDirection : prevGustDirection);
                    prevGustDirection = dir;
                    gustPeakPxPerSec = dir * (68f + random.nextFloat() * 62f) * density;
                }
            } else {
                currentGustPxPerSec *= Math.exp(-1.5f * dt);
            }
        }

        float speedScale = spawningEnabled
                ? (0.42f + 0.58f * Math.min(1f, (float) Math.sqrt(emissionIntensity)))
                : (0.78f + 0.22f * dissipateAlphaMultiplier);

        float touchRadius = 96f * density;
        float touchRadiusSq = touchRadius * touchRadius;
        float damping = (float) Math.exp(-3.4f * dt);
        int activeCap = Math.max(1, Math.round(flakes.size() * emissionIntensity));

        for (int i = 0, n = flakes.size(); i < n; i++) {
            SnowFlake f = flakes.get(i);

            if (f.retired) {
                if (spawningEnabled && i < activeCap && random.nextFloat() < dt * 2.4f) {
                    configureFlake(f, f.layer, false);
                    f.y = -f.sizePx - random.nextFloat() * 36f * density;
                }
                continue;
            }

            // Interactive touch wind vortex wakes up both falling and landed flakes
            if (fingerActive) {
                float dx = f.x - fingerX;
                float dy = f.y - fingerY;
                float distSq = dx * dx + dy * dy;
                if (distSq < touchRadiusSq && distSq > 1f) {
                    float dist = (float) Math.sqrt(distSq);
                    float falloff = 1f - (dist / touchRadius);
                    float radialPush = 260f * density * falloff;
                    f.vx += ((dx / dist) * radialPush + fingerVx * 0.22f * falloff) * dt * 8f;
                    f.vy += ((dy / dist) * radialPush + fingerVy * 0.22f * falloff) * dt * 8f;
                    if (f.landed) {
                        f.landed = false;
                    }
                }
            }

            if (f.landed) {
                boolean windSwept = Math.abs(currentGustPxPerSec) > 46f * density
                        && random.nextFloat() < dt * 0.55f;
                if (shakeCooldownSec > 0f || windSwept) {
                    f.landed = false;
                    if (windSwept) {
                        f.vx += currentGustPxPerSec * 0.58f;
                        f.vy -= (14f + random.nextFloat() * 24f) * density;
                    }
                } else {
                    boolean supported = false;
                    int checkY = (int) (f.y + 4f * density);
                    for (int j = 0, m = obstacles.size(); j < m; j++) {
                        Rect r = obstacles.get(j);
                        if (f.x >= r.left + 14f * density && f.x <= r.right - 14f * density
                                && Math.abs(f.y - r.top) <= 6f * density && r.contains((int) f.x, checkY)) {
                            supported = true;
                            break;
                        }
                    }
                    if (!supported) {
                        f.landed = false;
                    } else {
                        f.landedLifeSec -= dt * (dissipating ? 2.1f : 1f);
                        if (f.landedLifeSec <= 0f) {
                            recycleToTop(f);
                        }
                        continue;
                    }
                }
            }

            f.phase += f.swayFreq * dt;

            float parallaxFactor = (f.layer == LAYER_FAR) ? 0.45f : (f.layer == LAYER_MID_CRYSTAL ? 0.85f : 1.35f);
            float gustWind = currentGustPxPerSec * parallaxFactor;
            f.rotation = (f.rotation + (f.rotationSpeed + gustWind * 0.40f) * dt) % 360f;
            float swayVel = (float) Math.cos(f.phase) * f.swayAmpPx;

            f.x += (f.baseWindPx + swayVel + tiltWindPxPerSec * parallaxFactor + gustWind + f.vx) * dt;
            f.y += (f.fallSpeedPx * speedScale + f.vy) * dt;

            f.vx *= damping;
            f.vy *= damping;

            // Obstacle landing for Far & Mid layers (Foreground bokeh stays in front of camera)
            if (!obstacles.isEmpty() && shakeCooldownSec <= 0f && f.layer != LAYER_NEAR_BOKEH && f.vy >= -10f * density) {
                for (int j = 0, m = obstacles.size(); j < m; j++) {
                    Rect r = obstacles.get(j);
                    float pad = Math.min(26f * density, r.width() * 0.14f);
                    if (f.x >= r.left + pad && f.x <= r.right - pad
                            && f.y >= r.top - 2f * density && f.y <= r.top + 8f * density) {
                        f.y = r.top + (random.nextFloat() - 0.3f) * 2.5f * density;
                        f.vx = 0f;
                        f.vy = 0f;
                        f.landed = true;
                        f.maxLandedLifeSec = 4.5f + random.nextFloat() * 5.0f;
                        f.landedLifeSec = f.maxLandedLifeSec;
                        break;
                    }
                }
            }

            float margin = f.sizePx + 24f * density;
            if (f.y > height + margin) {
                recycleToTop(f);
            } else if (f.y < -margin * 2f) {
                f.y = -f.sizePx;
                f.vy = 0f;
            }
            if (f.x < -margin) {
                f.x = width + margin * 0.5f;
            } else if (f.x > width + margin) {
                f.x = -margin * 0.5f;
            }
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (width <= 0 || height <= 0) return;

        // 1. Subtle Top Frost Aurora Vignette
        int vigAlpha = Math.max(0, Math.min(255, Math.round(255f * vignetteAlphaMultiplier)));
        if (vigAlpha > 2) {
            vignettePaint.setAlpha(vigAlpha);
            float vignetteHeight = (ambientMode ? 44f : 76f) * density;
            canvas.drawRect(0f, 0f, width, vignetteHeight, vignettePaint);
        }

        // 2. Draw 3D Parallax Snow Layers
        float sublimateScale = dissipating ? (0.58f + 0.42f * dissipateAlphaMultiplier) : 1f;
        for (int i = 0, n = flakes.size(); i < n; i++) {
            SnowFlake f = flakes.get(i);
            if (f.retired) continue;

            float meltFactor = 1f;
            if (f.landed && f.landedLifeSec < MELT_DURATION_SEC) {
                meltFactor = Math.max(0f, f.landedLifeSec / MELT_DURATION_SEC);
            }

            int alpha = Math.min(255, Math.max(0,
                    (int) (f.baseAlpha * meltFactor * dissipateAlphaMultiplier * 255f)));
            if (alpha <= 2) continue;

            float effectiveSize = f.sizePx * sublimateScale * (f.landed ? (0.35f + 0.65f * meltFactor) : 1f);

            if (f.layer == LAYER_FAR) {
                dotPaint.setColor(f.iceTinted ? iceAccentColor : baseSnowColor);
                dotPaint.setAlpha(alpha);
                canvas.drawCircle(f.x, f.y, effectiveSize * 0.5f, dotPaint);
            } else if (f.layer == LAYER_MID_CRYSTAL && crystalBitmap != null) {
                bitmapPaint.setAlpha(alpha);
                bitmapPaint.setColorFilter(f.iceTinted ? iceTintColorFilter : snowColorFilter);
                float scale = effectiveSize / crystalBitmap.getWidth();
                canvas.save();
                canvas.translate(f.x, f.y);
                canvas.rotate(f.rotation);
                canvas.scale(scale, scale);
                canvas.drawBitmap(crystalBitmap, -crystalBitmap.getWidth() * 0.5f, -crystalBitmap.getHeight() * 0.5f, bitmapPaint);
                canvas.restore();
            } else if (bokehBitmap != null) {
                bitmapPaint.setAlpha(alpha);
                bitmapPaint.setColorFilter(f.iceTinted ? iceTintColorFilter : snowColorFilter);
                float scale = effectiveSize / bokehBitmap.getWidth();
                canvas.save();
                canvas.translate(f.x, f.y);
                canvas.scale(scale, scale);
                canvas.drawBitmap(bokehBitmap, -bokehBitmap.getWidth() * 0.5f, -bokehBitmap.getHeight() * 0.5f, bitmapPaint);
                canvas.restore();
            }
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event == null || event.values == null || event.values.length < 3) return;
        float gx = event.values[0];
        float gy = event.values[1];
        float gz = event.values[2];

        // Smooth low-pass filter on horizontal gravity tilt (device tilted right -> gx < 0 -> snow drifts right)
        float targetWind = Math.max(-75f * density, Math.min(75f * density, -gx * 12f * density));
        tiltWindPxPerSec = tiltWindPxPerSec * 0.88f + targetWind * 0.12f;

        // Gentle shake detection to dust snow off cards
        if (event.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
            double mag = Math.sqrt(gx * gx + gy * gy + gz * gz);
            long now = android.os.SystemClock.uptimeMillis();
            if (mag > 15.2 && (now - lastShakeMs) > 900L) {
                lastShakeMs = now;
                shakeOff(-110f * density);
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    private static final class SnowFlake {
        int layer;
        boolean iceTinted;
        float x, y;
        float vx, vy;
        float sizePx;
        float fallSpeedPx;
        float baseWindPx;
        float swayAmpPx;
        float swayFreq;
        float phase;
        float baseAlpha;
        float rotation;
        float rotationSpeed;
        boolean landed;
        boolean retired;
        float landedLifeSec;
        float maxLandedLifeSec;
    }
}
