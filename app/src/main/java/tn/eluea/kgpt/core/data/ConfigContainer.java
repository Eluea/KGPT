/*
 * Copyright (c) 2025 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.core.data;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import java.util.List;

import tn.eluea.kgpt.instruction.command.Commands;
import tn.eluea.kgpt.instruction.command.GenerativeAICommand;
import tn.eluea.kgpt.llm.LanguageModel;
import tn.eluea.kgpt.llm.LanguageModelField;
import tn.eluea.kgpt.provider.ConfigClient;
import tn.eluea.kgpt.provider.ConfigProvider;
import tn.eluea.kgpt.settings.OtherSettingsType;
import tn.eluea.kgpt.text.parse.ParsePattern;
import tn.eluea.kgpt.ui.UiInteractor;

/**
 * Container for configuration changes made in the floating dialog.
 * 
 * Now saves directly to ContentProvider (single source of truth).
 * Both KGPT app and Xposed module read from the same ContentProvider.
 */
public class ConfigContainer {
    public Bundle languageModelsConfig;

    public LanguageModel selectedModel;

    public List<GenerativeAICommand> commands;
    public List<ParsePattern> patterns;

    public int focusCommandIndex = -1;

    public int focusPatternIndex = -1;

    public Bundle otherExtras = new Bundle();

    private ConfigClient mClient;

    private boolean selectedModelDirty = false;
    private final java.util.Map<String, java.util.Map<String, String>> dirtyModelFields =
            new java.util.LinkedHashMap<>();
    private boolean commandsDirty = false;
    private boolean patternsDirty = false;
    private final java.util.Map<String, Object> dirtyOtherSettings =
            new java.util.LinkedHashMap<>();

    /**
     * Package-private test hook for injecting a mocked {@link ConfigClient} in unit tests.
     */
    void setClientForTesting(ConfigClient client) {
        this.mClient = client;
    }

    /**
     * Initialize with context to access ContentProvider
     */
    public void initClient(Context context) {
        mClient = new ConfigClient(context);
    }

    public void destroy() {
        if (mClient != null) {
            mClient.destroy();
            mClient = null;
        }
    }

    public void markSelectedModelDirty(LanguageModel model) {
        this.selectedModel = model;
        this.selectedModelDirty = (model != null);
    }

    public void markModelFieldDirty(LanguageModel model, LanguageModelField field, String value) {
        if (model == null || field == null || value == null) {
            return;
        }
        java.util.Map<String, String> modelMap = dirtyModelFields.get(model.name());
        if (modelMap == null) {
            modelMap = new java.util.LinkedHashMap<>();
            dirtyModelFields.put(model.name(), modelMap);
        }
        modelMap.put(field.name, value);
    }

    public void markCommandsDirty() {
        this.commandsDirty = (this.commands != null);
    }

    public void markPatternsDirty() {
        this.patternsDirty = (this.patterns != null);
    }

    public void markOtherSettingDirty(OtherSettingsType type, Object value) {
        if (type == null || value == null) {
            return;
        }
        if (otherExtras == null) {
            otherExtras = new Bundle();
        }
        switch (type.nature) {
            case Boolean:
                if (value instanceof Boolean) {
                    otherExtras.putBoolean(type.name(), (Boolean) value);
                    dirtyOtherSettings.put(type.name(), value);
                }
                break;
            case String:
                String strVal = String.valueOf(value);
                otherExtras.putString(type.name(), strVal);
                dirtyOtherSettings.put(type.name(), strVal);
                break;
            case Integer:
                if (value instanceof Integer) {
                    otherExtras.putInt(type.name(), (Integer) value);
                    dirtyOtherSettings.put(type.name(), value);
                }
                break;
        }
    }

    public void resetDirtyOtherSettings() {
        dirtyOtherSettings.clear();
    }

    public boolean hasDirtyChanges() {
        return selectedModelDirty
                || !dirtyModelFields.isEmpty()
                || commandsDirty
                || patternsDirty
                || !dirtyOtherSettings.isEmpty();
    }

    /**
     * Save ONLY explicitly modified changes to ContentProvider.
     * Never overwrites untouched API keys or fields from stale Intent snapshots.
     */
    public void saveToProvider() {
        if (mClient == null)
            return;

        if (selectedModelDirty && selectedModel != null) {
            mClient.putString("language_model_v2", selectedModel.name());
            selectedModelDirty = false;
        }

        if (!dirtyModelFields.isEmpty()) {
            for (java.util.Map.Entry<String, java.util.Map<String, String>> entry : dirtyModelFields.entrySet()) {
                String modelName = entry.getKey();
                java.util.Map<String, String> modelMap = entry.getValue();
                if (modelMap != null) {
                    for (LanguageModelField field : LanguageModelField.values()) {
                        String value = modelMap.get(field.name);
                        if (value != null) {
                            String key = String.format("%s." + field, modelName);
                            mClient.putString(key, value);
                        }
                    }
                }
            }
            dirtyModelFields.clear();
        }

        if (commandsDirty && commands != null) {
            mClient.putString("gen_ai_commands", Commands.encodeCommands(commands));
            commandsDirty = false;
        }

        if (patternsDirty && patterns != null) {
            mClient.putString("parse_patterns", ParsePattern.encode(patterns));
            patternsDirty = false;
        }

        if (!dirtyOtherSettings.isEmpty()) {
            for (OtherSettingsType type : OtherSettingsType.values()) {
                if (dirtyOtherSettings.containsKey(type.name())) {
                    Object raw = dirtyOtherSettings.get(type.name());
                    String key = String.format("other_setting.%s", type.name());
                    switch (type.nature) {
                        case Boolean:
                            if (raw instanceof Boolean) {
                                mClient.putBoolean(key, (Boolean) raw);
                            }
                            break;
                        case String:
                            if (raw != null) {
                                mClient.putString(key, String.valueOf(raw));
                            }
                            break;
                        case Integer:
                            if (raw instanceof Integer) {
                                mClient.putInt(key, (Integer) raw);
                            }
                            break;
                    }
                }
            }
            dirtyOtherSettings.clear();
        }
    }

    /**
     * Fill the broadcast intent with ONLY modified configuration changes.
     */
    public void fillIntent(Intent intent) {
        if (selectedModelDirty && selectedModel != null) {
            intent.putExtra(UiInteractor.EXTRA_CONFIG_SELECTED_MODEL, selectedModel.name());
        }
        if (!dirtyModelFields.isEmpty()) {
            Bundle dirtyBundle = new Bundle();
            for (java.util.Map.Entry<String, java.util.Map<String, String>> entry : dirtyModelFields.entrySet()) {
                Bundle sub = new Bundle();
                for (java.util.Map.Entry<String, String> fieldEntry : entry.getValue().entrySet()) {
                    sub.putString(fieldEntry.getKey(), fieldEntry.getValue());
                }
                dirtyBundle.putBundle(entry.getKey(), sub);
            }
            intent.putExtra(UiInteractor.EXTRA_CONFIG_LANGUAGE_MODEL, dirtyBundle);
        }
        if (commandsDirty && commands != null) {
            intent.putExtra(UiInteractor.EXTRA_COMMAND_LIST, Commands.encodeCommands(commands));
        }
        if (patternsDirty && patterns != null) {
            intent.putExtra(UiInteractor.EXTRA_PATTERN_LIST, ParsePattern.encode(patterns));
        }
        if (!dirtyOtherSettings.isEmpty()) {
            Bundle otherDirtyBundle = new Bundle();
            for (OtherSettingsType type : OtherSettingsType.values()) {
                if (dirtyOtherSettings.containsKey(type.name())) {
                    Object raw = dirtyOtherSettings.get(type.name());
                    switch (type.nature) {
                        case Boolean:
                            if (raw instanceof Boolean) {
                                otherDirtyBundle.putBoolean(type.name(), (Boolean) raw);
                            }
                            break;
                        case String:
                            if (raw != null) {
                                otherDirtyBundle.putString(type.name(), String.valueOf(raw));
                            }
                            break;
                        case Integer:
                            if (raw instanceof Integer) {
                                otherDirtyBundle.putInt(type.name(), (Integer) raw);
                            }
                            break;
                    }
                }
            }
            intent.putExtra(UiInteractor.EXTRA_OTHER_SETTINGS, otherDirtyBundle);
        }
    }
}
