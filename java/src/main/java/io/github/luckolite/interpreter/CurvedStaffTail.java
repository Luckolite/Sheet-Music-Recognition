// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** Conservative continuation of an established staff into a curled scan edge. */
final class CurvedStaffTail {
    private CurvedStaffTail() {}

    static int closingBar(
            byte[] gray, int width, int height, int right, float bottom, float gap, float slope) {
        Track track = track(gray, width, height, right, bottom, gap, slope);
        return track == null ? right : track.end();
    }

    record Track(int end, List<float[]> points) {}

    static Track track(
            byte[] gray, int width, int height, int right, float bottom, float gap, float slope) {
        if (gray == null || gap < 6 || right < gap * 6 || right >= width - gap * 3) return null;
        int start = Math.max(3, Math.round(right - gap * 4));
        float reference = bottom + slope * (start - width * .5f),
                spacing = gap,
                best = -1,
                tracked = reference;
        // A mildly compressed seed must not force the continuation onto a beam.
        // Calibrate against all five contrasting rules, near the original phase.
        int initialStart = start;
        for (int sx = initialStart; sx <= initialStart + gap * 2; sx += 3)
            for (int gs = -4; gs <= 6; gs++) {
                float candidateGap = gap * (1 + gs * .025f);
                for (int y = Math.round(reference - gap * .45f); y <= reference + gap * .45f; y++) {
                    float score = rules(gray, width, height, sx, y, candidateGap, 0);
                    if (score < 5000) continue;
                    score -= Math.abs(y - reference) * 3 + Math.abs(candidateGap - gap) * 8;
                    if (score > best) {
                        best = score;
                        tracked = y;
                        spacing = candidateGap;
                        start = sx;
                    }
                }
            }
        if (best < 0) return null;
        int missing = 0, complete = 0, samples = 0, lastComplete = start;
        float initial = tracked;
        List<float[]> points = new ArrayList<>();
        points.add(new float[] {start, tracked, spacing});
        for (int x = start + 3; x < Math.min(width - 6, right + width / 4); x += 3) {
            // Stop at the FIRST complete isolated rule; never bridge a real bar
            // and silently fold another measure into the cropped ending.
            if (x >= right - Math.round(gap))
                for (int bx = x - 1; bx <= x + 1; bx++) {
                    boolean bar = false;
                    for (int dy = -3; dy <= 3 && !bar; dy++)
                        bar = closingRule(gray, width, height, bx, tracked + dy, spacing);
                    if (bar) {
                        boolean curved =
                                Math.abs(tracked - initial - slope * (bx - start)) > gap * .65f;
                        return bx > right + gap * 2
                                        && curved
                                        && complete >= 8
                                        && complete >= samples * .45f
                                ? new Track(bx, List.copyOf(points))
                                : null;
                    }
                }
            best = -1;
            float next = tracked;
            for (int y = Math.round(tracked) - 3; y <= Math.round(tracked) + 3; y++) {
                float score = rules(gray, width, height, x, y, spacing, 1);
                if (score < 4000) continue;
                score -= Math.abs(y - tracked) * 3;
                if (score > best) {
                    best = score;
                    next = y;
                }
            }
            samples++;
            if (best < 0) {
                if ((missing += 3) > gap) return null;
                continue;
            }
            missing = 0;
            tracked = next;
            points.add(new float[] {x, tracked, spacing});
            if (best >= 5000) {
                complete++;
                lastComplete = x;
            }
            if (x - lastComplete > gap * 3) return null;
        }
        return null;
    }

    /** Rejoin a clipped ending when the two lowest rails run into the final beam. */
    static int closingBarAfterBeamedTail(byte[] labels, byte[] gray, int width, int height,
            int right, float bottom, float gap) {
        if (labels == null || gray == null || labels.length != (long) width * height
                || gray.length != labels.length || gap < 8 || gap > 32 || !Float.isFinite(bottom)
                || right < gap * 6 || right >= width - gap * 5) return right;
        int close = closeBeamedTail(labels, gray, width, height, right, bottom, gap, false);
        if (close != right) return Math.max(right, close);
        // A curled margin can move even the closing stroke nearly two staff gaps down.
        return Math.max(right, closeBeamedTail(labels, gray, width, height, right, bottom, gap, true));
    }

    private static int closeBeamedTail(byte[] labels, byte[] gray, int width, int height,
            int right, float bottom, float gap, boolean extended) {
        int first = Math.round(right + gap * 2);
        int last = Math.min(width - Math.round(gap * 2), Math.round(right + gap * (extended ? 11 : 9)));
        int from = Math.max(0, Math.round(bottom - gap * 5.5f));
        int to = Math.min(height - 1, Math.round(bottom + gap * (extended ? 2.45f : 1.6f)));
        int found = right, strongest = 0;
        for (int x = first; x <= last; x++) {
            int semanticStem = 0;
            for (int y = from; y <= to; y++)
                if (labels[y * width + x] == OmrMeasurePostProcessor.STEM_OR_REST) semanticStem++;
            if (semanticStem < gap * 3.25f || !hasClosedShoulder(gray, width, height, right, x, bottom, gap, extended))
                continue;
            if (found != right && x - found > gap * .45f) return -1;
            if (semanticStem > strongest) {
                strongest = semanticStem;
                found = x;
            }
        }
        return found;
    }

    private static boolean hasClosedShoulder(byte[] gray, int w, int h, int start, int bar,
            float bottom, float gap, boolean extended) {
        int near = bar - Math.round(gap * .8f), far = bar - Math.round(gap * 2.05f);
        int outside = bar + Math.round(gap * .85f);
        int firstPhase = extended && bar <= Math.round(start + gap * 9)
                ? (int) Math.floor(bottom + gap * 1.55f) + 1
                : Math.round(bottom - gap * .42f);
        for (float scale : new float[] {.96f, 1, 1.04f, 1.08f}) {
            float spacing = gap * scale;
            for (int y = firstPhase; y <= bottom + gap * (extended ? 2.4f : 1.55f); y++) {
                if (!closingRule(gray, w, h, bar, y, spacing)
                        || shoulderRules(gray, w, h, outside, y, spacing, 0) > 1) continue;
                for (float slope : new float[] {0, .04f, -.04f, .08f, -.08f, .12f, -.12f}) {
                    if (shoulderRules(gray, w, h, near, y + slope * (near - bar), spacing, 0) != 5
                            || shoulderRules(gray, w, h, far, y + slope * (far - bar), spacing, 0) != 5)
                        continue;
                    int strong = 0, samples = 0;
                    for (int x = start; x < far; x += Math.max(3, Math.round(spacing * .35f))) {
                        if (shoulderRules(gray, w, h, x, y + slope * (x - bar), spacing, 2) >= 2) strong++;
                        samples++;
                    }
                    if (samples >= 4 && strong >= samples * .8f
                            && (!extended || clearBeamedSpan(gray, w, h, start, far, bar, y, spacing, slope)))
                        return true;
                }
            }
        }
        return false;
    }

    private static boolean clearBeamedSpan(byte[] gray, int width, int height,
            int start, int end, int bar, float bottom, float gap, float slope) {
        for (int x = start; x < end; x++)
            if (closingRule(gray, width, height, x, bottom + slope * (x - bar), gap))
                return false;
        return true;
    }

    private static int shoulderRules(byte[] gray, int w, int h, int x, float bottom, float gap, int firstLine) {
        int found = 0, flank = Math.max(2, Math.round(gap * .32f));
        for (int line = firstLine; line < 5; line++) {
            int row = Math.round(bottom - line * gap), best = 0;
            if (row - flank - 1 < 0 || row + flank + 1 >= h) continue;
            for (int dy = -1; dy <= 1; dy++) {
                int contrast = 0, y = row + dy;
                for (int dx = -2; dx <= 2; dx++) {
                    int pixel = y * w + x + dx, ink = gray[pixel] & 255;
                    if (ink <= 180)
                        contrast += Math.max(0, Math.min(
                                gray[pixel - flank * w] & 255, gray[pixel + flank * w] & 255) - ink);
                }
                best = Math.max(best, contrast);
            }
            if (best >= 60) found++;
        }
        return found;
    }

    private static float rules(
            byte[] gray, int w, int h, int x, float bottom, float gap, int allowedMisses) {
        int count = 0, total = 0, flank = Math.max(2, Math.round(gap * .32f));
        for (int line = 0; line < 5; line++) {
            int row = Math.round(bottom - line * gap), best = 0;
            if (row - flank - 1 < 0 || row + flank + 1 >= h) return 0;
            for (int dy = -1; dy <= 1; dy++) {
                int contrast = 0, y = row + dy;
                for (int dx = -2; dx <= 2; dx++) {
                    int ink = gray[y * w + x + dx] & 255;
                    if (ink <= 180)
                        contrast +=
                                Math.max(
                                        0,
                                        Math.min(
                                                        gray[(y - flank) * w + x + dx] & 255,
                                                        gray[(y + flank) * w + x + dx] & 255)
                                                - ink);
                }
                best = Math.max(best, contrast);
            }
            if (best >= 60) count++;
            else if (--allowedMisses < 0) return 0;
            total += Math.min(200, best);
        }
        return count * 1000 + total;
    }

    private static boolean closingRule(byte[] gray, int w, int h, int x, float bottom, float gap) {
        int top = Math.round(bottom - 4 * gap), last = Math.round(bottom), hit = 0, spaces = 0;
        int radius = Math.max(1, Math.round(gap * .20f)), flank = radius + 3;
        if (top - gap < 0 || last + gap >= h || x < flank || x + flank >= w) return false;
        int rows = last - top + 1;
        int remainingMisses = rows <= 4096 ? (rows + 9) / 10 : Integer.MAX_VALUE;
        for (int y = top, at = top * w + x; y <= last; y++, at += w) {
            float phase = (bottom - y) / gap;
            if (Math.abs(phase - Math.round(phase)) < .22f) continue;
            spaces++;
            if (contrastedRuleInk(gray, at, radius, flank)) hit++;
            else if (--remainingMisses < 0) return false;
        }
        if (spaces < 8 || hit < spaces * .9f) return false;
        int outside = 0, samples = 0;
        for (int d = Math.max(3, Math.round(gap * .35f)); d <= gap; d++) {
            samples += 2;
            if (contrastedRuleInk(gray, (top - d) * w + x, radius, flank)) outside++;
            if (contrastedRuleInk(gray, (last + d) * w + x, radius, flank)) outside++;
        }
        return outside <= samples * .15f;
    }

    private static boolean contrastedRuleInk(byte[] gray, int center, int radius, int flank) {
        int ink = 255;
        for (int at = center - radius, end = center + radius; at <= end; at++)
            ink = Math.min(ink, gray[at] & 255);
        return ink < 170 && (gray[center - flank] & 255) > ink + 16
                && (gray[center + flank] & 255) > ink + 16;
    }
}
