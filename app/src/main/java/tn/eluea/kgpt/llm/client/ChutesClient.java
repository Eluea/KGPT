/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.llm.client;

import tn.eluea.kgpt.llm.LanguageModel;

public class ChutesClient extends ChatGPTClient {

    @Override
    public String getBaseUrl() {
        String url = super.getBaseUrl();
        // Automatically migrate legacy incorrect api.chutes.ai endpoint to llm.chutes.ai
        if (url == null || url.isEmpty() || url.contains("://api.chutes.ai")) {
            return "https://llm.chutes.ai/v1";
        }
        return url;
    }

    @Override
    public LanguageModel getLanguageModel() {
        return LanguageModel.Chutes;
    }
}
