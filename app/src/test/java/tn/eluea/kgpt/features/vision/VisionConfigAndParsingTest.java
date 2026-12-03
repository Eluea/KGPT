package tn.eluea.kgpt.features.vision;

import org.junit.Test;

import java.util.List;

import tn.eluea.kgpt.text.TextParser;
import tn.eluea.kgpt.text.parse.ParsePattern;
import tn.eluea.kgpt.text.parse.PatternType;
import tn.eluea.kgpt.text.parse.result.ParseResult;
import tn.eluea.kgpt.text.parse.result.VisionParseResult;

import static org.junit.Assert.*;

public class VisionConfigAndParsingTest {

    @Test
    public void explicitResolutionOverridesAlwaysWin() {
        assertEquals("low", VisionConfig.resolveEffectiveResolution("low", "analyze this giant code table", false));
        assertEquals("medium", VisionConfig.resolveEffectiveResolution("medium", "what is this", true));
        assertEquals("high", VisionConfig.resolveEffectiveResolution("high", "", true));
    }

    @Test
    public void autoResolutionAdaptsToComplexityAndCrop() {
        assertEquals("high", VisionConfig.resolveEffectiveResolution("auto", "extract exact numbers from this invoice table", false));
        assertEquals("high", VisionConfig.resolveEffectiveResolution("auto", "اقرأ الكود والخطأ بالكامل في هذه الفاتورة الطويلة جداً لكي أصلح المشكلة في التطبيق", false));
        assertEquals("low", VisionConfig.resolveEffectiveResolution("auto", "summarize", true));
        assertEquals("low", VisionConfig.resolveEffectiveResolution("auto", "لخص", true));
    }

    @Test
    public void autoThinkingLevelAdaptsCleanly() {
        assertEquals("minimal", VisionConfig.resolveEffectiveThinkingLevel("auto", "low", "what color is it"));
        assertEquals("low", VisionConfig.resolveEffectiveThinkingLevel("auto", "high", "read table"));
        assertEquals("low", VisionConfig.resolveEffectiveThinkingLevel("auto", "medium", "solve this math"));
        assertEquals("medium", VisionConfig.resolveEffectiveThinkingLevel("medium", "low", "hi"));
    }

    @Test
    public void patternSymbolRoundTripWorksForVisionTriggers() {
        String fullRegex = PatternType.symbolToRegex("!full", PatternType.VisionFull.groupCount);
        assertNotNull(fullRegex);
        assertEquals("!full", PatternType.regexToSymbol(fullRegex));

        String cropRegex = PatternType.symbolToRegex("@crop", PatternType.VisionCrop.groupCount);
        assertNotNull(cropRegex);
        assertEquals("@crop", PatternType.regexToSymbol(cropRegex));

        String galRegex = PatternType.symbolToRegex("#gal", PatternType.VisionGallery.groupCount);
        assertNotNull(galRegex);
        assertEquals("#gal", PatternType.regexToSymbol(galRegex));
    }

    @Test
    public void textParserMatchesPromptedAndBareVisionTriggers() {
        TextParser parser = new TextParser(ParsePattern.decode("[]"));

        String s1 = "explain this chart /vfull";
        ParseResult r1 = parser.parse(s1, s1.length());
        assertTrue(r1 instanceof VisionParseResult);
        assertEquals(PatternType.VisionFull, ((VisionParseResult) r1).type);
        assertEquals("explain this chart", ((VisionParseResult) r1).prompt);

        String s2 = "/vfull";
        ParseResult r2 = parser.parse(s2, s2.length());
        assertTrue(r2 instanceof VisionParseResult);
        assertEquals(PatternType.VisionFull, ((VisionParseResult) r2).type);
        assertEquals("", ((VisionParseResult) r2).prompt);

        String s3 = "اقترح رد مناسب /vs";
        ParseResult r3 = parser.parse(s3, s3.length());
        assertTrue(r3 instanceof VisionParseResult);
        assertEquals(PatternType.VisionCrop, ((VisionParseResult) r3).type);
        assertEquals("اقترح رد مناسب", ((VisionParseResult) r3).prompt);

        String s4 = "/vs";
        ParseResult r4 = parser.parse(s4, s4.length());
        assertTrue(r4 instanceof VisionParseResult);
        assertEquals(PatternType.VisionCrop, ((VisionParseResult) r4).type);
        assertEquals("", ((VisionParseResult) r4).prompt);
        assertEquals(0, r4.indexStart);
        assertEquals(3, r4.indexEnd);

        String sMultiline = "Line 1\nLine 2 /vs";
        ParseResult rMulti = parser.parse(sMultiline, sMultiline.length());
        assertTrue(rMulti instanceof VisionParseResult);
        assertEquals(PatternType.VisionCrop, ((VisionParseResult) rMulti).type);
        assertEquals("Line 1\nLine 2", ((VisionParseResult) rMulti).prompt);
        assertEquals(0, rMulti.indexStart);

        String s5 = "/vg";
        ParseResult r5 = parser.parse(s5, s5.length());
        assertTrue(r5 instanceof VisionParseResult);
        assertEquals(PatternType.VisionGallery, ((VisionParseResult) r5).type);
    }

    @Test
    public void decodeLegacyPatternsAutoAppendsEnabledVisionDefaults() {
        String legacyJson = "[{\"name\":\"Settings\",\"pattern\":\"€$\"}]";
        List<ParsePattern> decoded = ParsePattern.decode(legacyJson);
        boolean hasFull = false;
        boolean hasCrop = false;
        boolean hasGal = false;
        for (ParsePattern p : decoded) {
            if (p.getType() == PatternType.VisionFull && p.isEnabled()) hasFull = true;
            if (p.getType() == PatternType.VisionCrop && p.isEnabled()) hasCrop = true;
            if (p.getType() == PatternType.VisionGallery && p.isEnabled()) hasGal = true;
        }
        assertTrue(hasFull);
        assertTrue(hasCrop);
        assertTrue(hasGal);
    }

    @Test
    public void longArabicPromptWithVisionCropParsesCleanly() {
        TextParser parser = new TextParser(ParsePattern.decode("[]"));
        String arabic = "ما نوع الحشرة التي في الصورة و ما الالوان التي تتكون منها /vs";
        ParseResult r = parser.parse(arabic, arabic.length());
        assertTrue(r instanceof VisionParseResult);
        assertEquals(PatternType.VisionCrop, ((VisionParseResult) r).type);
        assertEquals("ما نوع الحشرة التي في الصورة و ما الالوان التي تتكون منها",
                ((VisionParseResult) r).prompt.trim());
    }
}
