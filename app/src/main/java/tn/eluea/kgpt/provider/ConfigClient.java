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
package tn.eluea.kgpt.provider;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client for accessing ConfigProvider.
 * Uses ContentProvider for main app, XSharedPreferences for Xposed module.
 * Thread-safe implementation using ConcurrentHashMap.
 */
public class ConfigClient {

    private static final String TAG = "KGPT_ConfigClient";

    private final ContentResolver mResolver;
    private final Context mContext;
    private final boolean mIsSelfApp;
    // Thread-safe cache using ConcurrentHashMap
    private final Map<String, Object> mCache = new ConcurrentHashMap<>();
    private final Map<String, OnConfigChangeListener> mListeners = new ConcurrentHashMap<>();
    private ContentObserver mObserver;

    // ===== P1 FULL MIGRATION: framework-managed Remote Preferences =====
    // In hooked processes: REMOTE (LSPosed-managed) → ContentProvider → XSharedPreferences.
    // In KGPT's own app: ContentProvider (authoritative disk store) → REMOTE fallback,
    // so early saves before XposedService binds are NEVER masked by stale remote data!
    // ALL writes are DUAL (provider + remote) and synced on XposedService bind.
    private volatile android.content.SharedPreferences remotePrefs = null;
    private volatile long remoteGeneration = -1L;
    private volatile long lastRemoteAttempt = 0L;
    private static final long REMOTE_RETRY_MS = 500L;

    public void invalidateRemoteCache() {
        remotePrefs = null;
        remoteGeneration = -1L;
    }

    private android.content.SharedPreferences getRemote() {
        if (mIsSelfApp) {
            long currentGen = tn.eluea.kgpt.util.LSPosedHelper.getServiceGeneration();
            if (remoteGeneration != currentGen) {
                remotePrefs = null;
                remoteGeneration = currentGen;
            }
        }
        android.content.SharedPreferences existing = remotePrefs;
        if (existing != null) {
            return existing;
        }
        if (!mIsSelfApp) {
            long now = android.os.SystemClock.elapsedRealtime();
            if ((now - lastRemoteAttempt) < REMOTE_RETRY_MS) {
                return null;
            }
            lastRemoteAttempt = now;
        }
        try {
            if (!mIsSelfApp && IS_XPOSED_CONTEXT) {
                tn.eluea.kgpt.MainHook hook = tn.eluea.kgpt.MainHook.getInstance();
                if (hook != null) {
                    remotePrefs = hook.getRemotePreferences("kgpt_config");
                }
            } else {
                io.github.libxposed.service.XposedService svc =
                        tn.eluea.kgpt.util.LSPosedHelper.getService();
                if (svc != null) {
                    remotePrefs = svc.getRemotePreferences("kgpt_config");
                    remoteGeneration = tn.eluea.kgpt.util.LSPosedHelper.getServiceGeneration();
                }
            }
        } catch (Throwable t) {
            remotePrefs = null;
            Log.w(TAG, "Remote preferences unavailable: " + t.getMessage());
        }
        return remotePrefs;
    }

    private void commitOrApply(android.content.SharedPreferences.Editor editor) {
        if (editor == null) return;
        try {
            editor.commit();
        } catch (Throwable t) {
            editor.apply();
        }
    }

    /**
     * Mirrors all authoritative entries from ConfigProvider into LSPosed RemotePreferences.
     * Invoked immediately when XposedService binds so any changes saved before service
     * connection are pushed to hooked keyboard processes without loss.
     */
    public void syncProviderToRemote() {
        if (!mIsSelfApp) return;
        try {
            remotePrefs = null; // refresh from active service
            android.content.SharedPreferences rp = getRemote();
            if (rp == null) return;

            Cursor cursor = mResolver.query(ConfigProvider.CONTENT_URI, null, null, null, null);
            if (cursor == null) return;
            try {
                android.content.SharedPreferences.Editor editor = rp.edit();
                int keyIdx = cursor.getColumnIndex(ConfigProvider.COLUMN_KEY);
                int valIdx = cursor.getColumnIndex(ConfigProvider.COLUMN_VALUE);
                int typeIdx = cursor.getColumnIndex(ConfigProvider.COLUMN_TYPE);
                java.util.Set<String> presentKeys = new java.util.HashSet<>();
                int synced = 0;
                while (cursor.moveToNext()) {
                    if (keyIdx < 0 || valIdx < 0) break;
                    String k = cursor.getString(keyIdx);
                    String v = cursor.getString(valIdx);
                    String type = typeIdx >= 0 ? cursor.getString(typeIdx) : ConfigProvider.TYPE_STRING;
                    if (k == null || v == null) continue;
                    presentKeys.add(k);
                    if (ConfigProvider.TYPE_BOOLEAN.equals(type)) {
                        editor.putBoolean(k, Boolean.parseBoolean(v));
                    } else if (ConfigProvider.TYPE_INT.equals(type)) {
                        try {
                            editor.putInt(k, Integer.parseInt(v));
                        } catch (NumberFormatException e) {
                            editor.putString(k, v);
                        }
                    } else {
                        editor.putString(k, v);
                    }
                    synced++;
                }
                // Prune keys deleted from ConfigProvider while XposedService was unbound
                try {
                    java.util.Map<String, ?> remoteAll = rp.getAll();
                    if (remoteAll != null) {
                        for (String existingKey : remoteAll.keySet()) {
                            if (existingKey != null && !presentKeys.contains(existingKey)) {
                                editor.remove(existingKey);
                            }
                        }
                    }
                } catch (Throwable ignoredPrune) {
                }
                commitOrApply(editor);
                Log.d(TAG, "Synced " + synced + " entries from ConfigProvider to RemotePreferences");
            } finally {
                cursor.close();
            }
        } catch (Throwable t) {
            Log.w(TAG, "syncProviderToRemote failed: " + t.getMessage());
        }
    }

    // Flag to check if we're in Xposed context
    private static final boolean IS_XPOSED_CONTEXT;
    static {
        boolean xposedAvailable = false;
        try {
            Class.forName("io.github.libxposed.api.XposedModule");
            xposedAvailable = true;
        } catch (ClassNotFoundException e) {
            try {
                Class.forName("de.robv.android.xposed.XSharedPreferences");
                xposedAvailable = true;
            } catch (ClassNotFoundException ignored) {
                xposedAvailable = false;
            }
        }
        IS_XPOSED_CONTEXT = xposedAvailable;
    }

    public interface OnConfigChangeListener {
        void onConfigChanged(String key, Object newValue);
    }

    public ConfigClient(Context context) {
        this(context, true);
    }

    public ConfigClient(Context context, boolean registerObserver) {
        mContext = context;
        mIsSelfApp = context != null && "tn.eluea.kgpt".equals(context.getPackageName());
        mResolver = context.getContentResolver();
        if (mIsSelfApp && registerObserver) {
            setupObserver();
        }
    }

    private void setupObserver() {
        mObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
            @Override
            public void onChange(boolean selfChange, Uri uri) {
                if (uri != null) {
                    String key = uri.getLastPathSegment();
                    if (key != null && !key.equals("config")) {
                        mCache.remove(key);
                        Object newValue = getString(key, null);
                        OnConfigChangeListener listener = mListeners.get(key);
                        if (listener != null) {
                            listener.onConfigChanged(key, newValue);
                        }
                        OnConfigChangeListener globalListener = mListeners.get("*");
                        if (globalListener != null) {
                            globalListener.onConfigChanged(key, newValue);
                        }
                    } else {
                        mCache.clear();
                    }
                }
            }
        };

        try {
            mResolver.registerContentObserver(ConfigProvider.CONTENT_URI, true, mObserver);
        } catch (Exception e) {
            Log.w(TAG, "Failed to register observer", e);
        }
    }

    public void registerListener(String key, OnConfigChangeListener listener) {
        mListeners.put(key, listener);
    }

    public void registerGlobalListener(OnConfigChangeListener listener) {
        mListeners.put("*", listener);
    }

    public void unregisterListener(String key) {
        mListeners.remove(key);
    }

    public boolean contains(String key) {
        if (key == null) return false;
        if (mCache.containsKey(key)) return true;
        try {
            Uri uri = Uri.withAppendedPath(ConfigProvider.CONTENT_URI, key);
            Cursor cursor = mResolver.query(uri, null, null, null, null);
            if (cursor != null) {
                try {
                    if (cursor.moveToFirst()) {
                        return true;
                    }
                } finally {
                    cursor.close();
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Provider contains check failed for: " + key + " - " + e.getMessage());
        }
        try {
            android.content.SharedPreferences rp = getRemote();
            if (rp != null && rp.contains(key)) {
                return true;
            }
        } catch (Exception e) {
            Log.w(TAG, "Remote contains check failed for: " + key + " - " + e.getMessage());
        }
        return false;
    }

    public String getString(String key, String defaultValue) {
        // In hooked processes, prefer LSPosed RemotePreferences first (zero Binder IPC)
        if (!mIsSelfApp) {
            try {
                android.content.SharedPreferences rp = getRemote();
                if (rp != null) {
                    String v = rp.getString(key, null);
                    if (v != null) {
                        mCache.put(key, v);
                        return v;
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "remote getString failed for: " + key + " - " + e.getMessage());
            }
        }

        // ContentProvider (authoritative store inside KGPT app; fallback IPC for hooked apps)
        try {
            Uri uri = Uri.withAppendedPath(ConfigProvider.CONTENT_URI, key);
            Cursor cursor = mResolver.query(uri, null, null, null, null);
            if (cursor != null) {
                try {
                    if (cursor.moveToFirst()) {
                        String value = cursor.getString(cursor.getColumnIndexOrThrow(ConfigProvider.COLUMN_VALUE));
                        mCache.put(key, value);
                        return value;
                    }
                } finally {
                    cursor.close();
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Provider query failed for: " + key + " - " + e.getMessage());
        }

        // Inside KGPT app, fall back to RemotePreferences if provider had no entry
        if (mIsSelfApp) {
            try {
                android.content.SharedPreferences rp = getRemote();
                if (rp != null) {
                    String v = rp.getString(key, null);
                    if (v != null) {
                        mCache.put(key, v);
                        return v;
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "remote fallback getString failed for: " + key + " - " + e.getMessage());
            }
        }

        return defaultValue;
    }

    public void putString(String key, String value) {
        if (key == null) {
            Log.w(TAG, "putString called with null key - ignoring");
            return;
        }

        try {
            if (value != null) {
                mCache.put(key, value);
            } else {
                mCache.remove(key);
            }
        } catch (Exception e) {
            Log.w(TAG, "Cache operation failed for key: " + key, e);
        }

        if (value == null) {
            try {
                Uri deleteUri = Uri.withAppendedPath(ConfigProvider.CONTENT_URI, key);
                mResolver.delete(deleteUri, null, null);
            } catch (Exception e) {
                Log.w(TAG, "Provider delete failed for: " + key + " - " + e.getMessage());
            }

            if (mIsSelfApp) {
                try {
                    android.content.SharedPreferences rp = getRemote();
                    if (rp != null) {
                        commitOrApply(rp.edit().remove(key));
                    }
                } catch (Exception e) {
                    remotePrefs = null;
                    Log.w(TAG, "remote remove failed for: " + key + " - " + e.getMessage());
                }
            }
            return;
        }

        ContentValues cv = new ContentValues();
        cv.put(ConfigProvider.COLUMN_KEY, key);
        cv.put(ConfigProvider.COLUMN_VALUE, value);
        cv.put(ConfigProvider.COLUMN_TYPE, ConfigProvider.TYPE_STRING);

        try {
            mResolver.insert(ConfigProvider.CONTENT_URI, cv);
        } catch (Exception e) {
            Log.w(TAG, "Provider insert failed for: " + key + " - " + e.getMessage());
        }

        // P1: DUAL WRITE — only KGPT's own process owns writable XposedService RemotePreferences;
        // XposedModule.getRemotePreferences in hooked apps is read-only by design.
        if (mIsSelfApp) {
            try {
                android.content.SharedPreferences rp = getRemote();
                if (rp != null) {
                    commitOrApply(rp.edit().putString(key, value));
                }
            } catch (Exception e) {
                remotePrefs = null;
                Log.w(TAG, "remote putString failed for: " + key + " - " + e.getMessage());
            }
        }
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        if (!mIsSelfApp) {
            try {
                android.content.SharedPreferences rp = getRemote();
                if (rp != null && rp.contains(key)) {
                    boolean v = rp.getBoolean(key, defaultValue);
                    mCache.put(key, v);
                    return v;
                }
            } catch (Exception e) {
                Log.w(TAG, "remote getBoolean failed for: " + key + " - " + e.getMessage());
            }
        }

        // Check cache first
        if (mCache.containsKey(key)) {
            Object cached = mCache.get(key);
            if (cached instanceof Boolean) {
                return (Boolean) cached;
            }
            try {
                return Boolean.parseBoolean(cached.toString());
            } catch (Exception e) {
                Log.w(TAG, "Invalid cached boolean for: " + key);
            }
        }

        // Query ContentProvider
        try {
            Uri uri = Uri.withAppendedPath(ConfigProvider.CONTENT_URI, key);
            Cursor cursor = mResolver.query(uri, null, null, null, null);
            if (cursor != null) {
                try {
                    if (cursor.moveToFirst()) {
                        String value = cursor.getString(cursor.getColumnIndexOrThrow(ConfigProvider.COLUMN_VALUE));
                        if (value != null) {
                            boolean boolValue = Boolean.parseBoolean(value);
                            mCache.put(key, boolValue);
                            return boolValue;
                        }
                    }
                } finally {
                    cursor.close();
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Provider query failed for boolean: " + key + " - " + e.getMessage());
        }

        if (mIsSelfApp) {
            try {
                android.content.SharedPreferences rp = getRemote();
                if (rp != null && rp.contains(key)) {
                    boolean v = rp.getBoolean(key, defaultValue);
                    mCache.put(key, v);
                    return v;
                }
            } catch (Exception e) {
                Log.w(TAG, "remote fallback getBoolean failed for: " + key + " - " + e.getMessage());
            }
        }

        return defaultValue;
    }

    public void putBoolean(String key, boolean value) {
        mCache.put(key, value);

        ContentValues cv = new ContentValues();
        cv.put(ConfigProvider.COLUMN_KEY, key);
        cv.put(ConfigProvider.COLUMN_VALUE, String.valueOf(value));
        cv.put(ConfigProvider.COLUMN_TYPE, ConfigProvider.TYPE_BOOLEAN);

        try {
            mResolver.insert(ConfigProvider.CONTENT_URI, cv);
        } catch (Exception e) {
            Log.w(TAG, "Provider insert failed for: " + key + " - " + e.getMessage());
        }

        // P1: DUAL WRITE (only from KGPT app)
        if (mIsSelfApp) {
            try {
                android.content.SharedPreferences rp = getRemote();
                if (rp != null) {
                    commitOrApply(rp.edit().putBoolean(key, value));
                }
            } catch (Exception e) {
                Log.w(TAG, "remote putBoolean failed for: " + key + " - " + e.getMessage());
            }
        }
    }

    public int getInt(String key, int defaultValue) {
        if (!mIsSelfApp) {
            try {
                android.content.SharedPreferences rp = getRemote();
                if (rp != null && rp.contains(key)) {
                    int v = rp.getInt(key, defaultValue);
                    mCache.put(key, v);
                    return v;
                }
            } catch (Exception e) {
                Log.w(TAG, "remote getInt failed for: " + key + " - " + e.getMessage());
            }
        }

        // Check cache first
        if (mCache.containsKey(key)) {
            Object cached = mCache.get(key);
            if (cached instanceof Number) {
                return ((Number) cached).intValue();
            }
            try {
                return Integer.parseInt(cached.toString());
            } catch (Exception e) {
                Log.w(TAG, "Invalid cached int for: " + key);
            }
        }

        // Query ContentProvider
        try {
            Uri uri = Uri.withAppendedPath(ConfigProvider.CONTENT_URI, key);
            Cursor cursor = mResolver.query(uri, null, null, null, null);
            if (cursor != null) {
                try {
                    if (cursor.moveToFirst()) {
                        String value = cursor.getString(cursor.getColumnIndexOrThrow(ConfigProvider.COLUMN_VALUE));
                        if (value != null) {
                            int intValue = Integer.parseInt(value);
                            mCache.put(key, intValue);
                            return intValue;
                        }
                    }
                } finally {
                    cursor.close();
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Provider query failed for int: " + key + " - " + e.getMessage());
        }

        if (mIsSelfApp) {
            try {
                android.content.SharedPreferences rp = getRemote();
                if (rp != null && rp.contains(key)) {
                    int v = rp.getInt(key, defaultValue);
                    mCache.put(key, v);
                    return v;
                }
            } catch (Exception e) {
                Log.w(TAG, "remote fallback getInt failed for: " + key + " - " + e.getMessage());
            }
        }

        String value = getString(key, null);
        if (value == null)
            return defaultValue;
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public void putInt(String key, int value) {
        mCache.put(key, value);

        ContentValues cv = new ContentValues();
        cv.put(ConfigProvider.COLUMN_KEY, key);
        cv.put(ConfigProvider.COLUMN_VALUE, String.valueOf(value));
        cv.put(ConfigProvider.COLUMN_TYPE, ConfigProvider.TYPE_INT);

        try {
            mResolver.insert(ConfigProvider.CONTENT_URI, cv);
        } catch (Exception e) {
            Log.w(TAG, "Provider insert failed for: " + key + " - " + e.getMessage());
        }

        // P1: DUAL WRITE (only from KGPT app)
        if (mIsSelfApp) {
            try {
                android.content.SharedPreferences rp = getRemote();
                if (rp != null) {
                    commitOrApply(rp.edit().putInt(key, value));
                }
            } catch (Exception e) {
                Log.w(TAG, "remote putInt failed for: " + key + " - " + e.getMessage());
            }
        }
    }

    public void clearCache() {
        mCache.clear();
        // Only call XposedConfigReader if in Xposed context
        if (IS_XPOSED_CONTEXT) {
            try {
                XposedConfigReader.clearCache();
            } catch (Exception e) {
                // Ignore - not in Xposed context
            }
        }
    }

    public void destroy() {
        try {
            mResolver.unregisterContentObserver(mObserver);
        } catch (Exception e) {
            // Ignore
        }
        mListeners.clear();
        mCache.clear();
    }
}
