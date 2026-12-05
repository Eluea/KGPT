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
 */
package tn.eluea.kgpt.updater;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import tn.eluea.kgpt.BuildConfig;
import tn.eluea.kgpt.R;
import tn.eluea.kgpt.SPManager;

/**
 * Downloads APK updates using Android's DownloadManager.
 * Provides progress tracking and handles verification + installation.
 */
public class UpdateDownloader {

    private static final String TAG = "KGPT_UpdateDownloader";
    private static final String APK_MIME_TYPE = "application/vnd.android.package-archive";

    private final Context context;
    private final WeakReference<Context> launchContextRef;
    private final DownloadManager downloadManager;
    private final Handler mainHandler;
    private final ExecutorService verifyExecutor;

    private volatile long currentDownloadId = -1;
    private String currentTargetFileName;
    private DownloadProgressListener progressListener;
    private BroadcastReceiver downloadReceiver;
    private volatile boolean isMonitoring = false;
    private volatile Thread progressThread;

    public UpdateDownloader(Context context) {
        this.launchContextRef = new WeakReference<>(context);
        this.context = context.getApplicationContext();
        this.downloadManager = (DownloadManager) this.context.getSystemService(Context.DOWNLOAD_SERVICE);
        this.mainHandler = new Handler(Looper.getMainLooper());
        ThreadPoolExecutor verifyPool = new ThreadPoolExecutor(
                1,
                1,
                30L,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(),
                r -> {
                    Thread t = new Thread(r, "KGPT_UpdateVerify");
                    t.setDaemon(true);
                    return t;
                }
        );
        verifyPool.allowCoreThreadTimeOut(true);
        this.verifyExecutor = verifyPool;
    }

    /**
     * Start downloading an update.
     * 
     * @param updateInfo The update information containing download URL
     * @param listener   Callback for download progress and completion
     * @return download ID or -1 if failed
     */
    public long startDownload(UpdateInfo updateInfo, DownloadProgressListener listener) {
        this.progressListener = listener;

        // Security check: HTTPS only
        if (!updateInfo.isSecureDownload()) {
            Log.e(TAG, "Security: Refusing to download from non-HTTPS URL");
            if (listener != null) {
                listener.onDownloadFailed("Security error: Download URL must be HTTPS");
            }
            return -1;
        }

        if (downloadManager == null) {
            if (listener != null) {
                listener.onDownloadFailed("DownloadManager service unavailable");
            }
            return -1;
        }

        try {
            Uri downloadUri = Uri.parse(updateInfo.getDownloadUrl());
            String cleanVersion = updateInfo.getCleanVersionName();
            if (cleanVersion == null || cleanVersion.isEmpty()) {
                cleanVersion = "latest";
            }

            // Create download request
            DownloadManager.Request request = new DownloadManager.Request(downloadUri);

            // Configure request
            request.setTitle("KGPT Update v" + cleanVersion);
            request.setDescription("Downloading update...");
            request.setMimeType(APK_MIME_TYPE);

            // Allow download over mobile and wifi
            request.setAllowedNetworkTypes(
                    DownloadManager.Request.NETWORK_WIFI |
                            DownloadManager.Request.NETWORK_MOBILE);

            // Show in notification bar
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE);

            // Set destination
            String fileName = "KGPT-" + cleanVersion + ".apk";
            this.currentTargetFileName = fileName;

            // Check for writable filesystem custom download path
            String customPath = "";
            if (SPManager.isReady()) {
                customPath = SPManager.getInstance().getUpdateDownloadPath();
            }

            boolean usedCustom = false;
            if (customPath != null && !customPath.isEmpty() && !customPath.startsWith("content://")) {
                File customDir = new File(customPath);
                if ((customDir.exists() || customDir.mkdirs()) && customDir.canWrite()) {
                    File destFile = new File(customDir, fileName);
                    if (destFile.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        destFile.delete();
                    }
                    request.setDestinationUri(Uri.fromFile(destFile));
                    usedCustom = true;
                }
            }

            if (!usedCustom) {
                // App-private external Downloads folder: works reliably across Android 8-16
                // without runtime storage permissions and is exposed safely via FileProvider.
                File privateDownloads = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                if (privateDownloads != null) {
                    cleanupStaleApks(privateDownloads);
                    File destFile = new File(privateDownloads, fileName);
                    if (destFile.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        destFile.delete();
                    }
                    request.setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, fileName);
                } else {
                    request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
                }
            }

            // Enqueue download
            currentDownloadId = downloadManager.enqueue(request);
            Log.i(TAG, "Download started with ID: " + currentDownloadId);

            // Register completion receiver
            registerDownloadReceiver(updateInfo);

            // Start progress monitoring
            startProgressMonitoring();

            return currentDownloadId;

        } catch (Exception e) {
            Log.e(TAG, "Failed to start download", e);
            if (listener != null) {
                listener.onDownloadFailed("Failed to start download: " + e.getMessage());
            }
            return -1;
        }
    }

    private void cleanupStaleApks(File dir) {
        if (dir == null || !dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f != null && f.isFile() && f.getName().endsWith(".apk")) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }

    /**
     * Cancel ongoing download
     */
    public void cancelDownload() {
        if (currentDownloadId != -1) {
            downloadManager.remove(currentDownloadId);
            Log.i(TAG, "Download cancelled: " + currentDownloadId);
            currentDownloadId = -1;
        }
        stopProgressMonitoring();
        unregisterDownloadReceiver();
    }

    /**
     * Register receiver for download completion
     */
    private void registerDownloadReceiver(UpdateInfo updateInfo) {
        downloadReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                long downloadId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                if (downloadId == currentDownloadId) {
                    handleDownloadComplete(updateInfo);
                }
            }
        };

        IntentFilter filter = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        // Use ContextCompat for proper backward compatibility
        androidx.core.content.ContextCompat.registerReceiver(
                context, downloadReceiver, filter, androidx.core.content.ContextCompat.RECEIVER_EXPORTED);
    }

    /**
     * Unregister download completion receiver
     */
    private void unregisterDownloadReceiver() {
        if (downloadReceiver != null) {
            try {
                context.unregisterReceiver(downloadReceiver);
            } catch (Exception ignored) {
            }
            downloadReceiver = null;
        }
    }

    /**
     * Handle download completion
     */
    private void handleDownloadComplete(UpdateInfo updateInfo) {
        stopProgressMonitoring();
        final long completedId = currentDownloadId;
        unregisterDownloadReceiver();

        DownloadManager.Query query = new DownloadManager.Query();
        query.setFilterById(completedId);

        try (Cursor cursor = downloadManager.query(query)) {
            if (cursor != null && cursor.moveToFirst()) {
                int statusIndex = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
                int status = cursor.getInt(statusIndex);

                if (status == DownloadManager.STATUS_SUCCESSFUL) {
                    int uriIndex = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI);
                    String localUri = uriIndex >= 0 ? cursor.getString(uriIndex) : null;
                    Log.i(TAG, "Download completed: " + localUri);

                    verifyExecutor.execute(() -> {
                        File apkFile = resolveReadableApkFile(completedId, localUri);
                        if (apkFile == null || !apkFile.exists() || !apkFile.canRead()) {
                            if (progressListener != null) {
                                mainHandler.post(() -> progressListener.onDownloadFailed(
                                        "Downloaded APK file could not be accessed"));
                            }
                            return;
                        }
                        verifyAndNotify(apkFile, updateInfo);
                    });
                } else {
                    int reasonIndex = cursor.getColumnIndex(DownloadManager.COLUMN_REASON);
                    int reason = reasonIndex >= 0 ? cursor.getInt(reasonIndex) : DownloadManager.ERROR_UNKNOWN;
                    String errorMessage = getDownloadErrorMessage(reason);

                    Log.e(TAG, "Download failed: " + errorMessage);
                    if (progressListener != null) {
                        mainHandler.post(() -> progressListener.onDownloadFailed(errorMessage));
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error handling download completion", e);
            if (progressListener != null) {
                mainHandler.post(() -> progressListener.onDownloadFailed("Error: " + e.getMessage()));
            }
        }
    }

    private File resolveReadableApkFile(long downloadId, String localUri) {
        if (localUri != null) {
            try {
                Uri parsed = Uri.parse(localUri);
                if ("file".equalsIgnoreCase(parsed.getScheme()) && parsed.getPath() != null) {
                    File direct = new File(parsed.getPath());
                    if (direct.exists() && direct.canRead() && direct.length() > 0) {
                        return direct;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        // Fallback for content:// or scoped external paths: stage cleanly into FileProvider-backed cache
        File cacheDir = getUpdatesCacheDir();
        cleanupStaleApks(cacheDir);
        String name = currentTargetFileName != null ? currentTargetFileName : "KGPT-update.apk";
        File staged = new File(cacheDir, name);
        try (ParcelFileDescriptor pfd = downloadManager.openDownloadedFile(downloadId)) {
            if (pfd != null) {
                try (InputStream in = new FileInputStream(pfd.getFileDescriptor());
                     OutputStream out = new FileOutputStream(staged)) {
                    byte[] buf = new byte[16384];
                    int len;
                    while ((len = in.read(buf)) > 0) {
                        out.write(buf, 0, len);
                    }
                    out.flush();
                }
                if (staged.exists() && staged.length() > 0) {
                    return staged;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed staging downloaded APK via PFD: " + e.getMessage());
        }
        return null;
    }

    private File getUpdatesCacheDir() {
        File dir = new File(context.getCacheDir(), "updates");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    /**
     * Verify downloaded APK and notify listener
     */
    private void verifyAndNotify(File apkFile, UpdateInfo updateInfo) {
        // Verify against the actually installed app versionCode (not the remote synthetic tag score)
        UpdateSecurityVerifier verifier = new UpdateSecurityVerifier(context);
        UpdateSecurityVerifier.VerificationResult result = verifier.verifyApk(
                apkFile, updateInfo.getChecksum(), BuildConfig.VERSION_CODE);

        if (result.success) {
            Log.i(TAG, "APK verification successful");
            if (progressListener != null) {
                mainHandler.post(() -> progressListener.onDownloadComplete(apkFile));
            }
        } else {
            Log.e(TAG, "APK verification failed: " + result.message);
            //noinspection ResultOfMethodCallIgnored
            apkFile.delete();
            if (progressListener != null) {
                mainHandler.post(() -> progressListener.onDownloadFailed(
                        "Security verification failed: " + result.message));
            }
        }
    }

    /**
     * Start monitoring download progress
     */
    private void startProgressMonitoring() {
        stopProgressMonitoring();
        if (downloadManager == null) {
            return;
        }
        isMonitoring = true;

        Thread monitor = new Thread(() -> {
            while (isMonitoring && currentDownloadId != -1 && !Thread.currentThread().isInterrupted()) {
                DownloadManager.Query query = new DownloadManager.Query();
                query.setFilterById(currentDownloadId);

                try (Cursor cursor = downloadManager.query(query)) {
                    if (cursor != null && cursor.moveToFirst()) {
                        int bytesDownloadedIndex = cursor.getColumnIndex(
                                DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR);
                        int bytesTotalIndex = cursor.getColumnIndex(
                                DownloadManager.COLUMN_TOTAL_SIZE_BYTES);
                        int statusIndex = cursor.getColumnIndex(
                                DownloadManager.COLUMN_STATUS);

                        long bytesDownloaded = bytesDownloadedIndex >= 0 ? cursor.getLong(bytesDownloadedIndex) : 0;
                        long bytesTotal = bytesTotalIndex >= 0 ? cursor.getLong(bytesTotalIndex) : 0;
                        int status = statusIndex >= 0 ? cursor.getInt(statusIndex) : DownloadManager.STATUS_PENDING;

                        if (status == DownloadManager.STATUS_RUNNING && bytesTotal > 0) {
                            int progress = (int) ((bytesDownloaded * 100) / bytesTotal);

                            DownloadProgressListener listener = progressListener;
                            if (listener != null) {
                                mainHandler.post(() -> listener.onProgressUpdate(
                                        progress, bytesDownloaded, bytesTotal));
                            }
                        }
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Error monitoring progress", e);
                }

                try {
                    Thread.sleep(500); // Update every 500ms
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }, "KGPT_UpdateProgress");
        monitor.setDaemon(true);
        progressThread = monitor;
        monitor.start();
    }

    /**
     * Stop monitoring download progress
     */
    private void stopProgressMonitoring() {
        isMonitoring = false;
        Thread monitor = progressThread;
        progressThread = null;
        if (monitor != null) {
            monitor.interrupt();
        }
    }

    private void postToast(int resId, int duration) {
        mainHandler.post(() -> Toast.makeText(context, resId, duration).show());
    }

    private void postToast(String message, int duration) {
        mainHandler.post(() -> Toast.makeText(context, message, duration).show());
    }

    /**
     * Trigger APK installation (shows system install dialog).
     *
     * @return true if installation prompt was launched, false if user needs to grant
     *         unknown-sources permission or launch failed.
     */
    public boolean installApk(File apkFile) {
        return installApk(null, apkFile);
    }

    public boolean installApk(Context hostContext, File apkFile) {
        try {
            if (apkFile == null || !apkFile.exists() || apkFile.length() == 0) {
                Log.e(TAG, "APK file does not exist or is empty!");
                postToast(R.string.check_failed, Toast.LENGTH_SHORT);
                return false;
            }

            Context launcher = hostContext != null ? hostContext : launchContextRef.get();
            if (launcher == null) {
                launcher = context;
            }
            boolean isActivityContext = launcher instanceof Activity
                    && !((Activity) launcher).isFinishing()
                    && !((Activity) launcher).isDestroyed();
            if (launcher instanceof Activity && !isActivityContext) {
                launcher = context;
            }

            Log.i(TAG, "Installing APK: " + apkFile.getAbsolutePath() + ", size: " + apkFile.length());

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    && !context.getPackageManager().canRequestPackageInstalls()) {
                Intent permIntent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + context.getPackageName()));
                if (!isActivityContext) {
                    permIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                }
                postToast(R.string.msg_grant_install_permission, Toast.LENGTH_LONG);
                launcher.startActivity(permIntent);
                return false;
            }

            Uri apkUri = resolveFileProviderUri(apkFile);
            if (apkUri == null) {
                Log.e(TAG, "Failed to expose APK via FileProvider");
                postToast(R.string.check_failed, Toast.LENGTH_SHORT);
                return false;
            }

            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(apkUri, APK_MIME_TYPE);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (!isActivityContext) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }

            try {
                launcher.startActivity(intent);
                Log.i(TAG, "Installation intent launched via ACTION_VIEW: " + apkUri);
                return true;
            } catch (Exception viewEx) {
                Log.w(TAG, "ACTION_VIEW installer launch failed, trying ACTION_INSTALL_PACKAGE", viewEx);
                @SuppressWarnings("deprecation")
                Intent installIntent = new Intent(Intent.ACTION_INSTALL_PACKAGE);
                installIntent.setData(apkUri);
                installIntent.putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true);
                installIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                if (!isActivityContext) {
                    installIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                }
                launcher.startActivity(installIntent);
                Log.i(TAG, "Installation intent launched via ACTION_INSTALL_PACKAGE");
                return true;
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to launch installation", e);
            postToast(e.getMessage() != null ? e.getMessage() : "Install failed", Toast.LENGTH_LONG);
            return false;
        }
    }

    private Uri resolveFileProviderUri(File apkFile) {
        String authority = context.getPackageName() + ".fileprovider";
        try {
            return FileProvider.getUriForFile(context, authority, apkFile);
        } catch (IllegalArgumentException e) {
            // Custom folder outside file_paths.xml: stage a copy inside internal updates cache
            File staged = new File(getUpdatesCacheDir(), apkFile.getName());
            try (InputStream in = new FileInputStream(apkFile);
                 OutputStream out = new FileOutputStream(staged)) {
                byte[] buf = new byte[16384];
                int len;
                while ((len = in.read(buf)) > 0) {
                    out.write(buf, 0, len);
                }
                out.flush();
                return FileProvider.getUriForFile(context, authority, staged);
            } catch (IOException ioEx) {
                Log.e(TAG, "Failed staging custom-path APK into cache for FileProvider", ioEx);
                return null;
            }
        }
    }

    /**
     * Get human-readable error message for download failure
     */
    private String getDownloadErrorMessage(int reason) {
        switch (reason) {
            case DownloadManager.ERROR_CANNOT_RESUME:
                return "Cannot resume download";
            case DownloadManager.ERROR_DEVICE_NOT_FOUND:
                return "Storage not found";
            case DownloadManager.ERROR_FILE_ALREADY_EXISTS:
                return "File already exists";
            case DownloadManager.ERROR_FILE_ERROR:
                return "Storage error";
            case DownloadManager.ERROR_HTTP_DATA_ERROR:
                return "Network data error";
            case DownloadManager.ERROR_INSUFFICIENT_SPACE:
                return "Insufficient storage space";
            case DownloadManager.ERROR_TOO_MANY_REDIRECTS:
                return "Too many redirects";
            case DownloadManager.ERROR_UNHANDLED_HTTP_CODE:
                return "Server error";
            case DownloadManager.ERROR_UNKNOWN:
            default:
                return "Unknown error";
        }
    }

    /**
     * Listener interface for download progress
     */
    public interface DownloadProgressListener {
        void onProgressUpdate(int progress, long bytesDownloaded, long totalBytes);

        void onDownloadComplete(File apkFile);

        void onDownloadFailed(String error);
    }
}
