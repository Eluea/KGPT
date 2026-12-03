/*
 * Copyright (c) 2025 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.instruction.command;

import android.os.Bundle;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import tn.eluea.kgpt.SPManager;
import tn.eluea.kgpt.llm.LanguageModelField;
import tn.eluea.kgpt.ui.UiInteractor;
import tn.eluea.kgpt.listener.ConfigChangeListener;
import tn.eluea.kgpt.llm.LanguageModel;

public class CommandManager implements ConfigChangeListener {
    private final static Map<String, AbstractCommand> STATIC_COMMAND_MAP = Map.of(
            "s", new WebSearchCommand());

    public static java.util.Set<String> getStaticCommandPrefixes() {
        return STATIC_COMMAND_MAP.keySet();
    }

    private Map<String, AbstractCommand> commandMap;

    public CommandManager() {
        UiInteractor.getInstance().registerConfigChangeListener(this);

        List<GenerativeAICommand> aiCommands = SPManager.getInstance().getGenerativeAICommands();
        updateCommandMap(aiCommands);
    }

    public static String normalizePrefix(String prefix) {
        if (prefix == null) return "";
        String cleaned = prefix.trim();
        while (cleaned.startsWith("/")) {
            cleaned = cleaned.substring(1).trim();
        }
        return cleaned;
    }

    private void updateCommandMap(List<GenerativeAICommand> aiCommands) {
        Map<String, AbstractCommand> nextMap = new HashMap<>();
        for (Map.Entry<String, AbstractCommand> entry : STATIC_COMMAND_MAP.entrySet()) {
            nextMap.put(entry.getKey().toLowerCase(java.util.Locale.ROOT), entry.getValue());
        }
        // Add InlineAskCommand with its current prefix
        String askKey = normalizePrefix(InlineAskCommand.getPrefix()).toLowerCase(java.util.Locale.ROOT);
        if (!askKey.isEmpty()) {
            nextMap.put(askKey, InlineAskCommand.getInstance());
        }

        if (aiCommands != null) {
            for (GenerativeAICommand command : aiCommands) {
                if (command == null) continue;
                String normalized = normalizePrefix(command.getCommandPrefix());
                if (!normalized.isEmpty() && !isBuiltInCommand(normalized)) {
                    nextMap.put(normalized.toLowerCase(java.util.Locale.ROOT), command);
                }
            }
        }
        commandMap = nextMap;
    }

    /**
     * Re-read commands from config and rebuild the lookup map.
     * Used by the periodic config refresh in hooked processes.
     */
    public void reloadCommands() {
        try {
            updateCommandMap(SPManager.getInstance().getGenerativeAICommands());
        } catch (Exception e) {
            tn.eluea.kgpt.util.Logger.log(e);
        }
    }

    public AbstractCommand get(String prefix) {
        if (prefix == null || commandMap == null) return null;
        String key = normalizePrefix(prefix).toLowerCase(java.util.Locale.ROOT);
        return commandMap.get(key);
    }

    /**
     * Check if a command prefix is a built-in command that cannot be deleted
     */
    public static boolean isBuiltInCommand(String prefix) {
        String normalized = normalizePrefix(prefix).toLowerCase(java.util.Locale.ROOT);
        return STATIC_COMMAND_MAP.containsKey(normalized) ||
                InlineAskCommand.isInlineAskCommand(normalized);
    }

    @Override
    public void onLanguageModelChange(LanguageModel model) {

    }

    @Override
    public void onLanguageModelFieldChange(LanguageModel model, LanguageModelField field, String value) {

    }

    @Override
    public void onCommandsChange(String commandsRaw) {
        updateCommandMap(Commands.decodeCommands(commandsRaw));
    }

    @Override
    public void onPatternsChange(String patternsRaw) {

    }

    @Override
    public void onOtherSettingsChange(Bundle otherSettings) {

    }
}
