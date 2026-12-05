// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Recovers a broad detached bow from a proved upstem to the final upper-staff attack. */
final class LongTerminalPhrase {
    private LongTerminalPhrase() {}

    static ScoreSlurSource append(ScoreSlurSource source, ScorePageInterpretation score, int page,
            List<PrintedSlurPageCapture.Frame<PrintedSlurOwners.Head>> frames,
            byte[] raw, byte[] ready, int width, int height, Set<PrintedSlurOwners.Tie> ties) {
        var measures = score.measures();
        var notes = score.notes();
        int last = measures.size() - 1;
        if (last < 1 || raw == null || ready == null || raw == ready
                || raw.length != (long) width * height || ready.length != raw.length) return source;
        var before = measures.get(last - 1);
        var terminal = measures.get(last);
        if (before.right() > terminal.left() || Math.abs(before.top() - terminal.top()) * height > 6)
            return source;
        for (var frame : frames) {
            var staff = frame.heads().stream().filter(h -> h.staffIndex() == 0 && h.staffCount() == 2
                            && notes.get(h.owner()).measureIndex() >= last - 1)
                    .sorted(Comparator.comparingDouble(PrintedSlurOwners.Head::x)).toList();
            if (staff.size() < 6) continue;
            var end = staff.get(staff.size() - 1);
            var previous = staff.get(staff.size() - 2);
            var lastNote = notes.get(end.owner());
            var track = frame.track();
            float[] finish = track.at(end.x());
            float gap = finish[1];
            if (gap < 10 || gap > 26 || end.grace()
                    || lastNote.kind() != ScoreNoteEvent.Kind.PITCHED || lastNote.measureIndex() != last
                    || lastNote.stemDirection() != -1 || end.attack() <= previous.attack()
                    || end.x() - previous.x() < gap * .85f) continue;
            if (!terminalStaff(raw, ready, width, height, end, finish)) continue;
            int left = Math.max(frame.left(), Math.round(before.left() * width));
            int right = Math.min(frame.right(), Math.round(terminal.right() * width));
            int top = Math.max(frame.top(), Math.round(finish[0] - gap * 8.75f));
            int bottom = Math.min(frame.bottom(), Math.round(finish[0] - gap * 4.1f));
            if (right - left < gap * 16 || right - left > gap * 40 || top >= bottom) continue;
            var a = contour(raw, width, height, left, top, right, bottom, track, end, gap);
            var b = contour(ready, width, height, left, top, right, bottom, track, end, gap);
            if (!agree(a, b, gap)
                    || !PrintedSlurOwners.headBody(raw, width, height, end, gap)
                    || !PrintedSlurOwners.headBody(ready, width, height, end, gap)) continue;
            var start = entrance(staff, notes, last - 1, a, b, raw, ready, width, height, gap);
            if (start == null || ties.contains(new PrintedSlurOwners.Tie(start.owner(), end.owner()))
                    || java.util.stream.Stream.concat(source.spans().stream(), source.candidates().stream())
                            .anyMatch(s -> s.start().pageIndex() == page && s.end().pageIndex() == page
                                    && s.placement() == ScoreSlurSpan.Placement.ABOVE
                                    && (s.start().noteIndex() == start.owner() || s.end().noteIndex() == end.owner())))
                continue;
            var span = PrintedSlurOwners.geometryBinding("printed-page-" + page + "-terminal-phrase-"
                    + start.owner() + "-" + end.owner(), page, b, start, end, width, height).span().orElseThrow();
            var spans = new ArrayList<>(source.spans());
            spans.add(span);
            return ScoreSlurSource.capture(spans, source.candidates(),
                    List.of(new ScoreSlurPages.Page(page, notes.size())));
        }
        return source;
    }

    private static boolean terminalStaff(byte[] raw, byte[] ready, int width, int height,
            PrintedSlurOwners.Head end, float[] frame) {
        float gap = frame[1];
        for (float offset : new float[] {0, -.60f, .60f, -1.15f, 1.15f}) {
            float x = end.x() + offset * gap;
            var a = PrintedDirectionStaff.printedRules(raw, width, height, x, frame[0], gap);
            var b = PrintedDirectionStaff.printedRules(ready, width, height, x, frame[0], gap);
            if (a != null && b != null && Math.abs(a[0] - b[0]) <= gap * .20f
                    && Math.abs(a[1] - b[1]) <= gap * .10f) return true;
        }
        return false;
    }

    private static PrintedSlurContours.Bow contour(byte[] ink, int width, int height,
            int left, int top, int right, int bottom, StaffPitchTrack track,
            PrintedSlurOwners.Head end, float gap) {
        var graph = RawNumeralComponents.captureLongWindow(ink, width, height, left, top, right, bottom, 160);
        PrintedSlurContours.Bow found = null;
        for (var component : graph.components()) {
            int count = component.right - component.left + 1;
            float reach = component.right - end.x();
            if (count < gap * 16 || count > gap * 31 || component.left <= left || component.right >= right
                    || component.top <= top || component.bottom >= bottom
                    || reach < gap * .38f || reach > gap * 1.55f) continue;
            int[] low = new int[count], high = new int[count], mass = new int[count];
            Arrays.fill(low, height);
            for (int i = 0; i < component.size(); i++) {
                int pixel = component.pixel(i), x = pixel % width - component.left, y = pixel / width;
                low[x] = Math.min(low[x], y);
                high[x] = Math.max(high[x], y);
                mass[x]++;
            }
            var cells = new ArrayList<PrintedSlurContours.ForeignRun>(count);
            for (int x = 0; x < count; x++) {
                if (mass[x] != high[x] - low[x] + 1 || mass[x] < 1 || mass[x] > gap * .64f) break;
                cells.add(new PrintedSlurContours.ForeignRun(component.left + x,
                        List.of(new PrintedSlurContours.RawBand(low[x], high[x]))));
            }
            if (cells.size() != count) continue;
            var bow = PrintedSlurContours.fitPixelCells(cells, track);
            if (bow == null || !bow.above() || bow.bendInGaps() < 1.3f || bow.bendInGaps() > 3.8f
                    || bow.rmsInGaps() > .11f || end.y() - bow.end().y() < gap * .85f
                    || end.y() - bow.end().y() > gap * 2.5f) continue;
            if (found != null) return null;
            found = bow;
        }
        return found;
    }

    private static boolean agree(PrintedSlurContours.Bow a, PrintedSlurContours.Bow b, float gap) {
        if (a == null || b == null || Math.abs(a.start().x() - b.start().x()) > gap * .55f
                || Math.abs(a.end().x() - b.end().x()) > gap * .55f
                || Math.abs(a.start().y() - b.start().y()) > gap * .32f
                || Math.abs(a.end().y() - b.end().y()) > gap * .32f
                || Math.abs(a.bendInGaps() - b.bendInGaps()) > .25f) return false;
        int left = Math.max(a.start().x(), b.start().x()), right = Math.min(a.end().x(), b.end().x());
        for (int x = left; x <= right; x++)
            if (Math.abs(a.points().get(x - a.start().x()).y() - b.points().get(x - b.start().x()).y())
                    > gap * .30f) return false;
        return true;
    }

    private static PrintedSlurOwners.Head entrance(List<PrintedSlurOwners.Head> heads,
            List<ScoreNoteEvent> notes, int before, PrintedSlurContours.Bow a, PrintedSlurContours.Bow b,
            byte[] raw, byte[] ready, int width, int height, float gap) {
        PrintedSlurOwners.Head owner = null;
        for (var head : heads) {
            var note = notes.get(head.owner());
            float offset = head.x() - a.start().x();
            if (note.measureIndex() != before || note.stemDirection() != 1 || note.beamCount() < 1
                    || note.kind() != ScoreNoteEvent.Kind.PITCHED || head.grace()
                    || offset < -gap || offset > gap * .45f
                    || !underTip(raw, width, height, gap, head, a.start(), 150)
                    || !underTip(ready, width, height, gap, head, b.start(), 185)) continue;
            if (owner != null) return null;
            owner = head;
        }
        return owner;
    }

    private static boolean underTip(byte[] gray, int width, int height, float gap,
            PrintedSlurOwners.Head head, PrintedSlurContours.Point tip, int inkLimit) {
        if (!PrintedSlurOwners.headBody(gray, width, height, head, gap)) return false;
        var stem = PairedTremoloInk.stem(gray, width, height, head.x(), head.y(), gap, 1, inkLimit);
        if (stem == null || Math.abs(stem.x() - tip.x()) > gap * .50f) return false;
        float clearance = stem.endY() - tip.y();
        return clearance >= gap * .45f && clearance <= gap * 3.6f;
    }
}
