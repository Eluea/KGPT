package tn.eluea.kgpt.features.vision;

import org.junit.Test;

import static org.junit.Assert.*;

public class VisionIntentClassifierTest {

    @Test
    public void classifiesEnglishImagePromptsConfidently() {
        assertEquals(VisionIntentClassifier.OutputIntent.IMAGE,
                VisionIntentClassifier.classifyDeterministic("generate an image of a cyberpunk cat").intent);
        assertTrue(VisionIntentClassifier.classifyDeterministic("generate an image of a cyberpunk cat").confident);

        assertEquals(VisionIntentClassifier.OutputIntent.IMAGE,
                VisionIntentClassifier.classifyDeterministic("make me a sticker of this").intent);
        assertEquals(VisionIntentClassifier.OutputIntent.IMAGE,
                VisionIntentClassifier.classifyDeterministic("draw a sunset beach").intent);
        assertEquals(VisionIntentClassifier.OutputIntent.IMAGE,
                VisionIntentClassifier.classifyDeterministic("remove the background from this photo").intent);
    }

    @Test
    public void classifiesArabicImagePromptsConfidently() {
        VisionIntentClassifier.Decision d1 = VisionIntentClassifier.classifyDeterministic("ارسم لي قطة لابسة نظارة شمس");
        assertEquals(VisionIntentClassifier.OutputIntent.IMAGE, d1.intent);
        assertTrue(d1.confident);

        VisionIntentClassifier.Decision d2 = VisionIntentClassifier.classifyDeterministic("ولّد صورة لمدينة مستقبلية");
        assertEquals(VisionIntentClassifier.OutputIntent.IMAGE, d2.intent);
        assertTrue(d2.confident);

        VisionIntentClassifier.Decision d3 = VisionIntentClassifier.classifyDeterministic("غير الخلفية الى غابة ليلية");
        assertEquals(VisionIntentClassifier.OutputIntent.IMAGE, d3.intent);
        assertTrue(d3.confident);
    }

    @Test
    public void classifiesEnglishAndArabicTextQuestionsConfidently() {
        VisionIntentClassifier.Decision en = VisionIntentClassifier.classifyDeterministic("explain this stack trace error");
        assertEquals(VisionIntentClassifier.OutputIntent.TEXT, en.intent);
        assertTrue(en.confident);

        VisionIntentClassifier.Decision ar = VisionIntentClassifier.classifyDeterministic("اشرح هذه الشاشة باختصار");
        assertEquals(VisionIntentClassifier.OutputIntent.TEXT, ar.intent);
        assertTrue(ar.confident);

        VisionIntentClassifier.Decision tr = VisionIntentClassifier.classifyDeterministic("ترجم الرسالة دي للعربي");
        assertEquals(VisionIntentClassifier.OutputIntent.TEXT, tr.intent);
        assertTrue(tr.confident);

        VisionIntentClassifier.Decision empty = VisionIntentClassifier.classifyDeterministic("");
        assertEquals(VisionIntentClassifier.OutputIntent.TEXT, empty.intent);
        assertTrue(empty.confident);
    }

    @Test
    public void marksMixedOrBareNounPromptsAmbiguousForRouterFallback() {
        VisionIntentClassifier.Decision questionAboutImage =
                VisionIntentClassifier.classifyDeterministic("what is written in this picture?");
        assertEquals(VisionIntentClassifier.OutputIntent.TEXT, questionAboutImage.intent);

        VisionIntentClassifier.Decision barePrompt =
                VisionIntentClassifier.classifyDeterministic("neon robot");
        assertFalse(barePrompt.confident);
    }

    @Test
    public void detectsScreenshotReferenceAndAspectRatioCleanly() {
        assertFalse(VisionIntentClassifier.needsScreenshotReference("draw a desert fox under starry sky"));
        assertFalse(VisionIntentClassifier.needsScreenshotReference("ارسم غزالة في الغابة"));
        assertTrue(VisionIntentClassifier.needsScreenshotReference("قم بتوليد لون حشرة مثل هذه تقف على انف غزالة"));
        assertTrue(VisionIntentClassifier.needsScreenshotReference("edit this photo background"));

        assertEquals("1:1", VisionIntentClassifier.resolveAspectRatio("draw a desert fox"));
        assertEquals("16:9", VisionIntentClassifier.resolveAspectRatio("صورة بانر عرضي لغروب الشمس"));
        assertEquals("9:16", VisionIntentClassifier.resolveAspectRatio("wallpaper vertical 9:16 neon city"));
    }
}
