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
import java.util.stream.Collectors;

import tn.eluea.kgpt.llm.LanguageModel;
import tn.eluea.kgpt.llm.LanguageModelField;
import tn.eluea.kgpt.llm.publisher.ExceptionPublisher;
import tn.eluea.kgpt.llm.publisher.InternetRequestPublisher;

public class GroqClient extends ChatGPTClient {
    @Override
    public LanguageModel getLanguageModel() {
        return LanguageModel.Groq;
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
        try {
            HttpURLConnection con = (HttpURLConnection) URI.create(url).toURL().openConnection();
            con.setRequestMethod("POST");
            con.setRequestProperty("Content-Type", "application/json");
            con.setRequestProperty("Authorization", "Bearer " + getApiKey());

            JSONArray messagesJson = new JSONArray();
            messagesJson.put(new JSONObject()
                    .put("role", "system")
                    .put("content", systemMessage));
            messagesJson.put(new JSONObject()
                    .put("role", "user")
                    .put("content", prompt));

            JSONObject rootJson = new JSONObject();
            rootJson.put("model", getSubModel());
            rootJson.put("messages", messagesJson);
            rootJson.put("stream", true);
            rootJson.put("max_completion_tokens", getIntField(LanguageModelField.MaxTokens));
            rootJson.put("temperature", getDoubleField(LanguageModelField.Temperature));
            rootJson.put("top_p", getDoubleField(LanguageModelField.TopP));

            InternetRequestPublisher publisher = new InternetRequestPublisher(
                    (s, reader) -> {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            line = line.trim();
                            if (line.isEmpty() || line.endsWith("[DONE]")) {
                                continue;
                            }
                            if (line.startsWith("data:")) {
                                line = line.substring("data:".length()).trim();
                            }
                            if (line.isEmpty() || "[DONE]".equals(line)) {
                                continue;
                            }
                            JSONObject chunkObj = new JSONObject(line);
                            if (!chunkObj.has("choices")) {
                                continue;
                            }
                            JSONArray choices = chunkObj.getJSONArray("choices");
                            if (choices.length() == 0) {
                                continue;
                            }
                            JSONObject choice = choices.getJSONObject(0);
                            if (choice.has("delta")) {
                                String content = extractContent(choice.getJSONObject("delta"));
                                if (!content.isEmpty()) {
                                    s.onNext(content);
                                }
                            } else if (choice.has("message")) {
                                String content = extractContent(choice.getJSONObject("message"));
                                if (!content.isEmpty()) {
                                    s.onNext(content);
                                }
                            }
                        }
                    },
                    (s, reader) -> {
                        String response = reader.lines().collect(Collectors.joining("\n"));
                        try {
                            JSONObject responseJson = new JSONObject(response);
                            if (responseJson.has("error")) {
                                JSONObject errorJson = responseJson.getJSONObject("error");
                                String message = errorJson.optString("message", response);
                                String type = errorJson.optString("type", "groq_error");
                                throw new IllegalArgumentException("(" + type + ") " + message);
                            }
                        } catch (JSONException ignored) {
                        }
                        throw new IllegalArgumentException(response);
                    }
            );
            InputStream inputStream = sendRequest(con, rootJson.toString(), publisher);
            publisher.setInputStream(inputStream);
            return publisher;
        } catch (Throwable t) {
            return new ExceptionPublisher(t);
        }
    }

    private String extractContent(JSONObject message) throws JSONException {
        if (!message.has("content") || message.isNull("content")) {
            return "";
        }
        return message.optString("content", "");
    }
}
