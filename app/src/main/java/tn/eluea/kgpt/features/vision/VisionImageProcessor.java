/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.features.vision;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;

/**
 * Crops Status Bar / IME bounds when requested, scales proportionally to maxEdgePx,
 * and compresses exclusively to WebP so Gemini Vision never uses fragile view-text scraping.
 */
public final class VisionImageProcessor {

    public static final class ProcessedImage {
        public final File webpFile;
        public final int width;
        public final int height;
        public final long byteSize;
        public final String sha256Hex;

        public ProcessedImage(File webpFile, int width, int height, long byteSize, String sha256Hex) {
            this.webpFile = webpFile;
            this.width = width;
            this.height = height;
            this.byteSize = byteSize;
            this.sha256Hex = sha256Hex;
        }
    }

    private VisionImageProcessor() {
    }

    /**
     * Pure geometric helper (JVM unit-testable) that computes clamped safe crop rect
     * `[left=0, top, width, height]` given display dimensions and top/bottom insets.
     */
    public static int[] computeSafeCropRect(int fullWidth, int fullHeight, int cropTopPx, int cropBottomPx) {
        if (fullWidth <= 0 || fullHeight <= 0) {
            return new int[]{0, 0, Math.max(1, fullWidth), Math.max(1, fullHeight)};
        }
        int safeTop = Math.max(0, cropTopPx);
        int safeBottom = Math.max(0, cropBottomPx);
        int minKeepHeight = Math.max(64, fullHeight / 5);

        if (safeTop + safeBottom >= fullHeight - minKeepHeight) {
            // Clamp gracefully so bad OEM window insets never yield an empty crop
            if (safeTop > fullHeight / 4) {
                safeTop = Math.min(safeTop, fullHeight / 8);
            }
            if (safeTop + safeBottom >= fullHeight - minKeepHeight) {
                safeBottom = Math.max(0, fullHeight - safeTop - minKeepHeight);
            }
        }
        int cropHeight = Math.max(1, fullHeight - safeTop - safeBottom);
        return new int[]{0, safeTop, fullWidth, cropHeight};
    }

    /**
     * Pure scaling helper (JVM unit-testable) preserving aspect ratio so max(w, h) <= maxEdgePx.
     */
    public static int[] computeScaledDimensions(int width, int height, int maxEdgePx) {
        if (width <= 0 || height <= 0) {
            return new int[]{Math.max(1, width), Math.max(1, height)};
        }
        int maxDim = Math.max(width, height);
        if (maxEdgePx <= 0 || maxDim <= maxEdgePx) {
            return new int[]{width, height};
        }
        double scale = (double) maxEdgePx / (double) maxDim;
        int outW = Math.max(1, (int) Math.round(width * scale));
        int outH = Math.max(1, (int) Math.round(height * scale));
        return new int[]{outW, outH};
    }

    /**
     * Decodes a raw captured PNG/bitmap file, applies crop bounds, scales to {@code maxEdgePx},
     * compresses into a WebP file, and deletes the intermediate raw capture if requested.
     */
    public static ProcessedImage processRawScreenshotToWebp(
            File rawPngFile,
            File outputWebpFile,
            int cropTopPx,
            int cropBottomPx,
            int maxEdgePx,
            int webpQuality) throws IOException {
        if (rawPngFile == null || !rawPngFile.exists() || rawPngFile.length() == 0) {
            throw new IOException("Captured screenshot file is empty or missing");
        }

        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(rawPngFile.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("Unable to decode captured screenshot bounds");
        }

        int[] cropRect = computeSafeCropRect(bounds.outWidth, bounds.outHeight, cropTopPx, cropBottomPx);
        int cropW = cropRect[2];
        int cropH = cropRect[3];
        int[] targetDims = computeScaledDimensions(cropW, cropH, maxEdgePx);

        // Compute power-of-two inSampleSize without going below target resolution
        int sampleSize = 1;
        while ((cropW / (sampleSize * 2)) >= targetDims[0]
                && (cropH / (sampleSize * 2)) >= targetDims[1]) {
            sampleSize *= 2;
        }

        BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
        decodeOpts.inSampleSize = sampleSize;
        decodeOpts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap fullDecoded = BitmapFactory.decodeFile(rawPngFile.getAbsolutePath(), decodeOpts);
        if (fullDecoded == null) {
            throw new IOException("Failed to decode raw screenshot bitmap");
        }

        Bitmap cropped = null;
        Bitmap scaled = null;
        try {
            // Adjust crop coordinates if inSampleSize > 1
            int decodedW = fullDecoded.getWidth();
            int decodedH = fullDecoded.getHeight();
            int topScaled = Math.max(0, Math.min(decodedH - 1, cropRect[1] / sampleSize));
            int heightScaled = Math.max(1, Math.min(decodedH - topScaled,
                    Math.round((float) cropH / sampleSize)));

            if (topScaled > 0 || heightScaled < decodedH) {
                cropped = Bitmap.createBitmap(fullDecoded, 0, topScaled, decodedW, heightScaled);
            } else {
                cropped = fullDecoded;
            }

            int[] finalDims = computeScaledDimensions(cropped.getWidth(), cropped.getHeight(), maxEdgePx);
            if (finalDims[0] != cropped.getWidth() || finalDims[1] != cropped.getHeight()) {
                scaled = Bitmap.createScaledBitmap(cropped, finalDims[0], finalDims[1], true);
            } else {
                scaled = cropped;
            }

            File parent = outputWebpFile.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }

            int clampedQuality = Math.max(VisionConfig.MIN_WEBP_QUALITY,
                    Math.min(VisionConfig.MAX_WEBP_QUALITY, webpQuality));
            Bitmap.CompressFormat format = getWebpLossyFormat();

            try (FileOutputStream fos = new FileOutputStream(outputWebpFile)) {
                if (!scaled.compress(format, clampedQuality, fos)) {
                    throw new IOException("WebP compression returned false");
                }
                fos.flush();
            }

            String sha = computeSha256(outputWebpFile);
            return new ProcessedImage(
                    outputWebpFile,
                    scaled.getWidth(),
                    scaled.getHeight(),
                    outputWebpFile.length(),
                    sha
            );
        } finally {
            if (scaled != null && scaled != cropped && scaled != fullDecoded) {
                scaled.recycle();
            }
            if (cropped != null && cropped != fullDecoded) {
                cropped.recycle();
            }
            fullDecoded.recycle();
        }
    }

    @SuppressWarnings("deprecation")
    private static Bitmap.CompressFormat getWebpLossyFormat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Bitmap.CompressFormat.WEBP_LOSSY;
        }
        return Bitmap.CompressFormat.WEBP;
    }

    public static String computeSha256(File file) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            try (java.io.FileInputStream fis = new java.io.FileInputStream(file)) {
                int read;
                while ((read = fis.read(buf)) != -1) {
                    md.update(buf, 0, read);
                }
            }
            byte[] digest = md.digest();
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }
}
