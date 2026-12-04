// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.WrappedEighthTriplets.ExcludedInk;
import io.github.luckolite.interpreter.WrappedEighthTriplets.Ribbon;
import java.util.ArrayList;
import java.util.List;

/** Raster evidence for wrapped triplet rails and their confounding ink. */
final class WrappedTripletRailInk {
    private WrappedTripletRailInk() {}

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
}
