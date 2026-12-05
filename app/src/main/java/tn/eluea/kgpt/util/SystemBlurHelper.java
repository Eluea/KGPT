package tn.eluea.kgpt.util;

import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import android.view.WindowManager;

public class SystemBlurHelper {

    private static final String TAG = "KGPT_SystemBlurHelper";

    /**
     * Checks if cross-window blur is supported and enabled by the OS.
     */
    public static boolean isCrossWindowBlurSupported(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return false;
        }
        try {
            WindowManager wm = context.getSystemService(WindowManager.class);
            if (wm != null) {
                return wm.isCrossWindowBlurEnabled();
            }
        } catch (Throwable ignored) {}
        return false;
    }

    /**
     * Checks if system disabled window blurs (e.g. disable_window_blurs = 1).
     */
    public static boolean isSystemBlurDisabled(Context context) {
        if (context == null) return false;
        try {
            int val = Settings.Global.getInt(context.getContentResolver(), "disable_window_blurs", 0);
            return val == 1;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Requests optional system_server ("android") scope in LSPosed when the user
     * explicitly turns on Cross-Window Blur on ROMs that disable it in WindowManagerService.
     */
    public static void requestSystemServerScopeIfNeeded(Context context) {
        if (context == null) return;
        if (LSPosedHelper.isLSPosedActive() && !LSPosedHelper.isPackageInScope("android")) {
            LSPosedHelper.requestScope(context, "android", approved -> {
                Logger.log("system_server scope request result: " + approved);
            });
        }
    }

    /**
     * Attempts to enable window blurs system-wide (via Settings.Global and Root shell).
     */
    public static void enableSystemWindowBlurs(Context context) {
        if (context == null) return;
        final Context appCtx = context.getApplicationContext();
        AppExecutors.io().execute(() -> {
            try {
                // 1. Try Settings.Global directly
                try {
                    Settings.Global.putInt(appCtx.getContentResolver(), "disable_window_blurs", 0);
                } catch (Throwable ignored) {}

                // 2. Try via Root shell if available
                RootShellHelper.runRootCommand("settings put global disable_window_blurs 0", 5_000L);
            } catch (Throwable t) {
                Logger.log("Failed to enable system window blurs: " + t.getMessage());
            }
        });
    }
}
