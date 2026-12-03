/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.llm.client;

import java.net.HttpURLConnection;

import tn.eluea.kgpt.llm.LanguageModel;

public class OpenRouterClient extends ChatGPTClient {

    @Override
    protected void applyExtraHeaders(HttpURLConnection con) {
        con.setRequestProperty("HTTP-Referer", "https://github.com/Eluea/KGPT");
        con.setRequestProperty("X-Title", "KGPT");
    }

    @Override
    public LanguageModel getLanguageModel() {
        return LanguageModel.OpenRouter;
    }
}
