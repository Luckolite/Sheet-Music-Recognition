// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Recovers a captioned opening only when its count, both repeat edges and meter agree. */
final class CaptionedRepeatRecovery {
    record Ocr(CaptionedRepeatCountOcr.CropReader caption,
            CaptionedRepeatOpeningMeter.DigitReader digit) {}

    record Opening(CaptionedRepeatOwners.Repeat repeat, PlayingTechniqueDetector.Word caption,
            ScoreMeterChange meter) {}

    private CaptionedRepeatRecovery() {}

    static Opening prove(
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs, List<PrintedRepeatGlyphs.Mark> recognized,
            byte[] original, int width, int height, Ocr ocr) throws Exception {
        return prove(score, words, staffs, recognized, original, width, height, ocr, true);
    }

    private static Opening prove(
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs, List<PrintedRepeatGlyphs.Mark> recognized,
            byte[] original, int width, int height, Ocr ocr, boolean retry) throws Exception {
        if (ocr == null || original == null || words == null || staffs == null) return null;
        Opening accepted = null;
        for (var word : words) {
            boolean missingCount = word.text().strip().equalsIgnoreCase("PLAY");
            if (!missingCount && PrintedRepeatNavigation.playCount(word.text()) == 0) continue;
            var options = CaptionedRepeatOwners.prove(original, width, height, score.measures(), staffs,
                    word, recognized);
            if (options.isEmpty()) continue;
            var repeat = options.get(0);
            int boundary = repeat.start().boundary();
            if (boundary > 1 || repeat.end().boundary() - boundary < 2) continue;
            var caption = missingCount
                    ? CaptionedRepeatCountOcr.complete(word, width, height, ocr.caption()).orElse(null)
                    : word;
            if (caption == null) continue;
            var existing = score.meterChanges().stream().filter(m -> m.measureIndex() == boundary)
                    .distinct().toList();
            if (existing.size() > 1) continue;
            var meter = existing.isEmpty() ? CaptionedRepeatOpeningMeter.read(
                    original, width, height, boundary, repeat.start().x() * width,
                    repeat.staffCenter(), repeat.gap(), ocr.digit()).orElse(null)
                    : existing.get(0);
            if (meter == null) continue;
            if (accepted != null) {
                if (accepted.repeat().start().boundary() != repeat.start().boundary()
                        || accepted.repeat().end().boundary() != repeat.end().boundary()
                        || !accepted.meter().equals(meter)
                        || PrintedRepeatNavigation.playCount(accepted.caption().text())
                                != PrintedRepeatNavigation.playCount(caption.text())) return null;
                continue;
            }
            accepted = new Opening(repeat, caption, meter);
        }
        if (accepted != null || !retry) return accepted;
        var box = CaptionedRepeatOwners.openingBox(original, width, height, score.measures(), staffs, recognized);
        if (box == null) return null;
        var caption = CaptionedRepeatCountOcr.readOpening(box, width, height, ocr.caption());
        return caption == null ? null
                : prove(score, List.of(caption), staffs, recognized, original, width, height, ocr, false);
    }
}
