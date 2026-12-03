/*
 * Copyright (c) 2025-2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.util;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import tn.eluea.kgpt.llm.LanguageModel;

/**
 * SINGLE SOURCE OF TRUTH for per-provider sub-model presets and valid model
 * names (November 2026 official provider catalogs).
 * Used by BOTH the in-app ModelsFragment and the floating ConfigureModelDialogBox.
 */
public final class ModelCatalog {
    private ModelCatalog() {}

    public static final Map<LanguageModel, String[]> PRESETS = new HashMap<>();
    public static final Map<LanguageModel, Set<String>> VALID = new HashMap<>();

    static {
        // 1. Google Gemini — Nov 2026 official catalog (Gemini 4 & Gemini 3.8 series)
        PRESETS.put(LanguageModel.Gemini, new String[] {
                "gemini-3.8-flash",
                "gemini-4-argon",
                "gemini-4-carbon",
                "gemini-4-neon",
                "gemini-4-hydrogen",
                "gemini-omni-1.2-flash",
                "gemini-3.7-flash",
                "gemini-3.5-flash-lite",
                "gemini-flash-latest",
                "gemini-pro-latest",
                "gemma-4-31b-it"
        });
        VALID.put(LanguageModel.Gemini, null); // Allow new Google snapshot/preview slugs without blocking

        // 2. OpenAI (ChatGPT) — Nov 2026 official catalog (GPT-6 Astra / Sol / Terra / Luna)
        PRESETS.put(LanguageModel.ChatGPT, new String[] {
                "gpt-6.2-sol",
                "gpt-6.2-astra",
                "gpt-6.2-astra-pro",
                "gpt-6.2-sol-pro",
                "gpt-6.1-terra",
                "gpt-6-luna",
                "gpt-chat-latest",
                "gpt-5.6-sol",
                "gpt-5.5",
                "o3",
                "o4-mini"
        });
        VALID.put(LanguageModel.ChatGPT, null);

        // 3. Groq — Nov 2026 official GroqCloud LPU catalog
        PRESETS.put(LanguageModel.Groq, new String[] {
                "openai/gpt-oss-120b",
                "openai/gpt-oss-20b",
                "llama-3.3-70b-versatile",
                "llama-3.1-8b-instant",
                "meta-llama/llama-4-maverick-17b-128e-instruct",
                "meta-llama/llama-4-scout-17b-16e-instruct",
                "groq/compound"
        });
        VALID.put(LanguageModel.Groq, null);

        // 4. OpenRouter — Nov 2026 live catalog (Free router + top free & frontier models)
        PRESETS.put(LanguageModel.OpenRouter, new String[] {
                "openrouter/free",
                "nvidia/nemotron-3-ultra-550b-a55b:free",
                "nvidia/nemotron-3.5-super-vl:free",
                "nvidia/nemotron-3.5-lightning:free",
                "baidu/ernie-5.5-flash-preview:free",
                "google/gemma-4-31b-it:free",
                "google/gemini-3.8-flash",
                "anthropic/claude-sonnet-5.5",
                "openai/gpt-6.2-sol",
                "deepseek/deepseek-v4.1-flash"
        });
        VALID.put(LanguageModel.OpenRouter, null);

        // 5. Anthropic Claude — Nov 2026 official catalog (Claude 5.5 & Fable 5.2)
        PRESETS.put(LanguageModel.Claude, new String[] {
                "claude-sonnet-5-5",
                "claude-opus-5-5",
                "claude-haiku-5-5",
                "claude-fable-5-2",
                "claude-opus-5",
                "claude-sonnet-5",
                "claude-opus-4-8",
                "claude-sonnet-4-6",
                "claude-haiku-4-5"
        });
        VALID.put(LanguageModel.Claude, null);

        // 6. Mistral AI — Nov 2026 official catalog (Mistral Large 4 & Small 4)
        PRESETS.put(LanguageModel.Mistral, new String[] {
                "mistral-small-latest",
                "mistral-large-latest",
                "mistral-large-4",
                "mistral-small-4",
                "mistral-medium-3.5",
                "codestral-latest",
                "devstral-latest",
                "ministral-8b-latest"
        });
        VALID.put(LanguageModel.Mistral, null);

        // 7. Chutes AI (llm.chutes.ai) — Nov 2026 live catalog
        PRESETS.put(LanguageModel.Chutes, new String[] {
                "deepseek-ai/DeepSeek-V4.1-Flash-1017",
                "deepseek-ai/DeepSeek-V4-Pro-0813",
                "zai-org/GLM-5.3",
                "Qwen/Qwen4-Max",
                "Qwen/Qwen3.8-Max-0902",
                "moonshotai/Kimi-K3-TEE",
                "google/gemma-4-31B-turbo-TEE",
                "deepseek-ai/DeepSeek-V3.2-TEE"
        });
        VALID.put(LanguageModel.Chutes, null);

        // 8. Perplexity — Nov 2026 official Sonar catalog
        PRESETS.put(LanguageModel.Perplexity, new String[] {
                "sonar-pro",
                "sonar",
                "sonar-reasoning-pro",
                "sonar-deep-research"
        });
        VALID.put(LanguageModel.Perplexity, new HashSet<>(Arrays.asList(
                "sonar-pro", "sonar", "sonar-reasoning-pro", "sonar-deep-research", "sonar-pro-search")));

        // 9. ZhipuAI / Z.ai (GLM) — Nov 2026 official GLM-5.3 catalog
        PRESETS.put(LanguageModel.GLM, new String[] {
                "glm-5.3",
                "glm-5.3-flash",
                "glm-5.3-prime",
                "glm-5.2",
                "glm-5.1",
                "glm-5v-turbo",
                "glm-4.7-flash"
        });
        VALID.put(LanguageModel.GLM, null);

        // 10. xAI (Grok) — Nov 2026 official Grok 4.7 & 420 catalog
        PRESETS.put(LanguageModel.Grok, new String[] {
                "grok-4.7",
                "grok-420-reasoning",
                "grok-4.6",
                "grok-4.5",
                "grok-4.3",
                "grok-4",
                "grok-3"
        });
        VALID.put(LanguageModel.Grok, null);

        // 11. DeepSeek — Nov 2026 official DeepSeek V4.1 catalog
        PRESETS.put(LanguageModel.DeepSeek, new String[] {
                "deepseek-chat",
                "deepseek-reasoner",
                "deepseek-flash",
                "deepseek-pro",
                "deepseek-v4.1-flash",
                "deepseek-v4-pro"
        });
        VALID.put(LanguageModel.DeepSeek, null);

        // 12. Moonshot AI (Kimi) — Nov 2026 official Kimi K3.1 catalog
        PRESETS.put(LanguageModel.Kimi, new String[] {
                "kimi-k3.1-pro",
                "kimi-k3.1-pro-highspeed",
                "kimi-k3",
                "kimi-k2.7-code",
                "kimi-k2.6",
                "kimi-k2.5"
        });
        VALID.put(LanguageModel.Kimi, null);
    }
}
