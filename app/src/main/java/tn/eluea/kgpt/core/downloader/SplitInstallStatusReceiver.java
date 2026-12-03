/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.core.downloader;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.util.Log;

/**
 * Receives asynchronous status callbacks from Android's official PackageInstaller
 * when installing or removing the optional :downloader Split APK without root.
 */
public class SplitInstallStatusReceiver extends BroadcastReceiver {
    private static final String TAG = "KGPT_SplitReceiver";
    public static final String ACTION_SPLIT_SESSION_STATUS = "tn.eluea.kgpt.ACTION_SPLIT_SESSION_STATUS";
    public static final String EXTRA_OPERATION = "extra_split_op";
    public static final String OP_INSTALL = "install";
    public static final String OP_REMOVE = "remove";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_SPLIT_SESSION_STATUS.equals(intent.getAction())) {
            return;
        }
        int sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
        if (!SplitDownloaderManager.isExpectedSession(sessionId)) {
            return;
        }

        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        String message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        String op = intent.getStringExtra(EXTRA_OPERATION);

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirmIntent = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirmIntent != null) {
                confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    context.startActivity(confirmIntent);
                } catch (Exception e) {
                    Log.e(TAG, "Failed to launch PackageInstaller confirmation UI", e);
                    SplitDownloaderManager.dispatchSessionResult(context, op, false, e.getMessage());
                }
            }
            return;
        }

        DownloaderBridge.invalidateCache();
        if (status == PackageInstaller.STATUS_SUCCESS) {
            Log.i(TAG, "Split session succeeded for op=" + op);
            SplitDownloaderManager.dispatchSessionResult(context, op, true, null);
        } else {
            Log.w(TAG, "Split session failed for op=" + op + ": status=" + status + " msg=" + message);
            SplitDownloaderManager.dispatchSessionResult(context, op, false,
                    message != null ? message : ("Status code " + status));
        }
    }
}
