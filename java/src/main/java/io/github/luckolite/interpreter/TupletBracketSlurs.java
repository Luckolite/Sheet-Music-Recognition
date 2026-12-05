// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reconnects a proved phrase where a tuplet bracket owns the crossing column. */
final class TupletBracketSlurs {
    private TupletBracketSlurs() {}

    static ScorePageInterpretation recover(ScorePageInterpretation score, int page,
            byte[] original, byte[] prepared, byte[] labels, int width, int height) {
        if (page < 0 || original == null || original == prepared || prepared == null || labels == null
                || original.length != (long) width * height || prepared.length != original.length
                || labels.length != original.length) return score;
        ScoreMeterChange opening = null;
        for (var change : score.meterChanges()) if (change.measureIndex() == 0) opening = change;
        if (opening == null) return score;
        var source = score.slurSource();
        var spans = new ArrayList<>(source.spans());
        var notes = score.notes();
        if (notes.stream().noneMatch(n -> n.tupletDivisor() == 3
                && n.beamCount() == 0 && n.unbeamedDurationBeats() == 1f)) return score;
        var meter = new ScoreMeterMap(opening.quarterBeats(), score.meterChanges());
        var pitches = new HashMap<Integer, Integer>();
        for (int i = 0; i < notes.size(); i++) pitches.put(i, ScoreTiePitchGuard.midi(notes.get(i), score.keyChanges()));
        var heads = PrintedSlurContext.heads(notes, score.measures(),
                ScorePlacementMap.resolveWritten(notes, meter), meter, Map.of(), pitches, width, height);
        int remaining = 12;
        for (int i = 0; i + 6 < heads.size(); i++) {
            var a = heads.get(i);
            var b = heads.get(i + 6);
            var first = notes.get(a.owner());
            if (b.owner() != a.owner() + 6 || !phraseHeads(heads.subList(i, i + 7), notes)
                    || a.soundingPitch() < 0 || b.soundingPitch() < 0 || a.soundingPitch() == b.soundingPitch())
                continue;
            var start = source.noteOrigins().get(a.owner()).orElse(null);
            var end = source.noteOrigins().get(b.owner()).orElse(null);
            if (start == null || end == null || start.pageIndex() != page || end.pageIndex() != page
                    || start.noteIndex() != a.owner() || end.noteIndex() != b.owner()
                    || spans.stream().anyMatch(s -> s.start().equals(start) && s.end().equals(end))) continue;
            var bar = score.measures().get(first.measureIndex());
            float gap = (bar.bottom() - bar.top()) * height / 8.5f;
            float span = b.x() - a.x();
            if (gap < 11 || gap > 24 || span < gap * 16 || span > gap * 28) continue;
            int left = Math.round(a.x() - gap * .8f), right = Math.round(b.x() + gap * .8f);
            int top = Math.round(Math.min(a.y(), b.y()) - gap * 4.7f);
            int bottom = Math.round(Math.max(a.y(), b.y()) - gap * .5f);
            if (left < 0 || right >= width || top < 0 || bottom >= height || top >= bottom) continue;
            if (remaining-- == 0) break;
            float floorA = a.y() + first.staffStep() * gap * .5f;
            float floorB = b.y() + notes.get(b.owner()).staffStep() * gap * .5f;
            var track = verifiedStaff(original, prepared, width, height, a.x(), span, floorA, floorB, gap);
            if (track == null) continue;
            var midpoint = heads.get(i + 4);
            var raw = read(original, labels, width, left, top, right, bottom, a, b, midpoint, track, gap);
            if (raw == null) continue;
            var ready = read(prepared, labels, width, left, top, right, bottom, a, b, midpoint, track, gap);
            if (!OuterRuleSlurInk.sameStroke(raw, ready)) continue;
            String id = "printed-page-" + page + "-tuplet-bracket-" + a.owner();
            var lane = heads.subList(Math.max(0, i - 1), Math.min(heads.size(), i + 8));
            var originalBinding = PrintedSlurOwners.resolvePixelCells(id, page, raw, lane,
                    Set.of(), original, width, height, track).span().orElse(null);
            var preparedBinding = PrintedSlurOwners.resolvePixelCells(id, page, ready, lane,
                    Set.of(), prepared, width, height, track).span().orElse(null);
            if (matches(originalBinding, start, end) && matches(preparedBinding, start, end))
                spans.add(originalBinding);
        }
        if (spans.size() == source.spans().size()) return score;
        var recovered = spans.subList(source.spans().size(), spans.size());
        var pending = source.candidates().stream()
                .filter(c -> recovered.stream().noneMatch(s -> matches(s, c.start(), c.end()))).toList();
        return score.withSlurSource(new ScoreSlurSource(spans, source.noteOrigins(), pending))
                .withClockContextSource(score.clockContextSource());
    }

    private static boolean phraseHeads(List<PrintedSlurOwners.Head> row, List<ScoreNoteEvent> notes) {
        var first = notes.get(row.get(0).owner());
        if (first.tupletDivisor() != 1 || first.unbeamedDurationBeats() != 2f) return false;
        for (int i = 0; i < row.size(); i++) {
            var head = row.get(i);
            var note = notes.get(head.owner());
            if (head.grace() || head.staffCount() != 1 || head.voice() != row.get(0).voice()
                    || note.measureIndex() != first.measureIndex() || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || note.crossStaffBeam() || note.beamCount() != 0 || note.stemDirection() != -1
                    || note.augmentationDots() != 0 || i == row.size() - 1 && note.tiedFromPrevious())
                return false;
            if (i > 0 && (row.get(i - 1).attack() >= head.attack() || row.get(i - 1).x() >= head.x()
                    || note.tupletDivisor() != 3 || note.tupletNormalNotes() != 2
                    || note.unbeamedDurationBeats() != 1f)) return false;
        }
        return true;
    }

    private static StaffPitchTrack verifiedStaff(byte[] raw, byte[] ready, int width, int height,
            float left, float span, float floorA, float floorB, float gap) {
        var samples = new ArrayList<float[]>();
        for (int i = -1; i <= 9; i++) {
            float t = i / 8f, x = left + t * span, hint = floorA + t * (floorB - floorA);
            var a = PrintedDirectionStaff.printedRules(raw, width, height, x, hint, gap);
            if (a == null) continue;
            var b = PrintedDirectionStaff.printedRules(ready, width, height, x, hint, gap);
            if (b != null && Math.abs(a[0] - b[0]) <= gap * .16f && Math.abs(a[1] - b[1]) <= gap * .08f)
                samples.add(new float[] {x, (a[0] + b[0]) * .5f, (a[1] + b[1]) * .5f});
        }
        return samples.size() >= 8 && samples.get(0)[0] <= left
                && samples.get(samples.size() - 1)[0] >= left + span
                ? StaffPitchTrack.fromVerifiedSamples(samples) : null;
    }

    private static PrintedSlurContours.Bow read(byte[] ink, byte[] labels, int width, int left,
            int top, int right, int bottom, PrintedSlurOwners.Head a, PrintedSlurOwners.Head b,
            PrintedSlurOwners.Head bracketHead, StaffPitchTrack track, float gap) {
        int w = right - left + 1, h = bottom - top + 1;
        var parts = OuterRuleSlurInk.symbolComponents(ink, labels, width, left, top, w, h).components();
        PrintedSlurContours.Bow result = null;
        for (var first : parts) {
            if (first.left == 0 || first.top == 0 || first.bottom == h - 1 || first.right - first.left < gap * 7
                    || Math.abs(left + first.left - a.x()) > gap * .32f) continue;
            int crossing = first.right + left + 1;
            if (Math.abs(crossing - bracketHead.x()) > gap * .30f) continue;
            var prefix = DetachedLedgerSlurComponents.columns(first, w, gap * 1.12f, left, top);
            if (prefix.isEmpty()) continue;
            for (var last : parts) {
                if (last.left != first.right + 2 || last.right == w - 1 || last.top == 0 || last.bottom == h - 1
                        || last.right - last.left < gap * 4 || Math.abs(left + last.right - b.x()) > gap * .32f)
                    continue;
                var suffix = DetachedLedgerSlurComponents.columns(last, w, gap * 1.12f, left, top);
                if (suffix.isEmpty()) continue;
                float from = center(prefix.get(prefix.size() - 1)), to = center(suffix.get(0));
                if (Math.abs(from - to) > 2) continue;
                int y = Math.round((from + to) * .5f);
                if (labels[y * width + crossing] != OmrMeasurePostProcessor.STEM_OR_REST
                        || (ink[y * width + crossing] & 255) > 125
                        || !rightAngle(ink, width, crossing, y, track, gap)) continue;
                var joined = new ArrayList<>(prefix);
                joined.add(new PrintedSlurContours.ForeignRun(crossing, List.of(new PrintedSlurContours.RawBand(y, y))));
                joined.addAll(suffix);
                var bow = PrintedSlurContours.fitPixelCells(joined, track);
                if (bow == null || !bow.above() || bow.asymmetric() || bow.rmsInGaps() > .095f
                        || bow.bendInGaps() < 1.1f || bow.bendInGaps() > 3.0f) continue;
                if (result != null) return null;
                result = bow;
            }
        }
        return result;
    }

    private static boolean rightAngle(byte[] ink, int width, int x, int y, StaffPitchTrack track, float gap) {
        int reach = Math.round(gap * 1.65f);
        int earliest = y - Math.round(gap * .64f), lower = y + Math.round(gap * .25f);
        if (x + reach >= width || earliest < 1 || lower >= ink.length / width) return false;
        for (int corner = earliest; corner <= y - Math.round(gap * .28f); corner++) {
            int upright = 0;
            for (int row = corner; row <= lower; row++)
                if ((ink[row * width + x] & 255) <= 120) upright++;
            if (upright < (lower - corner + 1) * .86f) continue;
            int hits = 0;
            float floor = track.at(x)[0];
            for (int dx = 3; dx <= reach; dx++) {
                int row = corner + Math.round(track.at(x + dx)[0] - floor);
                if (row < 1 || row + 1 >= ink.length / width) return false;
                for (int yy = row - 1; yy <= row + 1; yy++) {
                    if ((ink[yy * width + x + dx] & 255) <= 125) {
                        hits++;
                        break;
                    }
                }
            }
            if (hits >= (reach - 2) * .78f) return true;
        }
        return false;
    }

    private static float center(PrintedSlurContours.ForeignRun column) {
        var band = column.members().get(0);
        return (band.first() + band.last()) * .5f;
    }

    private static boolean matches(ScoreSlurPages.Span span, ScoreSlurPages.Anchor first, ScoreSlurPages.Anchor last) {
        return span != null && span.start().equals(first) && span.end().equals(last);
    }
}
