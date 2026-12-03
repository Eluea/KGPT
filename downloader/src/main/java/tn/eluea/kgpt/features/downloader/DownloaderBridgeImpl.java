/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.features.downloader;

import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;

import androidx.annotation.Keep;

import java.util.List;

import tn.eluea.kgpt.core.downloader.DownloaderBridge;
import tn.eluea.kgpt.features.downloader.core.DownloaderEngine;
import tn.eluea.kgpt.features.downloader.ui.CoreInstallerBottomSheet;
import tn.eluea.kgpt.features.downloader.ui.CoreUpdateBottomSheet;
import tn.eluea.kgpt.features.downloader.ui.LinkSelectionBottomSheet;
import tn.eluea.kgpt.features.downloader.ui.MediaDownloaderActivity;
import tn.eluea.kgpt.features.downloader.ui.YouTubeSearchBottomSheet;

/**
 * Concrete implementation of {@link DownloaderBridge.Provider} packaged strictly
 * inside the optional :downloader Split APK.
 */
@Keep
public class DownloaderBridgeImpl implements DownloaderBridge.Provider {

    @Keep
    public DownloaderBridgeImpl() {
    }

    @Override
    public void initEngine(Context context) {
        DownloaderEngine.getInstance().init(context);
    }

    @Override
    public boolean isCoreInstalled(Context context) {
        return DownloaderEngine.getInstance().isCoreInstalled(context);
    }

    @Override
    public void showCoreInstallerOrUpdater(Context context, Runnable onReady) {
        if (!DownloaderEngine.getInstance().isCoreInstalled(context)) {
            new CoreInstallerBottomSheet(context, () -> {
                if (onReady != null) onReady.run();
            }).show();
        } else {
            new CoreUpdateBottomSheet(context).show();
            if (onReady != null) onReady.run();
        }
    }

    @Override
    public void showYouTubeSearchSheet(Context context, String query) {
        new YouTubeSearchBottomSheet(context, query).show();
    }

    @Override
    public void showLinkSelectionSheet(Context context,
                                       List<String> urls,
                                       DownloaderBridge.OnUrlPickedListener listener,
                                       DialogInterface.OnDismissListener dismissListener) {
        LinkSelectionBottomSheet sheet = new LinkSelectionBottomSheet(
                context,
                urls,
                (LinkSelectionBottomSheet.OnLinkSelectedListener) selectedUrl -> {
                    if (listener != null) listener.onUrlPicked(selectedUrl);
                }
        );
        if (dismissListener != null) {
            sheet.setOnDismissListener(dismissListener);
        }
        sheet.show();
    }

    @Override
    public void openDownloaderSettings(Context context) {
        Intent intent = new Intent(context, MediaDownloaderActivity.class);
        if (!(context instanceof android.app.Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent);
    }

    @Override
    public void shutdownAndPurgeEngine(Context context) {
        DownloaderEngine.getInstance().shutdownAndPurge(context);
    }
}
