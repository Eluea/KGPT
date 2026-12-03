/*
 * Copyright (c) 2025 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.provider;

import android.util.Log;
import java.io.File;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * Modern Config Reader supporting LSPosed API 102 RemotePreferences first,
 * with legacy XSharedPreferences reflection and SPManager/ConfigClient fallbacks.
 */
public class XposedConfigReader {
    private static final String TAG = "KGPT_XposedConfig";
    private static final String KGPT_PACKAGE = "tn.eluea.kgpt";
    private static final String PREF_NAME = "keyboard_gpt";
    private static final String REMOTE_PREF_GROUP = "kgpt_config";

    private static Object xPrefs = null;
    private static boolean prefsAvailable = false;
    private static boolean initialized = false;
    private static final Map<String, Object> cache = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile long lastReload = 0;
    private static final long RELOAD_INTERVAL = 1000;

    private static Method reloadMethod;
    private static Method getStringMethod;
    private static Method getBooleanMethod;
    private static Method getIntMethod;
    private static Method getFileMethod;

    private static android.content.SharedPreferences getModernRemotePrefs() {
        try {
            tn.eluea.kgpt.MainHook hook = tn.eluea.kgpt.MainHook.getInstance();
            if (hook != null) {
                android.content.SharedPreferences rp = hook.getRemotePreferences(REMOTE_PREF_GROUP);
                if (rp != null) return rp;
            }
        } catch (Throwable t) {
            Log.d(TAG, "MainHook remotePrefs unavailable: " + t.getMessage());
        }
        try {
            io.github.libxposed.service.XposedService svc = tn.eluea.kgpt.util.LSPosedHelper.getService();
            if (svc != null) {
                return svc.getRemotePreferences(REMOTE_PREF_GROUP);
            }
        } catch (Throwable t) {
            Log.d(TAG, "LSPosedHelper remotePrefs unavailable: " + t.getMessage());
        }
        return null;
    }
    
    private static synchronized void initPrefs() {
        if (initialized) {
            return;
        }
        initialized = true;
        
        try {
            Class<?> xPrefsClass = Class.forName("de.robv.android.xposed.XSharedPreferences");
            reloadMethod = xPrefsClass.getMethod("reload");
            getStringMethod = xPrefsClass.getMethod("getString", String.class, String.class);
            getBooleanMethod = xPrefsClass.getMethod("getBoolean", String.class, boolean.class);
            getIntMethod = xPrefsClass.getMethod("getInt", String.class, int.class);
            getFileMethod = xPrefsClass.getMethod("getFile");

            xPrefs = xPrefsClass.getConstructor(String.class, String.class).newInstance(KGPT_PACKAGE, PREF_NAME);
            
            File file = (File) getFileMethod.invoke(xPrefs);
            if (file != null && file.canRead()) {
                prefsAvailable = true;
                reloadMethod.invoke(xPrefs);
                Log.d(TAG, "XSharedPreferences initialized successfully via reflection");
            } else {
                prefsAvailable = false;
            }
        } catch (Throwable e) {
            prefsAvailable = false;
            Log.d(TAG, "XSharedPreferences not available in this environment (using ConfigProvider IPC)");
        }
    }
    
    private static void reloadIfNeeded() {
        if (!prefsAvailable || xPrefs == null || reloadMethod == null) return;
        
        long now = System.currentTimeMillis();
        if (now - lastReload > RELOAD_INTERVAL) {
            try {
                reloadMethod.invoke(xPrefs);
                if (getFileMethod != null) {
                    File file = (File) getFileMethod.invoke(xPrefs);
                    prefsAvailable = file != null && file.canRead();
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to reload: " + e.getMessage());
            }
            cache.clear();
            lastReload = now;
        }
    }
    
    public static void forceReload() {
        cache.clear();
        lastReload = System.currentTimeMillis();
        if (xPrefs == null) {
            initPrefs();
            return;
        }
        try {
            if (reloadMethod != null) {
                reloadMethod.invoke(xPrefs);
            }
        } catch (Exception e) {
            Log.e(TAG, "Force reload failed: " + e.getMessage());
        }
    }

    public static String getString(String key, String defaultValue) {
        // 1. LSPosed Modern API 102 RemotePreferences (live in-memory mirror)
        try {
            android.content.SharedPreferences rp = getModernRemotePrefs();
            if (rp != null && rp.contains(key)) {
                String v = rp.getString(key, null);
                if (v != null) {
                    cache.put(key, v);
                    return v;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "RemotePreferences getString failed for " + key + ": " + t.getMessage());
        }

        // 2. SPManager / ConfigProvider fallback if initialized in this process
        try {
            if (tn.eluea.kgpt.SPManager.isReady()) {
                String v = tn.eluea.kgpt.SPManager.getInstance().getClient().getString(key, null);
                if (v != null) {
                    cache.put(key, v);
                    return v;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "SPManager fallback getString failed for " + key + ": " + t.getMessage());
        }

        // 3. Legacy XSharedPreferences reflection fallback
        initPrefs();
        if (!prefsAvailable || xPrefs == null || getStringMethod == null) {
            return defaultValue;
        }
        reloadIfNeeded();
        if (cache.containsKey(key)) {
            Object value = cache.get(key);
            return value != null ? value.toString() : defaultValue;
        }
        try {
            String value = (String) getStringMethod.invoke(xPrefs, key, null);
            if (value != null) {
                cache.put(key, value);
                return value;
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to read string: " + key, e);
        }
        return defaultValue;
    }

    public static boolean getBoolean(String key, boolean defaultValue) {
        // 1. LSPosed Modern API 102 RemotePreferences
        try {
            android.content.SharedPreferences rp = getModernRemotePrefs();
            if (rp != null && rp.contains(key)) {
                boolean v = rp.getBoolean(key, defaultValue);
                cache.put(key, v);
                return v;
            }
        } catch (Throwable t) {
            Log.w(TAG, "RemotePreferences getBoolean failed for " + key + ": " + t.getMessage());
        }

        // 2. SPManager / ConfigProvider fallback if initialized in this process
        try {
            if (tn.eluea.kgpt.SPManager.isReady()) {
                boolean v = tn.eluea.kgpt.SPManager.getInstance().getClient().getBoolean(key, defaultValue);
                cache.put(key, v);
                return v;
            }
        } catch (Throwable t) {
            Log.w(TAG, "SPManager fallback getBoolean failed for " + key + ": " + t.getMessage());
        }

        // 3. Legacy XSharedPreferences reflection fallback
        initPrefs();
        if (!prefsAvailable || xPrefs == null || getBooleanMethod == null) {
            return defaultValue;
        }
        reloadIfNeeded();
        if (cache.containsKey(key)) {
            Object value = cache.get(key);
            if (value instanceof Boolean) {
                return (Boolean) value;
            }
        }
        try {
            Boolean value = (Boolean) getBooleanMethod.invoke(xPrefs, key, defaultValue);
            if (value != null) {
                cache.put(key, value);
                return value;
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to read boolean: " + key, e);
        }
        return defaultValue;
    }

    public static int getInt(String key, int defaultValue) {
        // 1. LSPosed Modern API 102 RemotePreferences
        try {
            android.content.SharedPreferences rp = getModernRemotePrefs();
            if (rp != null && rp.contains(key)) {
                int v = rp.getInt(key, defaultValue);
                cache.put(key, v);
                return v;
            }
        } catch (Throwable t) {
            Log.w(TAG, "RemotePreferences getInt failed for " + key + ": " + t.getMessage());
        }

        // 2. SPManager / ConfigProvider fallback if initialized in this process
        try {
            if (tn.eluea.kgpt.SPManager.isReady()) {
                int v = tn.eluea.kgpt.SPManager.getInstance().getClient().getInt(key, defaultValue);
                cache.put(key, v);
                return v;
            }
        } catch (Throwable t) {
            Log.w(TAG, "SPManager fallback getInt failed for " + key + ": " + t.getMessage());
        }

        // 3. Legacy XSharedPreferences reflection fallback
        initPrefs();
        if (!prefsAvailable || xPrefs == null || getIntMethod == null) {
            return defaultValue;
        }
        reloadIfNeeded();
        if (cache.containsKey(key)) {
            Object value = cache.get(key);
            if (value instanceof Number) {
                return ((Number) value).intValue();
            }
        }
        try {
            Integer value = (Integer) getIntMethod.invoke(xPrefs, key, defaultValue);
            if (value != null) {
                cache.put(key, value);
                return value;
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to read int: " + key, e);
        }
        return defaultValue;
    }

    public static synchronized boolean isAvailable() {
        if (getModernRemotePrefs() != null) {
            return true;
        }
        initPrefs();
        return prefsAvailable;
    }

    public static String getDebugInfo() {
        initPrefs();
        return "RemotePrefs available: " + (getModernRemotePrefs() != null)
                + ", XSharedPreferences available: " + prefsAvailable;
    }
    
    public static void clearCache() {
        cache.clear();
        lastReload = 0;
    }
}
