/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.core.downloader;

import android.content.Context;
import android.content.DialogInterface;
import android.util.Log;

import java.util.List;

/**
 * Runtime bridge between the lightweight :app base APK and the optional
 * :downloader Split APK. When the split is absent (default or permanently
 * removed), all calls degrade gracefully without ClassNotFoundException.
 */
public final class DownloaderBridge {

    private static final String TAG = "KGPT_DownloaderBridge";
    public static final String IMPL_CLASS_NAME = "tn.eluea.kgpt.features.downloader.DownloaderBridgeImpl";

    public interface OnUrlPickedListener {
        void onUrlPicked(String url);
    }

    public interface Provider {
        void initEngine(Context context);

        boolean isCoreInstalled(Context context);

        void showCoreInstallerOrUpdater(Context context, Runnable onReady);

        void showYouTubeSearchSheet(Context context, String query);

        void showLinkSelectionSheet(Context context, List<String> urls,
                                    OnUrlPickedListener listener,
                                    DialogInterface.OnDismissListener dismissListener);

        void openDownloaderSettings(Context context);

        void shutdownAndPurgeEngine(Context context);
    }

    private static volatile Provider cachedProvider = null;

    private DownloaderBridge() {
    }

    public static void invalidateCache() {
        cachedProvider = null;
    }

    public static Provider getProvider(Context context) {
        if (!SplitDownloaderManager.isSplitInstalled(context)) {
            cachedProvider = null;
            return null;
        }
        if (!SplitCompatVerifier.isInstalledSplitCompatible(context)) {
            Log.w(TAG, "Installed downloader split build token mismatch; refusing to load incompatible code");
            cachedProvider = null;
            return null;
        }
        Provider local = cachedProvider;
        if (local != null) {
            return local;
        }
        try {
            Class<?> clazz = Class.forName(IMPL_CLASS_NAME, true, context.getClassLoader());
            local = (Provider) clazz.getDeclaredConstructor().newInstance();
            cachedProvider = local;
            return local;
        } catch (Throwable t) {
            Log.w(TAG, "Downloader split provider not loadable: " + t.getMessage());
            return null;
        }
    }

    public static boolean isSplitInstalled(Context context) {
        return SplitDownloaderManager.isSplitInstalled(context);
    }

    public static boolean isCoreReady(Context context) {
        Provider p = getProvider(context);
        return p != null && p.isCoreInstalled(context);
    }

    public static void initIfInstalled(Context context) {
        Provider p = getProvider(context);
        if (p != null) {
            try {
                p.initEngine(context);
            } catch (Throwable t) {
                Log.w(TAG, "DownloaderEngine pre-init skipped: " + t.getMessage());
            }
        }
    }
}
