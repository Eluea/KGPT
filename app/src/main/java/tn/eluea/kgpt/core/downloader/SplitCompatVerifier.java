/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.core.downloader;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

import tn.eluea.kgpt.R;

/**
 * Verifies build-time compatibility between the base APK (:app) and the dynamic
 * Media Downloader Split APK (:downloader). Prevents runtime Resources$NotFoundException
 * crashes when a user selects an older or mismatched downloader APK build.
 */
public final class SplitCompatVerifier {

    private static final String TAG = "KGPT_SplitCompat";
    public static final String APP_COMPAT_ASSET = "kgpt_app_compat.txt";
    public static final String SPLIT_COMPAT_ASSET = "kgpt_split_compat.txt";
    private static final String SPLIT_ARCHIVE_ENTRY = "assets/" + SPLIT_COMPAT_ASSET;
    private static final String SPLIT_NAME_DOWNLOADER = "downloader";
    private static final int MAX_TOKEN_BYTES = 256;

    private static volatile String sCachedExpectedToken;

    public enum Status {
        COMPATIBLE,
        MISSING_TOKEN,
        MISMATCH
    }

    private SplitCompatVerifier() {
    }

    /**
     * Reads the expected build compatibility token packaged inside the base APK.
     */
    @Nullable
    public static String getExpectedAppToken(@NonNull Context context) {
        String cached = sCachedExpectedToken;
        if (cached != null) {
            return cached;
        }
        try (InputStream is = context.getApplicationContext().getAssets().open(APP_COMPAT_ASSET)) {
            String token = readTokenBounded(is);
            if (!TextUtils.isEmpty(token)) {
                sCachedExpectedToken = token;
                return token;
            }
        } catch (Throwable t) {
            Log.w(TAG, "Unable to read " + APP_COMPAT_ASSET + ": " + t.getMessage());
        }
        return null;
    }

    /**
     * Checks whether an already-installed "downloader" split APK matches the current base APK build.
     */
    public static boolean isInstalledSplitCompatible(@NonNull Context context) {
        String expected = getExpectedAppToken(context);
        if (TextUtils.isEmpty(expected)) {
            return true;
        }
        String installedToken = readInstalledSplitToken(context);
        boolean matches = expected.equals(installedToken);
        if (!matches) {
            Log.w(TAG, "Installed downloader split token mismatch: expected=" + expected
                    + " actual=" + installedToken);
        }
        return matches;
    }

    /**
     * Reads the split compat token directly from the installed split APK on disk,
     * bypassing AssetManager caches (so it works immediately after --dont-kill installs).
     */
    @Nullable
    public static String readInstalledSplitToken(@NonNull Context context) {
        try {
            ApplicationInfo appInfo = context.getPackageManager().getApplicationInfo(
                    context.getPackageName(), 0);
            String[] splitNames = appInfo.splitNames;
            String[] splitDirs = appInfo.splitSourceDirs != null
                    ? appInfo.splitSourceDirs
                    : appInfo.splitPublicSourceDirs;
            if (splitNames == null || splitDirs == null) {
                return null;
            }
            int len = Math.min(splitNames.length, splitDirs.length);
            for (int i = 0; i < len; i++) {
                if (SPLIT_NAME_DOWNLOADER.equals(splitNames[i]) && !TextUtils.isEmpty(splitDirs[i])) {
                    return readTokenFromZipFile(new File(splitDirs[i]));
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed inspecting installed split APK token: " + t.getMessage());
        }
        return null;
    }

    /**
     * Reads the compat token packaged inside an archive file on disk without installing it.
     */
    @Nullable
    public static String readTokenFromZipFile(@NonNull File apkFile) {
        if (!apkFile.isFile() || !apkFile.canRead()) {
            return null;
        }
        try (ZipFile zip = new ZipFile(apkFile)) {
            ZipEntry entry = zip.getEntry(SPLIT_ARCHIVE_ENTRY);
            if (entry == null) {
                return null;
            }
            try (InputStream is = zip.getInputStream(entry)) {
                return readTokenBounded(is);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed reading compat token from file " + apkFile.getName() + ": " + t.getMessage());
            return null;
        }
    }

    /**
     * Checks an open stream of a candidate Split APK against the base APK build token.
     */
    @NonNull
    public static Status verifyArchiveStream(@NonNull Context context, @NonNull InputStream apkStream) {
        String expected = getExpectedAppToken(context);
        if (TextUtils.isEmpty(expected)) {
            return Status.COMPATIBLE;
        }
        String archiveToken = readTokenFromZipStream(apkStream);
        if (TextUtils.isEmpty(archiveToken)) {
            return Status.MISSING_TOKEN;
        }
        return expected.equals(archiveToken) ? Status.COMPATIBLE : Status.MISMATCH;
    }

    /**
     * Convenience check for a local APK file on disk.
     */
    public static boolean isArchiveFileCompatible(@NonNull Context context, @NonNull File apkFile) {
        try (InputStream is = new BufferedInputStream(new FileInputStream(apkFile))) {
            return verifyArchiveStream(context, is) == Status.COMPATIBLE;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * User-facing localized error message when a candidate archive does not match this base build.
     */
    @NonNull
    public static String formatMismatchMessage(@NonNull Context context, @NonNull Status status) {
        return context.getString(R.string.split_downloader_incompatible_archive);
    }

    @Nullable
    static String readTokenFromZipStream(@NonNull InputStream rawStream) {
        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(rawStream))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (SPLIT_ARCHIVE_ENTRY.equals(entry.getName())) {
                    return readTokenBounded(zis);
                }
                zis.closeEntry();
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed scanning split ZIP stream for compat token: " + t.getMessage());
        }
        return null;
    }

    @Nullable
    private static String readTokenBounded(@NonNull InputStream is) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[128];
        int total = 0;
        int n;
        while ((n = is.read(buf)) != -1) {
            int toWrite = Math.min(n, MAX_TOKEN_BYTES - total);
            if (toWrite > 0) {
                baos.write(buf, 0, toWrite);
                total += toWrite;
            }
            if (total >= MAX_TOKEN_BYTES) {
                break;
            }
        }
        String text = new String(baos.toByteArray(), StandardCharsets.UTF_8).trim();
        return text.isEmpty() ? null : text;
    }
}
