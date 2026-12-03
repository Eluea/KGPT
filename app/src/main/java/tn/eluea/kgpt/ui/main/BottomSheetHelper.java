/*
 * Copyright (c) 2025 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
/*
 * Copyright (C) 2024-2025 Amr Aldeeb @Eluea
 * 
 * This file is part of KGPT - a fork of KeyboardGPT.
 * 
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * 
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 */
package tn.eluea.kgpt.ui.main;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import tn.eluea.kgpt.R;

/**
 * Helper class to apply consistent theming to Bottom Sheets
 * Handles Light, Dark, and AMOLED modes
 * Creates floating card-style bottom sheets
 */
public class BottomSheetHelper {

    private static final String PREF_NAME = "keyboard_gpt_ui";
    private static final String PREF_THEME = "theme_mode";
    private static final String PREF_AMOLED = "amoled_mode";

    /**
     * Apply theme to bottom sheet view
     * This applies the correct background color based on theme
     * 
     * @param context   The context
     * @param sheetView The root view of the bottom sheet
     */
    public static void applyTheme(Context context, View sheetView) {
        boolean isDarkMode = isDarkMode(context);
        boolean isAmoled = isAmoledMode(context);

        // Apply to container with rounded corners
        View container = sheetView.findViewById(R.id.bottom_sheet_container);
        if (container == null && sheetView.getId() == R.id.bottom_sheet_container) {
            container = sheetView;
        }

        if (container != null) {
            if (isDarkMode && isAmoled) {
                container.setBackgroundResource(R.drawable.bg_bottom_sheet_floating_amoled);
            } else {
                // Use the standard drawable which relies on ?attr/colorSurface
                // This ensures Material You dynamic colors work in both Light and Dark modes
                container.setBackgroundResource(R.drawable.bg_bottom_sheet_floating);
            }
        }

        // Automatically tint all Lottie animations in the bottom sheet to match the theme
        tintLottieViewsInHierarchy(context, sheetView);
    }

    private static void tintLottieViewsInHierarchy(Context context, View root) {
        if (root == null) return;

        int primaryColor = com.google.android.material.color.MaterialColors.getColor(context,
                androidx.appcompat.R.attr.colorPrimary, Color.WHITE);
        int primaryContainer = com.google.android.material.color.MaterialColors.getColor(context,
                com.google.android.material.R.attr.colorPrimaryContainer, primaryColor);
        int onPrimaryContainer = com.google.android.material.color.MaterialColors.getColor(context,
                com.google.android.material.R.attr.colorOnPrimaryContainer, primaryColor);
        onPrimaryContainer = ensureContrastingColor(onPrimaryContainer, primaryContainer);

        int tertiaryColor = com.google.android.material.color.MaterialColors.getColor(context,
                com.google.android.material.R.attr.colorTertiary, primaryColor);
        int tertiaryContainer = com.google.android.material.color.MaterialColors.getColor(context,
                com.google.android.material.R.attr.colorTertiaryContainer, primaryContainer);
        int onTertiaryContainer = com.google.android.material.color.MaterialColors.getColor(context,
                com.google.android.material.R.attr.colorOnTertiaryContainer, onPrimaryContainer);
        onTertiaryContainer = ensureContrastingColor(onTertiaryContainer, tertiaryContainer);

        int errorOuter = androidx.core.content.ContextCompat.getColor(context, R.color.error_icon_tint);
        int errorInner = androidx.core.content.ContextCompat.getColor(context, R.color.error_glow_inner);
        int errorIconTint = ensureContrastingColor(errorOuter, errorInner);

        styleGlowBadgesAndLotties(root, context,
                primaryColor, primaryContainer, onPrimaryContainer,
                tertiaryColor, tertiaryContainer, onTertiaryContainer,
                errorOuter, errorInner, errorIconTint);
    }

    private static void styleGlowBadgesAndLotties(View view, Context context,
                                                  int primaryColor, int primaryContainer, int onPrimaryContainer,
                                                  int tertiaryColor, int tertiaryContainer, int onTertiaryContainer,
                                                  int errorAccent, int errorInner, int errorIconTint) {
        if (view instanceof ViewGroup) {
            Object tag = view.getTag();
            if ("glow_error".equals(tag)) {
                styleGlowBadge(context, view, errorAccent, errorInner, errorIconTint);
            } else if ("glow_success".equals(tag)) {
                styleGlowBadge(context, view, tertiaryColor, tertiaryContainer, onTertiaryContainer);
            } else if ("glow_primary".equals(tag)) {
                styleGlowBadge(context, view, primaryColor, primaryContainer, onPrimaryContainer);
            }
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                styleGlowBadgesAndLotties(group.getChildAt(i), context,
                        primaryColor, primaryContainer, onPrimaryContainer,
                        tertiaryColor, tertiaryContainer, onTertiaryContainer,
                        errorAccent, errorInner, errorIconTint);
            }
            return;
        }

        if (view instanceof com.airbnb.lottie.LottieAnimationView) {
            com.airbnb.lottie.LottieAnimationView lottieView = (com.airbnb.lottie.LottieAnimationView) view;
            if (lottieView.getId() == R.id.lottie_success || "no_auto_tint".equals(lottieView.getTag())) {
                return;
            }
            String parentGlow = findAncestorGlowTag(lottieView);
            int tintColor;
            if ("glow_error".equals(parentGlow) || isUnderErrorContainer(lottieView)) {
                tintColor = errorIconTint;
            } else if ("glow_success".equals(parentGlow)) {
                tintColor = onTertiaryContainer;
            } else if ("glow_primary".equals(parentGlow)) {
                tintColor = onPrimaryContainer;
            } else {
                tintColor = primaryColor;
            }
            tn.eluea.kgpt.util.LottieHelper.tint(lottieView, tintColor);
        }
    }

    /**
     * Styles a 2-layer radial glow icon container without letting a flat backgroundTint
     * crush its translucent outer halo, and tints any child badge icons/Lotties for crisp contrast.
     */
    public static void styleGlowBadge(@NonNull Context context, @NonNull View badgeContainer,
                                      int haloAccentColor, int innerCircleColor, int iconColor) {
        boolean dark = isDarkMode(context);
        int haloAlpha = dark ? 0x38 : 0x26;
        int outerColor = androidx.core.graphics.ColorUtils.setAlphaComponent(haloAccentColor, haloAlpha);
        int resolvedIconColor = ensureContrastingColor(iconColor, innerCircleColor);

        android.graphics.drawable.GradientDrawable outerOval = new android.graphics.drawable.GradientDrawable();
        outerOval.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        outerOval.setColor(outerColor);

        android.graphics.drawable.GradientDrawable innerOval = new android.graphics.drawable.GradientDrawable();
        innerOval.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        innerOval.setColor(innerCircleColor);

        android.graphics.drawable.LayerDrawable layers = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{outerOval, innerOval});
        int insetPx = Math.round(10f * context.getResources().getDisplayMetrics().density);
        layers.setLayerInset(1, insetPx, insetPx, insetPx, insetPx);

        badgeContainer.setBackgroundTintList(null);
        badgeContainer.setBackground(layers);

        if (badgeContainer instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) badgeContainer;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child instanceof com.airbnb.lottie.LottieAnimationView) {
                    if (child.getId() != R.id.lottie_success && !"no_auto_tint".equals(child.getTag())) {
                        tn.eluea.kgpt.util.LottieHelper.tint(
                                (com.airbnb.lottie.LottieAnimationView) child, resolvedIconColor);
                    }
                } else if (child instanceof android.widget.ImageView && !"no_auto_tint".equals(child.getTag())) {
                    ((android.widget.ImageView) child).setImageTintList(
                            android.content.res.ColorStateList.valueOf(resolvedIconColor));
                }
            }
        }
    }

    public static int ensureContrastingColor(int foreground, int background) {
        if (background == 0) return foreground;
        double contrast = androidx.core.graphics.ColorUtils.calculateContrast(
                foreground | 0xFF000000, background | 0xFF000000);
        if (contrast >= 4.2) {
            return foreground;
        }
        double whiteContrast = androidx.core.graphics.ColorUtils.calculateContrast(Color.WHITE, background | 0xFF000000);
        double darkContrast = androidx.core.graphics.ColorUtils.calculateContrast(0xFF111827, background | 0xFF000000);
        return whiteContrast >= darkContrast ? Color.WHITE : 0xFF111827;
    }

    private static String findAncestorGlowTag(View view) {
        android.view.ViewParent parent = view.getParent();
        while (parent instanceof View) {
            Object tag = ((View) parent).getTag();
            if ("glow_error".equals(tag) || "glow_primary".equals(tag) || "glow_success".equals(tag)) {
                return (String) tag;
            }
            parent = parent.getParent();
        }
        return null;
    }

    private static boolean isUnderErrorContainer(View view) {
        android.view.ViewParent parent = view.getParent();
        while (parent instanceof View) {
            View parentView = (View) parent;
            int id = parentView.getId();
            if (id == R.id.btn_delete || "glow_error".equals(parentView.getTag())) {
                return true;
            }
            parent = parent.getParent();
        }
        return false;
    }

    /**
     * Show a floating bottom sheet dialog
     * 
     * @param context     The context
     * @param layoutResId The layout resource ID
     * @return The FloatingBottomSheet dialog
     */


    /**
     * Show a floating bottom sheet dialog with a custom view
     * 
     * @param context The context
     * @param view    The content view
     * @return The FloatingBottomSheet dialog
     */
    public static FloatingBottomSheet showFloating(Context context, View view) {
        FloatingBottomSheet dialog = new FloatingBottomSheet(context);
        dialog.setContentView(view);
        return dialog;
    }

    /**
     * Make bottom sheet floating card style with margins
     * 
     * @param dialog    The BottomSheetDialog
     * @param sheetView The content view of the bottom sheet
     */
    public static void makeEdgeToEdge(BottomSheetDialog dialog, View sheetView) {
        Window window = dialog.getWindow();
        if (window == null)
            return;

        Context context = sheetView.getContext();

        // Configure true full-screen edge-to-edge system bars & cutout
        prepareEdgeToEdgeWindow(window, context);

        int margin = (int) (16 * context.getResources().getDisplayMetrics().density);
        int navBarHeight = getNavigationBarHeight(context);

        // Set content view
        dialog.setContentView(sheetView);

        // Apply blur
        applyBlur(dialog);

        // Set up the dialog after it's shown
        dialog.setOnShowListener(dialogInterface -> {
            BottomSheetDialog d = (BottomSheetDialog) dialogInterface;

            // Find the bottom sheet frame
            FrameLayout bottomSheet = d.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                // Make background completely transparent
                bottomSheet.setBackgroundColor(Color.TRANSPARENT);
                bottomSheet.setBackground(null);

                // Get the behavior and expand
                BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(bottomSheet);
                behavior.setSkipCollapsed(true);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                behavior.setPeekHeight(0);

                // Set margins on the bottom sheet container
                ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) bottomSheet.getLayoutParams();
                params.leftMargin = margin;
                params.rightMargin = margin;
                params.bottomMargin = navBarHeight + margin;
                bottomSheet.setLayoutParams(params);
            }
        });
    }

    /**
     * Make bottom sheet floating card style (alternative method for custom dialogs)
     * 
     * @param dialog     The BottomSheetDialog
     * @param sheetView  The content view of the bottom sheet
     * @param isFloating Whether to use floating card style
     */


    /**
     * Original edge-to-edge implementation (for web search bottom sheet)
     */
    public static void makeEdgeToEdgeOriginal(BottomSheetDialog dialog, View sheetView) {
        Window window = dialog.getWindow();
        if (window == null)
            return;

        Context context = sheetView.getContext();

        // Configure true full-screen edge-to-edge system bars & cutout
        prepareEdgeToEdgeWindow(window, context);

        // Apply blur
        applyBlur(dialog);

        // Set up the dialog after it's shown
        dialog.setOnShowListener(dialogInterface -> {
            BottomSheetDialog d = (BottomSheetDialog) dialogInterface;

            // Find the bottom sheet frame (Material's internal container)
            FrameLayout bottomSheet = d.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                // Set the background with rounded top corners on the Material bottom sheet
                // container
                int backgroundRes = getBottomSheetBackgroundDrawable(context);
                bottomSheet.setBackgroundResource(backgroundRes);

                // Get the behavior and expand
                BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(bottomSheet);
                behavior.setSkipCollapsed(true);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);

                // Add padding to the content for navigation bar
                int navBarHeight = getNavigationBarHeight(context);
                if (navBarHeight > 0) {
                    bottomSheet.setPadding(0, 0, 0, navBarHeight);
                    bottomSheet.setClipToPadding(false);
                }
            }
        });
    }

    /**
     * Get the appropriate background drawable for the bottom sheet based on theme
     */
    private static int getBottomSheetBackgroundDrawable(Context context) {
        boolean isDarkMode = isDarkMode(context);
        boolean isAmoled = isAmoledMode(context);

        if (isDarkMode && isAmoled) {
            return R.drawable.bg_bottom_sheet_material_amoled;
        } else {
            return R.drawable.bg_bottom_sheet_material;
        }
    }

    /**
     * Get navigation bar height
     */
    private static int getNavigationBarHeight(Context context) {
        int resourceId = context.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        if (resourceId > 0) {
            return context.getResources().getDimensionPixelSize(resourceId);
        }
        return 0;
    }

    /**
     * Get the appropriate background color for the bottom sheet based on theme
     */


    /**
     * Check if dark mode is enabled using system configuration
     */
    public static boolean isDarkMode(Context context) {
        int nightModeFlags = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return nightModeFlags == Configuration.UI_MODE_NIGHT_YES;
    }

    /**
     * Check if AMOLED mode is enabled from preferences (requires Dark Mode enabled)
     */
    public static boolean isAmoledMode(Context context) {
        return tn.eluea.kgpt.util.SafePrefs.getBoolean(context, PREF_NAME, PREF_THEME, false)
                && tn.eluea.kgpt.util.SafePrefs.getBoolean(context, PREF_NAME, PREF_AMOLED, false);
    }

    /**
     * Configure any Activity or Dialog window for seamless edge-to-edge rendering behind status
     * bars, navigation gesture bars, and display cutouts without system contrast scrims or inset
     * frame clipping.
     */
    public static void prepareEdgeToEdgeWindow(Window window, Context context) {
        if (window == null || context == null) return;

        applyEdgeToEdgeAttributes(window, context);

        View decorView = window.peekDecorView();
        if (decorView != null) {
            updateSystemBarAppearance(window, decorView, context);
            decorView.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(@NonNull View v) {
                    v.removeOnAttachStateChangeListener(this);
                    applyEdgeToEdgeAttributes(window, context);
                    updateSystemBarAppearance(window, v, context);
                }

                @Override
                public void onViewDetachedFromWindow(@NonNull View v) {
                }
            });
        }
    }

    private static void applyEdgeToEdgeAttributes(Window window, Context context) {
        WindowCompat.setDecorFitsSystemWindows(window, false);
        window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
        }

        WindowManager.LayoutParams params = window.getAttributes();
        boolean changed = false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            int desiredCutout = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            if (params.layoutInDisplayCutoutMode != desiredCutout) {
                params.layoutInDisplayCutoutMode = desiredCutout;
                changed = true;
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            int cleared = params.getFitInsetsTypes()
                    & ~WindowInsets.Type.systemBars()
                    & ~WindowInsets.Type.displayCutout();
            if (params.getFitInsetsTypes() != cleared) {
                params.setFitInsetsTypes(cleared);
                changed = true;
            }
        }
        if (changed) {
            window.setAttributes(params);
        }
    }

    private static void updateSystemBarAppearance(Window window, View decorView, Context context) {
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(window, decorView);
        if (controller != null) {
            boolean lightBars = !isDarkMode(context);
            controller.setAppearanceLightStatusBars(lightBars);
            controller.setAppearanceLightNavigationBars(lightBars);
        }
    }

    /**
     * Apply blur effect to any window based on user preferences.
     */
    public static void applyBlurToWindow(Window window, Context context) {
        applyBlurToWindow(window, context, true, true);
    }

    /**
     * Apply blur effect to any window based on user preferences.
     *
     * @param allowBlurBehind false to skip window-level FLAG_BLUR_BEHIND (dim/tint
     *                        only). Windows hosting a WebView must disable it:
     *                        blur-behind breaks the WebView render surface
     *                        composition on page navigation and produces blank
     *                        white content on many devices.
     */
    public static void applyBlurToWindow(Window window, Context context, boolean allowBlurBehind) {
        applyBlurToWindow(window, context, allowBlurBehind, true);
    }

    /**
     * Apply blur effect and edge-to-edge configuration to any window.
     *
     * @param allowBlurBehind false to skip FLAG_BLUR_BEHIND (e.g. WebView dialogs)
     * @param allowDimBehind  false when a full-screen custom view draws the dim backdrop
     */
    public static void applyBlurToWindow(Window window, Context context, boolean allowBlurBehind, boolean allowDimBehind) {
        if (window == null || context == null) return;

        prepareEdgeToEdgeWindow(window, context);

        SharedPreferences prefs = tn.eluea.kgpt.util.SafePrefs.get(context, PREF_NAME);
        boolean isBlurEnabled = (prefs == null || prefs.getBoolean("blur_enabled", true)) && allowBlurBehind;
        int blurIntensity = prefs != null ? prefs.getInt("blur_intensity", 25) : 25;
        boolean materialYouBlur = prefs != null && prefs.getBoolean("material_you_blur", false);
        int blurTintColor = prefs != null ? prefs.getInt("blur_tint_color", Color.TRANSPARENT) : Color.TRANSPARENT;

        WindowManager.LayoutParams params = window.getAttributes();

        if (!allowBlurBehind && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setBlurBehindRadius(0);
            window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
        }

        if (isBlurEnabled && blurIntensity > 0) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // Scale blur radius up to 80px for a clearly visible, premium frosted glass blur
                int maxBlur = 80;
                int blurRadius = Math.max((blurIntensity * maxBlur) / 100, 15);
                params.setBlurBehindRadius(blurRadius);
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            }

            if (materialYouBlur) {
                int surfaceColor = com.google.android.material.color.MaterialColors.getColor(context,
                        com.google.android.material.R.attr.colorSurface, Color.BLACK);
                int alpha = isDarkMode(context) ? 90 : 70;
                int tinted = Color.argb(alpha, Color.red(surfaceColor), Color.green(surfaceColor), Color.blue(surfaceColor));
                window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(tinted));
                params.dimAmount = allowDimBehind ? 0.15f : 0f;
            } else if (blurTintColor != Color.TRANSPARENT) {
                int alpha = Math.max(Color.alpha(blurTintColor), 100);
                int tinted = Color.argb(alpha, Color.red(blurTintColor), Color.green(blurTintColor), Color.blue(blurTintColor));
                window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(tinted));
                params.dimAmount = allowDimBehind ? 0.15f : 0f;
            } else {
                params.dimAmount = allowDimBehind ? 0.35f : 0f;
                window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                params.setBlurBehindRadius(0);
                window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            }
            params.dimAmount = allowDimBehind ? 0.5f : 0f;
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        }

        if (allowDimBehind) {
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }

        window.setAttributes(params);
    }

    /**
     * Apply blur effect and edge-to-edge attributes to a dialog before showing it,
     * and wire smooth 3D perspective + blur modal transitions.
     */
    public static void applyBlur(android.app.Dialog dialog) {
        if (dialog == null) return;
        Window window = dialog.getWindow();
        if (window != null && window.peekDecorView() == null && !(dialog instanceof FloatingBottomSheet)) {
            // Ensure PhoneWindow.generateLayout() runs first so dialog creation does not overwrite our edge-to-edge flags
            dialog.create();
        }
        applyBlurToWindow(dialog.getWindow(), dialog.getContext(), true, true);
        tn.eluea.kgpt.util.DialogMotionHelper.attach(dialog);
    }

    /**
     * Dismisses a popup {@link android.app.Dialog} cleanly using its 3D blur exit animation
     * when attached, falling back safely to immediate dismissal otherwise.
     */
    public static void dismissDialog(android.app.Dialog dialog) {
        tn.eluea.kgpt.util.DialogMotionHelper.dismiss(dialog);
    }
}
