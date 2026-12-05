/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.llm.client;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.reactivestreams.Publisher;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.stream.Collectors;

import tn.eluea.kgpt.llm.LanguageModel;
import tn.eluea.kgpt.llm.LanguageModelField;
import tn.eluea.kgpt.llm.publisher.ExceptionPublisher;
import tn.eluea.kgpt.llm.publisher.InternetRequestPublisher;

/**
 * Official Google Gemini API Client (Nov 2026):
 * - Supports Gemini 4 (Argon, Carbon, Neon, Hydrogen), Gemini 3.8 Flash, Omni, and Gemma 4
 * - Supports both standard AIza... keys and AQ.... Google AI Studio / Vertex AI Express keys
 * - Properly separates internal thinking parts (thought=true / thoughtSignature) from output text
 * - Auto-migrates retired legacy model IDs (e.g. gemini-2.5-flash -> gemini-3.8-flash)
 */
public class GeminiClient extends LanguageModelClient {

    private static final String DEFAULT_AI_STUDIO_BASE = "https://generativelanguage.googleapis.com/v1beta";
    private static final String VERTEX_EXPRESS_BASE = "https://aiplatform.googleapis.com/v1/publishers/google";

    private static String normalizeGeminiModel(String rawModel) {
        if (rawModel == null || rawModel.trim().isEmpty()) {
            return "gemini-3.8-flash";
        }
        String m = rawModel.trim();
        if (m.startsWith("models/")) {
            m = m.substring("models/".length());
        }
        String lower = m.toLowerCase(Locale.ROOT);
        // Auto-upgrade retired models that return 404 on Google's API
        if ("gemini-2.5-flash".equals(lower)
                || "gemini-2.0-flash".equals(lower)
                || "gemini-2.0-flash-lite".equals(lower)
                || lower.startsWith("gemini-1.5")) {
            return "gemini-3.8-flash";
        }
        return m;
    }

    @Override
    public Publisher<String> submitPrompt(String prompt, String systemMessage) {
        String apiKey = getApiKey();
        if (apiKey == null || apiKey.isEmpty()) {
            return LanguageModelClient.MISSING_API_KEY_PUBLISHER;
        }

        if (systemMessage == null || systemMessage.trim().isEmpty()) {
            systemMessage = getDefaultSystemMessage();
        }

        String baseUrl = getBaseUrl();
        if (baseUrl == null || baseUrl.trim().isEmpty()) {
            baseUrl = DEFAULT_AI_STUDIO_BASE;
        }
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }

        final String resolvedBaseUrl = baseUrl;
        final String resolvedModel = normalizeGeminiModel(getSubModel());
        final String resolvedSystem = systemMessage;

        String url = String.format("%s/models/%s:generateContent", resolvedBaseUrl, resolvedModel);
        try {
            HttpURLConnection con = (HttpURLConnection) URI.create(url).toURL().openConnection();
            con.setRequestMethod("POST");
            con.setRequestProperty("Content-Type", "application/json");
            con.setRequestProperty("x-goog-api-key", apiKey);

            JSONObject rootJson = buildRequestPayload(prompt, resolvedSystem);
            final String payloadStr = rootJson.toString();

            InternetRequestPublisher publisher = new InternetRequestPublisher(
                    (s, reader) -> {
                        String response = reader.lines().collect(Collectors.joining("\n"));
                        String extracted = extractTextFromGeminiJson(response);
                        s.onNext(extracted);
                    },
                    (s, reader) -> {
                        String response = reader.lines().collect(Collectors.joining("\n"));
                        // Automatic fallback for AQ. keys bound exclusively to Vertex AI Express Mode
                        if (apiKey.startsWith("AQ.")
                                && DEFAULT_AI_STUDIO_BASE.equalsIgnoreCase(resolvedBaseUrl)
                                && (response.contains("SERVICE_DISABLED") || response.contains("API_KEY_SERVICE_BLOCKED"))) {
                            String vertexReply = tryVertexExpressFallback(resolvedModel, apiKey, payloadStr);
                            if (vertexReply != null) {
                                s.onNext(vertexReply);
                                return;
                            }
                        }
                        throw parseGeminiError(response, resolvedModel);
                    });

            InputStream inputStream = sendRequest(con, payloadStr, publisher);
            publisher.setInputStream(inputStream);
            return publisher;
        } catch (Throwable t) {
            return new ExceptionPublisher(t);
        }
    }

    private JSONObject buildRequestPayload(String prompt, String systemMessage) throws JSONException {
        JSONObject rootJson = new JSONObject();

        // Native systemInstruction supported across Gemini 3.x / Gemini 4
        if (systemMessage != null && !systemMessage.trim().isEmpty()) {
            JSONObject sysInst = new JSONObject();
            sysInst.put("parts", new JSONArray().put(new JSONObject().put("text", systemMessage)));
            rootJson.put("systemInstruction", sysInst);
        }

        JSONArray contentsJson = new JSONArray();
        JSONObject userContent = new JSONObject();
        userContent.put("role", "user");
        userContent.put("parts", new JSONArray().put(new JSONObject().put("text", prompt)));
        contentsJson.put(userContent);
        rootJson.put("contents", contentsJson);

        // Ensure enough budget for Gemini 3.8 / Gemini 4 internal reasoning tokens + answer
        int configuredMax = getIntField(LanguageModelField.MaxTokens);
        int safeMaxTokens = Math.max(1024, configuredMax);

        JSONObject generationConfigJson = new JSONObject()
                .put("maxOutputTokens", safeMaxTokens)
                .put("temperature", getDoubleField(LanguageModelField.Temperature))
                .put("topP", getDoubleField(LanguageModelField.TopP));
        rootJson.put("generationConfig", generationConfigJson);

        return rootJson;
    }

    public static String extractTextFromGeminiJson(String response) throws JSONException {
        JSONObject responseJson = new JSONObject(response);
        if (responseJson.has("candidates")) {
            JSONArray candidates = responseJson.getJSONArray("candidates");
            for (int i = 0; i < candidates.length(); i++) {
                JSONObject candidate = candidates.getJSONObject(i);
                if (!candidate.has("content")) {
                    continue;
                }
                JSONObject content = candidate.getJSONObject("content");
                if (!content.has("parts")) {
                    continue;
                }
                JSONArray parts = content.getJSONArray("parts");
                StringBuilder answerBuilder = new StringBuilder();
                StringBuilder fallbackBuilder = new StringBuilder();

                for (int j = 0; j < parts.length(); j++) {
                    JSONObject part = parts.getJSONObject(j);
                    if (!part.has("text")) {
                        continue;
                    }
                    String text = part.optString("text", "");
                    if (part.optBoolean("thought", false)) {
                        fallbackBuilder.append(text);
                    } else {
                        answerBuilder.append(text);
                    }
                }

                if (answerBuilder.length() > 0) {
                    return answerBuilder.toString();
                }
                if (fallbackBuilder.length() > 0) {
                    return fallbackBuilder.toString();
                }
            }
            if (candidates.length() > 0) {
                String finishReason = candidates.getJSONObject(0).optString("finishReason", "UNKNOWN");
                throw new RuntimeException("Gemini returned empty text (finishReason: " + finishReason + ")");
            }
            throw new JSONException("No valid response found in candidates");
        } else if (responseJson.has("error")) {
            JSONObject error = responseJson.getJSONObject("error");
            throw new RuntimeException("API Error: " + error.optString("message", "Unknown error"));
        } else {
            throw new JSONException("No \"candidates\" attribute found in response");
        }
    }

    private String tryVertexExpressFallback(String model, String apiKey, String payloadStr) {
        HttpURLConnection vCon = null;
        try {
            String vertexUrl = String.format("%s/models/%s:generateContent", VERTEX_EXPRESS_BASE, model);
            vCon = (HttpURLConnection) URI.create(vertexUrl).toURL().openConnection();
            vCon.setConnectTimeout(15_000);
            vCon.setReadTimeout(45_000);
            vCon.setRequestMethod("POST");
            vCon.setRequestProperty("Content-Type", "application/json");
            vCon.setRequestProperty("x-goog-api-key", apiKey);

            final int[] statusHolder = new int[]{-1};
            final Throwable[] errHolder = new Throwable[1];
            final java.util.concurrent.CountDownLatch statusLatch = new java.util.concurrent.CountDownLatch(1);
            InputStream stream = sendRequest(vCon, payloadStr, new tn.eluea.kgpt.llm.service.InternetRequestListener() {
                @Override
                public void onRequestStatusCode(int code) {
                    statusHolder[0] = code;
                    statusLatch.countDown();
                }

                @Override
                public void onRequestComplete() {
                    statusLatch.countDown();
                }

                @Override
                public void onRequestError(Throwable t) {
                    errHolder[0] = t;
                    statusLatch.countDown();
                }
            });
            try (InputStream is = stream) {
                statusLatch.await(45L, java.util.concurrent.TimeUnit.SECONDS);
                if (errHolder[0] == null && statusHolder[0] >= 200 && statusHolder[0] < 300 && is != null) {
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                        String json = br.lines().collect(Collectors.joining("\n"));
                        return extractTextFromGeminiJson(json);
                    }
                }
            }
        } catch (Throwable ignored) {
            if (vCon != null) {
                try {
                    vCon.disconnect();
                } catch (Throwable ignored2) {
                }
            }
        }
        return null;
    }

    private RuntimeException parseGeminiError(String response, String modelName) {
        try {
            JSONObject errorJson = new JSONObject(response);
            if (errorJson.has("error")) {
                JSONObject error = errorJson.getJSONObject("error");
                int code = error.optInt("code", 0);
                String message = error.optString("message", response);
                String status = error.optString("status", "");

                String userMessage;
                if (code == 429 || "RESOURCE_EXHAUSTED".equals(status)) {
                    if (message.contains("limit: 0")) {
                        userMessage = "This model requires billing enabled, or switch to gemini-3.8-flash";
                    } else {
                        userMessage = "Rate limit exceeded. Please wait a moment and try again";
                    }
                } else if (code == 404) {
                    userMessage = "Model not found (" + modelName + "): " + message;
                } else if (code == 403) {
                    userMessage = "Access denied (403): " + message;
                } else if (code == 400) {
                    userMessage = "Invalid request: " + message;
                } else {
                    userMessage = "Gemini API Error (" + code + "): " + message;
                }
                return new RuntimeException(userMessage);
            }
        } catch (JSONException ignored) {
        }
        return new RuntimeException(response != null && !response.isEmpty() ? response : "Gemini request failed");
    }

    @Override
    public LanguageModel getLanguageModel() {
        return LanguageModel.Gemini;
    }
}
