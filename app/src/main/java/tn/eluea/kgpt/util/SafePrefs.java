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
import android.os.Build;
import android.os.UserManager;
import android.util.Log;

/**
 * Utility class for safely accessing credential-protected SharedPreferences during
 * Direct Boot (locked state) without triggering IllegalStateException on Android 7.0+ (API 24+).
 */
public final class SafePrefs {
    private static final String TAG = "KGPT_SafePrefs";

    private SafePrefs() {
    }

    /**
     * Returns true if the user's credential-encrypted storage is unlocked (or API < 24).
     */
    public static boolean isUserUnlocked(Context context) {
        if (context == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                if (context.isDeviceProtectedStorage()) {
                    return true;
                }
                UserManager userManager = (UserManager) context.getSystemService(Context.USER_SERVICE);
                if (userManager != null && !userManager.isUserUnlocked()) {
                    return false;
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed to query UserManager unlock state", e);
                return false;
            }
        }
        return true;
    }

    /**
     * Safely gets SharedPreferences. Returns null if the device is locked in Direct Boot
     * or if an exception occurs.
     */
    public static SharedPreferences get(Context context, String name) {
        if (context == null) {
            return null;
        }
        try {
            if (!isUserUnlocked(context)) {
                Log.w(TAG, "Device is locked (Direct Boot), SharedPreferences unavailable for: " + name);
                return null;
            }
            return context.getSharedPreferences(name, Context.MODE_PRIVATE);
        } catch (Exception e) {
            Log.e(TAG, "Failed to get SharedPreferences: " + name, e);
            return null;
        }
    }

    public static String getString(Context context, String name, String key, String defValue) {
        SharedPreferences prefs = get(context, name);
        if (prefs == null) {
            return defValue;
        }
        try {
            return prefs.getString(key, defValue);
        } catch (Exception e) {
            Log.e(TAG, "Failed to read string key " + key + " from " + name, e);
            return defValue;
        }
    }

    public static boolean getBoolean(Context context, String name, String key, boolean defValue) {
        SharedPreferences prefs = get(context, name);
        if (prefs == null) {
            return defValue;
        }
        try {
            return prefs.getBoolean(key, defValue);
        } catch (Exception e) {
            Log.e(TAG, "Failed to read boolean key " + key + " from " + name, e);
            return defValue;
        }
    }

    public static int getInt(Context context, String name, String key, int defValue) {
        SharedPreferences prefs = get(context, name);
        if (prefs == null) {
            return defValue;
        }
        try {
            return prefs.getInt(key, defValue);
        } catch (Exception e) {
            Log.e(TAG, "Failed to read int key " + key + " from " + name, e);
            return defValue;
        }
    }
}
