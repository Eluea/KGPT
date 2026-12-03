/*
 * Copyright (c) 2025 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
/*
 * KGPT - AI in your keyboard
 * Copyright (C) 2024-2025 Amr Aldeeb @Eluea
 * 
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * 
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 */
package tn.eluea.kgpt;

import android.app.Application;
import android.content.SharedPreferences;
import android.os.UserManager;

import androidx.appcompat.app.AppCompatDelegate;

/**
 * Application class for KGPT.
 * Handles global theme initialization to ensure consistent theming across all
 * activities.
 */
public class KGPTApplication extends Application {

    private static final String PREF_NAME = "keyboard_gpt_ui";
    private static final String PREF_THEME = "theme_mode";

    private static KGPTApplication instance;
    private final java.util.List<java.lang.ref.WeakReference<android.app.Activity>> activityList = new java.util.ArrayList<>();

    public static KGPTApplication getInstance() {
        return instance;
    }

    public static android.content.Context getContext() {
        return instance.getApplicationContext();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;

        boolean unlocked = tn.eluea.kgpt.util.SafePrefs.isUserUnlocked(this);

        // Initialize SPManager to ensure we can read prefs (ConfigProvider supports Direct Boot)
        tn.eluea.kgpt.SPManager.init(this);

        // Initialize LSPosed Modern Service helper & mirror authoritative local prefs to RemotePreferences on bind
        tn.eluea.kgpt.util.LSPosedHelper.init(this);
        tn.eluea.kgpt.util.LSPosedHelper.addServiceBindListener(() -> {
            java.util.concurrent.Executors.newSingleThreadExecutor().execute(() -> {
                try {
                    if (SPManager.isReady()) {
                        SPManager.getInstance().getClient().syncProviderToRemote();
                    }
                } catch (Throwable t) {
                    android.util.Log.w("KGPTApplication", "RemotePreferences sync on bind failed: " + t.getMessage());
                }
            });
        }, null);
        registerGlobalHeartbeatPongReceiver();

        // Apply theme globally before any activity is created
        applyGlobalTheme();

        // Sync component state (ProcessTextActivity) with preferences
        syncComponentState();

        if (unlocked) {
            initializePostUnlockComponents();
        } else {
            // Defer credential-storage dependent initialization until user unlocks the device
            android.content.IntentFilter unlockFilter =
                    new android.content.IntentFilter(android.content.Intent.ACTION_USER_UNLOCKED);
            registerReceiver(new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(android.content.Context context, android.content.Intent intent) {
                    if (android.content.Intent.ACTION_USER_UNLOCKED.equals(intent.getAction())) {
                        try {
                            unregisterReceiver(this);
                        } catch (Exception e) {
                            android.util.Log.w("KGPTApplication", "Receiver unregister warning: " + e.getMessage());
                        }
                        tn.eluea.kgpt.SPManager.init(getApplicationContext());
                        tn.eluea.kgpt.util.LocaleHelper.setLocale(
                                getApplicationContext(),
                                tn.eluea.kgpt.util.LocaleHelper.getLanguage(getApplicationContext())
                        );
                        applyGlobalTheme();
                        initializePostUnlockComponents();
                        tn.eluea.kgpt.util.Logger.log(
                                "KGPTApplication: Post-unlock initialization completed after ACTION_USER_UNLOCKED");
                    }
                }
            }, unlockFilter);
        }

        // Register callback for global theming (MaterialYouManager handles Direct Boot safely)
        registerActivityLifecycleCallbacks(new android.app.Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityPreCreated(android.app.Activity activity, android.os.Bundle savedInstanceState) {
                // This is called BEFORE inflation, ensuring theme applies correctly (API 29+)
                tn.eluea.kgpt.util.MaterialYouManager manager =
                        tn.eluea.kgpt.util.MaterialYouManager.getInstance(activity);
                if (manager != null) {
                    manager.applyTheme(activity);
                }
            }

            @Override
            public void onActivityCreated(android.app.Activity activity, android.os.Bundle savedInstanceState) {
                activityList.add(new java.lang.ref.WeakReference<>(activity));
                if (android.os.Build.VERSION.SDK_INT < 29) {
                    tn.eluea.kgpt.util.MaterialYouManager manager =
                            tn.eluea.kgpt.util.MaterialYouManager.getInstance(activity);
                    if (manager != null) {
                        manager.applyTheme(activity);
                    }
                }
            }

            @Override
            public void onActivityStarted(android.app.Activity activity) {
            }

            @Override
            public void onActivityResumed(android.app.Activity activity) {
            }

            @Override
            public void onActivityPaused(android.app.Activity activity) {
            }

            @Override
            public void onActivityStopped(android.app.Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(android.app.Activity activity, android.os.Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(android.app.Activity activity) {
                java.util.Iterator<java.lang.ref.WeakReference<android.app.Activity>> it = activityList.iterator();
                while (it.hasNext()) {
                    java.lang.ref.WeakReference<android.app.Activity> ref = it.next();
                    if (ref.get() == null || ref.get() == activity) {
                        it.remove();
                    }
                }
            }
        });
    }

    @Override
    protected void attachBaseContext(android.content.Context base) {
        // Attach LocaleHelper to apply language settings
        super.attachBaseContext(tn.eluea.kgpt.util.LocaleHelper.onAttach(base, "en"));
    }

    @Override
    public void onConfigurationChanged(@androidx.annotation.NonNull android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        tn.eluea.kgpt.util.LocaleHelper.onAttach(this);
    }

    public void recreateAllActivities() {
        for (java.lang.ref.WeakReference<android.app.Activity> ref : activityList) {
            android.app.Activity activity = ref.get();
            if (activity != null) {
                activity.recreate();
            }
        }
    }

    private void registerGlobalHeartbeatPongReceiver() {
        try {
            android.content.IntentFilter filter =
                    new android.content.IntentFilter("tn.eluea.kgpt.ACTION_MODULE_STATUS_PONG");
            androidx.core.content.ContextCompat.registerReceiver(
                    this,
                    new android.content.BroadcastReceiver() {
                        @Override
                        public void onReceive(android.content.Context context, android.content.Intent intent) {
                            if (intent == null || !SPManager.isReady()) return;
                            long now = System.currentTimeMillis();
                            String pkg = intent.getStringExtra("pkg");
                            SPManager.getInstance().getConfigClient()
                                    .putString("module_activation_heartbeat", String.valueOf(now));
                            if (pkg != null && !pkg.isEmpty()) {
                                SPManager.getInstance().getConfigClient()
                                        .putString("module_activation_process", pkg);
                            }
                        }
                    },
                    filter,
                    androidx.core.content.ContextCompat.RECEIVER_EXPORTED
            );
        } catch (Throwable t) {
            android.util.Log.w("KGPTApplication", "Failed to register heartbeat PONG receiver: " + t.getMessage());
        }
    }

    private void syncComponentState() {
        try {
            tn.eluea.kgpt.provider.ConfigClient configClient = new tn.eluea.kgpt.provider.ConfigClient(this);
            boolean enabled = configClient.getBoolean("text_actions_enabled", false);
            configClient.destroy();
            syncProcessTextComponentState(this, enabled);
        } catch (Exception e) {
            tn.eluea.kgpt.util.Logger.error("KGPTApplication: Failed to sync component state: " + e.getMessage());
        }
    }

    public static void syncProcessTextComponentState(android.content.Context context, boolean enabled) {
        if (context == null) return;
        try {
            android.content.pm.PackageManager pm = context.getPackageManager();
            android.content.ComponentName componentName = new android.content.ComponentName(
                    context, tn.eluea.kgpt.features.textactions.ui.ProcessTextActivity.class);

            int newState = enabled ? android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    : android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED;

            if (pm.getComponentEnabledSetting(componentName) != newState) {
                pm.setComponentEnabledSetting(componentName, newState, android.content.pm.PackageManager.DONT_KILL_APP);
            }
            tn.eluea.kgpt.util.Logger
                    .log("KGPTApplication: ProcessTextActivity state synced to: " + (enabled ? "ENABLED" : "DISABLED"));
        } catch (Exception e) {
            tn.eluea.kgpt.util.Logger.error("KGPTApplication: Failed to sync ProcessTextActivity state: " + e.getMessage());
        }
    }

    private void initializePostUnlockComponents() {
        ensureWinterDefaultV416(this);
        ensureTextActionsDefaultDisabled(this);
        tn.eluea.kgpt.util.MaterialYouManager.getInstance(this);

        // Initialize Update Checker (WorkManager requires credential-encrypted DB)
        initializeUpdateChecker();

        // Pre-initialize DownloaderEngine in background thread only if Downloader Split is installed
        java.util.concurrent.Executors.newSingleThreadExecutor().execute(() -> {
            try {
                tn.eluea.kgpt.core.downloader.DownloaderBridge.initIfInstalled(this);
            } catch (Throwable t) {
                android.util.Log.e("KGPTApplication", "DownloaderEngine pre-init error", t);
            }
        });
    }

    /**
     * Initialize the update checker.
     * Schedules periodic update checks using WorkManager based on user settings.
     */
    private void initializeUpdateChecker() {
        try {
            if (SPManager.isReady() && SPManager.getInstance().getUpdateCheckEnabled()) {
                int intervalHours = SPManager.getInstance().getUpdateCheckInterval();
                tn.eluea.kgpt.updater.UpdateWorker.scheduleUpdateCheck(this, intervalHours);
                tn.eluea.kgpt.util.Logger
                        .log("KGPTApplication: Update checker scheduled every " + intervalHours + " hours");
            } else {
                tn.eluea.kgpt.updater.UpdateWorker.cancelUpdateCheck(this);
                tn.eluea.kgpt.util.Logger.log("KGPTApplication: Update checker disabled");
            }
        } catch (Exception e) {
            tn.eluea.kgpt.util.Logger.error("KGPTApplication: Failed to initialize update checker: " + e.getMessage());
        }
    }

    public static void ensureWinterDefaultV416(android.content.Context context) {
        SharedPreferences uiPrefs = tn.eluea.kgpt.util.SafePrefs.get(context, PREF_NAME);
        if (uiPrefs != null && !uiPrefs.contains("winter_mode")) {
            uiPrefs.edit()
                    .putBoolean("winter_mode", false)
                    .apply();
            if (SPManager.isReady()) {
                SPManager.getInstance().getConfigClient().putBoolean("winter_mode", false);
            }
        }
    }

    public static void ensureTextActionsDefaultDisabled(android.content.Context context) {
        try {
            tn.eluea.kgpt.provider.ConfigClient shared = SPManager.isReady()
                    ? SPManager.getInstance().getConfigClient()
                    : null;
            tn.eluea.kgpt.provider.ConfigClient client = shared != null
                    ? shared
                    : new tn.eluea.kgpt.provider.ConfigClient(context);
            try {
                if (!client.contains("text_actions_enabled")) {
                    client.putBoolean("text_actions_enabled", false);
                    syncProcessTextComponentState(context, false);
                }
            } finally {
                if (shared == null) {
                    client.destroy();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Apply the saved theme preference globally.
     * This ensures all activities use the correct theme mode.
     */
    private void applyGlobalTheme() {
        SharedPreferences prefs = tn.eluea.kgpt.util.SafePrefs.get(this, PREF_NAME);
        if (prefs == null) {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
            return;
        }
        boolean isDarkMode = prefs.getBoolean(PREF_THEME, false);
        applyTheme(isDarkMode);
    }

    /**
     * Static method to apply theme from any context.
     * Call this when theme preference changes.
     */
    public static void applyTheme(boolean isDarkMode) {
        if (isDarkMode) {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
        } else {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
        }
    }

    /**
     * Restarts the application to apply deep system changes (like component
     * enabling/disabling).
     * This kills the process to ensure system cache refresh.
     */
    public static void restartApp(android.content.Context context) {
        restartApp(context, null);
    }

    public static void restartApp(android.content.Context context, Class<?> targetActivity) {
        try {
            android.content.Intent intent;
            if (targetActivity != null) {
                intent = new android.content.Intent(context, targetActivity);
            } else {
                android.content.pm.PackageManager pm = context.getPackageManager();
                intent = pm.getLaunchIntentForPackage(context.getPackageName());
            }

            if (intent != null) {
                intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                        | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
                context.startActivity(intent);
            }
            // Kill process to force system cache refresh
            android.os.Process.killProcess(android.os.Process.myPid());
            System.exit(0);
        } catch (Exception e) {
            tn.eluea.kgpt.util.Logger.error("Failed to auto-restart: " + e.getMessage());
        }
    }
}
