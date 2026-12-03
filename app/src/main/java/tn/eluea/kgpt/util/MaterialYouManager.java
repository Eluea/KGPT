/*
 * Copyright (c) 2025 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;
import android.view.ContextThemeWrapper;

import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.DynamicColorsOptions;

public class MaterialYouManager {
    private static volatile MaterialYouManager instance;

    public static final int DEFAULT_SEED_COLOR = 0xFF4285F4;

    private static final String PREF_NAME = "material_you_prefs";
    private static final String KEY_USE_WALLPAPER = "use_wallpaper";
    private static final String KEY_SEED_COLOR = "seed_color";
    private static final String KEY_ENABLED = "enabled";

    private static final int[] SEED_OVERLAYS_DARK = {
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedRed_Dark,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedOrange_Dark,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedAmber_Dark,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedYellow_Dark,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedLime_Dark,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedGreen_Dark,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedTeal_Dark,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedCyan_Dark,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedBlue_Dark,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedIndigo_Dark,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedPurple_Dark,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedPink_Dark
    };

    private static final int[] SEED_OVERLAYS_LIGHT = {
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedRed_Light,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedOrange_Light,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedAmber_Light,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedYellow_Light,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedLime_Light,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedGreen_Light,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedTeal_Light,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedCyan_Light,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedBlue_Light,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedIndigo_Light,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedPurple_Light,
            tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_SeedPink_Light
    };

    private final Context appContext;
    private volatile SharedPreferences prefs;

    private MaterialYouManager(Context context) {
        this.appContext = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        this.prefs = SafePrefs.get(this.appContext, PREF_NAME);
    }

    public static MaterialYouManager getInstance(Context context) {
        MaterialYouManager local = instance;
        if (local == null) {
            synchronized (MaterialYouManager.class) {
                local = instance;
                if (local == null) {
                    local = new MaterialYouManager(context);
                    instance = local;
                }
            }
        }
        return local;
    }

    /**
     * Lazily resolves credential-protected preferences so calls during Direct Boot
     * safely fall back to defaults without throwing or returning a null manager,
     * then automatically attach to real preferences once unlocked.
     */
    private SharedPreferences getPrefs() {
        SharedPreferences p = prefs;
        if (p == null) {
            p = SafePrefs.get(appContext, PREF_NAME);
            if (p != null) {
                prefs = p;
            }
        }
        return p;
    }

    private static boolean isNight(Context c) {
        int mask = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mask == Configuration.UI_MODE_NIGHT_YES;
    }

    private static int nearestSeedIndex(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        return Math.round(hsv[0] / 30f) % 12;
    }

    private static int nearestSeedOverlay(int color, boolean night) {
        int index = nearestSeedIndex(color);
        return (night ? SEED_OVERLAYS_DARK : SEED_OVERLAYS_LIGHT)[index];
    }

    public Context wrapContext(Context baseContext) {
        Context context = baseContext;
        if (isMaterialYouEnabled()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (isUseWallpaperSource()) {
                    context = DynamicColors.wrapContextIfAvailable(baseContext);
                } else {
                    try {
                        DynamicColorsOptions options = new DynamicColorsOptions.Builder()
                                .setContentBasedSource(getSeedColor())
                                .build();
                        context = DynamicColors.wrapContextIfAvailable(baseContext, options);
                    } catch (NoClassDefFoundError | NoSuchMethodError e) {
                        context = DynamicColors.wrapContextIfAvailable(baseContext);
                    }
                }
            } else {
                // API < 31 fallback: wrap context with nearest Light/Dark seed overlay
                if (!isUseWallpaperSource()) {
                    context = new ContextThemeWrapper(baseContext,
                            nearestSeedOverlay(getSeedColor(), isNight(baseContext)));
                }
            }
        }

        // Apply AMOLED overlay if needed
        if (isAmoledActive(baseContext)) {
            context = new ContextThemeWrapper(context, tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_AMOLED);
        }

        return context;
    }

    public int getSeedColor() {
        SharedPreferences p = getPrefs();
        return p != null ? p.getInt(KEY_SEED_COLOR, DEFAULT_SEED_COLOR) : DEFAULT_SEED_COLOR;
    }

    public void setSeedColor(int color) {
        SharedPreferences p = getPrefs();
        if (p != null) {
            p.edit().putInt(KEY_SEED_COLOR, color).apply();
        }
    }

    public boolean isUseWallpaperSource() {
        SharedPreferences p = getPrefs();
        return p == null || p.getBoolean(KEY_USE_WALLPAPER, true);
    }

    public void setUseWallpaperSource(boolean use) {
        SharedPreferences p = getPrefs();
        if (p != null) {
            p.edit().putBoolean(KEY_USE_WALLPAPER, use).apply();
        }
    }

    public boolean isMaterialYouEnabled() {
        SharedPreferences p = getPrefs();
        return p == null || p.getBoolean(KEY_ENABLED, true);
    }

    public void setMaterialYouEnabled(boolean enabled) {
        SharedPreferences p = getPrefs();
        if (p != null) {
            p.edit().putBoolean(KEY_ENABLED, enabled).apply();
        }
    }

    public void applyTheme(android.app.Activity activity) {
        if (activity == null) {
            return;
        }
        String className = activity.getClass().getName();
        // Trampoline/pure-translucent activities must keep their transparent window untouched
        if (className.endsWith(".ProcessTextActivity")) {
            return;
        }
        boolean isFloatingOverlay = className.endsWith(".TextActionsMenuActivity")
                || className.endsWith(".DialogActivity")
                || className.endsWith(".WebSearchActivity")
                || className.endsWith(".MediaShareActivity");

        if (isMaterialYouEnabled()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (isUseWallpaperSource()) {
                    DynamicColors.applyToActivityIfAvailable(activity);
                } else {
                    try {
                        DynamicColorsOptions options = new DynamicColorsOptions.Builder()
                                .setContentBasedSource(getSeedColor())
                                .build();
                        DynamicColors.applyToActivityIfAvailable(activity, options);
                    } catch (NoClassDefFoundError | NoSuchMethodError e) {
                        DynamicColors.applyToActivityIfAvailable(activity);
                    }
                }
            } else {
                // API < 31 fallback: apply nearest Light/Dark seed overlay
                if (!isUseWallpaperSource()) {
                    activity.getTheme().applyStyle(
                            nearestSeedOverlay(getSeedColor(), isNight(activity)), true);
                }
            }
        }

        // Apply full AMOLED overlay to full-screen activities, and translucent-safe AMOLED surfaces to floating overlays
        if (isFloatingOverlay) {
            if (isAmoledActive(activity)) {
                activity.getTheme().applyStyle(tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_AMOLED_Floating, true);
            }
        } else {
            checkAndApplyAmoledOverlay(activity);
        }
    }

    private static boolean isAmoledActive(Context context) {
        boolean isDarkPref = SafePrefs.getBoolean(context, "keyboard_gpt_ui", "theme_mode", false);
        boolean isAmoled = SafePrefs.getBoolean(context, "keyboard_gpt_ui", "amoled_mode", false);
        return isDarkPref && isNight(context) && isAmoled;
    }

    private void checkAndApplyAmoledOverlay(android.app.Activity activity) {
        if (isAmoledActive(activity)) {
            activity.getTheme().applyStyle(tn.eluea.kgpt.R.style.ThemeOverlay_KGPT_AMOLED, true);
        }
    }
}
