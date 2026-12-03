/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.features.vision;

import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.text.TextUtils;

import java.util.Locale;

import tn.eluea.kgpt.SPManager;
import tn.eluea.kgpt.llm.LanguageModel;
import tn.eluea.kgpt.llm.LanguageModelField;
import tn.eluea.kgpt.provider.ConfigClient;
import tn.eluea.kgpt.provider.XposedConfigReader;

/**
 * Shared configuration and prerequisite validation for the Gboard Vision Lab feature.
 * Reads identically from SPManager (app UI) and XposedConfigReader (hooked Gboard IME).
 */
public final class VisionConfig {

    public static final String GBOARD_PACKAGE = "com.google.android.inputmethod.latin";

    // Config keys synced through ConfigClient / RemotePreferences / XposedConfigReader
    public static final String KEY_VISION_ENABLED = "gboard_vision_enabled";
    public static final String KEY_RESOLUTION_MODE = "gboard_vision_resolution";
    public static final String KEY_MAX_EDGE_PX = "gboard_vision_max_edge_px";
    public static final String KEY_WEBP_QUALITY = "gboard_vision_webp_quality";
    public static final String KEY_THINKING_LEVEL = "gboard_vision_thinking_level";
    public static final String KEY_TEXT_MODEL_OVERRIDE = "gboard_vision_text_model";
    public static final String KEY_IMAGE_MODEL_OVERRIDE = "gboard_vision_image_model";
    public static final String KEY_SAVE_GALLERY_LOCALLY = "gboard_vision_save_gallery";
    public static final String KEY_SMART_ROUTER_LLM_FALLBACK = "gboard_vision_router_llm_fallback";
    public static final String KEY_ROOT_WAS_GRANTED = "gboard_vision_root_was_granted";
    public static final String KEY_GEMINI_BASE_URL_FALLBACK = "https://generativelanguage.googleapis.com";

    // Resolution modes
    public static final String RES_AUTO = "auto";
    public static final String RES_LOW = "low";
    public static final String RES_MEDIUM = "medium";
    public static final String RES_HIGH = "high";

    // Thinking levels
    public static final String THINK_AUTO = "auto";
    public static final String THINK_MINIMAL = "minimal";
    public static final String THINK_LOW = "low";
    public static final String THINK_MEDIUM = "medium";

    // Curated active Gemini model families (kept generic in UI copy, explicit in API defaults)
    public static final String DEFAULT_TEXT_FAST_MODEL = "gemini-3.5-flash-lite";
    public static final String DEFAULT_TEXT_BALANCED_MODEL = "gemini-3.8-flash";
    public static final String DEFAULT_TEXT_FRONTIER_MODEL = "gemini-4-hydrogen";
    public static final String DEFAULT_IMAGE_MODEL = "gemini-nano-banana-2.1";
    public static final String FALLBACK_IMAGE_MODEL = "gemini-3.1-flash-lite-image";

    public static final int DEFAULT_MAX_EDGE_PX = 1280;
    public static final int DEFAULT_WEBP_QUALITY = 80;
    public static final int MIN_WEBP_QUALITY = 55;
    public static final int MAX_WEBP_QUALITY = 95;

    private VisionConfig() {
    }

    public enum EligibilityReason {
        ELIGIBLE,
        GBOARD_NOT_INSTALLED,
        HOOKED_OTHER_KEYBOARD,
        DEFAULT_IME_NOT_GBOARD
    }

    public static final class GboardEligibility {
        public final boolean eligible;
        public final EligibilityReason reason;
        public final String hookedPackage;
        public final String defaultImePackage;

        public GboardEligibility(boolean eligible, EligibilityReason reason,
                String hookedPackage, String defaultImePackage) {
            this.eligible = eligible;
            this.reason = reason;
            this.hookedPackage = hookedPackage != null ? hookedPackage : "";
            this.defaultImePackage = defaultImePackage != null ? defaultImePackage : "";
        }
    }

    public static GboardEligibility checkGboardEligibility(Context context) {
        boolean installed = isGboardInstalled(context);
        String hookedPkg = getHookedKeyboardPackage();
        String defaultImePkg = getActiveDefaultImePackage(context);

        if (!installed) {
            return new GboardEligibility(false, EligibilityReason.GBOARD_NOT_INSTALLED,
                    hookedPkg, defaultImePkg);
        }
        if (!TextUtils.isEmpty(hookedPkg) && !GBOARD_PACKAGE.equals(hookedPkg)) {
            return new GboardEligibility(false, EligibilityReason.HOOKED_OTHER_KEYBOARD,
                    hookedPkg, defaultImePkg);
        }
        if (!TextUtils.isEmpty(defaultImePkg) && !GBOARD_PACKAGE.equals(defaultImePkg)) {
            return new GboardEligibility(false, EligibilityReason.DEFAULT_IME_NOT_GBOARD,
                    hookedPkg, defaultImePkg);
        }
        return new GboardEligibility(true, EligibilityReason.ELIGIBLE, hookedPkg, defaultImePkg);
    }

    public static boolean isGboardInstalled(Context context) {
        if (context == null) return false;
        try {
            context.getPackageManager().getPackageInfo(GBOARD_PACKAGE, 0);
            return true;
        } catch (Throwable ignored) {
        }
        // Fallback for Android 11+ / Xiaomi HyperOS GET_INSTALLED_APPS restrictions:
        try {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) context.getSystemService(
                            Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                for (android.view.inputmethod.InputMethodInfo info : imm.getInputMethodList()) {
                    if (GBOARD_PACKAGE.equals(info.getPackageName())) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return GBOARD_PACKAGE.equals(getActiveDefaultImePackage(context))
                || GBOARD_PACKAGE.equals(getHookedKeyboardPackage());
    }

    public static String getHookedKeyboardPackage() {
        String pkg = getString(null, "module_activation_process", "");
        return pkg != null ? pkg.trim() : "";
    }

    public static String getActiveDefaultImePackage(Context context) {
        if (context == null) return "";
        try {
            String ime = Settings.Secure.getString(context.getContentResolver(),
                    Settings.Secure.DEFAULT_INPUT_METHOD);
            if (TextUtils.isEmpty(ime)) return "";
            int slash = ime.indexOf('/');
            return slash > 0 ? ime.substring(0, slash).trim() : ime.trim();
        } catch (Throwable t) {
            return "";
        }
    }

    public static boolean isGeminiKeyConfigured() {
        return !TextUtils.isEmpty(getGeminiApiKey());
    }

    public static String getGeminiApiKey() {
        try {
            if (SPManager.isReady()) {
                String k = SPManager.getInstance().getApiKey(LanguageModel.Gemini);
                if (!TextUtils.isEmpty(k)) {
                    return k.trim();
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            String k = XposedConfigReader.getString(
                    LanguageModel.Gemini.name() + "." + LanguageModelField.ApiKey, "");
            if (!TextUtils.isEmpty(k)) {
                return k.trim();
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    public static String getGeminiBaseUrl() {
        try {
            if (SPManager.isReady()) {
                String url = SPManager.getInstance().getBaseUrl(LanguageModel.Gemini);
                if (!TextUtils.isEmpty(url)) {
                    return url.trim();
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            String url = XposedConfigReader.getString(
                    LanguageModel.Gemini.name() + "." + LanguageModelField.BaseUrl,
                    LanguageModel.Gemini.getDefault(LanguageModelField.BaseUrl));
            if (!TextUtils.isEmpty(url)) {
                return url.trim();
            }
        } catch (Throwable ignored) {
        }
        return KEY_GEMINI_BASE_URL_FALLBACK;
    }

    public static String getConfiguredGeminiSubModel() {
        try {
            if (SPManager.isReady()) {
                String sub = SPManager.getInstance().getSubModel(LanguageModel.Gemini);
                if (!TextUtils.isEmpty(sub)) {
                    return sub.trim();
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            String sub = XposedConfigReader.getString(
                    LanguageModel.Gemini.name() + "." + LanguageModelField.SubModel,
                    LanguageModel.Gemini.getDefault(LanguageModelField.SubModel));
            if (!TextUtils.isEmpty(sub)) {
                return sub.trim();
            }
        } catch (Throwable ignored) {
        }
        return DEFAULT_TEXT_BALANCED_MODEL;
    }

    public static boolean isVisionEnabled(Context context) {
        return getBoolean(context, KEY_VISION_ENABLED, true);
    }

    public static void setVisionEnabled(boolean enabled) {
        putBoolean(KEY_VISION_ENABLED, enabled);
    }

    public static boolean isFeatureReadyForTrigger(Context context) {
        if (context == null || !GBOARD_PACKAGE.equals(context.getPackageName())) {
            return false;
        }
        return isVisionEnabled(context) && isGeminiKeyConfigured();
    }

    public static String getResolutionMode(Context context) {
        String mode = getString(context, KEY_RESOLUTION_MODE, RES_AUTO);
        if (RES_LOW.equals(mode) || RES_MEDIUM.equals(mode) || RES_HIGH.equals(mode)) {
            return mode;
        }
        return RES_AUTO;
    }

    public static void setResolutionMode(String mode) {
        if (!RES_LOW.equals(mode) && !RES_MEDIUM.equals(mode) && !RES_HIGH.equals(mode)) {
            mode = RES_AUTO;
        }
        putString(KEY_RESOLUTION_MODE, mode);
    }

    public static int getMaxEdgePx(Context context) {
        int val = getInt(context, KEY_MAX_EDGE_PX, DEFAULT_MAX_EDGE_PX);
        if (val < 720) return 720;
        if (val > 2048) return 2048;
        return val;
    }

    public static void setMaxEdgePx(int px) {
        int clamped = Math.max(720, Math.min(2048, px));
        putInt(KEY_MAX_EDGE_PX, clamped);
    }

    public static int getWebpQuality(Context context) {
        int val = getInt(context, KEY_WEBP_QUALITY, DEFAULT_WEBP_QUALITY);
        return Math.max(MIN_WEBP_QUALITY, Math.min(MAX_WEBP_QUALITY, val));
    }

    public static void setWebpQuality(int quality) {
        int clamped = Math.max(MIN_WEBP_QUALITY, Math.min(MAX_WEBP_QUALITY, quality));
        putInt(KEY_WEBP_QUALITY, clamped);
    }

    public static String getThinkingLevel(Context context) {
        String level = getString(context, KEY_THINKING_LEVEL, THINK_AUTO);
        if (THINK_MINIMAL.equals(level) || THINK_LOW.equals(level) || THINK_MEDIUM.equals(level)) {
            return level;
        }
        return THINK_AUTO;
    }

    public static void setThinkingLevel(String level) {
        if (!THINK_MINIMAL.equals(level) && !THINK_LOW.equals(level) && !THINK_MEDIUM.equals(level)) {
            level = THINK_AUTO;
        }
        putString(KEY_THINKING_LEVEL, level);
    }

    public static String getTextModelOverride(Context context) {
        String model = getString(context, KEY_TEXT_MODEL_OVERRIDE, "");
        return model != null ? model.trim() : "";
    }

    public static void setTextModelOverride(String model) {
        putString(KEY_TEXT_MODEL_OVERRIDE, model != null ? model.trim() : "");
    }

    public static String getImageModelOverride(Context context) {
        String model = getString(context, KEY_IMAGE_MODEL_OVERRIDE, "");
        return model != null ? model.trim() : "";
    }

    public static void setImageModelOverride(String model) {
        putString(KEY_IMAGE_MODEL_OVERRIDE, model != null ? model.trim() : "");
    }

    public static boolean isSaveGalleryLocally(Context context) {
        return getBoolean(context, KEY_SAVE_GALLERY_LOCALLY, true);
    }

    public static void setSaveGalleryLocally(boolean save) {
        putBoolean(KEY_SAVE_GALLERY_LOCALLY, save);
    }

    public static boolean isSmartRouterLlmFallback(Context context) {
        return getBoolean(context, KEY_SMART_ROUTER_LLM_FALLBACK, true);
    }

    public static void setSmartRouterLlmFallback(boolean enabled) {
        putBoolean(KEY_SMART_ROUTER_LLM_FALLBACK, enabled);
    }

    public static boolean wasRootEverGranted(Context context) {
        return getBoolean(context, KEY_ROOT_WAS_GRANTED, false);
    }

    public static void setRootEverGranted(boolean granted) {
        putBoolean(KEY_ROOT_WAS_GRANTED, granted);
    }

    /**
     * Resolves an effective Gemini API media resolution ("low", "medium", "high")
     * from either explicit user selection or smart "auto" heuristics.
     */
    public static String resolveEffectiveResolution(String configuredMode, String prompt, boolean isCropMode) {
        if (RES_LOW.equals(configuredMode) || RES_MEDIUM.equals(configuredMode) || RES_HIGH.equals(configuredMode)) {
            return configuredMode;
        }
        String p = prompt == null ? "" : prompt.trim().toLowerCase(Locale.ROOT);
        if (p.isEmpty()) {
            return isCropMode ? RES_MEDIUM : RES_MEDIUM;
        }
        // Dense text, numbers, OCR, code, tables, errors, invoices benefit from High detail.
        if (p.contains("table") || p.contains("code") || p.contains("error") || p.contains("stack")
                || p.contains("chart") || p.contains("graph") || p.contains("number") || p.contains("price")
                || p.contains("ocr") || p.contains("read all") || p.contains("exact")
                || p.contains("compare") || p.contains("detail") || p.contains("equation")
                || p.contains("جدول") || p.contains("كود") || p.contains("برمجة") || p.contains("خطأ")
                || p.contains("تفاصيل") || p.contains("تفصيل") || p.contains("فاتورة")
                || p.contains("سعر") || p.contains("ارقام") || p.contains("أرقام")
                || p.contains("استخرج النص") || p.contains("انسخ النص") || p.contains("معادلة")
                || p.contains("ترجم كل") || p.length() > 140) {
            return isCropMode && p.length() < 60 ? RES_MEDIUM : RES_HIGH;
        }
        // Quick lightweight questions use low tokens (or medium when whole screen is uncropped).
        if (p.contains("what is") || p.contains("summarize") || p.contains("summary")
                || p.contains("tldr") || p.contains("reply") || p.contains("color")
                || p.contains("ما هذا") || p.contains("ايه ده") || p.contains("لخص")
                || p.contains("اختصر") || p.contains("رد على") || p.contains("الرد المناسب")) {
            return isCropMode ? RES_LOW : RES_MEDIUM;
        }
        return RES_MEDIUM;
    }

    /**
     * Resolves the effective thinking level for text-vision requests.
     */
    public static String resolveEffectiveThinkingLevel(String configuredLevel, String effectiveResolution, String prompt) {
        if (THINK_MINIMAL.equals(configuredLevel) || THINK_LOW.equals(configuredLevel)
                || THINK_MEDIUM.equals(configuredLevel)) {
            return configuredLevel;
        }
        if (RES_HIGH.equals(effectiveResolution)) {
            return THINK_LOW;
        }
        String p = prompt == null ? "" : prompt.trim().toLowerCase(Locale.ROOT);
        if (p.contains("why") || p.contains("debug") || p.contains("solve") || p.contains("compare")
                || p.contains("لماذا") || p.contains("لماذا") || p.contains("حل") || p.contains("قارن")) {
            return THINK_LOW;
        }
        return THINK_MINIMAL;
    }

    private static boolean getBoolean(Context context, String key, boolean def) {
        try {
            if (SPManager.isReady()) {
                return SPManager.getInstance().getConfigClient().getBoolean(key, def);
            }
        } catch (Throwable ignored) {
        }
        try {
            return XposedConfigReader.getBoolean(key, def);
        } catch (Throwable ignored) {
        }
        return def;
    }

    private static void putBoolean(String key, boolean val) {
        try {
            if (SPManager.isReady()) {
                SPManager.getInstance().getConfigClient().putBoolean(key, val);
            }
        } catch (Throwable ignored) {
        }
    }

    private static int getInt(Context context, String key, int def) {
        try {
            if (SPManager.isReady()) {
                return SPManager.getInstance().getConfigClient().getInt(key, def);
            }
        } catch (Throwable ignored) {
        }
        try {
            return XposedConfigReader.getInt(key, def);
        } catch (Throwable ignored) {
        }
        return def;
    }

    private static void putInt(String key, int val) {
        try {
            if (SPManager.isReady()) {
                SPManager.getInstance().getConfigClient().putInt(key, val);
            }
        } catch (Throwable ignored) {
        }
    }

    private static String getString(Context context, String key, String def) {
        try {
            if (SPManager.isReady()) {
                ConfigClient client = SPManager.getInstance().getConfigClient();
                if (client != null) {
                    return client.getString(key, def);
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            return XposedConfigReader.getString(key, def);
        } catch (Throwable ignored) {
        }
        return def;
    }

    private static void putString(String key, String val) {
        try {
            if (SPManager.isReady()) {
                SPManager.getInstance().getConfigClient().putString(key, val);
            }
        } catch (Throwable ignored) {
        }
    }
}
