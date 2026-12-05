// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/** A curved, numbered single beam can enclose five repeated attacks at the end of a bar. */
final class TerminalQuintuplet {
    private TerminalQuintuplet() {}

    static ScorePageInterpretation apply(ScorePageInterpretation score, byte[] labels,
            byte[] ready, byte[] raw, int width, int height, int page) {
        if (raw == null || ready == null || labels == null || raw == ready
                || raw.length != (long) width * height || ready.length != raw.length
                || labels.length != raw.length) return score;
        var notes = score.notes();
        var lanes = new ArrayList<List<Integer>>(score.measures().size());
        for (var bar : score.measures()) lanes.add(new ArrayList<>());
        for (int i = 0; i < notes.size(); i++) {
            var n = notes.get(i);
            if (n.staffCount() == 2 && n.staffIndex() == 0 && n.kind() == ScoreNoteEvent.Kind.PITCHED
                    && (n.articulations() & NoteOrnament.GRACE) == 0) lanes.get(n.measureIndex()).add(i);
        }
        List<ScoreNoteEvent> result = null;
        var beams = score.beamSource();
        boolean noEarlierBeamOrigins = beams.noteOrigins().stream().allMatch(java.util.Optional::isEmpty)
                && beams.groups().isEmpty() && beams.detachedColumns().isEmpty();
        for (int m = 0; m < lanes.size(); m++) {
            var lane = lanes.get(m);
            if (lane.size() < 5) continue;
            lane.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            var members = lane.subList(lane.size() - 5, lane.size());
            var bar = score.measures().get(m);
            float gap = (bar.bottom() - bar.top()) * height / 20f;
            if (gap < 11 || gap > 28) continue;
            float[] xs = new float[5], ys = new float[5];
            var first = notes.get(members.get(0));
            boolean eligible = true;
            for (int i = 0; i < 5; i++) {
                var n = notes.get(members.get(i));
                xs[i] = (bar.left() + n.positionInMeasure() * (bar.right() - bar.left())) * width;
                ys[i] = n.pageY() * height;
                eligible &= n.staffStep() == first.staffStep() && n.tupletDivisor() == 1
                        && n.augmentationDots() == 0 && !n.crossStaffBeam() && !n.tiedFromPrevious()
                        && n.visualSize() == ScoreNoteEvent.VisualSize.FULL && n.beamCount() <= 2
                        && Math.abs(ys[i] - ys[0]) <= gap * .16f
                        && (i == 0 || xs[i] - xs[i - 1] >= gap * 1.08f && xs[i] - xs[i - 1] <= gap * 1.65f);
            }
            if (!eligible || !closed(labels, ready, raw, width, height, xs, ys, gap, bar.right() * width)) continue;
            if (beams.noteOrigins().size() == notes.size()) {
                if (page >= 0 && noEarlierBeamOrigins) {
                    // Dense-page beam capture can leave all origins empty. The
                    // proved closed rail supplies origins for its own attacks.
                    var origins = new ArrayList<>(beams.noteOrigins());
                    for (int member : members)
                        origins.set(member, java.util.Optional.of(new ScoreBeamSource.Anchor(page, member)));
                    beams = new ScoreBeamSource(beams.groups(), beams.detachedColumns(), origins);
                }
                beams = ClosedArpeggioTriplets.replaceGroups(beams, members, List.of(List.of(1, 1, 1, 1)), 0);
            }
            if (result == null) result = new ArrayList<>(notes);
            for (int member : members) result.set(member, notes.get(member).withBeamAndStem(1, 1, 0)
                    .withTupletRatio(5, 4));
        }
        return result == null ? score : score.withBeamSource(beams).withNotes(result,
                IntStream.range(0, notes.size()).boxed().toList()).withClockContextSource(score.clockContextSource());
    }

    static boolean closed(byte[] labels, byte[] prepared, byte[] original, int width, int height,
            float[] xs, float[] ys, float gap, float stop) {
        int left = Math.round(xs[0] + gap * .42f), right = Math.round(xs[4] + gap * .42f);
        int center = (left + right + 1) / 2;
        int top = Math.round(ys[0] - gap * 6), bottom = Math.round(ys[0]);
        if (left < gap || right + gap >= width || top < 0 || bottom >= height
                || stop - right < gap * .18f || stop - right > gap * 1.20f) return false;
        int beamTop = -1, beamBottom = -1;
        for (int y = Math.round(ys[0] - gap * 3.2f); y <= ys[0] - gap * 2.18f; y++) {
            int ink = 0;
            for (int x = left + 4; x <= right - 4; x++) {
                int p = y * width + x;
                if ((prepared[p] & 255) < 160 && (original[p] & 255) < 175
                        && labels[p] == OmrMeasurePostProcessor.SYMBOL) ink++;
            }
            if (ink >= (right - left - 7) * .90f) {
                if (beamTop < 0) beamTop = y;
                beamBottom = y;
            } else if (beamTop >= 0) break;
        }
        if (beamTop < 0 || beamBottom - beamTop + 1 < gap * .34f
                || beamBottom - beamTop + 1 > gap * .86f) return false;
        int rail = (beamTop + beamBottom) / 2;
        if (!disconnected(prepared, width, left, right, rail, gap)
                || !disconnected(original, width, left, right, rail, gap)
                || !shafts(prepared, width, xs, ys, beamBottom, gap)
                || !shafts(original, width, xs, ys, beamBottom, gap)) return false;
        int rule = upperRule(prepared, original, width, center, rail, gap);
        return rule >= 0 && five(labels, prepared, original, width, center, rule, gap)
                && arc(labels, prepared, original, width, left, right, rule, gap);
    }

    private static boolean disconnected(byte[] ink, int w, int left, int right, int y, float gap) {
        int hits = 0;
        for (int dx = 3; dx <= Math.round(gap * .28f); dx++) {
            if ((ink[y * w + left - dx] & 255) < 174) hits++;
            if ((ink[y * w + right + dx] & 255) < 174) hits++;
        }
        return hits <= 1;
    }

    private static boolean shafts(byte[] ink, int w, float[] xs, float[] ys, int railBottom, float gap) {
        int strong = 0;
        for (int i = 0; i < 5; i++) {
            int at = railBottom + 1, end = Math.round(ys[i] - gap * .46f), best = 0;
            if (end <= at) return false;
            for (int x = Math.round(xs[i] + gap * .29f); x <= xs[i] + gap * .66f; x++) {
                int found = 0;
                for (int y = at; y <= end; y++) {
                    int p = y * w + x;
                    int contrast = Math.min(ink[p - 4] & 255, ink[p + 4] & 255) - (ink[p] & 255);
                    if (contrast >= 9) found++;
                }
                best = Math.max(best, found);
            }
            float ratio = best / (float) (end - at + 1);
            if (ratio < (i == 0 || i == 4 ? .58f : .18f)) return false;
            if (ratio >= .42f) strong++;
        }
        return strong >= 3;
    }

    private static int upperRule(byte[] prepared, byte[] original, int w, int center, int rail, float gap) {
        int result = -1, strongest = 0;
        int span = Math.round(gap * 1.30f), inset = Math.round(gap * .52f);
        for (int y = Math.round(rail - gap * 1.54f); y <= rail - gap * 1.0f; y++) {
            int strength = 0;
            for (int x = center - span; x <= center - inset; x++) {
                int p = y * w + x;
                if ((prepared[p] & 255) < 160 && (original[p] & 255) < 188) strength++;
            }
            if (strength >= (span - inset) * .82f && strength > strongest) {
                strongest = strength;
                result = y;
            }
        }
        return result;
    }

    private static boolean five(byte[] labels, byte[] prepared, byte[] original, int w,
            int x, int rule, float gap) {
        // A crossing staff rule interrupts the middle of the 5. Require the
        // separate upper cap, its right bowl and the returning lower foot.
        return symbolInk(labels, prepared, original, w, x, rule - gap * .34f, gap * .21f, gap * .12f) >= 8
                && symbolInk(labels, prepared, original, w, x + gap * .14f,
                        rule + gap * .24f, gap * .13f, gap * .22f) >= 15
                && symbolInk(labels, prepared, original, w, x - gap * .20f,
                        rule + gap * .39f, gap * .14f, gap * .14f) >= 7
                && symbolInk(labels, prepared, original, w, x - gap * .04f,
                        rule + gap * .51f, gap * .13f, gap * .11f) >= 5;
    }

    private static int symbolInk(byte[] labels, byte[] prepared, byte[] original, int w,
            float x, float y, float xRadius, float yRadius) {
        int count = 0;
        for (int row = Math.round(y - yRadius); row <= y + yRadius; row++)
            for (int col = Math.round(x - xRadius); col <= x + xRadius; col++) {
                int p = row * w + col;
                if (labels[p] == OmrMeasurePostProcessor.SYMBOL
                        && (prepared[p] & 255) < 174 && (original[p] & 255) < 212) count++;
            }
        return count;
    }

    private static boolean arc(byte[] labels, byte[] prepared, byte[] original, int w,
            int left, int right, int rule, float gap) {
        float center = (left + right) * .5f, half = (right - left) * .5f;
        for (float top : new float[] {1.08f, 1.19f, 1.30f, 1.41f}) {
            int hits = 0;
            for (int i = -8; i <= 8; i++) {
                float t = i / 8f;
                float y = rule - (top - .77f * t * t) * gap;
                if (symbolInk(labels, prepared, original, w, center + t * (half - gap * .27f),
                        y, gap * .13f, gap * .17f) >= 3) hits++;
            }
            if (hits >= 14) return true;
        }
        return false;
    }
}
