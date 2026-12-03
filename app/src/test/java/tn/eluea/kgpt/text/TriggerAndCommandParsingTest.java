/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.text;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import tn.eluea.kgpt.features.textactions.TextActionCommands;
import tn.eluea.kgpt.features.textactions.domain.TextAction;
import tn.eluea.kgpt.instruction.command.CommandManager;
import tn.eluea.kgpt.instruction.command.InlineAskCommand;
import tn.eluea.kgpt.text.parse.ParseDirective;
import tn.eluea.kgpt.text.parse.ParsePattern;
import tn.eluea.kgpt.text.parse.PatternType;
import tn.eluea.kgpt.text.parse.result.AIParseResult;
import tn.eluea.kgpt.text.parse.result.CommandParseResult;
import tn.eluea.kgpt.text.parse.result.FormatParseResult;
import tn.eluea.kgpt.text.parse.result.InlineAskParseResult;
import tn.eluea.kgpt.text.parse.result.InlineAskParseResultFactory;
import tn.eluea.kgpt.text.parse.result.InlineCommandParseResult;
import tn.eluea.kgpt.text.parse.result.InlineCommandParseResultFactory;
import tn.eluea.kgpt.text.parse.result.MediaDownloaderParseResult;
import tn.eluea.kgpt.text.parse.result.ParseResult;
import tn.eluea.kgpt.text.parse.result.ParseResultFactory;
import tn.eluea.kgpt.text.parse.result.SettingsParseResult;
import tn.eluea.kgpt.text.parse.result.WebSearchParseResult;

public class TriggerAndCommandParsingTest {

    private Set<String> availableCommands;

    @Before
    public void setUp() {
        InlineAskCommand.setPrefix("ask");
        availableCommands = new HashSet<>(Arrays.asList(
                "s", "tr", "fix", "short", "formal", "casual", "reply", "email", "explain", "code", "emoji", "/custom"
        ));
    }

    @Test
    public void normalizePrefix_stripsLeadingSlashesAndWhitespace() {
        assertEquals("sum", CommandManager.normalizePrefix("/sum"));
        assertEquals("sum", CommandManager.normalizePrefix("  ///sum  "));
        assertEquals("tr", CommandManager.normalizePrefix("tr"));
        assertEquals("", CommandManager.normalizePrefix("///"));
    }

    @Test
    public void inlineCommand_matchesPrefixSlashSyntaxAndPreservesLeadingText() {
        InlineCommandParseResult res = InlineCommandParseResultFactory.parse(
                "Important note. /tr Hello world$", "$", availableCommands);
        assertNotNull(res);
        assertEquals("tr", res.command);
        assertEquals("Hello world", res.prompt);
        assertEquals("Important note. ", res.preservedText);
        assertEquals("Important note. ".length(), res.indexStart);
    }

    @Test
    public void inlineCommand_matchesSlashSuffixSyntaxFromHowToUse() {
        InlineCommandParseResult res = InlineCommandParseResultFactory.parse(
                "Hello world /tr$", "$", availableCommands);
        assertNotNull(res);
        assertEquals("tr", res.command);
        assertEquals("Hello world", res.prompt);
        assertEquals("", res.preservedText);
        assertEquals(0, res.indexStart);
    }

    @Test
    public void inlineCommand_matchesBareSuffixSyntaxFromCommandCards() {
        InlineCommandParseResult res = InlineCommandParseResultFactory.parse(
                "Hello world short$", "$", availableCommands);
        assertNotNull(res);
        assertEquals("short", res.command);
        assertEquals("Hello world", res.prompt);
        assertEquals("", res.preservedText);
        assertEquals(0, res.indexStart);

        // User-added command originally saved with leading '/' still matches!
        InlineCommandParseResult customRes = InlineCommandParseResultFactory.parse(
                "Draft text custom$", "$", availableCommands);
        assertNotNull(customRes);
        assertEquals("custom", customRes.command);
        assertEquals("Draft text", customRes.prompt);
    }

    @Test
    public void inlineCommand_neverHijacksNormalEnglishWordsOrUrls() {
        assertNull(InlineCommandParseResultFactory.parse(
                "Can you explain quantum physics?$", "$", availableCommands));
        assertNull(InlineCommandParseResultFactory.parse(
                "How do I fix my Android phone?$", "$", availableCommands));
        assertNull(InlineCommandParseResultFactory.parse(
                "Please write python code for binary search$", "$", availableCommands));
        assertNull(InlineCommandParseResultFactory.parse(
                "Check https://github.com/example/code now$", "$", availableCommands));
        // Built-in 1-char 's' requires explicit '/s'
        assertNull(InlineCommandParseResultFactory.parse(
                "Hello s$", "$", availableCommands));
        assertNotNull(InlineCommandParseResultFactory.parse(
                "Android 15 /s$", "$", availableCommands));
    }

    @Test
    public void inlineAsk_preservesMultilinePrefixAndIgnoresUrlPaths() {
        InlineAskParseResult res = InlineAskParseResultFactory.parse(
                "Line 1\nLine 2: /ask What is 2+2?$", "$");
        assertNotNull(res);
        assertEquals("What is 2+2?", res.prompt);
        assertEquals("Line 1\nLine 2: ", res.preservedText);

        assertNull(InlineAskParseResultFactory.parse(
                "Visit https://example.com/ask today$", "$"));
    }

    @Test
    public void allPatternTypes_matchSingleAndMultilineTriggers() {
        // CommandAI ($)
        ParsePattern aiPattern = ParsePattern.createDefault(PatternType.CommandAI);
        ParseDirective aiDir = new ParseDirective(aiPattern.getPattern(), ParseResultFactory.of(PatternType.CommandAI));
        ParseResult aiRes = aiDir.parse("First line\nSecond line$");
        assertTrue(aiRes instanceof AIParseResult);
        assertEquals("First line\nSecond line", ((AIParseResult) aiRes).prompt);

        // CommandCustom (%cmd%)
        ParsePattern customPattern = ParsePattern.createDefault(PatternType.CommandCustom);
        ParseDirective customDir = new ParseDirective(customPattern.getPattern(), ParseResultFactory.of(PatternType.CommandCustom));
        ParseResult customRes = customDir.parse("Bonjour%tr%");
        assertTrue(customRes instanceof CommandParseResult);
        assertEquals("Bonjour", ((CommandParseResult) customRes).prompt);
        assertEquals("tr", ((CommandParseResult) customRes).command);

        // Settings (€)
        ParsePattern settingsPattern = ParsePattern.createDefault(PatternType.Settings);
        ParseDirective settingsDir = new ParseDirective(settingsPattern.getPattern(), ParseResultFactory.of(PatternType.Settings));
        assertTrue(settingsDir.parse("€") instanceof SettingsParseResult);

        // WebSearch (??)
        ParsePattern searchPattern = ParsePattern.createDefault(PatternType.WebSearch);
        ParseDirective searchDir = new ParseDirective(searchPattern.getPattern(), ParseResultFactory.of(PatternType.WebSearch));
        assertTrue(searchDir.parse("KGPT LSPosed??") instanceof WebSearchParseResult);

        // MediaDownloader (/down)
        ParsePattern downPattern = ParsePattern.createDefault(PatternType.MediaDownloader).withEnabled(true);
        assertTrue(downPattern.isEnabled());
        ParseDirective downDir = new ParseDirective(downPattern.getPattern(), ParseResultFactory.of(PatternType.MediaDownloader));
        assertTrue(downDir.parse("https://youtu.be/dQw4w9WgXcQ/down") instanceof MediaDownloaderParseResult);

        // Formatting (@, |, ~, _)
        for (PatternType fmtType : Arrays.asList(
                PatternType.FormatBold, PatternType.FormatItalic,
                PatternType.FormatCrossout, PatternType.FormatUnderline)) {
            ParsePattern p = ParsePattern.createDefault(fmtType);
            ParseDirective d = new ParseDirective(p.getPattern(), ParseResultFactory.of(fmtType));
            assertTrue(d.parse("hello" + fmtType.defaultSymbol) instanceof FormatParseResult);
        }

        // Custom trigger symbol round-trip
        String customSymRegex = PatternType.symbolToRegex("##", PatternType.CommandAI.groupCount);
        assertEquals("##", PatternType.regexToSymbol(customSymRegex));
    }

    @Test
    public void textActionCommands_supportsSlashTriggerAndPreventsPrematurePrefixMatch() {
        TextActionCommands.ParseResult slashRes = TextActionCommands.parse("Make this better /rephrase$", "$");
        assertNotNull(slashRes);
        assertEquals(TextAction.REPHRASE, slashRes.action);
        assertEquals("Make this better", slashRes.text);

        // "$tr" without trailing space waits because "$trans" / "$translate" share prefix "tr"
        assertNull(TextActionCommands.parse("Hello $tr", "#"));
        // "$tr " with trailing space fires TRANSLATE
        TextActionCommands.ParseResult trSpace = TextActionCommands.parse("Hello $tr ", "#");
        assertNotNull(trSpace);
        assertEquals(TextAction.TRANSLATE, trSpace.action);

        // "$translate" has no longer command sharing prefix -> fires immediately
        TextActionCommands.ParseResult fullTranslate = TextActionCommands.parse("Hello $translate", "#");
        assertNotNull(fullTranslate);
        assertEquals(TextAction.TRANSLATE, fullTranslate.action);
    }
}
