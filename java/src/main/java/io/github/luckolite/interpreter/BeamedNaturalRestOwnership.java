// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** Resolves an accidental mistaken for a quarter rest between two up-beamed notes. */
final class BeamedNaturalRestOwnership {
    private BeamedNaturalRestOwnership() {}

    static List<ScoreRestEvent> remove(List<ScoreRestEvent> rests, List<ScoreNoteEvent> notes,
            List<MeasureRegion> measures, byte[] labels, byte[] gray, byte[] source, int width, int height) {
        if (rests.isEmpty() || labels == null || gray == null || source == null || source == gray
                || labels.length != gray.length || gray.length != source.length
                || gray.length != (long) width * height) return rests;
        ArrayList<ScoreRestEvent> kept = null;
        for (int i = 0; i < rests.size(); i++) {
            var rest = rests.get(i);
            int measure = rest.measureIndex();
            if (rest.staffCount() == 2 && !rest.isFullMeasure() && measure >= 0 && measure < measures.size()
                    && beamedNaturalOwnsQuarterAlias(rest, notes, measures.get(measure),
                            labels, gray, source, width, height)) {
                if (kept == null) kept = new ArrayList<>(rests.subList(0, i));
            } else if (kept != null) {
                kept.add(rest);
            }
        }
        return kept == null ? rests : List.copyOf(kept);
    }

    private static boolean beamedNaturalOwnsQuarterAlias(ScoreRestEvent rest, List<ScoreNoteEvent> notes,
            MeasureRegion bar, byte[] labels, byte[] gray, byte[] source, int width, int height) {
        float gap = (bar.bottom() - bar.top()) * height / 18f;
        float ry = rest.pageY() * height;
        if (rest.kind() != ScoreRestEvent.Kind.LITERAL || rest.staffIndex() != 0 || rest.durationBeats() != 1
                || gap < 10 || gap > 27 || rest.pageHeight() * height < gap * 2.35f
                || rest.pageHeight() * height > gap * 3.15f) return false;
        float rx = x(bar, rest.positionInMeasure(), width);
        ScoreNoteEvent before = null, after = null;
        for (var note : notes) {
            if (note.measureIndex() != rest.measureIndex() || note.staffIndex() != rest.staffIndex()) continue;
            if (note.positionInMeasure() < rest.positionInMeasure()
                    && (before == null || note.positionInMeasure() > before.positionInMeasure())) before = note;
            if (note.positionInMeasure() > rest.positionInMeasure()
                    && (after == null || note.positionInMeasure() < after.positionInMeasure())) after = note;
        }
        if (before == null || after == null || before.beamCount() != 1 || after.beamCount() != 1
                || after.writtenAccidental() != ScoreNoteEvent.ACCIDENTAL_NATURAL) return false;
        float left = x(bar, before.positionInMeasure(), width);
        float right = x(bar, after.positionInMeasure(), width);
        float ay = after.pageY() * height;
        if (rx - left < gap * 1.20f || rx - left > gap * 2.35f
                || right - rx < gap * .85f || right - rx > gap * 1.40f
                || Math.abs(ay - ry) > gap * .31f) return false;
        var frame = PrintedDirectionStaff.printedRules(gray, width, height, right, ay + gap, gap);
        if (frame == null) return false;
        float g = frame[1];
        int first = Math.max(0, Math.round(rx - .53f * g));
        int last = Math.min(width - 1, Math.round(rx + .53f * g));
        int top = Math.max(0, Math.round(ry - 1.65f * g));
        int bottom = Math.min(height - 1, Math.round(ry + 1.65f * g));
        int minX = width, maxX = -1, minY = height, maxY = -1;
        for (int y = top; y <= bottom; y++) {
            for (int x = first; x <= last; x++) {
                if (labels[y * width + x] != OmrMeasurePostProcessor.CLEF_OR_KEY) continue;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
            }
        }
        if (maxX < minX || !OmrScoreInterpreter.provesLongNaturalInk(
                gray, source, width, height, minX, maxX, minY, maxY, ay, g)) return false;
        return PrintedTupletBeamOwner.connectedHeads(
                    gray, width, height, left, before.pageY() * height, right, ay, g, 1)
                && PrintedTupletBeamOwner.connectedHeads(
                    source, width, height, left, before.pageY() * height, right, ay, g, 1);
    }

    private static float x(MeasureRegion bar, float position, int width) {
        return (bar.left() + position * (bar.right() - bar.left())) * width;
    }
}
