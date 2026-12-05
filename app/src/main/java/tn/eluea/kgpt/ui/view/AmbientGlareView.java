/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.ui.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Log;
import android.view.Choreographer;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import tn.eluea.kgpt.util.MotionSystem;

/**
 * Pure-Java OpenGL ES 2.0 Shape-Aware Ambient Glass Glare v3 View.
 * Adapts smoothly to both wide Update Hero cards and compact square Model cards,
 * deriving all colors dynamically from Material You palette tokens.
 */
public class AmbientGlareView extends FrameLayout implements TextureView.SurfaceTextureListener {

    private static final String TAG = "AmbientGlareView";

    public static final int STYLE_LINEAR_SWEEP = 0;
    public static final int STYLE_ORBITAL_RIM = 1;

    private static final String VERT_SHADER =
            "attribute vec2 aPos;\n" +
            "varying vec2 vUv;\n" +
            "void main() {\n" +
            "  vUv = aPos * 0.5 + 0.5;\n" +
            "  gl_Position = vec4(aPos, 0.0, 1.0);\n" +
            "}\n";

    // Shape-aware analytic SDF glass glare shader adapted for Material You Light & Dark surfaces.
    private static final String FRAG_SHADER =
            "precision highp float;\n" +
            "varying vec2 vUv;\n" +
            "uniform vec4 uMotion;     // progress, glowWidth(dp), intensity, softness\n" +
            "uniform vec4 uGlass;      // radius(dp), refraction, dispersion, depth\n" +
            "uniform vec2 uRes;        // surface size in dp\n" +
            "uniform float uBow;\n" +
            "uniform vec4 uEdge;       // edgeWear, ribbonWidth(dp), ribbonStrength, ambient\n" +
            "uniform vec4 uBlue;       // coolColor rgba\n" +
            "uniform vec4 uPink;       // crestColor rgba\n" +
            "uniform vec4 uOrange;     // frontColor rgba\n" +
            "uniform vec4 uBackground; // host surface rgb, a=1\n" +
            "uniform vec3 uMode;       // x: dirSign (+1 rtl, -1 ltr), y: lightGlass (0 dark, 1 light), z: styleMode (0 linear, 1 orbital)\n" +
            "\n" +
            "float gaussian(float x, float width) {\n" +
            "  return exp(-0.5 * x * x / max(width * width, 0.001));\n" +
            "}\n" +
            "\n" +
            "float sdRoundBox(vec2 p, vec2 b, float r) {\n" +
            "  vec2 q = abs(p) - b + vec2(r);\n" +
            "  return length(max(q, vec2(0.0))) + min(max(q.x, q.y), 0.0) - r;\n" +
            "}\n" +
            "\n" +
            "float depthCoord(vec2 p, vec2 hs, float r, float Rb, float bow) {\n" +
            "  float cy = max(hs.y - r, 0.0);\n" +
            "  float ty = max(abs(p.y) - cy, 0.0);\n" +
            "  float edgeX = hs.x - r + sqrt(max(r * r - ty * ty, 0.0));\n" +
            "  float s = clamp((edgeX - (hs.x - Rb)) / max(Rb, 0.001), 0.03, 1.0);\n" +
            "  float ax = abs(p.x);\n" +
            "  float inner = hs.x - Rb - ax;\n" +
            "  float dNear = inner < 0.0 ? (edgeX - ax) / s : Rb + inner;\n" +
            "  float b = bow * r * (1.0 - s) * smoothstep(0.0, max(Rb, 0.001), inner);\n" +
            "  return p.x >= 0.0 ? dNear - b : hs.x * 2.0 - (dNear + b);\n" +
            "}\n" +
            "\n" +
            "void main() {\n" +
            "  vec2 halfSize = max(uRes * 0.5, vec2(1.0));\n" +
            "  vec2 p = (vUv - vec2(0.5)) * uRes;\n" +
            "  p.x *= uMode.x;\n" +
            "\n" +
            "  float radius = clamp(uGlass.x, 0.0, min(halfSize.x, halfSize.y));\n" +
            "  float refraction = uGlass.y;\n" +
            "  float dispersion = uGlass.z;\n" +
            "  float depth = uGlass.w;\n" +
            "\n" +
            "  float d = sdRoundBox(p, halfSize, radius);\n" +
            "  float inside = 1.0 - smoothstep(-0.75, 0.75, d);\n" +
            "  float edgeDist = max(-d, 0.0);\n" +
            "  vec2 e = vec2(0.75, 0.0);\n" +
            "  vec2 n = vec2(\n" +
            "    sdRoundBox(p + e.xy, halfSize, radius) - sdRoundBox(p - e.xy, halfSize, radius),\n" +
            "    sdRoundBox(p + e.yx, halfSize, radius) - sdRoundBox(p - e.yx, halfSize, radius)\n" +
            "  );\n" +
            "  n = normalize(n + vec2(0.00001));\n" +
            "\n" +
            "  float prog = uMotion.x;\n" +
            "  float ignition = min(prog / 0.06, 1.0) * (1.0 - smoothstep(0.86, 1.0, prog));\n" +
            "  float glowWidth = max(uMotion.y, 8.0);\n" +
            "  float soft = uMotion.w;\n" +
            "\n" +
            "  float travel = clamp(prog / 0.88, 0.0, 1.0);\n" +
            "  float W = halfSize.x * 2.0;\n" +
            "  float frontDepth = travel * W;\n" +
            "  float rr = max(radius, 0.001);\n" +
            "  float Rb = clamp(rr * max(uEdge.x, 1.0), 1.0, halfSize.x);\n" +
            "\n" +
            "  float rw = max(uEdge.y, 0.5);\n" +
            "  float rimGlow = exp(-edgeDist / (5.0 + soft * 5.0));\n" +
            "  vec3 cool = uBlue.rgb * uBlue.a;\n" +
            "  vec3 rose = uPink.rgb * uPink.a;\n" +
            "  vec3 amber = uOrange.rgb * uOrange.a;\n" +
            "  float thickness = 0.5 + 0.5 * clamp(p.y / max(halfSize.y, 1.0), -1.0, 1.0);\n" +
            "\n" +
            "  vec3 finalCol;\n" +
            "  if (uMode.z > 0.5) {\n" +
            "    // Style 1 (Selected Model Card): Unbroken 360-deg seamless orbital perimeter ribbon + calm core aura\n" +
            "    float theta = atan(p.y, p.x * uMode.x + 0.0001);\n" +
            "    float phaseAng = prog * 6.2831853;\n" +
            "    float wave1 = pow(0.5 + 0.5 * cos(theta - phaseAng), 2.2);\n" +
            "    float trailLag = pow(0.5 + 0.5 * cos(theta - phaseAng + 0.58), 2.8) * 0.40;\n" +
            "    float wave2 = pow(0.5 + 0.5 * cos(theta - phaseAng - 3.1415926), 2.6) * 0.50;\n" +
            "    float sweepFactor = clamp(wave1 + trailLag + wave2, 0.0, 1.18);\n" +
            "    float orbitEnv = 0.42 + 0.72 * sweepFactor;\n" +
            "    float minHalf = min(halfSize.x, halfSize.y);\n" +
            "    float insetDist = max(edgeDist - 1.35, 0.0);\n" +
            "    float orbitBand = exp(-insetDist / (5.2 + soft * 3.8));\n" +
            "    float outerRibbon = gaussian(edgeDist - (1.65 + rw * 0.45), rw * 0.60 + soft * 1.4) * orbitEnv * uEdge.z;\n" +
            "    float crestRim = gaussian(edgeDist - (2.10 + rw * 0.55), rw * 1.05 + soft * 1.8) * (0.36 + 0.76 * wave1 + 0.30 * wave2) * uEdge.z;\n" +
            "    float splitAng = dispersion * (0.14 + 0.16 * orbitBand);\n" +
            "    float orbR = pow(0.5 + 0.5 * cos(theta - phaseAng - splitAng), 2.6) * orbitBand;\n" +
            "    float orbB = pow(0.5 + 0.5 * cos(theta - phaseAng + splitAng), 2.6) * orbitBand;\n" +
            "    vec2 coreUv = vec2(p.x, p.y) / max(minHalf * 0.72, 1.0);\n" +
            "    float coreRadial = exp(-dot(coreUv, coreUv) * 1.85);\n" +
            "    float coreBreath = 0.65 + 0.35 * sin(phaseAng);\n" +
            "    float fresnelRim = pow(rimGlow, 1.65) * depth;\n" +
            "    vec3 glow = cool * (uEdge.w + orbitBand * orbitEnv * 0.42);\n" +
            "    glow += cool * coreRadial * coreBreath * 0.12;\n" +
            "    glow += rose * coreRadial * (1.0 - 0.5 * coreBreath) * 0.06;\n" +
            "    glow += cool * outerRibbon * 0.78;\n" +
            "    glow += mix(rose, amber, 0.28 + 0.62 * wave1) * crestRim * 0.76;\n" +
            "    glow += amber * pow(0.5 + 0.5 * cos(theta - phaseAng), 4.0) * outerRibbon * 0.36;\n" +
            "    glow.r += orbR * dispersion * 0.24;\n" +
            "    glow.b += orbB * dispersion * 0.30;\n" +
            "    glow.g += pow(0.5 + 0.5 * cos(theta - phaseAng), 3.0) * orbitBand * dispersion * 0.08;\n" +
            "    glow += cool * fresnelRim * (0.18 + orbitEnv * 0.36);\n" +
            "    glow *= 0.86 + 0.14 * mix(1.0, thickness, depth);\n" +
            "    if (uMode.y >= 0.5) {\n" +
            "      // True inverted Dark-Ink Orbital Rim (for Dark Mode & AMOLED): deep velvety obsidian/jewel shadow sweep\n" +
            "      float interiorWash = clamp((uEdge.w * 1.15 + coreRadial * coreBreath * 0.08) * uMotion.z, 0.0, 0.16) * inside;\n" +
            "      vec3 col = mix(uBackground.rgb, mix(uBackground.rgb, cool, 0.16), interiorWash);\n" +
            "      vec3 shadowRimHue = mix(cool, rose, clamp(wave2 * 0.55 + (1.0 - wave1) * 0.35, 0.0, 1.0));\n" +
            "      float rimMix = clamp((outerRibbon * 0.80 + orbitBand * orbitEnv * 0.42 + fresnelRim * (0.20 + 0.32 * orbitEnv)) * uMotion.z, 0.0, 0.90) * inside;\n" +
            "      col = mix(col, shadowRimHue, rimMix);\n" +
            "      float darkCrestMix = clamp((crestRim * wave1 * 0.78 + outerRibbon * pow(wave1, 2.0) * 0.54) * uMotion.z, 0.0, 0.86) * inside;\n" +
            "      col = mix(col, amber, darkCrestMix);\n" +
            "      col.r = clamp(col.r - orbB * dispersion * 0.15 * orbitBand * inside, 0.0, 1.0);\n" +
            "      col.b = clamp(col.b - orbR * dispersion * 0.12 * orbitBand * inside, 0.0, 1.0);\n" +
            "      col *= 0.96 + 0.04 * mix(1.0, thickness, depth);\n" +
            "      finalCol = col;\n" +
            "    } else {\n" +
            "      vec3 scaledGlow = glow * uMotion.z;\n" +
            "      scaledGlow = (scaledGlow / (vec3(1.0) + scaledGlow * 0.35)) * inside;\n" +
            "      float glowAlpha = clamp(max(scaledGlow.r, max(scaledGlow.g, scaledGlow.b)), 0.0, 1.0);\n" +
            "      finalCol = scaledGlow + uBackground.rgb * (1.0 - glowAlpha);\n" +
            "    }\n" +
            "  } else {\n" +
            "    // Style 0 (Update Hero Card): Linear edge-aware glass scan beam\n" +
            "    float lens = refraction * rimGlow * min(10.0 + radius * 0.35, 0.18 * min(halfSize.x, halfSize.y));\n" +
            "    float Fr = depthCoord(p - n * lens * 0.35, halfSize, radius, Rb, uBow);\n" +
            "    float gx = frontDepth - Fr;\n" +
            "    float band = gaussian(gx, gx < 0.0 ? glowWidth * 0.45 : glowWidth);\n" +
            "    float wake = smoothstep(-glowWidth, glowWidth, frontDepth - depthCoord(p - n * lens, halfSize, radius, Rb, uBow));\n" +
            "    float wash = (band * 0.5 + wake * 0.60) * ignition;\n" +
            "    float ribbon = gaussian(edgeDist - rw * 0.5, rw * 0.55 + soft * 2.2) * band * ignition * uEdge.z;\n" +
            "    float topness = smoothstep(-0.15, 0.85, n.y);\n" +
            "    float crest = gaussian(edgeDist - rw * 0.65, rw * 1.1 + soft * 2.0) * band * topness * uEdge.z;\n" +
            "    float warm = gaussian(prog - 0.89, 0.10);\n" +
            "    float frontW = 7.0 + soft * 5.0;\n" +
            "    float front = gaussian(gx, frontW) * ignition;\n" +
            "    float split = dispersion * (3.0 + 5.0 * rimGlow);\n" +
            "    float frontR = gaussian(gx - split, frontW * 0.8) * ignition;\n" +
            "    float frontB = gaussian(gx + split, frontW * 0.8) * ignition;\n" +
            "    float fresnel = pow(rimGlow, 1.6) * depth;\n" +
            "    if (uMode.y < 0.5) {\n" +
            "      vec3 glow = cool * (uEdge.w + wash * 0.63);\n" +
            "      glow += cool * gaussian(p.y, halfSize.y * 0.6) * wake * ignition * 0.15;\n" +
            "      glow += cool * ribbon * 1.15;\n" +
            "      glow += rose * crest * ignition * 1.10;\n" +
            "      glow += mix(rose, amber, warm) * front * (0.25 + 0.75 * warm);\n" +
            "      glow.r += frontR * dispersion * 0.45;\n" +
            "      glow.b += frontB * dispersion * 0.55;\n" +
            "      glow.g += gaussian(gx, frontW * 0.5) * ignition * dispersion * 0.12;\n" +
            "      glow += cool * fresnel * (0.10 + band * 0.9) * ignition;\n" +
            "      glow *= 0.82 + 0.18 * mix(1.0, thickness, depth);\n" +
            "      glow = clamp(glow * uMotion.z, vec3(0.0), vec3(1.0)) * inside;\n" +
            "      float glowAlpha = max(glow.r, max(glow.g, glow.b));\n" +
            "      finalCol = glow + uBackground.rgb * (1.0 - glowAlpha);\n" +
            "    } else {\n" +
            "      // True inverted Dark-Ink Linear Glass Scan (for Dark Mode & AMOLED Hero Card)\n" +
            "      vec3 base = mix(uBackground.rgb, cool, clamp(uEdge.w * 1.4, 0.0, 0.14));\n" +
            "      float bodyMask = clamp((wash * 0.58 + wake * 0.22 * ignition) * uMotion.z, 0.0, 0.65) * inside;\n" +
            "      vec3 shadowTint = mix(cool, rose, clamp(crest * 0.65 + topness * 0.30, 0.0, 1.0));\n" +
            "      vec3 col = mix(base, shadowTint, bodyMask * 0.32);\n" +
            "      float edgeWeight = clamp((ribbon * 0.75 + crest * 0.85 + fresnel * (0.20 + band * 0.60) * ignition) * uMotion.z, 0.0, 0.86) * inside;\n" +
            "      float frontWeight = clamp(front * 0.44 * uMotion.z, 0.0, 0.40) * inside;\n" +
            "      col = mix(col, shadowTint, edgeWeight * 0.72);\n" +
            "      col = mix(col, amber, max(frontWeight, edgeWeight * (0.45 + 0.45 * warm)));\n" +
            "      col.r = clamp(col.r - frontB * dispersion * 0.12 * inside, 0.0, 1.0);\n" +
            "      col.b = clamp(col.b - frontR * dispersion * 0.10 * inside, 0.0, 1.0);\n" +
            "      col *= 0.95 + 0.05 * mix(1.0, thickness, depth);\n" +
            "      finalCol = col;\n" +
            "    }\n" +
            "  }\n" +
            "\n" +
            "  gl_FragColor = vec4(clamp(finalCol, 0.0, 1.0), 1.0);\n" +
            "}\n";

    private static final String FRAG_SHADER_CLEAN = FRAG_SHADER;

    private TextureView textureView;
    private FallbackCanvasView fallbackView;

    private volatile boolean active = true;
    private volatile boolean paused = false;
    private volatile boolean hostPaused = false;

    // Shape & motion configuration (all dimensions in dp)
    private volatile float radiusDp = 24f;
    private volatile float glowWidthDp = 48f;
    private volatile float ribbonWidthDp = 3f;
    private volatile float durationSec = 2.2f;
    private volatile float pauseSec = 1.2f;
    private volatile float intensity = 1.15f;
    private volatile float softness = 0.7f;
    private volatile float refraction = 0.6f;
    private volatile float dispersion = 0.5f;
    private volatile float depth = 0.7f;
    private volatile float bow = 0f;
    private volatile float edgeWear = 1.6f;
    private volatile float ribbonStrength = 1.0f;
    private volatile float ambient = 0.045f;
    private volatile boolean rtlSweep = true;
    private volatile boolean lightGlassMode = false;
    private volatile int motionStyle = STYLE_LINEAR_SWEEP;

    // Material You palette colors
    private final float[] cBg = new float[]{0.04f, 0.05f, 0.08f, 1f};
    private final float[] cCool = new float[]{0.25f, 0.52f, 0.96f, 1f};
    private final float[] cCrest = new float[]{0.78f, 0.45f, 0.96f, 1f};
    private final float[] cFront = new float[]{0.55f, 0.80f, 1.00f, 1f};

    private int intBg = 0xFF0A0D14;
    private int intCool = 0xFF4285F4;
    private int intCrest = 0xFFC58AF9;
    private int intFront = 0xFF8AB4F8;

    private volatile long sweepEpochMs = SystemClock.uptimeMillis();
    private GLRendererThread renderThread;
    private boolean frameCallbackScheduled = false;

    public AmbientGlareView(@NonNull Context context) {
        super(context);
        init(context);
    }

    public AmbientGlareView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public AmbientGlareView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(@NonNull Context context) {
        textureView = new TextureView(context);
        textureView.setSurfaceTextureListener(this);
        textureView.setOpaque(true);
        addView(textureView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        fallbackView = new FallbackCanvasView(context);
        fallbackView.setVisibility(View.GONE);
        addView(fallbackView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    public void setPaletteColors(@ColorInt int backgroundColor, @ColorInt int coolColor,
                                 @ColorInt int crestColor, @ColorInt int frontColor,
                                 boolean lightGlassMode) {
        this.intBg = backgroundColor;
        this.intCool = coolColor;
        this.intCrest = crestColor;
        this.intFront = frontColor;
        this.lightGlassMode = lightGlassMode;
        synchronized (cBg) {
            setRgba(cBg, backgroundColor);
            setRgba(cCool, coolColor);
            setRgba(cCrest, crestColor);
            setRgba(cFront, frontColor);
        }
        if (active) {
            setBackgroundColor(backgroundColor);
        }
        if (fallbackView != null) {
            fallbackView.setPalette(backgroundColor, coolColor, crestColor, frontColor, lightGlassMode);
        }
        if (renderThread != null) {
            renderThread.requestFrame(true);
        }
    }

    /**
     * Theme-inverted frosted glass palette derived from Material You tokens:
     * - Light Mode: Deep smoked dark glass (strong contrast against light screen)
     * - Dark Mode: Luminous frosted pearl-pastel glass (strong contrast against charcoal screen)
     * - AMOLED Mode: OLED-calibrated frosted silver-mist glass (high-chroma separation on #000000)
     */
    public static final class GlassPalette {
        public final int bg;
        public final int cool;
        public final int crest;
        public final int front;
        public final boolean lightGlassMode;
        public final int strokeColor;
        public final int badgeBg;
        public final int iconTint;
        public final int titleColor;
        public final int subtitleColor;
        public final int pillBg;
        public final int pillStroke;
        public final float scrimAlpha;

        private GlassPalette(int bg, int cool, int crest, int front, boolean lightGlassMode,
                             int strokeColor, int badgeBg, int iconTint, int titleColor,
                             int subtitleColor, int pillBg, int pillStroke, float scrimAlpha) {
            this.bg = bg;
            this.cool = cool;
            this.crest = crest;
            this.front = front;
            this.lightGlassMode = lightGlassMode;
            this.strokeColor = strokeColor;
            this.badgeBg = badgeBg;
            this.iconTint = iconTint;
            this.titleColor = titleColor;
            this.subtitleColor = subtitleColor;
            this.pillBg = pillBg;
            this.pillStroke = pillStroke;
            this.scrimAlpha = scrimAlpha;
        }
    }

    @NonNull
    public static GlassPalette resolveGlassPalette(@NonNull Context context, @NonNull View tokenHost) {
        int primary = com.google.android.material.color.MaterialColors.getColor(
                tokenHost, androidx.appcompat.R.attr.colorPrimary, 0xFF4285F4);
        int secondary = com.google.android.material.color.MaterialColors.getColor(
                tokenHost, com.google.android.material.R.attr.colorSecondary, primary);
        int tertiary = com.google.android.material.color.MaterialColors.getColor(
                tokenHost, com.google.android.material.R.attr.colorTertiary, primary);
        int primaryContainer = com.google.android.material.color.MaterialColors.getColor(
                tokenHost, com.google.android.material.R.attr.colorPrimaryContainer, primary);

        boolean darkMode = tn.eluea.kgpt.ui.main.BottomSheetHelper.isDarkMode(context);
        boolean amoledMode = darkMode && tn.eluea.kgpt.ui.main.BottomSheetHelper.isAmoledMode(context);
        int crestSrc = colorDiffers(tertiary, primary) ? tertiary : secondary;
        int frontSrc = colorDiffers(secondary, primary) ? secondary : primary;

        if (!darkMode) {
            int bg = clampHsl(ColorUtils.blendARGB(0xFF070A12, primaryContainer, 0.22f),
                    0f, 0.08f, 0f);
            int cool = clampHsl(primary, 0.60f, 0.78f, 0.55f);
            int crest = clampHsl(crestSrc, 0.60f, 0.78f, 0.55f);
            int front = ColorUtils.blendARGB(
                    clampHsl(frontSrc, 0.60f, 0.78f, 0.55f), Color.WHITE, 0.28f);
            int stroke = ColorUtils.setAlphaComponent(clampHsl(primary, 0.50f, 0.68f, 0.60f), 110);
            int badgeBg = ColorUtils.setAlphaComponent(
                    ColorUtils.blendARGB(cool, Color.WHITE, 0.35f), 52);
            int badgeComp = ColorUtils.compositeColors(badgeBg, bg);
            int iconTint = tn.eluea.kgpt.ui.main.BottomSheetHelper.ensureContrastingColor(
                    ColorUtils.blendARGB(Color.WHITE, cool, 0.32f), badgeComp);
            int titleColor = tn.eluea.kgpt.ui.main.BottomSheetHelper.ensureContrastingColor(
                    ColorUtils.blendARGB(Color.WHITE, cool, 0.14f), bg);
            int subtitleColor = ColorUtils.setAlphaComponent(
                    tn.eluea.kgpt.ui.main.BottomSheetHelper.ensureContrastingColor(0xFFE0E7F2, bg),
                    218);
            return new GlassPalette(
                    bg, cool, crest, front, false, stroke, badgeBg, iconTint, titleColor,
                    subtitleColor, 0x22FFFFFF, 0x38FFFFFF, 0.35f);
        }

        if (amoledMode) {
            int bg = clampHsl(ColorUtils.blendARGB(0xFFD0DAE8, primaryContainer, 0.56f),
                    0.72f, 0.78f, 0.38f);
            int cool = clampHsl(primary, 0.13f, 0.22f, 0.82f);
            int crest = clampHsl(crestSrc, 0.16f, 0.28f, 0.78f);
            int front = ColorUtils.blendARGB(
                    0xFF030509, clampHsl(frontSrc, 0.08f, 0.18f, 0.76f), 0.40f);
            int stroke = ColorUtils.setAlphaComponent(clampHsl(primary, 0.62f, 0.76f, 0.76f), 205);
            return buildInvertedLightPalette(primary, bg, cool, crest, front, stroke, 0.34f, 150, 26, 58);
        }

        int bg = clampHsl(ColorUtils.blendARGB(0xFFECF2F7, primaryContainer, 0.46f),
                0.82f, 0.88f, 0.26f);
        int cool = clampHsl(primary, 0.16f, 0.26f, 0.76f);
        int crest = clampHsl(crestSrc, 0.20f, 0.32f, 0.72f);
        int front = ColorUtils.blendARGB(
                0xFF04070D, clampHsl(frontSrc, 0.10f, 0.20f, 0.70f), 0.42f);
        int stroke = ColorUtils.setAlphaComponent(clampHsl(primary, 0.24f, 0.38f, 0.70f), 145);
        return buildInvertedLightPalette(primary, bg, cool, crest, front, stroke, 0.22f, 175, 24, 54);
    }

    private static GlassPalette buildInvertedLightPalette(
            int primary, int bg, int cool, int crest, int front, int stroke,
            float badgeBlend, int badgeAlpha, int pillBgAlpha, int pillStrokeAlpha) {
        int badgeBg = ColorUtils.setAlphaComponent(
                ColorUtils.blendARGB(Color.WHITE, bg, badgeBlend), badgeAlpha);
        int badgeComp = ColorUtils.compositeColors(badgeBg, bg);
        int deepInk = clampHsl(primary, 0.12f, 0.24f, 0.72f);
        int iconTint = tn.eluea.kgpt.ui.main.BottomSheetHelper.ensureContrastingColor(
                deepInk, badgeComp);
        int titleColor = tn.eluea.kgpt.ui.main.BottomSheetHelper.ensureContrastingColor(
                clampHsl(primary, 0.08f, 0.15f, 0.35f), bg);
        int subtitleColor = ColorUtils.setAlphaComponent(
                tn.eluea.kgpt.ui.main.BottomSheetHelper.ensureContrastingColor(
                        clampHsl(primary, 0.20f, 0.30f, 0.28f), bg),
                220);
        int pillBg = ColorUtils.setAlphaComponent(titleColor, pillBgAlpha);
        int pillStroke = ColorUtils.setAlphaComponent(titleColor, pillStrokeAlpha);
        return new GlassPalette(
                bg, cool, crest, front, true, stroke, badgeBg, iconTint, titleColor,
                subtitleColor, pillBg, pillStroke, 0f);
    }

    private static boolean colorDiffers(int a, int b) {
        return (a & 0x00FFFFFF) != (b & 0x00FFFFFF);
    }

    private static int clampHsl(@ColorInt int color, float minL, float maxL, float minSaturation) {
        float[] hsl = new float[3];
        ColorUtils.colorToHSL(color, hsl);
        hsl[1] = Math.max(hsl[1], minSaturation);
        hsl[2] = Math.max(minL, Math.min(maxL, hsl[2]));
        return ColorUtils.HSLToColor(hsl);
    }

    public void configureShape(float radiusDp, float glowWidthDp, float ribbonWidthDp,
                               float durationSec, float pauseSec, float edgeWear, float bow,
                               float intensity, float refraction, float dispersion, float depth,
                               float ribbonStrength, float ambient, boolean rtlSweep) {
        this.radiusDp = Math.max(0f, radiusDp);
        this.glowWidthDp = Math.max(8f, glowWidthDp);
        this.ribbonWidthDp = Math.max(0.5f, ribbonWidthDp);
        this.durationSec = Math.max(0.3f, durationSec);
        this.pauseSec = Math.max(0f, pauseSec);
        this.edgeWear = Math.max(1f, edgeWear);
        this.bow = Math.max(0f, Math.min(1f, bow));
        this.intensity = Math.max(0.1f, intensity);
        this.refraction = Math.max(0f, Math.min(1f, refraction));
        this.dispersion = Math.max(0f, Math.min(1f, dispersion));
        this.depth = Math.max(0f, Math.min(1f, depth));
        this.ribbonStrength = Math.max(0f, Math.min(2f, ribbonStrength));
        this.ambient = Math.max(0f, Math.min(0.35f, ambient));
        this.rtlSweep = rtlSweep;
        if (renderThread != null) {
            renderThread.requestFrame(true);
        }
    }

    public void setMotionStyle(int motionStyle) {
        this.motionStyle = motionStyle == STYLE_ORBITAL_RIM ? STYLE_ORBITAL_RIM : STYLE_LINEAR_SWEEP;
        if (fallbackView != null) {
            fallbackView.setOrbitalMode(this.motionStyle == STYLE_ORBITAL_RIM);
        }
        if (renderThread != null) {
            renderThread.requestFrame(true);
        }
    }

    public void triggerSweep() {
        sweepEpochMs = SystemClock.uptimeMillis();
        if (renderThread != null) {
            renderThread.requestFrame(true);
        }
    }

    public void setActive(boolean active) {
        this.active = active;
        setVisibility(active ? View.VISIBLE : View.GONE);
        if (active) {
            setBackgroundColor(intBg);
            sweepEpochMs = SystemClock.uptimeMillis();
        }
        updatePauseState(true);
    }

    public void stopLoop() {
        setActive(false);
    }

    public void onHostResume() {
        hostPaused = false;
        updatePauseState(true);
    }

    public void onHostPause() {
        hostPaused = true;
        updatePauseState(false);
    }

    private void updatePauseState(boolean forceFrameOnResume) {
        boolean visible = isAttachedToWindow()
                && getVisibility() == View.VISIBLE
                && getWindowVisibility() == View.VISIBLE;
        boolean shouldPause = !active || hostPaused || !visible;
        paused = shouldPause;

        if (!shouldPause) {
            if (textureView != null && textureView.isAvailable()
                    && renderThread == null
                    && (fallbackView == null || fallbackView.getVisibility() != View.VISIBLE)) {
                startRenderThread(textureView.getSurfaceTexture(), textureView.getWidth(), textureView.getHeight());
            }
            if (renderThread != null) {
                renderThread.setPaused(false);
                if (forceFrameOnResume) {
                    renderThread.requestFrame(true);
                }
            }
            if (fallbackView != null && fallbackView.getVisibility() == View.VISIBLE) {
                fallbackView.setActive(!MotionSystem.shouldReduceMotion(getContext()));
            }
            scheduleChoreographerLoop();
        } else {
            Choreographer.getInstance().removeFrameCallback(vsyncCallback);
            frameCallbackScheduled = false;
            if (!active) {
                stopRenderThread();
            } else if (renderThread != null) {
                renderThread.setPaused(true);
            }
            if (fallbackView != null) {
                fallbackView.setActive(false);
            }
        }
    }

    private static void setRgba(float[] out, @ColorInt int argb) {
        out[0] = Color.red(argb) / 255f;
        out[1] = Color.green(argb) / 255f;
        out[2] = Color.blue(argb) / 255f;
        out[3] = Color.alpha(argb) / 255f;
    }

    private final Choreographer.FrameCallback vsyncCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            frameCallbackScheduled = false;
            GLRendererThread rt = renderThread;
            if (!active || paused || rt == null || !isAttachedToWindow()) return;

            boolean moving = !MotionSystem.shouldReduceMotion(getContext());
            rt.requestFrame(false);
            if (moving) {
                scheduleChoreographerLoop();
            }
        }
    };

    private void scheduleChoreographerLoop() {
        if (active && !paused && !frameCallbackScheduled && isAttachedToWindow() && renderThread != null) {
            frameCallbackScheduled = true;
            Choreographer.getInstance().postFrameCallback(vsyncCallback);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updatePauseState(true);
    }

    @Override
    protected void onDetachedFromWindow() {
        Choreographer.getInstance().removeFrameCallback(vsyncCallback);
        frameCallbackScheduled = false;
        stopRenderThread();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        updatePauseState(visibility == View.VISIBLE);
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        updatePauseState(visibility == View.VISIBLE);
    }

    @Override
    public void onSurfaceTextureAvailable(@NonNull SurfaceTexture surface, int width, int height) {
        if (active) {
            startRenderThread(surface, width, height);
        }
    }

    @Override
    public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture surface, int width, int height) {
        if (renderThread != null) {
            renderThread.updateSize(width, height);
        }
    }

    @Override
    public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture surface) {
        stopRenderThread();
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(@NonNull SurfaceTexture surface) {
    }

    private void startRenderThread(@NonNull SurfaceTexture surface, int width, int height) {
        stopRenderThread();
        renderThread = new GLRendererThread(surface, width, height);
        renderThread.start();
        scheduleChoreographerLoop();
    }

    private void stopRenderThread() {
        if (renderThread != null) {
            renderThread.shutdown();
            renderThread = null;
        }
    }

    private void activateFallback() {
        post(() -> {
            if (textureView != null) {
                textureView.setVisibility(View.GONE);
            }
            if (fallbackView != null) {
                fallbackView.setVisibility(View.VISIBLE);
                fallbackView.setActive(active && !paused && !MotionSystem.shouldReduceMotion(getContext()));
            }
        });
    }

    private final class GLRendererThread extends Thread {
        private final SurfaceTexture surfaceTexture;
        private final Object lock = new Object();

        private int viewW;
        private int viewH;
        private boolean sizeDirty = true;
        private boolean threadPaused = false;
        private boolean frameRequested = true;
        private boolean forceFrame = true;
        private boolean running = true;

        private EGLDisplay eglDisplay = EGL14.EGL_NO_DISPLAY;
        private EGLContext eglContext = EGL14.EGL_NO_CONTEXT;
        private EGLSurface eglSurface = EGL14.EGL_NO_SURFACE;
        private int program = 0;
        private int vertShader = 0;
        private int fragShader = 0;
        private int vbo = 0;

        private int uMotionLoc = -1, uGlassLoc = -1, uResLoc = -1;
        private int uBowLoc = -1, uEdgeLoc = -1;
        private int uBlueLoc = -1, uPinkLoc = -1, uOrangeLoc = -1, uBgLoc = -1, uModeLoc = -1;

        private float lastProgRendered = -1f;

        private final float[] localBg = new float[4];
        private final float[] localCool = new float[4];
        private final float[] localCrest = new float[4];
        private final float[] localFront = new float[4];

        GLRendererThread(@NonNull SurfaceTexture surfaceTexture, int width, int height) {
            super("AmbientGlare-GL");
            this.surfaceTexture = surfaceTexture;
            this.viewW = Math.max(1, width);
            this.viewH = Math.max(1, height);
            this.threadPaused = AmbientGlareView.this.paused;
        }

        void updateSize(int w, int h) {
            synchronized (lock) {
                this.viewW = Math.max(1, w);
                this.viewH = Math.max(1, h);
                this.sizeDirty = true;
                this.forceFrame = true;
                this.frameRequested = true;
                lock.notifyAll();
            }
        }

        void setPaused(boolean p) {
            synchronized (lock) {
                this.threadPaused = p;
                if (!p) {
                    this.forceFrame = true;
                    this.frameRequested = true;
                }
                lock.notifyAll();
            }
        }

        void requestFrame(boolean force) {
            synchronized (lock) {
                if (force) this.forceFrame = true;
                this.frameRequested = true;
                lock.notifyAll();
            }
        }

        void shutdown() {
            synchronized (lock) {
                running = false;
                lock.notifyAll();
            }
            interrupt();
            if (Looper.myLooper() != Looper.getMainLooper()) {
                try {
                    join(50L);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        @Override
        public void run() {
            if (!initEglAndProgram()) {
                releaseGl();
                activateFallback();
                return;
            }
            try {
                while (true) {
                    int w;
                    int h;
                    boolean needViewport;
                    boolean forced;
                    synchronized (lock) {
                        while (running && (threadPaused || !frameRequested)) {
                            lock.wait(500L);
                        }
                        if (!running) break;
                        frameRequested = false;
                        forced = forceFrame;
                        forceFrame = false;
                        w = viewW;
                        h = viewH;
                        needViewport = sizeDirty;
                        sizeDirty = false;
                    }
                    renderFrame(w, h, needViewport, forced);
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } finally {
                releaseGl();
            }
        }

        private void renderFrame(int w, int h, boolean needViewport, boolean forced) {
            if (eglDisplay == EGL14.EGL_NO_DISPLAY || eglSurface == EGL14.EGL_NO_SURFACE) return;

            int rw = Math.max(1, Math.min(w, 640));
            int rh = Math.max(1, Math.min(h, 640));
            if (needViewport) {
                surfaceTexture.setDefaultBufferSize(rw, rh);
                GLES20.glViewport(0, 0, rw, rh);
            }

            boolean reduce = MotionSystem.shouldReduceMotion(getContext());
            int style = motionStyle;
            float prog;
            if (reduce) {
                prog = style == STYLE_ORBITAL_RIM ? 0.15f : 0.48f;
            } else {
                float elapsedSec = Math.max(0f, (SystemClock.uptimeMillis() - sweepEpochMs) / 1000f);
                float dur = durationSec;
                float cycle = dur + pauseSec;
                float phase = cycle > 0.001f ? (elapsedSec % cycle) : elapsedSec;
                float raw = Math.min(1f, Math.max(0f, phase / Math.max(dur, 0.001f)));
                // Orbital rim sweeps continuously without resting pause easing; linear scan uses ease-in-out
                prog = (style == STYLE_ORBITAL_RIM && pauseSec <= 0.01f)
                        ? raw
                        : (raw * raw * (3f - 2f * raw));
            }

            // Skip GPU work while resting in pause between sweeps unless dirty/forced
            if (!forced && !needViewport && style == STYLE_LINEAR_SWEEP
                    && prog >= 0.9999f && lastProgRendered >= 0.9999f) {
                return;
            }
            lastProgRendered = prog;

            float density = Math.max(1f, getResources().getDisplayMetrics().density);
            float resW = Math.max(1f, w / density);
            float resH = Math.max(1f, h / density);

            synchronized (cBg) {
                System.arraycopy(cBg, 0, localBg, 0, 4);
                System.arraycopy(cCool, 0, localCool, 0, 4);
                System.arraycopy(cCrest, 0, localCrest, 0, 4);
                System.arraycopy(cFront, 0, localFront, 0, 4);
            }

            GLES20.glUseProgram(program);
            GLES20.glUniform4f(uMotionLoc, prog, glowWidthDp, intensity, softness);
            GLES20.glUniform4f(uGlassLoc, radiusDp, refraction, dispersion, depth);
            GLES20.glUniform2f(uResLoc, resW, resH);
            GLES20.glUniform1f(uBowLoc, bow);
            GLES20.glUniform4f(uEdgeLoc, edgeWear, ribbonWidthDp, ribbonStrength, ambient);
            GLES20.glUniform4f(uBlueLoc, localCool[0], localCool[1], localCool[2], localCool[3]);
            GLES20.glUniform4f(uPinkLoc, localCrest[0], localCrest[1], localCrest[2], localCrest[3]);
            GLES20.glUniform4f(uOrangeLoc, localFront[0], localFront[1], localFront[2], localFront[3]);
            GLES20.glUniform4f(uBgLoc, localBg[0], localBg[1], localBg[2], 1.0f);
            GLES20.glUniform3f(uModeLoc, rtlSweep ? 1.0f : -1.0f, lightGlassMode ? 1.0f : 0.0f,
                    style == STYLE_ORBITAL_RIM ? 1.0f : 0.0f);

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            EGL14.eglSwapBuffers(eglDisplay, eglSurface);
        }

        private boolean initEglAndProgram() {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false;

            int[] version = new int[2];
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return false;

            int[] attribList = {
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                    EGL14.EGL_NONE
            };
            EGLConfig[] configs = new EGLConfig[1];
            int[] numConfigs = new int[1];
            if (!EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, 1, numConfigs, 0)
                    || numConfigs[0] <= 0) {
                return false;
            }

            int[] ctxAttribs = {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE};
            eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0);
            if (eglContext == null || eglContext == EGL14.EGL_NO_CONTEXT) return false;

            int[] surfAttribs = {EGL14.EGL_NONE};
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], surfaceTexture, surfAttribs, 0);
            if (eglSurface == null || eglSurface == EGL14.EGL_NO_SURFACE) return false;

            if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return false;

            vertShader = compileShader(GLES20.GL_VERTEX_SHADER, VERT_SHADER);
            fragShader = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAG_SHADER_CLEAN);
            if (fragShader == 0) {
                fragShader = compileShader(GLES20.GL_FRAGMENT_SHADER,
                        FRAG_SHADER_CLEAN.replace("precision highp float;", "precision mediump float;"));
            }
            if (vertShader == 0 || fragShader == 0) return false;

            program = GLES20.glCreateProgram();
            GLES20.glAttachShader(program, vertShader);
            GLES20.glAttachShader(program, fragShader);
            GLES20.glLinkProgram(program);

            int[] linked = new int[1];
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0);
            if (linked[0] == 0) {
                Log.e(TAG, "Program link failed: " + GLES20.glGetProgramInfoLog(program));
                return false;
            }
            GLES20.glUseProgram(program);

            FloatBuffer quad = ByteBuffer.allocateDirect(8 * 4)
                    .order(ByteOrder.nativeOrder())
                    .asFloatBuffer();
            quad.put(new float[]{-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f}).position(0);

            int[] bufs = new int[1];
            GLES20.glGenBuffers(1, bufs, 0);
            vbo = bufs[0];
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo);
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, 8 * 4, quad, GLES20.GL_STATIC_DRAW);

            int posLoc = GLES20.glGetAttribLocation(program, "aPos");
            GLES20.glEnableVertexAttribArray(posLoc);
            GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 0, 0);

            uMotionLoc = GLES20.glGetUniformLocation(program, "uMotion");
            uGlassLoc = GLES20.glGetUniformLocation(program, "uGlass");
            uResLoc = GLES20.glGetUniformLocation(program, "uRes");
            uBowLoc = GLES20.glGetUniformLocation(program, "uBow");
            uEdgeLoc = GLES20.glGetUniformLocation(program, "uEdge");
            uBlueLoc = GLES20.glGetUniformLocation(program, "uBlue");
            uPinkLoc = GLES20.glGetUniformLocation(program, "uPink");
            uOrangeLoc = GLES20.glGetUniformLocation(program, "uOrange");
            uBgLoc = GLES20.glGetUniformLocation(program, "uBackground");
            uModeLoc = GLES20.glGetUniformLocation(program, "uMode");
            return true;
        }

        private int compileShader(int type, String src) {
            int s = GLES20.glCreateShader(type);
            if (s == 0) return 0;
            GLES20.glShaderSource(s, src);
            GLES20.glCompileShader(s);
            int[] compiled = new int[1];
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, compiled, 0);
            if (compiled[0] == 0) {
                Log.w(TAG, "Shader compile error: " + GLES20.glGetShaderInfoLog(s));
                GLES20.glDeleteShader(s);
                return 0;
            }
            return s;
        }

        private void releaseGl() {
            try {
                if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                    if (program != 0) GLES20.glDeleteProgram(program);
                    if (vertShader != 0) GLES20.glDeleteShader(vertShader);
                    if (fragShader != 0) GLES20.glDeleteShader(fragShader);
                    if (vbo != 0) GLES20.glDeleteBuffers(1, new int[]{vbo}, 0);
                    if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface);
                    if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext);
                    EGL14.eglTerminate(eglDisplay);
                }
            } catch (Throwable ignored) {
            }
            program = 0;
            vertShader = 0;
            fragShader = 0;
            vbo = 0;
            eglSurface = EGL14.EGL_NO_SURFACE;
            eglContext = EGL14.EGL_NO_CONTEXT;
            eglDisplay = EGL14.EGL_NO_DISPLAY;
        }
    }

    private static final class FallbackCanvasView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Matrix shaderMatrix = new android.graphics.Matrix();
        private boolean active = false;
        private boolean orbitalMode = false;
        private boolean lightGlassMode = false;
        private int bg = 0xFF0A0D14;
        private int cool = 0xFF4285F4;
        private int crest = 0xFFC58AF9;
        private int front = 0xFF8AB4F8;
        private final long startMs = SystemClock.uptimeMillis();

        private int cachedW = -1;
        private int cachedH = -1;
        private boolean cachedLightGlass = false;
        private int cachedCool;
        private int cachedCrest;
        private int cachedFront;
        private android.graphics.RadialGradient cachedOrbitalRadial;
        private android.graphics.SweepGradient cachedOrbitalSweep;
        private LinearGradient cachedLinearSweep;

        FallbackCanvasView(Context context) {
            super(context);
        }

        private void invalidateShaderCache() {
            cachedW = -1;
            cachedH = -1;
            cachedOrbitalRadial = null;
            cachedOrbitalSweep = null;
            cachedLinearSweep = null;
        }

        private void ensureShaders(int w, int h) {
            if (cachedW == w && cachedH == h
                    && cachedLightGlass == lightGlassMode
                    && cachedCool == cool
                    && cachedCrest == crest
                    && cachedFront == front
                    && cachedOrbitalRadial != null
                    && cachedOrbitalSweep != null
                    && cachedLinearSweep != null) {
                return;
            }
            cachedW = w;
            cachedH = h;
            cachedLightGlass = lightGlassMode;
            cachedCool = cool;
            cachedCrest = crest;
            cachedFront = front;

            float cx = w * 0.5f;
            float cy = h * 0.46f;
            cachedOrbitalRadial = new android.graphics.RadialGradient(
                    cx, cy, Math.max(w, h) * 0.65f,
                    new int[]{ColorUtils.setAlphaComponent(cool, lightGlassMode ? 28 : 72),
                            ColorUtils.setAlphaComponent(crest, lightGlassMode ? 12 : 26), Color.TRANSPARENT},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP);

            cachedOrbitalSweep = new android.graphics.SweepGradient(
                    cx, h * 0.5f,
                    new int[]{Color.TRANSPARENT, ColorUtils.setAlphaComponent(cool, 165),
                            ColorUtils.setAlphaComponent(front, 210), ColorUtils.setAlphaComponent(crest, 130),
                            Color.TRANSPARENT},
                    new float[]{0f, 0.14f, 0.25f, 0.38f, 0.60f});

            cachedLinearSweep = new LinearGradient(
                    w * 0.25f, 0f,
                    -w * 0.25f, h,
                    new int[]{Color.TRANSPARENT, ColorUtils.setAlphaComponent(cool, 110),
                            ColorUtils.setAlphaComponent(crest, 140), ColorUtils.setAlphaComponent(front, 110),
                            Color.TRANSPARENT},
                    new float[]{0f, 0.3f, 0.5f, 0.7f, 1f},
                    Shader.TileMode.CLAMP);
        }

        void setPalette(int bg, int cool, int crest, int front, boolean lightGlassMode) {
            this.bg = bg;
            this.cool = cool;
            this.crest = crest;
            this.front = front;
            this.lightGlassMode = lightGlassMode;
            invalidateShaderCache();
            invalidate();
        }

        void setActive(boolean active) {
            this.active = active;
            invalidate();
        }

        void setOrbitalMode(boolean orbitalMode) {
            this.orbitalMode = orbitalMode;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            ensureShaders(w, h);
            canvas.drawColor(bg);
            if (orbitalMode) {
                float t = active ? ((SystemClock.uptimeMillis() - startMs) % 2800L) / 2800f : 0.25f;
                float cx = w * 0.5f;
                paint.setShader(cachedOrbitalRadial);
                canvas.drawRect(0f, 0f, w, h, paint);

                shaderMatrix.setRotate(t * 360f, cx, h * 0.5f);
                cachedOrbitalSweep.setLocalMatrix(shaderMatrix);
                paint.setShader(cachedOrbitalSweep);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(4f, w * 0.06f));
                canvas.drawRoundRect(0f, 0f, w, h, w * 0.2f, h * 0.2f, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setShader(null);
            } else {
                float t = active ? ((SystemClock.uptimeMillis() - startMs) % 3200L) / 3200f : 0.45f;
                float cx = w * (1.1f - 1.2f * t);
                shaderMatrix.setTranslate(cx, 0f);
                cachedLinearSweep.setLocalMatrix(shaderMatrix);
                paint.setShader(cachedLinearSweep);
                canvas.drawRect(0f, 0f, w, h, paint);
                paint.setShader(null);
            }
            if (active) {
                postInvalidateOnAnimation();
            }
        }
    }
}
