// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Recover matching compound time signatures from the local rails of both staves. */
final class PairedCompoundMeter {
    private PairedCompoundMeter() {}

    static ScoreMeterChange read(MeterChangeDetector.Crop seed, byte[] labels, byte[] gray,
            int width, int height, int measure, List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        float center = (seed.left() + seed.right()) * .5f;
        var bar = measures.get(measure);
        // Page-wide rail estimates can be slightly wider than the local printed staff.
        float gap = seed.gap() * .95f;
        float edge = bar.left() * width;
        if (gap < 10 || Math.abs(center - edge) > gap * 2.3f
                || seed.right() - seed.left() < gap * 1.25f
                || seed.right() - seed.left() > gap * 2.4f) return null;
        var first = new ScoreNoteEvent[2];
        for (var note : notes) {
            if (note.measureIndex() != measure || note.staffCount() != 2
                    || note.kind() != ScoreNoteEvent.Kind.PITCHED || note.crossStaffBeam()) continue;
            int staff = note.staffIndex();
            if (first[staff] == null || note.positionInMeasure() < first[staff].positionInMeasure())
                first[staff] = note;
        }
        var upper = crop(center, gap, first[0], bar, gray, width, height);
        var lower = crop(center, gap, first[1], bar, gray, width, height);
        if (upper == null || lower == null || Math.abs(upper.gap() - lower.gap()) > gap * .08f
                || lower.firstLine() - upper.firstLine() < gap * 6
                || lower.firstLine() - upper.firstLine() > gap * 15
                || Math.min(Math.abs(seed.firstLine() - lower.firstLine()),
                            Math.abs(seed.firstLine() - upper.firstLine())) > gap * .7f)
            return null;
        var a = readCopy(upper, labels, gray, width, height, measure, measures, notes);
        var b = readCopy(lower, labels, gray, width, height, measure, measures, notes);
        return a == b && a > 0 ? new ScoreMeterChange(measure, a, 8) : null;
    }

    private static MeterChangeDetector.Crop crop(float center, float gap, ScoreNoteEvent first,
            MeasureRegion bar, byte[] gray, int width, int height) {
        if (first == null || first.pageY() <= 0) return null;
        float x = (bar.left() + first.positionInMeasure() * (bar.right() - bar.left())) * width;
        if (x - center < gap * 1.15f || x - center > gap * 10) return null;
        float hint = first.pageY() * height + first.staffStep() * gap * .5f;
        var rails = PrintedDirectionStaff.printedRules(gray, width, height, center, hint, gap);
        if (rails == null || Math.abs(rails[0] - hint) > gap * .65f
                || Math.abs(rails[1] - gap) > gap * .12f) return null;
        float railGap = rails[1];
        int top = Math.round(rails[0] - 4 * railGap);
        int left = Math.max(0, Math.round(center - railGap * .92f));
        int right = Math.min(width, Math.round(center + railGap * .92f));
        return new MeterChangeDetector.Crop(left, Math.max(0, Math.round(top - .3f * railGap)),
                right, Math.min(height, Math.round(rails[0] + .3f * railGap)), top, railGap);
    }

    private static int readCopy(MeterChangeDetector.Crop crop, byte[] labels, byte[] gray, int width,
            int height, int measure, List<MeasureRegion> measures, List<ScoreNoteEvent> notes) {
        if (MeterChangeDetector.followingMeasure(crop, width, height, measures) != measure
                || !MeterChangeDetector.precedesNotes(crop, labels, gray, width, height, measure, measures, notes))
            return 0;
        var font = MeterFontMatcher.readCrop(gray, width, height, crop);
        if (Boolean.getBoolean("meter.probe")) System.out.println("pair " + crop + " " + font);
        if (Math.min(font.topScore(), font.bottomScore()) < .84f) return 0;
        return switch (font.text()) {
            case "6/8" -> 6;
            case "9/8" -> 9;
            default -> 0;
        };
    }
}
