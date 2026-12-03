/*
 * Copyright (c) 2025 Amr Aldeeb @Eluea
 * GitHub: https://github.com/Eluea
 * Telegram: https://t.me/Eluea
 *
 * Licensed under the GPLv3.
 */
package tn.eluea.kgpt.text.parse.result;

import java.util.List;

import tn.eluea.kgpt.text.parse.PatternType;
import tn.eluea.kgpt.text.transform.format.ConversionMethod;

public interface ParseResultFactory {
    static ParseResultFactory of(PatternType type) {
        switch (type) {
            case CommandAI:
                return new AIParseResultFactory();
            case CommandCustom:
                return new CommandParseResultFactory();
            case WebSearch:
                return new WebSearchParseResultFactory();
            case MediaDownloader:
                return new MediaDownloaderParseResultFactory();
            case VisionFull:
                return new VisionParseResultFactory(PatternType.VisionFull);
            case VisionCrop:
                return new VisionParseResultFactory(PatternType.VisionCrop);
            case VisionGallery:
                return new VisionParseResultFactory(PatternType.VisionGallery);
            case FormatBold:
                return new FormatParseResultFactory(ConversionMethod.BOLD);
            case FormatItalic:
                return new FormatParseResultFactory(ConversionMethod.ITALIC);
            case FormatCrossout:
                return new FormatParseResultFactory(ConversionMethod.CROSSOUT);
            case FormatUnderline:
                return new FormatParseResultFactory(ConversionMethod.UNDERLINE);
            case Settings:
            default:
                return new SettingsParseResultFactory();
        }
    }

    ParseResult getParseResult(List<String> groups, int indexStart, int indexEnd);
}
