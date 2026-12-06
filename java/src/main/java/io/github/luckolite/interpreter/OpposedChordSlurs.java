// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;

/** Captures the two returning bows drawn around opposed, separately voiced quarter chords. */
final class OpposedChordSlurs {
    private record Chord(PrintedSlurOwners.Head upper, PrintedSlurOwners.Head lower,
                         float upperHeight, float lowerHeight) {}

    private record Arc(int left, float start, int right, float end, float depth) {
        boolean agrees(Arc other, float gap) {
            return other != null && Math.abs(start - other.start) <= .16f * gap
                    && Math.abs(end - other.end) <= .16f * gap && Math.abs(depth - other.depth) <= .16f * gap;
        }
    }

    private OpposedChordSlurs() {}

    static ScoreSlurSource append(ScoreSlurSource source, ScorePageInterpretation score, int page,
            List<PrintedSlurOwners.Head> heads, List<PlayingTechniqueDetector.Staff> staffs,
            byte[] original, byte[] prepared, int width, int height, Set<PrintedSlurOwners.Tie> ties) {
        if (original == null || original == prepared || original.length != (long) width * height
                || prepared.length != original.length) return source;
        var attacks = new TreeMap<Long, List<PrintedSlurOwners.Head>>();
        var notes = score.notes();
        for (var head : heads) {
            if (head.staffCount() != 2 || head.grace()) continue;
            attacks.computeIfAbsent(head.attack(), ignored -> new ArrayList<>()).add(head);
        }
        var spans = new ArrayList<>(source.spans());
        var candidates = new ArrayList<>(source.candidates());
        List<PrintedSlurOwners.Head> prior = null;
        for (var entry : attacks.values()) {
            var first = prior == null ? null : chord(prior, notes);
            var last = chord(entry, notes);
            prior = entry;
            if (first == null || last == null || last.upper.attack() - first.upper.attack() != 10080
                    || notes.get(first.upper.owner()).measureIndex() != notes.get(last.upper.owner()).measureIndex()
                    || !changingPitch(first.upper, last.upper, ties) || !changingPitch(first.lower, last.lower, ties))
                continue;
            float gap = 0;
            for (var staff : staffs) {
                float size = staff.gap();
                if (staff.count() == 2 && staff.index() == 0 && first.upper.y() >= staff.top() - 1.3f * size
                        && first.lower.y() >= staff.bottom() - 1.1f * size
                        && first.lower.y() <= staff.bottom() + .2f * size) {
                    gap = size;
                    break;
                }
            }
            if (gap < 12 || gap > 25 || !shape(first, last, gap)) continue;
            var upper = trace(original, width, height, first.upper, last.upper, gap, true);
            var lower = trace(original, width, height, first.lower, last.lower, gap, false);
            if (upper == null || lower == null
                    || !upper.agrees(trace(prepared, width, height, first.upper, last.upper, gap, true), gap)
                    || !lower.agrees(trace(prepared, width, height, first.lower, last.lower, gap, false), gap))
                continue;
            add(spans, candidates, page, first.upper, last.upper, upper, width, height, ScoreSlurSpan.Placement.ABOVE);
            add(spans, candidates, page, first.lower, last.lower, lower, width, height, ScoreSlurSpan.Placement.BELOW);
        }
        return spans.size() == source.spans().size() ? source
                : ScoreSlurSource.capture(spans, candidates, List.of(new ScoreSlurPages.Page(page, notes.size())));
    }

    private static Chord chord(List<PrintedSlurOwners.Head> group, List<ScoreNoteEvent> notes) {
        if (group.size() < 4 || group.size() > 6) return null;
        PrintedSlurOwners.Head upper = null, lower = null;
        float upperBottom = 0, lowerBottom = 0;
        int ups = 0, downs = 0;
        for (var head : group) {
            var note = notes.get(head.owner());
            int measure = notes.get(group.get(0).owner()).measureIndex();
            int direction = head.staffIndex() == 0 ? 1 : -1;
            if (note.measureIndex() != measure || note.stemDirection() != direction
                    || note.kind() != ScoreNoteEvent.Kind.PITCHED || note.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || note.beamCount() != 0 || note.unbeamedDurationBeats() != 1 || note.augmentationDots() != 0
                    || note.tupletDivisor() != 1 || note.crossStaffBeam() || note.tiedFromPrevious()) return null;
            if (direction == 1) {
                ups++;
                if (upper == null || head.y() < upper.y()) upper = head;
                upperBottom = Math.max(upperBottom, head.y());
            } else {
                downs++;
                if (lower == null || head.y() < lower.y()) lower = head;
                lowerBottom = Math.max(lowerBottom, head.y());
            }
        }
        if (ups < 2 || downs != 2) return null;
        for (var head : group) {
            if (Math.abs(head.x() - upper.x()) > 5) return null;
        }
        return new Chord(upper, lower, upperBottom - upper.y(), lowerBottom - lower.y());
    }

    private static boolean changingPitch(PrintedSlurOwners.Head first, PrintedSlurOwners.Head last,
            Set<PrintedSlurOwners.Tie> ties) {
        return first.owner() < last.owner() && first.soundingPitch() >= 0 && last.soundingPitch() >= 0
                && first.soundingPitch() != last.soundingPitch()
                && !ties.contains(new PrintedSlurOwners.Tie(first.owner(), last.owner()));
    }

    private static boolean shape(Chord first, Chord last, float gap) {
        float span = (last.upper.x() - first.upper.x()) / gap;
        float rise = (last.upper.y() - first.upper.y()) / gap;
        float lowerRise = (last.lower.y() - first.lower.y()) / gap;
        return span >= 3.4f && span <= 4.75f && rise >= .36f && rise <= .80f
                && lowerRise >= .26f && lowerRise <= .74f
                && first.upperHeight >= 1.5f * gap && last.upperHeight >= 1.5f * gap
                && first.lowerHeight >= 2.2f * gap && last.lowerHeight >= 2.2f * gap
                && first.lower.y() - first.upper.y() >= 3.1f * gap
                && last.lower.y() - last.upper.y() >= 3.1f * gap;
    }

    /** Follow one separated vertical ribbon at each column, requiring curvature on both arms. */
    private static Arc trace(byte[] ink, int width, int height, PrintedSlurOwners.Head a,
            PrintedSlurOwners.Head b, float gap, boolean above) {
        int x0 = Math.round(a.x() + (above ? .61f : -.22f) * gap);
        int x1 = Math.round(b.x() + (above ? .10f : -.94f) * gap);
        float y0 = a.y() + (above ? -.85f : 1.10f) * gap;
        float y1 = b.y() + (above ? -1.06f : .85f) * gap;
        if (x0 < 0 || x1 >= width || x1 - x0 < gap * 2.7f) return null;
        int size = x1 - x0 + 1, radius = Math.round(.53f * gap), maximum = Math.round(.72f * gap);
        float[] path = new float[size];
        float last = Float.NaN, sign = above ? -1 : 1;
        int holes = 0, totalHoles = 0;
        for (int x = x0; x <= x1; x++) {
            float t = (x - x0) / (float) (size - 1);
            float expected = y0 + (y1 - y0) * t + sign * gap * .59f * 4 * t * (1 - t);
            int from = Math.round(expected) - radius, to = Math.round(expected) + radius;
            if (from <= 0 || to >= height - 1) return null;
            float y = ribbon(ink, width, x, from, to, maximum, expected, last, gap);
            if (!Float.isFinite(y)) {
                if (x == x0 || x == x1 || ++holes > 2 || ++totalHoles > .075f * size) return null;
            } else {
                holes = 0;
                last = y;
            }
            path[x - x0] = y;
        }
        float start = path[0], end = path[size - 1];
        if (Math.abs(start - y0) > .25f * gap || Math.abs(end - y1) > .25f * gap) return null;
        float peak = 0, near = 0, far = 0;
        for (int i = 0; i < size; i++) {
            if (!Float.isFinite(path[i])) continue;
            float t = i / (float) (size - 1);
            float depth = sign * (path[i] - (start + (end - start) * t));
            if (t >= .35f && t <= .65f) peak = Math.max(peak, depth);
            if (t >= .20f && t <= .32f) near = Math.max(near, depth);
            if (t >= .68f && t <= .80f) far = Math.max(far, depth);
        }
        return peak >= .39f * gap && peak <= .81f * gap && near >= .27f * gap && far >= .27f * gap
                ? new Arc(x0, start, x1, end, peak) : null;
    }

    private static float ribbon(byte[] ink, int width, int x, int from, int to, int maximum,
            float expected, float previous, float gap) {
        int start = from;
        float nearest = Float.NaN, distance = Float.POSITIVE_INFINITY;
        for (int y = from; y <= to + 1; y++) {
            if (y <= to && (ink[y * width + x] & 255) < 163) continue;
            int length = y - start;
            if (length >= 2 && length <= maximum && start > from && y <= to) {
                float center = (start + y - 1) * .5f;
                if ((!Float.isFinite(previous) || Math.abs(center - previous) <= .22f * gap)
                        && Math.abs(center - expected) < distance) {
                    distance = Math.abs(center - expected);
                    nearest = center;
                }
            }
            start = y + 1;
        }
        return nearest;
    }

    private static void add(List<ScoreSlurPages.Span> spans, List<ScoreSlurPages.Span> candidates,
            int page, PrintedSlurOwners.Head first, PrintedSlurOwners.Head last, Arc arc,
            int width, int height, ScoreSlurSpan.Placement placement) {
        var a = new ScoreSlurPages.Anchor(page, first.owner());
        var b = new ScoreSlurPages.Anchor(page, last.owner());
        if (spans.stream().anyMatch(s -> s.start().equals(a) && s.end().equals(b))) return;
        var proof = new ScoreSlurSpan.ArcEvidence(page, arc.left / (float) width, arc.start / height,
                arc.right / (float) width, arc.end / height);
        spans.add(new ScoreSlurPages.Span("printed-opposed-chord:" + page + ":" + first.owner(),
                a, b, placement, ScoreSlurSpan.LineType.SOLID, List.of(proof)));
        candidates.removeIf(s -> s.start().equals(a) && s.end().equals(b));
    }
}
