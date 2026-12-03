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

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.Locale;
import java.util.stream.Collectors;

import tn.eluea.kgpt.llm.LanguageModel;
import tn.eluea.kgpt.llm.LanguageModelField;
import tn.eluea.kgpt.llm.publisher.ExceptionPublisher;
import tn.eluea.kgpt.llm.publisher.InternetRequestPublisher;

/**
 * Native Anthropic Claude Messages API Client (POST /v1/messages).
 * Compliant with Claude 4.7+ / Claude 5 / Claude 5.5 specifications
 * (x-api-key + anthropic-version headers, top-level system prompt,
 * and omitting deprecated sampling parameters on Claude 4.7+/5.x).
 */
public class ClaudeClient extends LanguageModelClient {

    private static final String ANTHROPIC_VERSION = "2023-06-01";

    private static String normalizeClaudeModelId(String rawModel) {
        if (rawModel == null || rawModel.trim().isEmpty()) {
            return "claude-sonnet-5-5";
        }
        String m = rawModel.trim();
        if (m.startsWith("anthropic/")) {
            m = m.substring("anthropic/".length());
        }
        // Anthropic's direct API uses hyphens for minor versions (e.g. claude-sonnet-5-5)
        if (m.startsWith("claude-")) {
            m = m.replace('.', '-');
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
            baseUrl = "https://api.anthropic.com/v1";
        }
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }

        String url = baseUrl + "/messages";
        String modelId = normalizeClaudeModelId(getSubModel());

        try {
            HttpURLConnection con = (HttpURLConnection) URI.create(url).toURL().openConnection();
            con.setRequestMethod("POST");
            con.setRequestProperty("Content-Type", "application/json");
            con.setRequestProperty("x-api-key", apiKey);
            con.setRequestProperty("anthropic-version", ANTHROPIC_VERSION);

            JSONObject rootJson = new JSONObject();
            rootJson.put("model", modelId);
            rootJson.put("max_tokens", Math.max(256, getIntField(LanguageModelField.MaxTokens)));
            rootJson.put("system", systemMessage);

            JSONArray messagesJson = new JSONArray();
            messagesJson.put(new JSONObject()
                    .put("role", "user")
                    .put("content", prompt));
            rootJson.put("messages", messagesJson);

            // Only legacy Claude 3.x models accept temperature; Claude 4.7+ and Claude 5.x
            // reject temperature/top_p combinations or non-default sampling parameters.
            String lowerModel = modelId.toLowerCase(Locale.ROOT);
            if (lowerModel.startsWith("claude-3")) {
                rootJson.put("temperature", getDoubleField(LanguageModelField.Temperature));
            }

            InternetRequestPublisher publisher = new InternetRequestPublisher(
                    (s, reader) -> {
                        String response = reader.lines().collect(Collectors.joining("\n"));
                        JSONObject responseJson = new JSONObject(response);
                        if (responseJson.has("content")) {
                            JSONArray contentArr = responseJson.getJSONArray("content");
                            StringBuilder sb = new StringBuilder();
                            for (int i = 0; i < contentArr.length(); i++) {
                                JSONObject block = contentArr.getJSONObject(i);
                                if ("text".equals(block.optString("type", ""))) {
                                    sb.append(block.optString("text", ""));
                                }
                            }
                            if (sb.length() > 0) {
                                s.onNext(sb.toString());
                                return;
                            }
                        }
                        throw new JSONException("No text content block in Claude response");
                    },
                    (s, reader) -> {
                        String response = reader.lines().collect(Collectors.joining("\n"));
                        try {
                            JSONObject errRoot = new JSONObject(response);
                            if (errRoot.has("error")) {
                                JSONObject err = errRoot.getJSONObject("error");
                                String msg = err.optString("message", response);
                                throw new RuntimeException("Claude API Error: " + msg);
                            }
                        } catch (JSONException ignored) {
                        }
                        throw new RuntimeException(response != null && !response.isEmpty()
                                ? response
                                : "Claude API request failed");
                    });

            InputStream inputStream = sendRequest(con, rootJson.toString(), publisher);
            publisher.setInputStream(inputStream);
            return publisher;
        } catch (Throwable t) {
            return new ExceptionPublisher(t);
        }
    }

    @Override
    public LanguageModel getLanguageModel() {
        return LanguageModel.Claude;
    }
}
