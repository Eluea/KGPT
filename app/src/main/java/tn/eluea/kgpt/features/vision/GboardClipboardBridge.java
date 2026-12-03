/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.features.vision;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.PersistableBundle;

import tn.eluea.kgpt.util.Logger;

/**
 * Copies generated or picked AI images directly to the system clipboard from Gboard's active
 * IME process using standard ClipboardManager (no database hacking or forced pinning).
 */
public final class GboardClipboardBridge {

    private static Uri sPendingPrimaryUri;
    private static Uri sPendingFallbackUri;
    private static String sPendingMimeType;
    private static long sPendingCreatedAtMs;

    private GboardClipboardBridge() {
    }

    public static boolean injectAndPinAiImage(Context context, Uri contentUri) {
        return injectAndPinAiImage(context, contentUri, null, null);
    }

    public static boolean injectAndPinAiImage(
            Context context, Uri primaryUri, Uri fallbackUri, String mimeType) {
        if (context == null || (primaryUri == null && fallbackUri == null)) {
            return false;
        }
        if (!VisionConfig.GBOARD_PACKAGE.equals(context.getPackageName())) {
            Logger.log("GboardClipboardBridge skipped outside Gboard process: " + context.getPackageName());
            return false;
        }

        Uri effectivePrimary = primaryUri != null ? primaryUri : fallbackUri;
        String safeMime = (mimeType != null && mimeType.startsWith("image/")) ? mimeType : "image/png";

        synchronized (GboardClipboardBridge.class) {
            sPendingPrimaryUri = effectivePrimary;
            sPendingFallbackUri = fallbackUri;
            sPendingMimeType = safeMime;
            sPendingCreatedAtMs = System.currentTimeMillis();
        }

        return copyDirectToClipboard(context, effectivePrimary, safeMime);
    }

    public static void flushPendingInjectionIfAny(Context context) {
        if (context == null || !VisionConfig.GBOARD_PACKAGE.equals(context.getPackageName())) {
            return;
        }
        Uri primary;
        String mime;
        long created;
        synchronized (GboardClipboardBridge.class) {
            primary = sPendingPrimaryUri;
            mime = sPendingMimeType;
            created = sPendingCreatedAtMs;
            if (primary == null || (System.currentTimeMillis() - created) > 120_000L) {
                sPendingPrimaryUri = null;
                sPendingFallbackUri = null;
                return;
            }
            sPendingPrimaryUri = null;
            sPendingFallbackUri = null;
        }
        copyDirectToClipboard(context, primary, mime);
    }

    private static boolean copyDirectToClipboard(Context context, Uri contentUri, String mimeType) {
        try {
            ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) {
                Logger.log("GboardClipboardBridge: ClipboardManager unavailable");
                return false;
            }

            ClipData clip = ClipData.newUri(context.getContentResolver(), "KGPT AI Image", contentUri);
            if (clip.getDescription() != null && !clip.getDescription().hasMimeType("image/*")) {
                clip = new ClipData("KGPT AI Image", new String[]{mimeType}, new ClipData.Item(contentUri));
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && clip.getDescription() != null) {
                PersistableBundle extras = new PersistableBundle();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false);
                }
                clip.getDescription().setExtras(extras);
            }
            cm.setPrimaryClip(clip);

            synchronized (GboardClipboardBridge.class) {
                sPendingPrimaryUri = null;
                sPendingFallbackUri = null;
            }
            return true;
        } catch (Throwable t) {
            Logger.log("GboardClipboardBridge direct copy failed: " + t.getMessage());
            return false;
        }
    }
}
