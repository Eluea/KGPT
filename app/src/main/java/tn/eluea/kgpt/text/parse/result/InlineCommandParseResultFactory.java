/*
 * Copyright (c) 2025 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
/*
 * Copyright (C) 2024-2025 Amr Aldeeb @Eluea
 * 
 * This file is part of KGPT - a fork of KeyboardGPT.
 * 
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * 
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 */
package tn.eluea.kgpt.text.parse.result;

import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tn.eluea.kgpt.instruction.command.InlineAskCommand;

/**
 * Factory for creating InlineCommandParseResult.
 * Handles any /command that preserves text before it.
 * 
 * Usage: "Some text /command prompt$"
 * Result: Only "prompt" is processed with the command, "Some text " remains
 */
public class InlineCommandParseResultFactory {

    // Memoized compiled-pattern bundle. parse() runs on every keystroke on the
    // keyboard's main thread; inputs (symbol + command set) change only on config updates.
    private static final Object CACHE_LOCK = new Object();
    private static String cachedKey = null;
    private static Pattern cachedPrefixSlashPattern = null;
    private static Pattern cachedSuffixSlashPattern = null;
    private static Pattern cachedSuffixBarePattern = null;

    private static String normalizeCmd(String cmd) {
        if (cmd == null) return "";
        String c = cmd.trim();
        while (c.startsWith("/")) {
            c = c.substring(1).trim();
        }
        return c;
    }

    private static void ensurePatterns(String triggerSymbol, Set<String> availableCommands) {
        List<String> normalizedList = new java.util.ArrayList<>();
        for (String raw : availableCommands) {
            String n = normalizeCmd(raw);
            if (!n.isEmpty() && !InlineAskCommand.isInlineAskCommand(n)) {
                normalizedList.add(n);
            }
        }
        normalizedList.sort((s1, s2) -> {
            int lenCmp = Integer.compare(s2.length(), s1.length());
            return lenCmp != 0 ? lenCmp : s1.compareToIgnoreCase(s2);
        });

        String key = triggerSymbol + "|" + String.join(",", normalizedList);
        synchronized (CACHE_LOCK) {
            if (key.equals(cachedKey) && cachedPrefixSlashPattern != null) {
                return;
            }
        }

        if (normalizedList.isEmpty()) {
            synchronized (CACHE_LOCK) {
                cachedKey = key;
                cachedPrefixSlashPattern = null;
                cachedSuffixSlashPattern = null;
                cachedSuffixBarePattern = null;
            }
            return;
        }

        String escapedSymbol = Pattern.quote(triggerSymbol);

        StringBuilder allCmds = new StringBuilder();
        StringBuilder bareSuffixCmds = new StringBuilder();
        for (String cmd : normalizedList) {
            if (allCmds.length() > 0) allCmds.append("|");
            allCmds.append(Pattern.quote(cmd));

            // Exclude single-char built-in WebSearch "s" from bare suffix without '/'
            if (!"s".equalsIgnoreCase(cmd)) {
                if (bareSuffixCmds.length() > 0) bareSuffixCmds.append("|");
                bareSuffixCmds.append(Pattern.quote(cmd));
            }
        }

        // Form A: "[preserved] /command prompt$" or "/command prompt$"
        // Requires '/' preceded by start-of-text or whitespace so normal words ("fix", "code", "explain")
        // and URL paths ("https://example.com/code ...") are NEVER falsely hijacked.
        Pattern pPrefixSlash = Pattern.compile(
                "(?si)(.*)(?:(?<=^)|(?<=\\s))/(" + allCmds + ")\\s+(.+?)" + escapedSymbol + "$");

        // Form B: "prompt /command$" (taught in How-To-Use sheet)
        Pattern pSuffixSlash = Pattern.compile(
                "(?si)(.+?)\\s+/(" + allCmds + ")\\s*" + escapedSymbol + "$");

        // Form C: "prompt command$" (taught in Commands cards & Add Command dialog: "Hello world short$")
        Pattern pSuffixBare = bareSuffixCmds.length() > 0
                ? Pattern.compile("(?si)(.+?)\\s+(" + bareSuffixCmds + ")" + escapedSymbol + "$")
                : null;

        synchronized (CACHE_LOCK) {
            cachedKey = key;
            cachedPrefixSlashPattern = pPrefixSlash;
            cachedSuffixSlashPattern = pSuffixSlash;
            cachedSuffixBarePattern = pSuffixBare;
        }
    }

    private static String resolveCanonicalCommand(String matched, Set<String> availableCommands) {
        String normMatched = normalizeCmd(matched);
        for (String cmd : availableCommands) {
            String normCmd = normalizeCmd(cmd);
            if (normCmd.equalsIgnoreCase(normMatched)) {
                return normCmd;
            }
        }
        return normMatched;
    }

    /**
     * Parse text for inline or suffix command:
     *  - Form A: "[preserved] /command prompt$" (preserves text before /command)
     *  - Form B: "prompt /command$" (replaces whole text with command result)
     *  - Form C: "prompt command$" (replaces whole text with command result)
     */
    public static InlineCommandParseResult parse(String text, String triggerSymbol, Set<String> availableCommands) {
        if (text == null || text.isEmpty() || triggerSymbol == null || triggerSymbol.isEmpty()
                || availableCommands == null || availableCommands.isEmpty()) {
            return null;
        }
        if (!text.endsWith(triggerSymbol)) {
            return null;
        }

        ensurePatterns(triggerSymbol, availableCommands);

        Pattern pPrefixSlash;
        Pattern pSuffixSlash;
        Pattern pSuffixBare;
        synchronized (CACHE_LOCK) {
            pPrefixSlash = cachedPrefixSlashPattern;
            pSuffixSlash = cachedSuffixSlashPattern;
            pSuffixBare = cachedSuffixBarePattern;
        }
        if (pPrefixSlash == null) {
            return null;
        }

        // 1. Check Form A: "[preserved] /command prompt$"
        Matcher mPrefix = pPrefixSlash.matcher(text);
        if (mPrefix.find()) {
            String command = mPrefix.group(2);
            String prompt = mPrefix.group(3);
            if (prompt != null && !prompt.trim().isEmpty() && !InlineAskCommand.isInlineAskCommand(command)) {
                String matchedCommand = resolveCanonicalCommand(command, availableCommands);
                int commandStartPos = Math.max(0, mPrefix.start(2) - 1); // include leading '/'
                String preservedText = text.substring(0, commandStartPos);
                return new InlineCommandParseResult(
                        List.of(mPrefix.group(0), matchedCommand, prompt),
                        0,
                        text.length(),
                        matchedCommand,
                        prompt.trim(),
                        preservedText,
                        commandStartPos);
            }
        }

        // 2. Check Form B: "prompt /command$"
        if (pSuffixSlash != null) {
            Matcher mSuffixSlash = pSuffixSlash.matcher(text);
            if (mSuffixSlash.find()) {
                String prompt = mSuffixSlash.group(1);
                String command = mSuffixSlash.group(2);
                if (prompt != null && !prompt.trim().isEmpty() && !InlineAskCommand.isInlineAskCommand(command)) {
                    String matchedCommand = resolveCanonicalCommand(command, availableCommands);
                    return new InlineCommandParseResult(
                            List.of(mSuffixSlash.group(0), matchedCommand, prompt),
                            0,
                            text.length(),
                            matchedCommand,
                            prompt.trim(),
                            "",
                            0);
                }
            }
        }

        // 3. Check Form C: "prompt command$"
        if (pSuffixBare != null) {
            Matcher mSuffixBare = pSuffixBare.matcher(text);
            if (mSuffixBare.find()) {
                String prompt = mSuffixBare.group(1);
                String command = mSuffixBare.group(2);
                if (prompt != null && !prompt.trim().isEmpty() && !InlineAskCommand.isInlineAskCommand(command)) {
                    String matchedCommand = resolveCanonicalCommand(command, availableCommands);
                    return new InlineCommandParseResult(
                            List.of(mSuffixBare.group(0), matchedCommand, prompt),
                            0,
                            text.length(),
                            matchedCommand,
                            prompt.trim(),
                            "",
                            0);
                }
            }
        }

        return null;
    }
}
