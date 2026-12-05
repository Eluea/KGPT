/*
 * Copyright (c) 2025 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 *
 *
 * KGPT - AI in your keyboard
 * Copyright (C) 2024-2025 Amr Aldeeb @Eluea
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package tn.eluea.kgpt.updater;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tn.eluea.kgpt.BuildConfig;

/**
 * Checks for updates from GitHub Releases API.
 * 
 * Repository: Eluea/KGPT
 * API: https://api.github.com/repos/Eluea/KGPT/releases/latest
 */
public class UpdateChecker {

    private static final String TAG = "KGPT_UpdateChecker";

    // GitHub API Configuration
    private static final String GITHUB_OWNER = "Eluea";
    private static final String GITHUB_REPO = "KGPT";
    private static final String API_URL = "https://api.github.com/repos/" + GITHUB_OWNER + "/" + GITHUB_REPO
            + "/releases/latest";

    // Regex to extract SHA256 checksum from release notes
    // Matches both "Checksum (SHA256):\n`abc...`" and "SHA256: abc..." / "**SHA256:** `abc...`"
    private static final Pattern CHECKSUM_PATTERN = Pattern.compile(
            "(?:Checksum(?:\\s*\\([^)]*\\))?|SHA256)\\s*[*`:]*\\s+[`]?([a-fA-F0-9]{64})[`]?",
            Pattern.CASE_INSENSITIVE);

    private final Context context;

    public UpdateChecker(Context context) {
        this.context = context.getApplicationContext();
    }

    /**
     * Check for updates synchronously. Call from background thread.
     * 
     * @return UpdateInfo if a newer version is available, null otherwise
     */
    public UpdateInfo checkForUpdate() {
        try {
            Log.d(TAG, "Checking for updates from: " + API_URL);

            JSONObject release = fetchLatestRelease();
            if (release == null) {
                Log.w(TAG, "Failed to fetch release info");
                return null;
            }

            UpdateInfo updateInfo = parseReleaseInfo(release);
            if (updateInfo == null) {
                Log.w(TAG, "Failed to parse release info");
                return null;
            }

            // Compare versions
            if (isNewerVersion(updateInfo.getCleanVersionName())) {
                Log.i(TAG, "New update available: " + updateInfo.getVersionName());
                return updateInfo;
            } else {
                Log.d(TAG, "No update needed. Current: " + BuildConfig.VERSION_NAME +
                        ", Latest: " + updateInfo.getVersionName());
                return null;
            }

        } catch (Exception e) {
            Log.e(TAG, "Error checking for updates", e);
            return null;
        }
    }

    /**
     * Fetch latest release JSON from GitHub API
     */
    private JSONObject fetchLatestRelease() throws IOException, JSONException {
        URL url = java.net.URI.create(API_URL).toURL();
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();

        try {
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setRequestProperty("User-Agent", "KGPT-Updater/" + BuildConfig.VERSION_NAME);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);

            int responseCode = connection.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "GitHub API returned: " + responseCode);
                return null;
            }

            StringBuilder response = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(connection.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    response.append(line);
                }
            }

            return new JSONObject(response.toString());

        } finally {
            connection.disconnect();
        }
    }

    /**
     * Parse GitHub release JSON into UpdateInfo
     */
    UpdateInfo parseReleaseInfo(JSONObject release) throws JSONException {
        String tagName = release.optString("tag_name", "");
        String changelog = release.optString("body", "No changelog available.");
        String releaseDate = release.optString("published_at", "");

        // Find APK asset
        JSONArray assets = release.optJSONArray("assets");
        if (assets == null || assets.length() == 0) {
            Log.w(TAG, "No assets found in release");
            return null;
        }

        String downloadUrl = null;
        long fileSize = 0;

        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            String name = asset.optString("name", "");
            String lower = name.toLowerCase(java.util.Locale.ROOT);
            if (!lower.endsWith(".apk")) {
                continue;
            }
            // Never promote a feature split APK (e.g. split-downloader) to main app update APK
            if (lower.contains("split-downloader")
                    || lower.startsWith("downloader-")
                    || lower.contains("-split-")) {
                continue;
            }
            String url = asset.optString("browser_download_url", null);
            long size = asset.optLong("size", 0);
            downloadUrl = url;
            fileSize = size;
            Log.d(TAG, "Found APK: " + name + " (" + fileSize + " bytes)");
            if (lower.startsWith("kgpt-release")) {
                break;
            }
        }

        if (downloadUrl == null) {
            Log.w(TAG, "No APK found in release assets");
            return null;
        }

        // Security: Ensure HTTPS
        if (!downloadUrl.toLowerCase(java.util.Locale.ROOT).startsWith("https://")) {
            Log.e(TAG, "Security: Download URL is not HTTPS!");
            return null;
        }

        // Extract checksum from changelog
        String checksum = extractChecksum(changelog);
        if (checksum != null) {
            Log.d(TAG, "Found checksum in release notes: " + checksum.substring(0, 8) + "...");
        } else {
            Log.w(TAG, "No checksum found in release notes");
        }

        // Calculate version code from tag (e.g., v4.1.0 -> 4010)
        int versionCode = parseVersionCode(tagName);

        return new UpdateInfo(
                tagName,
                versionCode,
                changelog,
                downloadUrl,
                checksum,
                releaseDate,
                fileSize);
    }

    /**
     * Extract SHA256 checksum from release notes
     */
    static String extractChecksum(String releaseNotes) {
        if (releaseNotes == null || releaseNotes.isEmpty()) {
            return null;
        }

        Matcher matcher = CHECKSUM_PATTERN.matcher(releaseNotes);
        if (matcher.find()) {
            return matcher.group(1).toLowerCase(java.util.Locale.ROOT);
        }

        return null;
    }

    /**
     * Parse version string to a deterministic integer score without patch-overflow.
     * Supports up to 999 per segment (e.g. "v4.2.3" -> 4002003).
     */
    private int parseVersionCode(String versionTag) {
        try {
            int[] parts = parseNumericSegments(versionTag);
            int major = Math.min(999, parts.length > 0 ? parts[0] : 0);
            int minor = Math.min(999, parts.length > 1 ? parts[1] : 0);
            int patch = Math.min(999, parts.length > 2 ? parts[2] : 0);
            return major * 1_000_000 + minor * 1_000 + patch;
        } catch (Exception e) {
            return 0;
        }
    }

    private static int[] parseNumericSegments(String versionTag) {
        if (versionTag == null) return new int[]{0};
        String trimmed = versionTag.trim().replaceFirst("^[vV]+", "");
        // Separate pre-release suffix (-alpha, -beta, -rc...) before splitting numeric core
        int dashIdx = trimmed.indexOf('-');
        String core = dashIdx >= 0 ? trimmed.substring(0, dashIdx) : trimmed;
        String clean = core.replaceAll("[^0-9.]", "");
        if (clean.isEmpty()) return new int[]{0};
        String[] rawParts = clean.split("\\.");
        int[] nums = new int[rawParts.length];
        for (int i = 0; i < rawParts.length; i++) {
            try {
                nums[i] = rawParts[i].isEmpty() ? 0 : Integer.parseInt(rawParts[i]);
            } catch (NumberFormatException e) {
                nums[i] = 0;
            }
        }
        return nums;
    }

    private static int preReleaseRank(String versionTag) {
        if (versionTag == null) return 100;
        int dashIdx = versionTag.indexOf('-');
        if (dashIdx < 0) return 100; // stable release > any pre-release
        String pre = versionTag.substring(dashIdx + 1).toLowerCase(java.util.Locale.ROOT);
        if (pre.startsWith("rc")) return 30;
        if (pre.startsWith("beta")) return 20;
        if (pre.startsWith("alpha")) return 10;
        return 1;
    }

    /**
     * Compare two semantic version strings segment-by-segment.
     * Returns > 0 if remoteVersion > currentVersion, 0 if equal, < 0 if older.
     */
    public static int compareVersions(String remoteVersion, String currentVersion) {
        int[] remoteParts = parseNumericSegments(remoteVersion);
        int[] currentParts = parseNumericSegments(currentVersion);
        int maxLen = Math.max(remoteParts.length, currentParts.length);
        for (int i = 0; i < maxLen; i++) {
            int r = i < remoteParts.length ? remoteParts[i] : 0;
            int c = i < currentParts.length ? currentParts[i] : 0;
            if (r != c) {
                return Integer.compare(r, c);
            }
        }
        return Integer.compare(preReleaseRank(remoteVersion), preReleaseRank(currentVersion));
    }

    /**
     * Compare version strings using full semantic segment comparison.
     */
    public static boolean isVersionNewer(String remoteVersion, String currentVersion) {
        if (remoteVersion == null || remoteVersion.trim().isEmpty()) {
            return false;
        }
        if (currentVersion == null || currentVersion.trim().isEmpty()) {
            return true;
        }
        return compareVersions(remoteVersion, currentVersion) > 0;
    }

    /**
     * Compare version strings to determine if remote is newer
     */
    private boolean isNewerVersion(String remoteVersion) {
        try {
            String currentVersion = BuildConfig.VERSION_NAME;
            boolean newer = isVersionNewer(remoteVersion, currentVersion);
            Log.d(TAG, "Version comparison: current=" + currentVersion + ", remote=" + remoteVersion + ", newer=" + newer);
            return newer;
        } catch (Exception e) {
            Log.e(TAG, "Error comparing versions", e);
            return false;
        }
    }

    /**
     * Get current app version name
     */
    public static String getCurrentVersion() {
        return BuildConfig.VERSION_NAME;
    }

    /**
     * Get GitHub repository URL
     */
    public static String getRepositoryUrl() {
        return "https://github.com/" + GITHUB_OWNER + "/" + GITHUB_REPO;
    }
}
