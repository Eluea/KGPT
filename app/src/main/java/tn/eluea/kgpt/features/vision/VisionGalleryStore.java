/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.features.vision;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Local storage for AI-generated images (when "Save Generated Images Locally" is ON)
 * plus a bounded temporary clipboard cache (when local gallery saving is OFF) so
 * pinned Gboard FileProvider URIs stay readable.
 */
public final class VisionGalleryStore {

    private static final String DIR_GALLERY = "vision_gallery";
    private static final String DIR_CLIPBOARD_CACHE = "vision_clipboard";
    private static final String INDEX_FILE = "gallery_index.json";
    private static final String TOKENS_FILE = "clip_tokens.json";
    private static final String FILE_PROVIDER_AUTHORITY = "tn.eluea.kgpt.fileprovider";
    public static final String CLIP_PROVIDER_AUTHORITY = "tn.eluea.kgpt.visionclip";
    private static final String PUBLIC_SUBFOLDER = "KGPT/Gboard Vision";
    private static final int MAX_TEMP_CLIPBOARD_FILES = 15;
    private static final int MAX_CLIP_TOKENS = 64;
    private static final SecureRandom TOKEN_RNG = new SecureRandom();

    public static final class AuthorizedClipFile {
        public final File file;
        public final String mimeType;

        public AuthorizedClipFile(File file, String mimeType) {
            this.file = file;
            this.mimeType = mimeType;
        }
    }

    public static final class FinalizedImage {
        public final Uri primaryUri;
        public final Uri fallbackFileProviderUri;
        public final String mimeType;

        public FinalizedImage(Uri primaryUri, Uri fallbackFileProviderUri, String mimeType) {
            this.primaryUri = primaryUri;
            this.fallbackFileProviderUri = fallbackFileProviderUri;
            this.mimeType = mimeType;
        }
    }

    public static final class GalleryItem {
        public final String id;
        public final String fileName;
        public final String contentUri;
        public final String downloadUri;
        public final String mimeType;
        public final String prompt;
        public final String model;
        public final long createdAtMs;

        public GalleryItem(String id, String fileName, String prompt, String model, long createdAtMs) {
            this(id, fileName, "", "", "image/png", prompt, model, createdAtMs);
        }

        public GalleryItem(String id, String fileName, String contentUri, String downloadUri,
                String mimeType, String prompt, String model, long createdAtMs) {
            this.id = id;
            this.fileName = fileName;
            this.contentUri = contentUri != null ? contentUri : "";
            this.downloadUri = downloadUri != null ? downloadUri : "";
            this.mimeType = mimeType != null && !mimeType.isEmpty() ? mimeType : "image/png";
            this.prompt = prompt != null ? prompt : "";
            this.model = model != null ? model : "";
            this.createdAtMs = createdAtMs;
        }
    }

    private VisionGalleryStore() {
    }

    public static File getGalleryDir(Context context) {
        File dir = new File(context.getFilesDir(), DIR_GALLERY);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    public static File getClipboardCacheDir(Context context) {
        File dir = new File(context.getFilesDir(), DIR_CLIPBOARD_CACHE);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    public static File createStagingOutputFile(Context context, String ext) {
        String safeExt = (ext == null || ext.isEmpty()) ? "png" : ext;
        return new File(getClipboardCacheDir(context),
                "vision_" + System.currentTimeMillis() + "_" + UUID.randomUUID().toString().substring(0, 6) + "." + safeExt);
    }

    /**
     * Backwards-compatible wrapper returning a single granted URI.
     */
    public static synchronized Uri finalizeAndGrantToGboard(
            Context context,
            File generatedFile,
            String prompt,
            String model,
            boolean saveToGallery) throws IOException {
        FinalizedImage finalized = finalizeImageAndSaveCopies(
                context, generatedFile, null, prompt, model, saveToGallery);
        return finalized.primaryUri != null ? finalized.primaryUri : finalized.fallbackFileProviderUri;
    }

    /**
     * Detects actual image MIME/extension from the decoded bytes, stores the image in Device Gallery
     * (Pictures/KGPT/Gboard Vision/) and Download/KGPT/Gboard Vision/ plus local app index when
     * {@code saveToGallery} is true, and returns both MediaStore and granted FileProvider URIs.
     */
    public static synchronized FinalizedImage finalizeImageAndSaveCopies(
            Context context,
            File generatedFile,
            String hintedMimeType,
            String prompt,
            String model,
            boolean saveToGallery) throws IOException {
        if (generatedFile == null || !generatedFile.exists() || generatedFile.length() == 0) {
            throw new IOException("Generated image file is empty");
        }

        String detectedMime = detectImageMimeType(generatedFile, hintedMimeType);
        String ext = mimeToExtension(detectedMime);

        File targetFile = generatedFile;
        String currentExt = getExtension(generatedFile.getName(), "");
        if (!ext.equals(currentExt)) {
            File renamed = new File(generatedFile.getParentFile(),
                    stripExtension(generatedFile.getName()) + "." + ext);
            if (generatedFile.renameTo(renamed)) {
                targetFile = renamed;
            }
        }

        Uri downloadCopyUri = null;

        if (saveToGallery) {
            long now = System.currentTimeMillis();
            String id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
            String fileName = "ai_" + now + "_" + id + "." + ext;
            File galleryFile = new File(getGalleryDir(context), fileName);
            if (!targetFile.renameTo(galleryFile)) {
                copyFile(targetFile, galleryFile);
                targetFile.delete();
            }
            targetFile = galleryFile;

            String publicName = "KGPT_Vision_" + now + "." + ext;
            downloadCopyUri = saveToPublicDownloads(context, targetFile, publicName, detectedMime);

            GalleryItem item = new GalleryItem(
                    id,
                    fileName,
                    "",
                    downloadCopyUri != null ? downloadCopyUri.toString() : "",
                    detectedMime,
                    prompt,
                    model,
                    now
            );
            prependIndexEntry(context, item);
        } else {
            trimClipboardCache(context);
        }

        Uri shareUri = mintOrGetClipUri(context, targetFile, detectedMime);
        Uri fallbackUri = getFileProviderUri(context, targetFile);
        Uri primaryUri = shareUri != null ? shareUri : (fallbackUri != null ? fallbackUri : downloadCopyUri);
        return new FinalizedImage(primaryUri, fallbackUri, detectedMime);
    }

    public static Uri getShareableUriForGboard(Context context, File file) {
        Uri clipUri = mintOrGetClipUri(context, file, null);
        if (clipUri != null) {
            try {
                context.grantUriPermission(
                        VisionConfig.GBOARD_PACKAGE,
                        clipUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                );
            } catch (Throwable ignored) {
            }
            return clipUri;
        }
        return getFileProviderUri(context, file);
    }

    private static Uri getFileProviderUri(Context context, File file) {
        Uri uri = FileProvider.getUriForFile(context, FILE_PROVIDER_AUTHORITY, file);
        try {
            context.grantUriPermission(
                    VisionConfig.GBOARD_PACKAGE,
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
            );
        } catch (Throwable ignored) {
        }
        try {
            context.grantUriPermission(
                    "com.android.systemui",
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
            );
        } catch (Throwable ignored) {
        }
        return uri;
    }

    public static Uri mintOrGetClipUri(Context context, File file, String hintedMime) {
        if (context == null || file == null || !file.isFile() || file.length() <= 0) {
            return null;
        }
        String token = mintOrGetClipToken(context.getFilesDir(), file, hintedMime);
        if (token == null) {
            return null;
        }
        return new Uri.Builder()
                .scheme("content")
                .authority(CLIP_PROVIDER_AUTHORITY)
                .appendPath("clip")
                .appendPath(token)
                .appendPath(file.getName())
                .build();
    }

    static String mintOrGetClipToken(File filesDir, File file, String hintedMime) {
        if (filesDir == null || file == null || !file.isFile() || file.length() <= 0) {
            return null;
        }
        try {
            String relPath = resolveRelativeAllowedPath(filesDir, file);
            if (relPath == null) {
                return null;
            }
            String safeMime = detectImageMimeType(file, hintedMime);
            File galleryDir = new File(filesDir, DIR_GALLERY);
            if (!galleryDir.exists()) {
                galleryDir.mkdirs();
            }
            File tokensFile = new File(galleryDir, TOKENS_FILE);
            synchronized (VisionGalleryStore.class) {
                JSONArray entries = readTokensArrayFromFile(tokensFile);
                JSONArray updated = new JSONArray();
                String token = null;
                for (int i = 0; i < entries.length(); i++) {
                    JSONObject obj = entries.optJSONObject(i);
                    if (obj == null) continue;
                    String existingToken = obj.optString("token", "");
                    String existingRel = obj.optString("rel", "");
                    if (!isValidHexToken(existingToken) || existingRel.isEmpty()) continue;
                    if (relPath.equals(existingRel)) {
                        token = existingToken;
                        obj.put("mime", safeMime);
                    }
                    updated.put(obj);
                }
                if (token == null) {
                    token = generateHexToken();
                    JSONObject created = new JSONObject();
                    created.put("token", token);
                    created.put("rel", relPath);
                    created.put("mime", safeMime);
                    JSONArray prepended = new JSONArray();
                    prepended.put(created);
                    for (int i = 0; i < updated.length() && prepended.length() < MAX_CLIP_TOKENS; i++) {
                        prepended.put(updated.get(i));
                    }
                    writeTokensArrayToFile(tokensFile, prepended);
                } else {
                    writeTokensArrayToFile(tokensFile, updated);
                }
                return token;
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static AuthorizedClipFile resolveAuthorizedClipFile(Context context, Uri uri) {
        if (context == null || uri == null) {
            return null;
        }
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())
                || !CLIP_PROVIDER_AUTHORITY.equals(uri.getAuthority())) {
            return null;
        }
        return resolveAuthorizedClipPath(context.getFilesDir(), uri.getPathSegments());
    }

    static AuthorizedClipFile resolveAuthorizedClipPath(File filesDir, List<String> segments) {
        if (filesDir == null || segments == null || segments.size() != 3 || !"clip".equals(segments.get(0))) {
            return null;
        }
        String requestedToken = segments.get(1);
        String requestedName = segments.get(2);
        if (!isValidHexToken(requestedToken) || requestedName == null || requestedName.isEmpty()
                || requestedName.contains("/") || requestedName.contains("\\") || requestedName.contains("..")) {
            return null;
        }

        try {
            byte[] reqBytes = requestedToken.getBytes(StandardCharsets.UTF_8);
            String matchedRel = null;
            String matchedMime = null;
            synchronized (VisionGalleryStore.class) {
                File tokensFile = new File(new File(filesDir, DIR_GALLERY), TOKENS_FILE);
                JSONArray entries = readTokensArrayFromFile(tokensFile);
                for (int i = 0; i < entries.length(); i++) {
                    JSONObject obj = entries.optJSONObject(i);
                    if (obj == null) continue;
                    String t = obj.optString("token", "");
                    if (!isValidHexToken(t)) continue;
                    if (MessageDigest.isEqual(reqBytes, t.getBytes(StandardCharsets.UTF_8))) {
                        matchedRel = obj.optString("rel", "");
                        matchedMime = obj.optString("mime", "");
                        break;
                    }
                }
            }
            if (matchedRel == null || matchedRel.isEmpty() || matchedRel.contains("..")) {
                return null;
            }
            if (!matchedRel.startsWith(DIR_GALLERY + "/") && !matchedRel.startsWith(DIR_CLIPBOARD_CACHE + "/")) {
                return null;
            }
            File target = new File(filesDir, matchedRel);
            if (!target.isFile() || target.length() <= 0 || !target.getName().equals(requestedName)) {
                return null;
            }
            if (!isInsideAllowedClipDirs(filesDir, target)) {
                return null;
            }
            String safeMime = detectImageMimeType(target, matchedMime);
            return new AuthorizedClipFile(target, safeMime);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String resolveRelativeAllowedPath(Context context, File file) throws IOException {
        return resolveRelativeAllowedPath(context.getFilesDir(), file);
    }

    static String resolveRelativeAllowedPath(File filesDir, File file) throws IOException {
        String fileCanon = file.getCanonicalPath();
        String galleryCanon = new File(filesDir, DIR_GALLERY).getCanonicalPath();
        String clipCanon = new File(filesDir, DIR_CLIPBOARD_CACHE).getCanonicalPath();
        if (fileCanon.startsWith(galleryCanon + File.separator)) {
            return DIR_GALLERY + "/" + file.getName();
        }
        if (fileCanon.startsWith(clipCanon + File.separator)) {
            return DIR_CLIPBOARD_CACHE + "/" + file.getName();
        }
        return null;
    }

    private static boolean isInsideAllowedClipDirs(File filesDir, File file) throws IOException {
        return resolveRelativeAllowedPath(filesDir, file) != null;
    }

    private static JSONArray readTokensArrayFromFile(File f) {
        try {
            if (!f.exists() || f.length() <= 0) {
                return new JSONArray();
            }
            return new JSONArray(readText(f));
        } catch (Throwable ignored) {
            return new JSONArray();
        }
    }

    private static void writeTokensArrayToFile(File f, JSONArray entries) {
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(entries.toString().getBytes(StandardCharsets.UTF_8));
            fos.flush();
        } catch (Throwable ignored) {
        }
    }

    private static String generateHexToken() {
        byte[] bytes = new byte[16];
        TOKEN_RNG.nextBytes(bytes);
        StringBuilder sb = new StringBuilder(32);
        for (byte b : bytes) {
            sb.append(String.format(Locale.US, "%02x", b & 0xFF));
        }
        return sb.toString();
    }

    private static boolean isValidHexToken(String token) {
        if (token == null || token.length() != 32) return false;
        for (int i = 0; i < 32; i++) {
            char c = token.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!hex) return false;
        }
        return true;
    }

    private static void revokeTokenForFileName(Context context, String fileName) {
        if (context == null) return;
        revokeTokenForFileName(context.getFilesDir(), fileName);
    }

    static void revokeTokenForFileName(File filesDir, String fileName) {
        if (filesDir == null || fileName == null || fileName.isEmpty()) return;
        File tokensFile = new File(new File(filesDir, DIR_GALLERY), TOKENS_FILE);
        synchronized (VisionGalleryStore.class) {
            JSONArray entries = readTokensArrayFromFile(tokensFile);
            JSONArray remaining = new JSONArray();
            String targetGalleryRel = DIR_GALLERY + "/" + fileName;
            boolean changed = false;
            for (int i = 0; i < entries.length(); i++) {
                JSONObject obj = entries.optJSONObject(i);
                if (obj == null) continue;
                if (targetGalleryRel.equals(obj.optString("rel", ""))) {
                    changed = true;
                    continue;
                }
                remaining.put(obj);
            }
            if (changed) {
                writeTokensArrayToFile(tokensFile, remaining);
            }
        }
    }

    public static Uri getShareableUriForGboard(Context context, GalleryItem item) {
        File file = new File(getGalleryDir(context), item.fileName);
        if (file.exists() && file.length() > 0) {
            return getShareableUriForGboard(context, file);
        }
        if (item.contentUri != null && !item.contentUri.isEmpty()) {
            return Uri.parse(item.contentUri);
        }
        return null;
    }

    public static File getItemFile(Context context, GalleryItem item) {
        return new File(getGalleryDir(context), item.fileName);
    }

    public static synchronized List<GalleryItem> listItems(Context context) {
        List<GalleryItem> result = new ArrayList<>();
        File indexFile = new File(getGalleryDir(context), INDEX_FILE);
        if (!indexFile.exists()) {
            return result;
        }
        try {
            String raw = readText(indexFile);
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj == null) continue;
                String fileName = obj.optString("fileName", "");
                if (fileName.isEmpty()) continue;
                File img = new File(getGalleryDir(context), fileName);
                if (!img.exists() || img.length() == 0) continue;
                result.add(new GalleryItem(
                        obj.optString("id", fileName),
                        fileName,
                        obj.optString("contentUri", ""),
                        obj.optString("downloadUri", ""),
                        obj.optString("mimeType", "image/png"),
                        obj.optString("prompt", ""),
                        obj.optString("model", ""),
                        obj.optLong("createdAtMs", img.lastModified())
                ));
            }
        } catch (Throwable ignored) {
        }
        return result;
    }

    public static int getItemCount(Context context) {
        return listItems(context).size();
    }

    public static synchronized boolean deleteItem(Context context, String id) {
        List<GalleryItem> items = listItems(context);
        boolean removed = false;
        List<GalleryItem> remaining = new ArrayList<>();
        for (GalleryItem item : items) {
            if (item.id.equals(id)) {
                File f = new File(getGalleryDir(context), item.fileName);
                if (f.exists()) {
                    f.delete();
                }
                deleteMediaStoreUriQuietly(context, item.contentUri);
                deleteMediaStoreUriQuietly(context, item.downloadUri);
                revokeTokenForFileName(context, item.fileName);
                removed = true;
            } else {
                remaining.add(item);
            }
        }
        if (removed) {
            writeIndex(context, remaining);
        }
        return removed;
    }

    public static synchronized void clearAll(Context context) {
        if (context == null) return;
        List<GalleryItem> items = listItems(context);
        for (GalleryItem item : items) {
            deleteMediaStoreUriQuietly(context, item.contentUri);
            deleteMediaStoreUriQuietly(context, item.downloadUri);
        }
        File dir = getGalleryDir(context);
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                // Preserve TOKENS_FILE so active DIR_CLIPBOARD_CACHE tokens remain valid;
                // only prune gallery-scoped entries below.
                if (TOKENS_FILE.equals(f.getName())) {
                    continue;
                }
                f.delete();
            }
        }
        File tokensFile = new File(dir, TOKENS_FILE);
        if (tokensFile.exists()) {
            JSONArray entries = readTokensArrayFromFile(tokensFile);
            JSONArray remaining = new JSONArray();
            boolean changed = false;
            String galleryPrefix = DIR_GALLERY + "/";
            for (int i = 0; i < entries.length(); i++) {
                JSONObject obj = entries.optJSONObject(i);
                if (obj == null) continue;
                if (obj.optString("rel", "").startsWith(galleryPrefix)) {
                    changed = true;
                    continue;
                }
                remaining.put(obj);
            }
            if (changed) {
                writeTokensArrayToFile(tokensFile, remaining);
            }
        }
    }

    private static void prependIndexEntry(Context context, GalleryItem newItem) {
        List<GalleryItem> current = listItems(context);
        current.add(0, newItem);
        writeIndex(context, current);
    }

    private static void writeIndex(Context context, List<GalleryItem> items) {
        try {
            JSONArray arr = new JSONArray();
            for (GalleryItem item : items) {
                JSONObject obj = new JSONObject();
                obj.put("id", item.id);
                obj.put("fileName", item.fileName);
                obj.put("contentUri", item.contentUri);
                obj.put("downloadUri", item.downloadUri);
                obj.put("mimeType", item.mimeType);
                obj.put("prompt", item.prompt);
                obj.put("model", item.model);
                obj.put("createdAtMs", item.createdAtMs);
                arr.put(obj);
            }
            File indexFile = new File(getGalleryDir(context), INDEX_FILE);
            try (FileOutputStream fos = new FileOutputStream(indexFile)) {
                fos.write(arr.toString().getBytes(StandardCharsets.UTF_8));
                fos.flush();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void trimClipboardCache(Context context) {
        File[] files = getClipboardCacheDir(context).listFiles();
        if (files == null || files.length <= MAX_TEMP_CLIPBOARD_FILES) {
            return;
        }
        java.util.Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (int i = MAX_TEMP_CLIPBOARD_FILES; i < files.length; i++) {
            files[i].delete();
        }
    }

    private static String detectImageMimeType(File file, String hintedMime) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            if (opts.outMimeType != null && opts.outMimeType.startsWith("image/")) {
                return normalizeImageMime(opts.outMimeType);
            }
        } catch (Throwable ignored) {
        }
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] header = new byte[12];
            int read = fis.read(header);
            if (read >= 3 && (header[0] & 0xFF) == 0xFF && (header[1] & 0xFF) == 0xD8 && (header[2] & 0xFF) == 0xFF) {
                return "image/jpeg";
            }
            if (read >= 4 && (header[0] & 0xFF) == 0x89 && header[1] == 'P' && header[2] == 'N' && header[3] == 'G') {
                return "image/png";
            }
            if (read >= 12 && header[0] == 'R' && header[1] == 'I' && header[2] == 'F' && header[3] == 'F'
                    && header[8] == 'W' && header[9] == 'E' && header[10] == 'B' && header[11] == 'P') {
                return "image/webp";
            }
        } catch (Throwable ignored) {
        }
        if (hintedMime != null && hintedMime.startsWith("image/")) {
            return normalizeImageMime(hintedMime);
        }
        return "image/png";
    }

    private static String normalizeImageMime(String mime) {
        String m = mime.trim().toLowerCase();
        if ("image/jpg".equals(m)) return "image/jpeg";
        return m;
    }

    private static String mimeToExtension(String mime) {
        if ("image/jpeg".equals(mime)) return "jpg";
        if ("image/webp".equals(mime)) return "webp";
        return "png";
    }

    private static String stripExtension(String name) {
        int dot = name != null ? name.lastIndexOf('.') : -1;
        return dot > 0 ? name.substring(0, dot) : (name != null ? name : "image");
    }

    private static Uri saveToPublicDownloads(
            Context context, File srcFile, String displayName, String mimeType) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentResolver cr = context.getContentResolver();
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, displayName);
                cv.put(MediaStore.Downloads.MIME_TYPE, mimeType);
                cv.put(MediaStore.Downloads.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/" + PUBLIC_SUBFOLDER);
                cv.put(MediaStore.Downloads.IS_PENDING, 1);

                Uri itemUri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (itemUri != null) {
                    try (java.io.OutputStream os = cr.openOutputStream(itemUri);
                         FileInputStream fis = new FileInputStream(srcFile)) {
                        if (os == null) throw new IOException("Null Downloads output stream");
                        pipeStream(fis, os);
                    }
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.Downloads.IS_PENDING, 0);
                    cr.update(itemUri, done, null, null);
                    return itemUri;
                }
            } else {
                File dir = new File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        PUBLIC_SUBFOLDER);
                if (!dir.exists()) dir.mkdirs();
                File dst = new File(dir, displayName);
                copyFile(srcFile, dst);
                MediaScannerConnection.scanFile(context, new String[]{dst.getAbsolutePath()},
                        new String[]{mimeType}, null);
                return Uri.fromFile(dst);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void pipeStream(FileInputStream fis, java.io.OutputStream os) throws IOException {
        byte[] buf = new byte[16384];
        int len;
        while ((len = fis.read(buf)) != -1) {
            os.write(buf, 0, len);
        }
        os.flush();
    }

    private static void deleteMediaStoreUriQuietly(Context context, String uriStr) {
        if (uriStr == null || uriStr.isEmpty()) return;
        try {
            Uri uri = Uri.parse(uriStr);
            if ("content".equals(uri.getScheme())) {
                context.getContentResolver().delete(uri, null, null);
            } else if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
                File f = new File(uri.getPath());
                if (f.exists()) f.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    private static String getExtension(String name, String fallback) {
        int dot = name != null ? name.lastIndexOf('.') : -1;
        if (dot > 0 && dot < name.length() - 1) {
            String ext = name.substring(dot + 1).toLowerCase();
            if ("png".equals(ext) || "jpg".equals(ext) || "jpeg".equals(ext) || "webp".equals(ext)) {
                return ext;
            }
        }
        return fallback;
    }

    private static void copyFile(File src, File dst) throws IOException {
        try (FileInputStream fis = new FileInputStream(src);
             FileOutputStream fos = new FileOutputStream(dst)) {
            byte[] buf = new byte[16384];
            int len;
            while ((len = fis.read(buf)) != -1) {
                fos.write(buf, 0, len);
            }
            fos.flush();
        }
    }

    private static String readText(File file) throws IOException {
        try (FileInputStream fis = new FileInputStream(file);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int len;
            while ((len = fis.read(buf)) != -1) {
                bos.write(buf, 0, len);
            }
            return bos.toString(StandardCharsets.UTF_8.name());
        }
    }
}
