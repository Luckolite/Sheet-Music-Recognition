// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;

/** Removes terminal note candidates entirely owned by an outgoing repeat's heavy rule. */
final class RepeatBarlineNoteAliases {
    private record Slot(int measure, int staff) {}
    record Outgoing(PrintedRepeatGlyphs.Mark mark, boolean endingRoof) {}
    private record Closing(Rule thin, Rule heavy) {}
    private record Rule(int left, int right) {
        int width() { return right - left + 1; }
        float center() { return (left + right) * .5f; }
    }

    private RepeatBarlineNoteAliases() {}

    static ScorePageInterpretation remove(ScorePageInterpretation score, List<PlayingTechniqueDetector.Staff> staffs,
            byte[] prepared, byte[] original, int width, int height) {
        if (staffs == null || prepared == null || original == null || width < 1 || height < 1
                || prepared.length != (long) width * height || original.length != prepared.length) return score;
        var terminal = new HashMap<Slot, List<Integer>>();
        for (int i = 0; i < score.notes().size(); i++) {
            var n = score.notes().get(i);
            if (n.staffCount() == 2 && n.positionInMeasure() >= .999f)
                terminal.computeIfAbsent(new Slot(n.measureIndex(), n.staffIndex()), ignored -> new ArrayList<>()).add(i);
        }
        var removed = new BitSet(score.notes().size());
        for (var e : terminal.entrySet()) {
            var ids = e.getValue();
            var key = e.getKey();
            if (ids.size() != 2 || key.measure() < 0 || key.measure() >= score.measures().size()
                    || ids.stream().anyMatch(i -> !unclaimed(score, i))) continue;
            var a = score.notes().get(ids.get(0));
            var b = score.notes().get(ids.get(1));
            float ay = a.pageY() * height, by = b.pageY() * height;
            var region = score.measures().get(key.measure());
            var staff = physicalStaff(staffs, region, key.staff(), height);
            var other = physicalStaff(staffs, region, 1 - key.staff(), height);
            if (staff == null || other == null || Math.min(ay, by) < staff.top()
                    || Math.max(ay, by) > staff.bottom()
                    || Math.abs(ay - by) < staff.gap() * .48f || Math.abs(ay - by) > staff.gap() * 1.25f)
                continue;
            int x = Math.round(region.right() * width);
            if (score.notes().stream().anyMatch(n -> n.measureIndex() == key.measure() && n.staffIndex() == key.staff()
                    && n.positionInMeasure() < .999f
                    && (1 - n.positionInMeasure()) * (region.right() - region.left()) * width < staff.gap() * 2.3f))
                continue;
            if (owns(original, width, height, x, staff, other, ay, by)
                    && owns(prepared, width, height, x, staff, other, ay, by)) ids.forEach(removed::set);
        }
        if (removed.isEmpty()) return score;
        var notes = new ArrayList<ScoreNoteEvent>(score.notes().size() - removed.cardinality());
        var owners = new ArrayList<Integer>(notes.size());
        for (int i = 0; i < score.notes().size(); i++) if (!removed.get(i)) {
            notes.add(score.notes().get(i));
            owners.add(i);
        }
        return score.withNotes(notes, owners)
                .withClockContextSource(score.clockContextSource().withoutUnownedNotes(removed));
    }

    static List<Outgoing> recoverOutgoing(List<MeasureRegion> measures,
            List<PlayingTechniqueDetector.Staff> staffs, List<PrintedRepeatGlyphs.Mark> existing,
            byte[] prepared, byte[] original, int width, int height) {
        if (staffs == null || prepared == null || original == null || width < 1 || height < 1
                || prepared.length != (long) width * height || original.length != prepared.length) return List.of();
        var known = new BitSet(measures.size() + 1);
        for (var mark : existing) if (mark.outgoing() && mark.boundary() >= 0) known.set(mark.boundary());
        var result = new ArrayList<Outgoing>();
        for (int i = 0; i < measures.size(); i++) {
            int boundary = i + 1;
            if (known.get(boundary)) continue;
            var box = measures.get(i);
            var upper = physicalStaff(staffs, box, 0, height);
            var lower = physicalStaff(staffs, box, 1, height);
            if (upper == null || lower == null) continue;
            int x = Math.round(box.right() * width);
            var rawUpper = outgoingRule(original, width, height, x, upper);
            if (rawUpper == null) continue;
            var rawLower = outgoingRule(original, width, height, x, lower);
            if (!aligned(rawUpper, rawLower, upper.gap())) continue;
            var prepUpper = outgoingRule(prepared, width, height, x, upper);
            if (!aligned(rawUpper, prepUpper, upper.gap())) continue;
            var prepLower = outgoingRule(prepared, width, height, x, lower);
            if (!aligned(prepUpper, prepLower, upper.gap())) continue;
            float ux = rawUpper.thin().center(), lx = rawLower.thin().center();
            if (PrintedRepeatGlyphs.boundary(measures, upper, ux, true, width, height) != boundary
                    || PrintedRepeatGlyphs.boundary(measures, lower, lx, true, width, height) != boundary) continue;
            boolean ending = terminalRoof(original, width, height, upper, x, box)
                    || terminalRoof(prepared, width, height, upper, x, box);
            result.add(new Outgoing(new PrintedRepeatGlyphs.Mark(boundary, true, ux / width, 0, 2), ending));
            result.add(new Outgoing(new PrintedRepeatGlyphs.Mark(boundary, true, lx / width, 1, 2), ending));
        }
        return result;
    }

    /** A closure under a visible volta needs proved pass coverage before it may start a jump. */
    private static boolean terminalRoof(byte[] gray, int width, int height,
            PlayingTechniqueDetector.Staff staff, int x, MeasureRegion box) {
        float gap = staff.gap();
        int upper = Math.max(1, Math.round(staff.top() - 7f * gap));
        int lower = Math.min(height - 2, Math.round(staff.top() - 1.5f * gap));
        int hook = Math.round(1.55f * gap);
        int run = Math.round(4f * gap);
        int xPad = Math.round(.82f * gap);
        int first = Math.max(Math.round(box.left() * width) + run, x - xPad);
        int last = Math.min(width - 2, x + xPad);
        for (int col = first; col <= last; col++) {
            for (int y = upper; y <= lower && y + hook < staff.top() - .47f * gap; y++) {
                if (!thinRoof(gray, width, col, y, run)) continue;
                int ink = 0;
                for (int j = 1; j <= hook; j++) {
                    int p = (y + j) * width + col;
                    if (Math.min(gray[p] & 255, Math.min(gray[p - 1] & 255, gray[p + 1] & 255)) < 155) ink++;
                }
                if (ink >= .82f * hook) return true;
            }
        }
        return false;
    }

    private static boolean thinRoof(byte[] gray, int width, int x, int y, int span) {
        int ink = 0;
        for (int step = 2; step <= span; step++) {
            int p = y * width + x - step;
            if ((gray[p] & 255) < 155 && ((gray[p - width] & 255) < 155 || (gray[p + width] & 255) < 155)) ink++;
            else if (Math.min(gray[p] & 255, Math.min(gray[p - width] & 255, gray[p + width] & 255)) < 142) ink++;
        }
        return ink >= .82f * (span - 1);
    }

    private static boolean unclaimed(ScorePageInterpretation score, int i) {
        var n = score.notes().get(i);
        return n.kind() == ScoreNoteEvent.Kind.PITCHED && n.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && n.beamCount() == 1 && n.stemDirection() == -1 && n.augmentationDots() == 0
                && n.tupletDivisor() == 1 && n.tupletNormalNotes() == 1 && n.articulations() == 0
                && !n.tiedFromPrevious() && n.boundaryTies() == 0 && n.leadingRestBeats() == 0
                && n.followingRestBeats() == 0 && score.beamSource().noteOrigins().get(i).isEmpty()
                && !score.clockContextSource().ownsNote(i);
    }

    private static PlayingTechniqueDetector.Staff physicalStaff(List<PlayingTechniqueDetector.Staff> staffs,
            MeasureRegion region, int index, int height) {
        PlayingTechniqueDetector.Staff found = null;
        for (var s : staffs) {
            if (s.index() != index || s.count() != 2 || !(s.gap() >= 7 && s.gap() <= 36)
                    || s.top() < region.top() * height - .75f * s.gap()
                    || s.bottom() > region.bottom() * height + .75f * s.gap()) continue;
            if (found != null) return null;
            found = s;
        }
        return found;
    }

    private static boolean owns(byte[] gray, int width, int height, int x,
            PlayingTechniqueDetector.Staff staff, PlayingTechniqueDetector.Staff other, float ay, float by) {
        var bar = outgoingRule(gray, width, height, x, staff);
        var matching = outgoingRule(gray, width, height, x, other);
        return aligned(bar, matching, staff.gap())
                && noHeadShoulder(gray, width, staff, bar.heavy(), ay)
                && noHeadShoulder(gray, width, staff, bar.heavy(), by);
    }

    private static boolean aligned(Closing a, Closing b, float gap) {
        return a != null && b != null
                && Math.abs(a.thin().center() - b.thin().center()) <= gap * .22f
                && Math.abs(a.heavy().left() - b.heavy().left()) <= gap * .22f
                && Math.abs(a.heavy().right() - b.heavy().right()) <= gap * .22f;
    }

    private static Closing outgoingRule(byte[] gray, int width, int height, int x, PlayingTechniqueDetector.Staff staff) {
        float gap = staff.gap();
        int top = Math.round(staff.top() + .2f * gap), bottom = Math.round(staff.bottom() - .2f * gap);
        int left = x - Math.round(2.1f * gap), right = x + Math.round(.95f * gap);
        if (left < 0 || right >= width || top < 0 || bottom >= height || bottom <= top) return null;
        if (!ruleColumn(gray, width, x, top, bottom)) return null;
        var rule = new ArrayList<Rule>();
        for (int col = left; col <= right; col++) {
            if (!ruleColumn(gray, width, col, top, bottom)) continue;
            int end = rule.size() - 1;
            if (end >= 0 && rule.get(end).right() + 1 == col)
                rule.set(end, new Rule(rule.get(end).left(), col));
            else rule.add(new Rule(col, col));
        }
        if (rule.size() != 2) return null;
        var thin = rule.get(0);
        var heavy = rule.get(1);
        int separation = heavy.left() - thin.right() - 1;
        if (x < heavy.left() || x > heavy.right() || heavy.width() < .44f * gap
                || heavy.width() > .94f * gap || thin.width() > .36f * gap
                || heavy.width() < 1.75f * thin.width()
                || separation < .08f * gap || separation > .58f * gap) return null;
        int first = thin.left() - Math.round(gap * .9f), last = thin.left() - Math.round(gap * .36f);
        for (int col = first; col <= last; col++) {
            if (repeatDot(gray, width, height, staff, col, 1.5f)
                    && repeatDot(gray, width, height, staff, col, 2.5f)) return new Closing(thin, heavy);
        }
        return null;
    }

    private static boolean ruleColumn(byte[] gray, int width, int x, int top, int bottom) {
        int hits = 0;
        for (int y = top; y <= bottom; y++) if ((gray[y * width + x] & 255) < 150) hits++;
        return hits >= (bottom - top + 1) * .83f;
    }

    private static boolean repeatDot(byte[] gray, int width, int height,
            PlayingTechniqueDetector.Staff staff, int x, float space) {
        float gap = staff.gap(), center = staff.top() + gap * space;
        int radius = Math.max(1, Math.round(gap * .12f));
        int flank = Math.max(radius + 2, Math.round(gap * .34f));
        if (x < flank || x + flank >= width) return false;
        int reach = Math.round(gap * .24f);
        for (int y = Math.round(center) - reach; y <= Math.round(center) + reach; y++) {
            if (y - radius < 0 || y + radius >= height) continue;
            if ((gray[y * width + x] & 255) >= 128 || (gray[(y + radius) * width + x] & 255) >= 153
                    || (gray[y * width + x - radius] & 255) >= 153
                    || (gray[y * width + x + radius] & 255) >= 153
                    || (gray[y * width + x - flank] & 255) < 151
                    || (gray[y * width + x + flank] & 255) < 151) continue;
            return true;
        }
        return false;
    }

    /** A genuine head touching the rule still makes a short local protrusion outside its shaft. */
    private static boolean noHeadShoulder(byte[] gray, int width,
            PlayingTechniqueDetector.Staff staff, Rule bar, float headY) {
        float gap = staff.gap();
        int extent = Math.round(gap * .25f);
        int reach = Math.round(gap * .35f);
        int ruleStart = bar.left() - Math.round(gap * 2.5f);
        int ruleEnd = bar.left() - Math.round(gap * 1.4f);
        int owned = 0;
        for (int y = Math.round(headY) - reach; y <= Math.round(headY) + reach; y++) {
            float line = (y - staff.top()) / gap;
            if (y < 0 || (long) y * width >= gray.length || ruleStart < 0 || bar.right() + extent >= width)
                return false;
            if (Math.abs(line - Math.round(line)) <= .36f
                    && hasStaffRule(gray, y * width, ruleStart, ruleEnd)) continue;
            if (projects(gray, y * width, bar.left(), -1, extent)
                    || projects(gray, y * width, bar.right(), 1, extent)) ++owned;
        }
        return owned < Math.max(2, Math.round(.16f * gap));
    }

    private static boolean hasStaffRule(byte[] gray, int row, int start, int end) {
        int ink = 0;
        for (int x = start; x <= end; x++) if ((gray[row + x] & 255) < 154) ink++;
        return ink >= (end - start + 1) * .55f;
    }

    private static boolean projects(byte[] gray, int row, int x, int side, int extent) {
        for (int distance = 1; distance <= extent; distance++)
            if ((gray[row + x + distance * side] & 255) >= 151) return false;
        return true;
    }
}
