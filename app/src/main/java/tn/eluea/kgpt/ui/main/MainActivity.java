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

import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentTransaction;

import tn.eluea.kgpt.R;
import tn.eluea.kgpt.SPManager;
import tn.eluea.kgpt.ui.main.fragments.AiInvocationFragment;
import tn.eluea.kgpt.ui.main.fragments.AiSettingsFragment;
import tn.eluea.kgpt.ui.main.fragments.ApiKeysFragment;
import tn.eluea.kgpt.ui.main.fragments.HomeFragment;
import tn.eluea.kgpt.ui.main.fragments.ModelsFragment;
import tn.eluea.kgpt.ui.main.fragments.SettingsFragment;

public class MainActivity extends AppCompatActivity {

    public static final String EXTRA_OPEN_ADD_CUSTOM_PROVIDER = "tn.eluea.kgpt.OPEN_ADD_CUSTOM_PROVIDER";

    private static final String PREF_THEME = "theme_mode";
    private static final String PREF_AMOLED = "amoled_mode";
    private static final String KEY_NAV_INDEX = "nav_index";

    private FrameLayout navHome, navModels, navLab, navSettings;
    private View navSlidingIndicator;
    private com.airbnb.lottie.LottieAnimationView navHomeLottie, navModelsLottie, navLabLottie, navSettingsLottie;
    private LinearLayout floatingDock;
    private FrameLayout navItemsWrapper;
    private LinearLayout navItemsContainer;
    private LinearLayout dockActionContainer;
    private ImageView dockActionIcon; // For the action icon
    private com.airbnb.lottie.LottieAnimationView dockActionLottie; // For Lottie action icon
    private android.widget.TextView dockActionText; // For action text
    private int currentNavIndex = 0;
    private boolean isAmoledMode = false;

    private tn.eluea.kgpt.ui.view.SnowfallView snowfallView;
    private static final String PREF_WINTER_MODE = "winter_mode";

    @Override
    protected void attachBaseContext(android.content.Context newBase) {
        super.attachBaseContext(tn.eluea.kgpt.util.LocaleHelper.onAttach(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Theme is handled globally by KGPTApplication and MaterialYouManager
        super.onCreate(savedInstanceState);

        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_main);
        BottomSheetHelper.prepareEdgeToEdgeWindow(getWindow(), this);

        SPManager.init(this);
        initViews();
        setupNavigation();
        setupWindowInsets();
        setupBackStackListener();

        // Initialize Winter Mode & automatic obstacle tracking across all fragments
        snowfallView = findViewById(R.id.snowfall_view);
        setupWinterFragmentObserver();
        applyWinterMode(false);

        // Handle Back Press
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (getSupportFragmentManager().getBackStackEntryCount() > 0) {
                    if (getSupportFragmentManager().getBackStackEntryCount() == 1) {
                        updateNavSelection(lastDockNavIndex >= 0 ? lastDockNavIndex : 0);
                    }
                    getSupportFragmentManager().popBackStack();
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                    setEnabled(true);
                }
            }
        });

        // Restore navigation state
        if (savedInstanceState != null) {
            currentNavIndex = savedInstanceState.getInt(KEY_NAV_INDEX, 0);
        } else {
            currentNavIndex = 0;
            // Check for updates on first launch
            checkForUpdates();
        }

        showInitialDockFragment(currentNavIndex);
        updateNavSelection(currentNavIndex);
        maybeOpenAddCustomProvider(getIntent());
        scheduleDockWarmup(currentNavIndex);
    }

    public void applyWinterMode() {
        applyWinterMode(true);
    }

    public void applyWinterMode(boolean fromUserToggle) {
        if (snowfallView == null)
            return;

        tn.eluea.kgpt.KGPTApplication.ensureWinterDefaultV416(this);
        boolean isWinterMode = tn.eluea.kgpt.util.SafePrefs.getBoolean(this, "keyboard_gpt_ui", PREF_WINTER_MODE, false);

        if (isWinterMode) {
            snowfallView.refreshThemeColors();
            snowfallView.setVisibility(View.VISIBLE);
            snowfallView.bringToFront();
            snowfallView.startGradually(fromUserToggle);
            scheduleSnowObstacleRefresh(140L);
        } else {
            if (fromUserToggle && snowfallView.getVisibility() == View.VISIBLE) {
                snowfallView.stopGradually();
            } else {
                snowfallView.setVisibility(View.GONE);
            }
        }
    }

    private final Runnable refreshSnowObstaclesTask = this::refreshSnowObstaclesNow;

    private void scheduleSnowObstacleRefresh(long delayMs) {
        if (snowfallView == null || snowfallView.getVisibility() != View.VISIBLE) return;
        snowfallView.removeCallbacks(refreshSnowObstaclesTask);
        snowfallView.postDelayed(refreshSnowObstaclesTask, delayMs);
    }

    private void refreshSnowObstaclesNow() {
        if (snowfallView == null || snowfallView.getVisibility() != View.VISIBLE || isFinishing()) {
            return;
        }
        java.util.List<android.graphics.Rect> cards = new java.util.ArrayList<>();
        View fragContainer = findViewById(R.id.fragment_container);
        if (fragContainer != null) {
            collectCardObstaclesRecursively(fragContainer, cards);
        }
        android.graphics.Rect dockRect = null;
        if (floatingDock != null && floatingDock.getVisibility() == View.VISIBLE) {
            dockRect = new android.graphics.Rect();
            floatingDock.getGlobalVisibleRect(dockRect);
        }
        snowfallView.updateObstacles(cards, dockRect);
    }

    private void collectCardObstaclesRecursively(View view, java.util.List<android.graphics.Rect> out) {
        if (view == null || view.getVisibility() != View.VISIBLE) return;
        if (view instanceof com.google.android.material.card.MaterialCardView) {
            android.graphics.Rect r = new android.graphics.Rect();
            if (view.getGlobalVisibleRect(r) && r.width() > 60 && r.height() > 28) {
                out.add(r);
            }
            return;
        }
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup vg = (android.view.ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                collectCardObstaclesRecursively(vg.getChildAt(i), out);
            }
        }
    }

    private void setupWinterFragmentObserver() {
        getSupportFragmentManager().registerFragmentLifecycleCallbacks(
                new androidx.fragment.app.FragmentManager.FragmentLifecycleCallbacks() {
                    @Override
                    public void onFragmentViewCreated(@androidx.annotation.NonNull androidx.fragment.app.FragmentManager fm,
                                                      @androidx.annotation.NonNull Fragment f,
                                                      @androidx.annotation.NonNull View v,
                                                      Bundle savedInstanceState) {
                        attachSnowScrollHooksRecursively(v);
                        if (!f.isHidden() && snowfallView != null && snowfallView.getVisibility() == View.VISIBLE) {
                            snowfallView.shakeOff(-65f);
                            scheduleSnowObstacleRefresh(340L);
                        }
                    }

                    @Override
                    public void onFragmentResumed(@androidx.annotation.NonNull androidx.fragment.app.FragmentManager fm,
                                                  @androidx.annotation.NonNull Fragment f) {
                        if (!f.isHidden() && activeDockExitAnim == null) {
                            scheduleSnowObstacleRefresh(340L);
                        }
                    }
                }, true);
    }

    private void attachSnowScrollHooksRecursively(View view) {
        if (view == null || view == snowfallView) return;
        if ((view instanceof androidx.core.widget.NestedScrollView || view instanceof android.widget.ScrollView)
                && !Boolean.TRUE.equals(view.getTag(R.id.tag_snow_scroll_hooked))) {
            view.setTag(R.id.tag_snow_scroll_hooked, Boolean.TRUE);
            view.setTag(R.id.tag_snow_prev_scroll_y, view.getScrollY());
            android.view.ViewTreeObserver vto = view.getViewTreeObserver();
            if (vto.isAlive()) {
                vto.addOnScrollChangedListener(() -> {
                    int cur = view.getScrollY();
                    Object prevObj = view.getTag(R.id.tag_snow_prev_scroll_y);
                    int prev = (prevObj instanceof Integer) ? (Integer) prevObj : cur;
                    int dy = cur - prev;
                    if (Math.abs(dy) > 1) {
                        view.setTag(R.id.tag_snow_prev_scroll_y, cur);
                        onContentScrolled(dy);
                        scheduleSnowObstacleRefresh(180L);
                    }
                });
            }
        } else if (view instanceof androidx.recyclerview.widget.RecyclerView
                && !Boolean.TRUE.equals(view.getTag(R.id.tag_snow_scroll_hooked))) {
            view.setTag(R.id.tag_snow_scroll_hooked, Boolean.TRUE);
            ((androidx.recyclerview.widget.RecyclerView) view).addOnScrollListener(
                    new androidx.recyclerview.widget.RecyclerView.OnScrollListener() {
                        @Override
                        public void onScrolled(@androidx.annotation.NonNull androidx.recyclerview.widget.RecyclerView rv, int dx, int dy) {
                            if (Math.abs(dy) > 2) {
                                onContentScrolled(dy);
                                scheduleSnowObstacleRefresh(180L);
                            }
                        }
                    });
        }
        if (view instanceof android.view.ViewGroup && !(view instanceof androidx.recyclerview.widget.RecyclerView)) {
            android.view.ViewGroup vg = (android.view.ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                attachSnowScrollHooksRecursively(vg.getChildAt(i));
            }
        }
    }

    /**
     * Check for updates and show bottom sheet if available.
     * Only shows automatically if auto-update checking is enabled in settings.
     * Manual checks via "Check for Updates" button bypass this setting.
     */
    private void checkForUpdates() {
        // Only check automatically if auto-updates are enabled
        if (!SPManager.isReady() || !SPManager.getInstance().getUpdateCheckEnabled()) {
            // Auto-updates disabled - don't show update card on app launch
            return;
        }

        // Show cached update if available (from background check)
        tn.eluea.kgpt.updater.UpdateInfo cachedUpdate = tn.eluea.kgpt.updater.UpdateWorker.getCachedUpdate(this);

        if (cachedUpdate != null) {
            // Small delay to let the UI settle
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                tn.eluea.kgpt.updater.UpdateBottomSheet.showCachedUpdate(this);
            }, 1000);
        } else {
            // Trigger a fresh background check
            // This will only show the dialog if an update is found
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                tn.eluea.kgpt.updater.UpdateBottomSheet.checkAndShow(this);
            }, 2000);
        }
    }

    private void setupBackStackListener() {
        getSupportFragmentManager().addOnBackStackChangedListener(() -> {
            // When backstack becomes empty (all feature fragments popped), we're back at
            // Home
            if (getSupportFragmentManager().getBackStackEntryCount() == 0) {
                // Restore navigation dock when returning to base fragments (Home, Settings,
                // etc.)
                showDockNavigation();
            }
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        maybeOpenAddCustomProvider(intent);
    }

    private void maybeOpenAddCustomProvider(Intent intent) {
        if (intent == null || !intent.getBooleanExtra(EXTRA_OPEN_ADD_CUSTOM_PROVIDER, false)) return;
        intent.removeExtra(EXTRA_OPEN_ADD_CUSTOM_PROVIDER);
        navigateToModels();

        Fragment aiSettings = getSupportFragmentManager().findFragmentByTag(dockTag(1));
        if (aiSettings != null) {
            for (Fragment child : aiSettings.getChildFragmentManager().getFragments()) {
                if (child instanceof ModelsFragment && child.getView() != null) {
                    child.getView().post(((ModelsFragment) child)::openAddCustomProviderDialog);
                    return;
                }
            }
        }

        getSupportFragmentManager().registerFragmentLifecycleCallbacks(new androidx.fragment.app.FragmentManager.FragmentLifecycleCallbacks() {
            @Override
            public void onFragmentViewCreated(androidx.fragment.app.FragmentManager fm, androidx.fragment.app.Fragment f, View v, Bundle savedInstanceState) {
                if (f instanceof ModelsFragment) {
                    fm.unregisterFragmentLifecycleCallbacks(this);
                    v.post(() -> ((ModelsFragment) f).openAddCustomProviderDialog());
                }
            }
        }, true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (snowfallView != null) {
            snowfallView.setHostPaused(false);
        }
    }

    @Override
    protected void onPause() {
        if (snowfallView != null) {
            snowfallView.removeCallbacks(refreshSnowObstaclesTask);
            snowfallView.setHostPaused(true);
        }
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(KEY_NAV_INDEX, currentNavIndex);
    }

    private String dockTag(int index) {
        return "dock_" + index;
    }

    private Fragment createDockFragment(int index) {
        switch (index) {
            case 1:
                return new AiSettingsFragment();
            case 2:
                return new tn.eluea.kgpt.ui.lab.LabFragment();
            case 3:
                return new SettingsFragment();
            case 0:
            default:
                return new HomeFragment();
        }
    }

    private Fragment getOrCreateDockFragment(int index) {
        androidx.fragment.app.FragmentManager fm = getSupportFragmentManager();
        Fragment existing = fm.findFragmentByTag(dockTag(index));
        return existing != null ? existing : createDockFragment(index);
    }

    private void showInitialDockFragment(int targetIndex) {
        androidx.fragment.app.FragmentManager fm = getSupportFragmentManager();
        if (fm.isDestroyed() || fm.isStateSaved()) return;

        int safeIndex = (targetIndex >= 0 && targetIndex <= 3) ? targetIndex : 0;
        Fragment target = getOrCreateDockFragment(safeIndex);

        FragmentTransaction tx = fm.beginTransaction();
        tx.setReorderingAllowed(true);
        for (int i = 0; i <= 3; i++) {
            Fragment f = fm.findFragmentByTag(dockTag(i));
            if (f != null && f != target && !f.isHidden()) {
                tx.hide(f);
            }
        }
        if (!target.isAdded()) {
            tx.add(R.id.fragment_container, target, dockTag(safeIndex));
        } else if (target.isHidden()) {
            tx.show(target);
        }
        tx.commitAllowingStateLoss();
    }

    private void scheduleDockWarmup(int activeIndex) {
        final int[] order = new int[]{1, 2, 3, 0};
        final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
        long delayMs = 650L;
        for (final int idx : order) {
            if (idx == activeIndex) continue;
            handler.postDelayed(() -> android.os.Looper.myQueue().addIdleHandler(() -> {
                androidx.fragment.app.FragmentManager fm = getSupportFragmentManager();
                if (isFinishing() || isDestroyed() || fm.isDestroyed() || fm.isStateSaved()) {
                    return false;
                }
                if (fm.getBackStackEntryCount() == 0 && fm.findFragmentByTag(dockTag(idx)) == null) {
                    Fragment warm = createDockFragment(idx);
                    FragmentTransaction tx = fm.beginTransaction();
                    tx.setReorderingAllowed(true);
                    tx.add(R.id.fragment_container, warm, dockTag(idx));
                    tx.hide(warm);
                    tx.commitAllowingStateLoss();
                }
                return false;
            }), delayMs);
            delayMs += 280L;
        }
    }

    // applyAmoledThemeIfNeeded removed - handled globally by MaterialYouManager

    // Manual AMOLED coloring removed as Theme.KGPT.AMOLED handles it globally.

    private void initViews() {
        navHome = findViewById(R.id.nav_home);
        navModels = findViewById(R.id.nav_models);
        navLab = findViewById(R.id.nav_lab);
        navSettings = findViewById(R.id.nav_settings);

        navHomeLottie = findViewById(R.id.nav_home_lottie);
        navModelsLottie = findViewById(R.id.nav_models_lottie);
        navLabLottie = findViewById(R.id.nav_lab_lottie);
        navSettingsLottie = findViewById(R.id.nav_settings_lottie);

        floatingDock = findViewById(R.id.floating_dock);
        navItemsWrapper = findViewById(R.id.nav_items_wrapper);
        navSlidingIndicator = findViewById(R.id.nav_sliding_indicator);
        navItemsContainer = findViewById(R.id.nav_items_container);
        dockActionContainer = findViewById(R.id.dock_action_container);
        dockActionIcon = findViewById(R.id.dock_action_icon);
        dockActionLottie = findViewById(R.id.dock_action_lottie);
        dockActionText = findViewById(R.id.dock_action_text);
    }

    private void setupNavigation() {
        tn.eluea.kgpt.util.MotionBlurTransitionHelper.attachTapSpring(navHome);
        tn.eluea.kgpt.util.MotionBlurTransitionHelper.attachTapSpring(navModels);
        tn.eluea.kgpt.util.MotionBlurTransitionHelper.attachTapSpring(navLab);
        tn.eluea.kgpt.util.MotionBlurTransitionHelper.attachTapSpring(navSettings);

        navHome.setOnClickListener(v -> {
            if (currentNavIndex != 0) {
                loadDockFragment(null, 0);
                updateNavSelection(0);
            }
        });

        navModels.setOnClickListener(v -> {
            if (currentNavIndex != 1) {
                loadDockFragment(null, 1);
                updateNavSelection(1);
            }
        });

        navLab.setOnClickListener(v -> {
            if (currentNavIndex != 2) {
                loadDockFragment(null, 2);
                updateNavSelection(2);
            }
        });

        navSettings.setOnClickListener(v -> {
            if (currentNavIndex != 3) {
                loadDockFragment(null, 3);
                updateNavSelection(3);
            }
        });
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void setupWindowInsets() {
        View mainView = findViewById(R.id.coordinator);
        View fragmentContainer = findViewById(R.id.fragment_container);
        final int baseDockBottomMargin = (floatingDock != null
                && floatingDock.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams)
                ? ((android.view.ViewGroup.MarginLayoutParams) floatingDock.getLayoutParams()).bottomMargin
                : 0;
        final int minNavclearance = dp(8);

        ViewCompat.setOnApplyWindowInsetsListener(mainView, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
            // Apply top/side insets to content container only so SnowfallView spans behind system bars
            if (fragmentContainer != null) {
                fragmentContainer.setPadding(bars.left, bars.top, bars.right, 0);
            }
            if (floatingDock != null) {
                if (floatingDock.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams) {
                    android.view.ViewGroup.MarginLayoutParams lp =
                            (android.view.ViewGroup.MarginLayoutParams) floatingDock.getLayoutParams();
                    int targetBottom = Math.max(baseDockBottomMargin, bars.bottom + minNavclearance);
                    if (lp.bottomMargin != targetBottom) {
                        lp.bottomMargin = targetBottom;
                        floatingDock.setLayoutParams(lp);
                    }
                }
                boolean imeOpen = ime.bottom > bars.bottom + dp(48);
                int targetVis = imeOpen ? View.GONE : View.VISIBLE;
                if (floatingDock.getVisibility() != targetVis) {
                    floatingDock.setVisibility(targetVis);
                }
            }
            return windowInsets;
        });
    }

    private int dockTransitionGen = 0;
    private int lastDockNavIndex = 0;
    private android.animation.ValueAnimator activeDockExitAnim;
    private boolean snapNextDockPill = true;

    private Fragment findVisibleContentFragment() {
        androidx.fragment.app.FragmentManager fm = getSupportFragmentManager();
        java.util.List<Fragment> frags = fm.getFragments();
        for (int i = frags.size() - 1; i >= 0; i--) {
            Fragment f = frags.get(i);
            if (f != null && f.isAdded() && f.getId() == R.id.fragment_container && !f.isHidden()) {
                return f;
            }
        }
        return fm.findFragmentById(R.id.fragment_container);
    }

    private void loadFragment(Fragment fragment) {
        loadDockFragment(fragment, currentNavIndex);
    }

    private void loadDockFragment(@androidx.annotation.Nullable Fragment explicitFragment, int targetNavIndex) {
        if (snowfallView != null) {
            snowfallView.shakeOff();
        }

        final int gen = ++dockTransitionGen;
        if (activeDockExitAnim != null) {
            activeDockExitAnim.cancel();
            activeDockExitAnim = null;
        }

        androidx.fragment.app.FragmentManager fm = getSupportFragmentManager();
        if (fm.getBackStackEntryCount() > 0 && !fm.isStateSaved()) {
            fm.popBackStackImmediate(
                    null, androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE);
        }

        final boolean isDockDestination = (targetNavIndex >= 0 && targetNavIndex <= 3);
        final Fragment targetFrag = isDockDestination
                ? getOrCreateDockFragment(targetNavIndex)
                : (explicitFragment != null ? explicitFragment : new HomeFragment());
        final Fragment outgoingFrag = findVisibleContentFragment();
        final View outgoingView = outgoingFrag != null ? outgoingFrag.getView() : null;

        if (isDockDestination) {
            lastDockNavIndex = targetNavIndex;
        }

        // If user reversed back onto the still-visible fragment mid-exit, settle cleanly instead of hiding itself
        if (outgoingFrag == targetFrag && outgoingView != null && outgoingView.isAttachedToWindow()) {
            boolean isRtl = getWindow().getDecorView().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            float reverseDir = (targetNavIndex < currentNavIndex ? -1f : 1f) * (isRtl ? -1f : 1f);
            tn.eluea.kgpt.util.MotionBlurTransitionHelper.animateTabEnterOnPreDraw(
                    outgoingView,
                    reverseDir,
                    () -> scheduleSnowObstacleRefresh(60L));
            return;
        }

        boolean shouldAnimate = outgoingFrag != null
                && targetNavIndex != currentNavIndex
                && targetNavIndex >= 0
                && currentNavIndex >= 0
                && outgoingView != null
                && outgoingView.isAttachedToWindow()
                && !fm.isStateSaved();

        if (!shouldAnimate) {
            if (outgoingView != null) {
                tn.eluea.kgpt.util.MotionBlurTransitionHelper.cancelTabAnimator(outgoingView);
                outgoingView.setTranslationX(0f);
                outgoingView.setAlpha(1f);
                tn.eluea.kgpt.util.MotionBlurTransitionHelper.setBlurSafe(outgoingView, 0f);
                tn.eluea.kgpt.util.MotionBlurTransitionHelper.restoreHardwareLayer(outgoingView);
            }
            applyDockFragmentVisibility(targetFrag, isDockDestination ? dockTag(targetNavIndex) : null, isDockDestination);
            scheduleSnowObstacleRefresh(80L);
            return;
        }

        boolean isRtl = getWindow().getDecorView().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        boolean moveRight = targetNavIndex > currentNavIndex;
        if (isRtl) moveRight = !moveRight;
        final float dir = moveRight ? 1f : -1f;

        tn.eluea.kgpt.util.MotionBlurTransitionHelper.cancelTabAnimator(outgoingView);
        if (targetFrag.getView() != null) {
            tn.eluea.kgpt.util.MotionBlurTransitionHelper.cancelTabAnimator(targetFrag.getView());
        }

        // Phase 1 (Tabs mode="wait"): exit current view quickly at 150ms with cached blur
        activeDockExitAnim = tn.eluea.kgpt.util.MotionBlurTransitionHelper.animateTabExit(
                outgoingView, dir, () -> {
                    if (gen != dockTransitionGen || isFinishing() || isDestroyed()) {
                        return;
                    }
                    activeDockExitAnim = null;
                    commitDockFragmentWithTabsEnter(
                            outgoingFrag,
                            targetFrag,
                            isDockDestination ? dockTag(targetNavIndex) : null,
                            isDockDestination,
                            dir,
                            gen);
                });
    }

    private void applyDockFragmentVisibility(@NonNull Fragment targetFrag,
                                             @androidx.annotation.Nullable String tag,
                                             boolean isDockDestination) {
        androidx.fragment.app.FragmentManager fm = getSupportFragmentManager();
        if (fm.isDestroyed()) return;

        FragmentTransaction tx = fm.beginTransaction();
        tx.setReorderingAllowed(true);
        for (Fragment f : fm.getFragments()) {
            if (f != null && f != targetFrag && f.isAdded() && f.getId() == R.id.fragment_container && !f.isHidden()) {
                tx.hide(f);
            }
        }
        if (targetFrag.isAdded()) {
            tx.show(targetFrag);
        } else if (isDockDestination && tag != null) {
            tx.add(R.id.fragment_container, targetFrag, tag);
        } else {
            tx.replace(R.id.fragment_container, targetFrag);
        }
        tx.commitAllowingStateLoss();
    }

    private void commitDockFragmentWithTabsEnter(@androidx.annotation.Nullable Fragment outgoingFrag,
                                                 @NonNull Fragment targetFrag,
                                                 @androidx.annotation.Nullable String targetTag,
                                                 boolean isDockDestination,
                                                 float dir,
                                                 int expectedGen) {
        androidx.fragment.app.FragmentManager fm = getSupportFragmentManager();
        if (fm.isDestroyed()) return;

        final View outgoingView = outgoingFrag != null ? outgoingFrag.getView() : null;

        if (targetFrag.isAdded()) {
            // Fast path: cached fragment swaps instantaneously (<0.5ms) with zero XML inflation jank
            FragmentTransaction tx = fm.beginTransaction();
            tx.setReorderingAllowed(true);
            for (Fragment f : fm.getFragments()) {
                if (f != null && f != targetFrag && f.isAdded() && f.getId() == R.id.fragment_container && !f.isHidden()) {
                    tx.hide(f);
                }
            }
            tx.show(targetFrag);
            try {
                tx.commitNowAllowingStateLoss();
            } catch (IllegalStateException ignored) {
                tx.commitAllowingStateLoss();
            }

            if (outgoingView != null) {
                outgoingView.setTranslationX(0f);
                outgoingView.setAlpha(1f);
                tn.eluea.kgpt.util.MotionBlurTransitionHelper.setBlurSafe(outgoingView, 0f);
                tn.eluea.kgpt.util.MotionBlurTransitionHelper.restoreHardwareLayer(outgoingView);
            }

            View targetView = targetFrag.getView();
            if (targetView != null && expectedGen == dockTransitionGen) {
                tn.eluea.kgpt.util.MotionBlurTransitionHelper.animateTabEnterOnPreDraw(
                        targetView, dir, () -> scheduleSnowObstacleRefresh(60L));
            }
            return;
        }

        // First-time cold creation path
        fm.registerFragmentLifecycleCallbacks(
                new androidx.fragment.app.FragmentManager.FragmentLifecycleCallbacks() {
                    @Override
                    public void onFragmentViewCreated(
                            @androidx.annotation.NonNull androidx.fragment.app.FragmentManager mgr,
                            @androidx.annotation.NonNull Fragment f,
                            @androidx.annotation.NonNull View v,
                            Bundle savedInstanceState) {
                        if (f == targetFrag) {
                            mgr.unregisterFragmentLifecycleCallbacks(this);
                            if (expectedGen == dockTransitionGen) {
                                tn.eluea.kgpt.util.MotionBlurTransitionHelper.animateTabEnterOnPreDraw(
                                        v, dir, () -> scheduleSnowObstacleRefresh(60L));
                            }
                        }
                    }
                }, false);

        FragmentTransaction tx = fm.beginTransaction();
        tx.setReorderingAllowed(true);
        for (Fragment f : fm.getFragments()) {
            if (f != null && f != targetFrag && f.isAdded() && f.getId() == R.id.fragment_container && !f.isHidden()) {
                tx.hide(f);
            }
        }
        if (isDockDestination && targetTag != null) {
            tx.add(R.id.fragment_container, targetFrag, targetTag);
        } else {
            tx.replace(R.id.fragment_container, targetFrag);
        }
        tx.commitAllowingStateLoss();

        if (outgoingView != null) {
            outgoingView.setTranslationX(0f);
            outgoingView.setAlpha(1f);
            tn.eluea.kgpt.util.MotionBlurTransitionHelper.setBlurSafe(outgoingView, 0f);
            tn.eluea.kgpt.util.MotionBlurTransitionHelper.restoreHardwareLayer(outgoingView);
        }
    }

    private void loadFragmentWithBlur(Fragment fragment, @androidx.annotation.Nullable String backStackName) {
        if (snowfallView != null) {
            snowfallView.shakeOff();
        }
        if (currentNavIndex >= 0) {
            lastDockNavIndex = currentNavIndex;
        }

        androidx.fragment.app.FragmentManager fm = getSupportFragmentManager();
        FragmentTransaction transaction = fm.beginTransaction();
        transaction.setReorderingAllowed(true);
        transaction.setCustomAnimations(
                R.anim.motion_screen_enter,
                R.anim.motion_screen_exit,
                R.anim.motion_screen_pop_enter,
                R.anim.motion_screen_pop_exit);
        for (Fragment f : fm.getFragments()) {
            if (f != null && f.isAdded() && f.getId() == R.id.fragment_container && !f.isHidden()) {
                transaction.hide(f);
            }
        }
        transaction.add(R.id.fragment_container, fragment, backStackName != null ? "sub_" + backStackName : null);
        if (backStackName != null) {
            transaction.addToBackStack(backStackName);
        }
        transaction.commit();
    }

    private int navGeneration = 0;
    private final android.animation.ArgbEvaluator navColorEvaluator = new android.animation.ArgbEvaluator();

    private void updateNavSelection(int index) {
        currentNavIndex = index;
        if (index >= 0 && index <= 3) {
            lastDockNavIndex = index;
        }
        final int gen = ++navGeneration;

        // Reset all selection states
        navHome.setSelected(false);
        navModels.setSelected(false);
        navLab.setSelected(false);
        navSettings.setSelected(false);

        View themeHost = floatingDock != null ? floatingDock : getWindow().getDecorView();
        boolean isDarkMode = BottomSheetHelper.isDarkMode(this);
        int inactiveColor = com.google.android.material.color.MaterialColors.getColor(themeHost,
                com.google.android.material.R.attr.colorOnSurfaceVariant,
                ContextCompat.getColor(this, R.color.dock_item_inactive));
        int primaryColor = com.google.android.material.color.MaterialColors.getColor(themeHost,
                androidx.appcompat.R.attr.colorPrimary, ContextCompat.getColor(this, R.color.primary));
        int onPrimaryColor = com.google.android.material.color.MaterialColors.getColor(themeHost,
                com.google.android.material.R.attr.colorOnPrimary, ContextCompat.getColor(this, R.color.white));
        int primaryContainer = com.google.android.material.color.MaterialColors.getColor(themeHost,
                com.google.android.material.R.attr.colorPrimaryContainer, primaryColor);
        int onPrimaryContainer = com.google.android.material.color.MaterialColors.getColor(themeHost,
                com.google.android.material.R.attr.colorOnPrimaryContainer, onPrimaryColor);

        // In Dark/AMOLED mode Material 3 colorPrimary is pastel (#A8C7FA) and colorOnPrimary
        // is dark navy (#002F65), which makes the active dock icon look dark on the pill.
        // Use the rich primaryContainer pill + crisp onPrimaryContainer icon in Dark mode,
        // and primary pill + onPrimary in Light mode, always verified for contrast.
        int pillColor = isDarkMode ? primaryContainer : primaryColor;
        int activeColor = isDarkMode ? onPrimaryContainer : onPrimaryColor;
        activeColor = BottomSheetHelper.ensureContrastingColor(activeColor, pillColor);

        FrameLayout targetView;
        com.airbnb.lottie.LottieAnimationView targetLottie;

        switch (index) {
            case 1:
                targetView = navModels;
                targetLottie = navModelsLottie;
                break;
            case 2:
                targetView = navLab;
                targetLottie = navLabLottie;
                break;
            case 3:
                targetView = navSettings;
                targetLottie = navSettingsLottie;
                break;
            case 0:
            default:
                targetView = navHome;
                targetLottie = navHomeLottie;
                break;
        }

        if (index < 0) {
            snapNextDockPill = true;
            syncDockIconsUniform(inactiveColor);
            if (navSlidingIndicator != null) {
                navSlidingIndicator.setVisibility(View.GONE);
            }
            return;
        }

        boolean wasPillHidden = navSlidingIndicator != null && navSlidingIndicator.getVisibility() != View.VISIBLE;
        if (navSlidingIndicator != null) {
            navSlidingIndicator.setVisibility(View.VISIBLE);
            navSlidingIndicator.setBackgroundTintList(ColorStateList.valueOf(pillColor));
        }

        // Stop non-target dock icons cleanly at frame 0 before updating colors.
        resetDockIconFrameOnly(navHomeLottie, navHomeLottie != targetLottie);
        resetDockIconFrameOnly(navModelsLottie, navModelsLottie != targetLottie);
        resetDockIconFrameOnly(navLabLottie, navLabLottie != targetLottie);
        resetDockIconFrameOnly(navSettingsLottie, navSettingsLottie != targetLottie);

        if (targetView != null) {
            targetView.setSelected(true);
            final int selectedIndex = index;
            final int finalActiveColor = activeColor;

            if (targetLottie != null) {
                targetLottie.cancelAnimation();
                if (targetLottie.getComposition() != null) {
                    targetLottie.setFrame(0);
                }
                targetLottie.playAnimation();
            }

            if (navSlidingIndicator != null) {
                final boolean wasNotLaidOut = !targetView.isLaidOut()
                        || targetView.getWidth() == 0
                        || navSlidingIndicator.getWidth() == 0
                        || (navHome != null && navModels != null && navHome.getX() == navModels.getX());
                final boolean instantMove = snapNextDockPill || wasPillHidden || wasNotLaidOut;

                Runnable movePill = () -> {
                    if (navGeneration != gen || isFinishing() || isDestroyed()) return;
                    snapNextDockPill = false;
                    navSlidingIndicator.setTag(R.id.nav_sliding_indicator, null);
                    float targetX = getDockSlotWrapperX(targetView);
                    if (instantMove || tn.eluea.kgpt.util.MotionSystem.shouldReduceMotion(this)) {
                        navSlidingIndicator.setX(targetX);
                        syncDockIconsByIndex(selectedIndex, finalActiveColor, inactiveColor);
                    } else {
                        syncDockIconsToPillX(navSlidingIndicator.getX(), targetX, selectedIndex,
                                finalActiveColor, inactiveColor);
                        tn.eluea.kgpt.util.MotionBlurTransitionHelper.animateSpringX(
                                navSlidingIndicator,
                                targetX,
                                currentX -> {
                                    if (navGeneration == gen) {
                                        syncDockIconsToPillX(currentX, targetX, selectedIndex,
                                                finalActiveColor, inactiveColor);
                                    }
                                });
                    }
                };

                ensureDockLayoutSyncAttached(targetView);
                if (wasNotLaidOut) {
                    syncDockIconsByIndex(selectedIndex, finalActiveColor, inactiveColor);
                    scheduleDockPillAfterLayout(targetView, movePill, gen);
                } else {
                    snapNextDockPill = false;
                    movePill.run();
                }
            } else {
                syncDockIconsByIndex(selectedIndex, finalActiveColor, inactiveColor);
            }
        }
    }

    private float getDockSlotWrapperX(FrameLayout slot) {
        if (slot == null) return 0f;
        float containerX = (navItemsContainer != null) ? navItemsContainer.getX() : 0f;
        return containerX + slot.getX();
    }

    private FrameLayout getDockSlotForIndex(int index) {
        switch (index) {
            case 0: return navHome;
            case 1: return navModels;
            case 2: return navLab;
            case 3: return navSettings;
            default: return null;
        }
    }

    private boolean isDockLayoutReady(FrameLayout targetView) {
        if (targetView == null || navSlidingIndicator == null) return false;
        if (!targetView.isLaidOut() || !navSlidingIndicator.isLaidOut()) return false;
        if (targetView.getWidth() <= 0 || navSlidingIndicator.getWidth() <= 0) return false;
        if (navItemsContainer != null && !navItemsContainer.isLaidOut()) return false;
        return !(navHome != null && navModels != null && navHome.getX() == navModels.getX());
    }

    private void scheduleDockPillAfterLayout(FrameLayout targetView, Runnable movePill, int gen) {
        if (targetView == null || navSlidingIndicator == null) return;
        navSlidingIndicator.setTag(R.id.nav_sliding_indicator, gen);
        final android.view.ViewTreeObserver.OnGlobalLayoutListener listener =
                new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override
                    public void onGlobalLayout() {
                        if (navGeneration != gen || isFinishing() || isDestroyed()) {
                            removeSelf();
                            return;
                        }
                        if (!isDockLayoutReady(targetView)) {
                            return;
                        }
                        removeSelf();
                        if (navSlidingIndicator != null) {
                            navSlidingIndicator.setTag(R.id.nav_sliding_indicator, null);
                        }
                        movePill.run();
                    }

                    private void removeSelf() {
                        android.view.ViewTreeObserver vto = targetView.getViewTreeObserver();
                        if (vto != null && vto.isAlive()) {
                            vto.removeOnGlobalLayoutListener(this);
                        }
                    }
                };
        targetView.getViewTreeObserver().addOnGlobalLayoutListener(listener);
    }

    private void ensureDockLayoutSyncAttached(FrameLayout targetView) {
        if (navSlidingIndicator == null || Boolean.TRUE.equals(navSlidingIndicator.getTag(R.id.nav_items_container))) {
            return;
        }
        navSlidingIndicator.setTag(R.id.nav_items_container, Boolean.TRUE);
        View.OnLayoutChangeListener dockLayoutSyncListener = (v, left, top, right, bottom,
                                                              oldLeft, oldTop, oldRight, oldBottom) -> {
            if (isFinishing() || isDestroyed() || navSlidingIndicator == null) return;
            if (navSlidingIndicator.getTag(R.id.nav_sliding_indicator) != null) return;
            if (left == oldLeft && right == oldRight && (right - left) == (oldRight - oldLeft)) {
                return;
            }
            FrameLayout activeSlot = getDockSlotForIndex(currentNavIndex);
            if (activeSlot != null
                    && navSlidingIndicator.getVisibility() == View.VISIBLE
                    && isDockLayoutReady(activeSlot)) {
                navSlidingIndicator.setX(getDockSlotWrapperX(activeSlot));
            }
        };
        View[] tracked = new View[]{
                navItemsContainer, navSlidingIndicator, navHome, navModels, navLab, navSettings
        };
        for (View view : tracked) {
            if (view != null) {
                view.addOnLayoutChangeListener(dockLayoutSyncListener);
            }
        }
    }

    private void resetDockIconFrameOnly(com.airbnb.lottie.LottieAnimationView lottie, boolean shouldReset) {
        if (lottie == null || !shouldReset) return;
        lottie.cancelAnimation();
        lottie.pauseAnimation();
        if (lottie.getComposition() != null) {
            lottie.setFrame(0);
        }
    }

    private void syncDockIconsUniform(int color) {
        tn.eluea.kgpt.util.LottieHelper.tint(navHomeLottie, color);
        tn.eluea.kgpt.util.LottieHelper.tint(navModelsLottie, color);
        tn.eluea.kgpt.util.LottieHelper.tint(navLabLottie, color);
        tn.eluea.kgpt.util.LottieHelper.tint(navSettingsLottie, color);
    }

    private void syncDockIconsByIndex(int selectedIndex, int activeColor, int inactiveColor) {
        com.airbnb.lottie.LottieAnimationView[] lotties = new com.airbnb.lottie.LottieAnimationView[]{
                navHomeLottie, navModelsLottie, navLabLottie, navSettingsLottie};
        for (int i = 0; i < lotties.length; i++) {
            if (lotties[i] != null) {
                tn.eluea.kgpt.util.LottieHelper.tint(lotties[i], i == selectedIndex ? activeColor : inactiveColor);
            }
        }
    }

    private void syncDockIconsToPillX(float pillX, float targetX, int selectedIndex,
                                      int activeColor, int inactiveColor) {
        FrameLayout[] slots = new FrameLayout[]{navHome, navModels, navLab, navSettings};
        com.airbnb.lottie.LottieAnimationView[] lotties = new com.airbnb.lottie.LottieAnimationView[]{
                navHomeLottie, navModelsLottie, navLabLottie, navSettingsLottie};

        float pillW = (navSlidingIndicator != null && navSlidingIndicator.getWidth() > 0)
                ? navSlidingIndicator.getWidth()
                : (navHome != null ? navHome.getWidth() : 0);
        if (pillW <= 1f || slots[0] == null || slots[0].getWidth() <= 0
                || (slots[1] != null && slots[0].getX() == slots[1].getX())
                || Math.abs(pillX - targetX) <= 1.5f) {
            syncDockIconsByIndex(selectedIndex, activeColor, inactiveColor);
            return;
        }

        float pillCenterX = pillX + pillW * 0.5f;
        float blendSpan = pillW * 0.85f;
        for (int i = 0; i < slots.length; i++) {
            FrameLayout slot = slots[i];
            com.airbnb.lottie.LottieAnimationView lottie = lotties[i];
            if (slot == null || lottie == null) continue;

            float slotCenterX = getDockSlotWrapperX(slot) + slot.getWidth() * 0.5f;
            float dist = Math.abs(pillCenterX - slotCenterX);
            float ratio = Math.max(0f, Math.min(1f, 1f - dist / blendSpan));
            float smooth = ratio * ratio * (3f - 2f * ratio);
            int color = (int) navColorEvaluator.evaluate(smooth, inactiveColor, activeColor);
            tn.eluea.kgpt.util.LottieHelper.tint(lottie, color);
        }
    }

    public void navigateToModels() {
        loadDockFragment(null, 1);
        updateNavSelection(1);
    }

    public void navigateToApiKeys() {
        loadFragmentWithBlur(new ApiKeysFragment(), "api_keys");
        updateNavSelection(-1); // ApiKeys is not a dock destination
    }

    public void navigateToAiInvocation() {
        loadFragmentWithBlur(new AiInvocationFragment(), "ai_invocation");
        updateNavSelection(-1);
    }

    public void navigateToLab() {
        loadFragmentWithBlur(new tn.eluea.kgpt.ui.lab.LabFragment(), "lab");
        updateNavSelection(-1);
    }

    public void navigateToAppTrigger() {
        loadFragmentWithBlur(new tn.eluea.kgpt.ui.lab.apptrigger.AppTriggerFragment(), "app_trigger");
        updateNavSelection(-1);
    }

    public void navigateToTextActions() {
        loadFragmentWithBlur(new tn.eluea.kgpt.ui.lab.textactions.TextActionsFragment(), "text_actions");
        updateNavSelection(-1);
    }

    public void navigateToGboardVision() {
        loadFragmentWithBlur(new tn.eluea.kgpt.ui.lab.vision.GboardVisionFragment(), "gboard_vision");
        updateNavSelection(-1);
    }

    public void navigateToVisionGallery() {
        loadFragmentWithBlur(new tn.eluea.kgpt.ui.lab.vision.VisionGalleryFragment(), "vision_gallery");
        updateNavSelection(-1);
    }

    // onBackPressed removed. Handled by OnBackPressedDispatcher in onCreate.

    public void setDockAction(String text, int iconRes, View.OnClickListener listener) {
        if (floatingDock == null || dockActionContainer == null)
            return;

        View navView = (navItemsWrapper != null) ? navItemsWrapper : navItemsContainer;
        if (navView == null) return;

        // Check if we're switching from navigation mode to action mode
        boolean isFromNavigation = navView.getVisibility() == View.VISIBLE;

        // Check if we're already in action mode (switching between actions)
        boolean isAlreadyInActionMode = dockActionContainer.getVisibility() == View.VISIBLE;

        if (isFromNavigation) {
            // Transition from Navigation to Action mode with animation
            animateNavToActionMode(text, iconRes, listener);
        } else if (isAlreadyInActionMode) {
            // Already in action mode - animate content change
            animateDockContentChange(text, iconRes, listener);
        } else {
            // Fallback: just set it up directly
            navView.setVisibility(View.GONE);
            dockActionContainer.setVisibility(View.VISIBLE);
            dockActionText.setText(text);
            setupDockActionIcon(iconRes);
            applyDockActionStyle();
            floatingDock.setOnClickListener(listener);
        }
    }

    private void animateNavToActionMode(String text, int iconRes, View.OnClickListener listener) {
        View navView = (navItemsWrapper != null) ? navItemsWrapper : navItemsContainer;
        if (navView == null) return;

        // Cancel any pending animations
        navView.animate().cancel();
        dockActionContainer.animate().cancel();
        dockActionText.animate().cancel();
        if (dockActionIcon != null) dockActionIcon.animate().cancel();
        if (dockActionLottie != null) dockActionLottie.animate().cancel();

        // Fade out navigation items wrapper (including sliding indicator pill)
        navView.animate()
                .alpha(0f)
                .scaleX(0.95f)
                .scaleY(0.95f)
                .setDuration(100)
                .setInterpolator(new android.view.animation.AccelerateInterpolator())
                .withEndAction(() -> {
                    // Hide nav wrapper completely
                    navView.setVisibility(View.GONE);
                    navView.setAlpha(1f);
                    navView.setScaleX(1f);
                    navView.setScaleY(1f);

                    // Set up action content
                    dockActionText.setText(text);
                    setupDockActionIcon(iconRes);
                    applyDockActionStyle();
                    floatingDock.setOnClickListener(v -> {
                        if (dockActionLottie != null && dockActionLottie.getVisibility() == View.VISIBLE) {
                            int onPrimaryContainer = com.google.android.material.color.MaterialColors.getColor(this,
                                    com.google.android.material.R.attr.colorOnPrimaryContainer,
                                    ContextCompat.getColor(this, R.color.primary));
                            tn.eluea.kgpt.util.LottieHelper.playOnce(dockActionLottie, onPrimaryContainer);
                        }
                        if (listener != null) {
                            listener.onClick(v);
                        }
                    });

                    // Prepare for animation
                    boolean isRtl = getWindow().getDecorView().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
                    float dx = isRtl ? -10f : 10f;
                    dockActionContainer.setAlpha(0f);
                    dockActionContainer.setScaleX(0.95f);
                    dockActionContainer.setScaleY(0.95f);
                    dockActionIcon.setTranslationX(dx);
                    dockActionIcon.setAlpha(0f);
                    dockActionLottie.setTranslationX(dx);
                    dockActionLottie.setAlpha(0f);
                    dockActionText.setTranslationX(dx);
                    dockActionText.setAlpha(0f);
                    dockActionContainer.setVisibility(View.VISIBLE);

                    // Animate container in with subtle overshoot
                    dockActionContainer.animate()
                            .alpha(1f)
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(160)
                            .setInterpolator(new android.view.animation.OvershootInterpolator(1.2f))
                            .start();

                    // Animate content sliding in
                    View activeIconView = (iconRes == R.drawable.ic_add) ? dockActionLottie : dockActionIcon;
                    activeIconView.animate()
                            .alpha(1f)
                            .translationX(0f)
                            .setDuration(160)
                            .setInterpolator(new android.view.animation.DecelerateInterpolator())
                            .start();

                    dockActionText.animate()
                            .alpha(1f)
                            .translationX(0f)
                            .setDuration(160)
                            .setStartDelay(20)
                            .setInterpolator(new android.view.animation.DecelerateInterpolator())
                            .start();
                })
                .start();
    }

    private void animateDockContentChange(String newText, int newIconRes, View.OnClickListener newListener) {
        boolean isRtl = getWindow().getDecorView().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        final float dx = isRtl ? -10f : 10f;
        // Animate icon and text separately for smoother effect
        View currentIconView = (dockActionLottie != null && dockActionLottie.getVisibility() == View.VISIBLE) ? dockActionLottie : dockActionIcon;
        currentIconView.animate()
                .alpha(0f)
                .translationX(-dx)
                .setDuration(80)
                .setInterpolator(new android.view.animation.AccelerateInterpolator())
                .start();

        dockActionText.animate()
                .alpha(0f)
                .translationX(-dx)
                .setDuration(80)
                .setInterpolator(new android.view.animation.AccelerateInterpolator())
                .withEndAction(() -> {
                    // Update content while faded out
                    dockActionText.setText(newText);
                    setupDockActionIcon(newIconRes);
                    applyDockActionStyle();
                    floatingDock.setOnClickListener(v -> {
                        if (dockActionLottie != null && dockActionLottie.getVisibility() == View.VISIBLE) {
                            int onPrimaryContainer = com.google.android.material.color.MaterialColors.getColor(this,
                                    com.google.android.material.R.attr.colorOnPrimaryContainer,
                                    ContextCompat.getColor(this, R.color.primary));
                            tn.eluea.kgpt.util.LottieHelper.playOnce(dockActionLottie, onPrimaryContainer);
                        }
                        if (newListener != null) {
                            newListener.onClick(v);
                        }
                    });

                    // Reset position for incoming animation
                    dockActionIcon.setTranslationX(dx);
                    dockActionLottie.setTranslationX(dx);
                    dockActionText.setTranslationX(dx);

                    // Fade in new content with slide
                    View incomingIconView = (newIconRes == R.drawable.ic_add) ? dockActionLottie : dockActionIcon;
                    incomingIconView.animate()
                            .alpha(1f)
                            .translationX(0f)
                            .setDuration(150)
                            .setInterpolator(new android.view.animation.DecelerateInterpolator())
                            .start();

                    dockActionText.animate()
                            .alpha(1f)
                            .translationX(0f)
                            .setDuration(150)
                            .setStartDelay(20)
                            .setInterpolator(new android.view.animation.DecelerateInterpolator())
                            .start();
                })
                .start();
    }

    private void setupDockActionIcon(int iconRes) {
        int onPrimaryContainer = com.google.android.material.color.MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorOnPrimaryContainer,
                ContextCompat.getColor(this, R.color.primary));

        if (iconRes == R.drawable.ic_add) {
            if (dockActionIcon != null) dockActionIcon.setVisibility(View.GONE);
            if (dockActionLottie != null) {
                dockActionLottie.setVisibility(View.VISIBLE);
                tn.eluea.kgpt.util.LottieHelper.playOnce(dockActionLottie, onPrimaryContainer);
            }
        } else {
            if (dockActionLottie != null) dockActionLottie.setVisibility(View.GONE);
            if (dockActionIcon != null) {
                dockActionIcon.setVisibility(View.VISIBLE);
                dockActionIcon.setImageResource(iconRes);
                dockActionIcon.setColorFilter(onPrimaryContainer);
            }
        }
    }

    private void applyDockActionStyle() {
        int primaryContainer = com.google.android.material.color.MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorPrimaryContainer,
                ContextCompat.getColor(this, R.color.primary_light));
        int onPrimaryContainer = com.google.android.material.color.MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorOnPrimaryContainer,
                ContextCompat.getColor(this, R.color.primary));

        floatingDock.setBackgroundTintList(ColorStateList.valueOf(primaryContainer));
        dockActionText.setTextColor(onPrimaryContainer);
        if (dockActionIcon != null) {
            dockActionIcon.setColorFilter(onPrimaryContainer);
        }
        if (dockActionLottie != null && dockActionLottie.getVisibility() == View.VISIBLE) {
            tn.eluea.kgpt.util.LottieHelper.tint(dockActionLottie, onPrimaryContainer);
        }
    }

    public void showDockNavigation() {
        if (floatingDock == null || dockActionContainer == null)
            return;

        View navView = (navItemsWrapper != null) ? navItemsWrapper : navItemsContainer;
        if (navView == null) return;

        // Cancel any pending animations
        dockActionContainer.animate().cancel();
        dockActionText.animate().cancel();
        if (dockActionIcon != null) dockActionIcon.animate().cancel();
        if (dockActionLottie != null) dockActionLottie.animate().cancel();
        navView.animate().cancel();

        dockActionContainer.setVisibility(View.GONE);
        dockActionContainer.setAlpha(0f);

        navView.setVisibility(View.VISIBLE);
        navView.setAlpha(1f);
        navView.setScaleX(1f);
        navView.setScaleY(1f);

        // Restore Dock Style
        int surfaceContainer = com.google.android.material.color.MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorSurfaceContainer,
                ContextCompat.getColor(this, R.color.container_background));

        floatingDock.setBackgroundTintList(ColorStateList.valueOf(surfaceContainer));
        floatingDock.setOnClickListener(null); // Disable action click
        floatingDock.setClickable(false); // Let events pass to children

        // Align the sliding pill cleanly when returning from sub-screens
        snapNextDockPill = true;
        updateNavSelection(currentNavIndex >= 0 ? currentNavIndex : (lastDockNavIndex >= 0 ? lastDockNavIndex : 0));
    }

    public void updateSnowObstacles(java.util.List<android.graphics.Rect> obstacles) {
        if (snowfallView != null) {
            android.graphics.Rect dockRect = null;
            if (floatingDock != null && floatingDock.getVisibility() == View.VISIBLE) {
                dockRect = new android.graphics.Rect();
                floatingDock.getGlobalVisibleRect(dockRect);
            }
            snowfallView.updateObstacles(obstacles, dockRect);
        }
    }

    public void onContentScrolled() {
        onContentScrolled(60f);
    }

    public void onContentScrolled(float scrollDeltaY) {
        if (snowfallView != null && snowfallView.getVisibility() == View.VISIBLE) {
            float impulse = scrollDeltaY >= 0 ? -85f : -45f;
            snowfallView.shakeOff(impulse * getResources().getDisplayMetrics().density);
        }
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        if (snowfallView != null && snowfallView.getVisibility() == View.VISIBLE) {
            int action = ev.getAction();
            boolean active = (action == android.view.MotionEvent.ACTION_DOWN
                    || action == android.view.MotionEvent.ACTION_MOVE);
            snowfallView.updateFinger(ev.getX(), ev.getY(), active);
        }
        return super.dispatchTouchEvent(ev);
    }
}
