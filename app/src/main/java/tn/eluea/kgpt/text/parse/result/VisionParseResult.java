/*
 * Copyright (c) 2026 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.text.parse.result;

import java.util.List;

import tn.eluea.kgpt.text.parse.PatternType;

/**
 * ParseResult emitted by {@link tn.eluea.kgpt.features.vision} triggers:
 * VisionFull (/vfull), VisionCrop (/vs), and VisionGallery (/vg).
 */
public class VisionParseResult extends ParseResult {

    public final PatternType type;
    public final String prompt;

    public VisionParseResult(List<String> groups, int indexStart, int indexEnd,
            PatternType type, String prompt) {
        super(groups, indexStart, indexEnd);
        this.type = type;
        this.prompt = prompt != null ? prompt.trim() : "";
    }
}
