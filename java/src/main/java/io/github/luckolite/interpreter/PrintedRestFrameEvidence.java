// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.SixteenthRestDetector.Detection;
import io.github.luckolite.interpreter.SixteenthRestDetector.RestDot;
import io.github.luckolite.interpreter.SixteenthRestDetector.Staff;
import java.util.ArrayList;
import java.util.List;

/** Aligns raster rest recovery to the printed staff frame. */
final class PrintedRestFrameEvidence {
    private PrintedRestFrameEvidence() {}

    /** Ordinary standing plates only. These seeds do not bypass any original inspectOwned guard. */
    static Detection supportedCoreFlat(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            Staff staff,
            List<ScoreNoteEvent> notes) {
        float gap = staff.gap();
        if (!Float.isFinite(staff.top())
                || !Float.isFinite(staff.bottom())
                || gap < 4
                || gap > 64
                || staff.index() < 0
                || staff.count() <= staff.index()) return new Detection(List.of(), List.of());
        int top = Math.max(0, Math.round(staff.top() + gap * .25f));
        int bottom = Math.min(height - 1, Math.round(staff.bottom() + gap * .3f));
        if (bottom < top || bottom - top + 1 > Math.ceil(4.5d * gap) + 4)
            return new Detection(List.of(), List.of());
        boolean[] narrow = new boolean[bottom - top + 1], wide = new boolean[narrow.length];
        for (int y = top; y <= bottom; y++) {
            int dark = 0, longest = 0, run = 0;
            for (int x = 0; x < width; x++)
                if ((gray[y * width + x] & 255) < 170) {
                    dark++;
                    longest = Math.max(longest, ++run);
                } else run = 0;
            float nearest = staff.top() + Math.round((y - staff.top()) / gap) * gap;
            boolean supported = dark > width * .25f || longest >= gap * 5;
            narrow[y - top] = Math.abs(y - nearest) <= gap * .2f && supported;
            wide[y - top] = Math.abs(y - nearest) <= gap * .35f && supported;
        }
        List<boolean[]> masks = new ArrayList<>();
        masks.add(narrow);
        if (!java.util.Arrays.equals(narrow, wide)) masks.add(wide);
        boolean[] edge =
                RestStaffRuleEdge.extend(gray, width, height, top, staff.top(), gap, narrow);
        if (!java.util.Arrays.equals(edge, narrow) && !java.util.Arrays.equals(edge, wide))
            masks.add(edge);
        boolean[] contrast =
                RestStaffRuleEdge.extendContrasted(
                        gray, width, height, top, staff.top(), gap, narrow);
        if (masks.stream().noneMatch(mask -> java.util.Arrays.equals(mask, contrast)))
            masks.add(contrast);
        // Complete maximal raw row runs in the union of the existing rule and body-height search
        // bounds.
        int first = Math.max(top, (int) Math.ceil(staff.top() + 2 * gap - gap * .90f));
        int last = Math.min(bottom, (int) Math.floor(staff.top() + 2 * gap + gap * .25f));
        java.util.Set<Long> seen = new java.util.HashSet<>();
        List<int[]> proposals = new ArrayList<>();
        for (int y = first; y <= last; y++)
            for (int x = 0; x < width; ) {
                if ((gray[y * width + x] & 255) >= 170) {
                    x++;
                    continue;
                }
                int left = x;
                while (x < width && (gray[y * width + x] & 255) < 170) x++;
                int right = x - 1, count = right - left + 1;
                if (left == 0 || right == width - 1 || count < gap * .7f || count > gap * 1.6f)
                    continue;
                long key = ((long) left << 32) | (right & 0xffffffffL);
                if (seen.add(key)) {
                    if (proposals.size() == 256) return new Detection(List.of(), List.of());
                    proposals.add(new int[] {left, right});
                }
            }
        List<ScoreRestEvent> rests = new ArrayList<>();
        List<RestDot> dots = new ArrayList<>();
        for (boolean[] mask : masks)
            for (int[] proposal : proposals) {
                int left = proposal[0], right = proposal[1];
                int[] ink = new int[bottom - top + 1];
                for (int y = top; y <= bottom; y++)
                    if (!mask[y - top])
                        for (int x = left; x <= right; x++)
                            if ((gray[y * width + x] & 255) < 170) ink[y - top]++;
                int[] core =
                        HalfRestRuleBody.findSupportedCore(
                                gray, width, height, staff.top(), gap, left, right, top, ink);
                if (core == null) continue;
                SixteenthRestDetector.inspectOwnedMode(
                        gray,
                        gray,
                        width,
                        height,
                        measures,
                        notes,
                        staff,
                        top,
                        bottom,
                        mask,
                        left,
                        right,
                        rests,
                        dots,
                        true,
                        false,
                        false,
                        true,
                        false,
                        false,
                        false,
                        (staff.top() + staff.bottom()) * .5f / height,
                        false,
                        core);
            }
        return SixteenthRestDetector.collected(rests, dots);
    }

    /** Keep rest masks aligned to five actual raster rules, independently of pitch fitting. */
    static List<Staff> printedRestFrames(
            byte[] gray, int width, int height, List<Staff> staffs) {
        if (gray == null || gray.length != (long) width * height || staffs == null) return staffs;
        var printed = RawStaffLineDetector.detectPrepared(gray, width, height);
        var result = new ArrayList<Staff>();
        for (var staff : staffs) {
            if (staff.pitchTrack() != null && !FlatRestRulePlane.trackFitsSeed(staff, width)) {
                result.add(staff);
                continue;
            }
            RawStaffLineDetector.StaffLines match = null;
            boolean ambiguous = false;
            for (var candidate : printed) {
                if (Math.abs(candidate.gap() - staff.gap()) > staff.gap() * .05f
                        || Math.abs(candidate.top() - staff.top()) > staff.gap() * .15f
                        || Math.abs(candidate.bottom() - staff.bottom()) > staff.gap() * .15f)
                    continue;
                boolean complete = true;
                for (int y : candidate.rows()) {
                    int ink = 0;
                    for (int x = 0; x < width; x++) if ((gray[y * width + x] & 255) < 170) ink++;
                    if (ink < Math.max(24, width * .25f)) complete = false;
                }
                if (!complete) continue;
                if (staff.pitchTrack() != null
                        && !FlatRestRulePlane.proved(
                                gray, width, height, candidate.rows(), candidate.gap())) continue;
                if (match != null) {
                    ambiguous = true;
                    break;
                }
                match = candidate;
            }
            result.add(
                    match == null || ambiguous
                            ? staff
                            : new Staff(
                                    match.top(),
                                    match.bottom(),
                                    match.gap(),
                                    staff.index(),
                                    staff.count()));
        }
        return List.copyOf(result);
    }

    static float[] restFrame(Staff staff, float x) {
        return staff.pitchTrack() == null
                ? new float[] {staff.bottom(), staff.gap()}
                : staff.pitchTrack().at(x);
    }

    static float flatY(Staff staff, float x, float sourceY) {
        return flatY(staff, x, sourceY, null);
    }

    static float flatY(
            Staff staff, float x, float sourceY, FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        float[] local = staff.pitchTrack().at(x, quarterBudget);
        return staff.bottom() + (sourceY - local[0]);
    }

    static float sourceY(Staff staff, float x, float flatY) {
        return sourceY(staff, x, flatY, null);
    }

    static float sourceY(
            Staff staff, float x, float flatY, FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        float[] local = staff.pitchTrack().at(x, quarterBudget);
        return local[0] + (flatY - staff.bottom());
    }

    /** Exact producer transport; also called separately for a dot's linked rest. */
    static ScoreRestEvent sourceCounterRest(
            ScoreRestEvent rest,
            Staff staff,
            List<MeasureRegion> measures,
            int width,
            int height,
            int first,
            int bandHeight,
            ClosedCounterRestInvocation counter) {
        var mapped = sourceRest(rest, staff, measures, width, height, first, bandHeight);
        return counter == null ? mapped : counter.mapped(rest, mapped);
    }

    static ScoreRestEvent sourceRest(
            ScoreRestEvent rest,
            Staff staff,
            List<MeasureRegion> measures,
            int width,
            int height,
            int first,
            int bandHeight) {
        return sourceRest(rest, staff, measures, width, height, first, bandHeight, null);
    }

    static ScoreRestEvent sourceRest(
            ScoreRestEvent rest,
            Staff staff,
            List<MeasureRegion> measures,
            int width,
            int height,
            int first,
            int bandHeight,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        MeasureRegion region = measures.get(rest.measureIndex());
        float x =
                (region.left() + rest.positionInMeasure() * (region.right() - region.left()))
                        * width;
        float y = sourceY(staff, x, first + rest.pageY() * bandHeight, quarterBudget) / height;
        float h = rest.pageHeight() * bandHeight / height;
        return (quarterBudget == null || quarterBudget.allocate(1, 256)
                ? new ScoreRestEvent(
                        rest.measureIndex(),
                        rest.positionInMeasure(),
                        y,
                        h,
                        rest.staffIndex(),
                        rest.staffCount(),
                        rest.durationBeats(),
                        rest.kind())
                : null);
    }
}
