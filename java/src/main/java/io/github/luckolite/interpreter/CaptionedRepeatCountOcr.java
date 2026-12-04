// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Locale;
import java.util.ArrayList;
import java.util.Optional;
import java.util.regex.Pattern;

/** A bounded OCR retry for a PLAY label that lost its count on a proved repeat row. */
final class CaptionedRepeatCountOcr {
    private static final Pattern COUNT = Pattern.compile("([1-9][0-9]{0,2})\\s*(?:x|times)",
            Pattern.CASE_INSENSITIVE);

    interface CropReader {
        OcrText read(int left, int top, int right, int bottom, int scale) throws Exception;
    }

    private CaptionedRepeatCountOcr() {}

    static PlayingTechniqueDetector.Word readOpening(CaptionedRepeatOwners.OpeningBox box,
            int width, int height, CropReader reader) throws Exception {
        int scale = 3;
        var text = reader.read(box.left(), box.top(), box.right(), box.bottom(), scale);
        var cues = new ArrayList<OcrText.Line>();
        var suffixes = new ArrayList<OcrText.Line>();
        for (var block : text.blocks()) for (var line : block.lines()) {
            var bounds = line.box();
            if (bounds == null || bounds.left < 0 || bounds.top < 0
                    || bounds.right > (box.right() - box.left()) * scale
                    || bounds.bottom > (box.bottom() - box.top()) * scale) continue;
            String value = line.text().strip().toUpperCase(Locale.ROOT);
            if (PrintedRepeatNavigation.playCount(value) != 0)
                return pageWord(value, bounds, box, width, height, scale);
            // Handwriting can close the upper counter poorly enough for OCR to read P as F.
            // Accept that alias only with a separate aligned count inside a proved repeat frame.
            if (value.equals("PLAY") || value.equals("FLAY")) cues.add(line);
            if (COUNT.matcher(value).matches()) suffixes.add(line);
        }
        PlayingTechniqueDetector.Word candidate = null;
        for (var cue : cues) for (var suffix : suffixes) {
            var a = cue.box();
            var b = suffix.box();
            if (b.left < a.exactCenterX() || b.right <= a.right
                    || Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top) < Math.min(a.height(), b.height()) * .5f)
                continue;
            String complete = "PLAY " + suffix.text().strip();
            if (PrintedRepeatNavigation.playCount(complete) == 0 || candidate != null) return null;
            candidate = pageWord(complete, new OcrText.Box(a.left, Math.min(a.top, b.top),
                    b.right, Math.max(a.bottom, b.bottom)), box, width, height, scale);
        }
        return candidate;
    }

    private static PlayingTechniqueDetector.Word pageWord(String text, OcrText.Box bounds,
            CaptionedRepeatOwners.OpeningBox box, int width, int height, int scale) {
        return new PlayingTechniqueDetector.Word(text, (box.left() + bounds.left / (float) scale) / width,
                (box.top() + bounds.top / (float) scale) / height,
                (box.left() + bounds.right / (float) scale) / width,
                (box.top() + bounds.bottom / (float) scale) / height);
    }

    static Optional<PlayingTechniqueDetector.Word> complete(
            PlayingTechniqueDetector.Word partial, int width, int height, CropReader reader) throws Exception {
        if (width <= 0 || height <= 0 || !"PLAY".equals(partial.text().strip().toUpperCase(Locale.ROOT))
                || partial.left() < 0 || partial.right() > 1 || partial.top() < 0 || partial.bottom() > 1)
            return Optional.empty();
        float boxWidth = (partial.right() - partial.left()) * width;
        float boxHeight = (partial.bottom() - partial.top()) * height;
        if (boxWidth < 12 || boxHeight < 8 || boxWidth > width * .22f || boxHeight > height * .045f)
            return Optional.empty();
        int left = Math.max(0, Math.round(partial.left() * width - .07f * boxWidth));
        int right = Math.min(width, Math.round(partial.right() * width + .047f * boxWidth));
        int top = Math.max(0, Math.round(partial.top() * height - .12f * boxHeight));
        int bottom = Math.min(height, Math.round(partial.bottom() * height - .077f * boxHeight));
        int scale = 3;
        var result = reader.read(left, top, right, bottom, scale);
        String countText = "";
        int count = 0;
        int cropWidth = (right - left) * scale, cropHeight = (bottom - top) * scale;
        for (var block : result.blocks()) for (var line : block.lines()) {
            var box = line.box();
            if (box == null || box.left < 0 || box.right > cropWidth || box.top < 0 || box.bottom > cropHeight
                    || box.width() <= 0 || box.height() <= 0 || box.exactCenterX() < cropWidth * .57f)
                continue;
            var match = COUNT.matcher(line.text().strip());
            if (!match.matches()) continue;
            int proposed = Integer.parseInt(match.group(1));
            if (proposed < 2 || proposed > 128) continue;
            if (count != 0 && proposed != count) return Optional.empty();
            count = proposed;
            countText = line.text().strip();
        }
        if (count == 0) return Optional.empty();
        return Optional.of(new PlayingTechniqueDetector.Word(partial.text() + " " + countText,
                partial.left(), partial.top(), partial.right(), partial.bottom(), partial.admission()));
    }
}
