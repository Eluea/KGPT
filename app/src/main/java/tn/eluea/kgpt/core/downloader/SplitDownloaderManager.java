/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.core.downloader;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import tn.eluea.kgpt.BuildConfig;
import tn.eluea.kgpt.SPManager;
import tn.eluea.kgpt.features.textactions.data.TextActionManager;
import tn.eluea.kgpt.features.textactions.domain.TextAction;
import tn.eluea.kgpt.text.parse.ParsePattern;
import tn.eluea.kgpt.text.parse.PatternType;
import tn.eluea.kgpt.ui.main.MainActivity;
import tn.eluea.kgpt.util.LSPosedHelper;

/**
 * Manages on-demand installation and permanent self-removal of the optional
 * :downloader Split APK ("split_downloader.apk").
 */
public final class SplitDownloaderManager {

    private static final String TAG = "KGPT_SplitManager";
    public static final String SPLIT_NAME = "downloader";
    private static final String DOWNLOADER_ACTIVITY_CLASS =
            "tn.eluea.kgpt.features.downloader.ui.MediaDownloaderActivity";

    private static final String GITHUB_SPLIT_URL_TEMPLATE =
            "https://github.com/Eluea/KGPT/releases/download/v%1$s/KGPT-split-downloader-release-v%1$s.apk";
    private static final String GITHUB_LATEST_SPLIT_URL_TEMPLATE =
            "https://github.com/Eluea/KGPT/releases/latest/download/KGPT-split-downloader-release-v%1$s.apk";
    private static final String GITHUB_RAW_NAME_SPLIT_URL_TEMPLATE =
            "https://github.com/Eluea/KGPT/releases/download/v%1$s/downloader-release.apk";

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    public interface ActionCallback {
        default void onStatus(String statusMessage) {}
        void onComplete(boolean success, String message);
    }

    private static volatile ActionCallback pendingSessionCallback = null;
    private static volatile int activeSessionId = -1;

    private SplitDownloaderManager() {
    }

    static boolean isExpectedSession(int sessionId) {
        return activeSessionId >= 0 && sessionId == activeSessionId;
    }

    static void dispatchSessionResult(Context context, String op, boolean success, String errorMessage) {
        activeSessionId = -1;
        if (success && SplitInstallStatusReceiver.OP_INSTALL.equals(op) && context != null) {
            enableDownloaderTriggersAndActions(context.getApplicationContext());
        }
        ActionCallback cb = pendingSessionCallback;
        pendingSessionCallback = null;
        if (cb != null) {
            MAIN_HANDLER.post(() -> cb.onComplete(success, errorMessage));
        }
    }

    /**
     * Checks whether the "downloader" Split APK is currently installed alongside base.apk.
     */
    public static boolean isSplitInstalled(Context context) {
        if (context == null) return false;
        try {
            ApplicationInfo appInfo = context.getPackageManager()
                    .getApplicationInfo(context.getPackageName(), 0);
            if (appInfo.splitNames != null) {
                for (String name : appInfo.splitNames) {
                    if (SPLIT_NAME.equals(name) || "split_downloader".equals(name)) {
                        return true;
                    }
                }
            }
            if (appInfo.splitSourceDirs != null) {
                for (String dir : appInfo.splitSourceDirs) {
                    if (dir != null && dir.contains("downloader") && new File(dir).exists()) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            Class.forName(DownloaderBridge.IMPL_CLASS_NAME, false, context.getClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    /**
     * Opens the Media Downloader screen immediately if the split classloader is already mounted,
     * or performs a seamless 400ms relaunch straight into MediaDownloaderActivity so Android's
     * LoadedApk mounts the newly installed split's DEX, resources, and native libraries.
     */
    public static void openDownloaderAfterInstall(Context context) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        enableDownloaderTriggersAndActions(appCtx);
        DownloaderBridge.invalidateCache();

        if (!SplitCompatVerifier.isInstalledSplitCompatible(appCtx)) {
            MAIN_HANDLER.post(() -> android.widget.Toast.makeText(
                    appCtx, tn.eluea.kgpt.R.string.split_downloader_incompatible_installed,
                    android.widget.Toast.LENGTH_LONG).show());
            return;
        }

        try {
            Class.forName(DownloaderBridge.IMPL_CLASS_NAME, false, appCtx.getClassLoader());
            DownloaderBridge.Provider p = DownloaderBridge.getProvider(context);
            if (p != null) {
                p.openDownloaderSettings(context);
                return;
            }
        } catch (Throwable t) {
            Log.w(TAG, "Direct split launch skipped, relaunching process: " + t.getMessage());
        }

        // Freshly installed split with --dont-kill: relaunch process cleanly into MediaDownloaderActivity
        MAIN_HANDLER.postDelayed(() -> {
            try {
                Intent mainIntent = new Intent(appCtx, MainActivity.class);
                mainIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);

                Intent dlIntent = new Intent();
                dlIntent.setComponent(new ComponentName(appCtx.getPackageName(), DOWNLOADER_ACTIVITY_CLASS));

                appCtx.startActivities(new Intent[]{mainIntent, dlIntent});
                android.os.Process.killProcess(android.os.Process.myPid());
                System.exit(0);
            } catch (Throwable t) {
                Log.e(TAG, "Relaunch into MediaDownloaderActivity failed", t);
            }
        }, 420L);
    }

    /**
     * Calculates the total disk space currently occupied by the Downloader feature.
     */
    public static long calculateTotalDownloaderFootprintBytes(Context context) {
        if (context == null) return 0L;
        long total = 0L;
        try {
            ApplicationInfo appInfo = context.getPackageManager()
                    .getApplicationInfo(context.getPackageName(), 0);
            if (appInfo.splitSourceDirs != null) {
                for (String path : appInfo.splitSourceDirs) {
                    if (path != null && path.contains("downloader")) {
                        File f = new File(path);
                        if (f.exists()) total += f.length();
                    }
                }
            }
            if (appInfo.nativeLibraryDir != null) {
                File nativeDir = new File(appInfo.nativeLibraryDir);
                if (nativeDir.exists()) {
                    total += computeDirSize(nativeDir);
                }
            }
        } catch (Throwable ignored) {
        }

        total += computeDirSize(new File(context.getFilesDir(), "youtubedl-core"));
        total += computeDirSize(new File(context.getNoBackupFilesDir(), "youtubedl-android"));
        File cachedSplit = new File(context.getCacheDir(), "split_downloader_stage.apk");
        if (cachedSplit.exists()) total += cachedSplit.length();
        return total;
    }

    private static long computeDirSize(File file) {
        if (file == null || !file.exists()) return 0L;
        if (file.isFile()) return file.length();
        long sum = 0L;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                try {
                    if (java.nio.file.Files.isSymbolicLink(child.toPath())) {
                        continue;
                    }
                } catch (Throwable ignored) {
                }
                sum += computeDirSize(child);
            }
        }
        return sum;
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    try {
                        if (java.nio.file.Files.isSymbolicLink(child.toPath())) {
                            child.delete();
                            continue;
                        }
                    } catch (Throwable ignored) {
                    }
                    deleteRecursively(child);
                }
            }
        }
        file.delete();
    }

    /**
     * Installs the Downloader Split APK from a user-selected URI (SAF document picker).
     */
    public static void installFromUri(Context context, Uri uri, ActionCallback callback) {
        Context appCtx = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            File staged = new File(appCtx.getCacheDir(), "split_downloader_stage.apk");
            try (InputStream in = appCtx.getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(staged)) {
                if (in == null) {
                    postComplete(callback, false, "Unable to open selected Split APK");
                    return;
                }
                byte[] buf = new byte[32768];
                int len;
                while ((len = in.read(buf)) > 0) {
                    out.write(buf, 0, len);
                }
            } catch (Exception e) {
                postComplete(callback, false, e.getMessage());
                return;
            }
            installStagedSplitApk(appCtx, staged, callback);
        });
    }

    /**
     * Locates a matching local split APK in Downloads or downloads it from GitHub Releases,
     * validates it, and installs it into KGPT.
     */
    public static void downloadOrLocateAndInstall(Context context, ActionCallback callback) {
        Context appCtx = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            File staged = new File(appCtx.getCacheDir(), "split_downloader_stage.apk");
            try {
                File localCandidate = findLocalSplitCandidate(appCtx);
                if (localCandidate != null) {
                    postStatus(callback, "Found local Split APK: " + localCandidate.getName());
                    copyFile(localCandidate, staged);
                } else {
                    postStatus(callback, "Downloading Downloader Split APK...");
                    downloadSplitFromGitHub(BuildConfig.VERSION_NAME, staged, callback);
                }
                installStagedSplitApk(appCtx, staged, callback);
            } catch (Exception e) {
                Log.e(TAG, "Split download/locate failed", e);
                postComplete(callback, false, e.getMessage());
            }
        });
    }

    private static File findLocalSplitCandidate(Context context) {
        String ver = BuildConfig.VERSION_NAME;
        String buildType = BuildConfig.BUILD_TYPE;
        List<String> candidateNames = Arrays.asList(
                "downloader-" + buildType + ".apk",
                "downloader-release.apk",
                "downloader-debug.apk",
                "KGPT-split-downloader-" + buildType + "-v" + ver + ".apk",
                "KGPT-split-downloader-release-v" + ver + ".apk",
                "KGPT-split-downloader-debug-v" + ver + ".apk",
                "KGPT-split-downloader-v" + ver + ".apk"
        );

        List<File> searchDirs = new ArrayList<>();
        if (context.getExternalFilesDir(null) != null) {
            searchDirs.add(context.getExternalFilesDir(null));
        }
        File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (downloads != null) {
            searchDirs.add(downloads);
            searchDirs.add(new File(downloads, "KGPT"));
        }

        for (File dir : searchDirs) {
            if (dir == null || !dir.exists()) continue;
            for (String name : candidateNames) {
                File f = new File(dir, name);
                if (f.exists() && f.isFile() && f.length() > 100_000) {
                    if (verifySplitApkMatchesBase(context, f) == null) {
                        return f;
                    }
                }
            }
        }

        return findMediaStoreSplitCandidate(context, candidateNames);
    }

    private static File findMediaStoreSplitCandidate(Context context, List<String> candidateNames) {
        if (context == null || android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) {
            return null;
        }
        String[] projection = new String[]{
                android.provider.MediaStore.Downloads._ID,
                android.provider.MediaStore.Downloads.DISPLAY_NAME,
                android.provider.MediaStore.Downloads.SIZE
        };
        String sortOrder = android.provider.MediaStore.Downloads.DATE_MODIFIED + " DESC";
        try (android.database.Cursor cursor = context.getContentResolver().query(
                android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                projection,
                android.provider.MediaStore.Downloads.SIZE + " > ?",
                new String[]{"100000"},
                sortOrder)) {
            if (cursor == null) {
                return null;
            }
            int idCol = cursor.getColumnIndex(android.provider.MediaStore.Downloads._ID);
            int nameCol = cursor.getColumnIndex(android.provider.MediaStore.Downloads.DISPLAY_NAME);
            if (idCol < 0 || nameCol < 0) {
                return null;
            }
            File cached = new File(context.getCacheDir(), "split_downloader_local_candidate.apk");
            while (cursor.moveToNext()) {
                String displayName = cursor.getString(nameCol);
                if (displayName == null || !candidateNames.contains(displayName)) {
                    continue;
                }
                long id = cursor.getLong(idCol);
                Uri contentUri = android.content.ContentUris.withAppendedId(
                        android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, id);
                try (InputStream checkIn = context.getContentResolver().openInputStream(contentUri)) {
                    if (checkIn == null
                            || SplitCompatVerifier.verifyArchiveStream(context, checkIn) != SplitCompatVerifier.Status.COMPATIBLE) {
                        continue;
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "MediaStore split check failed for " + displayName + ": " + t.getMessage());
                    continue;
                }
                try (InputStream copyIn = context.getContentResolver().openInputStream(contentUri);
                     OutputStream out = new FileOutputStream(cached)) {
                    if (copyIn == null) continue;
                    byte[] buf = new byte[32768];
                    int n;
                    while ((n = copyIn.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                }
                if (verifySplitApkMatchesBase(context, cached) == null) {
                    return cached;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "MediaStore Downloads query warning: " + t.getMessage());
        }
        return null;
    }

    private static void downloadSplitFromGitHub(String versionName, File destination, ActionCallback callback)
            throws Exception {
        String[] urls = new String[]{
                String.format(GITHUB_SPLIT_URL_TEMPLATE, versionName),
                String.format(GITHUB_LATEST_SPLIT_URL_TEMPLATE, versionName),
                String.format(GITHUB_RAW_NAME_SPLIT_URL_TEMPLATE, versionName),
                "https://github.com/Eluea/KGPT/releases/download/" + versionName
                        + "/KGPT-split-downloader-release-v" + versionName + ".apk",
                "https://github.com/Eluea/KGPT/releases/download/V" + versionName
                        + "/KGPT-split-downloader-release-v" + versionName + ".apk"
        };
        Exception lastError = null;
        for (String urlStr : urls) {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                conn.setRequestProperty("User-Agent", "KGPT-SplitManager/" + versionName);
                int code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new Exception("HTTP " + code + " from release server");
                }
                long total = conn.getContentLengthLong();
                try (InputStream in = conn.getInputStream();
                     FileOutputStream out = new FileOutputStream(destination)) {
                    byte[] buf = new byte[32768];
                    long downloaded = 0;
                    int len;
                    while ((len = in.read(buf)) > 0) {
                        out.write(buf, 0, len);
                        downloaded += len;
                        if (total > 0) {
                            int pct = (int) ((downloaded * 100L) / total);
                            postStatus(callback, "Downloading Split APK... " + pct + "%");
                        }
                    }
                }
                return;
            } catch (Exception e) {
                lastError = e;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        throw lastError != null ? lastError : new Exception("Split APK download failed");
    }

    /**
     * Validates a candidate Feature Split APK directly at the ZIP + binary AXML + APK Signing Block
     * level. NOTE: {@code PackageManager.getPackageArchiveInfo()} MUST NOT be used for split APKs
     * because AOSP's {@code parseMonolithicPackage} rejects {@code isFeatureSplit="true"} archives
     * and always returns {@code null}! Cryptographic certificate & versionCode equality against
     * {@code base.apk} is enforced by {@code system_server}'s {@code PackageInstallerSession}.
     *
     * @return {@code null} if valid, or a clear rejection reason.
     */
    public static String verifySplitApkMatchesBase(Context context, File apkFile) {
        String expectedPkg = context != null ? context.getPackageName() : "tn.eluea.kgpt";
        String structError = verifySplitArchiveStructure(context, apkFile, expectedPkg);
        if (structError != null) {
            return structError;
        }
        if (context != null) {
            try (InputStream is = new java.io.FileInputStream(apkFile)) {
                SplitCompatVerifier.Status compat = SplitCompatVerifier.verifyArchiveStream(context, is);
                if (compat != SplitCompatVerifier.Status.COMPATIBLE) {
                    return SplitCompatVerifier.formatMismatchMessage(context, compat);
                }
            } catch (Exception e) {
                Log.w(TAG, "Compat check failed on " + apkFile.getName() + ": " + e.getMessage());
                return context.getString(tn.eluea.kgpt.R.string.split_downloader_incompatible_archive);
            }
        }
        return null;
    }

    static String verifySplitArchiveStructure(File apkFile, String expectedPackageName) {
        return verifySplitArchiveStructure(null, apkFile, expectedPackageName);
    }

    static String verifySplitArchiveStructure(Context context, File apkFile, String expectedPackageName) {
        if (apkFile == null || !apkFile.exists() || apkFile.length() < 32_768L) {
            return context != null
                    ? context.getString(tn.eluea.kgpt.R.string.split_err_empty_apk)
                    : "APK file is empty or missing";
        }

        boolean hasV1CertEntry = false;
        byte[] manifestBytes;

        try (ZipFile zip = new ZipFile(apkFile)) {
            ZipEntry manifestEntry = zip.getEntry("AndroidManifest.xml");
            ZipEntry dexEntry = zip.getEntry("classes.dex");
            if (manifestEntry == null) {
                return context != null
                        ? context.getString(tn.eluea.kgpt.R.string.split_err_corrupt_apk)
                        : "Corrupted APK archive (missing AndroidManifest.xml)";
            }
            if (dexEntry == null) {
                return context != null
                        ? context.getString(tn.eluea.kgpt.R.string.split_err_missing_dex)
                        : "Incomplete Split APK (missing classes.dex)";
            }
            if (manifestEntry.getSize() > 4 * 1024 * 1024L) {
                return context != null
                        ? context.getString(tn.eluea.kgpt.R.string.split_err_missing_manifest)
                        : "Cannot read AndroidManifest inside Split APK";
            }

            try (InputStream is = zip.getInputStream(manifestEntry);
                 ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) > 0) {
                    bos.write(buf, 0, n);
                }
                manifestBytes = bos.toByteArray();
            }

            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName().toUpperCase(Locale.US);
                if (name.startsWith("META-INF/")
                        && (name.endsWith(".RSA") || name.endsWith(".EC") || name.endsWith(".DSA"))) {
                    hasV1CertEntry = true;
                    break;
                }
            }
        } catch (Exception e) {
            return context != null
                    ? context.getString(tn.eluea.kgpt.R.string.split_err_corrupt_apk)
                    : "Corrupted APK archive";
        }

        if (manifestBytes.length < 32 || !containsAxmlString(manifestBytes, expectedPackageName)) {
            return context != null
                    ? context.getString(tn.eluea.kgpt.R.string.split_err_wrong_pkg)
                    : "Invalid package: not KGPT";
        }

        boolean hasMainActivity = containsAxmlString(manifestBytes, "tn.eluea.kgpt.ui.main.MainActivity");
        boolean hasDownloaderActivity = containsAxmlString(manifestBytes, "MediaShareActivity")
                || containsAxmlString(manifestBytes, "MediaDownloaderActivity");
        if (hasMainActivity || !hasDownloaderActivity) {
            return context != null
                    ? context.getString(tn.eluea.kgpt.R.string.split_downloader_incompatible_archive)
                    : "Selected base APK — please choose downloader-release.apk instead";
        }

        if (!hasV1CertEntry && !hasApkSigningBlockV2OrV3(apkFile)) {
            return context != null
                    ? context.getString(tn.eluea.kgpt.R.string.split_err_invalid_sig)
                    : "Untrusted or missing APK signature v2/v3";
        }

        return null;
    }

    /**
     * Searches Android Binary XML (AXML) string pools in both UTF-8 and UTF-16LE encodings.
     */
    static boolean containsAxmlString(byte[] data, String needle) {
        if (data == null || needle == null || needle.isEmpty()) return false;
        byte[] utf8 = needle.getBytes(StandardCharsets.UTF_8);
        byte[] utf16le = needle.getBytes(StandardCharsets.UTF_16LE);
        return indexOfBytes(data, utf8) >= 0 || indexOfBytes(data, utf16le) >= 0;
    }

    private static int indexOfBytes(byte[] haystack, byte[] needle) {
        if (needle.length == 0 || haystack.length < needle.length) return -1;
        byte first = needle[0];
        int max = haystack.length - needle.length;
        for (int i = 0; i <= max; i++) {
            if (haystack[i] != first) {
                while (++i <= max && haystack[i] != first) {
                    // fast scan
                }
            }
            if (i <= max) {
                int j = 1;
                while (j < needle.length && haystack[i + j] == needle[j]) {
                    j++;
                }
                if (j == needle.length) return i;
            }
        }
        return -1;
    }

    /**
     * Checks for the "APK Sig Block 42" magic header immediately preceding the ZIP Central Directory
     * (APK Signature Scheme v2 / v3 / v4).
     */
    private static boolean hasApkSigningBlockV2OrV3(File apkFile) {
        byte[] magic = "APK Sig Block 42".getBytes(StandardCharsets.US_ASCII);
        try (RandomAccessFile raf = new RandomAccessFile(apkFile, "r")) {
            long len = raf.length();
            // Scan the tail (up to 256 KB from end, where EOCD + Central Directory sit on small/medium APKs,
            // or read EOCD offset at tail to jump directly to Central Directory start!)
            int tailLen = (int) Math.min(len, 65558L);
            byte[] tail = new byte[tailLen];
            raf.seek(len - tailLen);
            raf.readFully(tail);

            // Locate ZIP End of Central Directory (0x06054b50 -> little-endian 50 4B 05 06)
            for (int i = tailLen - 22; i >= 0; i--) {
                if (tail[i] == 0x50 && tail[i + 1] == 0x4B && tail[i + 2] == 0x05 && tail[i + 3] == 0x06) {
                    long cdOffset = ((tail[i + 16] & 0xFFL))
                            | ((tail[i + 17] & 0xFFL) << 8)
                            | ((tail[i + 18] & 0xFFL) << 16)
                            | ((tail[i + 19] & 0xFFL) << 24);
                    if (cdOffset >= 24L && cdOffset <= len) {
                        byte[] sigMagicBuf = new byte[16];
                        raf.seek(cdOffset - 16L);
                        raf.readFully(sigMagicBuf);
                        if (Arrays.equals(sigMagicBuf, magic)) {
                            return true;
                        }
                    }
                    break;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static void installStagedSplitApk(Context context, File stagedApk, ActionCallback callback) {
        String err = verifySplitApkMatchesBase(context, stagedApk);
        if (err != null) {
            stagedApk.delete();
            postComplete(callback, false, err);
            return;
        }

        postStatus(callback, "Installing Downloader Split...");

        // 1. Try silent Root `su -c` split session first (zero prompts, zero stdin corruption)
        if (tryRootInstallSplit(context.getPackageName(), stagedApk)) {
            stagedApk.delete();
            enableDownloaderTriggersAndActions(context);
            DownloaderBridge.invalidateCache();
            postComplete(callback, true, null);
            return;
        }

        // 2. Fallback to official Android PackageInstaller (MODE_INHERIT_EXISTING)
        try {
            PackageInstaller installer = context.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_INHERIT_EXISTING);
            params.setAppPackageName(context.getPackageName());
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                params.setDontKillApp(true);
            }

            int sessionId = installer.createSession(params);
            activeSessionId = sessionId;
            try (PackageInstaller.Session session = installer.openSession(sessionId)) {
                try (InputStream in = new FileInputStream(stagedApk);
                     OutputStream out = session.openWrite("split_downloader.apk", 0, stagedApk.length())) {
                    byte[] buf = new byte[32768];
                    int len;
                    while ((len = in.read(buf)) > 0) {
                        out.write(buf, 0, len);
                    }
                    session.fsync(out);
                }

                pendingSessionCallback = callback;
                Intent statusIntent = new Intent(context, SplitInstallStatusReceiver.class);
                statusIntent.setAction(SplitInstallStatusReceiver.ACTION_SPLIT_SESSION_STATUS);
                statusIntent.putExtra(SplitInstallStatusReceiver.EXTRA_OPERATION, SplitInstallStatusReceiver.OP_INSTALL);
                statusIntent.setPackage(context.getPackageName());

                int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    piFlags |= PendingIntent.FLAG_MUTABLE;
                }
                PendingIntent pi = PendingIntent.getBroadcast(context, sessionId, statusIntent, piFlags);
                session.commit(pi.getIntentSender());
            } finally {
                stagedApk.delete();
            }
        } catch (Exception e) {
            activeSessionId = -1;
            stagedApk.delete();
            Log.e(TAG, "PackageInstaller split install failed", e);
            postComplete(callback, false, e.getMessage());
        }
    }

    /**
     * Permanently removes the entire Downloader feature from KGPT.
     */
    public static void uninstallDownloaderPermanently(Context context, ActionCallback callback) {
        Context appCtx = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            try {
                postStatus(callback, "Purging downloader runtime & caches...");

                try {
                    Intent stopSvc = new Intent();
                    stopSvc.setComponent(new ComponentName(
                            appCtx.getPackageName(),
                            "tn.eluea.kgpt.features.downloader.service.MediaDownloadService"));
                    appCtx.stopService(stopSvc);
                } catch (Throwable ignored) {
                }

                DownloaderBridge.Provider provider = DownloaderBridge.getProvider(appCtx);
                if (provider != null) {
                    try {
                        provider.shutdownAndPurgeEngine(appCtx);
                    } catch (Throwable ignored) {
                    }
                }

                deleteRecursively(new File(appCtx.getFilesDir(), "youtubedl-core"));
                deleteRecursively(new File(appCtx.getNoBackupFilesDir(), "youtubedl-android"));
                new File(appCtx.getCacheDir(), "split_downloader_stage.apk").delete();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    appCtx.deleteSharedPreferences("kgpt_downloader_prefs");
                } else {
                    appCtx.getSharedPreferences("kgpt_downloader_prefs", Context.MODE_PRIVATE)
                            .edit().clear().commit();
                }

                try {
                    LSPosedHelper.removeScope("com.google.android.youtube");
                    LSPosedHelper.removeScope("com.google.android.apps.youtube.music");
                } catch (Throwable ignored) {
                }

                disableDownloaderTriggersAndActions(appCtx);
                DownloaderBridge.invalidateCache();

                if (!isSplitInstalled(appCtx)) {
                    postComplete(callback, true, null);
                    return;
                }

                postStatus(callback, "Uninstalling Downloader Split APK...");

                ApplicationInfo appInfo = appCtx.getPackageManager()
                        .getApplicationInfo(appCtx.getPackageName(), 0);
                List<String> splitNamesToRemove = new ArrayList<>();
                if (appInfo.splitNames != null) {
                    for (String s : appInfo.splitNames) {
                        if (s != null && s.contains("downloader")) {
                            splitNamesToRemove.add(s);
                        }
                    }
                }
                if (splitNamesToRemove.isEmpty()) {
                    splitNamesToRemove.add(SPLIT_NAME);
                }

                if (tryRootRemoveSplits(appCtx.getPackageName(), appInfo.sourceDir, splitNamesToRemove)) {
                    DownloaderBridge.invalidateCache();
                    postComplete(callback, true, null);
                    return;
                }

                PackageInstaller installer = appCtx.getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams params =
                        new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_INHERIT_EXISTING);
                params.setAppPackageName(appCtx.getPackageName());

                int sessionId = installer.createSession(params);
                activeSessionId = sessionId;
                try (PackageInstaller.Session session = installer.openSession(sessionId)) {
                    for (String split : splitNamesToRemove) {
                        session.removeSplit(split);
                    }
                    pendingSessionCallback = callback;
                    Intent statusIntent = new Intent(appCtx, SplitInstallStatusReceiver.class);
                    statusIntent.setAction(SplitInstallStatusReceiver.ACTION_SPLIT_SESSION_STATUS);
                    statusIntent.putExtra(SplitInstallStatusReceiver.EXTRA_OPERATION, SplitInstallStatusReceiver.OP_REMOVE);
                    statusIntent.setPackage(appCtx.getPackageName());

                    int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        piFlags |= PendingIntent.FLAG_MUTABLE;
                    }
                    PendingIntent pi = PendingIntent.getBroadcast(appCtx, sessionId, statusIntent, piFlags);
                    session.commit(pi.getIntentSender());
                }
            } catch (Exception e) {
                activeSessionId = -1;
                Log.e(TAG, "Permanent split removal failed", e);
                postComplete(callback, false, e.getMessage());
            }
        });
    }

    private static void enableDownloaderTriggersAndActions(Context context) {
        try {
            if (SPManager.isReady()) {
                List<ParsePattern> patterns = SPManager.getInstance().getParsePatterns();
                boolean changed = false;
                for (int i = 0; i < patterns.size(); i++) {
                    ParsePattern p = patterns.get(i);
                    if (p.getType() == PatternType.MediaDownloader && !p.isEnabled()) {
                        patterns.set(i, p.withEnabled(true));
                        changed = true;
                    }
                }
                if (changed) {
                    SPManager.getInstance().setParsePatterns(patterns);
                }
            }

            TextActionManager tam = new TextActionManager(context);
            Set<TextAction> actions = new HashSet<>(tam.getEnabledActions());
            actions.add(TextAction.DOWNLOAD);
            String encoded = TextActionManager.encodeEnabledActions(actions);
            tam.destroy();
            tn.eluea.kgpt.provider.ConfigClient client = SPManager.isReady()
                    ? SPManager.getInstance().getConfigClient()
                    : new tn.eluea.kgpt.provider.ConfigClient(context, false);
            try {
                client.putBoolean("text_action_disabled_DOWNLOAD", false);
                client.putString("text_actions_list", encoded);
            } finally {
                if (!SPManager.isReady()) {
                    client.destroy();
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to re-enable downloader triggers: " + t.getMessage());
        }
    }

    private static void disableDownloaderTriggersAndActions(Context context) {
        try {
            if (SPManager.isReady()) {
                List<ParsePattern> patterns = SPManager.getInstance().getParsePatterns();
                boolean changed = false;
                for (int i = 0; i < patterns.size(); i++) {
                    ParsePattern p = patterns.get(i);
                    if (p.getType() == PatternType.MediaDownloader && p.isEnabled()) {
                        patterns.set(i, p.withEnabled(false));
                        changed = true;
                    }
                }
                if (changed) {
                    SPManager.getInstance().setParsePatterns(patterns);
                }
            }

            TextActionManager tam = new TextActionManager(context);
            Set<TextAction> actions = new HashSet<>(tam.getEnabledActions());
            actions.remove(TextAction.DOWNLOAD);
            String encoded = TextActionManager.encodeEnabledActions(actions);
            tam.destroy();
            tn.eluea.kgpt.provider.ConfigClient client = SPManager.isReady()
                    ? SPManager.getInstance().getConfigClient()
                    : new tn.eluea.kgpt.provider.ConfigClient(context, false);
            try {
                client.putBoolean("text_action_disabled_DOWNLOAD", true);
                client.putString("text_actions_list", encoded);
            } finally {
                if (!SPManager.isReady()) {
                    client.destroy();
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to disable downloader triggers: " + t.getMessage());
        }
    }

    /**
     * Installs the split APK via Root using `su -c` argv invocation so `/system/bin/sh` never
     * consumes binary APK header bytes from stdin.
     */
    private static boolean tryRootInstallSplit(String packageName, File splitApk) {
        int sessionId = -1;
        Process writeProc = null;
        try {
            String createOut = execRootCommand("pm install-create -r --dont-kill -p " + packageName);
            if (createOut == null || parseSessionId(createOut) < 0) {
                createOut = execRootCommand("pm install-create -r -p " + packageName);
            }
            if (createOut == null) return false;
            sessionId = parseSessionId(createOut);
            if (sessionId < 0) return false;

            String writeCmd = "pm install-write -S " + splitApk.length()
                    + " " + sessionId + " split_downloader.apk -";
            writeProc = new ProcessBuilder("su", "-c", writeCmd).redirectErrorStream(true).start();
            try (OutputStream os = writeProc.getOutputStream();
                 FileInputStream fis = new FileInputStream(splitApk)) {
                byte[] buf = new byte[32768];
                int len;
                while ((len = fis.read(buf)) > 0) {
                    os.write(buf, 0, len);
                }
                os.flush();
            }

            StringBuilder writeLog = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(writeProc.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) {
                    writeLog.append(line).append('\n');
                }
            }

            int writeExit = writeProc.waitFor();
            if (writeExit != 0 || !writeLog.toString().contains("Success")) {
                Log.w(TAG, "Root pm install-write failed: " + writeLog);
                execRootCommand("pm install-abandon " + sessionId);
                return false;
            }

            String commitOut = execRootCommand("pm install-commit " + sessionId);
            if (commitOut != null && commitOut.contains("Success")) {
                return true;
            }
            Log.w(TAG, "Root pm install-commit failed: " + commitOut);
            return false;
        } catch (Throwable t) {
            if (sessionId >= 0) {
                execRootCommand("pm install-abandon " + sessionId);
            }
            Log.d(TAG, "Root split install not used: " + t.getMessage());
            return false;
        } finally {
            if (writeProc != null) writeProc.destroy();
        }
    }

    private static boolean tryRootRemoveSplits(String packageName, String baseApkSourceDir, List<String> splitNames) {
        try {
            String createOut = execRootCommand("pm install-create -r -p " + packageName);
            if (createOut != null) {
                int sessionId = parseSessionId(createOut);
                if (sessionId >= 0) {
                    boolean removedAny = false;
                    for (String split : splitNames) {
                        String remOut = execRootCommand("pm install-remove " + sessionId + " " + split);
                        if (remOut != null && remOut.contains("Success")) {
                            removedAny = true;
                        }
                    }
                    if (removedAny) {
                        String commitOut = execRootCommand("pm install-commit " + sessionId);
                        if (commitOut != null && commitOut.contains("Success")) {
                            return true;
                        }
                    } else {
                        execRootCommand("pm install-abandon " + sessionId);
                    }
                }
            }

            if (baseApkSourceDir != null && new File(baseApkSourceDir).exists()) {
                String reinstallOut = execRootCommand("pm install -r -d \"" + baseApkSourceDir + "\"");
                if (reinstallOut != null && reinstallOut.contains("Success")) {
                    return true;
                }
            }
        } catch (Throwable t) {
            Log.d(TAG, "Root split removal not used: " + t.getMessage());
        }
        return false;
    }

    private static String execRootCommand(String command) {
        Process process = null;
        try {
            process = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
            process.getOutputStream().close();
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            int code = process.waitFor();
            return code == 0 ? sb.toString() : null;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (process != null) process.destroy();
        }
    }

    private static int parseSessionId(String output) {
        Matcher m = Pattern.compile("\\[(\\d+)]").matcher(output);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        return -1;
    }

    private static void copyFile(File src, File dst) throws Exception {
        try (InputStream in = new FileInputStream(src);
             OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[32768];
            int len;
            while ((len = in.read(buf)) > 0) {
                out.write(buf, 0, len);
            }
        }
    }

    private static void postStatus(ActionCallback cb, String msg) {
        if (cb != null) {
            MAIN_HANDLER.post(() -> cb.onStatus(msg));
        }
    }

    private static void postComplete(ActionCallback cb, boolean ok, String msg) {
        if (cb != null) {
            MAIN_HANDLER.post(() -> cb.onComplete(ok, msg));
        }
    }
}
