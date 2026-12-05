// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;

/** Reads a quarter-and-eighth rest prefix before a proved run of compact grace notes. */
final class LeadingGraceRests {
    private LeadingGraceRests() {}

    private record LocalRest(float x, float y, float height) {}

    static List<ScoreRestEvent> recover(List<ScoreRestEvent> rests, List<MeasureRegion> bars,
            List<SixteenthRestDetector.Staff> staffs, List<ScoreNoteEvent> notes,
            Supplier<List<ScoreNoteEvent>> graceNotes, byte[] labels, byte[] gray, byte[] original,
            int width, int height) {
        if (gray == null || original == null || gray == original || gray.length != (long) width * height
                || original.length != gray.length || labels.length != gray.length) return rests;
        List<ScoreRestEvent> recovered = new ArrayList<>(rests);
        List<ScoreNoteEvent> marked = null;
        for (int i = 0; i + 3 < notes.size(); i++) {
            var note = notes.get(i);
            int barIndex = note.measureIndex();
            if (barIndex <= 0 || barIndex >= bars.size()
                    || i > 0 && notes.get(i - 1).measureIndex() == barIndex
                    || note.staffCount() != 1 || note.staffIndex() != 0
                    || !compactCandidate(notes, i, barIndex)) continue;
            var bar = bars.get(barIndex);
            var prior = bars.get(barIndex - 1);
            float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
            float noteY = note.pageY() * height;
            if (!(bar.top() < prior.bottom() && prior.top() < bar.bottom())) continue;
            var staff = staffs.stream().filter(s -> s.index() == 0 && s.count() == 1
                    && noteY >= s.top() - s.gap() && noteY <= s.bottom() + s.gap()).findFirst().orElse(null);
            if (staff == null) continue;
            float[] track = staff.pitchTrack() == null
                    ? new float[] {staff.bottom(), staff.gap()} : staff.pitchTrack().at(x);
            float gap = track[1], left = bar.left() * width;
            if (gap < 9 || gap > 25 || x - left < gap * 5.65f || x - left > gap * 8.2f
                    || Math.abs(left - prior.right() * width) > gap * 1.5f) continue;
            int quarter = seed(labels, width, height, Math.max(left + gap * .55f, x - gap * 6.35f),
                    x - gap * 4.8f, track[0], gap);
            int eighth = seed(labels, width, height, x - gap * 2.05f, x - gap * .79f, track[0], gap);
            if (quarter < 0 || eighth < 0 || eighth - quarter < gap * 3.4f
                    || eighth - quarter > gap * 4.75f) continue;
            if (marked == null) marked = graceNotes.get();
            if (!grace(marked.get(i)) || !grace(marked.get(i + 1)) || !grace(marked.get(i + 2))
                    || grace(marked.get(i + 3))) continue;
            var q = proved(gray, original, width, height, quarter, track[0], gap, 1);
            var e = proved(gray, original, width, height, eighth, track[0], gap, .5);
            if (q == null || e == null) continue;
            add(recovered, bar, barIndex, q, width, height, gap, 1);
            add(recovered, bar, barIndex, e, width, height, gap, .5);
        }
        if (recovered.size() == rests.size()) return rests;
        recovered.sort(Comparator.comparingInt(ScoreRestEvent::measureIndex)
                .thenComparingDouble(ScoreRestEvent::positionInMeasure));
        return recovered;
    }

    private static boolean compactCandidate(List<ScoreNoteEvent> notes, int index, int measure) {
        for (int j = 0; j < 4; j++) {
            var note = notes.get(index + j);
            if (note.measureIndex() != measure || note.staffCount() != 1 || note.staffIndex() != 0
                    || note.kind() != ScoreNoteEvent.Kind.PITCHED || note.crossStaffBeam()
                    || (j < 3 ? note.beamCount() != 2 : note.beamCount() != 1)) return false;
        }
        return true;
    }

    private static boolean grace(ScoreNoteEvent note) {
        return (note.articulations() & NoteOrnament.GRACE) != 0;
    }

    private static int seed(byte[] labels, int width, int height, float first, float last,
            float bottom, float gap) {
        int left = Math.max(0, (int) Math.ceil(first)), right = Math.min(width - 1, (int) last);
        int top = Math.max(0, Math.round(bottom - gap * 3.2f));
        int floor = Math.min(height - 1, Math.round(bottom - gap * .6f));
        int firstInk = -1, lastInk = -1, area = 0;
        for (int x = left; x <= right; x++) {
            int count = 0;
            for (int y = top; y <= floor; y++)
                if (labels[y * width + x] == OmrMeasurePostProcessor.STEM_OR_REST) count++;
            if (count < 2) continue;
            if (lastInk >= 0 && x > lastInk + 2) return -1;
            if (firstInk < 0) firstInk = x;
            lastInk = x;
            area += count;
        }
        int span = lastInk - firstInk + 1;
        return firstInk > left && lastInk < right && span >= gap * .58f && span <= gap * 1.2f
                && area >= gap * gap * .42f ? Math.round((firstInk + lastInk) * .5f) : -1;
    }

    private static LocalRest proved(byte[] gray, byte[] original, int width, int height,
            int center, float bottom, float gap, double beats) {
        var raw = read(original, width, height, center, bottom, gap, beats);
        var prepared = read(gray, width, height, center, bottom, gap, beats);
        return raw != null && prepared != null && Math.abs(raw.x() - prepared.x()) <= gap * .15f
                && Math.abs(raw.y() - prepared.y()) <= gap * .17f
                && Math.abs(raw.height() - prepared.height()) <= gap * .28f ? raw : null;
    }

    private static LocalRest read(byte[] plane, int width, int height,
            int x, float bottom, float gap, double beats) {
        var frame = PrintedDirectionStaff.printedRules(plane, width, height, x, bottom, gap);
        if (frame == null || Math.abs(frame[0] - bottom) > gap * .65f
                || Math.abs(frame[1] - gap) > gap * .14f) return null;
        gap = frame[1];
        bottom = frame[0];
        int half = Math.round(gap * 1.48f), active = Math.round(gap * .71f);
        int near = Math.round(gap * .84f), far = Math.round(gap * 1.16f);
        int left = x - half, top = Math.round(bottom - 5 * gap), last = Math.round(bottom + gap);
        if (left < 0 || x + half >= width || top < 0 || last >= height) return null;
        int columns = 2 * half + 1, rows = last - top + 1;
        byte[] crop = new byte[columns * rows];
        Arrays.fill(crop, (byte) 255);
        // Use both exposed flanks to remove each ruled row from the bounded glyph crop.
        for (int y = top; y <= last; y++) {
            int row = y * width, lower = 0, upper = 0;
            for (int offset = near; offset <= far; offset++) {
                lower += plane[row + x - offset] & 255;
                upper += plane[row + x + offset] & 255;
            }
            int background = Math.min(lower, upper) / (far - near + 1);
            for (int offset = -active; offset <= active; offset++) {
                int contrast = Math.max(0, background - (plane[row + x + offset] & 255));
                crop[(y - top) * columns + half + offset] = (byte) Math.max(0, 255 - 2 * contrast);
            }
        }
        var staff = new SixteenthRestDetector.Staff(bottom - 4 * gap - top, bottom - top, gap, 0, 1);
        var classified = SixteenthRestDetector.detect(crop, columns, rows,
                List.of(new MeasureRegion(0, 1, 0, 1)), List.of(staff), List.of());
        if (classified.size() != 1) return null;
        var literal = classified.get(0);
        float cx = left + literal.positionInMeasure() * columns, extent = literal.pageHeight() * rows;
        if (literal.kind() != ScoreRestEvent.Kind.LITERAL || literal.durationBeats() != beats
                || Math.abs(cx - x) > gap * .18f || extent < gap * (beats == 1 ? 2.4f : 1.25f)
                || extent > gap * (beats == 1 ? 3.3f : 2.2f)) return null;
        return new LocalRest(cx, top + literal.pageY() * rows, extent);
    }

    private static void add(List<ScoreRestEvent> rests, MeasureRegion bar, int index,
            LocalRest mark, int width, int height, float gap, double beats) {
        float position = (mark.x() / width - bar.left()) / (bar.right() - bar.left());
        for (var rest : rests)
            if (rest.measureIndex() == index && rest.staffIndex() == 0
                    && (rest.isFullMeasure() || Math.abs(rest.positionInMeasure() - position)
                            * (bar.right() - bar.left()) * width < gap * .52f)) return;
        rests.add(new ScoreRestEvent(index, position, mark.y() / height, mark.height() / height, 0, 1, beats));
    }
}
