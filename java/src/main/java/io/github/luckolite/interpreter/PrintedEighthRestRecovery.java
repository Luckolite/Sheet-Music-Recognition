// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.SixteenthRestDetector.Staff;
import java.util.ArrayList;
import java.util.List;

/** Recovers literal eighth rests from a proved staff, body, and neighboring notes. */
final class PrintedEighthRestRecovery {
    private PrintedEighthRestRecovery() {}

    /** A lowered bulb can generate a compact false notehead while its tail crosses the last rule. */
    static ScoreRestEvent loweredLeadingEighth(
            byte[] gray, int width, int height, List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes, Staff staff, ScoreNoteEvent head, float headX) {
        int measure = head.measureIndex();
        MeasureRegion region = measures.get(measure);
        float[] frame = PrintedRestFrameEvidence.restFrame(staff, headX);
        float bottom = frame[0], gap = frame[1];
        float headY = head.pageY() * height;
        if (!Float.isFinite(bottom) || gap < 6 || gap > 64
                || headY < bottom - gap * .95f || headY > bottom - gap * .15f) return null;
        float span = (region.right() - region.left()) * width;
        float firstX = Float.POSITIVE_INFINITY, lastX = Float.POSITIVE_INFINITY;
        ScoreNoteEvent first = null, last = null;
        for (var note : notes) {
            if (note.measureIndex() != measure || note.staffIndex() != head.staffIndex()
                    || note.staffCount() != head.staffCount() || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.crossStaffBeam() || note.beamCount() != 1
                    || (note.articulations() & NoteOrnament.GRACE) != 0) continue;
            float x = region.left() * width + note.positionInMeasure() * span;
            float y = note.pageY() * height;
            if (x - headX < gap * 1.7f || x - headX > gap * 5.8f
                    || y < headY + gap * .25f || y > headY + gap * 2.4f) continue;
            if (x < firstX) {
                last = first;
                lastX = firstX;
                first = note;
                firstX = x;
            } else if (x < lastX) {
                last = note;
                lastX = x;
            }
        }
        if (first == null || last == null || firstX - headX > gap * 3.2f
                || lastX - firstX < gap * 1.35f || lastX - firstX > gap * 3.2f
                || !PrintedTupletBeamOwner.connectedHeads(gray, width, height, firstX,
                        first.pageY() * height, lastX, last.pageY() * height, gap, -1)) return null;

        int scanLeft = Math.round(headX - gap * .8f), scanRight = Math.round(headX + gap * 1.2f);
        int top = Math.round(bottom - gap * 1.28f), end = Math.round(bottom + gap * 1.45f);
        int leftRule = Math.round(headX - gap * 1.9f), rightRule = Math.round(headX + gap * 1.9f);
        if (leftRule < 0 || rightRule >= width || top <= 0 || end >= height) return null;
        int[] ink = new int[end - top + 1];
        boolean[] rule = new boolean[ink.length];
        boolean[] ruleCore = new boolean[ink.length];
        boolean[] ruleFringe = new boolean[ink.length];
        int left = width, right = 0, minY = height, maxY = 0, ruleRows = 0;
        boolean bothRuleTails = false;
        for (int y = top; y <= end; y++) {
            int row = y * width;
            boolean nearBottomRule = Math.abs(y - bottom) <= gap * .24f;
            if (nearBottomRule || Math.abs(y - (bottom - gap)) <= gap * .24f) {
                int leftTail = restRuleTailInk(gray, row + leftRule, row + scanLeft);
                int rightTail = restRuleTailInk(gray, row + scanRight, row + rightRule + 1);
                ruleCore[y - top] = leftTail >= (scanLeft - leftRule) * .85f
                        && rightTail >= (rightRule - scanRight + 1) * .85f;
                ruleFringe[y - top] = leftTail >= (scanLeft - leftRule) * .18f
                        || rightTail >= (rightRule - scanRight + 1) * .18f;
                bothRuleTails |= nearBottomRule && ruleCore[y - top];
            }
        }
        for (int y = top; y <= end; y++) {
            int at = y - top;
            if (ruleCore[at] || ruleFringe[at] && at > 0 && at + 1 < rule.length
                    && (ruleCore[at - 1] || ruleCore[at + 1])) {
                rule[at] = true;
                if (Math.abs(y - bottom) <= gap * .24f) ruleRows++;
                continue;
            }
            int row = y * width;
            for (int x = scanLeft; x <= scanRight; x++) {
                if ((gray[row + x] & 255) >= 170) continue;
                if (x == scanLeft || x == scanRight || y == top || y == end) return null;
                ink[y - top]++;
                left = Math.min(left, x);
                right = Math.max(right, x);
                minY = Math.min(minY, y);
                maxY = y;
            }
        }
        if (!bothRuleTails || ruleRows > gap * .34f || minY > headY || maxY < bottom + gap * .75f
                || maxY > bottom + gap * 1.25f || maxY - minY < gap * 1.3f
                || maxY - minY > gap * 2.2f || right - left < gap * .85f
                || right - left > gap * 1.65f) return null;
        var lowered = new Staff(bottom - 2 * gap, bottom + 2 * gap, gap, staff.index(), staff.count());
        if (!FlaggedRestContourEvidence.completeFlaggedRestContour(gray, width, height, measures, notes, lowered, top, end,
                rule, left, right, minY, maxY, gap, true, false, false, true, true, false,
                ink, false, null)) return null;
        return new ScoreRestEvent(measure, head.positionInMeasure(), (minY + maxY) * .5f / height,
                (maxY - minY + 1f) / height, staff.index(), staff.count(), .5);
    }

    private static int restRuleTailInk(byte[] gray, int start, int end) {
        int count = 0;
        for (int at = start; at < end; at++)
            if ((gray[at] & 255) < 170) count++;
        return count;
    }

    /** A separated eighth rest above a simultaneous lower rest needs both printed dot and body. */
    static List<ScoreRestEvent> recoverAlignedDottedEighths(
            List<ScoreRestEvent> rests, List<ScoreNoteEvent> notes, List<MeasureRegion> measures,
            List<Staff> staffs, byte[] labels, byte[] gray, byte[] source, int width, int height) {
        if (source == null || gray == null || source.length != gray.length
                || labels == null || labels.length != gray.length || gray.length != (long) width * height)
            return rests;
        List<ScoreRestEvent> recovered = new ArrayList<>();
        for (var lower : rests) {
            int m = lower.measureIndex();
            if (lower.staffCount() != 2 || lower.staffIndex() != 1 || lower.kind() != ScoreRestEvent.Kind.LITERAL
                    || lower.durationBeats() != .5 || m < 0 || m >= measures.size()) continue;
            var bar = measures.get(m);
            float span = (bar.right() - bar.left()) * width;
            float x = bar.left() * width + lower.positionInMeasure() * span;
            for (var staff : staffs) {
                if (staff.index() != 0 || staff.count() != 2 || staff.bottom() / height < bar.top()
                        || staff.top() / height >= bar.bottom()) continue;
                float gap = staff.gap();
                if (gap < 10 || gap > 24 || rests.stream().anyMatch(r -> r.measureIndex() == m
                        && r.staffCount() == 2 && r.staffIndex() == 0
                        && Math.abs(r.positionInMeasure() - lower.positionInMeasure()) * span < gap))
                    continue;
                if (rests.stream().noneMatch(r -> r.staffIndex() == 0 && r.staffCount() == 2
                        && r.kind() == ScoreRestEvent.Kind.LITERAL && r.durationBeats() == .75
                        && Math.abs(r.pageY() * height - (staff.top() + staff.bottom()) * .5f) <= gap * 2))
                    continue;
                var upperNotes = notes.stream().filter(n -> n.measureIndex() == m && n.staffIndex() == 0
                        && n.staffCount() == 2).toList();
                if (upperNotes.stream().anyMatch(note ->
                        Math.abs(note.positionInMeasure() - lower.positionInMeasure()) * span < gap)) continue;
                float first = Float.POSITIVE_INFINITY;
                for (var note : upperNotes)
                    if (note.positionInMeasure() > lower.positionInMeasure())
                        first = Math.min(first, note.positionInMeasure());
                float nextDistance = (first - lower.positionInMeasure()) * span;
                if (nextDistance < gap * 2 || nextDistance > gap * 6) continue;
                ScoreNoteEvent anchor = null;
                int owners = 0;
                for (var note : upperNotes) {
                    if (Math.abs(note.positionInMeasure() - first) * span > gap * .3) continue;
                    if (note.kind() != ScoreNoteEvent.Kind.PITCHED || note.beamCount() != 2
                            || note.tupletDivisor() != 1 || note.crossStaffBeam()
                            || (note.articulations() & NoteOrnament.GRACE) != 0) {
                        owners = 0;
                        break;
                    }
                    anchor = note;
                    owners++;
                }
                if (owners < 2 || anchor == null) continue;
                float hint = anchor.pageY() * height + anchor.staffStep() * gap * .5f;
                var a = localDottedEighth(labels, gray, width, height, measures, notes, m, x, hint, gap);
                if (a == null) continue;
                var b = source == gray ? a : localDottedEighth(labels, source, width, height, measures, notes, m, x, hint, gap);
                if (b != null && Math.abs(a.positionInMeasure() - b.positionInMeasure()) * span <= gap * .16
                        && Math.abs(a.pageY() - b.pageY()) * height <= gap * .16)
                    recovered.add(a);
            }
        }
        if (recovered.isEmpty()) return rests;
        recovered.addAll(rests);
        recovered.sort(java.util.Comparator.comparingInt(ScoreRestEvent::measureIndex)
                .thenComparingDouble(ScoreRestEvent::positionInMeasure));
        return List.copyOf(recovered);
    }

    private static ScoreRestEvent localDottedEighth(
            byte[] labels, byte[] pixels, int width, int height, List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes, int measure, float x, float hint, float nominalGap) {
        var frame = PrintedDirectionStaff.printedRules(pixels, width, height, x, hint, nominalGap);
        if (frame == null || Math.abs(frame[0] - hint) > nominalGap * .5f) return null;
        float gap = frame[1], top = frame[0] - gap * 4;
        int scanTop = Math.max(0, Math.round(top + gap * .25f)),
                scanBottom = Math.min(height - 1, Math.round(frame[0] + gap * .3f));
        int first = Math.max(1, Math.round(x - gap * 1.15f)), last = Math.min(width - 2, Math.round(x + gap * 1.15f));
        int left = last, right = first;
        int bodyTop = Math.max(0, Math.round(top + gap * .8f));
        int bodyBottom = Math.min(height - 1, Math.round(top + gap * 3.4f));
        for (int column = first; column <= last; column++) {
            int ink = 0;
            for (int y = bodyTop; y <= bodyBottom; y++)
                if (labels[y * width + column] == OmrMeasurePostProcessor.STEM_OR_REST
                        && (pixels[y * width + column] & 255) < 175) ink++;
            if (ink >= 2) {
                left = Math.min(left, column);
                right = Math.max(right, column);
            }
        }
        if (right - left < gap * .65f || right - left > gap * 1.3f
                || left == first || right == last || Math.abs((left + right) * .5f - x) > gap * .45f)
            return null;
        // Bounds from classified dark body pixels exclude the staff rule and the separated dot.
        boolean[] lines = new boolean[scanBottom - scanTop + 1];
        for (int y = scanTop; y <= scanBottom; y++) {
            float offset = (y - top) / gap;
            lines[y - scanTop] = Math.abs(offset - Math.round(offset)) <= .16f;
        }
        int[] ink = new int[lines.length];
        int minY = scanBottom, maxY = scanTop;
        for (int y = scanTop; y <= scanBottom; y++) {
            for (int column = left; column <= right; column++) {
                if (labels[y * width + column] == OmrMeasurePostProcessor.STEM_OR_REST
                        && (pixels[y * width + column] & 255) < 175) ink[y - scanTop]++;
            }
            if (ink[y - scanTop] >= 2) {
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
            }
        }
        var staff = new Staff(top, frame[0], gap, 0, 2);
        if (maxY - minY < gap * 1.45f || maxY - minY > gap * 2.05f) return null;
        if (!FlaggedRestContourEvidence.completeFlaggedRestContour(pixels, width, height, measures, notes, staff,
                scanTop, scanBottom, lines, left, right, minY, maxY, gap,
                true, false, false, false, false, false, ink, false, null)) return null;
        var bar = measures.get(measure);
        var dots = PrintedRestDotEvidence.augmentationDots(pixels, width, height, staff, right, bar, notes, measure);
        if (dots.size() != 1 || dots.get(0).x() - right > gap * 1.25f) return null;
        float position = ((left + right) * .5f / width - bar.left()) / (bar.right() - bar.left());
        return new ScoreRestEvent(measure, position, (minY + maxY) * .5f / height, (maxY - minY + 1f) / height,
                0, 2, .75);
    }
}
