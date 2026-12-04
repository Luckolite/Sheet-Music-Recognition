// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.WrappedEighthTriplets.ExcludedInk;
import io.github.luckolite.interpreter.WrappedEighthTriplets.Ribbon;
import io.github.luckolite.interpreter.WrappedEighthTriplets.RuleBand;
import java.util.ArrayList;
import java.util.List;

/** Raster evidence for wrapped triplet rails and their confounding ink. */
abstract class WrappedTripletRailInk {
    WrappedTripletRailInk() {}

    static Ribbon bestRibbon(byte[] gray, int width, int height,
            PrintedBeamShafts.Shaft a, PrintedBeamShafts.Shaft b, float gap) {
        return bestRibbon(gray, width, height, a, b, gap, null);
    }

    static Ribbon bestRibbon(byte[] gray, int width, int height,
            PrintedBeamShafts.Shaft a, PrintedBeamShafts.Shaft b, float gap, ExcludedInk excluded) {
        var best = new Ribbon(0, a.endY(), b.endY());
        int direction = a.direction();
        for (int dy = -Math.round(gap * .28f); dy <= Math.round(gap * .28f); dy++) {
            for (int slope = -1; slope <= 1; slope++) {
                int centre = -direction * Math.round(gap * .14f);
                int leftY = a.endY() + centre + dy;
                int rightY = b.endY() + centre + dy + Math.round(slope * gap * .24f);
                float cover = coverage(gray, width, height, a, b, gap, leftY, rightY, .31f, excluded);
                int distance = Math.abs(leftY-a.endY()-centre) + Math.abs(rightY-b.endY()-centre);
                int prior = Math.abs(best.leftY()-a.endY()-centre)
                        + Math.abs(best.rightY()-b.endY()-centre);
                if (cover > best.coverage() || cover == best.coverage() && distance < prior)
                    best = new Ribbon(cover, leftY, rightY);
            }
        }
        return best;
    }

    static float coverage(byte[] gray, int width, int height,
            PrintedBeamShafts.Shaft a, PrintedBeamShafts.Shaft b, float gap,
            int leftY, int rightY, float band) {
        return coverage(gray, width, height, a, b, gap, leftY, rightY, band, null);
    }

    static float coverage(byte[] gray, int width, int height,
            PrintedBeamShafts.Shaft a, PrintedBeamShafts.Shaft b, float gap,
            int leftY, int rightY, float band, ExcludedInk excluded) {
        int x0 = (a.left() + a.right()) / 2, x1 = (b.left() + b.right()) / 2;
        int padding = Math.round(gap * .45f);
        if (x0 < 0 || x1 >= width || x1 - x0 <= padding * 2) return 0;
        int hits = 0, columns = 0, radius = Math.round(gap * band);
        int thickness = Math.round(gap * .27f);
        for (int x = x0 + padding; x <= x1 - padding; x++) {
            float progress = (x - x0) / (float) (x1 - x0);
            int middle = Math.round(leftY * (1 - progress) + rightY * progress);
            if (middle - radius < 0 || middle + radius >= height) return 0;
            int run = 0;
            for (int y = middle - radius; y <= middle + radius; y++) {
                if ((gray[y * width + x] & 255) < 155
                        && (excluded == null || !excluded.contains(x, y))) {
                    if (++run >= thickness) {
                        hits++;
                        break;
                    }
                } else run = 0;
            }
            columns++;
        }
        return hits / (float) columns;
    }

    /** Discard an apparent link only when every intervening column proves five thin staff rules. */
    static boolean separatedOctaveQuartets(byte[] ink, int width, int height,
            PrintedBeamShafts.Shaft left, PrintedBeamShafts.Shaft right, float gap, float staffBottom) {
        if (WrappedTripletRailInk.bestRibbon(ink, width, height, left, right, gap).coverage() < .90f) return true;
        int padding = Math.round(gap * .45f);
        int from = (left.left() + left.right()) / 2 + padding;
        int to = (right.left() + right.right()) / 2 - padding;
        if (from < 0 || to >= width || to - from < gap) return false;
        var rules = new PrintedBeamRuleWitness.Witness[to - from + 1];
        for (int x = from; x <= to; x++) {
            var witness = PrintedBeamRuleWitness.at(ink, width, height, x, staffBottom, gap);
            if (witness == null) return false;
            int min = Integer.MAX_VALUE, max = 0;
            for (var band : witness.rules()) {
                int thickness = band.bottom() - band.top() + 1;
                min = Math.min(min, thickness);
                max = Math.max(max, thickness);
            }
            if (max - min > 1) return false;
            rules[x - from] = witness;
        }
        return WrappedTripletRailInk.bestRibbon(ink, width, height, left, right, gap,
                (x, y) -> rules[x - from].contains(y)).coverage() <= .46f;
    }

    static boolean matchesExactlyTwoBeamRails(
            byte[] gray, int width, int height, PrintedBeamShafts.Shaft a,
            PrintedBeamShafts.Shaft b, float gap, StaffPitchTrack staff) {
        var outer = WrappedTripletRailInk.bestRibbon(gray, width, height, a, b, gap);
        if (outer.coverage() < .9f) return false;
        int side = -a.direction(), inner = 0;
        float best = .87f;
        for (float separation : new float[]{.69f, .84f, .99f, 1.14f}) {
            int offset = side * Math.round(gap * separation);
            float confidence = WrappedTripletRailInk.coverage(gray, width, height, a, b, gap,
                    outer.leftY() + offset, outer.rightY() + offset, .19f);
            if (confidence > best) {
                best = confidence;
                inner = offset;
            }
        }
        if (inner == 0) return false;
        int first = (a.left() + a.right()) / 2, last = (b.left() + b.right()) / 2;
        for (int offset = Math.round(gap * .68f); offset <= Math.round(gap * 1.35f); offset++) {
            int shift = inner + side * offset;
            int[] rules = new int[last - first + 1];
            for (int x = first; x <= last; x++) {
                var frame = staff.at(x);
                int expected = outer.leftY() + shift
                        + Math.round((outer.rightY() - outer.leftY()) * (x - first) / (float) (last - first));
                int closest = Math.round((frame[0] - expected) / frame[1]);
                rules[x - first] = closest >= 0 && closest <= 4
                        ? Math.round(frame[0] - closest * frame[1]) : -width;
            }
            if (WrappedTripletRailInk.coverage(gray, width, height, a, b, gap, outer.leftY() + shift, outer.rightY() + shift,
                    .19f, new RuleBand(first, rules, Math.round(gap * .15f))) >= .65f) return false;
        }
        return true;
    }

    static boolean trackedRailCount(byte[] gray, int width, int height,
            StaffPitchTrack track, PrintedBeamShafts.Shaft a, PrintedBeamShafts.Shaft b,
            float gap, int expected) {
        int left = (a.left() + a.right()) / 2, right = (b.left() + b.right()) / 2;
        int margin = Math.round(gap * .50f), radius = Math.round(gap * .34f);
        int count = right - left + 1 - 2 * margin, minimum = (int) Math.ceil(gap * .37f);
        if (count < gap * .65f) return false;
        int matching = 0;
        for (int x = left + margin; x <= right - margin; x++) {
            var staff = track.at(x);
            float end = a.endY() + (b.endY() - a.endY()) * (x - left) / (float) (right - left);
            int outer = Math.round(end - gap * .16f), inner = Math.round(end - gap * 1.04f);
            // The shaft ends must run along the same staff rule throughout each bridge or cut.
            if (Math.abs(outer - (staff[0] - 2 * staff[1])) > gap * .36f
                    || inner - radius < 0 || outer + radius >= height) continue;
            int outside = WrappedTripletRailInk.thickStaffBeamEnd(gray, width, x, outer, radius, minimum);
            int inside = WrappedTripletRailInk.thickStaffBeamEnd(gray, width, x, inner, radius, minimum);
            if (expected == 0 ? outside == -1 && inside == -1
                    : outside != -1 && (expected == 1 ? inside == -1 : inside != -1
                            && inside + 2 < outside
                            && WrappedTripletRailInk.paperBetween(gray, width, x, inside, outside, minimum))) matching++;
        }
        return matching >= count * .86f;
    }

    static boolean taperingLedgerTip(
            byte[] gray,
            int width,
            float headX,
            WrappedTripletDotInk.Center core,
            float gap,
            float maxTip) {
        int prior = Integer.MAX_VALUE;
        int thinFrom = Math.round(headX + gap * .74f);
        int right = core.x() + Math.round(gap * .28f);
        int radius = Math.round(gap * .37f);
        int thicknessAtCore = 0, occupied = 0;
        for (int x = thinFrom; x <= right; x++) {
            int thickness = 0;
            for (int y = core.y() - radius; y <= core.y() + radius; y++)
                if ((gray[y * width + x] & 255) < 155) thickness++;
            if (prior != Integer.MAX_VALUE && thickness > prior + 1) return false;
            if (x <= core.x() && thickness == 0) return false;
            if (x == core.x()) thicknessAtCore = thickness;
            if (x > core.x() && thickness > 0) occupied++;
            prior = thickness;
        }
        return thicknessAtCore <= gap * maxTip && occupied >= 2;
    }

    static int thickStaffBeamEnd(byte[] gray, int width, int x, int center,
            int radius, int minimum) {
        int run = 0, last = -1;
        for (int y = center - radius; y <= center + radius; y++) {
            if ((gray[y * width + x] & 255) >= 155) run = 0;
            else if (++run >= minimum) last = y;
        }
        return last;
    }

    static boolean paperBetween(byte[] gray, int width, int x, int inside, int outside,
            int minimum) {
        int run = 0;
        for (int y = inside + 1; y <= outside - minimum; y++) {
            if ((gray[y * width + x] & 255) < 155) run = 0;
            else if (++run == 2) return true;
        }
        return false;
    }

    static int ruleThickness(byte[] gray, int width, int height, int x, int y, int band) {
        if (x < 0 || x >= width || y - band < 0 || y + band >= height) return 0;
        int count = 0;
        for (int row = y - band; row <= y + band; row++)
            if ((gray[row * width + x] & 255) < 155) count++;
        return count;
    }

    static boolean clearUnnumberedFingeringTriplets(
            byte[] gray, int width, int height, List<MeasureRegion> bars, int measure,
            List<ScoreNoteEvent> notes, List<Integer> owners, float gap, StaffPitchTrack track,
            float[] xs, float[] ys, List<PrintedBeamShafts.Shaft> shafts) {
        var rows = UnnumberedTripletInk.sourceRows(bars.get(measure), bars, height);
        for (int i = 0; i < xs.length; i += 3) {
            var accidentals = new ArrayList<UnnumberedTripletInk.AccidentalHead>(3);
            float top = Float.POSITIVE_INFINITY, bottom = 0;
            int tipTop = height, tipBottom = 0;
            for (int j = i; j < i + 3; j++) {
                int accidental = notes.get(owners.get(j)).writtenAccidental();
                if (accidental != ScoreNoteEvent.ACCIDENTAL_FROM_KEY)
                    accidentals.add(new UnnumberedTripletInk.AccidentalHead(xs[j], ys[j], accidental));
                top = Math.min(top, ys[j]);
                bottom = Math.max(bottom, ys[j]);
                tipTop = Math.min(tipTop, shafts.get(j).endY());
                tipBottom = Math.max(tipBottom, shafts.get(j).endY());
            }
            float upper = Math.min(top, tipTop), lower = Math.max(bottom, tipBottom);
            if (UnnumberedTripletInk.centeredThree(gray, width, height, xs[i + 1], upper - gap * 3.4f,
                            upper - gap * .40f, gap, rows, track)
                    || UnnumberedTripletInk.centeredThree(gray, width, height, xs[i + 1], lower + gap * .35f,
                            lower + gap * 3.65f, gap, rows, track)
                    || !UnnumberedTripletInk.clearFingeringBands(gray, width, height, gap,
                            xs[i], xs[i + 2], top, bottom, tipTop, tipBottom, rows, track, null, accidentals))
                return false;
        }
        return true;
    }

    static boolean thinStaffRuleBetweenRails(
            byte[] gray, int width, int height, MeasureRegion bar,
            PrintedBeamShafts.Shaft left, PrintedBeamShafts.Shaft right, float gap, Ribbon ribbon) {
        if (ribbon.coverage() <= .46f) return false;
        var track = WrappedMeasureBoundaries.closedTripletStaff(gray, width, height, bar);
        if (track == null) return false;
        int from = (left.left() + left.right()) / 2;
        int to = (right.left() + right.right()) / 2;
        int inset = Math.round(gap * .45f);
        int first = from + inset, last = to - inset;
        if (last - first < gap * .70f || !track.verifiedAt(from) || !track.verifiedAt(to)) return false;
        var mid = track.at((from + to) * .5f);
        int rule = Math.round((mid[0] - (ribbon.leftY() + ribbon.rightY()) * .5f) / mid[1]);
        if (rule < 0 || rule >= 5) return false;
        if (ribbon.coverage() < .75f && !alignedStaffRuleGap(track, left, right, gap, ribbon, rule))
            return false;
        var a = track.at(from);
        var b = track.at(to);
        // A diagonal endpoint search can follow the same horizontal staff rule only within
        // its wide sampling band. The subsequent thickness and masked-coverage tests still
        // require that the independently tracked rule accounts for the full apparent seam.
        if (Math.abs(a[0] - rule * a[1] - ribbon.leftY()) > gap * .65f
                || Math.abs(b[0] - rule * b[1] - ribbon.rightY()) > gap * .65f)
            return false;

        int reference = rule < 4 ? rule + 1 : rule - 1;
        int band = Math.round(gap * .28f), thin = Math.round(gap * .25f);
        int darkColumns = 0;
        for (int x = first; x <= last; x++) {
            var at = track.at(x);
            int same = ruleThickness(gray, width, height, x, Math.round(at[0] - rule * at[1]), band);
            int near = ruleThickness(gray, width, height, x, Math.round(at[0] - reference * at[1]), band);
            if (same > 0 && same <= thin && near > 0 && Math.abs(same - near) <= 1) darkColumns++;
        }
        if (darkColumns < (last - first + 1) * .88f) return false;

        var bandInk = new RuleBand(first, java.util.stream.IntStream.rangeClosed(first, last)
                .map(col -> {
                    var ruleTrack = track.at(col);
                    return Math.round(ruleTrack[0] - rule * ruleTrack[1]);
                }).toArray(), band);
        return bestRibbon(gray, width, height, left, right, gap, bandInk).coverage() <= .46f;
    }

    private static boolean alignedStaffRuleGap(
            StaffPitchTrack track, PrintedBeamShafts.Shaft left, PrintedBeamShafts.Shaft right,
            float gap, Ribbon ribbon, int rule) {
        if (left.direction() != -1 || right.direction() != -1) return false;
        int from = (left.left() + left.right()) / 2, to = (right.left() + right.right()) / 2;
        if (to - from < gap * 2.5f || to - from > gap * 4) return false;
        var before = track.at(from);
        var after = track.at(to);
        float startRule = before[0] - rule * before[1], endRule = after[0] - rule * after[1];
        float start = ribbon.leftY() - startRule, end = ribbon.rightY() - endRule;
        float near = Math.min(Math.abs(start), Math.abs(end));
        float far = Math.max(Math.abs(start), Math.abs(end));
        if (near > gap * .12f || far < gap * .15f || far > gap * .36f
                || Math.max(start, end) > gap * .12f || Math.min(start, end) > -gap * .15f)
            return false;
        float firstTip = left.endY() - startRule, lastTip = right.endY() - endRule;
        return firstTip < -gap * .08f && lastTip < -gap * .08f
                && Math.min(firstTip, lastTip) <= -gap * .30f
                && Math.min(firstTip, lastTip) >= -gap * .55f
                && Math.max(firstTip, lastTip) >= -gap * .24f;
    }

    static boolean thinStaffRuleBetweenTripletShafts(byte[] gray, int width, int height,
            StaffPitchTrack track, PrintedBeamShafts.Shaft a, PrintedBeamShafts.Shaft b, float gap) {
        int first = (a.left() + a.right()) / 2 + Math.round(gap * .55f);
        int last = (b.left() + b.right()) / 2 - Math.round(gap * .43f);
        int collar = Math.round(gap * .45f), thickest = Math.round(gap * .255f);
        int streak = 0, minimum = Math.round(gap * .90f);
        for (int x = first; x <= last; x++) {
            var staff = track.at(x);
            int row = Math.round(staff[0] - 2 * staff[1]);
            if (row - collar < 0 || row + collar >= height) return false;
            // Require actual paper either side of the rule for an unbroken interval.
            int ink = 0;
            for (int y = row - collar; y <= row + collar; y++) {
                if ((gray[y * width + x] & 255) < 155) ink++;
            }
            if ((gray[row * width + x] & 255) < 155 && ink <= thickest) {
                if (++streak >= minimum) return true;
            } else streak = 0;
        }
        return false;
    }
}
