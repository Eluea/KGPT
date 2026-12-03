/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.features.vision;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Smart bilingual (Arabic + English) intent classifier that determines whether a Gboard Vision
 * prompt should produce a TEXT answer (analysis, explanation, reply, translation, OCR) or an
 * IMAGE output (generate, draw, design, edit, sticker, wallpaper, remove/change visual elements).
 *
 * Designed as deterministic rule scoring first (0 extra API tokens), with optional ultra-light
 * Gemini Flash-Lite fallback when confidence is genuinely ambiguous.
 */
public final class VisionIntentClassifier {

    public enum OutputIntent {
        TEXT,
        IMAGE
    }

    public static final class Decision {
        public final OutputIntent intent;
        public final boolean confident;
        public final String matchedSignal;

        public Decision(OutputIntent intent, boolean confident, String matchedSignal) {
            this.intent = intent;
            this.confident = confident;
            this.matchedSignal = matchedSignal;
        }
    }

    private static final Pattern EN_IMAGE_STRONG = Pattern.compile(
            "\\b("
                    + "generate(\\s+an?)?\\s+(image|picture|photo|art|illustration|icon|logo|sticker|meme|avatar|wallpaper|poster|banner|diagram)"
                    + "|create(\\s+an?)?\\s+(image|picture|photo|art|illustration|icon|logo|sticker|meme|avatar|wallpaper|poster|diagram)"
                    + "|make(\\s+me)?(\\s+an?)?\\s+(image|picture|photo|sticker|logo|meme|wallpaper|icon|illustration|poster)"
                    + "|draw(\\s+me)?\\b"
                    + "|sketch(\\s+me)?\\b"
                    + "|paint(\\s+me)?\\b"
                    + "|illustrate\\b"
                    + "|render(\\s+an?)?\\s+(image|3d|scene|character|logo)"
                    + "|design(\\s+an?)?\\s+(logo|icon|poster|sticker|wallpaper|cover|thumbnail|card)"
                    + "|turn\\s+(this|it|me)\\s+into\\s+(an?\\s+)?(cartoon|anime|pixel|3d|sketch|oil\\s+painting|sticker)"
                    + "|change\\s+(the\\s+)?(background|color|style|sky|clothes|hair)\\b"
                    + "|replace\\s+(the\\s+)?(background|object|sky)\\b"
                    + "|remove\\s+(the\\s+)?(background|watermark|person|object|text)\\s+(from|in)\\b"
                    + "|edit\\s+(this\\s+)?(image|photo|picture|screenshot)\\b"
                    + "|photo\\s*realistic|pixel\\s+art|watercolor|oil\\s+painting|sticker\\s+of"
                    + ")\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern AR_IMAGE_STRONG = Pattern.compile(
            "("
                    + "(?:ارسم|رسم|ول[ّ]?د|توليد|انش[ئإ]|إنشاء|صم[ّ]?م|تصميم|تعديل|عد[ّ]?ل|لو[ّ]?ن|تلوين|حو[ّ]?ل|ازل|أزل|احذف)\\s+(?:لي\\s+)?"
                    + "(?:صورة|صوره|صور|رسمة|رسمه|ملصق|ستيكر|شعار|لوجو|لوقو|ايقونة|أيقونة|خلفية|بوستر|غلاف|كارتون|انمي|أنمي|شخصية|مشهد)"
                    + "|صورة\\s+(?:ل|عن|في|بالذكاء|واقعية|كرتونية|انمي|ثلاثية|3d)"
                    + "|ارسم(?:\\s+لي)?\\s+"
                    + "|تخيل\\s+صورة"
                    + "|اصنع\\s+(?:لي\\s+)?(?:صورة|شعار|ستيكر|ملصق|خلفية)"
                    + "|اجعل\\s+(?:الصورة|الخلفية|الشكل)"
                    + "|حول(?:ها|ه)?\\s+(?:الى|إلى)\\s+(?:كرتون|انمي|أنمي|رسمة|بيكسل|ستيكر|3d)"
                    + "|غي[ّ]?ر\\s+(?:الخلفية|خلفية|اللون|لون)"
                    + "|امسح\\s+(?:الخلفية|الشخص|النص\\s+من\\s+الصورة)"
                    + ")"
    );

    private static final Pattern TEXT_STRONG = Pattern.compile(
            "("
                    + "\\b(explain|summarize|summary|tldr|describe|translate|ocr|extract|read|what\\s+is|who\\s+is|why|how|solve|fix|debug|reply|answer|suggest\\s+(a\\s+)?reply|compare|list|analyze|check|verify|price|mean|meaning)\\b"
                    + "|(?:اشرح|شرح|لخص|ملخص|اوصف|وصف|ترجم|ترجمة|استخرج|اقرأ|اقرا|ايه\\s+ده|ما\\s+هذا|ما\\s+هو|ما\\s+هي|من\\s+هذا|لماذا|ليه|ازاي|كيف|حل|صلح|رد|اقترح\\s+رد|الرد\\s+المناسب|قارن|حلل|تحليل|معنى|كم\\s+سعر|فهمني|فهم)"
                    + ")",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern SOFT_VISUAL_NOUN = Pattern.compile(
            "("
                    + "\\b(image|picture|photo|wallpaper|sticker|logo|avatar|portrait|scene|illustration|meme)\\b"
                    + "|(?:صورة|صوره|ستيكر|ملصق|شعار|لوجو|خلفية|بوستر|رسمة)"
                    + ")",
            Pattern.CASE_INSENSITIVE
    );

    private VisionIntentClassifier() {
    }

    /**
     * Classifies prompt intent deterministically with 0 tokens.
     * If {@code decision.confident == false} and LLM fallback is enabled, caller may disambiguate.
     */
    public static Decision classifyDeterministic(String prompt) {
        if (prompt == null || prompt.trim().isEmpty()) {
            return new Decision(OutputIntent.TEXT, true, "empty_prompt_defaults_text");
        }
        String trimmed = prompt.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);

        boolean enImg = EN_IMAGE_STRONG.matcher(lower).find();
        boolean arImg = AR_IMAGE_STRONG.matcher(trimmed).find();
        boolean textStrong = TEXT_STRONG.matcher(lower).find() || trimmed.contains("؟") || trimmed.endsWith("?");

        if ((enImg || arImg) && !textStrong) {
            return new Decision(OutputIntent.IMAGE, true, enImg ? "en_image_verb" : "ar_image_verb");
        }

        // Handle explicit phrases like "what is in this image?" vs "create an image explaining X"
        if ((enImg || arImg) && textStrong) {
            if (lower.startsWith("what") || lower.startsWith("explain") || lower.startsWith("describe")
                    || lower.startsWith("translate") || lower.startsWith("summarize")
                    || trimmed.startsWith("اشرح") || trimmed.startsWith("ما ") || trimmed.startsWith("ترجم")
                    || trimmed.startsWith("لخص") || trimmed.startsWith("اوصف") || trimmed.endsWith("?")
                    || trimmed.endsWith("؟")) {
                return new Decision(OutputIntent.TEXT, false, "question_with_image_noun");
            }
            return new Decision(OutputIntent.IMAGE, false, "mixed_create_and_text_signals");
        }

        if (textStrong) {
            return new Decision(OutputIntent.TEXT, true, "text_analysis_verb_or_question");
        }

        // Bare noun phrases like "cat wearing sunglasses" or "سيارة رياضية حمراء" when mentioning style/visual cues
        if (SOFT_VISUAL_NOUN.matcher(trimmed).find()) {
            return new Decision(OutputIntent.IMAGE, false, "soft_visual_noun_ambiguous");
        }

        return new Decision(OutputIntent.TEXT, false, "unmarked_general_prompt");
    }

    private static final Pattern SCREENSHOT_REF_PATTERN = Pattern.compile(
            "("
                    + "\\b(this|these|that|those|screen|screenshot|image|picture|photo|shown|above|below|here|same|similar|like\\s+this|based\\s+on|from\\s+this|edit|modify|change|remove|erase|replace|restyle|transform|colorize|upscale|make\\s+it|turn\\s+it|on\\s+screen|in\\s+the\\s+(?:photo|image|picture|screen))\\b"
                    + "|(?:هذه|هذا|دي|ده|دا|دول|هؤلاء|مثل\\s*(?:هذ|هذه|هذا)|زي\\s*(?:دي|ده|دا|كدا|كده)|الشاش|الاسكرين|الصور|الصوره|اللقط|الموجود|المعروض|هنا|امام|قدام|عدل|عدّل|غير|غيّر|بدل|شيل|ازل|أزل|احذف|امسح|حول|حوّل|لوّن|اعكس|نفس\\s+ال|تشبه|مماثل)"
                    + ")",
            Pattern.CASE_INSENSITIVE
    );

    /**
     * Returns true only when an image generation prompt explicitly references something on screen
     * (deictic pronouns, edit verbs, "like this", "in the screenshot", etc.).
     */
    public static boolean needsScreenshotReference(String prompt) {
        if (prompt == null || prompt.trim().isEmpty()) {
            return false;
        }
        return SCREENSHOT_REF_PATTERN.matcher(prompt.trim()).find();
    }

    /**
     * Resolves an explicit output aspect ratio from the prompt, defaulting to standalone square 1:1.
     */
    public static String resolveAspectRatio(String prompt) {
        if (prompt == null || prompt.trim().isEmpty()) {
            return "1:1";
        }
        String lower = prompt.trim().toLowerCase(Locale.ROOT);
        if (lower.contains("21:9") || lower.contains("ultrawide") || lower.contains("سينمائي")) {
            return "21:9";
        }
        if (lower.contains("16:9") || lower.contains("widescreen") || lower.contains("landscape")
                || lower.contains("thumbnail") || lower.contains("banner")
                || lower.contains("عريض") || lower.contains("عرضي") || lower.contains("أفقي")
                || lower.contains("افقي") || lower.contains("بانر") || lower.contains("يوتيوب")) {
            return "16:9";
        }
        if (lower.contains("9:16") || lower.contains("vertical") || lower.contains("portrait")
                || lower.contains("story") || lower.contains("reel") || lower.contains("tiktok")
                || lower.contains("shorts") || lower.contains("طولي") || lower.contains("عمودي")
                || lower.contains("ستوري") || lower.contains("ريلز")
                || lower.contains("خلفية هاتف") || lower.contains("خلفية موبايل")
                || lower.contains("خلفيه هاتف") || lower.contains("خلفيه موبايل")) {
            return "9:16";
        }
        if (lower.contains("4:3")) {
            return "4:3";
        }
        if (lower.contains("3:4")) {
            return "3:4";
        }
        if (lower.contains("3:2")) {
            return "3:2";
        }
        if (lower.contains("2:3")) {
            return "2:3";
        }
        if (lower.contains("4:5")) {
            return "4:5";
        }
        if (lower.contains("5:4")) {
            return "5:4";
        }
        return "1:1";
    }
}
