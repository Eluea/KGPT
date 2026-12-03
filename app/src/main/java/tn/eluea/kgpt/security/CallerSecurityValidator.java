/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.security;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Process;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import io.github.libxposed.service.XposedService;
import tn.eluea.kgpt.util.LSPosedHelper;
import tn.eluea.kgpt.util.SafePrefs;

/**
 * Validates cross-process IPC callers accessing exported KGPT endpoints
 * (ConfigProvider and InternetService) so arbitrary third-party apps cannot
 * exfiltrate API keys, overwrite configuration, or abuse internal endpoints.
 */
public final class CallerSecurityValidator {

    private static final String SCOPE_CACHE_PREFS = "kgpt_lsposed_scope_cache";
    private static final String KEY_CACHED_SCOPE = "scope_packages";

    private CallerSecurityValidator() {
    }

    public static boolean isSelfOrSystem(int callingUid) {
        return callingUid == Process.myUid()
                || callingUid == Process.SYSTEM_UID
                || callingUid == 0;
    }

    public static void persistCachedScope(Context context, List<String> scope) {
        if (context == null || scope == null) return;
        try {
            SharedPreferences prefs = SafePrefs.get(context, SCOPE_CACHE_PREFS);
            if (prefs != null) {
                prefs.edit().putStringSet(KEY_CACHED_SCOPE, new HashSet<>(scope)).apply();
            }
        } catch (Throwable t) {
            android.util.Log.w("KGPT_Security", "persistCachedScope failed: " + t.getMessage());
        }
    }

    /**
     * Returns true if the caller UID belongs to KGPT itself, root/system,
     * a package currently in LSPosed active/cached scope, or an installed InputMethodService.
     */
    public static boolean isAuthorizedHookedCaller(Context context, int callingUid) {
        if (isSelfOrSystem(callingUid)) {
            return true;
        }
        if (context == null) {
            return false;
        }
        // CRITICAL (Android 14-16 / API 34-36): Clear Binder calling identity before querying
        // PackageManager, XposedService, Settings.Secure, or InputMethodManager!
        // Without clearCallingIdentity(), system services evaluate permissions against the
        // hooked caller's UID (e.g. Gboard, which lacks QUERY_ALL_PACKAGES and does not own
        // KGPT's XposedService binder), causing SecurityException and blocking Gboard from
        // reading commands and model credentials!
        final long identityToken = android.os.Binder.clearCallingIdentity();
        try {
            PackageManager pm = context.getPackageManager();
            int callerAppId = callingUid % 100_000;

            Set<String> callerPackages = new HashSet<>();
            try {
                String[] pkgs = pm.getPackagesForUid(callingUid);
                if (pkgs != null) {
                    java.util.Collections.addAll(callerPackages, pkgs);
                }
            } catch (Throwable t) {
                android.util.Log.w("KGPT_Security", "getPackagesForUid warning: " + t.getMessage());
            }

            Set<String> authorizedPackages = new HashSet<>();

            // 1. Active LSPosed module scope
            XposedService service = LSPosedHelper.getService();
            if (service != null) {
                try {
                    List<String> scope = service.getScope();
                    if (scope != null) {
                        authorizedPackages.addAll(scope);
                    }
                } catch (Throwable t) {
                    android.util.Log.w("KGPT_Security", "XposedService.getScope check failed: " + t.getMessage());
                }
            }

            // 2. Cached scope (cold-start & service rebind resilience)
            try {
                SharedPreferences prefs = SafePrefs.get(context, SCOPE_CACHE_PREFS);
                if (prefs != null) {
                    Set<String> cached = prefs.getStringSet(KEY_CACHED_SCOPE, null);
                    if (cached != null) {
                        authorizedPackages.addAll(cached);
                    }
                }
            } catch (Throwable t) {
                android.util.Log.w("KGPT_Security", "Cached scope check failed: " + t.getMessage());
            }

            // 3. Default IME in Settings.Secure (works even if PM package visibility is filtered;
            // enabled_input_methods requires targetSdk <= 33 on Android 14+ and throws SecurityException)
            try {
                String defaultIme = android.provider.Settings.Secure.getString(
                        context.getContentResolver(), android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
                if (defaultIme != null && defaultIme.contains("/")) {
                    authorizedPackages.add(defaultIme.substring(0, defaultIme.indexOf('/')));
                }
            } catch (Throwable t) {
                android.util.Log.w("KGPT_Security", "Settings.Secure IME check warning: " + t.getMessage());
            }

            // 4. Registered InputMethodServices via PM & IMM
            try {
                android.content.Intent imeIntent = new android.content.Intent(
                        android.view.inputmethod.InputMethod.SERVICE_INTERFACE);
                List<android.content.pm.ResolveInfo> imeServices = pm.queryIntentServices(
                        imeIntent, PackageManager.MATCH_ALL);
                if (imeServices != null) {
                    for (android.content.pm.ResolveInfo ri : imeServices) {
                        if (ri != null && ri.serviceInfo != null && ri.serviceInfo.packageName != null) {
                            authorizedPackages.add(ri.serviceInfo.packageName);
                            if ((ri.serviceInfo.applicationInfo.uid % 100_000) == callerAppId) {
                                return true;
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                android.util.Log.w("KGPT_Security", "PM IME service query failed: " + t.getMessage());
            }

            try {
                InputMethodManager imm = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    List<InputMethodInfo> imes = imm.getInputMethodList();
                    if (imes != null) {
                        for (InputMethodInfo info : imes) {
                            if (info != null && info.getPackageName() != null) {
                                authorizedPackages.add(info.getPackageName());
                                if (info.getServiceInfo() != null
                                        && info.getServiceInfo().applicationInfo != null
                                        && (info.getServiceInfo().applicationInfo.uid % 100_000) == callerAppId) {
                                    return true;
                                }
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                android.util.Log.w("KGPT_Security", "IMM check warning: " + t.getMessage());
            }

            // Direct match via callerPackages OR explicit getPackageUid(pkg, 0)
            for (String authPkg : authorizedPackages) {
                if (authPkg == null || authPkg.isEmpty()) continue;
                if (callerPackages.contains(authPkg)) {
                    return true;
                }
                try {
                    int pkgUid = pm.getPackageUid(authPkg, 0);
                    if (pkgUid > 0 && (pkgUid % 100_000) == callerAppId) {
                        return true;
                    }
                } catch (Throwable ignoredPkg) {
                    // Package not installed or hidden
                }
            }
            android.util.Log.w("KGPT_Security", "Rejected caller uid=" + callingUid
                    + " callerPkgs=" + callerPackages + " authCount=" + authorizedPackages.size());
        } catch (Throwable t) {
            android.util.Log.w("KGPT_Security", "isAuthorizedHookedCaller error for uid=" + callingUid + ": " + t.getMessage());
        } finally {
            android.os.Binder.restoreCallingIdentity(identityToken);
        }
        return false;
    }

    /**
     * Validates callers binding/sending to InternetService.
     * Note: InternetService does NOT inject or store any credentials — the caller
     * supplies its own request headers. If XposedService is not yet bound on a
     * background wakeup, we still permit non-isolated installed apps while blocking
     * isolated WebView/sandbox processes (UIDs 90000..99999).
     */
    public static boolean isAuthorizedForInternetProxy(Context context, int callingUid) {
        if (isAuthorizedHookedCaller(context, callingUid)) {
            return true;
        }
        int appId = callingUid % 100_000;
        if (appId >= 90_000) {
            return false; // Block isolated sandboxed processes
        }
        return LSPosedHelper.getService() == null && appId >= Process.FIRST_APPLICATION_UID;
    }

    /**
     * Identifies keys holding sensitive credentials, model configs, or custom prompts
     * that must never be readable by non-authorized apps.
     */
    public static boolean isSensitiveConfigKey(String key) {
        if (key == null) {
            return true;
        }
        String k = key.toLowerCase(Locale.ROOT);
        return k.contains("api_key")
                || k.contains("apikey")
                || k.contains("secret")
                || k.contains("token")
                || k.contains("password")
                || k.startsWith("llm_")
                || k.contains("custom_provider")
                || k.contains("selected_provider")
                || k.contains("model_config")
                || k.contains("gen_ai_commands")
                || k.contains("system_prompt");
    }

    /**
     * Only heartbeat telemetry keys may ever be written across process boundaries
     * into ConfigProvider; all configuration mutations originate inside KGPT's own UID.
     */
    public static boolean isAllowedExternalWriteKey(String key) {
        return "module_activation_heartbeat".equals(key)
                || "module_activation_process".equals(key);
    }
}
