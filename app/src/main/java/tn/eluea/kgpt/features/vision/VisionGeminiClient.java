/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.features.vision;

import android.util.Base64;
import android.util.JsonReader;
import android.util.JsonToken;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Gemini Files API (zero-Base64 WebP binary upload) + Interactions API REST client
 * for both Text Vision Analysis and Nano Banana Image Generation/Editing.
 */
public final class VisionGeminiClient {

    private static final String DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com";
    private static final String API_REVISION = "2026-05-20";
    private static final long UPLOAD_CACHE_TTL_MS = 30L * 60L * 1000L;

    private static final Map<String, CachedFile> sUploadedFileCache =
            new LinkedHashMap<String, CachedFile>(8, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Entry<String, CachedFile> eldest) {
                    return size() > 6;
                }
            };

    private static final class CachedFile {
        final String uri;
        final long cachedAtMs;

        CachedFile(String uri, long cachedAtMs) {
            this.uri = uri;
            this.cachedAtMs = cachedAtMs;
        }
    }

    public static final class VisionResult {
        public final VisionIntentClassifier.OutputIntent intent;
        public final String textResult;
        public final File generatedImageFile;
        public final String imageMimeType;
        public final String usedModel;
        public final String effectiveResolution;

        public VisionResult(VisionIntentClassifier.OutputIntent intent,
                String textResult,
                File generatedImageFile,
                String usedModel,
                String effectiveResolution) {
            this(intent, textResult, generatedImageFile, null, usedModel, effectiveResolution);
        }

        public VisionResult(VisionIntentClassifier.OutputIntent intent,
                String textResult,
                File generatedImageFile,
                String imageMimeType,
                String usedModel,
                String effectiveResolution) {
            this.intent = intent;
            this.textResult = textResult;
            this.generatedImageFile = generatedImageFile;
            this.imageMimeType = imageMimeType;
            this.usedModel = usedModel;
            this.effectiveResolution = effectiveResolution;
        }
    }

    public VisionGeminiClient() {
    }

    public VisionIntentClassifier.OutputIntent classifyWithFlashLite(
            String apiKey, String baseUrl, String prompt) {
        if (prompt == null || prompt.trim().isEmpty()) {
            return VisionIntentClassifier.OutputIntent.TEXT;
        }
        try {
            String host = normalizeBaseUrl(baseUrl);
            JSONObject body = new JSONObject();
            body.put("model", VisionConfig.DEFAULT_TEXT_FAST_MODEL);
            body.put("input",
                    "Classify the user request intent into ONLY one word: IMAGE or TEXT.\n"
                            + "- Output IMAGE ONLY if the user clearly wants to generate, create, draw, design, render, "
                            + "stickerize, change background/style of, or edit a visual picture/photo.\n"
                            + "- Output TEXT for all questions, explanations, summaries, OCR, code help, translations, or replies.\n\n"
                            + "User request: " + prompt);
            JSONObject genConfig = new JSONObject();
            genConfig.put("thinking_level", "minimal");
            body.put("generation_config", genConfig);

            HttpResponse resp = postJson(host + "/v1beta/interactions", apiKey, body.toString(), true, 7000);
            if (resp.code >= 200 && resp.code < 300) {
                ParsedInteraction parsed = parseTextOnlyResponse(resp.body);
                if (parsed.text != null && parsed.text.toUpperCase().contains("IMAGE")) {
                    return VisionIntentClassifier.OutputIntent.IMAGE;
                }
            }
        } catch (Throwable ignored) {
        }
        return VisionIntentClassifier.OutputIntent.TEXT;
    }

    static String buildUploadCacheKey(String apiKey, String baseUrl, String sha256Hex) {
        if (sha256Hex == null || sha256Hex.isEmpty()) {
            return null;
        }
        String keyHash;
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest((apiKey != null ? apiKey : "").getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(16);
            for (int i = 0; i < Math.min(8, digest.length); i++) {
                sb.append(String.format(java.util.Locale.ROOT, "%02x", digest[i]));
            }
            keyHash = sb.toString();
        } catch (Throwable ignored) {
            keyHash = String.valueOf((apiKey != null ? apiKey : "").hashCode());
        }
        return baseUrl + "|" + keyHash + "|" + sha256Hex;
    }

    public String uploadWebpBinary(String apiKey, String baseUrl, File webpFile, String sha256Hex)
            throws IOException {
        String host = normalizeBaseUrl(baseUrl);
        String cacheKey = buildUploadCacheKey(apiKey, host, sha256Hex);
        if (cacheKey != null) {
            synchronized (sUploadedFileCache) {
                CachedFile hit = sUploadedFileCache.get(cacheKey);
                if (hit != null && (System.currentTimeMillis() - hit.cachedAtMs) < UPLOAD_CACHE_TTL_MS) {
                    return hit.uri;
                }
            }
        }

        long numBytes = webpFile.length();
        JSONObject startMeta = new JSONObject();
        try {
            JSONObject fileObj = new JSONObject();
            fileObj.put("display_name", webpFile.getName());
            startMeta.put("file", fileObj);
        } catch (Exception e) {
            throw new IOException(e);
        }

        HttpURLConnection startConn = (HttpURLConnection)
                new URL(host + "/upload/v1beta/files").openConnection();
        startConn.setConnectTimeout(15000);
        startConn.setReadTimeout(20000);
        startConn.setRequestMethod("POST");
        startConn.setDoOutput(true);
        startConn.setRequestProperty("x-goog-api-key", apiKey);
        startConn.setRequestProperty("X-Goog-Upload-Protocol", "resumable");
        startConn.setRequestProperty("X-Goog-Upload-Command", "start");
        startConn.setRequestProperty("X-Goog-Upload-Header-Content-Length", String.valueOf(numBytes));
        startConn.setRequestProperty("X-Goog-Upload-Header-Content-Type", "image/webp");
        startConn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");

        byte[] metaBytes = startMeta.toString().getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = startConn.getOutputStream()) {
            os.write(metaBytes);
            os.flush();
        }

        int startCode = startConn.getResponseCode();
        if (startCode < 200 || startCode >= 300) {
            String err = readAll(startConn.getErrorStream());
            startConn.disconnect();
            throw new IOException("Files API upload start failed (" + startCode + "): " + err);
        }

        String uploadUrl = findHeaderIgnoreCase(startConn, "X-Goog-Upload-URL");
        startConn.disconnect();
        if (uploadUrl == null || uploadUrl.isEmpty()) {
            throw new IOException("Files API did not return X-Goog-Upload-URL");
        }

        HttpURLConnection uploadConn = (HttpURLConnection) new URL(uploadUrl).openConnection();
        uploadConn.setConnectTimeout(15000);
        uploadConn.setReadTimeout(45000);
        uploadConn.setRequestMethod("POST");
        uploadConn.setDoOutput(true);
        uploadConn.setFixedLengthStreamingMode(numBytes);
        uploadConn.setRequestProperty("X-Goog-Upload-Offset", "0");
        uploadConn.setRequestProperty("X-Goog-Upload-Command", "upload, finalize");
        uploadConn.setRequestProperty("Content-Type", "image/webp");

        try (FileInputStream fis = new FileInputStream(webpFile);
             OutputStream os = uploadConn.getOutputStream()) {
            byte[] buf = new byte[16384];
            int len;
            while ((len = fis.read(buf)) != -1) {
                os.write(buf, 0, len);
            }
            os.flush();
        }

        int uploadCode = uploadConn.getResponseCode();
        String uploadBody = readAll(uploadCode >= 200 && uploadCode < 300
                ? uploadConn.getInputStream() : uploadConn.getErrorStream());
        uploadConn.disconnect();

        if (uploadCode < 200 || uploadCode >= 300) {
            throw new IOException("Files API binary upload failed (" + uploadCode + "): " + uploadBody);
        }

        try {
            JSONObject json = new JSONObject(uploadBody);
            JSONObject fileJson = json.optJSONObject("file");
            String fileUri = fileJson != null ? fileJson.optString("uri", "") : json.optString("uri", "");
            if (fileUri.isEmpty()) {
                throw new IOException("Files API missing file.uri in response");
            }
            if (cacheKey != null) {
                synchronized (sUploadedFileCache) {
                    sUploadedFileCache.put(cacheKey, new CachedFile(fileUri, System.currentTimeMillis()));
                }
            }
            return fileUri;
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Invalid Files API JSON: " + e.getMessage(), e);
        }
    }

    public VisionResult executeTextVision(
            String apiKey,
            String baseUrl,
            String fileUri,
            String prompt,
            String configuredResolution,
            boolean isCropMode,
            String configuredThinking,
            String explicitTextOverride,
            String configuredGeminiSubModel) throws IOException {
        String effectiveRes = VisionConfig.resolveEffectiveResolution(configuredResolution, prompt, isCropMode);
        String effectiveThink = VisionConfig.resolveEffectiveThinkingLevel(configuredThinking, effectiveRes, prompt);
        String host = normalizeBaseUrl(baseUrl);

        String finalPrompt = (prompt == null || prompt.trim().isEmpty())
                ? "Briefly explain what is shown on this screen in the user's primary UI language cleanly."
                : "Answer concisely and clearly for direct insertion into an app text box (no markdown boilerplate unless asked).\nUser request: "
                        + prompt.trim();

        List<String> candidates = buildTextCandidateModels(
                explicitTextOverride, configuredGeminiSubModel, effectiveRes);

        IOException lastError = null;
        for (String model : candidates) {
            try {
                JSONObject req = new JSONObject();
                req.put("model", model);
                JSONArray input = new JSONArray();
                input.put(new JSONObject().put("type", "text").put("text", finalPrompt));
                input.put(new JSONObject()
                        .put("type", "image")
                        .put("uri", fileUri)
                        .put("mime_type", "image/webp")
                        .put("resolution", effectiveRes));
                req.put("input", input);
                req.put("generation_config", new JSONObject().put("thinking_level", effectiveThink));

                HttpResponse resp = postJson(host + "/v1beta/interactions", apiKey, req.toString(), true, 45000);
                if (resp.code >= 200 && resp.code < 300) {
                    ParsedInteraction parsed = parseTextOnlyResponse(resp.body);
                    if (parsed.text != null && !parsed.text.trim().isEmpty()) {
                        return new VisionResult(
                                VisionIntentClassifier.OutputIntent.TEXT,
                                parsed.text.trim(),
                                null,
                                model,
                                effectiveRes
                        );
                    }
                    lastError = new IOException("Empty response from model " + model);
                    continue;
                }

                // Fallback to generateContent if model or endpoint rejects Interactions format
                if (resp.code >= 400 && resp.code < 500 && resp.code != 401 && resp.code != 403) {
                    String gcText = tryGenerateContentTextFallback(host, apiKey, model, fileUri, finalPrompt);
                    if (gcText != null && !gcText.trim().isEmpty()) {
                        return new VisionResult(
                                VisionIntentClassifier.OutputIntent.TEXT,
                                gcText.trim(),
                                null,
                                model,
                                effectiveRes
                        );
                    }
                }
                lastError = new IOException("Gemini API HTTP " + resp.code + " (" + model + "): " + extractErrorMsg(resp.body));
                if (resp.code == 401 || resp.code == 403) {
                    throw lastError;
                }
            } catch (IOException e) {
                lastError = e;
            } catch (Exception e) {
                lastError = new IOException(e.getMessage(), e);
            }
        }
        throw lastError != null ? lastError : new IOException("Vision analysis failed");
    }

    public VisionResult executeImageGeneration(
            String apiKey,
            String baseUrl,
            String fileUri,
            String prompt,
            String configuredResolution,
            boolean isCropMode,
            String explicitImageOverride,
            File outputImageFile) throws IOException {
        String effectiveRes = VisionConfig.resolveEffectiveResolution(configuredResolution, prompt, isCropMode);
        String host = normalizeBaseUrl(baseUrl);
        String cleanPrompt = prompt != null ? prompt.trim() : "";
        boolean attachScreenshot = fileUri != null && !fileUri.isEmpty()
                && VisionIntentClassifier.needsScreenshotReference(cleanPrompt);
        String aspectRatio = VisionIntentClassifier.resolveAspectRatio(cleanPrompt);
        String engineeredPrompt = buildImageGenerationPrompt(cleanPrompt, attachScreenshot, aspectRatio);

        List<String> candidates = buildImageCandidateModels(explicitImageOverride);
        IOException lastError = null;

        for (String model : candidates) {
            ImageAttemptOutcome attempt = tryImageModelAttempt(
                    host, apiKey, model, engineeredPrompt,
                    attachScreenshot ? fileUri : null, aspectRatio, effectiveRes, outputImageFile, true);
            if (attempt.result != null) {
                return attempt.result;
            }
            if (attempt.httpCode == 400) {
                ImageAttemptOutcome fallbackAttempt = tryImageModelAttempt(
                        host, apiKey, model, engineeredPrompt,
                        attachScreenshot ? fileUri : null, aspectRatio, effectiveRes, outputImageFile, false);
                if (fallbackAttempt.result != null) {
                    return fallbackAttempt.result;
                }
                attempt = fallbackAttempt;
            }
            lastError = attempt.error;
            if (attempt.httpCode == 401 || attempt.httpCode == 403) {
                throw lastError;
            }
        }
        throw lastError != null ? lastError : new IOException("Image generation failed");
    }

    private static final class ImageAttemptOutcome {
        final VisionResult result;
        final IOException error;
        final int httpCode;

        ImageAttemptOutcome(VisionResult result, IOException error, int httpCode) {
            this.result = result;
            this.error = error;
            this.httpCode = httpCode;
        }
    }

    private ImageAttemptOutcome tryImageModelAttempt(
            String host,
            String apiKey,
            String model,
            String promptText,
            String optionalFileUri,
            String aspectRatio,
            String effectiveRes,
            File outputImageFile,
            boolean includeResponseFormat) {
        HttpURLConnection conn = null;
        try {
            JSONObject req = new JSONObject();
            req.put("model", model);
            JSONArray input = new JSONArray();
            input.put(new JSONObject().put("type", "text").put("text", promptText));
            if (optionalFileUri != null && !optionalFileUri.isEmpty()) {
                input.put(new JSONObject()
                        .put("type", "image")
                        .put("uri", optionalFileUri)
                        .put("mime_type", "image/webp"));
            }
            req.put("input", input);
            // minimal is valid across Nano Banana 2.1, 3.1 Flash Image, and 3.1 Flash Lite Image
            req.put("generation_config", new JSONObject().put("thinking_level", "minimal"));
            if (includeResponseFormat) {
                req.put("response_format", new JSONObject()
                        .put("type", "image")
                        .put("aspect_ratio", aspectRatio));
            }

            conn = openJsonPost(host + "/v1beta/interactions", apiKey, req.toString(), true, 75000);
            int code = conn.getResponseCode();
            if (code >= 200 && code < 300) {
                StreamResult streamRes = parseStreamingInteractionToImageFile(
                        new BufferedInputStream(conn.getInputStream()), outputImageFile);
                if (streamRes.wroteImage) {
                    return new ImageAttemptOutcome(new VisionResult(
                            VisionIntentClassifier.OutputIntent.IMAGE,
                            streamRes.textBuilder.toString().trim(),
                            outputImageFile,
                            streamRes.mimeType,
                            model,
                            effectiveRes
                    ), null, code);
                }
                String fallbackText = streamRes.textBuilder.toString().trim();
                if (!fallbackText.isEmpty()) {
                    return new ImageAttemptOutcome(new VisionResult(
                            VisionIntentClassifier.OutputIntent.TEXT,
                            fallbackText,
                            null,
                            null,
                            model,
                            effectiveRes
                    ), null, code);
                }
                return new ImageAttemptOutcome(null,
                        new IOException("Model " + model + " returned no image"), code);
            }

            String errBody = readAll(conn.getErrorStream());
            return new ImageAttemptOutcome(null,
                    new IOException("Image API HTTP " + code + " (" + model + "): " + extractErrorMsg(errBody)),
                    code);
        } catch (IOException e) {
            return new ImageAttemptOutcome(null, e, 0);
        } catch (Exception e) {
            return new ImageAttemptOutcome(null, new IOException(e.getMessage(), e), 0);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String buildImageGenerationPrompt(
            String cleanPrompt, boolean attachScreenshot, String aspectRatio) {
        if (attachScreenshot) {
            return "Use ONLY the referenced subject or concept from the attached visual reference. "
                    + "Generate a completely new, standalone, full-bleed image filling the entire "
                    + aspectRatio + " canvas. "
                    + "STRICTLY DO NOT reproduce or include any phone UI, chat bubbles, messaging app layout, "
                    + "keyboard, status bar, borders, screenshot frame, or collage. "
                    + "User request: " + cleanPrompt;
        }
        return "Generate a clean, standalone, full-bleed image filling the entire "
                + aspectRatio + " canvas without any phone UI overlays or borders. "
                + "User request: " + cleanPrompt;
    }

    private static List<String> buildTextCandidateModels(
            String overrideModel, String subModel, String effectiveRes) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        if (overrideModel != null && !overrideModel.isEmpty()) {
            set.add(overrideModel);
        }
        if (VisionConfig.RES_LOW.equals(effectiveRes)) {
            set.add(VisionConfig.DEFAULT_TEXT_FAST_MODEL);
            if (isValidGeminiTextSlug(subModel)) set.add(subModel);
            set.add(VisionConfig.DEFAULT_TEXT_BALANCED_MODEL);
        } else if (VisionConfig.RES_HIGH.equals(effectiveRes)) {
            if (isValidGeminiTextSlug(subModel)) set.add(subModel);
            set.add(VisionConfig.DEFAULT_TEXT_FRONTIER_MODEL);
            set.add(VisionConfig.DEFAULT_TEXT_BALANCED_MODEL);
        } else {
            if (isValidGeminiTextSlug(subModel)) set.add(subModel);
            set.add(VisionConfig.DEFAULT_TEXT_BALANCED_MODEL);
            set.add(VisionConfig.DEFAULT_TEXT_FAST_MODEL);
        }
        set.add("gemini-2.5-flash");
        set.add("gemini-2.5-flash-lite");
        return new ArrayList<>(set);
    }

    private static boolean isValidGeminiTextSlug(String slug) {
        if (slug == null || slug.trim().isEmpty()) return false;
        String lower = slug.trim().toLowerCase();
        return !lower.contains("image") && !lower.contains("omni") && !lower.contains("tts") && !lower.contains("veo");
    }

    private static List<String> buildImageCandidateModels(String overrideModel) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        if (overrideModel != null && !overrideModel.isEmpty()) {
            set.add(overrideModel);
        }
        set.add(VisionConfig.DEFAULT_IMAGE_MODEL);
        set.add(VisionConfig.FALLBACK_IMAGE_MODEL);
        set.add("gemini-3-pro-image");
        return new ArrayList<>(set);
    }

    private String tryGenerateContentTextFallback(
            String host, String apiKey, String model, String fileUri, String prompt) {
        try {
            JSONObject partText = new JSONObject().put("text", prompt);
            JSONObject fileData = new JSONObject()
                    .put("mime_type", "image/webp")
                    .put("file_uri", fileUri);
            JSONObject partImg = new JSONObject().put("file_data", fileData);

            JSONArray parts = new JSONArray().put(partText).put(partImg);
            JSONArray contents = new JSONArray().put(new JSONObject().put("parts", parts));
            JSONObject body = new JSONObject().put("contents", contents);

            String url = host + "/v1beta/models/" + model + ":generateContent";
            HttpResponse resp = postJson(url, apiKey, body.toString(), false, 45000);
            if (resp.code >= 200 && resp.code < 300) {
                JSONObject json = new JSONObject(resp.body);
                JSONArray candidates = json.optJSONArray("candidates");
                if (candidates != null && candidates.length() > 0) {
                    JSONObject content = candidates.getJSONObject(0).optJSONObject("content");
                    JSONArray rParts = content != null ? content.optJSONArray("parts") : null;
                    if (rParts != null) {
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < rParts.length(); i++) {
                            String t = rParts.getJSONObject(i).optString("text", "");
                            if (!t.isEmpty()) {
                                if (sb.length() > 0) sb.append('\n');
                                sb.append(t);
                            }
                        }
                        return sb.toString();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static final class ParsedInteraction {
        String text = "";
    }

    private static ParsedInteraction parseTextOnlyResponse(String jsonStr) {
        ParsedInteraction out = new ParsedInteraction();
        if (jsonStr == null || jsonStr.isEmpty()) return out;
        try {
            JSONObject root = new JSONObject(jsonStr);
            StringBuilder sb = new StringBuilder();
            // New schema: steps[].content[]
            JSONArray steps = root.optJSONArray("steps");
            if (steps != null) {
                for (int i = 0; i < steps.length(); i++) {
                    JSONObject step = steps.optJSONObject(i);
                    if (step == null) continue;
                    String sType = step.optString("type", "");
                    if (!"model_output".equals(sType) && !"model".equals(sType) && !sType.isEmpty()) {
                        continue;
                    }
                    collectTextFromArray(step.optJSONArray("content"), sb);
                }
            }
            // Legacy schema fallback: outputs[]
            if (sb.length() == 0) {
                collectTextFromArray(root.optJSONArray("outputs"), sb);
            }
            // Classic generateContent fallback shape if returned
            if (sb.length() == 0) {
                JSONArray candidates = root.optJSONArray("candidates");
                if (candidates != null && candidates.length() > 0) {
                    JSONObject content = candidates.getJSONObject(0).optJSONObject("content");
                    JSONArray parts = content != null ? content.optJSONArray("parts") : null;
                    if (parts != null) {
                        for (int i = 0; i < parts.length(); i++) {
                            String t = parts.getJSONObject(i).optString("text", "");
                            if (!t.isEmpty()) {
                                if (sb.length() > 0) sb.append('\n');
                                sb.append(t);
                            }
                        }
                    }
                }
            }
            out.text = sb.toString();
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static void collectTextFromArray(JSONArray arr, StringBuilder sb) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.optJSONObject(i);
            if (item == null) continue;
            String type = item.optString("type", "");
            if ("text".equals(type) || (type.isEmpty() && item.has("text"))) {
                String t = item.optString("text", "");
                if (!t.isEmpty()) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(t);
                }
            } else if (item.has("content")) {
                collectTextFromArray(item.optJSONArray("content"), sb);
            }
        }
    }

    private static final class StreamResult {
        boolean wroteImage = false;
        String mimeType = null;
        final StringBuilder textBuilder = new StringBuilder();
    }

    private static StreamResult parseStreamingInteractionToImageFile(
            InputStream in, File outputImageFile) throws IOException {
        StreamResult result = new StreamResult();
        try (JsonReader reader = new JsonReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            reader.beginObject();
            while (reader.hasNext()) {
                String name = reader.nextName();
                if ("steps".equals(name) && reader.peek() == JsonToken.BEGIN_ARRAY) {
                    reader.beginArray();
                    while (reader.hasNext()) {
                        readStepObject(reader, outputImageFile, result);
                    }
                    reader.endArray();
                } else if ("outputs".equals(name) && reader.peek() == JsonToken.BEGIN_ARRAY) {
                    readContentArray(reader, outputImageFile, result);
                } else {
                    reader.skipValue();
                }
            }
            reader.endObject();
        }
        return result;
    }

    private static void readStepObject(JsonReader reader, File outFile, StreamResult result) throws IOException {
        reader.beginObject();
        String stepType = "";
        while (reader.hasNext()) {
            String key = reader.nextName();
            if ("type".equals(key) && reader.peek() == JsonToken.STRING) {
                stepType = reader.nextString();
            } else if ("content".equals(key) && reader.peek() == JsonToken.BEGIN_ARRAY) {
                if (stepType.isEmpty() || "model_output".equals(stepType) || "model".equals(stepType)) {
                    readContentArray(reader, outFile, result);
                } else {
                    reader.skipValue();
                }
            } else {
                reader.skipValue();
            }
        }
        reader.endObject();
    }

    private static void readContentArray(JsonReader reader, File outFile, StreamResult result) throws IOException {
        reader.beginArray();
        while (reader.hasNext()) {
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                reader.skipValue();
                continue;
            }
            reader.beginObject();
            String contentType = "";
            String textVal = null;
            String mimeType = null;
            boolean skipFurtherImages = result.wroteImage;
            while (reader.hasNext()) {
                String key = reader.nextName();
                if ("type".equals(key) && reader.peek() == JsonToken.STRING) {
                    contentType = reader.nextString();
                } else if ("mime_type".equals(key) && reader.peek() == JsonToken.STRING) {
                    mimeType = reader.nextString();
                } else if ("text".equals(key) && reader.peek() == JsonToken.STRING) {
                    textVal = reader.nextString();
                } else if ("data".equals(key) && reader.peek() == JsonToken.STRING
                        && ("image".equals(contentType) || contentType.isEmpty())
                        && !skipFurtherImages) {
                    String b64 = reader.nextString();
                    if (decodeBase64ChunkedToFile(b64, outFile)) {
                        result.wroteImage = true;
                        if (mimeType != null && !mimeType.isEmpty()) {
                            result.mimeType = mimeType;
                        }
                        skipFurtherImages = true;
                    }
                } else {
                    reader.skipValue();
                }
            }
            reader.endObject();
            if ("text".equals(contentType) && textVal != null && !textVal.isEmpty()) {
                if (result.textBuilder.length() > 0) result.textBuilder.append('\n');
                result.textBuilder.append(textVal);
            }
        }
        reader.endArray();
    }

    private static boolean decodeBase64ChunkedToFile(String base64, File outFile) throws IOException {
        if (base64 == null || base64.isEmpty()) return false;
        File parent = outFile.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        // Stream base64 characters into a reusable fixed 64KB char buffer skipping whitespace
        // directly from the input String without duplicating multi-MB Strings via .replace().
        final int chunkChars = 65536;
        final char[] buffer = new char[chunkChars];
        int buffered = 0;
        int len = base64.length();
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            for (int i = 0; i < len; i++) {
                char c = base64.charAt(i);
                if (c <= ' ') {
                    continue;
                }
                buffer[buffered++] = c;
                if (buffered == chunkChars) {
                    byte[] decoded = Base64.decode(new String(buffer, 0, buffered), Base64.DEFAULT);
                    fos.write(decoded);
                    buffered = 0;
                }
            }
            if (buffered > 0) {
                byte[] decoded = Base64.decode(new String(buffer, 0, buffered), Base64.DEFAULT);
                fos.write(decoded);
            }
            fos.flush();
        }
        return outFile.exists() && outFile.length() > 0;
    }

    private static final class HttpResponse {
        final int code;
        final String body;

        HttpResponse(int code, String body) {
            this.code = code;
            this.body = body;
        }
    }

    private static HttpResponse postJson(String url, String apiKey, String jsonBody,
            boolean includeRevision, int readTimeoutMs) throws IOException {
        HttpURLConnection conn = null;
        try {
            conn = openJsonPost(url, apiKey, jsonBody, includeRevision, readTimeoutMs);
            int code = conn.getResponseCode();
            String body = readAll(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
            return new HttpResponse(code, body);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static HttpURLConnection openJsonPost(String url, String apiKey, String jsonBody,
            boolean includeRevision, int readTimeoutMs) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(readTimeoutMs);
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("x-goog-api-key", apiKey);
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        if (includeRevision) {
            conn.setRequestProperty("Api-Revision", API_REVISION);
        }
        byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(bytes);
            os.flush();
        }
        return conn;
    }

    private static String normalizeBaseUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.trim().isEmpty()) {
            return DEFAULT_BASE_URL;
        }
        String u = baseUrl.trim();
        while (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        // Strip legacy /v1beta suffix if configured in older settings
        if (u.endsWith("/v1beta")) {
            u = u.substring(0, u.length() - "/v1beta".length());
        } else if (u.endsWith("/v1")) {
            u = u.substring(0, u.length() - "/v1".length());
        }
        return u;
    }

    private static String findHeaderIgnoreCase(HttpURLConnection conn, String target) {
        Map<String, List<String>> headers = conn.getHeaderFields();
        if (headers == null) return null;
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            String key = entry.getKey();
            if (key != null && key.equalsIgnoreCase(target)
                    && entry.getValue() != null && !entry.getValue().isEmpty()) {
                return entry.getValue().get(0);
            }
        }
        return null;
    }

    private static String readAll(InputStream is) throws IOException {
        if (is == null) return "";
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
            return sb.toString();
        }
    }

    private static String extractErrorMsg(String body) {
        if (body == null || body.isEmpty()) return "Unknown error";
        try {
            JSONObject obj = new JSONObject(body);
            JSONObject err = obj.optJSONObject("error");
            if (err != null) {
                String msg = err.optString("message", "");
                if (!msg.isEmpty()) return msg;
            }
        } catch (Throwable ignored) {
        }
        return body.length() > 160 ? body.substring(0, 160) : body;
    }
}
