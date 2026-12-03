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
 * OpenAI ChatGPT (GPT-6 / GPT-5 / o-series) client and base class for
 * OpenAI-compatible providers (OpenRouter, Chutes, Perplexity, GLM, Grok, DeepSeek, Kimi).
 */
public class ChatGPTClient extends LanguageModelClient {

    protected void applyExtraHeaders(HttpURLConnection con) {
        // Subclasses (e.g. OpenRouterClient) may attach provider-specific headers
    }

    private boolean isOpenAiReasoningOrFrontierModel(String subModel) {
        if (subModel == null) return false;
        String m = subModel.trim().toLowerCase(Locale.ROOT);
        return m.startsWith("gpt-6")
                || m.startsWith("gpt-5")
                || m.startsWith("o1")
                || m.startsWith("o3")
                || m.startsWith("o4");
    }

    private boolean disallowsSamplingParams(String subModel) {
        if (subModel == null) return false;
        String m = subModel.trim().toLowerCase(Locale.ROOT);
        if (getLanguageModel() == LanguageModel.ChatGPT && isOpenAiReasoningOrFrontierModel(m)) {
            return true;
        }
        return m.contains("reasoner") || m.contains("reasoning");
    }

    @Override
    public Publisher<String> submitPrompt(String prompt, String systemMessage) {
        if (getApiKey() == null || getApiKey().isEmpty()) {
            return LanguageModelClient.MISSING_API_KEY_PUBLISHER;
        }

        if (systemMessage == null) {
            systemMessage = getDefaultSystemMessage();
        }

        String baseUrl = getBaseUrl();
        while (baseUrl != null && baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        String url = baseUrl + "/chat/completions";
        String subModel = getSubModel();

        try {
            HttpURLConnection con = (HttpURLConnection) URI.create(url).toURL().openConnection();
            con.setRequestMethod("POST");
            con.setRequestProperty("Content-Type", "application/json");
            con.setRequestProperty("Authorization", "Bearer " + getApiKey());
            applyExtraHeaders(con);

            JSONArray messagesJson = new JSONArray();
            messagesJson.put(new JSONObject()
                    .put("role", "system")
                    .put("content", systemMessage));
            messagesJson.put(new JSONObject()
                    .put("role", "user")
                    .put("content", prompt));

            JSONObject rootJson = new JSONObject();
            rootJson.put("model", subModel);
            rootJson.put("messages", messagesJson);
            rootJson.put("stream", false);

            int maxTokens = getIntField(LanguageModelField.MaxTokens);
            if (getLanguageModel() == LanguageModel.ChatGPT) {
                rootJson.put("max_completion_tokens", maxTokens);
            } else {
                rootJson.put("max_tokens", maxTokens);
            }

            if (!disallowsSamplingParams(subModel)) {
                rootJson.put("temperature", getDoubleField(LanguageModelField.Temperature));
                rootJson.put("top_p", getDoubleField(LanguageModelField.TopP));
            }

            InternetRequestPublisher publisher = new InternetRequestPublisher(
                    (s, reader) -> {
                        String response = reader.lines().collect(Collectors.joining("\n"));
                        JSONObject responseJson = new JSONObject(response);
                        if (responseJson.has("choices")) {
                            JSONArray choices = responseJson.getJSONArray("choices");
                            if (choices.length() > 0) {
                                JSONObject messageObj = choices.getJSONObject(0).getJSONObject("message");
                                s.onNext(extractMessageContent(messageObj));
                                return;
                            }
                            throw new JSONException("choices has length 0");
                        } else if (responseJson.has("error")) {
                            JSONObject err = responseJson.getJSONObject("error");
                            throw new RuntimeException(getLanguageModel().label + " Error: "
                                    + err.optString("message", response));
                        } else {
                            throw new JSONException("no \"choices\" attribute found");
                        }
                    },
                    (s, reader) -> {
                        String response = reader.lines().collect(Collectors.joining("\n"));
                        try {
                            JSONObject responseJson = new JSONObject(response);
                            if (responseJson.has("error")) {
                                JSONObject errorJson = responseJson.getJSONObject("error");
                                String message = errorJson.optString("message", response);
                                String type = errorJson.optString("type", "");
                                String code = errorJson.optString("code", "");

                                String providerLabel = getLanguageModel().label;
                                String userMessage;
                                if ("insufficient_quota".equals(code) || message.toLowerCase(Locale.ROOT).contains("quota")) {
                                    userMessage = providerLabel + " quota exceeded. Check billing or select another model";
                                } else if ("invalid_api_key".equals(code) || message.toLowerCase(Locale.ROOT).contains("api key")) {
                                    userMessage = "Invalid " + providerLabel + " API key: " + message;
                                } else if ("model_not_found".equals(code) || message.toLowerCase(Locale.ROOT).contains("does not exist")) {
                                    userMessage = "Model not found: " + subModel + ". " + message;
                                } else if ("rate_limit_exceeded".equals(type)) {
                                    userMessage = providerLabel + " rate limit exceeded. Please wait and try again";
                                } else {
                                    userMessage = providerLabel + " Error: " + message;
                                }
                                throw new RuntimeException(userMessage);
                            }
                        } catch (JSONException ignored) {
                        }
                        throw new RuntimeException(response != null && !response.isEmpty()
                                ? response
                                : getLanguageModel().label + " request failed");
                    });
            InputStream inputStream = sendRequest(con, rootJson.toString(), publisher);
            publisher.setInputStream(inputStream);
            return publisher;
        } catch (Throwable t) {
            return new ExceptionPublisher(t);
        }
    }

    private static String extractMessageContent(JSONObject messageObj) throws JSONException {
        Object contentObj = messageObj.opt("content");
        if (contentObj instanceof String) {
            return (String) contentObj;
        }
        if (contentObj instanceof JSONArray) {
            JSONArray arr = (JSONArray) contentObj;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < arr.length(); i++) {
                Object item = arr.get(i);
                if (item instanceof JSONObject) {
                    JSONObject part = (JSONObject) item;
                    if ("text".equals(part.optString("type", "text"))) {
                        sb.append(part.optString("text", ""));
                    }
                } else if (item instanceof String) {
                    sb.append((String) item);
                }
            }
            return sb.toString();
        }
        return "";
    }

    @Override
    public LanguageModel getLanguageModel() {
        return LanguageModel.ChatGPT;
    }
}
