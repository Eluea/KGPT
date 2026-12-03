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
 * Factory producing {@link VisionParseResult} for VisionFull, VisionCrop, and VisionGallery.
 */
public class VisionParseResultFactory implements ParseResultFactory {

    private final PatternType type;

    public VisionParseResultFactory(PatternType type) {
        this.type = type;
    }

    @Override
    public ParseResult getParseResult(List<String> groups, int indexStart, int indexEnd) {
        String prompt = "";
        if (type.groupCount >= 1 && groups != null && groups.size() > 1 && groups.get(1) != null) {
            prompt = groups.get(1);
        }
        return new VisionParseResult(groups, indexStart, indexEnd, type, prompt);
    }
}
