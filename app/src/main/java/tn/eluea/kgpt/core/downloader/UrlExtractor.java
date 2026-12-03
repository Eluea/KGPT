/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.core.downloader;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Zero-dependency URL extraction and formatting utilities kept in the base app
 * so text triggers and selection menus can detect URLs without requiring the
 * optional :downloader Split APK to be installed.
 */
public final class UrlExtractor {

    private static final Pattern URL_PATTERN = Pattern.compile(
            "https?://[-a-zA-Z0-9+&@#/%?=~_|!:,.;]*[-a-zA-Z0-9+&@#/%=~_|]"
    );

    private UrlExtractor() {
    }

    public static String extractUrl(String text) {
        if (text == null || text.trim().isEmpty()) {
            return null;
        }
        List<String> all = extractAllUrls(text);
        if (!all.isEmpty()) {
            return all.get(0);
        }
        return text.trim();
    }

    public static List<String> extractAllUrls(String text) {
        List<String> urls = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) {
            return urls;
        }
        Set<String> seen = new LinkedHashSet<>();
        Matcher matcher = URL_PATTERN.matcher(text);
        while (matcher.find()) {
            String url = matcher.group();
            if (url != null && !url.trim().isEmpty()) {
                url = url.replaceAll("[.,;)\\]>]+$", "").trim();
                if (!url.isEmpty()) {
                    seen.add(url);
                }
            }
        }
        urls.addAll(seen);
        return urls;
    }

    public static String formatFileSize(long bytes) {
        if (bytes <= 0) return "0 MB";
        if (bytes < 1024) return bytes + " B";
        int exp = (int) (Math.log(bytes) / Math.log(1024));
        String pre = "KMGTPE".charAt(exp - 1) + "";
        return String.format(Locale.US, "%.1f %sB", bytes / Math.pow(1024, exp), pre);
    }
}
