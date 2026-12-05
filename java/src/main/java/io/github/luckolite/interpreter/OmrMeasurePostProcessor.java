// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/** Converts the segmentation model's semantic pixel labels into the measure rectangles used by the viewer. */
final class OmrMeasurePostProcessor {
    static final byte STEM_OR_REST = 1;
    static final byte NOTEHEAD = 2;
    static final byte CLEF_OR_KEY = 3;
    static final byte STAFF = 4;
    static final byte SYMBOL = 5;

    /** Upper violin writing can place a head this far beyond the five staff lines. */
    static final float MAX_HEAD_LEDGER_GAPS = 6.75f;

    /** Faint scanned barlines are commonly mid-gray after PDF rendering. */
    static final int RAW_BARLINE_DARK = 205;

    /** Two staves in one grand staff are close; consecutive compact violin systems are not. */
    private static final float MAX_GRAND_STAFF_SEPARATION_GAPS = 6.75f;

    /** A printed bracket/shared barline is stronger evidence than whitespace. Duet and orchestral
     * layouts can leave a wider gap between connected staves than a compact grand staff does. */
    static final float MAX_CONNECTED_STAFF_SEPARATION_GAPS = 16f;
    // An ensemble voice can be isolated by a lyric line while sharing its interior bar columns.
    private static final float MAX_ALIGNED_CONNECTED_STAFF_SEPARATION_GAPS = 18f;
    private static final float MAX_MULTIPLE_RULE_STAFF_SEPARATION_GAPS = 80f;


    private OmrMeasurePostProcessor() {}

    static List<MeasureRegion> process(byte[] labels, int width, int height) {
        return process(labels, null, width, height);
    }

    static List<MeasureRegion> process(byte[] labels, byte[] gray, int width, int height) {
        return process(labels, gray, width, height, labels);
    }

    /** Reframe playable headers without reclassifying numeral stems as barlines.
     * Geometry keeps the original segmentation; only header trimming uses the cleaned labels. */
    static List<MeasureRegion> process(
            byte[] labels, byte[] gray, int width, int height, byte[] headerLabels) {
        return process(labels, gray, width, height, headerLabels, null);
    }

    static List<MeasureRegion> process(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            byte[] headerLabels,
            SelectedMeasureOrigins origins) {
        if (labels == null || headerLabels == null || headerLabels.length != labels.length)
            return List.of();
        return detectSystems(labels, gray, width, height, origins).measures(headerLabels, origins);
    }

    static StaffSystems detectSystems(
            byte[] labels, byte[] gray, int width, int height, SelectedMeasureOrigins origins) {
        return detectSystems(labels, gray, gray, width, height, origins);
    }

    static StaffSystems detectSystems(
            byte[] labels, byte[] gray, byte[] source, int width, int height,
            SelectedMeasureOrigins origins) {
        if (labels == null || width <= 0 || height <= 0 || labels.length != width * height)
            return new StaffSystems(List.of(), null, width, height);
        if (gray != null && gray.length != labels.length) gray = null;
        if (origins != null) origins.begin(labels, gray, width, height);
        List<StaffRun> staffs = findStaffs(labels, gray, width, height, origins);
        if (source != gray && source != null && source.length == labels.length)
            removeExteriorArtworkStaffs(staffs, gray, source, width, height);
        if (staffs.isEmpty()) return new StaffSystems(List.of(), gray, width, height);
        if (gray != null && staffs.size() > 1) {
            byte[] raster = gray;
            staffs.removeIf(staff -> unsupportedFullWidthStaff(raster, width, height, staff));
        }
        if (gray != null && staffs.size() > 1) restoreSlopingOpening(staffs, labels, gray, width, height, origins);
        List<SystemRun> systems = mergeAlignedStaffs(staffs, labels, gray, width, height);
        if (gray != null) recoverLeadingInsetStack(systems, gray, width, height);
        recoverIndependentGrandStaffBars(systems, labels, gray, width, height);
        recoverFaintConnectedBars(systems, labels, gray, width, height);
        recoverWideGrandStaffRepeats(systems, gray, width, height);
        if (gray != null)
            for (int i = systems.size() - 2; i >= 0; i--)
                if (isUpperOssia(systems.get(i), systems.get(i + 1), labels, width, height))
                    systems.remove(i);
        return new StaffSystems(systems, gray, width, height);
    }

    /** Paper correction can lighten image texture enough to admit unsupported edge rows. */
    private static void removeExteriorArtworkStaffs(
            List<StaffRun> staffs, byte[] prepared, byte[] original, int width, int height) {
        if (staffs.size() < 4 || prepared == null) return;
        int first = Integer.MAX_VALUE, last = Integer.MIN_VALUE, printed = 0;
        for (var staff : staffs) {
            if (!hasPrintedStaff(original, width, height, staff)) continue;
            first = Math.min(first, staff.top);
            last = Math.max(last, staff.bottom);
            printed++;
        }
        if (printed < 3) return;
        final int firstPrinted = first, lastPrinted = last;
        staffs.removeIf(staff -> {
            if (staff.bottom >= firstPrinted && staff.top <= lastPrinted) return false;
            PrintedStaffAdmission.Rules rules = (line, x) -> {
                if (staff.track != null) {
                    float[] at = staff.track.at(x);
                    return at[0] - (4 - line) * at[1];
                }
                return staff.top + line * staff.gap + staff.slope * (x - width * .5f);
            };
            var source = PrintedStaffAdmission.evidence(
                    original, width, height, staff.left, staff.right, staff.gap, rules);
            if (source.admitted()) return false;
            var corrected = PrintedStaffAdmission.railEvidence(
                    prepared, width, height, staff.left, staff.right, staff.gap, rules);
            return !corrected.printed();
        });
    }

    private static boolean hasPrintedStaff(byte[] gray, int width, int height, StaffRun staff) {
        int supported = 0;
        for (int sample = 1; sample <= 5; sample++) {
            int x = staff.left + (staff.right - staff.left) * sample / 6;
            if (horizontalStaffBeside(gray, width, height, x, staff.top,
                    staff.gap, staff.slope, staff.track) && ++supported >= 2) return true;
        }
        return false;
    }

    /** Extend an inset tilted opening only when the restored prefix owns a printed rest count. */
    private static void restoreSlopingOpening(List<StaffRun> staffs, byte[] labels, byte[] gray,
            int width, int height, SelectedMeasureOrigins origins) {
        var first = staffs.get(0);
        var next = staffs.get(1);
        float gap = first.gap;
        if (first.track != null || Math.abs(first.slope) < .025f || gap < 7
                || first.left - next.left < 15 * gap || first.top + gap * 8 > next.top
                || first.boundaries.size() < 3) return;
        int leftSample = first.left - Math.round(15 * gap);
        int rightSample = first.left + Math.round(8 * gap);
        var leftRules = PrintedDirectionStaff.printedRules(gray, width, height, leftSample,
                first.bottom + first.slope * (leftSample - width * .5f), gap);
        var rightRules = PrintedDirectionStaff.printedRules(gray, width, height, rightSample,
                first.bottom + first.slope * (rightSample - width * .5f), gap);
        if (leftRules == null || rightRules == null || Math.abs(leftRules[1] - rightRules[1]) > .08f * gap)
            return;
        float slope = (rightRules[0] - leftRules[0]) / (rightSample - leftSample);
        if (slope * first.slope <= 0 || Math.abs(slope - first.slope) < .006f
                || Math.abs(slope - first.slope) > .045f) return;
        float bottom = leftRules[0] + slope * (width * .5f - leftSample);
        int[] rows = new int[5];
        for (int i = 0; i < rows.length; i++) rows[i] = Math.round(bottom - (4 - i) * gap);
        int[] columns = StaffEndpointInk.rawStaffColumns(gray, width, height, rows, gap, slope);
        int leftLimit = Math.max(0, first.left - Math.round(36 * gap));
        int left = first.left, missed = 0;
        for (int x = first.left; x >= leftLimit; x--) {
            if (columns[x] >= 4) {
                left = x;
                missed = 0;
            } else if (++missed > 2 * gap) break;
        }
        if (first.left - left < 15 * gap) return;
        var boundaries = findBoundaries(labels, gray, width, height, rows, gap, left, first.right, slope);
        if (boundaries.size() != first.boundaries.size() + 1
                || !boundaries.subList(2, boundaries.size()).equals(
                        first.boundaries.subList(1, first.boundaries.size()))) return;
        int restEnd = boundaries.get(1);
        int restStart = left + Math.round(8 * gap);
        int inset = Math.round(gap * .55f);
        if (restEnd + 4 * gap >= first.left || restEnd - restStart < 7 * gap) return;
        var region = new MeasureRegion(restStart / (float) width, (restEnd - inset) / (float) width,
                (rows[0] + slope * (left - width * .5f) - gap * 2.1f) / height,
                (rows[4] + slope * (restEnd - width * .5f) + gap * 2.1f) / height);
        if (MultiMeasureRestDetector.detect(labels, gray, width, height, List.of(region), List.of()).isEmpty())
            return;
        var restored = new StaffRun(rows[0], rows[4], gap, left, first.right, boundaries, slope, null);
        if (origins != null) origins.born(restored, rows, gap, left, first.right, slope, null);
        staffs.set(0, restored);
    }

    /** Several reduced lanes can begin together over the same printed, left-margin bracket. */
    private static void recoverLeadingInsetStack(List<SystemRun> systems, byte[] gray, int width, int height) {
        for (int i = systems.size() - 1; i >= 2; i--) {
            var joined = systems.get(i);
            var middle = systems.get(i - 1);
            var upper = systems.get(i - 2);
            if (joined.members.size() != 2 || middle.members.size() != 1 || upper.members.size() != 1)
                continue;
            var principal = joined.lastStaff;
            var first = upper.firstStaff;
            var next = middle.firstStaff;
            var lower = joined.firstStaff;
            float gap = principal.gap;
            if (lower.gap > gap * .8f || Math.abs(first.gap - next.gap) > next.gap * .15f
                    || Math.abs(next.gap - lower.gap) > lower.gap * .15f
                    || next.top - first.bottom > gap * 12 || lower.top - next.bottom > gap * 12
                    || Math.abs(next.left - first.left) > gap * 1.6f
                    || Math.abs(next.right - first.right) > gap * 1.6f
                    || first.boundaries.size() != next.boundaries.size()) continue;
            boolean aligned = true;
            for (int boundary = 0; boundary < first.boundaries.size(); boundary++) {
                float tolerance = boundary == 0 || boundary == first.boundaries.size() - 1
                        ? gap * 1.6f : gap * .65f;
                if (Math.abs(first.boundaries.get(boundary) - next.boundaries.get(boundary)) > tolerance)
                    aligned = false;
            }
            if (!aligned) continue;
            boolean bracket = false;
            int radius = Math.round(gap * 1.7f);
            for (int x = Math.max(0, principal.left - radius);
                    x <= Math.min(width - 1, principal.left + radius) && !bracket; x++)
                bracket = staggeredCueBracket(gray, width, height, x, first, principal, gap)
                        && horizontalStaffBeside(gray, width, height, x,
                                principal.top, principal.gap, principal.slope, principal.track);
            if (!bracket) continue;
            var combined = new SystemRun(first);
            combined.members.add(next);
            combined.members.addAll(joined.members);
            combined.lastStaff = principal;
            combined.bottom = joined.bottom;
            combined.gap = joined.gap;
            combined.boundaries = joined.boundaries;
            systems.set(i - 2, combined);
            systems.remove(i);
            systems.remove(i - 1);
            i -= 2;
        }
    }

    /** An inset ossia shares the principal staff's time and does not start a system of its own. */
    private static boolean isUpperOssia(
            SystemRun candidate, SystemRun principal, byte[] labels, int width, int height) {
        if (candidate.members.size() != 1 || principal.members.size() != 1) return false;
        var above = candidate.firstStaff;
        var below = principal.firstStaff;
        float gap = below.gap;
        int span = below.right - below.left, inset = above.left - below.left;
        int distance = below.top - above.bottom;
        if (gap < 7 || above.gap < gap * .50f || above.gap > gap * .84f
                || span < width * .65f || inset < span * .42f
                || above.right - above.left > span * .55f
                || distance < gap * 4 || distance > gap * 12
                || Math.abs(above.slope - below.slope) > .025f) return false;
        var smallBars = candidate.boundaries;
        var fullBars = principal.boundaries;
        int first = fullBars.size() - smallBars.size();
        if (smallBars.size() < 3 || first < 2) return false;
        for (int i = 0; i < smallBars.size(); i++)
            if (Math.abs(smallBars.get(i) - fullBars.get(first + i)) > gap) return false;
        int clefInk = countLabel(labels, width, height, CLEF_OR_KEY,
                Math.round(above.left - above.gap), Math.round(above.left + 3 * above.gap),
                Math.round(above.top - above.gap), Math.round(above.bottom + above.gap));
        return clefInk < above.gap * .45f;
    }

    /** Edge-to-edge regions need repeated physical rails to qualify as a system. */
    private static boolean unsupportedFullWidthStaff(
            byte[] gray, int width, int height, StaffRun staff) {
        if (staff.left > width * .04f || staff.right < width * .96f
                || staff.boundaries.size() != 2) return false;
        float gap = staff.gap;
        int stride = Math.max(2, Math.round(gap * .8f));
        int radius = Math.max(1, Math.round(gap * .22f));
        int limit = width * 7 / 8, samples = 0, supported = 0;
        for (int x = width / 8; x < limit; x += stride) {
            float[] local = staff.track == null ? null : staff.track.at(x);
            float bottom = local == null ? staff.bottom + staff.slope * (x - width * .5f) : local[0];
            float localGap = local == null ? gap : local[1];
            int rules = 0;
            for (int i = 0; i < 5; i++) {
                int y = Math.round(bottom - i * localGap);
                if (thinHorizontalInk(gray, width, height, x, y, radius, localGap)) rules++;
            }
            samples++;
            if (rules >= 3) supported++;
        }
        return samples >= 12 && supported < samples * .08f;
    }

    record StaffSystems(List<SystemRun> systems, byte[] gray, int width, int height) {
        List<MeasureRegion> measures(byte[] headerLabels, SelectedMeasureOrigins origins) {
            return measures(headerLabels, origins, null);
        }

        List<MeasureRegion> measures(
                byte[] headerLabels, SelectedMeasureOrigins origins, Consumer<MeasureRegion> onProvisionalMeasure) {
            List<MeasureRegion> result = new ArrayList<>();
            for (int i = 0; i < systems.size(); i++) {
                SystemRun system = systems.get(i);
                // Header trimming must see the same ledger range as note recognition.
                // Stop halfway to adjacent systems so their heads cannot trim this header.
                float headTop = system.top - system.gap * MAX_HEAD_LEDGER_GAPS;
                float headBottom = system.bottom + system.gap * MAX_HEAD_LEDGER_GAPS;
                if (i > 0) headTop = Math.max(headTop, (systems.get(i - 1).bottom + system.top) / 2f);
                if (i + 1 < systems.size())
                    headBottom = Math.min(headBottom, (system.bottom + systems.get(i + 1).top) / 2f);
                if (i > 0 && i == systems.size() - 1
                        && system.members.size() == 1 && systems.get(i - 1).members.size() > 1
                        && bottomRailCrossesPage(gray, width, height, system.firstStaff)) continue;
                if (i > 0
                        && i == systems.size() - 1
                        && system.members.size() == 1
                        && system.boundaries.size() == 2
                        && unusedManuscriptStaff(
                                headerLabels,
                                gray,
                                width,
                                height,
                                system.firstStaff,
                                headTop,
                                headBottom)
                        && hasStaffNotes(headerLabels, width, height, systems.get(i - 1)))
                    continue;
                addMeasures(
                        headerLabels,
                        gray,
                        width,
                        height,
                        system,
                        result,
                        headTop,
                        headBottom,
                        i + 1 == systems.size(),
                        origins,
                        onProvisionalMeasure);
            }
            // Systems already run top to bottom and their boundaries left to right.
            // Sorting tilted measure boxes by their top edge reverses an uphill row.
            return List.copyOf(result);
        }
    }

    /** A cropped row still anchors the vertical extent of the complete system above. */
    private static boolean bottomRailCrossesPage(byte[] gray, int width, int height, StaffRun staff) {
        float gap = staff.gap;
        if (gray == null || gap < 6 || height - staff.bottom > gap * .80f
                || staff.right - staff.left < width * .55f) return false;
        int radius = Math.round(gap * 1.55f);
        int left = Math.max(radius, staff.left + radius);
        int right = Math.min(width - radius - 1, staff.right - radius);
        if (right <= left) return false;
        int complete = 0, cropped = 0, longestCrop = 0, edgeContacts = 0;
        int[] rails = new int[4];
        for (int i = 0; i < 24; i++) {
            int x = Math.round(left + (right - left) * (i + .5f) / 24);
            float[] phase = staff.track == null ? null : staff.track.at(x);
            float localGap = phase == null ? gap : phase[1];
            float bottom = phase == null ? staff.bottom + staff.slope * (x - width * .5f) : phase[0];
            boolean found = true;
            for (int line = 0; line < 4; line++) {
                rails[line] = edgeStaffRail(gray, width, height, x, radius,
                        bottom - (4 - line) * localGap, localGap, staff.slope);
                if (rails[line] < 0) {
                    found = false;
                    break;
                }
            }
            if (found) {
                float spacing = (rails[3] - rails[0]) / 3f;
                for (int line = 1; line < 4; line++)
                    if (Math.abs(rails[line] - rails[line - 1] - spacing) > localGap * .20f)
                        found = false;
                if (Math.abs(spacing - localGap) > localGap * .17f) found = false;
                if (found) {
                    float fifth = rails[3] + spacing;
                    int finalRail = edgeStaffRail(gray, width, height, x, radius, fifth, spacing, staff.slope);
                    if (finalRail >= 0) {
                        complete++;
                        if (finalRail == height - 1) edgeContacts++;
                    } else if (fifth >= height - .5f) {
                        longestCrop = Math.max(longestCrop, ++cropped);
                        continue;
                    }
                }
            }
            cropped = 0;
        }
        if (complete < 6) return false;
        if (height - staff.bottom <= gap * .6f && longestCrop >= 5) return true;
        // A descending row can still show its fifth rail against the crop at the right.
        // Its left system rule must independently continue below all five lines.
        return edgeContacts >= 2 && staff.boundaries.size() >= 3
                && clippedLeftSystemRule(gray, width, height, staff);
    }

    private static boolean clippedLeftSystemRule(byte[] gray, int width, int height, StaffRun staff) {
        float gap = staff.gap;
        int left = Math.max(0, Math.round(staff.left - gap * 1.5f));
        int right = Math.min(width - 1, Math.round(staff.left + gap * .25f));
        for (int x = left; x <= right; x++) {
            float bottom = staff.bottom + staff.slope * (x - width * .5f);
            if (height - 1 - bottom < .70f * gap) continue;
            int top = Math.max(0, Math.round(bottom - 3.5f * gap));
            if ((gray[(height - 1) * width + x] & 255) >= RAW_BARLINE_DARK) continue;
            int blank = 0;
            for (int y = top; y < height && blank <= 2; y++)
                if ((gray[y * width + x] & 255) >= RAW_BARLINE_DARK) blank++;
            if (blank <= 2) return true;
        }
        return false;
    }

    private static int edgeStaffRail(byte[] gray, int width, int height, int x, int radius,
            float expected, float gap, float slope) {
        int first = Math.max(0, Math.round(expected - gap * .30f));
        int last = Math.min(height - 1, Math.round(expected + gap * .30f));
        int best = -1, support = (int) Math.ceil((2 * radius + 1) * .65f);
        for (int y = first; y <= last; y++) {
            int hits = 0;
            for (int dx = -radius; dx <= radius; dx++) {
                int row = y + Math.round(dx * slope);
                if (row >= 0 && row < height && (gray[row * width + x + dx] & 255) < RAW_BARLINE_DARK)
                    hits++;
            }
            if (hits > support || hits == support
                    && (best < 0 || Math.abs(y - expected) < Math.abs(best - expected))) {
                support = hits;
                best = y;
            }
        }
        return best;
    }

    /** A set of spare manuscript rules has no playable measure. Require the raster to
     * corroborate the lack of symbols so a missed rest or unlabelled bar can keep the system. */
    private static boolean unusedManuscriptStaff(
            byte[] labels, byte[] gray, int width, int height, StaffRun staff,
            float headTop, float headBottom) {
        if (gray == null) return false;
        if (countLabel(labels, width, height, NOTEHEAD, staff.left, staff.right,
                Math.round(headTop), Math.round(headBottom)) != 0) return false;
        int minStroke = Math.max(3, Math.round(staff.gap * .32f));
        for (int x = staff.left; x <= staff.right; x++) {
            float[] phase = staff.track == null ? null : staff.track.at(x);
            float bottom = phase == null
                    ? staff.bottom + staff.slope * (x - width * .5f) : phase[0];
            float localGap = phase == null ? staff.gap : phase[1];
            int top = Math.max(0, Math.round(bottom - 5 * localGap));
            int end = Math.min(height - 1, Math.round(bottom + localGap));
            int run = 0;
            for (int y = top; y <= end; y++) {
                int pixel = y * width + x;
                if (labels[pixel] == CLEF_OR_KEY || labels[pixel] == STEM_OR_REST) return false;
                float line = (bottom - y) / localGap;
                boolean nearRule = line >= -.25f && line <= 4.25f
                        && Math.abs(line - Math.round(line)) <= .22f;
                if (!nearRule && (gray[pixel] & 255) < RAW_BARLINE_DARK) {
                    if (++run >= minStroke) return false;
                } else {
                    run = 0;
                }
            }
        }
        return true;
    }

    private static boolean hasStaffNotes(byte[] labels, int width, int height, SystemRun system) {
        return countLabel(
                        labels,
                        width,
                        height,
                        NOTEHEAD,
                        system.firstStaff.left,
                        system.lastStaff.right,
                        Math.round(system.top - system.gap),
                        Math.round(system.bottom + system.gap))
                >= Math.max(2, Math.round(system.gap * system.gap * .1f));
    }

    /** Carry creation rows only along a real same-frame object replacement. */
    private static StaffRun retainedStaffOrigin(
            SelectedMeasureOrigins origins, StaffRun previous, StaffRun replacement) {
        if (origins != null)
            origins.replaced(
                    previous,
                    replacement,
                    replacement.gap,
                    replacement.left,
                    replacement.right,
                    replacement.slope,
                    replacement.track);
        return replacement;
    }

    private static void replaceStaff(
            List<StaffRun> result,
            int index,
            StaffRun replacement,
            SelectedMeasureOrigins origins) {
        StaffRun previous = result.get(index);
        result.set(index, retainedStaffOrigin(origins, previous, replacement));
    }

    private static List<StaffRun> findStaffs(byte[] labels, byte[] gray, int width, int height) {
        return findStaffs(labels, gray, width, height, null);
    }

    private static List<StaffRun> findStaffs(
            byte[] labels, byte[] gray, int width, int height, SelectedMeasureOrigins origins) {
        var restBoundaries = PrintedQuarterRestBoundary.forRaster(gray, width, height);
        float slope = StaffLabelProjection.estimateStaffSlope(labels, width, height);
        int[] rowStrength = new int[height];
        float centerX = width / 2f;
        int staffPixelCount = StaffLabelProjection.projectStaffLabels(labels, 0, width, height, slope, rowStrength);
        int minimumStrength = Math.max(10, width / 80);
        byte[] semanticGray = gray;
        if (gray != null && slope != 0f) {
            semanticGray = new byte[gray.length];
            Arrays.fill(semanticGray, (byte) 255);
            for (int y = 0; y < height; y++)
                for (int x = 0; x < width; x++) {
                    int originalY = y + Math.round(slope * (x - width * .5f));
                    if (originalY >= 0 && originalY < height)
                        semanticGray[y * width + x] = gray[originalY * width + x];
                }
        }
        List<RawStaffLineDetector.StaffLines> semanticStaffs =
                slope == 0f
                        ? RawStaffLineDetector.detectFromStrength(
                                rowStrength, minimumStrength, height, gray, width)
                        : RawStaffLineDetector.detectValidatedFromStrength(
                                rowStrength, minimumStrength, height, semanticGray, width);

        // Reuse only sparse immutable staff evidence across at least three staff ranges.
        // The row-major order and exact original deskew expression stay unchanged.
        int[] staffXs = null, staffYs = null;
        if (semanticStaffs.size() >= 3
                && width > 0
                && height > 0
                && (long) width * height == labels.length
                && staffPixelCount <= labels.length / 4) {
            staffXs = new int[staffPixelCount];
            staffYs = new int[staffPixelCount];
            int staffIndex = 0;
            for (int y = 0; y < height; y++)
                for (int x = 0; x < width; x++)
                    if (labels[y * width + x] == STAFF) {
                        staffXs[staffIndex] = x;
                        staffYs[staffIndex++] = Math.round(y - slope * (x - centerX));
                    }
        }

        List<StaffRun> result = new ArrayList<>();
        List<StaffRun> shortCandidates = new ArrayList<>();
        for (RawStaffLineDetector.StaffLines semantic : semanticStaffs) {
            int[] rows = semantic.rows();
            float gap = semantic.gap();
            StaffPitchTrack track =
                    StaffPitchTrack.detectForMeasures(gray, width, height, rows[0], rows[4], gap);
            int top = Math.max(0, Math.round(rows[0] - gap * 0.65f));
            int bottom = Math.min(height - 1, Math.round(rows[4] + gap * 0.65f));
            int[] columns = new int[width];
            if (staffXs != null) {
                for (int index = 0; index < staffXs.length; index++)
                    if (staffYs[index] >= top && staffYs[index] <= bottom)
                        columns[staffXs[index]]++;
            } else {
                for (int y = 0; y < height; y++)
                    for (int x = 0; x < width; x++)
                        if (labels[y * width + x] == STAFF) {
                            int deskewedY = Math.round(y - slope * (x - centerX));
                            if (deskewedY >= top && deskewedY <= bottom) columns[x]++;
                        }
            }
            int total = Arrays.stream(columns).sum();
            int left = StaffEndpointInk.percentileColumn(columns, total, 0.012f);
            int right = StaffEndpointInk.percentileColumn(columns, total, 0.988f);
            BitSet barColumns = null;
            if (gray != null) {
                int[] printed = StaffEndpointInk.rawStaffColumns(gray, width, height, rows, gap, slope);
                int printedTotal = Arrays.stream(printed).sum();
                int printedLeft = StaffEndpointInk.percentileColumn(printed, printedTotal, .012f);
                int printedRight = StaffEndpointInk.percentileColumn(printed, printedTotal, .988f);
                if (printedLeft < left && StaffEndpointInk.continuousStaffExtension(printed, printedLeft, left))
                    left = printedLeft;
                if (printedRight > right && StaffEndpointInk.continuousStaffExtension(printed, right, printedRight))
                    right = printedRight;
                int continuedRight = StaffEndpointInk.continuousPrintedRight(printed, right, gap);
                if (StaffEndpointInk.clippedClosingHead(
                        labels, width, height, right, continuedRight, rows, gap, slope))
                    right = continuedRight;
                // A clipped final head may continue along independently contrasted rules.
                int contrastedRight = right;
                if (StaffEndpointInk.clippedClosingHead(
                        labels,
                        width,
                        height,
                        right,
                        Math.min(width - 1, right + Math.round(gap * 6)),
                        rows,
                        gap,
                        slope))
                    contrastedRight =
                            StaffEndpointInk.contrastedClosingExtent(
                                    gray, width, height, right, rows, gap, slope, track);
                if (StaffEndpointInk.clippedClosingHead(
                        labels, width, height, right, contrastedRight, rows, gap, slope))
                    right = contrastedRight;
                // Very faded horizontal rules may disappear while the closing
                // bar remains clear. A verified full-height bar can preserve
                // those final notes without guessing a regular measure width.
                barColumns = findBarlineColumns(
                        labels, gray, width, height, rows, gap, left, width - 1, slope, track);
                List<Integer> outer = MeasureBoundaryColumns.measureBoundaries(
                        barColumns, width, rows, gap, left, width - 1, slope, track, restBoundaries);
                if (outer.size() > 2) {
                    int closing = outer.get(outer.size() - 2);
                    if (closing > right && closing - right < width * .25f) right = closing;
                }
                int curvedRight =
                        CurvedStaffTail.closingBar(gray, width, height, right, rows[4], gap, slope);
                if (StaffEndpointInk.clippedClosingHead(labels, width, height, right, curvedRight, rows, gap, slope))
                    right = curvedRight;
                if (track != null) {
                    int[] trackedColumns =
                            StaffEndpointInk.rawStaffColumns(gray, width, height, rows, gap, slope, track);
                    int trackedRight = StaffEndpointInk.continuousPrintedRight(trackedColumns, right, gap);
                    if (StaffEndpointInk.clippedClosingHead(
                            labels, width, height, right, trackedRight, rows, gap, slope))
                        right = trackedRight;
                }
            }
            boolean fullStaff = right - left >= Math.max(width / 4, Math.round(gap * 18f))
                    || ShortFinalStaff.proved(labels, gray, width, height, rows, gap, left, right, slope);
            if (fullStaff || (slope == 0f && right - left >= gap * 9)) {
                if (barColumns == null)
                    barColumns = findBarlineColumns(
                            labels, gray, width, height, rows, gap, left, right, slope, track);
                List<Integer> boundaries = MeasureBoundaryColumns.measureBoundaries(
                        barColumns, width, rows, gap, left, right, slope, track, restBoundaries);
                if (boundaries.size() >= 2) {
                    var accepted = new StaffRun(
                            rows[0], rows[4], gap, left, right, boundaries, slope, track);
                    if (origins != null)
                        origins.born(accepted, rows, gap, left, right, slope, track);
                    if (fullStaff) result.add(accepted);
                    else shortCandidates.add(accepted);
                }
            }
        }
        recoverRawStaffs(labels, gray, width, height, result, 0f, gray, origins);
        // A tilted system may lose every staff label while retaining clear printed rules.
        if (gray != null && Math.abs(slope) > .001f)
            recoverRawStaffs(labels, gray, width, height, result, slope, semanticGray, origins);
        for (StaffRun cue : shortCandidates) {
            boolean partner = false;
            for (StaffRun full : result)
                if (insetCueStaff(gray, width, height, cue, full)) partner = true;
            if (partner
                    && countLabel(
                                    labels,
                                    width,
                                    height,
                                    NOTEHEAD,
                                    cue.left,
                                    cue.right,
                                    Math.round(cue.top - cue.gap * 2),
                                    Math.round(cue.bottom + cue.gap * 2))
                            >= cue.gap * cue.gap * .4f) result.add(cue);
        }
        List<StaffRun> snapshot = List.copyOf(result);
        for (StaffRun proved : snapshot) {
            if (proved.track == null) continue;
            float minimumTop = Float.MAX_VALUE, maximumBottom = -Float.MAX_VALUE;
            for (float fraction :
                    new float[] {
                        proved.left / (float) width,
                        .15f,
                        .35f,
                        .5f,
                        .65f,
                        .85f,
                        proved.right / (float) width
                    }) {
                float[] at = proved.track.at(width * fraction);
                minimumTop = Math.min(minimumTop, at[0] - 4 * at[1]);
                maximumBottom = Math.max(maximumBottom, at[0]);
            }
            float topLimit = minimumTop - proved.gap * .7f,
                    bottomLimit = maximumBottom + proved.gap * .7f;
            for (StaffRun other : snapshot) {
                if (other == proved
                        || other.track != null
                        || other.top < topLimit
                        || other.bottom > bottomLimit) continue;
                // A cue can occupy the vertical envelope without sharing the curved printed rules.
                // Duplicate projections must cover most of the same horizontal staff span.
                int overlap =
                        Math.min(other.right, proved.right) - Math.max(other.left, proved.left);
                if (overlap < (proved.right - proved.left) * .75f) continue;
                if (other.gap < proved.gap * .68f
                        || Math.abs(other.gap - proved.gap) < proved.gap * .18f)
                    result.remove(other);
            }
        }
        for (int index = 0; index < result.size(); index++) {
            var staff = result.get(index);
            int printedLeft =
                    PrintedStaffExtent.left(
                            gray,
                            labels,
                            width,
                            height,
                            staff.left,
                            staff.right,
                            staff.boundaries.get(1),
                            staff.gap,
                            (line, x) ->
                                    staff.track == null
                                            ? staff.top
                                                    + line * staff.gap
                                                    + staff.slope * (x - width * .5f)
                                            : staff.track.at(x)[0]
                                                    - (4 - line) * staff.track.at(x)[1]);
            int printedRight =
                    PrintedStaffExtent.right(
                            gray,
                            width,
                            height,
                            staff.left,
                            staff.right,
                            staff.gap,
                            (line, x) ->
                                    staff.track == null
                                            ? staff.top
                                                    + line * staff.gap
                                                    + staff.slope * (x - width * .5f)
                                            : staff.track.at(x)[0]
                                                    - (4 - line) * staff.track.at(x)[1]);
            if (printedRight < staff.right) {
                int[] ruleRows = new int[5];
                for (int line = 0; line < 5; line++)
                    ruleRows[line] = Math.round(staff.top + line * staff.gap);
                int[] continuation =
                        StaffEndpointInk.rawStaffColumns(
                                gray, width, height, ruleRows, staff.gap, staff.slope, staff.track);
                if (StaffEndpointInk.continuousPrintedRight(continuation, printedRight, staff.gap) >= staff.right - 1
                        && StaffEndpointInk.verifiedClosingBoundary(
                                labels,
                                gray,
                                width,
                                height,
                                staff.right,
                                ruleRows,
                                staff.gap,
                                staff.slope,
                                staff.track)) printedRight = staff.right;
            }
            if (printedLeft <= staff.left && printedRight >= staff.right) continue;
            var boundaries = new ArrayList<Integer>();
            boundaries.add(printedLeft);
            for (int b : staff.boundaries)
                if (b > printedLeft && b < printedRight) boundaries.add(b);
            boundaries.add(printedRight);
            if (boundaries.size() >= 2)
                replaceStaff(
                        result,
                        index,
                        new StaffRun(
                                staff.top,
                                staff.bottom,
                                staff.gap,
                                printedLeft,
                                printedRight,
                                List.copyOf(boundaries),
                                staff.slope,
                                staff.track),
                        origins);
        }
        var admission = new java.util.IdentityHashMap<StaffRun, PrintedStaffAdmission.Evidence>();
        float firstPrinted = Float.POSITIVE_INFINITY, lastPrinted = Float.NEGATIVE_INFINITY;
        for (StaffRun staff : result) {
            var evidence =
                    PrintedStaffAdmission.evidence(
                            gray,
                            width,
                            height,
                            staff.left,
                            staff.right,
                            staff.gap,
                            (line, x) -> {
                                if (staff.track != null) {
                                    float[] at = staff.track.at(x);
                                    return at[0] - (4 - line) * at[1];
                                }
                                return staff.top
                                        + line * staff.gap
                                        + staff.slope * (x - width * .5f);
                            });
            admission.put(staff, evidence);
            if (evidence.printed()) {
                float center = (staff.top + staff.bottom) * .5f;
                firstPrinted = Math.min(firstPrinted, center);
                lastPrinted = Math.max(lastPrinted, center);
            }
        }
        var unsupportedInterior = new ArrayList<StaffRun>();
        for (StaffRun staff : result) {
            if (staff.track != null) continue;
            StaffRun above = null, below = null;
            for (StaffRun witness : result) {
                if (!admission.get(witness).printed()) continue;
                if (witness.bottom < staff.top && (above == null || witness.bottom > above.bottom))
                    above = witness;
                if (witness.top > staff.bottom && (below == null || witness.top < below.top))
                    below = witness;
            }
            if (above == null || below == null) continue;
            boolean unsupportedScale =
                    InteriorStaffScaleEvidence.unsupported(
                            gray,
                            width,
                            height,
                            staff.left,
                            staff.right,
                            staff.gap,
                            (line, x) ->
                                    staff.top + line * staff.gap + staff.slope * (x - width * .5f),
                            admission.get(staff),
                            above.gap,
                            below.gap);
            boolean unsupportedFrame =
                    !admission.get(staff).printed()
                            && staff.slope == 0f
                            && above.slope == 0f
                            && below.slope == 0f
                            && RawStaffLineDetector.unsupportedInteriorFrame(
                                    regularStaffFrame(above),
                                    regularStaffFrame(staff),
                                    regularStaffFrame(below),
                                    gray,
                                    width,
                                    height);
            if (unsupportedScale || unsupportedFrame) {
                if (StaffPitchTrack.detectForMeasures(
                                gray, width, height, staff.top, staff.bottom, staff.gap)
                        == null) unsupportedInterior.add(staff);
            }
        }
        result.removeAll(unsupportedInterior);
        final float first = firstPrinted, last = lastPrinted;
        result.removeIf(
                staff ->
                        !PrintedStaffAdmission.admitted(
                                admission.get(staff),
                                (staff.top + staff.bottom) * .5f,
                                first,
                                last));
        for (var seed : RegionalStaffSeeds.detect(labels, gray, width, height)) {
            int[] rows = new int[5];
            for (int line = 0; line < 5; line++)
                rows[line] = Math.round(seed.top() + line * seed.gap());
            StaffPitchTrack track = RegionalStaffSeeds.track(labels, gray, width, height, seed);
            if (track == null)
                track = StaffPitchTrack.linear(width, seed.bottom(), seed.gap(), seed.slope());
            int[] columns =
                    StaffEndpointInk.rawStaffColumns(gray, width, height, rows, seed.gap(), seed.slope(), track);
            int total = Arrays.stream(columns).sum();
            if (total <= 0) continue;
            int left = -1, right = -1, clusterStart = -1, lastHit = -1, hits = 0;
            int minimumHits = Math.max(8, Math.round(seed.gap() * 3));
            for (int x = 0; x <= width; x++) {
                if (x < width && columns[x] >= 4) {
                    if (clusterStart < 0) clusterStart = x;
                    lastHit = x;
                    hits++;
                }
                if (clusterStart >= 0 && (x == width || x - lastHit > seed.gap() * 2)) {
                    if (hits >= minimumHits) {
                        if (left < 0) left = clusterStart;
                        right = lastHit;
                    }
                    clusterStart = -1;
                    lastHit = -1;
                    hits = 0;
                }
            }
            if (left < 0 || right < 0) continue;
            left = Math.max(0, left - Math.round(seed.gap() * .5f));
            right = Math.min(width - 1, right + Math.round(seed.gap() * .5f));
            if (right - left < Math.max(width / 4, seed.gap() * 18)) continue;
            // Reuse the established reader's faint closing-bar proof in this frame.
            var barColumns = findBarlineColumns(
                    labels, gray, width, height, rows, seed.gap(), left, width - 1, seed.slope(), track);
            List<Integer> outer = MeasureBoundaryColumns.measureBoundaries(
                    barColumns, width, rows, seed.gap(), left, width - 1, seed.slope(), track, restBoundaries);
            if (outer.size() > 2) {
                int closing = outer.get(outer.size() - 2);
                if (closing > right && closing - right < width * .25f) right = closing;
            }
            List<Integer> boundaries = MeasureBoundaryColumns.measureBoundaries(
                    barColumns, width, rows, seed.gap(), left, right, seed.slope(), track, restBoundaries);
            if (boundaries.size() < 2) continue;
            StaffRun recovered =
                    new StaffRun(
                            Math.round(seed.top()),
                            Math.round(seed.bottom()),
                            seed.gap(),
                            left,
                            right,
                            boundaries,
                            seed.slope(),
                            track);
            if (origins != null)
                origins.born(recovered, rows, seed.gap(), left, right, seed.slope(), track);
            boolean represented = false;
            for (int index = 0; index < result.size(); index++) {
                StaffRun prior = result.get(index);
                if (Math.abs((prior.top + prior.bottom - seed.top() - seed.bottom()) * .5f)
                        > seed.gap() * 2.5f) continue;
                represented = true;
                int proofLeft = Math.max(0, Math.min(prior.left, recovered.left));
                int proofRight = Math.min(width - 1, Math.max(prior.right, recovered.right));
                int[][] extentComplete = new int[2][2],
                        extentRun = new int[2][2],
                        extentLongest = new int[2][2];
                int[] complete = new int[2], longestComplete = new int[2], completeRun = new int[2];
                StaffRun[] frames = {prior, recovered};
                for (int x = proofLeft; x <= proofRight; x++) {
                    for (int frame = 0; frame < frames.length; frame++) {
                        StaffRun physical = frames[frame];
                        float[] local =
                                physical.track == null
                                        ? new float[] {
                                            physical.bottom + physical.slope * (x - width * .5f),
                                            physical.gap
                                        }
                                        : physical.track.at(x);
                        int flank = Math.max(2, Math.round(local[1] * .32f));
                        int radius = Math.max(0, Math.round(local[1] * .10f)), support = 0;
                        for (int line = 0; line < 5; line++) {
                            int center = Math.round(local[0] - (4 - line) * local[1]);
                            boolean printed = false;
                            for (int dy = -radius; dy <= radius; dy++) {
                                int y = center + dy;
                                if (y - flank < 0 || y + flank >= height) continue;
                                int ink = gray[y * width + x] & 255;
                                if (ink <= 238
                                        && (gray[(y - flank) * width + x] & 255) >= ink + 12
                                        && (gray[(y + flank) * width + x] & 255) >= ink + 12) {
                                    printed = true;
                                    break;
                                }
                            }
                            if (printed) support++;
                        }
                        for (int side = 0; side < 2; side++) {
                            boolean exterior = side == 0 ? x < recovered.left : x > recovered.right;
                            if (exterior && support == 5) {
                                extentComplete[side][frame]++;
                                extentLongest[side][frame] =
                                        Math.max(
                                                extentLongest[side][frame],
                                                ++extentRun[side][frame]);
                            } else extentRun[side][frame] = 0;
                        }
                        if (support == 5) {
                            complete[frame]++;
                            longestComplete[frame] =
                                    Math.max(longestComplete[frame], ++completeRun[frame]);
                        } else completeRun[frame] = 0;
                    }
                }
                boolean established =
                        complete[0] >= Math.max(24, Math.round((proofRight - proofLeft + 1) * .08f))
                                && longestComplete[0] >= Math.max(8, Math.round(prior.gap * 3))
                                && complete[0] >= complete[1]
                                && longestComplete[0] >= longestComplete[1];
                // Equal or stronger complete printed evidence keeps the old
                // frame and bounds; a new seed still recovers weak or absent rows.
                // A stronger local frame may still have a shorter dark-ink extent.
                // Retain an omitted edge only when both frames independently prove
                // complete printed rules there, then rerun the normal barline guards.
                if (!established) {
                    int keepLeft = recovered.left, keepRight = recovered.right;
                    for (int side = 0; side < 2; side++) {
                        int span =
                                side == 0
                                        ? recovered.left - prior.left
                                        : prior.right - recovered.right;
                        if (span <= 0) continue;
                        boolean proved = true;
                        for (int frame = 0; frame < 2; frame++)
                            proved &=
                                    extentComplete[side][frame]
                                                    >= Math.max(24, Math.round(span * .08f))
                                            && extentLongest[side][frame]
                                                    >= Math.max(
                                                            8, Math.round(frames[frame].gap * 3));
                        // Subpixel tracking differences can interrupt the older frame's
                        // run even when both frames describe the same five printed rules.
                        // The selected frame must independently prove a complete run;
                        // retain the old edge only while every rule stays within a quarter gap.
                        if (!proved
                                && extentComplete[side][0] >= Math.max(24, Math.round(span * .08f))
                                && extentComplete[side][1] >= Math.max(24, Math.round(span * .08f))
                                && extentLongest[side][1]
                                        >= Math.max(8, Math.round(recovered.gap * 3))) {
                            boolean agrees = true;
                            int edgeStart = side == 0 ? prior.left : recovered.right + 1;
                            int edgeEnd = side == 0 ? recovered.left - 1 : prior.right;
                            for (int x = edgeStart; x <= edgeEnd && agrees; x++) {
                                float[][] local = new float[2][];
                                for (int frame = 0; frame < 2; frame++) {
                                    StaffRun f = frames[frame];
                                    local[frame] =
                                            f.track == null
                                                    ? new float[] {
                                                        f.bottom + f.slope * (x - width * .5f),
                                                        f.gap
                                                    }
                                                    : f.track.at(x);
                                }
                                float tolerance = Math.min(local[0][1], local[1][1]) * .25f;
                                agrees =
                                        Math.abs(local[0][0] - local[1][0]) <= tolerance
                                                && Math.abs(
                                                                (local[0][0] - 4 * local[0][1])
                                                                        - (local[1][0]
                                                                                - 4 * local[1][1]))
                                                        <= tolerance;
                            }
                            proved = agrees;
                        }
                        // Replacing a regional frame must not discard an already found
                        // closing bar solely because the short tail has broken staff ink.
                        if (!proved && side == 1 && span <= prior.gap * 4) {
                            boolean closingProved = true;
                            for (StaffRun frame : frames) {
                                int[] frameRows = new int[5];
                                for (int line = 0; line < 5; line++)
                                    frameRows[line] = Math.round(frame.top + line * frame.gap);
                                closingProved &=
                                        StaffEndpointInk.verifiedClosingBoundary(
                                                labels,
                                                gray,
                                                width,
                                                height,
                                                prior.right,
                                                frameRows,
                                                frame.gap,
                                                frame.slope,
                                                frame.track);
                            }
                            proved = closingProved;
                        }
                        if (!proved
                                && extentComplete[side][1] >= Math.max(24, Math.round(span * .08f))
                                && exteriorStaffHead(
                                        labels, gray, width, height, prior, recovered, side)) {
                            if (side == 0
                                    && extentLongest[side][1]
                                            >= Math.max(8, Math.round(recovered.gap * 3))) {
                                keepLeft = prior.left;
                            } else if (side == 1
                                    && span <= recovered.gap * 4
                                    && extentLongest[side][1]
                                            >= Math.max(8, Math.round(recovered.gap))) {
                                // Preserve an existing head-bearing staff extent, not a new bar.
                                // A short final tail cannot contain the full three-gap run used
                                // by the general unowned extension path above.
                                keepRight = prior.right;
                            }
                        }
                        if (proved) {
                            if (side == 0) keepLeft = prior.left;
                            else keepRight = prior.right;
                        }
                    }
                    if (keepLeft != recovered.left || keepRight != recovered.right) {
                        var kept =
                                findBoundaries(
                                        labels,
                                        gray,
                                        width,
                                        height,
                                        rows,
                                        seed.gap(),
                                        keepLeft,
                                        keepRight,
                                        seed.slope(),
                                        track);
                        if (kept.size() >= 2)
                            recovered =
                                    retainedStaffOrigin(
                                            origins,
                                            recovered,
                                            new StaffRun(
                                                    recovered.top,
                                                    recovered.bottom,
                                                    recovered.gap,
                                                    keepLeft,
                                                    keepRight,
                                                    kept,
                                                    recovered.slope,
                                                    recovered.track));
                    }
                    recovered = preserveClosedRegionalTail(labels, gray, width, height, prior, recovered, origins);
                    replaceStaff(result, index, recovered, origins);
                }
            }
            if (!represented) result.add(recovered);
        }
        result.sort(Comparator.comparingInt(StaffRun::top));
        for (int index = 0; index < result.size(); index++) {
            StaffRun staff = result.get(index);
            Integer closing =
                    PrintedStaffEnd.closingBeforeTexture(
                            gray,
                            width,
                            height,
                            staff.gap,
                            staff.boundaries,
                            (line, x) -> {
                                if (staff.track != null) {
                                    float[] a = staff.track.at(x);
                                    return a[0] - (4 - line) * a[1];
                                }
                                return staff.top
                                        + line * staff.gap
                                        + staff.slope * (x - width * .5f);
                            });
            if (closing != null) {
                var bars =
                        staff.boundaries.stream()
                                .filter(x -> x <= closing)
                                .collect(java.util.stream.Collectors.toList());
                if (!bars.contains(closing)) bars.add(closing);
                replaceStaff(
                        result,
                        index,
                        new StaffRun(
                                staff.top,
                                staff.bottom,
                                staff.gap,
                                staff.left,
                                closing,
                                bars,
                                staff.slope,
                                staff.track),
                        origins);
            }
        }
        return result;
    }

    private static StaffRun preserveClosedRegionalTail(byte[] labels, byte[] gray, int width, int height,
            StaffRun prior, StaffRun recovered, SelectedMeasureOrigins origins) {
        float gap = recovered.gap;
        int shortened = recovered.right, omission = prior.right - shortened;
        if (recovered.track == null || omission < gap * 4 || omission > gap * 16
                || prior.boundaries.size() != recovered.boundaries.size()
                || recovered.boundaries.size() < 3) return recovered;
        for (int i = 1; i + 1 < recovered.boundaries.size(); i++)
            if (Math.abs(prior.boundaries.get(i) - recovered.boundaries.get(i)) > gap * .22f)
                return recovered;
        float[] anchor = recovered.track.at(shortened - 3 * Math.round(gap * .5f));
        int closing = RegionalStaffTail.closingBar(
                gray, width, height, shortened, prior.right, anchor[0], gap);
        int[] rows = new int[5];
        for (int line = 0; line < 5; line++) rows[line] = Math.round(recovered.top + line * gap);
        if (closing <= shortened
                || !clippedClosingHead(labels, width, height, shortened, closing, rows, gap, recovered.slope))
            return recovered;
        var kept = new ArrayList<>(recovered.boundaries);
        kept.set(kept.size() - 1, closing);
        return retainedStaffOrigin(origins, recovered, new StaffRun(
                recovered.top, recovered.bottom, recovered.gap, recovered.left, closing,
                List.copyOf(kept), recovered.slope, recovered.track));
    }

    private static RawStaffLineDetector.StaffLines regularStaffFrame(StaffRun staff) {
        int[] rows = new int[5];
        for (int line = 0; line < 5; line++) rows[line] = Math.round(staff.top + line * staff.gap);
        return new RawStaffLineDetector.StaffLines(rows, staff.gap);
    }

    /** A short cue above one full-size bar can omit a bracket and clef. */
    private static boolean insetCueStaff(
            byte[] gray, int width, int height, StaffRun cue, StaffRun full) {
        if (gray == null
                || cue.slope != 0f
                || full.slope != 0f
                || cue.gap < full.gap * .6f
                || cue.gap > full.gap * .9f
                || full.top <= cue.bottom
                || full.top - cue.bottom > full.gap * 11
                || (full.top - cue.bottom > full.gap * 9 && cue.boundaries.size() < 3)
                || full.right - full.left < width * .4f
                || cue.right - cue.left > (full.right - full.left) * .85f
                || cue.right - cue.left < cue.gap * 9
                || cue.left - full.left < full.gap * 8
                || Math.abs(cue.right - full.right) > full.gap
                || cue.boundaries.size() < 2) return false;
        for (int boundary : cue.boundaries) {
            boolean shared = false;
            // The opening can inset one space; projection trimming adds a small fringe.
            float tolerance = boundary == cue.boundaries.get(0) ? 1.5f : .65f;
            for (int other : full.boundaries)
                if (Math.abs(boundary - other) <= full.gap * tolerance) shared = true;
            if (!shared) return false;
        }
        for (int boundary : full.boundaries) {
            if (boundary <= cue.left + full.gap
                    || Math.abs(boundary - cue.boundaries.get(0)) <= full.gap * 1.5f
                    || boundary >= cue.right - full.gap) continue;
            boolean shared = false;
            for (int other : cue.boundaries)
                if (Math.abs(boundary - other) <= full.gap * .65f) shared = true;
            if (!shared) return false;
        }
        int start = cue.left + Math.round(cue.gap), end = cue.right - Math.round(cue.gap * .5f);
        int radius = Math.max(1, Math.round(cue.gap * .18f));
        for (int line = 0; line < 5; line++) {
            int y = Math.round(cue.top + line * cue.gap), hits = 0;
            for (int x = start; x <= end; x++)
                if (thinHorizontalInk(gray, width, height, x, y, radius, cue.gap)) hits++;
            if (hits < (end - start + 1) * .8f) return false;
        }
        return true;
    }

    /**
     * A photographed or scanned page can keep perfectly readable staff lines in the source while
     * the model labels only the flatter systems. Recover only strong page-spanning five-line groups,
     * leaving the semantic result in charge wherever it already found the system.
     */
    private static void recoverRawStaffs(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<StaffRun> result,
            float slope,
            byte[] detectionGray) {
        recoverRawStaffs(labels, gray, width, height, result, slope, detectionGray, null);
    }

    private static void recoverRawStaffs(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<StaffRun> result,
            float slope,
            byte[] detectionGray,
            SelectedMeasureOrigins origins) {
        List<Float> semanticCenters = new ArrayList<>();
        for (StaffRun staff : result) semanticCenters.add((staff.top + staff.bottom) * .5f);
        semanticCenters.sort(Float::compare);
        float semanticSystemStep = typicalSystemStep(semanticCenters);
        // Deskew detection only; boundaries and note coordinates stay on the original page.
        List<RawStaffLineDetector.StaffLines> rawStaffs =
                slope == 0f ? RawStaffLineDetector.detectPrepared(detectionGray, width, height)
                        : RawStaffLineDetector.detectDeskewed(detectionGray, width, height);
        var rawGaps = rawStaffs.stream().map(RawStaffLineDetector.StaffLines::gap).sorted().toList();
        float usualGap = rawGaps.isEmpty() ? Float.POSITIVE_INFINITY : rawGaps.get(rawGaps.size() / 2);
        for (RawStaffLineDetector.StaffLines raw : rawStaffs) {
            // A curved physical row can make two page-wide projection peaks.
            // The established five-rule track owns every overlapping phase.
            boolean duplicateCurve = false;
            for (int index = 0; index < result.size(); index++) {
                StaffRun existing = result.get(index);
                if (Math.abs(existing.gap - raw.gap()) >= existing.gap * .18f
                        || raw.top() >= existing.bottom
                        || raw.bottom() <= existing.top
                        || Math.abs(raw.center() - (existing.top + existing.bottom) * .5f)
                                <= Math.max(raw.gap() * 2.2f, height * .008f)) continue;
                StaffPitchTrack track =
                        existing.track == null
                                ? StaffPitchTrack.detectForMeasures(
                                        gray,
                                        width,
                                        height,
                                        existing.top,
                                        existing.bottom,
                                        existing.gap)
                                : existing.track;
                if (track == null) continue;
                for (float fraction : new float[] {.15f, .35f, .65f, .85f}) {
                    float[] physical = track.at(width * fraction);
                    if (Math.abs(physical[0] - raw.bottom()) < existing.gap * .6f)
                        duplicateCurve = true;
                }
                if (duplicateCurve) {
                    int[] rows = new int[5];
                    for (int j = 0; j < 5; j++)
                        rows[j] = Math.round(existing.bottom - (4 - j) * existing.gap);
                    List<Integer> boundaries =
                            findBoundaries(
                                    labels,
                                    gray,
                                    width,
                                    height,
                                    rows,
                                    existing.gap,
                                    existing.left,
                                    existing.right,
                                    existing.slope,
                                    track);
                    replaceStaff(
                            result,
                            index,
                            new StaffRun(
                                    existing.top,
                                    existing.bottom,
                                    existing.gap,
                                    existing.left,
                                    existing.right,
                                    boundaries,
                                    existing.slope,
                                    track),
                            origins);
                    break;
                }
            }
            if (duplicateCurve) continue;
            int representedIndex = -1;
            for (int index = 0; index < result.size(); index++) {
                StaffRun existing = result.get(index);
                float center = (existing.top + existing.bottom) * .5f;
                if (Math.abs(center - raw.center()) <= Math.max(raw.gap() * 2.2f, height * .008f)) {
                    representedIndex = index;
                    break;
                }
            }

            // The second pass recovers omitted systems without replacing accepted geometry.
            if (slope != 0f && representedIndex >= 0) continue;
            int[] columns = StaffEndpointInk.rawStaffColumns(gray, width, height, raw.rows(), raw.gap(), slope);
            int total = Arrays.stream(columns).sum();
            int left = StaffEndpointInk.percentileColumn(columns, total, .012f);
            int right = StaffEndpointInk.percentileColumn(columns, total, .988f);
            boolean independentScale = representedIndex < 0
                    && RawStaffRasterSupport.corroboratedLargerStaff(
                            raw, rawStaffs, usualGap, detectionGray, width);
            if (independentScale) {
                // The percentile trims genuine printed ends on a fully corroborated wider staff.
                int trim = Math.round(raw.gap() * 3);
                int first = Math.max(0, left - trim), last = Math.min(width - 1, right + trim);
                while (left > first && columns[left - 1] >= 4) left--;
                while (right < last && columns[right + 1] >= 4) right++;
            }
            int continuedRight = StaffEndpointInk.continuousPrintedRight(columns, right, raw.gap());
            if (StaffEndpointInk.clippedClosingHead(
                    labels, width, height, right, continuedRight, raw.rows(), raw.gap(), slope))
                right = continuedRight;
            if (right - left < Math.max(width / 4, Math.round(raw.gap() * 18f))) continue;
            StaffRun existing = representedIndex < 0 ? null : result.get(representedIndex);
            boolean canCorroborate = existing != null && existing.boundaries.size() > 2
                        && existing.track == null
                        && Math.abs(raw.top() - existing.top) > existing.gap * .5f
                        && Math.abs(raw.top() - existing.top) <= existing.gap * 1.5f
                        && Math.abs(raw.gap() - existing.gap) <= existing.gap * .18f;
            // Already split, matching geometry can only extend the outer edges below.
            // Discover raw inner bars only when a recovery path consumes them.
            StaffPitchTrack rawTrack = null;
            List<Integer> boundaries = List.of();
            if (existing == null || existing.boundaries.size() == 2
                    || existing.gap < raw.gap() * .68f || canCorroborate) {
                rawTrack =
                    StaffPitchTrack.detectForMeasures(
                            gray, width, height, raw.top(), raw.bottom(), raw.gap());
                boundaries =
                    findBoundaries(
                            labels,
                            gray,
                            width,
                            height,
                            raw.rows(),
                            raw.gap(),
                            left,
                            right,
                            slope,
                            rawTrack);
            }
            if (existing != null) {
                if (existing.gap < raw.gap() * .68f && rawTrack != null && boundaries.size() >= 2) {
                    replaceStaff(
                            result,
                            representedIndex,
                            new StaffRun(
                                    raw.top(),
                                    raw.bottom(),
                                    raw.gap(),
                                    left,
                                    right,
                                    boundaries,
                                    slope,
                                    rawTrack),
                            origins);
                    continue;
                }
                // A nearby complete raw staff can independently recover a bar
                // rejected by the shifted semantic frame. Both raw and tracked
                // five-rule frames must prove the same new bar; retain every
                // original boundary and all original vertical/stem guards.
                if (canCorroborate) {
                    StaffPitchTrack local =
                            StaffPitchTrack.detectForMeasures(
                                    gray,
                                    width,
                                    height,
                                    existing.top,
                                    existing.bottom,
                                    existing.gap);
                    if (local != null) {
                        int[] originalRows = new int[5];
                        for (int j = 0; j < 5; j++)
                            originalRows[j] = Math.round(existing.bottom - (4 - j) * existing.gap);
                        List<Integer> tracked =
                                findBoundaries(
                                        labels,
                                        gray,
                                        width,
                                        height,
                                        originalRows,
                                        existing.gap,
                                        existing.left,
                                        existing.right,
                                        existing.slope,
                                        local);
                        List<Integer> merged =
                                MeasureBoundaryColumns.corroboratedInnerBars(
                                        existing.boundaries, boundaries, tracked, existing.gap);
                        if (merged.size() > existing.boundaries.size()) {
                            replaceStaff(
                                    result,
                                    representedIndex,
                                    new StaffRun(
                                            existing.top,
                                            existing.bottom,
                                            existing.gap,
                                            existing.left,
                                            existing.right,
                                            merged,
                                            existing.slope,
                                            existing.track),
                                    origins);
                            continue;
                        }
                    }
                }
                // A global semantic deskew can find the staff but still miss its raw vertical
                // bars. Replace only a completely unsplit semantic row with a conservative raw
                // result; busier semantic layouts keep their existing evidence. The printed-number
                // reconciler can reduce false raw boundaries while retaining real unequal bar
                // positions, so final systems need this evidence too.
                if (existing.boundaries.size() == 2
                        && boundaries.size() > 2
                        && boundaries.size() <= 9)
                    replaceStaff(
                            result,
                            representedIndex,
                            new StaffRun(
                                    existing.top,
                                    existing.bottom,
                                    existing.gap,
                                    left,
                                    right,
                                    boundaries,
                                    existing.slope,
                                    existing.track),
                            origins);
                else if (Math.abs(raw.top() - existing.top) <= existing.gap * .5f
                        && Math.abs(raw.gap() - existing.gap) <= existing.gap * .18f) {
                    // The mask may fade before the printed staff ends. Preserve
                    // inner barlines, but let matching raw five-line geometry
                    // retain the header and final notes at the outer edges.
                    int expandedLeft = existing.left;
                    int expandedRight = existing.right;
                    if (left < expandedLeft && expandedLeft - left <= existing.gap * 4f)
                        expandedLeft = left;
                    if (right > expandedRight
                            && (right - expandedRight <= existing.gap * 4f
                                    || StaffEndpointInk.continuousStaffExtension(columns, expandedRight, right)))
                        expandedRight = right;
                    if (expandedLeft != existing.left || expandedRight != existing.right) {
                        List<Integer> extended = new ArrayList<>(existing.boundaries);
                        extended.set(0, expandedLeft);
                        extended.set(extended.size() - 1, expandedRight);
                        replaceStaff(
                                result,
                                representedIndex,
                                new StaffRun(
                                        existing.top,
                                        existing.bottom,
                                        existing.gap,
                                        expandedLeft,
                                        expandedRight,
                                        List.copyOf(extended),
                                        existing.slope,
                                        existing.track),
                                origins);
                    }
                }
            } else if (boundaries.size() >= 2
                    && (!betweenAdjacentSemanticSystems(
                                    raw.center(), semanticCenters, semanticSystemStep)
                            || independentScale
                            || RawStaffLineDetector.connectedToStaff(
                                    raw, rawStaffs, detectionGray, width, height))) {
                var recovered = new StaffRun(raw.top(), raw.bottom(), raw.gap(),
                        left, right, boundaries, slope, rawTrack);
                result.add(recovered);
                if (origins != null && independentScale)
                    origins.born(recovered, raw.rows(), raw.gap(), left, right, slope, rawTrack);
            }
        }
    }

    /**
     * Dense beams can form five page-wide horizontal peaks at the same scale as the staff. They
     * usually sit between two already recognized consecutive systems. A genuinely omitted staff
     * instead creates a roughly double-sized hole in the semantic sequence. Reject only the
     * former so raw recovery remains available for missing rows.
     */
    private static boolean betweenAdjacentSemanticSystems(
            float center, List<Float> centers, float typicalStep) {
        if (centers == null
                || centers.size() < 3
                || !Float.isFinite(typicalStep)
                || typicalStep <= 0) return false;
        for (int index = 0; index + 1 < centers.size(); index++) {
            float before = centers.get(index), after = centers.get(index + 1);
            if (center <= before || center >= after) continue;
            float span = after - before;
            return span <= typicalStep * 1.45f
                    && center - before >= typicalStep * .20f
                    && after - center >= typicalStep * .20f;
        }
        return false;
    }

    private static float typicalSystemStep(List<Float> centers) {
        if (centers == null || centers.size() < 3) return Float.NaN;
        List<Float> gaps = new ArrayList<>();
        for (int index = 0; index + 1 < centers.size(); index++) {
            float gap = centers.get(index + 1) - centers.get(index);
            if (gap > 0) gaps.add(gap);
        }
        if (gaps.size() < 2) return Float.NaN;
        gaps.sort(Float::compare);
        // The upper-middle gap ignores the smaller separation between staves in a grand staff.
        return gaps.get((gaps.size() * 3) / 4);
    }

    private static final byte[] EMPTY_LABELS = new byte[1024];

    static boolean emptyLabelRow(byte[] labels, int row, int width) {
        for (int x = 0; x < width;) {
            int span = Math.min(width - x, EMPTY_LABELS.length);
            if (!Arrays.equals(labels, row + x, row + x + span, EMPTY_LABELS, 0, span))
                return false;
            x += span;
        }
        return true;
    }

    static float estimateStaffSlope(byte[] labels, int width, int height) {
        return estimateStaffSlope(labels, 0, width, height);
    }

    static float estimateStaffSlope(byte[] labels, int offset, int width, int height) {
        return estimateStaffSlope(labels, offset, width, height, false);
    }

    static float estimateCroppedRoll(byte[] labels, int width, int height) {
        return estimateStaffSlope(labels, 0, width, height, true);
    }

    private static float estimateStaffSlope(byte[] labels, int offset, int width, int height,
            boolean croppedRoll) {
        // Sampling alternate rows biases thin rules toward horizontal. Keep every
        // row, and reuse only staff pixels while testing candidate angles.
        int count = 0, activeColumns = 0;
        boolean bounded = width > 0 && width <= (1 << 20) && height > 0 && height <= (1 << 20);
        int[] columnCounts = bounded ? new int[(width + 2) / 3] : null;
        boolean checkEmptyRows = bounded && width >= 64 && (long) width * height <= labels.length - offset;
        long flatScore = 0;
        for (int y = 0, row = offset; y < height; y++, row += width) {
            if (checkEmptyRows && emptyLabelRow(labels, row, width)) continue;
            int rowCount = 0;
            for (int x = 0, column = 0; x < width; x += 3, column++) {
                if (labels[row + x] != STAFF) continue;
                rowCount++;
                if (bounded && columnCounts[column]++ == 0) activeColumns++;
            }
            count += rowCount;
            flatScore += (long) rowCount * rowCount;
        }
        if (count == 0) return 0f;
        // A sampled column contributes at most one pixel to a retained projected row.
        // Adjacent input rows are one unit apart. On positive half-integers in this
        // bounded range, the rounding interval extends at least as far below the
        // upper boundary as the lower one, so projection cannot merge those rows.
        // For row zero, a float displacement above y + .5 is at least one ULP above it.
        if (bounded && ((long) count * activeColumns <= flatScore * 1.05
                || cannotBeatFlatThreshold(columnCounts, activeColumns, flatScore * 1.05))) return 0f;
        // Group repeated x coordinates so the angle sweep translates each column once.
        boolean grouped = bounded && activeColumns <= count / 4;
        int[] xs = new int[grouped ? activeColumns : count], ys = new int[count];
        int[] columnEnds = grouped ? new int[activeColumns] : null;
        if (grouped) {
            int start = 0, group = 0;
            for (int col = 0; col < columnCounts.length; col++) {
                int size = columnCounts[col];
                if (size > 0) {
                    columnCounts[col] = start;
                    start += size;
                    xs[group] = col * 3;
                    columnEnds[group++] = start;
                }
            }
        }
        int index = 0;
        for (int y = 0, row = offset; y < height; y++, row += width) {
            if (checkEmptyRows && emptyLabelRow(labels, row, width)) continue;
            for (int x = 0, col = 0; x < width; x += 3, col++)
                if (labels[row + x] == STAFF) {
                    if (grouped) ys[columnCounts[col]++] = y;
                    else {
                        xs[index] = x;
                        ys[index++] = y;
                    }
                }
        }
        float bestSlope = 0f;
        float centerX = width / 2f;
        int[] projection = new int[height];
        long horizontalScore = bounded ? flatScore
                : staffProjectionScore(xs, ys, height, centerX, 0f, projection, columnEnds);
        long bestScore = horizontalScore;
        // Camera angles and book gutters can exceed the old roughly three-degree range.
        for (int step = -24; step <= 24; step++) {
            if (step == 0) continue; // Horizontal score was computed above.
            float slope = step * 0.006f;
            long score = staffProjectionScore(xs, ys, height, centerX, slope, projection, columnEnds);
            if (score > bestScore) {
                bestScore = score;
                bestSlope = slope;
            }
        }
        // A slight photographic tilt can lie halfway between the coarse angles.
        // At page width it still moves a rule by several pixels and can hide a row.
        float coarseSlope = bestSlope;
        for (int step = -5; step <= 5; step++) {
            if (step == 0) continue; // The coarse winner was already scored.
            float slope = coarseSlope + step * .0006f;
            long score = staffProjectionScore(xs, ys, height, centerX, slope, projection, columnEnds);
            if (score > bestScore) {
                bestScore = score;
                bestSlope = slope;
            }
        }
        // Cropped photos can lose the paper edges while retaining the staff rules.
        // Extend the search only when the normal sweep runs into its angular limit.
        if (croppedRoll && bounded && Math.abs(coarseSlope) >= 24 * .006f) {
            float sign = Math.signum(coarseSlope);
            float steepSlope = bestSlope;
            long steepScore = bestScore;
            for (int step = 25; step <= 45; step++) {
                float slope = sign * step * .006f;
                long score = staffProjectionScore(xs, ys, height, centerX, slope, projection, columnEnds);
                if (score > steepScore) {
                    steepScore = score;
                    steepSlope = slope;
                }
            }
            float steepCoarse = steepSlope;
            for (int step = -5; step <= 5; step++) {
                if (step == 0) continue;
                float slope = steepCoarse + step * .0006f;
                long score = staffProjectionScore(xs, ys, height, centerX, slope, projection, columnEnds);
                if (score > steepScore) {
                    steepScore = score;
                    steepSlope = slope;
                }
            }
            if (steepScore > bestScore * 1.25) {
                staffProjectionScore(xs, ys, height, centerX, steepSlope, projection, columnEnds);
                int minimumRuleStrength = Math.max(8, activeColumns / 4);
                if (!RawStaffLineDetector.detectFromStrength(projection, minimumRuleStrength, height).isEmpty())
                    return steepSlope;
            }
        }
        if (croppedRoll) return 0f;
        return bestScore > horizontalScore * 1.05 ? bestSlope : 0f;
    }

    private static boolean cannotBeatFlatThreshold(int[] columns, int active, double threshold) {
        int depth = 0;
        for (int count : columns) depth = Math.max(depth, count);
        int[] depths = new int[depth + 1];
        for (int count : columns) depths[count]++;
        // Two columns can coincide on at most the smaller of their pixel counts.
        // Nest all columns' rows to reach that upper bound for every pair at once.
        long upper = 0;
        for (int level = 1; level <= depth; level++) {
            upper += (long) active * active;
            if (upper > threshold) return false;
            active -= depths[level];
        }
        return true;
    }

    private static long staffProjectionScore(
            int[] xs, int[] ys, int height, float centerX, float slope) {
        int[] projection = new int[height];
        for (int i = 0; i < xs.length; i++) {
            int row = Math.round(ys[i] - slope * (xs[i] - centerX));
            if (row >= 0 && row < height) projection[row]++;
        }
        long score = 0;
        for (int value : projection) score += (long) value * value;
        return score;
    }

    private static long staffProjectionScore(
            int[] xs, int[] ys, int height, float centerX, float slope, int[] projection, int[] columnEnds) {
        Arrays.fill(projection, 0);
        if (columnEnds != null) {
            int i = 0;
            for (int column = 0; column < columnEnds.length; column++) {
                float displacement = slope * (xs[column] - centerX);
                int shift = Math.round(-displacement);
                double residual = Math.abs((double) displacement + shift);
                // At an exact half the translated integers are still exactly representable.
                // Otherwise allow for rounding the subtraction anywhere in this column.
                if (residual == .5 || .5 - residual > .5 * Math.ulp(height + Math.abs(displacement))) {
                    for (; i < columnEnds[column]; i++) {
                        int row = ys[i] + shift;
                        if (row >= 0 && row < height) projection[row]++;
                    }
                } else {
                    for (; i < columnEnds[column]; i++) {
                        int row = Math.round(ys[i] - displacement);
                        if (row >= 0 && row < height) projection[row]++;
                    }
                }
            }
        } else {
            for (int i = 0; i < xs.length; i++) {
                int row = Math.round(ys[i] - slope * (xs[i] - centerX));
                if (row >= 0 && row < height) projection[row]++;
            }
        }
        long score = 0;
        for (int value : projection) score += (long) value * value;
        return score;
    }

    /** Recover a trimmed ending only when it excludes an actual detected head.
     * A decorative or courtesy-only tail must not create another timed measure. */
    private static boolean clippedClosingHead(
            byte[] labels,
            int width,
            int height,
            int right,
            int end,
            int[] rows,
            float gap,
            float slope) {
        return clippedClosingHead(labels, width, height, right, end, rows[0], rows[4], gap, slope);
    }

    private static boolean clippedClosingHead(byte[] labels, int width, int height,
            int right, int end, int staffTop, int staffBottom, float gap, float slope) {
        if (end <= right) return false;
        int left = Math.max(0, Math.round(right - gap * 2f));
        int shift = Math.round(slope * ((right + end) * .5f - width * .5f));
        int top = Math.max(0, Math.round(staffTop + shift - gap * MAX_HEAD_LEDGER_GAPS));
        int bottom = Math.min(height - 1, Math.round(staffBottom + shift + gap * MAX_HEAD_LEDGER_GAPS));
        int w = end - left + 1, h = bottom - top + 1;
        if (w <= 0 || h <= 0) return false;
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[w * h];
        for (int i = 0; i < seen.length; i++) {
            if (seen[i] || labels[(top + i / w) * width + left + i % w] != NOTEHEAD) continue;
            int read = 0, size = 1, minX = w, maxX = 0, minY = h, maxY = 0;
            long sumX = 0;
            seen[i] = true;
            queue[0] = i;
            while (read < size) {
                int at = queue[read++], x = at % w, y = at / w;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                sumX += x;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, ny = y + dy;
                        if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue;
                        int next = ny * w + nx;
                        if (!seen[next] && labels[(top + ny) * width + left + nx] == NOTEHEAD) {
                            seen[next] = true;
                            queue[size++] = next;
                        }
                    }
            }
            float center = left + sumX / (float) size;
            int headWidth = maxX - minX + 1, headHeight = maxY - minY + 1;
            int inset = Math.max(1, Math.round(gap * .12f));
            if (size >= gap * gap * .14f
                    && headWidth >= gap * .35f
                    && headWidth <= gap * 2.5f
                    && headHeight >= gap * .25f
                    && headHeight <= gap * 1.6f
                    && left + maxX > right - inset
                    && center <= end - inset) return true;
        }
        return false;
    }

    private static int contrastedClosingExtent(
            byte[] gray,
            int width,
            int height,
            int right,
            int[] rows,
            float gap,
            float slope,
            StaffPitchTrack track) {
        int last = right, missing = 0;
        int radius = Math.max(2, Math.round(gap * .30f)),
                flank = Math.max(2, Math.round(gap * .32f));
        for (int x = right + 1; x < width; x++) {
            int matched = 0;
            float[] frame = track == null ? null : track.at(x);
            for (int line = 0; line < 5; line++) {
                int row =
                        frame == null
                                ? Math.round(rows[line] + slope * (x - width * .5f))
                                : Math.round(frame[0] - (4 - line) * frame[1]);
                for (int y = Math.max(flank, row - radius);
                        y <= Math.min(height - flank - 1, row + radius);
                        y++) {
                    int ink = gray[y * width + x] & 255;
                    if (ink <= 225
                            && (gray[(y - flank) * width + x] & 255) >= ink + 20
                            && (gray[(y + flank) * width + x] & 255) >= ink + 20) {
                        matched++;
                        break;
                    }
                }
            }
            if (matched >= 4) {
                last = x;
                missing = 0;
            } else if (++missing > Math.max(2, Math.round(gap))) break;
        }
        return last;
    }

    /** Follow at least four printed rules, bridging short ink interruptions. */
    private static int continuousPrintedRight(int[] columns, int right, float gap) {
        int last = right, missing = 0;
        for (int x = right + 1; x < columns.length; x++) {
            if (columns[x] >= 4) {
                last = x;
                missing = 0;
            } else if (++missing > Math.max(2, Math.round(gap))) break;
        }
        return last;
    }

    private static int percentileColumn(int[] counts, int total, float percentile) {
        if (total <= 0) return percentile < 0.5f ? 0 : Math.max(0, counts.length - 1);
        int target = Math.max(1, Math.round(total * percentile)), accumulated = 0;
        for (int x = 0; x < counts.length; x++) {
            accumulated += counts[x];
            if (accumulated >= target) return x;
        }
        return counts.length - 1;
    }

    /** Recheck an existing closing edge with ordinary bar and attached-head guards. */
    static boolean verifiedClosingBoundary(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            int edge,
            int[] rows,
            float gap,
            float slope,
            StaffPitchTrack track) {
        if (labels == null
                || gray == null
                || width < 1
                || height < 1
                || labels.length != (long) width * height
                || gray.length != labels.length
                || rows == null
                || rows.length != 5
                || !Float.isFinite(gap)
                || gap < 6
                || !Float.isFinite(slope)
                || edge < gap * 4
                || edge + gap * 4 >= width) return false;
        // A nearby false candidate can suppress a real closing bar through minimum
        // measure width. Center this independent check on the previously proved edge.
        var boundaries =
                findBoundaries(
                        labels,
                        gray,
                        width,
                        height,
                        rows,
                        gap,
                        Math.round(edge - gap * 4),
                        Math.round(edge + gap * 4),
                        slope,
                        track);
        for (int i = 1; i + 1 < boundaries.size(); i++)
            if (Math.abs(boundaries.get(i) - edge) <= 2) return true;
        return false;
    }

    private static List<Integer> findBoundaries(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            int[] rows,
            float gap,
            int left,
            int right,
            float slope) {
        return findBoundaries(labels, gray, width, height, rows, gap, left, right, slope, null);
    }

    static List<Integer> findBoundaries(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            int[] seedRows,
            float gap,
            int left,
            int right,
            float slope,
            StaffPitchTrack track) {
        var columns = findBarlineColumns(labels, gray, width, height, seedRows, gap, left, right, slope, track);
        return MeasureBoundaryColumns.measureBoundaries(columns, width, seedRows, gap, left, right, slope, track,
                PrintedQuarterRestBoundary.forRaster(gray, width, height));
    }

    private static BitSet findBarlineColumns(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            int[] seedRows,
            float gap,
            int left,
            int right,
            float slope,
            StaffPitchTrack track) {
        BitSet repeatColumns = null;
        float centerX = width / 2f;
        int span = Math.max(1, Math.round(seedRows[4] - seedRows[0] + gap * 0.5f));
        var columns = new BitSet();
        int[] flatCoverage = track == null && slope == 0f && right > left && left >= 0 && right < width
                ? flatBarlineCoverage(labels, width, height, seedRows, gap, left, right)
                : null;
        PaperWindow paperWindow = gray == null ? null : new PaperWindow();
        float semanticMinimum = Math.max(gap * 1.65f, span * .36f);
        for (int x = left + 1; x <= right; x++) {
            float shift = slope * (x - centerX);
            int[] rows = seedRows;
            if (track != null) {
                float[] physical = track.at(x);
                rows = new int[5];
                for (int line = 0; line < 5; line++)
                    rows[line] = Math.round(physical[0] - (4 - line) * physical[1] - shift);
            }
            int top = Math.max(0, Math.round(rows[0] + shift - gap * 0.25f));
            int bottom = Math.min(height - 1, Math.round(rows[4] + shift + gap * 0.25f));
            int covered = 0;
            if (flatCoverage != null) {
                covered = flatCoverage[x - left];
            } else {
                for (int y = top; y <= bottom; y++) {
                    boolean ink = false;
                    for (int dx = -1; dx <= 1 && !ink; dx++) {
                        int checkX = x + dx;
                        ink =
                                checkX >= 0
                                        && checkX < width
                                        && isVerticalInk(labels[y * width + checkX]);
                    }
                    if (ink) covered++;
                }
            }
            boolean enoughCoverage = covered >= semanticMinimum || (gray != null && covered >= span * .85f);
            boolean touchesTop =
                    enoughCoverage && FiniteBarlineEvidence.hasVerticalInk(
                            labels,
                            width,
                            height,
                            x,
                            2,
                            top,
                            Math.min(bottom, Math.round(top + gap)));
            boolean touchesBottom =
                    enoughCoverage && FiniteBarlineEvidence.hasVerticalInk(
                            labels,
                            width,
                            height,
                            x,
                            2,
                            Math.max(top, Math.round(bottom - gap)),
                            bottom);
            // the segmentation model's stem/rest mask often shortens true barlines to stem height.
            // Its generic
            // symbol mask retains more of the original line, so combine both semantic outputs
            // and rely on the absence of an attached notehead to reject ordinary note stems.
            boolean semanticCandidate =
                    covered >= semanticMinimum && (touchesTop || touchesBottom);
            int rawColumn =
                    gray != null && semanticCandidate
                            ? rawBarlineColumn(
                                    gray,
                                    width,
                                    height,
                                    x,
                                    rows,
                                    gap,
                                    shift,
                                    slope,
                                    RAW_BARLINE_DARK,
                                    track == null ? 12 : 32, paperWindow)
                            : Integer.MIN_VALUE;
            // A one-pixel staff-row bias can exclude the lower edge of a short
            // printed rule. Retry only when the original raw page still shows
            // an isolated full-height line at this semantic candidate.
            if (gray != null
                    && semanticCandidate
                    && rawColumn == Integer.MIN_VALUE
                    && FiniteBarlineEvidence.isolatedFullHeightRule(gray, width, height, x, rows, gap, shift)) {
                int[] adjustedRows = rows.clone();
                for (int index = 0; index < adjustedRows.length; index++) adjustedRows[index]--;
                rawColumn =
                        rawBarlineColumn(
                                gray,
                                width,
                                height,
                                x,
                                adjustedRows,
                                gap,
                                shift,
                                slope,
                                RAW_BARLINE_DARK,
                                track == null ? 12 : 32, paperWindow);
            }
            // A nearly complete semantic rule can survive a scan whose raw core
            // is slightly paler. Keep all raw continuity, space and branch gates,
            // plus note ownership, instead of accepting the semantic trace alone.
            if (gray != null
                    && rawColumn == Integer.MIN_VALUE
                    && touchesTop
                    && touchesBottom
                    && covered >= span * .85f)
                rawColumn =
                        rawBarlineColumn(
                                gray,
                                width,
                                height,
                                x,
                                rows,
                                gap,
                                shift,
                                slope,
                                220,
                                track == null ? 12 : 32, paperWindow);
            if (rawColumn == Integer.MIN_VALUE && touchesTop && touchesBottom && covered >= span * .8f
                    && FiniteBarlineEvidence.provesFiniteBarline(labels, gray, width, height, x, rows, gap, shift)) {
                var local = FiniteBarlineEvidence.connectionStaffRows(gray, width, height, x, rows, gap, shift);
                float localGap = (local[4] - local[0]) * .25f;
                if (MeterComponentSeeds.hasStackAfterRule(
                        labels, gray, width, height, x, Math.round(local[0]), localGap)) {
                    columns.set(x - left - 1);
                    continue;
                }
            }
            boolean rawSpansStaff = rawColumn != Integer.MIN_VALUE;
            boolean semanticBar = semanticCandidate && (gray == null || rawSpansStaff);
            // Note ownership can only veto a proven bar; it cannot create one. Avoid scanning
            // a large head neighborhood and connected stems at every non-bar column.
            boolean attachedHead = false;
            if (semanticBar) {
                attachedHead =
                        countLabel(
                                        labels,
                                        width,
                                        height,
                                        NOTEHEAD,
                                        Math.round(x - gap * .88f),
                                        Math.round(x + gap * .88f),
                                        Math.round(top - gap * 1.5f),
                                        Math.round(bottom + gap * 1.5f))
                                >= Math.max(3, Math.round(gap * .65f));
                if (attachedHead
                        && gray != null
                        && FiniteBarlineEvidence.isolatedFullHeightRule(gray, width, height, x, rows, gap, shift))
                    attachedHead =
                            headTouchesPrintedStroke(
                                    labels,
                                    gray,
                                    width,
                                    height,
                                    x,
                                    Math.round(top - gap * 1.5f),
                                    Math.round(bottom + gap * 1.5f),
                                    rows,
                                    gap,
                                    shift);
                if (!attachedHead)
                    attachedHead =
                            FiniteBarlineEvidence.distantHeadOnSameStem(labels, gray, width, height, x, top, bottom, gap);
                if (!attachedHead
                        && gray != null
                        && countLabel(
                                        labels,
                                        width,
                                        height,
                                        STEM_OR_REST,
                                        Math.round(x - gap * 1.2f),
                                        x + 2,
                                        top,
                                        bottom)
                                >= gap * .6f
                        && !FiniteBarlineEvidence.isolatedFullHeightRule(gray, width, height, x, rows, gap, shift))
                    attachedHead =
                            BarlineHeadOwnership.symbolHeadTouchesColumn(labels, width, height, x, top, bottom, gap);
            }
            // A semantic halo may look isolated even when the source column is owned by a head.
            // Recheck attachment at the same printed column that proved the vertical rule.
            if (semanticBar && !attachedHead && rawSpansStaff && rawColumn != x) {
                int headTop = Math.round(top - gap * 1.5f), headBottom = Math.round(bottom + gap * 1.5f);
                attachedHead =
                        FiniteBarlineEvidence.distantHeadOnSameStem(
                                        labels, gray, width, height, rawColumn, top, bottom, gap)
                                || countLabel(
                                                        labels,
                                                        width,
                                                        height,
                                                        NOTEHEAD,
                                                        Math.round(rawColumn - gap * .88f),
                                                        Math.round(rawColumn + gap * .88f),
                                                        headTop,
                                                        headBottom)
                                                >= Math.max(3, Math.round(gap * .65f))
                                        && headTouchesPrintedStroke(
                                                labels,
                                                gray,
                                                width,
                                                height,
                                                rawColumn,
                                                headTop,
                                                headBottom,
                                                rows,
                                                gap,
                                                shift);
            }
            if (semanticBar
                    && !attachedHead
                    && rawSpansStaff
                    && rawColumn != x
                    && countLabel(
                                    labels,
                                    width,
                                    height,
                                    STEM_OR_REST,
                                    Math.round(rawColumn - gap * 1.2f),
                                    rawColumn + 2,
                                    top,
                                    bottom)
                            >= gap * .6f
                    && !FiniteBarlineEvidence.isolatedFullHeightRule(gray, width, height, rawColumn, rows, gap, shift))
                attachedHead =
                        BarlineHeadOwnership.symbolHeadTouchesColumn(labels, width, height, rawColumn, top, bottom, gap);
            // Raw pixels validate a semantic candidate, but never create one by themselves:
            // aligned note stems can span all five lines on dense music such as Humoresque.
            if (semanticBar && !attachedHead && gray != null)
                attachedHead =
                        ClosedHeadBarlineGuard.attached(
                                gray,
                                width,
                                height,
                                rawColumn,
                                Math.round(rows[0] + shift),
                                Math.round(rows[4] + shift),
                                gap);
            if ((!semanticBar || attachedHead)
                    && MultiMeasureRestDetector.afterWideRestBar(gray, width, height, x, rows, gap, shift)) {
                columns.set(x - left - 1);
                continue;
            }
            if (!semanticBar) continue;
            if (attachedHead) {
                if (rawColumn < 0) continue;
                // Only an otherwise vetoed bar needs printed repeat evidence.
                if (repeatColumns == null)
                    repeatColumns = PrintedRepeatGlyphs.provedColumns(
                            gray, width, height, seedRows[0], seedRows[4], gap);
                if (!repeatColumns.get(rawColumn)) continue;
            }
            columns.set(x - left - 1);
        }
        for (float repeat : PrintedRepeatGlyphs.sharedRepeatCenters(
                gray, width, height, seedRows[0], seedRows[4], gap)) {
            int x = Math.round(repeat);
            if (x > left && x < right) columns.set(x - left - 1);
        }
        return columns;
    }

    private static final java.lang.invoke.VarHandle LABEL_WORDS =
            java.lang.invoke.MethodHandles.byteArrayViewVarHandle(
                    long[].class, java.nio.ByteOrder.LITTLE_ENDIAN);
    private static final long LABEL_LOW_BITS = 0x7f7f7f7f7f7f7f7fL;

    private static long zeroLabelBytes(long mismatch) {
        return ~(((mismatch & LABEL_LOW_BITS) + LABEL_LOW_BITS) | mismatch | LABEL_LOW_BITS);
    }

    static long staffLabelBits(byte[] labels, int at) {
        return zeroLabelBytes((long) LABEL_WORDS.get(labels, at) ^ (STAFF * 0x0101010101010101L));
    }

    private static int[] flatBarlineCoverage(
            byte[] labels, int width, int height, int[] rows, float gap, int left, int right) {
        int[] covered = new int[right - left + 1];
        int top = Math.max(0, Math.round(rows[0] - gap * .25f));
        int bottom = Math.min(height - 1, Math.round(rows[4] + gap * .25f));
        int scanRight = Math.min(width - 1, right + 1);
        for (int y = top; y <= bottom; y++) {
            int row = y * width;
            int lastCovered = left;
            int x = left;
            for (; x <= scanRight - 7; x += 8) {
                long labels8 = (long) LABEL_WORDS.get(labels, row + x);
                // Stem/rest (1) and symbol (5) differ only in bit 2.
                long mismatch = (labels8 & 0xfbfbfbfbfbfbfbfbL) ^ 0x0101010101010101L;
                long hits = zeroLabelBytes(mismatch);
                while (hits != 0) {
                    int pos = x + (Long.numberOfTrailingZeros(hits) >>> 3);
                    lastCovered = coverBarlineNeighbors(covered, left, right, lastCovered, pos);
                    hits &= hits - 1;
                }
            }
            for (; x <= scanRight; x++) {
                if (!isVerticalInk(labels[row + x])) continue;
                lastCovered = coverBarlineNeighbors(covered, left, right, lastCovered, x);
            }
        }
        return covered;
    }

    private static int coverBarlineNeighbors(int[] covered, int left, int right, int last, int x) {
        // One ink pixel covers three candidate centers. Count overlaps once per row.
        int end = Math.min(right, x + 1);
        for (int center = Math.max(last + 1, x - 1); center <= end; center++) covered[center - left]++;
        return end;
    }

    static boolean isVerticalInk(byte label) {
        return label == STEM_OR_REST || label == SYMBOL;
    }

    /** Check the attached head at the solid part of the same antialiased shaft. */
    private static boolean headTouchesPrintedStroke(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            int x,
            int top,
            int bottom,
            int[] rows,
            float gap,
            float shift) {
        if (headTouchesColumn(labels, gray, width, height, x, top, bottom, rows, gap, shift))
            return true;
        for (int side = -1; side <= 1; side += 2) {
            for (int offset = 1; offset <= 2; offset++) {
                int axis = x + side * offset;
                if (axis < 0 || axis >= width) break;
                int joined = 0;
                // Staff-line crossings join unrelated strokes. Sample the centers of the spaces.
                for (int line = 1; line < rows.length; line++) {
                    int y = Math.round((rows[line - 1] + rows[line]) * .5f + shift);
                    if (y < 0 || y >= height) continue;
                    boolean continuous = true;
                    for (int step = 0; step <= offset; step++) {
                        if ((gray[y * width + x + side * step] & 255) > RAW_BARLINE_DARK) {
                            continuous = false;
                            break;
                        }
                    }
                    if (continuous) joined++;
                }
                if (joined < 3) break;
                if (headTouchesColumn(
                        labels, gray, width, height, axis, top, bottom, rows, gap, shift, 0))
                    return true;
            }
        }
        return false;
    }

    /** Dense engraving can put an unrelated head inside the old broad stem-veto box.
     * Require an actual ink connection, ignoring the staff lines that join everything. */
    static boolean headTouchesColumn(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            int x,
            int top,
            int bottom,
            int[] rows,
            float gap,
            float shift) {
        return headTouchesColumn(labels, gray, width, height, x, top, bottom, rows, gap, shift, 2);
    }

    private static boolean headTouchesColumn(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            int x,
            int top,
            int bottom,
            int[] rows,
            float gap,
            float shift,
            int originRadius) {
        float[] printedRows = FiniteBarlineEvidence.connectionStaffRows(gray, width, height, x, rows, gap, shift, false);
        float[] roundedRows =
                printedRows == null
                        ? FiniteBarlineEvidence.connectionStaffRows(gray, width, height, x, rows, gap, shift, true)
                        : null;
        java.util.Map<Integer, Boolean> separatedHeads = new java.util.HashMap<>();
        boolean verifiedPrintedRows = printedRows != null;
        if (printedRows == null) {
            printedRows = new float[5];
            for (int line = 0; line < 5; line++) printedRows[line] = rows[line] + shift;
        }
        Boolean isolatedRule = null;
        for (int y = Math.max(0, top); y <= Math.min(height - 1, bottom); y++) {
            float nearestRule = Float.POSITIVE_INFINITY;
            for (float row : printedRows) nearestRule = Math.min(nearestRule, Math.abs(y - row));
            if (nearestRule <= Math.max(1, gap * .14f)) continue;
            // A verified printed rule has an antialiased fringe. It can join a
            // nearby head to a real bar, but a head on the bar itself still owns
            // its stem even within that fringe.
            boolean fringe = verifiedPrintedRows && nearestRule <= Math.max(1, gap * .25f);
            // Semantic candidates include the two-pixel halo around a thin column.
            // Start from each real column, or its white halo falsely looks disconnected.
            for (int origin = x - originRadius; origin <= x + originRadius; origin++)
                for (int direction : new int[] {-1, 1})
                    for (int distance = 0; distance <= gap * .88f; distance++) {
                        int xx = origin + direction * distance;
                        if (xx < 0
                                || xx >= width
                                || (gray[y * width + xx] & 255) > RAW_BARLINE_DARK) break;
                        if (labels[y * width + xx] == NOTEHEAD
                                && (!fringe || Math.abs(xx - x) <= Math.max(2, gap * .2f))) {
                            // A ledger note may touch its own rule near the bar's column.
                            // Its row cannot claim a separately printed staff-height shaft.
                            if (y < printedRows[0] || y > printedRows[4]) {
                                if (isolatedRule == null)
                                    isolatedRule = FiniteBarlineEvidence.isolatedFullHeightRule(
                                            gray, width, height, x, rows, gap, shift);
                                if (isolatedRule) continue;
                            }
                            boolean roundedRule = false;
                            if (roundedRows != null)
                                for (float row : roundedRows)
                                    roundedRule |= Math.abs(y - row) <= Math.max(1, gap * .25f);
                            if (roundedRule
                                    && FiniteBarlineEvidence.isolatedFullHeightRule(
                                            gray, width, height, x, rows, gap, shift)
                                    && BarlineHeadOwnership.separatedRuleHead(
                                            labels,
                                            gray,
                                            width,
                                            height,
                                            x,
                                            xx,
                                            y,
                                            gap,
                                            separatedHeads)) continue;
                            return true;
                        }
                    }
        }
        return false;
    }

    /** Correct a local staff offset only when all five parallel printed rules support it. */
    private static int printedRuleOffset(
            byte[] gray, int width, int height, int centerX, int[] rows, float gap, float shift) {
        int reach = Math.max(8, Math.round(gap * 3)), skip = Math.max(2, Math.round(gap * .6f));
        int separation = Math.max(2, Math.round(gap * .35f)),
                radius = Math.max(1, Math.round(gap * .08f));
        int search = Math.max(1, Math.round(gap * 1.3f)), best = 0;
        int left = Math.max(0, centerX - reach), right = Math.min(width - 1, centerX + reach);
        int leftEnd = Math.min(right, centerX - skip), rightStart = Math.max(left, centerX + skip);
        int samples = Math.max(0, leftEnd - left + 1) + Math.max(0, right - rightStart + 1);
        if (samples == 0) return 0;
        int required = (int) ((11L * samples + 19) / 20);
        int[] centers = new int[5];
        int minimumRow = height, maximumRow = -1;
        for (int line = 0; line < centers.length; line++) {
            centers[line] = Math.round(rows[line] + shift);
            minimumRow = Math.min(minimumRow, centers[line]);
            maximumRow = Math.max(maximumRow, centers[line]);
        }
        int cacheStart = Math.max(0, minimumRow - search);
        int cacheEnd = Math.min(height - 1, maximumRow + search);
        int cacheLength = cacheEnd - cacheStart + 1;
        int[] rowCounts = cacheLength > 0 && cacheLength <= 1024 ? new int[cacheLength] : null;
        int separationPixels = separation * width;
        double bestScore = -1;
        for (int delta = -search; delta <= search; delta++) {
            double minimum = 1, total = 0;
            for (int line = 0; line < 5; line++) {
                int y = centers[line] + delta;
                if (y - separation - radius < 0 || y + separation + radius >= height) {
                    minimum = 0;
                    break;
                }
                int ink = rowCounts == null ? -1 : rowCounts[y - cacheStart] - 1;
                if (ink < 0) {
                    ink = printedRuleCoverage(gray, width, (y - radius) * width,
                            (y + radius) * width, separationPixels, left, leftEnd,
                            rightStart, right, samples - required);
                    if (rowCounts != null) rowCounts[y - cacheStart] = ink + 1;
                }
                double coverage = ink / (double) samples;
                minimum = Math.min(minimum, coverage);
                // A later line cannot raise the minimum coverage of this candidate.
                if (minimum < .55) break;
                total += coverage;
            }
            if (minimum < .55) continue;
            double score = minimum * 2 + total / 5 - Math.abs(delta) * .003;
            if (score > bestScore) {
                bestScore = score;
                best = delta;
            }
        }
        return best;
    }

    private static int printedRuleCoverage(
            byte[] gray, int width, int firstRow, int lastRow, int separation,
            int left, int leftEnd, int rightStart, int right, int misses) {
        int ink = 0;
        for (int x = left <= leftEnd ? left : rightStart; x <= right; x++) {
            if (x == leftEnd + 1 && x < rightStart) x = rightStart;
            if (x > right) break;
            boolean found = false;
            for (int at = firstRow + x, end = lastRow + x; at <= end; at += width) {
                int value = gray[at] & 255;
                if (value <= 235
                        && (gray[at - separation] & 255) + (gray[at + separation] & 255)
                                >= (value + 20) * 2) {
                    found = true;
                    break;
                }
            }
            if (found) ink++;
            else if (--misses < 0) return 0;
        }
        return ink;
    }

    /** A note stem can be tall in the semantic mask, but unlike a barline it does not form a
     * nearly continuous raw-ink path through both outer staff lines. */
    private static boolean rawBarlineSpansStaff(
            byte[] gray,
            int width,
            int height,
            int centerX,
            int[] rows,
            float gap,
            float shift,
            float slope) {
        return rawBarlineColumn(gray, width, height, centerX, rows, gap, shift, slope)
                != Integer.MIN_VALUE;
    }

    private static int rawBarlineColumn(
            byte[] gray,
            int width,
            int height,
            int centerX,
            int[] rows,
            float gap,
            float shift,
            float slope) {
        return rawBarlineColumn(
                gray, width, height, centerX, rows, gap, shift, slope, RAW_BARLINE_DARK);
    }

    private static int rawBarlineColumn(
            byte[] gray,
            int width,
            int height,
            int centerX,
            int[] rows,
            float gap,
            float shift,
            float slope,
            int inkLimit) {
        return rawBarlineColumn(
                gray, width, height, centerX, rows, gap, shift, slope, inkLimit, 12);
    }

    private static int rawBarlineColumn(
            byte[] gray,
            int width,
            int height,
            int centerX,
            int[] rows,
            float gap,
            float shift,
            float slope,
            int inkLimit,
            int contrast) {
        return rawBarlineColumn(gray, width, height, centerX, rows, gap, shift, slope, inkLimit, contrast, null);
    }

    /** Local to one staff scan. Equal outgoing and incoming samples preserve the row percentile. */
    private static final class PaperWindow {
        int left, right, top;
        int[] tones, cutoffs, histogram;
    }

    private static int rawBarlineColumn(
            byte[] gray,
            int width,
            int height,
            int centerX,
            int[] rows,
            float gap,
            float shift,
            float slope,
            int inkLimit,
            int contrast, PaperWindow previous) {
        shift += printedRuleOffset(gray, width, height, centerX, rows, gap, shift);
        float[] physicalRows = new float[5];
        for (int i = 0; i < 5; i++) physicalRows[i] = rows[i] + shift;
        int top = Math.max(0, Math.round(rows[0] + shift - gap * .12f));
        int bottom = Math.min(height - 1, Math.round(rows[4] + shift + gap * .12f));
        if (bottom <= top) return Integer.MIN_VALUE;
        // Gray paper must not supply the missing parts of a rest's vertical stroke.
        int rowCount = bottom - top + 1;
        int[] inkCutoff = previous != null && previous.cutoffs != null && previous.cutoffs.length == rowCount
                ? previous.cutoffs : new int[rowCount];
        // With matching row bounds each old tone is consumed before its slot is updated.
        int[] paperTones = previous != null && previous.tones != null
                && previous.top == top && previous.tones.length == rowCount
                ? previous.tones : new int[rowCount];
        int surround = Math.max(4, Math.round(gap * 2));
        int left = Math.max(0, centerX - surround), right = Math.min(width - 1, centerX + surround);
        int step = previous == null ? 0 : left - previous.left;
        boolean nearby = previous != null && previous.tones != null && step >= 0 && step <= 4
                && right - previous.right == step && step <= right - left + 1;
        int[] tones = previous == null ? null : previous.histogram;
        for (int y = top; y <= bottom; y++) {
            int row = y * width;
            if (nearby && y >= previous.top && y - previous.top < previous.tones.length) {
                int previousPaper = previous.tones[y - previous.top];
                int matched = 0;
                while (matched < step) {
                    int outgoing = gray[row + previous.left + matched] & 255;
                    int incoming = gray[row + previous.right + 1 + matched] & 255;
                    // The percentile is unchanged when both rank partitions retain their sizes.
                    if (outgoing != incoming
                            && Integer.compare(outgoing, previousPaper) != Integer.compare(incoming, previousPaper))
                        break;
                    matched++;
                }
                if (matched == step) {
                    paperTones[y - top] = previousPaper;
                    continue;
                }
            }
            if (tones == null) tones = new int[256];
            else java.util.Arrays.fill(tones, 0);
            int count = 0;
            for (int x = left; x <= right; x++) {
                tones[gray[row + x] & 255]++;
                count++;
            }
            int paper = 0, seen = tones[0], target = Math.max(1, (count * 3 + 3) / 4);
            while (seen < target && paper < 255) seen += tones[++paper];
            paperTones[y - top] = paper;
        }
        if (previous != null) {
            previous.top = top;
            previous.left = left;
            previous.right = right;
            previous.tones = paperTones;
            previous.cutoffs = inkCutoff;
            previous.histogram = tones;
        }
        // On an exact staff-rule row, all horizontal samples can be ink. Include
        // neighboring paper rows so the rule does not break a genuine barline.
        int paperRadius = Math.max(1, Math.round(gap * .4f));
        for (int i = 0; i < inkCutoff.length; i++) {
            int paper = 0;
            for (int j = Math.max(0, i - paperRadius);
                    j <= Math.min(paperTones.length - 1, i + paperRadius);
                    j++) paper = Math.max(paper, paperTones[j]);
            inkCutoff[i] = Math.min(inkLimit, Math.max(0, paper - contrast));
        }
        int darkRows = 0, longest = 0, current = 0;
        boolean touchesTop = false, touchesBottom = false;
        int edgeBand = Math.max(2, Math.round(gap * .34f));
        for (int y = top; y <= bottom; y++) {
            boolean dark = false;
            for (int x = Math.max(0, centerX - 2); x <= Math.min(width - 1, centerX + 2); x++)
                if ((gray[y * width + x] & 0xff) <= inkCutoff[y - top]) {
                    dark = true;
                    break;
                }
            if (dark) {
                darkRows++;
                current++;
                longest = Math.max(longest, current);
                if (y <= top + edgeBand) touchesTop = true;
                if (y >= bottom - edgeBand) touchesBottom = true;
            } else current = 0;
        }
        int span = bottom - top + 1;
        // Sparse scan-row breaks can divide a nearly complete bar into two runs.
        // Only dense endpoint-to-endpoint ink may reach the unchanged fixed-axis,
        // every-space, branch, counter and oscillation proofs without one long run.
        if (!(touchesTop
                && touchesBottom
                && darkRows >= span * .68f
                && (longest >= span * .48f || darkRows >= span * .90f))) return Integer.MIN_VALUE;
        if ((RoundedMeterCounters.matches(gray, width, height, centerX, top, bottom, gap)
                        && !BarlineCounterWallInk.completeCounterRulePair(
                                gray, width, height, centerX, top, bottom, gap, physicalRows))
                || stackedFourCounters(gray, width, height, centerX, top, bottom, gap)
                || (StaffMeterCounterInk.threeOverFourCounters(gray, width, height, centerX, top, bottom, gap)
                        && !ParallelStaffRules.proved(
                                gray, width, height, centerX, top, bottom, gap, physicalRows)))
            return Integer.MIN_VALUE;
        // A rest plus the five horizontal staff lines can satisfy the aggregate
        // coverage test while leaving an entire staff space empty. A barline
        // must also cross each of the four spaces between those lines. Ignore
        // the horizontal lines themselves so they cannot supply that evidence.
        // Test fixed perpendicular and upright axes: book shear can tilt the
        // staff while leaving its barlines vertical. Each axis must independently
        // cross all four spaces; never follow a different dark pixel on each row.
        // Choosing a different dark pixel on every row follows the diagonal stem
        // of a multi-flag rest and can incorrectly make it look like a barline.
        int lineMargin = Math.max(1, Math.round(gap * .14f));
        for (float ruleSlope : slope == 0f ? new float[] {0f} : new float[] {slope, 0f}) {
            for (int origin = centerX - 2; origin <= centerX + 2; origin++) {
                int covered = 0, sampled = 0, branched = 0, widthSamples = 0;
                boolean everySpace = true;
                for (int line = 0; line < 4; line++) {
                    int start = Math.max(0, Math.round(rows[line] + shift) + lineMargin + 1);
                    int end =
                            Math.min(
                                    height - 1,
                                    Math.round(rows[line + 1] + shift) - lineMargin - 1);
                    int spaceCovered = 0;
                    for (int y = start; y <= end; y++) {
                        boolean awayFromRule =
                                y - (rows[line] + shift) > gap * .29f
                                        && rows[line + 1] + shift - y > gap * .29f;
                        if (awayFromRule) widthSamples++;
                        int x = Math.round(origin - ruleSlope * (y - (top + bottom) * .5f));
                        if (x >= 0
                                && x < width
                                && (gray[y * width + x] & 0xff) <= inkCutoff[y - top]) {
                            spaceCovered++;
                            if (!awayFromRule) continue;
                            int reach = Math.max(3, Math.round(gap * .65f));
                            // Estimate the adjacent paper tone. Dark paper must not
                            // turn every thin line into a page-wide branch.
                            int paper = 0;
                            for (int dx = -surround; dx <= surround; dx++)
                                if (x + dx >= 0 && x + dx < width)
                                    paper = Math.max(paper, gray[y * width + x + dx] & 255);
                            int branchDark = Math.min(RAW_BARLINE_DARK, Math.max(0, paper - 25));
                            for (int direction = -1; direction <= 1; direction += 2) {
                                int distance = 1;
                                while (distance <= reach
                                        && x + direction * distance >= 0
                                        && x + direction * distance < width
                                        && (gray[y * width + x + direction * distance] & 0xff)
                                                <= branchDark) distance++;
                                if (distance > reach) {
                                    branched++;
                                    break;
                                }
                            }
                        }
                    }
                    int samples = Math.max(0, end - start + 1);
                    covered += spaceCovered;
                    sampled += samples;
                    if (spaceCovered < samples * .55f) everySpace = false;
                }
                // Stacked meter digits can contain one continuous vertical stroke. Their
                // wide branches occupy many staff-space rows; a thin bar may intersect
                // an occasional beam or slur, but does not have that repeated width.
                if (sampled > 0
                        && everySpace
                        && covered >= sampled * .90f
                        && branched <= widthSamples * .35f
                        && !FiniteBarlineEvidence.oscillatingVerticalStroke(
                                gray, width, height, origin, rows, gap, shift, ruleSlope, top,
                                inkCutoff)) return origin;
            }
        }
        return Integer.MIN_VALUE;
    }

    /** A thick arpeggio can have a straight overlapping core; its ink edges still oscillate.
     * Ignore staff-rule rows and require repeated reversals, not one beam/head intersection.
     * The axis follows the tested bar slope, so a straight tilted rule is not a wave. */
    /** A quantized thick wave can hide in its center while both ink edges still turn. */
    static final class StrokeEdgeTurns {
        double extreme = Double.NaN,
                minimum = Double.POSITIVE_INFINITY,
                maximum = Double.NEGATIVE_INFINITY;
        int direction, turns;

        void add(double value, double excursion) {
            minimum = Math.min(minimum, value);
            maximum = Math.max(maximum, value);
            if (Double.isNaN(extreme)) {
                extreme = value;
                return;
            }
            if (direction == 0) {
                if (Math.abs(value - extreme) >= excursion) {
                    direction = value > extreme ? 1 : -1;
                    extreme = value;
                }
            } else if (direction * (value - extreme) >= 0) extreme = value;
            else if (Math.abs(value - extreme) >= excursion) {
                turns++;
                direction = -direction;
                extreme = value;
            }
        }

        boolean repeated(float gap, double amplitude) {
            return turns >= 4 && maximum - minimum >= gap * amplitude;
        }
    }

    /** A stacked pair of fours can have a continuous right stroke. Its two
     * aligned triangular counters are stronger evidence than that stroke. */
    static boolean stackedFourCounters(
            byte[] gray, int width, int height, int column, int top, int bottom, float gap) {
        var counters = StaffMeterCounterInk.triangularStaffCounters(gray, width, height, column, top, bottom, gap);
        if (counters.size() != 2) return false;
        float[] a = counters.get(0), b = counters.get(1);
        return Math.abs(a[0] - b[0]) <= gap * .25f
                && b[1] - a[1] >= gap * 1.65f
                && b[1] - a[1] <= gap * 2.35f
                && a[1] < (top + bottom) * .5f - gap * .2f
                && b[1] > (top + bottom) * .5f + gap * .2f;
    }

    static boolean stackedFourMeterCounters(
            byte[] gray, int width, int height, int column, int top, int bottom, float gap) {
        var counters =
                StaffMeterCounterInk.triangularStaffCounters(gray, width, height, column, top, bottom, gap, false, true);
        if (counters.size() != 2) return false;
        float[] a = counters.get(0), b = counters.get(1);
        return Math.abs(a[0] - b[0]) <= gap * .25f
                && b[1] - a[1] >= gap * 1.65f
                && b[1] - a[1] <= gap * 2.35f
                && a[1] < (top + bottom) * .5f - gap * .2f
                && b[1] > (top + bottom) * .5f + gap * .2f;
    }

    static int countLabel(
            byte[] labels,
            int width,
            int height,
            byte wanted,
            int left,
            int right,
            int top,
            int bottom) {
        int count = 0;
        for (int y = Math.max(0, top); y <= Math.min(height - 1, bottom); y++)
            for (int x = Math.max(0, left); x <= Math.min(width - 1, right); x++)
                if (labels[y * width + x] == wanted) count++;
        return count;
    }


    /** Additional authority is confined to two complete actual staves and a continuous common rule. */
    private static void recoverIndependentGrandStaffBars(
            List<SystemRun> systems, byte[] labels, byte[] gray, int width, int height) {
        if (gray == null) return;
        recoverIndependentGrandStaffBars(systems, labels, gray, width, height, new GrandBarWork());
    }

    private static void recoverIndependentGrandStaffBars(
            List<SystemRun> systems,
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            GrandBarWork work) {
        if (gray == null) return;
        for (int systemIndex = 0; systemIndex < systems.size(); systemIndex++) {
            if (!work.pay(64, 0)) return;
            SystemRun system = systems.get(systemIndex);
            if (system.members.size() != 2) continue;
            StaffRun upper = system.members.get(0), lower = system.members.get(1);
            float gap = upper.gap;
            float slope = Math.max(Math.abs(upper.slope), Math.abs(lower.slope));
            boolean projected = slope > .002f;
            if (gap < 8
                    || gap > 32
                    || Math.abs(lower.gap - gap) > gap * .2f
                    || lower.bottom - upper.top < gap * 6
                    || lower.bottom - upper.top > gap * 22
                    || slope > .025f
                    || projected && Math.abs(upper.slope - lower.slope) > .007f) continue;
            int left = Math.max(upper.left, lower.left), right = Math.min(upper.right, lower.right);
            // Both shafts of a repeat are one boundary. Keep the same minimum spacing as
            // ordinary cuts when this projected pass supplies a previously missing rule.
            float separation = projected ? MeasureBoundaryColumns.minimumMeasureGap(width, gap) : gap * .7f;
            for (int x = left + Math.round(gap * 2); x < right - gap * 2; x++) {
                if (!work.pay(
                        32L * (lower.bottom - upper.top + 1) + system.boundaries.size() * 3L + 32,
                        0)) return;
                boolean existing = false;
                for (int boundaryIndex = 0;
                        boundaryIndex < system.boundaries.size();
                        boundaryIndex++)
                    existing |= Math.abs(system.boundaries.get(boundaryIndex) - x) < separation;
                if (existing) continue;
                float upperShift = projected ? upper.slope * (x - width * .5f) : 0f;
                float lowerShift = projected ? lower.slope * (x - width * .5f) : 0f;
                if (!grandSemanticRule(labels, width, x, upper, upperShift, height)
                        || !grandSemanticRule(labels, width, x, lower, lowerShift, height)) continue;
                int inset = projected ? Math.max(1, Math.round(gap * .25f)) : 0;
                int first = Math.max(0, Math.round(upper.top + upperShift) + inset);
                int last = Math.min(height - 1, Math.round(lower.bottom + lowerShift) - inset);
                int dark = 0, white = 0, longest = 0;
                for (int y = first; y <= last; y++) {
                    if ((gray[y * width + x] & 255) < 165) {
                        dark++;
                        white = 0;
                    } else {
                        longest = Math.max(longest, ++white);
                    }
                }
                if (longest > (projected ? 2 : 1) || dark < (last - first + 1) * .94f) continue;
                // Reserve the complete bounded rule/head proof before calling its existing readers.
                float ruleGap = Math.max(gap, lower.gap);
                long ruleWork =
                        2L
                                * 5
                                * (2 * (long) Math.ceil(ruleGap * .32f) + 3)
                                * ((long) Math.ceil(ruleGap * 2) + 1)
                                * 8;
                long axisWork =
                        (long) (lower.bottom - upper.top + 1)
                                * (32 + 4 * (long) Math.ceil(gap * .6f));
                if (!work.pay(ruleWork + axisWork, 512)) return;
                int[] u = new int[5], l = new int[5];
                for (int i = 0; i < 5; i++) {
                    u[i] = Math.round(upper.top + i * gap);
                    l[i] = Math.round(lower.top + i * lower.gap);
                }
                float[] upperRows = FiniteBarlineEvidence.connectionStaffRows(gray, width, height, x, u, gap, upperShift),
                        lowerRows = FiniteBarlineEvidence.connectionStaffRows(gray, width, height, x, l, lower.gap, lowerShift);
                if (upperRows == null || lowerRows == null) continue;
                if (projected) {
                    if (!finiteProjectedGrandBar(gray, width, height, x, gap, upperRows, lowerRows)
                            && !(finiteProjectedDoubleBar(gray, width, height, x, gap, upper.slope,
                                            upperRows, lowerRows, work)
                                    && GrandStaffBarlineInk.grandOffAxisHeads(labels, gray, width, height, x,
                                            Math.round(upperRows[0]), Math.round(lowerRows[4]),
                                            gap, work, upperRows, lowerRows))) continue;
                } else if (GrandStaffBarlineInk.grandThinAxis(
                        gray, width, x, upper.top, lower.bottom, gap, upperRows, lowerRows)) {
                    if (!GrandStaffBarlineInk.grandOffAxisHeads(
                            labels,
                            gray,
                            width,
                            height,
                            x,
                            upper.top,
                            lower.bottom,
                            gap,
                            work,
                            upperRows,
                            lowerRows)) continue;
                } else if (!GrandStaffBarlineInk.grandHeadContactAxis(
                        labels,
                        gray,
                        width,
                        height,
                        x,
                        upper.top,
                        lower.bottom,
                        gap,
                        work,
                        upperRows,
                        lowerRows)) continue;
                long count = system.boundaries.size() + 1L;
                if (!work.pay(count * count * 16 + 64, count * 32 + 256)) return;
                List<Integer> added = new ArrayList<>(system.boundaries);
                added.add(x);
                added.sort(Integer::compare);
                system.boundaries = added;
            }
        }
    }

    /** Rescues a finite connected rule when a tilted or pale stroke falls between columns. */
    private static void recoverFaintConnectedBars(
            List<SystemRun> systems, byte[] labels, byte[] gray, int width, int height) {
        if (gray == null) return;
        var work = new GrandBarWork(4_000_000, 100_000);
        for (var system : systems) {
            if (system.members.size() != 2) continue;
            var upper = system.firstStaff;
            var lower = system.lastStaff;
            float gap = system.gap;
            int depth = lower.bottom - upper.top;
            if (gap < 8 || gap > 32 || depth < gap * 6 || depth > gap * 22
                    || Math.abs(upper.gap - lower.gap) > gap * .2f
                    || Math.max(Math.abs(upper.slope), Math.abs(lower.slope)) > .025f) continue;
            int separation = MeasureBoundaryColumns.minimumMeasureGap(width, gap);
            var proved = new ArrayList<Integer>();
            for (int i = 1; i < system.boundaries.size() && system.boundaries.size() < 32; i++) {
                int left = system.boundaries.get(i - 1), right = system.boundaries.get(i);
                if (right - left < gap * 22) continue;
                var recovered = new ArrayList<Integer>();
                for (int x = left + separation; x < right - separation; x++) {
                    if (!work.pay(25, 0)) return;
                    if (!recovered.isEmpty() && x - recovered.get(recovered.size() - 1) < separation)
                        continue;
                    int upperBottom = Math.round(upper.bottom + upper.slope * (x - width * .5f));
                    int lowerTop = Math.round(lower.top + lower.slope * (x - width * .5f));
                    int middle = (upperBottom + lowerTop) / 2;
                    if (middle < 0 || middle >= height || (gray[middle * width + x] & 255) >= 190)
                        continue;
                    int upperTop = Math.round(upper.top + upper.slope * (x - width * .5f));
                    int lowerBottom = Math.round(lower.bottom + lower.slope * (x - width * .5f));
                    int reach = Math.max(3, Math.round(gap * .32f));
                    if (x < reach * 2 || x + reach * 2 >= width
                            || upperTop <= gap || lowerBottom + gap >= height) continue;
                    boolean semantic = grandSemanticRule(labels, width, x, upper,
                                    upperTop - upper.top, height)
                            || grandSemanticRule(labels, width, x, lower,
                                    lowerTop - lower.top, height);
                    if (!semantic || !work.pay(9L * 14 * depth, 0)) continue;
                    if (!faintConnectedAxis(gray, width, height, x, upperTop, upperBottom,
                                    lowerTop, lowerBottom, reach, gap)) continue;
                    if (!work.pay(7000, 2048)) return;
                    if (!horizontalStaffBeside(gray, width, height, x, upper.top,
                                    upper.gap, upper.slope, upper.track)
                            || !horizontalStaffBeside(gray, width, height, x, lower.top,
                                    lower.gap, lower.slope, lower.track)) continue;
                    recovered.add(x);
                }
                if (recovered.isEmpty()) continue;
                var boundaries = new ArrayList<>(system.boundaries);
                int count = Math.min(32 - boundaries.size(), recovered.size());
                boundaries.addAll(i, recovered.subList(0, count));
                system.boundaries = boundaries;
                i += count;
                proved.addAll(recovered.subList(0, count));
            }
            removeUnconnectedBarAliases(system, proved, gray, width);
        }
    }

    /** A nearby staff-only cut can survive merging even though the piano bar continues lower. */
    private static void removeUnconnectedBarAliases(
            SystemRun system, List<Integer> proved, byte[] gray, int width) {
        if (proved.size() < 3) return;
        var upper = system.firstStaff;
        var lower = system.lastStaff;
        var boundaries = new ArrayList<>(system.boundaries);
        for (int i = boundaries.size() - 2; i >= 1; i--) {
            int x = boundaries.get(i);
            if (proved.contains(x)) continue;
            boolean close = proved.stream().anyMatch(cut -> Math.abs(cut - x) <= system.gap * 3.4f);
            if (!close) continue;
            float tolerance = system.gap * .58f;
            boolean upperCut = upper.boundaries.stream().anyMatch(cut -> Math.abs(cut - x) < tolerance);
            boolean lowerCut = lower.boundaries.stream().anyMatch(cut -> Math.abs(cut - x) < tolerance);
            if (upperCut == lowerCut) continue;
            int top = Math.round(upper.bottom + upper.slope * (x - width * .5f) + system.gap);
            int bottom = Math.round(lower.top + lower.slope * (x - width * .5f) - system.gap);
            if (bottom - top < system.gap * 2) continue;
            int radius = Math.max(1, Math.round(system.gap * .22f));
            int ink = 0;
            for (int y = top; y <= bottom; y++) {
                for (int col = x - radius; col <= x + radius; col++) {
                    if ((gray[y * width + col] & 255) >= 190) continue;
                    ink++;
                    break;
                }
            }
            if (ink < (bottom - top + 1) * .22f) boundaries.remove(i);
        }
        system.boundaries = boundaries;
    }


    private static boolean faintConnectedAxis(
            byte[] gray, int width, int height, int x, int first, int upperBottom,
            int lowerTop, int last, int reach, float gap) {
        int inset = Math.max(2, Math.round(gap * .22f));
        int start = first + inset, end = last - inset;
        int middle = (upperBottom + lowerTop) / 2;
        int span = end - start + 1;
        for (int drift = -reach; drift <= reach; drift++) {
            float slope = drift / (float) (last - first);
            int dark = 0, blank = 0, isolated = 0, betweenDark = 0, faint = 0;
            for (int y = start; y <= end; y++) {
                int col = Math.round(x + (y - middle) * slope);
                int row = y * width;
                int ink = gray[row + col] & 255;
                if (ink < 190) {
                    dark++;
                    if (ink >= 165) faint++;
                    blank = 0;
                } else if (++blank > 2) break;
                if (y <= upperBottom + inset || y >= lowerTop - inset) continue;
                if (ink < 190) betweenDark++;
                if (ink < 190 && (gray[row + col - reach] & 255) >= ink + 25
                        && (gray[row + col + reach] & 255) >= ink + 25) isolated++;
            }
            int between = lowerTop - upperBottom - 2 * inset - 1;
            if (dark < span * .98f || faint < 2
                    || betweenDark < between * .99f || isolated < between * .83f)
                continue;
            int topX = Math.round(x + (first - middle) * slope);
            int bottomX = Math.round(x + (last - middle) * slope);
            if (clearBeyondFaintBar(gray, width, x, middle, slope, first, gap, -1)
                    && clearBeyondFaintBar(gray, width, x, middle, slope, last, gap, 1)
                    && !ClosedHeadBarlineGuard.attached(
                            gray, width, height, topX, first, upperBottom, gap)
                    && !ClosedHeadBarlineGuard.attached(
                            gray, width, height, bottomX, lowerTop, last, gap)) return true;
        }
        return false;
    }


    private static boolean clearBeyondFaintBar(
            byte[] gray, int width, int x, int middle, float slope, int edge, float gap, int direction) {
        int paper = 0, required = Math.max(2, Math.round(gap * .23f));
        for (int distance = Math.round(gap * .15f); distance <= gap * .85f; distance++) {
            int y = edge + direction * distance;
            int col = Math.round(x + (y - middle) * slope);
            if ((gray[y * width + col] & 255) >= 190) {
                if (++paper >= required) return true;
            } else paper = 0;
        }
        return false;
    }

    /** A mild staff projection still needs one real, narrow common bar through both staffs. */
    private static boolean finiteProjectedGrandBar(
            byte[] gray, int width, int height, int x, float gap, float[] upper, float[] lower) {
        int top = Math.round(upper[0]), bottom = Math.round(lower[4]);
        if (bottom <= top || !clearBeyondGrandBar(gray, width, height, x, top, gap, -1)
                || !clearBeyondGrandBar(gray, width, height, x, bottom, gap, 1)) return false;
        int blank = 0, dark = 0, branchRows = 0, branchRun = 0;
        int limit = Math.max(3, (int) Math.ceil(gap * .4f));
        for (int y = top; y <= bottom; y++) {
            int row = y * width;
            if ((gray[row + x] & 255) < 165) {
                dark++;
                blank = 0;
            } else if (++blank > 2) return false;

            if (staffRailAt(upper, y, gap) || staffRailAt(lower, y, gap)) continue;
            int left = x, right = x;
            while (x - left < limit && (gray[row + left - 1] & 255) < 165) left--;
            while (right - x < limit && (gray[row + right + 1] & 255) < 165) right++;
            if (right - left + 1 <= limit) {
                branchRun = 0;
                continue;
            }
            // A hairpin can cross an otherwise finite bar between the staves.
            if (y <= upper[4] || y >= lower[0] || ++branchRun > gap * .32f
                    || ++branchRows > gap * .60f) return false;
        }
        return dark >= (bottom - top + 1) * .99f;
    }

    /** Two thin rules can share a gray seam and look like one wide projected stroke. */
    private static boolean finiteProjectedDoubleBar(
            byte[] gray, int width, int height, int x, float gap, float slope,
            float[] upper, float[] lower, GrandBarWork work) {
        int top = Math.round(upper[0]), bottom = Math.round(lower[4]);
        if (bottom <= top || !clearBeyondGrandBar(gray, width, height, x, top, gap, -1)
                || !clearBeyondGrandBar(gray, width, height, x, bottom, gap, 1)) return false;
        int first = Math.round(upper[4] + gap * .38f);
        int last = Math.round(lower[0] - gap * .38f);
        int bridge = last - first + 1, span = bottom - top + 1;
        if (bridge < gap * 3 || !work.pay(span + bridge * 32L + 16, 32)) return false;

        int dark = 0, blank = 0;
        for (int y = top; y <= bottom; y++) {
            if ((gray[y * width + x] & 255) < 165) {
                dark++;
                blank = 0;
            } else if (++blank > 2) return false;
        }
        if (dark < span * .99f) return false;

        float midpoint = (top + bottom) * .5f;
        int flank = Math.max(6, Math.round(gap * .52f));
        int reach = Math.max(4, Math.round(gap * .29f));
        int[] paired = new int[3];
        int branchRows = 0, branchRun = 0;
        for (int y = first; y <= last; y++) {
            int center = Math.round(x - slope * (y - midpoint)), row = y * width;
            if (center - flank < 0 || center + flank >= width) return false;
            if ((gray[row + center - flank] & 255) < 165 || (gray[row + center + flank] & 255) < 165) {
                if (++branchRows > gap * .60f || ++branchRun > gap * .32f) return false;
                continue;
            }
            branchRun = 0;
            int left = 255, right = 255, seam = 0;
            for (int d = 2; d <= reach; d++) {
                left = Math.min(left, gray[row + center - d] & 255);
                right = Math.min(right, gray[row + center + d] & 255);
            }
            for (int d = -1; d <= 1; d++) seam = Math.max(seam, gray[row + center + d] & 255);
            int brighterRail = Math.max(left, right);
            if (brighterRail <= 145 && seam - brighterRail >= 12) paired[(y - first) * 3 / bridge]++;
        }
        int minimumBand = Math.max(3, Math.round(gap * .45f));
        return paired[0] >= minimumBand && paired[1] >= minimumBand && paired[2] >= minimumBand
                && paired[0] + paired[1] + paired[2] >= bridge * .5f;
    }

    private static boolean clearBeyondGrandBar(
            byte[] gray, int width, int height, int x, int edge, float gap, int direction) {
        int paper = 0, required = Math.max(2, Math.round(gap * .23f));
        for (int distance = Math.round(gap * .15f); distance <= gap * .85f; distance++) {
            int y = edge + direction * distance;
            if (y < 0 || y >= height) return false;
            if ((gray[y * width + x] & 255) >= 165) {
                if (++paper >= required) return true;
            } else paper = 0;
        }
        return false;
    }

    private static boolean staffRailAt(float[] rows, int y, float gap) {
        for (float row : rows) if (Math.abs(y - row) <= gap * .24f) return true;
        return false;
    }

    /** A thick repeat can escape semantic column detection while joining both staves in raw ink. */
    private static void recoverWideGrandStaffRepeats(
            List<SystemRun> systems, byte[] gray, int width, int height) {
        if (gray == null) return;
        for (var system : systems) {
            if (system.members.size() != 2 || system.boundaries.size() < 3) continue;
            var upper = system.firstStaff;
            var lower = system.lastStaff;
            var boundaries = new ArrayList<>(system.boundaries);
            int shortest = width, longest = 0;
            for (int i = 1; i < boundaries.size(); i++) {
                int span = boundaries.get(i) - boundaries.get(i - 1);
                shortest = Math.min(shortest, span);
                longest = Math.max(longest, span);
            }
            if (longest < shortest * 1.8f) continue;
            for (float repeat : PrintedRepeatGlyphs.connectedWideRepeatCenters(gray, width, height,
                    upper.top, upper.bottom, upper.gap, lower.top, lower.bottom, lower.gap)) {
                int cut = Math.round(repeat);
                int at = java.util.Collections.binarySearch(boundaries, cut);
                int position = -at - 1;
                if (position <= 0 || position >= boundaries.size()
                        || cut - boundaries.get(position - 1) < system.gap * 2.5f
                        || boundaries.get(position) - cut < system.gap * 2.5f) continue;
                boundaries.add(position, cut);
            }
            system.boundaries = List.copyOf(boundaries);
        }
    }

    /** Off-rule branches cannot belong to a thin independent bar, even if the model omitted a head. */
    private static boolean grandSemanticRule(byte[] labels, int width, int x, StaffRun staff,
            float shift, int height) {
        int top = Math.max(0, Math.round(staff.top + shift));
        int bottom = Math.min(height - 1, Math.round(staff.bottom + shift));
        int covered = 0;
        boolean end = false;
        for (int y = top; y <= bottom; y++) {
            if (isVerticalInk(labels[y * width + x])) {
                covered++;
                end |= y <= top + staff.gap || y >= bottom - staff.gap;
            }
        }
        return end && covered >= Math.max(staff.gap * 1.65f, (bottom - top + 1) * .36f);
    }

    /** Optional page-local proof cap; exhaustion leaves ordinary geometry unchanged. */
    static final class GrandBarWork {
        long operations, bytes;

        GrandBarWork() {
            this(128000000 - 32, 8000000 - 32);
        }

        GrandBarWork(long operations, long bytes) {
            this.operations = operations;
            this.bytes = bytes;
        }

        boolean pay(long o, long b) {
            if (o < 0 || b < 0 || o > operations || b > bytes) return false;
            operations -= o;
            bytes -= b;
            return true;
        }
    }

    private static List<SystemRun> mergeAlignedStaffs(
            List<StaffRun> staffs, byte[] gray, int width, int height) {
        return mergeAlignedStaffs(staffs, null, gray, width, height);
    }

    private static List<SystemRun> mergeAlignedStaffs(
            List<StaffRun> staffs, byte[] labels, byte[] gray, int width, int height) {
        List<SystemRun> systems = new ArrayList<>();
        for (StaffRun staff : staffs) {
            if (!systems.isEmpty()) {
                SystemRun previous = systems.get(systems.size() - 1);
                float verticalGap = staff.top - previous.bottom;
                float gap = Math.max(previous.lastStaff.gap, staff.gap);
                boolean compactAligned =
                        verticalGap <= gap * MAX_GRAND_STAFF_SEPARATION_GAPS
                                && MeasureBoundaryColumns.aligned(previous.boundaries, staff.boundaries, width, gap);
                boolean visiblyConnected =
                        gray != null
                                && (verticalGap <= gap * MAX_CONNECTED_STAFF_SEPARATION_GAPS
                                        || (verticalGap <= gap * MAX_ALIGNED_CONNECTED_STAFF_SEPARATION_GAPS
                                                && sharedInteriorBarlines(previous.lastStaff, staff, gap)))
                                && connectedByVerticalRule(
                                        gray, width, height, previous, staff, gap, false);
                boolean wideEngraving =
                        gray != null
                                && verticalGap > gap * MAX_ALIGNED_CONNECTED_STAFF_SEPARATION_GAPS
                                && verticalGap <= gap * MAX_MULTIPLE_RULE_STAFF_SEPARATION_GAPS
                                && previous.members.size() == 1
                                && Math.abs(previous.lastStaff.gap - staff.gap) <= gap * .12f
                                && sharedInteriorBarlines(previous.lastStaff, staff, gap)
                                && connectedByVerticalRule(
                                        gray, width, height, previous, staff, gap, true);
                boolean paleLeftConnector = gray != null && !visiblyConnected && !wideEngraving
                        && previous.members.size() == 1
                        && insetPrintedLeftConnector(gray, width, height, previous.lastStaff, staff, gap);
                int recoveredDivider = gray != null && previous.members.size() == 1
                        ? missedTwoBarFrameDivider(gray, width, height, previous.lastStaff, staff, gap) : -1;
                StaffRun cue = previous.lastStaff;
                boolean insetCue =
                        labels != null
                                && insetCueStaff(gray, width, height, cue, staff)
                                && countLabel(
                                                labels,
                                                width,
                                                height,
                                                NOTEHEAD,
                                                cue.left,
                                                cue.right,
                                                Math.round(cue.top - cue.gap * 2),
                                                Math.round(cue.bottom + cue.gap * 2))
                                        >= cue.gap * cue.gap * .4f;
                if ((compactAligned && (gray == null || verticalGap < 0))
                        || visiblyConnected
                        || wideEngraving
                        || paleLeftConnector
                        || recoveredDivider >= 0
                        || insetCue) {
                    List<Integer> upperBoundaries = previous.boundaries,
                            lowerBoundaries = staff.boundaries;
                    if (gray != null) {
                        upperBoundaries =
                                ClosedHeadBarlineGuard.withoutOwnedByOtherStaff(
                                        previous.boundaries,
                                        staff.boundaries,
                                        gray,
                                        width,
                                        height,
                                        Math.round(staff.top),
                                        Math.round(staff.bottom),
                                        staff.gap);
                        lowerBoundaries =
                                ClosedHeadBarlineGuard.withoutOwnedByOtherStaff(
                                        staff.boundaries,
                                        previous.boundaries,
                                        gray,
                                        width,
                                        height,
                                        Math.round(previous.lastStaff.top),
                                        Math.round(previous.lastStaff.bottom),
                                        previous.lastStaff.gap);
                    }
                    StaffRun upper = previous.lastStaff;
                    if (gray != null && previous.members.size() == 1) {
                        var upperEvidence = upperBoundaries;
                        upperBoundaries = withoutOwnedLedgerStems(upperBoundaries, lowerBoundaries,
                                upper, labels, gray, width, height, true);
                        lowerBoundaries = withoutOwnedLedgerStems(lowerBoundaries, upperEvidence,
                                staff, labels, gray, width, height, false);
                    }
                    previous.bottom = staff.bottom;
                    previous.lastStaff = staff;
                    previous.members.add(staff);
                    previous.gap = (previous.gap + staff.gap) / 2f;
                    previous.boundaries =
                            MeasureBoundaryColumns.mergeBoundaries(upperBoundaries, lowerBoundaries, width, previous.gap);
                    if (recoveredDivider >= 0)
                        previous.boundaries = List.of(previous.boundaries.get(0), recoveredDivider,
                                previous.boundaries.get(previous.boundaries.size() - 1));
                    if (paleLeftConnector)
                        previous.boundaries = recoverPalePairedBars(
                                previous.boundaries, gray, width, height, upper, staff, previous.gap);
                    continue;
                }
            }
            systems.add(new SystemRun(staff));
        }
        return systems;
    }

    /** Two edge-only staves can share a proved interior cut despite broken segmented rules. */
    private static int missedTwoBarFrameDivider(
            byte[] gray, int width, int height, StaffRun upper, StaffRun lower, float gap) {
        int space = lower.top - upper.bottom;
        int left = Math.max(upper.left, lower.left), right = Math.min(upper.right, lower.right);
        if (upper.boundaries.size() != 2 || lower.boundaries.size() != 2
                || space < gap * 2 || space > gap * 9 || right - left < gap * 14
                || Math.abs(upper.gap - lower.gap) > gap * .12f
                || Math.abs(upper.left - lower.left) > gap || Math.abs(upper.right - lower.right) > gap)
            return -1;

        int first = Math.round(left + gap * 4), last = Math.round(right - gap * 4);
        int middle = (upper.bottom + lower.top) / 2;
        int firstHit = -1, lastHit = -1;
        for (int x = first; x <= last; x++) {
            if ((gray[middle * width + x] & 255) > RAW_BARLINE_DARK
                    || !verticalRuleAt(gray, width, x, upper.top, lower.bottom, gap)
                    || !horizontalStaffBeside(gray, width, height, x, upper.top, upper.gap, upper.slope, upper.track)
                    || !horizontalStaffBeside(gray, width, height, x, lower.top, lower.gap, lower.slope, lower.track))
                continue;
            if (firstHit < 0) firstHit = x;
            if (x - firstHit > gap) return -1;
            lastHit = x;
        }
        int reach = Math.round(gap * 1.3f);
        if (firstHit < 0
                || !fullFrameRuleNear(gray, width, upper, lower, left, reach, gap)
                || !fullFrameRuleNear(gray, width, upper, lower, right, reach, gap)) return -1;
        int divider = (firstHit + lastHit) / 2;
        // The common frame proves the layout, but cannot disown an unlabelled notehead on its middle axis.
        return GrandStaffBarlineInk.grandThinAxis(gray, width, divider, upper.top, lower.bottom, gap,
                        dividerStaffRows(upper, divider, width), dividerStaffRows(lower, divider, width))
                ? divider : -1;
    }

    private static float[] dividerStaffRows(StaffRun staff, int x, int width) {
        float[] local = staff.track == null ? null : staff.track.at(x);
        float bottom = local == null ? staff.bottom + staff.slope * (x - width * .5f) : local[0];
        float step = local == null ? staff.gap : local[1];
        var rows = new float[5];
        for (int i = 0; i < rows.length; i++) rows[i] = bottom - (4 - i) * step;
        return rows;
    }

    private static boolean fullFrameRuleNear(
            byte[] gray, int width, StaffRun upper, StaffRun lower, int edge, int reach, float gap) {
        for (int x = Math.max(0, edge - reach); x <= Math.min(width - 1, edge + reach); x++)
            if (verticalRuleAt(gray, width, x, upper.top, lower.bottom, gap)) return true;
        return false;
    }

    /**
     * Finds a bracket or a barline that physically crosses the whitespace between two staves.
     * Looking only beside already plausible boundaries avoids treating lyrics, dynamics, or one
     * unusually long note stem as a system connector. The raw page is used because the model often
     * labels the upper and lower pieces of one shared barline independently.
     */
    private static boolean connectedByVerticalRule(
            byte[] gray, int width, int height, SystemRun upper, StaffRun lower,
            float gap, boolean requireMultipleInteriorRules) {
        int top = Math.max(0, Math.round(upper.bottom + gap * .12f));
        int bottom = Math.min(height - 1, Math.round(lower.top - gap * .12f));
        if (bottom - top < Math.max(3, Math.round(gap * .45f))) return false;
        List<Integer> candidates =
                new ArrayList<>(upper.boundaries.size() + lower.boundaries.size());
        if (requireMultipleInteriorRules) {
            List<Integer> boundaries = upper.lastStaff.boundaries;
            candidates.addAll(boundaries.subList(1, boundaries.size() - 1));
        } else {
            candidates.addAll(upper.boundaries);
            candidates.addAll(lower.boundaries);
            // Header recognition can inset the reported left edge past a real system bar.
            // Extend that search only when the physical staves agree on the ordered interior bars.
            if (sharedInteriorBarlines(upper.lastStaff, lower, gap)) {
                int left = Math.min(upper.lastStaff.left, lower.left);
                candidates.add(left - Math.round(gap * .85f));
            }
        }
        int horizontalTolerance = Math.max(2, Math.round(gap
                * (requireMultipleInteriorRules ? .85f : 1.65f)));
        int firstRule = -1;
        boolean[] checked = new boolean[width];
        for (int candidate : candidates) {
            int left = Math.max(0, candidate - horizontalTolerance);
            int right = Math.min(width - 1, candidate + horizontalTolerance);
            for (int x = left; x <= right; x++) {
                if (checked[x]) continue;
                checked[x] = true;
                if (bottom - top > gap * 10
                        && !tallConnectorOwned(x, upper.lastStaff, lower, gap)) continue;
                if (verticalRuleAt(gray, width, x, top, bottom, gap)
                        && (horizontalStaffBeside(
                                        gray,
                                        width,
                                        height,
                                        x,
                                        upper.lastStaff.top,
                                        upper.lastStaff.gap,
                                        upper.lastStaff.slope,
                                        upper.lastStaff.track)
                                || staggeredCueBracket(
                                        gray, width, height, x, upper.lastStaff, lower, gap))
                        && horizontalStaffBeside(
                                gray,
                                width,
                                height,
                                x,
                                lower.top,
                                lower.gap,
                                lower.slope,
                                lower.track)) {
                    if (!requireMultipleInteriorRules
                            || (firstRule >= 0 && x - firstRule > gap * 4)) return true;
                    if (firstRule < 0) firstRule = x;
                    break;
                }
            }
        }
        return false;
    }

    /** A long interior stroke joins two staves only at a bar independently found in both. */
    private static boolean tallConnectorOwned(int x, StaffRun upper, StaffRun lower, float gap) {
        // The existing opening search may begin outside an inset clef/header.
        if (x <= Math.min(upper.left, lower.left) + gap * 1.7f) return true;
        return upper.boundaries.stream().anyMatch(bar -> Math.abs(bar - x) <= gap * .85f)
                && lower.boundaries.stream().anyMatch(bar -> Math.abs(bar - x) <= gap * .85f);
    }

    private static boolean sharedInteriorBarlines(StaffRun upper, StaffRun lower, float gap) {
        List<Integer> a = upper.boundaries, b = lower.boundaries;
        if (a.size() < 4 || a.size() != b.size()
                || Math.abs(upper.left - lower.left) > gap * 2.5f
                || Math.abs(upper.right - lower.right) > gap * 2.5f) return false;
        for (int i = 1; i < a.size() - 1; i++)
            if (Math.abs(a.get(i) - b.get(i)) > gap * .85f) return false;
        return true;
    }

    /** The measured rail start may be inset by a clef even though a pale staff joins its bracket. */
    private static boolean insetPrintedLeftConnector(
            byte[] gray, int width, int height, StaffRun upper, StaffRun lower,
            float gap) {
        int top = upper.bottom + Math.round(gap * .12f);
        int bottom = lower.top - Math.round(gap * .12f);
        if (bottom - top < gap * 2 || Math.abs(upper.gap - lower.gap) > gap * .12f
                || Math.abs(upper.left - lower.left) > gap * 4.25f
                || Math.abs(upper.right - lower.right) > gap * 2
                || bottom - top > gap * 9 || matchingInteriorBars(upper, lower, gap) < 3)
            return false;
        int first = Math.max(0, Math.max(upper.left, lower.left) - Math.round(gap * 4.5f));
        int last = Math.min(upper.left, lower.left) + Math.round(gap * 1.2f);
        int start = upper.top - Math.round(gap * .8f);
        int finish = lower.bottom + Math.round(gap * .8f);
        if (start < 0 || finish >= height) return false;
        int radius = Math.max(1, Math.round(gap * .16f));
        for (int x = first; x <= last; x++) {
            if (!verticalRuleAt(gray, width, x, top, bottom, gap)) continue;
            boolean clear = true;
            for (int row : new int[] {start, finish})
                for (int c = Math.max(0, x - radius);
                        c < Math.min(width, x + radius + 1); c++)
                    if ((gray[row * width + c] & 255) < RAW_BARLINE_DARK) clear = false;
            if (clear && paleRightRules(gray, width, height, x, upper)
                    && paleRightRules(gray, width, height, x, lower)) return true;
        }
        return false;
    }

    private static int matchingInteriorBars(StaffRun upper, StaffRun lower, float gap) {
        int matched = 0;
        int first = 1;
        for (int i = 1; i + 1 < upper.boundaries.size(); i++) {
            int column = upper.boundaries.get(i);
            while (first + 1 < lower.boundaries.size()
                    && lower.boundaries.get(first) < column - gap * .6f) first++;
            if (first + 1 < lower.boundaries.size()
                    && Math.abs(column - lower.boundaries.get(first)) <= gap * .6f) {
                matched++;
                first++;
            }
        }
        return matched;
    }

    private static boolean paleRightRules(
            byte[] gray, int width, int height, int x, StaffRun staff) {
        float gap = staff.gap;
        int start = x + Math.round(gap * .9f);
        int end = Math.min(width, x + Math.round(gap * 4.75f));
        if (end - start < gap * 3) return false;
        int radius = Math.max(2, Math.round(gap * .25f));
        int flank = Math.max(2, Math.round(gap * .33f));
        for (int line = 0; line < 5; line++) {
            int hits = 0;
            for (int column = start; column < end; column++) {
                int predicted = Math.round(staff.top + line * gap
                        + staff.slope * (column - width * .5f));
                for (int y = Math.max(flank, predicted - radius);
                        y <= Math.min(height - 1 - flank, predicted + radius); y++) {
                    int ink = gray[y * width + column] & 255;
                    if (ink <= 225 && (gray[(y - flank) * width + column] & 255) >= ink + 12
                            && (gray[(y + flank) * width + column] & 255) >= ink + 12) {
                        hits++;
                        break;
                    }
                }
            }
            if (hits * 2 < end - start) return false;
        }
        return true;
    }

    /** Restore one boundary only when the two physical rulers end their own full ink columns. */
    private static List<Integer> recoverPalePairedBars(
            List<Integer> boundaries, byte[] gray, int width, int height,
            StaffRun upper, StaffRun lower, float gap) {
        var recovered = new ArrayList<Integer>();
        int margin = Math.round(gap * 6);
        for (int i = 1; i + 1 < boundaries.size(); i++) {
            int left = boundaries.get(i), right = boundaries.get(i + 1);
            if (right - left < gap * 25) continue;
            int start = -1, end = -1;
            boolean ambiguous = false;
            for (int x = left + margin; x <= right - margin; x++) {
                if (!isolatedPaleRule(gray, width, height, x, upper)
                        || !isolatedPaleRule(gray, width, height, x, lower)) continue;
                if (start < 0) start = x;
                else if (x > end + 1 || x - start > gap * .75f) {
                    ambiguous = true;
                    break;
                }
                end = x;
            }
            if (start < 0 || ambiguous) continue;
            int cut = Math.round((start + end) * .5f);
            if (!ClosedHeadBarlineGuard.attached(gray, width, height, cut, upper.top, upper.bottom, upper.gap)
                    && !ClosedHeadBarlineGuard.attached(gray, width, height, cut, lower.top, lower.bottom, lower.gap))
                recovered.add(cut);
        }
        if (recovered.isEmpty() || boundaries.size() + recovered.size() > 32) return boundaries;
        recovered.addAll(boundaries);
        recovered.sort(Integer::compare);
        return List.copyOf(recovered);
    }

    private static boolean isolatedPaleRule(byte[] gray, int width, int height, int x, StaffRun staff) {
        int radius = Math.max(1, Math.round(staff.gap * .13f));
        int flank = Math.max(radius + 1, Math.round(staff.gap * .85f));
        float delta = staff.slope * (x - width * .5f);
        int top = Math.round(staff.top + delta), bottom = Math.round(staff.bottom + delta);
        int clearance = Math.round(staff.gap * .65f);
        if (x < flank || x + flank >= width || top - clearance < 0 || bottom + clearance >= height)
            return false;
        for (int y : new int[] {top - clearance, bottom + clearance})
            for (int c = x - radius; c <= x + radius; c++)
                if ((gray[y * width + c] & 255) < 218) return false;
        int misses = 0, maxMisses = (bottom - top + 1) / 16;
        for (int y = top; y <= bottom; y++) {
            int offset = y * width + x;
            int ink = 255;
            for (int dx = -radius; dx <= radius; dx++)
                ink = Math.min(ink, gray[offset + dx] & 255);
            boolean narrow = false;
            if (ink <= 194) {
                int left = 0, right = 0;
                for (int dx = radius + 1; dx <= flank; dx++) {
                    left = Math.max(left, gray[offset - dx] & 255);
                    right = Math.max(right, gray[offset + dx] & 255);
                }
                narrow = Math.min(left, right) - ink >= 24;
            }
            if (!narrow && ++misses > maxMisses) return false;
        }
        return true;
    }

    /** A reduced staff can enter after the first bar of its full-sized partner.
     * Its system bracket still starts at the partner's left edge. Require the
     * nested extent, shared bars and bounded bracket ends before joining it. */
    private static boolean staggeredCueBracket(
            byte[] gray, int width, int height, int x, StaffRun upper, StaffRun lower, float gap) {
        if (upper.slope != 0
                || lower.slope != 0
                || upper.gap < lower.gap * .6f
                || upper.gap > lower.gap * .9f
                || upper.left < lower.left + gap * 8
                || upper.right - upper.left > (lower.right - lower.left) * .85f
                || Math.abs(upper.right - lower.right) > gap * 2
                || Math.abs(x - lower.left) > gap * 1.7f
                || upper.boundaries.size() < 3) return false;
        for (int boundary : upper.boundaries) {
            boolean shared = false;
            for (int other : lower.boundaries)
                if (Math.abs(boundary - other) <= gap * .9f) {
                    shared = true;
                    break;
                }
            if (!shared) return false;
        }
        if (!horizontalStaffBeside(
                gray, width, height, upper.left, upper.top, upper.gap, upper.slope)) return false;
        int top = Math.max(0, Math.round(upper.top)),
                bottom = Math.min(height - 1, Math.round(lower.bottom));
        if (!verticalRuleAt(gray, width, x, top, bottom, gap)) return false;
        int margin = Math.max(3, Math.round(gap * .75f));
        // A page crease continues beyond the system; a bracket ends beside its rules.
        if (top - margin < 0 || bottom + margin >= height) return false;
        int radius = Math.max(1, Math.round(gap * .16f));
        for (int row : new int[] {top - margin, bottom + margin})
            for (int column = Math.max(0, x - radius);
                    column <= Math.min(width - 1, x + radius);
                    column++) if ((gray[row * width + column] & 255) < 205) return false;
        return true;
    }

    /** A crease can cross every system, but it does not join their five printed rules. */
    private static boolean horizontalStaffBeside(
            byte[] gray, int width, int height, int x, float top, float gap, float slope) {
        return horizontalStaffBeside(gray, width, height, x, top, gap, slope, null);
    }

    /** Connector ownership follows the same local five-rule frame as measure geometry. */
    private static boolean horizontalStaffBeside(
            byte[] gray,
            int width,
            int height,
            int x,
            float top,
            float gap,
            float slope,
            StaffPitchTrack track) {
        // Keep an already proved affine connection; local tracks add curved-rule evidence.
        if (track != null && horizontalStaffBeside(gray, width, height, x, top, gap, slope))
            return true;
        int radius = Math.max(2, Math.round(gap * .25f));
        for (int side : new int[] {-1, 1}) {
            int supported = 0;
            for (int line = 0; line < 5; line++) {
                int samples = 0, hits = 0;
                for (int offset = Math.round(gap * 2); offset <= Math.round(gap * 6); offset++) {
                    int xx = x + side * offset;
                    if (xx < 0 || xx >= width) continue;
                    samples++;
                    float[] local = track == null ? null : track.at(xx);
                    int yy =
                            Math.round(
                                    local == null
                                            ? top + line * gap + slope * (xx - width * .5f)
                                            : local[0] - (4 - line) * local[1]);
                    if (thinHorizontalInk(gray, width, height, xx, yy, radius, gap)) hits++;
                }
                int nearSamples = 0, nearHits = 0;
                for (int offset = 0; offset <= Math.round(gap); offset++) {
                    int xx = x + side * offset;
                    if (xx < 0 || xx >= width) continue;
                    nearSamples++;
                    float[] local = track == null ? null : track.at(xx);
                    int yy =
                            Math.round(
                                    local == null
                                            ? top + line * gap + slope * (xx - width * .5f)
                                            : local[0] - (4 - line) * local[1]);
                    if (thinHorizontalInk(gray, width, height, xx, yy, radius, gap)) nearHits++;
                }
                if (samples >= gap * 2
                        && hits >= samples * .35f
                        && nearSamples >= gap * .5f
                        && nearHits >= nearSamples * .6f) supported++;
            }
            if (supported >= 3) return true;
        }
        return false;
    }

    static boolean thinHorizontalInk(
            byte[] gray, int width, int height, int x, int row, int radius, float gap) {
        int flank = Math.max(2, Math.round(gap * .32f));
        for (int y = Math.max(flank, row - radius);
                y <= Math.min(height - 1 - flank, row + radius);
                y++) {
            int ink = gray[y * width + x] & 255;
            if (ink <= 170
                    && (gray[(y - flank) * width + x] & 255) >= ink + 12
                    && (gray[(y + flank) * width + x] & 255) >= ink + 12) return true;
        }
        return false;
    }

    static boolean verticalRuleAt(
            byte[] gray, int width, int centerX, int top, int bottom, float gap) {
        int radius = Math.max(1, Math.round(gap * .16f));
        int edgeBand = Math.max(2, Math.round(gap * .42f));
        int inkStart = Math.max(0, centerX - radius);
        int inkEnd = Math.min(width, centerX + radius + 1);
        int flank = Math.max(radius + 2, Math.round(gap * .85f));
        int leftStart = Math.max(0, centerX - flank);
        int leftEnd = centerX - radius;
        int rightStart = centerX + radius + 1;
        int rightEnd = Math.min(width, centerX + flank + 1);
        if (leftStart >= leftEnd || rightStart >= rightEnd) return false;

        int blankLimit = Math.max(1, Math.round(gap * .18f));
        int rows = bottom - top + 1, darkRows = 0, longest = 0, run = 0, blanks = 0;
        float minimumDarkRows = rows * .66f;
        float minimumRun = rows * .72f;
        boolean touchesTop = false, touchesBottom = false;
        for (int y = top; y <= bottom; y++) {
            if (!touchesTop && y > top + edgeBand) return false;
            if (darkRows + (bottom - y + 1) < minimumDarkRows) return false;
            int row = y * width;
            int ink = 255;
            for (int x = inkStart; x < inkEnd && ink > 0; x++)
                ink = Math.min(ink, gray[row + x] & 0xff);
            // On a shaded page the stroke still needs lighter paper on both sides.
            boolean dark = ink <= RAW_BARLINE_DARK
                    && hasLightPixel(gray, row + leftStart, row + leftEnd, ink + 24)
                    && hasLightPixel(gray, row + rightStart, row + rightEnd, ink + 24);
            if (dark) {
                darkRows++;
                run += blanks + 1;
                blanks = 0;
                longest = Math.max(longest, run);
                if (y <= top + edgeBand) touchesTop = true;
                if (y >= bottom - edgeBand) touchesBottom = true;
                if (touchesTop && touchesBottom && darkRows >= minimumDarkRows && longest >= minimumRun)
                    return true;
            } else if (++blanks > blankLimit) {
                run = 0;
                blanks = 0;
            }
        }
        return false;
    }

    private static boolean hasLightPixel(byte[] gray, int start, int end, int minimum) {
        for (int i = start; i < end; i++) {
            if ((gray[i] & 0xff) >= minimum) return true;
        }
        return false;
    }

    /** An unmatched, interrupted downstem can extend from a ledger note through a full staff. */
    private static List<Integer> withoutOwnedLedgerStems(List<Integer> own,
            List<Integer> other, StaffRun staff, byte[] labels, byte[] gray, int width, int height,
            boolean stackedBeam) {
        List<Integer> retained = null;
        for (int i = 1; i + 1 < own.size(); i++) {
            int x = own.get(i);
            float tolerance = staff.gap * .75f;
            if (nearStaffCut(other, x, tolerance)
                    || !nearStaffCut(other, own.get(i + 1), tolerance)) continue;
            boolean precedingCut = nearStaffCut(other, own.get(i - 1), tolerance);
            boolean precedingOpening = i == 1
                    && Math.abs(other.get(0) - own.get(0)) <= staff.gap * 1.65f;
            if (!precedingCut && !precedingOpening) continue;
            float[] track = staff.track == null ? null : staff.track.at(x);
            float gap = track == null ? staff.gap : track[1];
            float top = track == null ? staff.top + staff.slope * (x - width * .5f)
                    : track[0] - 4 * gap;
            boolean interrupted = !stackedBeam && precedingCut
                    && LedgerStemEvidence.interruptedLedgerDownstem(labels, gray, width, height, x, top, gap);
            if (!interrupted && !LedgerStemEvidence.leaningLedgerBeamStem(labels, gray, width, height, x, top, gap, stackedBeam)
                    && (!precedingCut || stackedBeam
                            || !LedgerStemEvidence.leaningLedgerBeamStem(labels, gray, width, height, x, top, gap, true)))
                continue;
            if (retained == null) retained = new ArrayList<>(own);
            retained.remove(Integer.valueOf(x));
        }
        return retained == null ? own : List.copyOf(retained);
    }

    private static boolean nearStaffCut(List<Integer> boundaries, int x, float tolerance) {
        for (int candidate : boundaries)
            if (Math.abs(candidate - x) <= tolerance) return true;
        return false;
    }

    /** A barline can be faint on only one stave of a grand staff. Once the staves are known to
     * align, retain the union of their independently detected boundaries instead of selecting
     * whichever stave happened to produce the larger list. */
    private static void addMeasures(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            SystemRun system,
            List<MeasureRegion> output,
            float headTop,
            float headBottom,
            boolean lastSystem,
            SelectedMeasureOrigins origins,
            Consumer<MeasureRegion> onProvisionalMeasure) {
        List<Integer> boundaries = system.boundaries;
        boolean skippedOpeningHeader = false;
        ScoreMeterChange openingMeter = null;
        int openingMeterCut = -1;
        for (int index = 0; index + 1 < boundaries.size(); index++) {
            int rawLeft = boundaries.get(index), rawRight = boundaries.get(index + 1);
            if (gray != null && index + 2 == boundaries.size() && system.members.size() == 1
                    && system.lastStaff.track != null) {
                float[] phase = system.lastStaff.track.at(rawRight);
                int closing = CurvedStaffTail.closingBarAfterBeamedTail(
                        labels, gray, width, height, rawRight, phase[0], system.gap);
                if (closing > rawRight && clippedClosingHead(labels, width, height, rawRight, closing,
                        system.top, system.bottom, system.gap, system.lastStaff.slope)) rawRight = closing;
            }
            float shiftLeft = system.slope * (rawLeft - width / 2f);
            float shiftRight = system.slope * (rawRight - width / 2f);
            float top =
                    Math.max(
                            0f,
                            (system.top + Math.min(shiftLeft, shiftRight) - system.gap * 2.1f)
                                    / height);
            float bottom =
                    Math.min(
                            1f,
                            (system.bottom + Math.max(shiftLeft, shiftRight) + system.gap * 2.1f)
                                    / height);
            if (system.firstStaff.track != null) {
                float[] a = system.firstStaff.track.at(rawLeft),
                        b = system.firstStaff.track.at(rawRight);
                top =
                        Math.max(
                                0,
                                (Math.min(a[0] - 4 * a[1], b[0] - 4 * b[1]) - system.gap * 2.1f)
                                        / height);
            }
            if (system.lastStaff.track != null) {
                float[] a = system.lastStaff.track.at(rawLeft),
                        b = system.lastStaff.track.at(rawRight);
                bottom = Math.min(1, (Math.max(a[0], b[0]) + system.gap * 2.1f) / height);
            }
            int inset = Math.max(2, Math.round(system.gap * 0.55f));
            int playableLeft = rawLeft + inset;
            if (index == 0) {
                // Only the compact header immediately after the left staff edge can be a clef,
                // key, or time signature. Searching the entire first measure lets an isolated
                // class-3 mistake beside a later note chop most of that measure away.
                int headerLimit =
                        Math.min(
                                rawRight,
                                rawLeft + Math.max(Math.round(system.gap * 8f), width / 30));
                int headerRight =
                        MeasureHeaderEvidence.rightmostLabel(
                                labels,
                                width,
                                height,
                                CLEF_OR_KEY,
                                rawLeft,
                                headerLimit,
                                Math.round(system.top - system.gap * 2f),
                                Math.round(system.bottom + system.gap * 2f));
                if (headerRight >= 0)
                    playableLeft =
                            Math.max(
                                    playableLeft,
                                    headerRight + Math.max(2, Math.round(system.gap * 0.8f)));
                // A stray accidental/clef label beside the first note must not
                // crop that note out of the playable measure. A substantial
                // notehead in the header window is the stopping point.
                int firstHead =
                        MeasureHeaderEvidence.firstHeaderHead(
                                labels,
                                width,
                                height,
                                rawLeft,
                                headerLimit,
                                Math.round(headTop),
                                Math.round(headBottom),
                                system.gap);
                if (firstHead < 0 && gray != null && lastSystem && system.members.size() == 1
                        && boundaries.size() <= 3 && rawRight - rawLeft <= system.gap * 22f) {
                    // On a short terminal staff, distant background labels are not clef ink.
                    // Stay beyond the initial clef and key positions and within the printed frame.
                    int staffTop = Math.round(system.top - system.gap * 1.5f);
                    int staffBottom = Math.round(system.bottom + system.gap * 1.1f);
                    firstHead = MeasureHeaderEvidence.firstHeaderHead(
                            labels, width, height, rawLeft + Math.round(system.gap * 4.25f),
                            headerLimit, staffTop, staffBottom, system.gap);
                }
                if (system.members.size() == 1) {
                    int clipped = clippedOpeningChord(labels, gray, width, height,
                            system.firstStaff, rawLeft, firstHead);
                    if (clipped < 0)
                        clipped = clippedOpeningLedgerHead(labels, gray, width, height,
                                system.firstStaff, rawLeft, firstHead);
                    if (clipped < 0)
                        clipped = clippedSlopingOpeningHead(labels, gray, width, height,
                                system.firstStaff, rawLeft, firstHead);
                    if (clipped >= 0) firstHead = clipped;
                }
                if (firstHead >= 0) {
                    int headLeft = Math.max(0, firstHead - Math.max(2, Math.round(system.gap * .12f)));
                    playableLeft = Math.min(playableLeft, headLeft);
                }
            }
            int playableRight = rawRight - inset;
            if (lastSystem && index > 0 && index + 2 == boundaries.size()
                    && pairedTerminalCourtesyTail(labels, gray, width, height, system, rawLeft,
                            rawRight, playableLeft, playableRight, headTop, headBottom)) continue;
            if (index > 0 && index + 2 == boundaries.size()
                    && unprintedTailAfterClosingRule(labels, gray, width, height,
                            system, rawLeft, playableLeft, playableRight,
                            Math.min(Math.round(top * height), Math.round(headTop)),
                            Math.max(Math.round(bottom * height), Math.round(headBottom)))) continue;
            if (!lastSystem && index > 0 && index + 2 == boundaries.size()
                    && pairedPrintedCourtesyKey(labels, gray, width, height, system,
                            playableLeft, playableRight, headTop, headBottom)) continue;
            if (index + 2 == boundaries.size()
                    && index > 0
                    && MeasureHeaderEvidence.courtesySignatureTail(
                            labels,
                            gray,
                            width,
                            height,
                            rawLeft,
                            rawRight,
                            system.firstStaff.top,
                            system.firstStaff.bottom,
                            system.gap,
                            Math.round(headTop),
                            Math.round(headBottom))) continue;
            // A complete key/meter header can contain a vertical numeral that the model
            // classifies as a barline. It may enclose a tiny symbol-only pocket before the
            // first printed note. That pocket has no musical time and must not add a bar.
            if (index == 0
                    && boundaries.size() > 2
                    && playableRight - playableLeft <= system.gap * 4f
                    && countLabel(
                                    labels,
                                    width,
                                    height,
                                    CLEF_OR_KEY,
                                    rawLeft,
                                    rawRight,
                                    Math.round(system.top - system.gap),
                                    Math.round(system.bottom + system.gap))
                            >= system.gap * 2f
                    && countLabel(
                                    labels,
                                    width,
                                    height,
                                    NOTEHEAD,
                                    playableLeft,
                                    playableRight,
                                    Math.round(headTop),
                                    Math.round(headBottom))
                            <= Math.max(1, Math.round(system.gap * .1f))) {
                int stemInk = countLabel(labels, width, height, STEM_OR_REST,
                        playableLeft, playableRight, system.top, system.bottom);
                if (stemInk == 0 || stemInk <= Math.round(system.gap * .3f)
                        && pairedHeaderMeterAtCut(gray, width, height, system, rawRight)) {
                    skippedOpeningHeader = true;
                    continue;
                }
            }
            if (index == 1 && skippedOpeningHeader && boundaries.size() > 3) {
                openingMeter = consecutiveOpeningHeader(labels, gray, width, height, system,
                        playableLeft, playableRight, rawRight, boundaries.get(3),
                        Math.round(headTop), Math.round(headBottom));
                if (openingMeter != null) {
                    openingMeterCut = rawRight;
                    continue;
                }
            }
            if (index == 0 && boundaries.size() > 2
                    && openingRepeatMeterPocket(labels, gray, width, height, system, playableLeft,
                            playableRight, rawRight, boundaries.get(2) - inset, top, bottom)) continue;
            if (index == 0 && boundaries.size() > 2
                    && outsideOpeningConnector(
                            labels, gray, width, height, system, rawLeft, rawRight,
                            Math.round(headTop), Math.round(headBottom))) continue;
            if (playableRight - playableLeft >= Math.max(6, Math.round(system.gap * 2.2f))) {
                var region =
                        new MeasureRegion(
                                playableLeft / (float) width,
                                playableRight / (float) width,
                                top,
                                bottom);
                output.add(region);
                if (onProvisionalMeasure != null) onProvisionalMeasure.accept(region);
                if (origins != null) {
                    var members = new ArrayList<SelectedMeasureOrigins.PhysicalMember>();
                    for (StaffRun member : system.members)
                        members.add(
                                origins.member(
                                        member,
                                        member.gap,
                                        member.left,
                                        member.right,
                                        member.slope,
                                        member.track));
                    origins.emitted(system, members, region, rawLeft, rawRight,
                            output.size() == 1 && rawLeft == openingMeterCut ? openingMeter : null);
                }
            }
        }
    }

    /** A second short, symbol-only header can follow a rejected clef or key pocket. */
    private static ScoreMeterChange consecutiveOpeningHeader(
            byte[] labels, byte[] gray, int width, int height, SystemRun system,
            int left, int right, int cut, int nextCut, int headTop, int headBottom) {
        float gap = system.gap;
        int span = right - left;
        if (gray == null || system.members.size() != 2 || span < gap * 2f || span > gap * 4.65f
                || nextCut - cut < span * 2.5f
                || countLabel(labels, width, height, NOTEHEAD, left, right, headTop, headBottom) != 0
                || countLabel(labels, width, height, STEM_OR_REST, left, right, headTop, headBottom) != 0)
            return null;
        int radius = Math.round(gap * .35f);
        for (int x = cut - radius; x <= cut + radius; x++)
            if (verticalRuleAt(gray, width, x, system.top, system.bottom, gap)) return null;
        for (var staff : system.members) {
            int top = Math.max(0, Math.round(staff.top + Math.min(0, system.slope * (left - width * .5f))
                    - gap * .65f));
            int bottom = Math.min(height - 1, Math.round(staff.bottom
                    + Math.max(0, system.slope * (cut - width * .5f)) + gap * .65f));
            if (countLabel(labels, width, height, CLEF_OR_KEY, left, cut, top, bottom) < gap * 2f)
                return null;
        }
        float shift = system.slope * (cut - width * .5f);
        int upper = Math.round(system.firstStaff.top + shift);
        int lower = Math.round(system.lastStaff.top + shift);
        for (var crop : MeterChangeDetector.candidates(labels, gray, width, height)) {
            float center = (crop.left() + crop.right()) * .5f;
            if (crop.left() < left || Math.abs(center - cut) > gap * .75f
                    || Math.abs(crop.gap() - gap) > gap * .15f) continue;
            int dy;
            if (Math.abs(crop.firstLine() - upper) <= gap * .6f) dy = lower - upper;
            else if (Math.abs(crop.firstLine() - lower) <= gap * .6f) dy = upper - lower;
            else continue;
            var confirmed = pairedOpeningMeter(gray, width, height, crop, dy);
            if (confirmed != null) return confirmed;
        }
        return null;
    }

    static ScoreMeterChange pairedOpeningMeter(byte[] gray, int width, int height,
            MeterChangeDetector.Crop first, int dy) {
        if (first.top() + dy < 0 || first.bottom() + dy >= height) return null;
        var reading = MeterFontMatcher.readCrop(gray, width, height, first);
        if (reading.text().isBlank() || Math.min(reading.topScore(), reading.bottomScore()) < .82f)
            return null;
        var peer = new MeterChangeDetector.Crop(first.left(), first.top() + dy, first.right(),
                first.bottom() + dy, first.firstLine() + dy, first.gap());
        var other = MeterFontMatcher.readCrop(gray, width, height, peer);
        if (!reading.text().equals(other.text()) || Math.min(other.topScore(), other.bottomScore()) < .82f
                || !reading.text().matches("[1-9][0-9]?/(?:1|2|4|8|16|32)")) return null;
        int slash = reading.text().indexOf('/');
        int numerator = Integer.parseInt(reading.text().substring(0, slash));
        return numerator <= 32
                ? new ScoreMeterChange(0, numerator, Integer.parseInt(reading.text().substring(slash + 1)))
                : null;
    }

    /** A few stray stem pixels can belong to a printed meter that was split into a false bar. */
    private static boolean pairedHeaderMeterAtCut(
            byte[] gray, int width, int height, SystemRun system, int cut) {
        if (gray == null || system.members.size() != 2) return false;
        float gap = system.gap;
        int radius = Math.round(gap * .35f);
        for (int x = cut - radius; x <= cut + radius; x++)
            if (verticalRuleAt(gray, width, x, system.top, system.bottom, gap)) return false;
        for (int x = cut - Math.round(gap * .65f); x < cut; x++)
            if (staffHasThreeOverFour(gray, width, height, system.firstStaff, x)
                    && staffHasThreeOverFour(gray, width, height, system.lastStaff, x))
                return true;
        return false;
    }

    private static boolean staffHasThreeOverFour(
            byte[] gray, int width, int height, StaffRun staff, int x) {
        float[] local = staff.track == null ? null : staff.track.at(x);
        float gap = local == null ? staff.gap : local[1];
        float bottom = local == null ? staff.bottom + staff.slope * (x - width * .5f) : local[0];
        return StaffMeterCounterInk.threeOverFourCounters(gray, width, height, x,
                Math.round(bottom - 4 * gap), Math.round(bottom), gap);
    }

    /** A meter-only prefix outside an incoming repeat cannot create a silent bar. */
    private static boolean openingRepeatMeterPocket(byte[] labels, byte[] gray, int width, int height,
            SystemRun system, int left, int right, int cut, int nextRight, float top, float bottom) {
        float gap = system.gap;
        if (gray == null || system.members.size() != 2 || gap < 10 || gap > 28
                || left < 0 || right >= width || nextRight <= cut + gap * 4
                || right - left < gap * 2 || right - left > gap * 4.1f) return false;
        int headInk = 0;
        int from = Math.max(0, Math.round(top * height)), to = Math.min(height - 1, Math.round(bottom * height));
        for (int y = from; y <= to; y++)
            for (int x = left; x <= right; x++) {
                int at = y * width + x;
                if ((gray[at] & 255) >= 165) continue;
                if (labels[at] == STEM_OR_REST || labels[at] == NOTEHEAD && ++headInk > 2) return false;
            }
        var upper = system.firstStaff;
        var lower = system.lastStaff;
        var staffs = List.of(new PlayingTechniqueDetector.Staff(upper.top, upper.bottom, upper.gap, 0, 2),
                new PlayingTechniqueDetector.Staff(lower.top, lower.bottom, lower.gap, 1, 2));
        var slot = new MeasureRegion(left / (float) width, right / (float) width, top, bottom);
        var music = new MeasureRegion((2 * cut - right) / (float) width, nextRight / (float) width, top, bottom);
        boolean incoming = PrintedRepeatGlyphs.detect(gray, width, height, staffs, List.of(slot, music))
                .stream().anyMatch(mark -> mark.boundary() == 1 && !mark.outgoing()
                        && Math.abs(mark.x() * width - cut) <= gap
                        && verticalRuleAt(gray, width, Math.round(mark.x() * width), upper.bottom, lower.top, gap));
        if (!incoming) return false;
        var meter = new MeterChangeDetector.Crop[2];
        String text = null;
        for (var crop : MeterChangeDetector.candidates(labels, gray, width, height)) {
            float center = (crop.left() + crop.right()) * .5f;
            if (center < left || center > right || crop.right() > cut
                    || Math.abs(crop.gap() - gap) > gap * .15f) continue;
            int staff = Math.abs(crop.firstLine() - upper.top) <= gap * .5f ? 0
                    : Math.abs(crop.firstLine() - lower.top) <= gap * .5f ? 1 : -1;
            if (staff < 0) continue;
            var reading = MeterFontMatcher.readCrop(gray, width, height, crop);
            if (reading.text().isBlank() || Math.min(reading.topScore(), reading.bottomScore()) < .84f) continue;
            if (text != null && !text.equals(reading.text())) return false;
            text = reading.text();
            if (meter[staff] == null || crop.right() - crop.left() < meter[staff].right() - meter[staff].left())
                meter[staff] = crop;
        }
        return meter[0] != null && meter[1] != null
                && Math.abs(meter[0].left() + meter[0].right() - meter[1].left() - meter[1].right()) <= gap;
    }


    private static boolean outsideOpeningConnector(
            byte[] labels, byte[] gray, int width, int height, SystemRun system,
            int left, int right, int headTop, int headBottom) {
        float gap = system.gap;
        if (gray == null || system.members.size() < 2 || right - left > gap * 4.5f
                || right - left < gap * 2.5f
                || countLabel(labels, width, height, NOTEHEAD,
                        left, right - Math.round(gap * .55f), headTop, headBottom) > 0) return false;
        int radius = Math.round(gap * .55f);
        int from = Math.max(left, right - radius), to = Math.min(width - 1, right + radius);
        for (int x = from; x <= to; x++) {
            if (!verticalRuleAt(gray, width, x, system.top, system.bottom, gap)) continue;
            boolean startsHere = true;
            for (var staff : system.members) {
                if (openingRuleCount(gray, width, height, staff, x, -1) > 1
                        || openingRuleCount(gray, width, height, staff, x, 1) < 4) {
                    startsHere = false;
                    break;
                }
            }
            if (startsHere) return true;
        }
        return false;
    }

    private static int openingRuleCount(
            byte[] gray, int width, int height, StaffRun staff, int edge, int direction) {
        var gap = staff.gap;
        int radius = Math.max(1, Math.round(.17f * gap));
        int first = Math.round(.65f * gap), last = Math.round(1.85f * gap);
        int[] hits = new int[5];
        for (int distance = first; distance <= last; distance++) {
            int x = edge + direction * distance;
            if (x < 0 || x >= width) return 0;
            float[] local = staff.track == null ? null : staff.track.at(x);
            for (int line = 0; line < hits.length; line++) {
                int row = Math.round(local == null
                        ? staff.top + line * gap + staff.slope * (x - width * .5f)
                        : local[0] - (4 - line) * local[1]);
                if (thinHorizontalInk(gray, width, height, x, row, radius, gap)) hits[line]++;
            }
        }
        int rules = 0;
        for (int hit : hits) if (hit >= (last - first + 1) * .65f) rules++;
        return rules;
    }

    /** Both staves must carry a terminal key preview. One independently clean numeral
     * stack can corroborate the other staff's partially mislabelled numeral. */
    private static boolean pairedTerminalCourtesyTail(
            byte[] labels, byte[] gray, int width, int height, SystemRun system,
            int rawLeft, int rawRight, int playableLeft, int playableRight, float headTop, float headBottom) {
        if (gray == null || system.members.size() != 2 || rawRight - rawLeft < system.gap
                || rawRight - rawLeft > system.gap * 16 || playableRight <= playableLeft) return false;
        int extendedRight = Math.min(width - 1, rawRight + Math.round(system.gap * 1.7f));
        int[] starts = new int[2], ends = new int[2], tops = new int[2], bottoms = new int[2];
        float[] gaps = new float[2];
        boolean keysOnly = true;
        for (int i = 0; i < 2; i++) {
            var staff = system.members.get(i);
            float x = (rawLeft + rawRight) * .5f;
            float[] local = staff.track == null ? null : staff.track.at(x);
            float gap = local == null ? staff.gap : local[1];
            float shift = (x - width * .5f) * staff.slope;
            int top = Math.round(local == null ? staff.top + shift : local[0] - 4 * gap);
            int bottom = Math.round(local == null ? staff.bottom + shift : local[0]);
            if (gap < 6 || top < 0 || bottom >= height || bottom <= top) return false;
            keysOnly &= CourtesyKeyTailInk.matches(
                    labels, gray, width, height, playableLeft, playableRight, top, gap);
            // The inset is past the divider even when the stave model includes its edge.
            starts[i] = Math.max(0, Math.round(top - gap * 1.45f));
            ends[i] = Math.min(height - 1, Math.round(bottom + gap * 1.45f));
            tops[i] = top;
            bottoms[i] = bottom;
            gaps[i] = gap;
        }
        // A stack or key on one stave cannot veto music in the interstaff ledger space.
        for (int y = Math.max(0, Math.round(headTop)); y <= Math.min(height - 1, Math.round(headBottom)); y++) {
            boolean inStaff = y >= starts[0] && y <= ends[0] || y >= starts[1] && y <= ends[1];
            for (int x = inStaff ? extendedRight + 1 : playableLeft; x < width; x++)
                if (labels[y * width + x] == NOTEHEAD && (gray[y * width + x] & 255) < 180)
                    return false;
        }
        if (MeterOnlyCourtesyTail.matchesPairedCommonTimeAfterKey(labels, gray, width, height,
                rawLeft, playableLeft, extendedRight, tops, bottoms, gaps)) return true;
        if (rawRight - rawLeft > system.gap * 8) return false;
        if (keysOnly) return true;
        boolean cleanMeter = false;
        for (int i = 0; i < 2; i++) {
            float gap = gaps[i];
            int key = 0;
            for (int y = starts[i]; y <= ends[i]; y++)
                for (int x = playableLeft; x <= playableRight; x++)
                    if (labels[y * width + x] == CLEF_OR_KEY && (gray[y * width + x] & 255) < 165) key++;
            if (key < gap * gap || !MeterOnlyCourtesyTail.matchesPairedTerminalSymbols(labels, gray, width, height,
                    playableLeft, extendedRight, tops[i], bottoms[i], gap)) return false;
            cleanMeter |= MeterOnlyCourtesyTail.matchesStackedSymbols(labels, gray, width, height,
                    playableLeft, extendedRight, tops[i], bottoms[i], gap);
        }
        return cleanMeter;
    }

    private static boolean unprintedTailAfterClosingRule(
            byte[] labels, byte[] gray, int width, int height, SystemRun system,
            int rule, int left, int right, int top, int bottom) {
        if (gray == null || left < 0 || right >= width || left > right) return false;
        int firstRow = Math.max(0, top);
        int lastRow = Math.min(height - 1, bottom);
        if (firstRow > lastRow) return false;
        for (int y = firstRow; y <= lastRow; y++) {
            for (int x = left; x <= right; x++) {
                int pixel = y * width + x;
                if (labels[pixel] != 0 || (gray[pixel] & 255) < 150) return false;
            }
        }
        // Confirm the closing rule from source ink on each staff before dropping the tail.
        for (StaffRun staff : system.members) {
            float[] local = staff.track == null ? null : staff.track.at(rule);
            float shift = staff.slope * (rule - width / 2f);
            float gap = local == null ? staff.gap : local[1];
            int first = Math.round(local == null ? staff.top + shift : local[0] - 4 * gap);
            int last = Math.round(local == null ? staff.bottom + shift : local[0]);
            if (first < 0 || last >= height || last <= first
                    || !verticalRuleAt(gray, width, rule, first, last, gap)
                    || ClosedHeadBarlineGuard.attached(gray, width, height, rule, first, last, gap)) {
                return false;
            }
        }
        return true;
    }

    /** On a system break, real double dividers and independent keys on both staves
     * take ownership of a silent preview before raw notehead recovery can claim its counters. */
    private static boolean pairedPrintedCourtesyKey(
            byte[] labels, byte[] gray, int width, int height, SystemRun system,
            int left, int right, float headTop, float headBottom) {
        if (gray == null || system.members.size() != 2 || right - left < system.gap
                || right - left > system.gap * 6) return false;
        float x = (left + right) * .5f;
        for (var staff : system.members) {
            float[] local = staff.track == null ? null : staff.track.at(x);
            float gap = local == null ? staff.gap : local[1];
            float top = local == null ? staff.top + staff.slope * (x - width * .5f)
                    : local[0] - 4 * gap;
            if (!CourtesyKeyTailInk.matchesSourceOwned(
                    labels, gray, width, height, left, right, Math.round(top), gap)) return false;
        }
        for (int y = Math.max(0, Math.round(headTop)); y <= Math.min(height - 1, Math.round(headBottom)); y++)
            for (int col = left; col < width; col++) {
                int pixel = y * width + col;
                if (labels[pixel] == NOTEHEAD && (gray[pixel] & 255) < 230) return false;
            }
        return true;
    }

    private static int rightmostLabel(
            byte[] labels,
            int width,
            int height,
            byte wanted,
            int left,
            int right,
            int top,
            int bottom) {
        for (int x = Math.min(width - 1, right); x >= Math.max(0, left); x--)
            for (int y = Math.max(0, top); y <= Math.min(height - 1, bottom); y++)
                if (labels[y * width + x] == wanted) return x;
        return -1;
    }

    private static boolean continuousStaffExtension(int[] columns, int left, int right) {
        int supported = 0;
        for (int x = left; x <= right; x++) if (columns[x] >= 4) supported++;
        return supported >= (right - left + 1) * .90f;
    }

    /** Preserve a chord clipped where the detected staff begins at its shared upstem. */
    private static int clippedOpeningChord(
            byte[] labels, byte[] gray, int width, int height, StaffRun staff, int edge, int nextHead) {
        float gap = staff.gap;
        if (gray == null || edge != staff.left || gap < 8 || gap > 35
                || nextHead <= edge || nextHead - edge > gap * 4.8f
                || edge - gap * 2.5f < 0 || edge + gap >= width) return -1;
        int near = edge - Math.round(gap * 1.5f);
        int staffTop = Math.round(staff.top - gap), staffBottom = Math.round(staff.bottom + gap);
        if (countLabel(labels, width, height, NOTEHEAD, near, edge - 1, staffTop, staffBottom)
                < gap * gap * .6f) return -1;
        float hint = staff.track == null ? staff.bottom + staff.slope * (edge - width * .5f)
                : staff.track.at(edge)[0];
        var printed = PrintedDirectionStaff.printedRules(gray, width, height, edge, hint, gap);
        if (printed == null || Math.abs(printed[0] - hint) > gap * .7f) return -1;
        gap = printed[1];
        int top = Math.round(printed[0] - gap * 4.15f);
        int bottom = Math.round(printed[0] + gap * .25f);
        if (top < gap * 1.6f || bottom + 1 >= height) return -1;
        for (int x = edge - Math.round(gap * .9f); x <= edge - Math.round(gap * .4f); x++) {
            int start = -1, upper = -1;
            for (int y = top; y <= bottom + 1; y++) {
                int at = y * width + x;
                boolean body = y <= bottom && labels[at] == NOTEHEAD
                        && (labels[at - 1] == NOTEHEAD || labels[at + 1] == NOTEHEAD);
                if (body) {
                    if (start < 0) start = y;
                    continue;
                }
                if (start < 0) continue;
                int center = (start + y - 1) / 2, size = y - start;
                start = -1;
                if (size < gap * .53f || size > gap * 1.34f
                        || !FilledSparseBeamHead.completeInterior(gray, width, height, x, center, gap))
                    continue;
                if (upper >= 0 && center - upper >= gap && center - upper <= gap * 2.7f
                        && openingChordShaft(labels, gray, width, x, edge, upper, center, gap)) {
                    return firstHeaderHead(labels, width, height, x - Math.round(gap * .8f),
                            x, upper - Math.round(gap * .6f), center + Math.round(gap * .6f), gap);
                }
                upper = center;
            }
        }
        return -1;
    }

    private static boolean openingChordShaft(byte[] labels, byte[] gray, int width, int x,
            int edge, int upper, int lower, float gap) {
        int firstAxis = Math.max(edge - Math.round(gap * .32f), x + Math.round(gap * .34f));
        int lastAxis = Math.min(edge + Math.round(gap * .14f), x + Math.round(gap * .78f));
        int flank = Math.max(3, Math.round(gap * .23f));
        for (int axis = firstAxis; axis <= lastAxis; axis++) {
            int rows = 0, ink = 0, semantic = 0;
            for (int y = upper - Math.round(gap * 1.3f); y <= lower - Math.round(gap * .58f); y++) {
                if (Math.abs(y - upper) <= gap * .55f) continue;
                rows++;
                int at = y * width + axis;
                int tone = Math.min(gray[at - 1] & 255, Math.min(gray[at] & 255, gray[at + 1] & 255));
                if (tone < 175 && Math.min(gray[at - flank] & 255, gray[at + flank] & 255) >= tone + 20)
                    ink++;
                if (labels[at - 1] == STEM_OR_REST || labels[at] == STEM_OR_REST
                        || labels[at + 1] == STEM_OR_REST) semantic++;
            }
            if (ink >= rows * .82f && semantic >= gap) return true;
        }
        return false;
    }

    /** Recover an in-staff opening head clipped from a sloping row, with both shafts and their beam. */
    private static int clippedSlopingOpeningHead(byte[] labels, byte[] gray, int width, int height,
            StaffRun staff, int edge, int nextHead) {
        float gap = staff.gap;
        if (gray == null || edge != staff.left || Math.abs(staff.slope) < .035f || gap < 8 || gap > 24
                || nextHead - edge < gap * .45f || nextHead - edge > gap * 1.55f
                || edge < gap * 7 || nextHead + gap * 3 >= width) return -1;
        float hint = staff.track == null ? staff.bottom + staff.slope * (edge - width * .5f)
                : staff.track.at(edge)[0];
        var middle = PrintedDirectionStaff.printedRules(gray, width, height, edge, hint, gap);
        if (middle == null || Math.abs(middle[0] - hint) > gap * .65f) return -1;
        int minX = edge - Math.round(gap * 5.5f), maxX = edge - Math.round(gap * 2.55f);
        int top = Math.round(middle[0] - gap * 4.7f), bottom = Math.round(middle[0] - gap * .4f);
        if (top < gap || bottom + gap * 2 >= height) return -1;
        int first = firstHeaderHead(labels, width, height, minX, maxX, top, bottom, gap);
        if (first < 0 || nextHead - first < gap * 4 || nextHead - first > gap * 6.2f) return -1;
        var a = slopingOpeningBeamHead(labels, gray, width, height, first, middle, staff.slope, edge);
        var b = slopingOpeningBeamHead(labels, gray, width, height, nextHead, middle, staff.slope, edge);
        if (a == null || b == null || Math.abs(a.y - b.y) > gap * 1.6f
                || Math.abs((b.bottom - a.bottom) / (nextHead - first) - staff.slope) > .055f) return -1;
        int x0 = first + Math.round(gap * .25f), x1 = nextHead - Math.round(gap * .55f);
        int railStart = openingBeamBottom(labels, gray, width, x0, a.bottom, gap);
        int railEnd = openingBeamBottom(labels, gray, width, x1, b.bottom, gap);
        if (railStart < 0 || railEnd < 0
                || Math.abs((railEnd - railStart) / (float) (x1 - x0) - staff.slope) > .065f
                || !RawBeamShapeEvidence.fullSingleBeamSymbolBand(labels, gray, width, height,
                        new int[] {x0, railStart, 1}, new int[] {x1, railEnd, 1}, gap)
                || !slopingOpeningShaft(labels, gray, width, first, a.y, railStart, gap)
                || !slopingOpeningShaft(labels, gray, width, nextHead, b.y, railEnd, gap)) return -1;
        return first;
    }

    private record SlopingOpeningBeamHead(float y, float bottom) {}

    private static SlopingOpeningBeamHead slopingOpeningBeamHead(byte[] labels, byte[] gray, int width,
            int height, int left, float[] middle, float slope, int edge) {
        float gap = middle[1], hint = middle[0] + slope * (left + gap * .65f - edge);
        var rules = PrintedDirectionStaff.printedRules(gray, width, height, left + gap * .65f, hint, gap);
        if (rules == null || Math.abs(rules[0] - hint) > gap * .4f
                || Math.abs(rules[1] - gap) > gap * .1f) return null;
        int start = Math.round(rules[0] - 4.15f * gap), end = Math.round(rules[0] - .45f * gap);
        int count = 0, sumX = 0, sumY = 0;
        for (int y = start; y <= end; y++)
            for (int x = left; x <= left + Math.round(gap * 1.65f); x++)
                if (labels[y * width + x] == NOTEHEAD) {
                    count++;
                    sumX += x;
                    sumY += y;
                }
        if (count < gap * gap * .6f || count > gap * gap * 2f) return null;
        float x = sumX / (float) count, y = sumY / (float) count;
        return FilledSparseBeamHead.completeInterior(gray, width, height, x, y, gap)
                ? new SlopingOpeningBeamHead(y, rules[0]) : null;
    }

    private static boolean slopingOpeningShaft(byte[] labels, byte[] gray, int width,
            int left, float headY, int tip, float gap) {
        int from = Math.round(headY + gap * .65f), to = tip - Math.round(gap * .55f);
        int rows = to - from + 1;
        if (rows < gap * 1.65f || rows > gap * 4.5f) return false;
        int flank = Math.max(3, Math.round(gap * .33f));
        for (int shift = -2; shift <= 2; shift++)
            for (int lean = -7; lean <= 7; lean++) {
                int optical = 0, owned = 0;
                for (int y = from; y <= to; y++) {
                    int x = left + shift + Math.round((y - headY) * lean * .025f);
                    int at = y * width + x;
                    int tone = Math.min(gray[at] & 255, Math.min(gray[at - 1] & 255, gray[at + 1] & 255));
                    if (tone < 160 && Math.min(gray[at - flank] & 255, gray[at + flank] & 255) >= tone + 18)
                        optical++;
                    if (labels[at] == STEM_OR_REST || labels[at - 1] == STEM_OR_REST
                            || labels[at + 1] == STEM_OR_REST) owned++;
                }
                if (optical >= rows * .78f && owned >= rows * .72f) return true;
            }
        return false;
    }

    /** Preserve a clipped ledger head whose downstem joins the first in-frame beam. */
    private static int clippedOpeningLedgerHead(
            byte[] labels, byte[] gray, int width, int height, StaffRun staff, int edge, int nextHead) {
        float gap = staff.gap;
        if (gray == null || edge != staff.left || gap < 10 || gap > 28
                || nextHead - edge < gap * 2.8f || nextHead - edge > gap * 6
                || edge - gap * 3 < 0 || nextHead + gap >= width) return -1;
        float hint = staff.track == null ? staff.bottom + staff.slope * (edge - width * .5f)
                : staff.track.at(edge)[0];
        int minX = edge - Math.round(gap * 1.15f), maxX = edge - Math.round(gap * .32f);
        int minY = Math.round(hint - gap * 8), maxY = Math.round(hint - gap * 5.45f);
        if (minY < gap || hint + gap * 2 >= height
                || countLabel(labels, width, height, NOTEHEAD, minX, edge, minY, maxY)
                        < gap * gap * .35f) return -1;
        var phase = PrintedDirectionStaff.printedRules(gray, width, height, edge, hint, gap);
        if (phase == null || Math.abs(phase[0] - hint) > gap * .7f) return -1;
        gap = phase[1];
        for (int x = minX; x <= maxX; x++) {
            int start = -1;
            for (int y = minY; y <= maxY + 1; y++) {
                int at = y * width + x;
                if (y <= maxY && labels[at] == NOTEHEAD
                        && (labels[at - 1] == NOTEHEAD || labels[at + 1] == NOTEHEAD)) {
                    if (start < 0) start = y;
                    continue;
                }
                if (start < 0) continue;
                int center = (start + y - 1) / 2, size = y - start;
                start = -1;
                float step = (phase[0] - center) * 2 / gap;
                if (size < gap * .54f || size > gap * 1.25f || Math.abs(step - 13) > .28f
                        || !openingLedgerBeam(labels, gray, width, height, x, center, nextHead, phase)) continue;
                int left = firstHeaderHead(labels, width, height, x - Math.round(gap * .85f), x,
                        center - Math.round(gap * .7f), center + Math.round(gap * .7f), gap);
                if (left >= 0) return left;
            }
        }
        return -1;
    }

    /** Two short ledger rules and both downstems must belong to the same full beam. */
    static boolean openingLedgerBeam(byte[] labels, byte[] gray, int width, int height,
            int x, int y, int nextHead, float[] phase) {
        if (phase == null) return false;
        float bottom = phase[0], gap = phase[1];
        if (gap < 10 || gap > 28 || Math.abs((bottom - y) * 2 / gap - 13) > .35f
                || x < gap * 2 || nextHead + gap >= width
                || nextHead - x < gap * 3 || nextHead - x > gap * 6.8f
                || y < gap || bottom + gap * 2 >= height
                || !FilledSparseBeamHead.completeInterior(gray, width, height, x, y, gap)
                || !openingLedgerWings(gray, width, x, bottom - 5 * gap, gap)
                || !openingLedgerWings(gray, width, x, bottom - 6 * gap, gap)) return false;
        int leftX = x + Math.round(gap * .13f), rightX = nextHead - Math.round(gap * .8f);
        int leftY = openingBeamBottom(labels, gray, width, leftX, bottom, gap);
        int rightY = openingBeamBottom(labels, gray, width, rightX, bottom, gap);
        return leftY >= 0 && rightY >= 0 && Math.abs(leftY - rightY) <= gap * .45f
                && RawBeamShapeEvidence.fullSingleBeamSymbolBand(labels, gray, width, height,
                        new int[] {leftX, leftY, 1}, new int[] {rightX, rightY, 1}, gap)
                && openingLedgerDownstem(labels, gray, width, x - Math.round(gap * .67f),
                        x - Math.round(gap * .32f), y + Math.round(gap * .5f), leftY - 3, gap)
                && openingLedgerDownstem(labels, gray, width, nextHead - Math.round(gap * .27f),
                        nextHead + Math.round(gap * .27f), rightY - Math.round(gap * 2), rightY - 3, gap);
    }

    private static boolean openingLedgerWings(byte[] gray, int width, int x, float hint, float gap) {
        int flank = Math.max(3, Math.round(gap * .27f));
        int inner = Math.round(gap * .40f), outer = Math.round(gap * .74f);
        int beyond = Math.round(gap * 1.24f);
        int middle = Math.round(hint);
        for (int y = middle - 2; y <= middle + 2; y++) {
            int at = y * width + x, left = 0, right = 0;
            for (int dx = inner; dx <= outer; dx++) {
                if (horizontalInkContrast(gray, width, at - dx, flank) >= 20) left++;
                if (horizontalInkContrast(gray, width, at + dx, flank) >= 20) right++;
            }
            if (left >= 2 && right >= 2
                    && horizontalInkContrast(gray, width, at - beyond, flank) < 20
                    && horizontalInkContrast(gray, width, at + beyond, flank) < 20) return true;
        }
        return false;
    }

    private static int horizontalInkContrast(byte[] gray, int width, int at, int flank) {
        return Math.min(gray[at - flank * width] & 255, gray[at + flank * width] & 255) - (gray[at] & 255);
    }

    private static int openingBeamBottom(byte[] labels, byte[] gray, int width, int x, float bottom, float gap) {
        int first = Math.round(bottom - gap * .5f), last = Math.round(bottom + gap * .65f);
        int run = 0, best = 0, end = -1;
        for (int y = first; y <= last; y++) {
            int at = y * width + x;
            if (labels[at] == SYMBOL && (gray[at] & 255) < 165) {
                if (++run > best) { best = run; end = y; }
            } else run = 0;
        }
        return best >= gap * .28f ? end : -1;
    }

    private static boolean openingLedgerDownstem(byte[] labels, byte[] gray, int width, int left,
            int right, int first, int last, float gap) {
        int flank = Math.max(3, Math.round(gap * .27f)), span = last - first + 1;
        if (span < gap) return false;
        for (int x = left; x <= right; x++) {
            int supported = 0, semantic = 0;
            for (int y = first; y <= last; y++) {
                int at = y * width + x;
                int tone = Math.min(gray[at - 1] & 255, Math.min(gray[at] & 255, gray[at + 1] & 255));
                if (tone < 175 && Math.min(gray[at - flank] & 255, gray[at + flank] & 255) >= tone + 20)
                    supported++;
                if (labels[at - 1] == STEM_OR_REST || labels[at] == STEM_OR_REST
                        || labels[at + 1] == STEM_OR_REST) semantic++;
            }
            if (supported >= span * .74f && semantic >= span * .72f) return true;
        }
        return false;
    }

    private static int firstHeaderHead(
            byte[] labels,
            int width,
            int height,
            int left,
            int right,
            int top,
            int bottom,
            float gap) {
        for (int x = Math.max(0, left); x <= Math.min(width - 1, right); x++) {
            int pixels = 0;
            for (int y = Math.max(0, top); y <= Math.min(height - 1, bottom); y++)
                if (labels[y * width + x] == NOTEHEAD) pixels++;
            if (pixels >= Math.max(2, Math.round(gap * .20f))
                    && countLabel(
                                    labels,
                                    width,
                                    height,
                                    NOTEHEAD,
                                    x,
                                    Math.round(x + gap * 1.4f),
                                    top,
                                    bottom)
                            >= Math.max(5, Math.round(gap * gap * .16f))) {
                // The bottom curl of a treble clef can be labelled as a head.
                // A tall clef body at the same x keeps it inside the header.
                int first = -1, last = -1, clefPixels = 0;
                for (int y = Math.max(0, top); y <= Math.min(height - 1, bottom); y++)
                    for (int xx = Math.max(0, Math.round(x - gap * .7f));
                            xx <= Math.min(width - 1, Math.round(x + gap * 1.7f));
                            xx++)
                        if (labels[y * width + xx] == CLEF_OR_KEY) {
                            if (first < 0) first = y;
                            last = y;
                            clefPixels++;
                        }
                if (last - first > gap * 4f && clefPixels > gap * gap * 1.6f) continue;
                return x;
            }
        }
        return -1;
    }

    private record StaffRun(
            int top,
            int bottom,
            float gap,
            int left,
            int right,
            List<Integer> boundaries,
            float slope,
            StaffPitchTrack track) {
        StaffRun(
                int top,
                int bottom,
                float gap,
                int left,
                int right,
                List<Integer> boundaries,
                float slope) {
            this(top, bottom, gap, left, right, boundaries, slope, null);
        }
    }

    private static final class SystemRun {
        final int top;
        int bottom;
        float gap;
        List<Integer> boundaries;
        final float slope;
        final StaffRun firstStaff;
        // Connector evidence belongs to the adjacent staff, not the system's average scale.
        StaffRun lastStaff;
        final List<StaffRun> members = new ArrayList<>();

        SystemRun(StaffRun staff) {
            this.firstStaff = staff;
            this.members.add(staff);
            this.top = staff.top;
            this.bottom = staff.bottom;
            this.gap = staff.gap;
            this.boundaries = staff.boundaries;
            this.slope = staff.slope;
            this.lastStaff = staff;
        }
    }

    /** A stronger local row fit must not silently amputate a prior head-bearing endpoint.
     * This preserves a measured staff extent; ordinary header/bar/note producers still run. */
    private static boolean exteriorStaffHead(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            StaffRun prior,
            StaffRun chosen,
            int side) {
        int
                first =
                        side == 0
                                ? prior.left
                                : Math.max(prior.left, Math.round(chosen.right - chosen.gap * 2)),
                last =
                        side == 0
                                ? Math.min(prior.right, Math.round(chosen.left + chosen.gap * 2))
                                : prior.right;
        if (first < 0 || last >= width || first > last || chosen.track == null) return false;
        int top = Math.max(0, Math.round(chosen.top - chosen.gap)),
                bottom = Math.min(height - 1, Math.round(chosen.bottom + chosen.gap));
        int rw = last - first + 1, rh = bottom - top + 1;
        if (rw < 1 || rh < 1 || (long) rw * rh > labels.length) return false;
        var seen = new boolean[rw * rh];
        var queue = new int[rw * rh];
        for (int seed = 0; seed < seen.length; seed++) {
            if (seen[seed] || labels[(top + seed / rw) * width + first + seed % rw] != NOTEHEAD)
                continue;
            int read = 0, size = 1, minX = rw, maxX = 0, minY = rh, maxY = 0;
            long sx = 0, sy = 0;
            int dark = 0;
            seen[seed] = true;
            queue[0] = seed;
            while (read < size) {
                int at = queue[read++], x = at % rw, y = at / rw;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                sx += x;
                sy += y;
                if ((gray[(top + y) * width + first + x] & 255) <= RAW_BARLINE_DARK) dark++;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, ny = y + dy;
                        if (nx < 0 || nx >= rw || ny < 0 || ny >= rh) continue;
                        int next = ny * rw + nx;
                        if (!seen[next] && labels[(top + ny) * width + first + nx] == NOTEHEAD) {
                            seen[next] = true;
                            queue[size++] = next;
                        }
                    }
            }
            float cx = first + sx / (float) size, cy = top + sy / (float) size;
            float[] local = chosen.track.at(Math.round(cx));
            if (local == null
                    || local.length != 2
                    || !Float.isFinite(local[0] + local[1])
                    || local[1] < 6) continue;
            float gap = local[1];
            int bw = maxX - minX + 1, bh = maxY - minY + 1;
            if (size < gap * gap * .14f
                    || bw < gap * .35f
                    || bw > gap * 2.5f
                    || bh < gap * .25f
                    || bh > gap * 1.6f
                    || dark < size * .60f
                    || cy < local[0] - 4 * gap
                    || cy > local[0]) continue;
            int x0 = first + minX, x1 = first + maxX, y0 = top + minY, y1 = top + maxY;
            int inset = Math.max(2, Math.round(gap * .55f));
            if (minX == 0
                    || maxX == rw - 1
                    || (side == 0 ? x0 >= chosen.left + inset : x1 <= chosen.right - inset))
                continue;
            // A key/clef body cannot become endpoint authority merely through a head-label patch.
            if (countLabel(
                            labels,
                            width,
                            height,
                            CLEF_OR_KEY,
                            Math.round(x0 - gap * .5f),
                            Math.round(x1 + gap * .5f),
                            Math.round(y0 - gap),
                            Math.round(y1 + gap))
                    > 0) continue;
            int length = Math.max(2, Math.round(gap * 2.5f));
            boolean stem = false;
            for (int axis = Math.max(0, x0 - 2);
                    axis <= Math.min(width - 1, x1 + 2) && !stem;
                    axis++) {
                boolean attached = false;
                for (int y = y0; y <= y1 && !attached; y++)
                    for (int x = Math.max(x0, axis - 1); x <= Math.min(x1, axis + 1); x++)
                        attached |= labels[y * width + x] == NOTEHEAD;
                if (!attached) continue;
                for (int sign = -1; sign <= 1; sign += 2) {
                    int supported = 0, semantic = 0;
                    for (int d = 0; d < length; d++) {
                        int y = Math.round(cy) + sign * d;
                        if (y < 0 || y >= height) break;
                        boolean ink = false, shaft = false;
                        for (int dx = -1; dx <= 1; dx++) {
                            int x = axis + dx;
                            if (x < 0 || x >= width) continue;
                            ink |= (gray[y * width + x] & 255) <= RAW_BARLINE_DARK;
                            shaft |= labels[y * width + x] == STEM_OR_REST;
                        }
                        if (ink) supported++;
                        if (shaft) semantic++;
                    }
                    if (supported >= length * .90f && semantic >= gap) {
                        stem = true;
                        break;
                    }
                }
            }
            if (stem) return true;
        }
        return false;
    }
}
