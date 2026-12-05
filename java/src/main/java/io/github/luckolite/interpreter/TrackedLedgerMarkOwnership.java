// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;

/** Required short ledger stripes in an independently verified physical staff frame. */
final class TrackedLedgerMarkOwnership {
    private TrackedLedgerMarkOwnership() {}

    static boolean proved(
            byte[] gray,
            int w,
            int h,
            float nx,
            float ny,
            float gap,
            int left,
            int top,
            int right,
            int bottom,
            StaffPitchTrack track) {
        if (gray == null
                || w <= 0
                || h <= 0
                || gray.length != (long) w * h
                || !Float.isFinite(nx + ny + gap)
                || gap < 8
                || gap > h * .2f
                || left < 0
                || top < 0
                || right >= w
                || bottom >= h
                || right < left
                || bottom < top
                || track == null
                || !track.verified()) return false;
        float[] f = track.at(nx);
        if (!Float.isFinite(f[0] + f[1]) || f[1] < 8 || Math.abs(f[1] - gap) > gap * .2f)
            return false;
        gap = f[1];
        float cx = (left + right) * .5f, cy = (top + bottom) * .5f;
        if (bottom - top + 1 > gap * .35f
                || right - left + 1 < gap * .6f
                || Math.abs(cx - nx) > gap * .65f) return false;
        float distance = (cy - ny) / gap;
        if (Math.abs(distance) < .7f
                || Math.abs(distance) > 3.2f
                || Math.abs(distance * 2 - Math.round(distance * 2)) > .25f) return false;
        float headPhase = 2 * (f[0] - ny) / gap;
        int headStep = Math.round(headPhase);
        if (Math.abs(headPhase - headStep) > .25f) return false;
        int lineStep = 2 * Math.round((f[0] - cy) / gap);
        if (Math.abs(cy - (f[0] - lineStep * gap * .5f)) > gap * .2f) return false;
        if (headStep > 8) {
            if (lineStep < 10 || lineStep > headStep) return false;
        } else if (headStep < 0) {
            if (lineStep > -2 || lineStep < headStep) return false;
        } else return false;
        int x = Math.round(nx), y = Math.round(cy), radius = Math.round(gap);
        if (x - radius < 0 || x + radius >= w || y - radius < 0 || y + radius >= h) return false;
        int[] tones = new int[(2 * radius + 1) * (2 * radius + 1)];
        int n = 0;
        for (int yy = y - radius; yy <= y + radius; yy++)
            for (int xx = x - radius; xx <= x + radius; xx++) tones[n++] = gray[yy * w + xx] & 255;
        Arrays.sort(tones);
        int paper = tones[(n - 1) * 75 / 100];
        if (paper < 96 || paper >= 185) return false;
        int towardStaff = lineStep > 8 ? -2 : 2;
        for (int step = lineStep; step > 8 || step < 0; step += towardStaff)
            if (!shortRule(gray, w, h, nx, gap, step, track)) return false;
        for (int extent = 4; extent <= 5; extent++) {
            boolean complete = true;
            for (int step = 0; step <= 8; step += 2)
                if (!longRule(gray, w, h, nx, gap, extent, step, track)) {
                    complete = false;
                    break;
                }
            if (complete) return true;
        }
        return false;
    }

    /** The first ledger and the note's own outer ledger can look like two different marks.
     * Retain a dash unless both planes register both stripes against a complete staff. */
    static boolean ownsInnerLedgerBelowStaff(byte[] prepared, byte[] original, int width, int height,
            float x, float y, float gap, int left, int top, int right, int bottom, StaffPitchTrack track) {
        if (prepared == null || original == null || original == prepared || original.length != prepared.length
                || prepared.length != (long) width * height || track == null || !track.verifiedAt(x)
                || !Float.isFinite(x + y + gap) || gap < 8 || gap > 64) return false;
        float[] frame = track.at(x);
        float depth = (y - frame[0]) / frame[1];
        float center = (top + bottom) * .5f;
        if (depth < 1.84f || depth > 2.92f || Math.abs(frame[1] - gap) > gap * .15f
                || Math.abs(center - frame[0] - frame[1]) > gap * .24f
                || right - left + 1 < gap * 1.30f || right - left + 1 > gap * 2f
                || bottom - top + 1 > gap * .46f || Math.abs((left + right) * .5f - x) > gap * .35f)
            return false;
        // The lower ledger can follow the directly observed head below the extrapolated staff grid.
        float offset = depth >= 2.35f && depth <= 2.82f
                        && y - center >= gap * 1.22f && y - center <= gap * 1.56f
                        && right - left + 1 >= gap * 1.48f
                ? y - frame[0] - frame[1] * 2f : 0;
        float innerOffset = center - frame[0] - frame[1];
        float innerX = (left + right) * .5f;
        return ownsInnerLedger(prepared, width, height, x, y, frame[1], track, offset, innerOffset)
                && ownsInnerLedger(original, width, height, x, y, frame[1], track, offset, innerOffset)
                || ownsLedgerAtHead(prepared, width, height, x, y, frame[1], track, innerX, center)
                        && ownsLedgerAtHead(original, width, height, x, y, frame[1], track, innerX, center);
    }

    // Crossing stems can interrupt the lowest rule. A wider ledger spacing or an
    // interrupted bottom rule requires corroboration from all four higher rules.
    private static boolean ownsLedgerAtHead(byte[] image, int width, int height, float x, float y,
            float gap, StaffPitchTrack track, float innerX, float innerCenter) {
        float[] frame = track.at(x);
        float separation = y - innerCenter;
        if (separation < gap * .96f || separation > gap * 1.30f
                || Math.abs(y - frame[0] - 2f * gap) > gap * .45f
                || !shortRule(image, width, height, innerX, gap, -2, track,
                        innerCenter - track.at(innerX)[0] - gap)
                || !noteLedgerWings(image, width, height, x, gap, -4, track, y - frame[0] - 2f * gap))
            return false;

        float bottomCoverage = localRuleCoverage(image, width, height, x, gap, track, 0);
        if (bottomCoverage < .50f || localRuleCoverage(image, width, height, x, gap, track, 2) < .56f)
            return false;
        if (separation <= gap * 1.24f && bottomCoverage >= .56f) return true;
        for (int step = 4; step <= 8; step += 2) {
            if (localRuleCoverage(image, width, height, x, gap, track, step) < .56f) return false;
        }
        return true;
    }

    private static float localRuleCoverage(byte[] image, int width, int height,
            float x, float gap, StaffPitchTrack track, int step) {
        int near = Math.round(gap * 1.25f), far = Math.round(gap * 3.25f);
        int hits = 0;
        for (int side : new int[] {-1, 1}) {
            for (int d = near; d <= far; d++) {
                int at = Math.round(x) + side * d;
                float[] frame = track.at(at);
                if (Float.isFinite(narrowAt(image, width, height, at,
                        frame[0] - step * frame[1] * .5f, frame[1]))) hits++;
            }
        }
        return hits / (2f * (far - near + 1));
    }

    private static boolean ownsInnerLedger(byte[] plane, int width, int height,
            float x, float y, float gap, StaffPitchTrack track, float offset, float innerOffset) {
        boolean onGrid = noteLedgerWings(plane, width, height, x, gap, -4, track, 0);
        boolean displaced = !onGrid && offset != 0
                && noteLedgerWings(plane, width, height, x, gap, -4, track, offset)
                && PrintedStemDirection.detect(plane, width, height, x, y, gap) == -1;
        if (!onGrid && !displaced) return false;
        if (!shortRule(plane, width, height, x, gap, -2, track, displaced ? innerOffset : 0))
            return false;
        int interrupted = 0;
        for (int rule = 0; rule <= 8; rule += 2)
            if (!longRule(plane, width, height, x, gap, 4, rule, track)
                    && (!displaced || rule < 4 || rule == 8 || ++interrupted > 1)) return false;
        return true;
    }

    private static boolean noteLedgerWings(byte[] image, int width, int height,
            float x, float gap, int step, StaffPitchTrack track, float verticalOffset) {
        int near = Math.round(gap * (verticalOffset == 0 ? .52f : .58f));
        int far = Math.round(gap * (verticalOffset == 0 ? .86f : .98f));
        float minimum = verticalOffset == 0 ? (far - near + 1) * .55f : gap * .12f;
        for (int side : new int[] {-1, 1}) {
            int hits = 0;
            for (int offset = near; offset <= far; offset++) {
                int at = Math.round(x) + side * offset;
                float[] frame = track.at(at);
                if (Float.isFinite(narrowAt(image, width, height, at,
                        frame[0] - step * frame[1] * .5f + verticalOffset, frame[1]))) hits++;
            }
            if (hits < minimum) return false;
        }
        return true;
    }

    static boolean shortRule(
            byte[] gray, int w, int h, float nx, float gap, int step, StaffPitchTrack track) {
        return shortRule(gray, w, h, nx, gap, step, track, 0);
    }

    private static boolean shortRule(byte[] gray, int w, int h, float nx, float gap, int step,
            StaffPitchTrack track, float verticalOffset) {
        int x = Math.round(nx), span = Math.round(gap * .75f), hits = 0;
        if (x - span < 1 || x + span >= w - 1) return false;
        for (int xx = x - span; xx <= x + span; xx++) {
            float[] f = track.at(xx);
            if (Float.isFinite(narrowAt(gray, w, h, xx, f[0] - step * f[1] * .5f + verticalOffset, f[1]))) hits++;
        }
        return hits >= (span * 2 + 1) * .8f;
    }

    private static boolean longRule(
            byte[] gray,
            int w,
            int h,
            float nx,
            float gap,
            int extent,
            int step,
            StaffPitchTrack track) {
        int x = Math.round(nx), near = Math.round(gap * 1.5f), far = Math.round(gap * extent);
        if (x - far < 1 || x + far >= w - 1) return false;
        float[] residuals = new float[(far - near + 1) * 2];
        int n = 0;
        for (int side : new int[] {-1, 1}) {
            int hits = 0;
            for (int d = near; d <= far; d++) {
                int xx = x + side * d;
                float[] f = track.at(xx);
                float seed = f[0] - step * f[1] * .5f;
                float row = narrowAt(gray, w, h, xx, seed, f[1]);
                if (Float.isFinite(row)) {
                    residuals[n++] = (row - seed) / f[1];
                    hits++;
                }
            }
            if (hits < (far - near + 1) * .55f) return false;
        }
        Arrays.sort(residuals, 0, n);
        float center = residuals[n / 2];
        int agreement = 0;
        for (int i = 0; i < n; i++) if (Math.abs(residuals[i] - center) <= .15f) agreement++;
        return agreement >= n * .8f;
    }

    private static float narrowAt(byte[] gray, int w, int h, int x, float seed, float gap) {
        int flank = Math.max(3, Math.round(gap * .45f)), reach = Math.max(2, Math.round(gap * .2f));
        int lo = Math.round(seed) - reach, hi = Math.round(seed) + reach;
        if (x < 0 || x >= w || lo - flank < 0 || hi + flank >= h) return Float.NaN;
        float best = Float.NaN, distance = Float.POSITIVE_INFINITY;
        for (int y = lo; y <= hi; y++) {
            int paper = Math.max(gray[(y - flank) * w + x] & 255, gray[(y + flank) * w + x] & 255),
                    limit = paper - 12;
            if (paper < 60 || (gray[y * w + x] & 255) >= limit) continue;
            int first = y, last = y;
            while (first > y - flank && (gray[(first - 1) * w + x] & 255) < limit) first--;
            while (last < y + flank && (gray[(last + 1) * w + x] & 255) < limit) last++;
            float center = (first + last) * .5f;
            if (first <= y - flank
                    || last >= y + flank
                    || last - first + 1 > Math.ceil(gap * .4f)
                    || Math.abs(center - seed) > gap * .2f) continue;
            if (Math.abs(center - seed) < distance) {
                best = center;
                distance = Math.abs(center - seed);
            }
        }
        return best;
    }
}
