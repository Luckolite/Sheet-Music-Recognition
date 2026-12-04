// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Raster witnesses for thin staff rails, ledger strokes, and their gaps. */
final class ArticulationStaffRules {
    private ArticulationStaffRules() {}

    static boolean hasAccentInk(byte[] gray, int first, int last) {
        for (int p = first; p <= last; p++) if ((gray[p] & 255) < 155) return true;
        return false;
    }

    static boolean shortRuleInk(
            byte[] gray, int width, int height, int x, int y, float gap) {
        int near = Math.max(3, Math.round(gap * .8f)), far = Math.round(gap * 2f);
        return NoteArticulationDetector.bilateralRuleInk(gray, width, height, x, y, near, far, 155, .85f);
    }

    /** A beam-covered rule needs continuous ink to a proved uncovered staff section. */
    static boolean occludedStaffRule(
            byte[] gray, int width, int height, int x, int y, float gap) {
        int row = y * width;
        if ((gray[row + x] & 255) >= 155) return false;
        for (int side = -1; side <= 1; side += 2) {
            int checked = 0, hits = 1;
            for (int spaces = 4; spaces <= 14; spaces++) {
                int distance = Math.round(gap * spaces);
                int proof = x + side * distance;
                if (proof < 0 || proof >= width) break;
                if (!edgeStaffRule(gray, width, height, proof, y, gap, 2)) continue;
                // Each farther proof includes all pixels checked for the previous proof.
                for (int pixel = row + x + side * (checked + 1);
                        checked < distance; checked++, pixel += side) {
                    if ((gray[pixel] & 255) < 155) hits++;
                }
                if (hits >= (distance + 1) * .95f) return true;
            }
        }
        return false;
    }

    static boolean longHorizontalBody(
            byte[] gray, int width, int height, int x, int y, float gap) {
        int row = y * width, reach = Math.max(3, Math.round(gap * 2));
        float minimum = gap * 1.5f;
        int ink = 1;
        int first = row + Math.max(0, x - reach);
        for (int pixel = row + x - 1; pixel >= first && (gray[pixel] & 255) < 155; pixel--) {
            if (++ink >= minimum) return true;
        }
        int last = row + x + Math.min(reach, width - 1 - x);
        for (int pixel = row + x + 1; pixel <= last && (gray[pixel] & 255) < 155; pixel++) {
            if (++ink >= minimum) return true;
        }
        return ink >= minimum;
    }

    static boolean compactDottedStroke(
            byte[] gray, int width, int height, int left, int right, int y, float gap) {
        int maximumHeight = Math.round(gap * .45f);
        for (int x = left; x <= right; x++) {
            int top = y, bottom = y;
            while (top > 0 && y - top < maximumHeight
                    && (gray[(top - 1) * width + x] & 255) < 145) top--;
            while (bottom + 1 < height && bottom - top < maximumHeight
                    && (gray[(bottom + 1) * width + x] & 255) < 145) bottom++;
            if (bottom - top + 1 > maximumHeight) return false;
        }
        return true;
    }

    /** An independently long, thin rule is not a shaft continuing past its beam. */
    static boolean thinIndependentRule(
            byte[] gray, int width, int height, int x, int y, float gap) {
        return thinIndependentRule(gray, width, height, x, y, gap, null, 0);
    }

    static boolean thinIndependentRule(
            byte[] gray, int width, int height, int x, int y, float gap,
            byte[][] thinSides, int firstCachedRow) {
        if (!horizontalRuleInk(gray, width, height, x, y, gap, 155, .95f))
            return edgeStaffRule(gray, width, height, x, y, gap, 1, thinSides, firstCachedRow);
        int limit = Math.max(2, (int) Math.ceil(gap * .25f));
        int row = y * width;
        for (int side = -1; side <= 1; side += 2) {
            int thin = 0;
            for (int sample = 0; sample < 5; sample++) {
                int xx = x + side * Math.round(gap * (2f + sample * .5f));
                if (xx < 0 || xx >= width || (gray[row + xx] & 255) >= 155) continue;
                if (thinRuleColumn(gray, width, height, row + xx, y, limit)) thin++;
                if (thin == 2) break;
            }
            // Two separated columns on each side establish thinness even when
            // a sloped beam or text stroke intersects other samples of the rule.
            if (thin < 2)
                return edgeStaffRule(gray, width, height, x, y, gap, 1, thinSides, firstCachedRow);
        }
        return true;
    }

    private static boolean edgeStaffRule(
            byte[] gray, int width, int height, int x, int y, float gap, int tolerance) {
        return edgeStaffRule(gray, width, height, x, y, gap, tolerance, null, 0);
    }

    /** At a staff end, one long thin side plus two parallel rules proves the line. */
    private static boolean edgeStaffRule(
            byte[] gray, int width, int height, int x, int y, float gap, int tolerance,
            byte[][] thinSides, int firstCachedRow) {
        for (int side = -1; side <= 1; side += 2) {
            byte[] cache = thinSides == null ? null : thinSides[(side + 1) / 2];
            if (!cachedThinRuleSide(gray, width, height, x, y, gap, side, cache, firstCachedRow))
                continue;
            int parallel = 0;
            for (int offset = -2; offset <= 2; offset++) {
                if (offset == 0) continue;
                boolean found = false;
                int parallelY = Math.round(y + offset * gap);
                for (int delta = -tolerance; delta <= tolerance && !found; delta++)
                    found = cachedThinRuleSide(gray, width, height, x, parallelY + delta,
                            gap, side, cache, firstCachedRow);
                if (found && ++parallel >= 2) return true;
                int offsetsLeft = offset < 0 ? 1 - offset : 2 - offset;
                if (parallel + offsetsLeft < 2) break;
            }
        }
        return false;
    }

    private static boolean cachedThinRuleSide(
            byte[] gray, int width, int height, int x, int y, float gap, int side,
            byte[] cache, int firstCachedRow) {
        int index = y - firstCachedRow;
        if (cache == null || index < 0 || index >= cache.length)
            return thinRuleSide(gray, width, height, x, y, gap, side);
        byte known = cache[index];
        if (known != 0) return known > 0;
        boolean thin = thinRuleSide(gray, width, height, x, y, gap, side);
        cache[index] = thin ? (byte) 1 : (byte) -1;
        return thin;
    }

    private static boolean thinRuleSide(
            byte[] gray, int width, int height, int x, int y, float gap, int side) {
        if (y < 0 || y >= height) return false;
        int near = Math.round(gap * 2f), far = Math.round(gap * 4f), ink = 0;
        int samples = far - near + 1;
        int farX = x + side * far;
        if (samples > 0 && (farX < 0 || farX >= width)) return false;
        float requiredInk = samples * .95f, requiredThin = samples * .6f;
        int row = y * width;
        int thin = 0, limit = Math.max(2, (int) Math.ceil(gap * .25f));
        for (int distance = near; distance <= far; distance++) {
            int xx = x + side * distance;
            if (xx < 0 || xx >= width) return false;
            if ((gray[row + xx] & 255) >= 155) {
                if (ink + (far - distance) < requiredInk) return false;
                continue;
            }
            ink++;
            if (thin < requiredThin && thinRuleColumn(gray, width, height, row + xx, y, limit))
                thin++;
            if (thin + (far - distance) < requiredThin) return false;
        }
        // Nearby heads may intersect a proved rule; most of the long side
        // must still be thin, and two parallel rules remain mandatory.
        return ink >= requiredInk && thin >= requiredThin;
    }

    /** The center pixel is ink. Stop once its contiguous column exceeds the limit. */
    static boolean thinRuleColumn(
            byte[] gray, int width, int height, int pixel, int y, int limit) {
        int remaining = limit - 1;
        for (int row = y - 1, above = pixel - width;
                row >= 0 && (gray[above] & 255) < 155; row--, above -= width) {
            if (--remaining < 0) return false;
        }
        for (int row = y + 1, below = pixel + width;
                row < height && (gray[below] & 255) < 155; row++, below += width) {
            if (--remaining < 0) return false;
        }
        return true;
    }

    /** A missed semantic staff stripe must not become a fermata roof over a dot. */
    static boolean horizontalStaffInk(
            byte[] gray, int width, int height, int x, int y, float gap) {
        return horizontalRuleInk(gray, width, height, x, y, gap, 155, .85f);
    }

    static boolean completeStaffRail(
            byte[] gray,
            int width,
            int height,
            int x,
            int y,
            float gap,
            int stemTop,
            int stemBottom) {
        int radius = Math.max(1, Math.round(gap * .15f));
        for (int dy = -radius; dy <= radius; dy++) {
            int row = y + dy;
            if (horizontalRuleInk(gray, width, height, x, row, gap, 225, .85f)
                    && contrastedHorizontalRule(gray, width, height, x, row, gap)
                    && shortLedgerStroke(
                            gray, width, height, x, row, gap, stemTop, stemBottom, gap))
                return true;
        }
        return false;
    }

    static boolean shortLedgerStroke(
            byte[] gray,
            int width,
            int height,
            float cx,
            float cy,
            float gap,
            int stemTop,
            int stemBottom,
            float halfSpan) {
        int left = Math.round(cx - halfSpan),
                right = Math.round(cx + halfSpan),
                y = Math.round(cy),
                off = Math.max(2, Math.round(gap * .25f));
        if (left < 0 || right >= width || y - off - 1 < 0 || y + off + 1 >= height) return false;
        int hits = 0, thin = 0, shaft = 0;
        for (int x = left; x <= right; x++) {
            boolean ink = false;
            for (int yy = y - 1; yy <= y + 1; yy++)
                if ((gray[yy * width + x] & 255) < 225) {
                    ink = true;
                    break;
                }
            if (!ink) continue;
            hits++;
            if ((gray[(y - off) * width + x] & 255) >= 225
                    && (gray[(y + off) * width + x] & 255) >= 225) thin++;
            else if (stemTop >= 0 && stemBottom < height) {
                int support = 0;
                for (int yy = stemTop; yy <= stemBottom; yy++)
                    if ((gray[yy * width + x] & 255) < 225) support++;
                if (support >= (stemBottom - stemTop + 1) * .85f) shaft++;
            }
        }
        return hits >= (right - left + 1) * .9f
                && shaft <= gap * .65f
                && thin >= (hits - shaft) * .8f;
    }

    /** Broad shaded paper is not a printed rule across the flanks of a thin dash. */
    static boolean contrastedHorizontalRule(
            byte[] gray, int width, int height, int x, int y, float gap) {
        int near = Math.max(3, Math.round(gap * 1.5f)),
                far = Math.round(gap * 4f),
                flank = Math.max(2, Math.round(gap * .3f));
        for (int direction : new int[] {-1, 1}) {
            int hits = 0, samples = 0;
            for (int d = near; d <= far; d++) {
                int xx = x + direction * d;
                if (xx < 0 || xx >= width) return false;
                samples++;
                boolean ink = false;
                for (int yy = Math.max(flank, y - 1);
                        yy <= Math.min(height - 1 - flank, y + 1);
                        yy++) {
                    int tone = gray[yy * width + xx] & 255;
                    int paper =
                            Math.max(
                                    gray[(yy - flank) * width + xx] & 255,
                                    gray[(yy + flank) * width + xx] & 255);
                    if (tone < 235 && paper >= tone + 12) {
                        ink = true;
                        break;
                    }
                }
                if (ink) hits++;
            }
            if (samples == 0 || hits < samples * .50f) return false;
        }
        return true;
    }

    static boolean horizontalRuleInk(
            byte[] gray,
            int width,
            int height,
            int x,
            int y,
            float gap,
            int threshold,
            float coverage) {
        int near = Math.max(3, Math.round(gap * 1.5f)), far = Math.round(gap * 4f);
        return NoteArticulationDetector.bilateralRuleInk(gray, width, height, x, y, near, far, threshold, coverage);
    }

    /** Complete raw rails, sampled in the already observed physical frame at each column. */
    /** Reject a shifted counter only after its four supporting rows are independently
     * accounted for by the complete, raw-confirmed registered owner staff. Unknown staffs
     * and extrapolated frames retain the original conservative counter. */
    static boolean registeredCounterBorrowsFourRails(
            byte[] gray,
            int width,
            int height,
            StaffPitchTrack track,
            float noteX,
            float cx,
            int bodyTop,
            int bodyBottom,
            float cy,
            float gap,
            int first) {
        if (track == null || !track.verified()) return false;
        int near = Math.max(3, Math.round(gap * 1.5f)), far = Math.round(gap * 4f);
        int x = Math.round(cx), ownerX = Math.round(noteX);
        if (x - far < 0
                || x + far >= width
                || ownerX - far < 0
                || ownerX + far >= width
                || !track.verifiedAt(x - far)
                || !track.verifiedAt(x + far)
                || !track.verifiedAt(ownerX - far)
                || !track.verifiedAt(ownerX + far)) return false;
        float[] frame = track.at(cx);
        // Reuse the existing tracked-ledger registration contract, without extrapolation.
        if (!Float.isFinite(frame[0] + frame[1])
                || frame[1] < 8
                || Math.abs(frame[1] - gap) > gap * .2f) return false;
        if (bodyBottom >= frame[0] - 4 * frame[1] && bodyTop <= frame[0]) return false;
        // A genuinely long independent candidate-row rail remains a conservative veto,
        // including an unregistered foreign staff which shares other physical rules.
        if (horizontalRuleInk(gray, width, height, x, Math.round(cy), gap, 235, .85f)
                && contrastedHorizontalRule(gray, width, height, x, Math.round(cy), gap))
            return false;
        if (!registeredFiveRawRules(gray, width, height, track, x, gap)
                || !registeredFiveRawRules(gray, width, height, track, ownerX, gap)) return false;
        int reach = Math.max(1, Math.round(gap * .15f)) + 1;
        boolean[] used = new boolean[5];
        for (int line = 0; line < 5; line++) {
            if (line == first) continue;
            int row = Math.round(cy + (line - first) * gap), member = -1;
            for (int k = 0; k < 5; k++) {
                int registered = Math.round(frame[0] - (4 - k) * frame[1]);
                // This is exactly completeStaffRail's search radius plus its ink band.
                if (Math.abs(registered - row) <= reach) {
                    if (member >= 0) return false;
                    member = k;
                }
            }
            if (member < 0 || used[member]) return false;
            used[member] = true;
            for (int direction : new int[] {-1, 1}) {
                int owned = 0, independent = 0, samples = 0;
                for (int d = near; d <= far; d++) {
                    int xx = x + direction * d;
                    float[] f = track.at(xx);
                    if (!Float.isFinite(f[0] + f[1])
                            || f[1] < 8
                            || Math.abs(f[1] - gap) > gap * .2f) return false;
                    int seed = Math.round(f[0] - (4 - member) * f[1]);
                    if (row - reach < 0 || row + reach >= height || seed < 0 || seed >= height)
                        return false;
                    samples++;
                    boolean accounted = false, foreign = false;
                    for (int yy = row - reach; yy <= row + reach; yy++)
                        if ((gray[yy * width + xx] & 255) < 235
                                && sameVerticalInk(gray, width, xx, yy, seed)) accounted = true;
                    // Account for independent foreground across the SAME complete search
                    // and ink domain as attributed support. An opposite-edge foreign rule
                    // retains the old veto; the existing .50 bilateral budget is unchanged.
                    for (int yy = row - reach; yy <= row + reach; yy++) {
                        if ((gray[yy * width + xx] & 255) >= 235) continue;
                        boolean registered = false;
                        for (int k = 0; k < 5; k++) {
                            int sy = Math.round(f[0] - (4 - k) * f[1]);
                            if (sy >= 0
                                    && sy < height
                                    && sameVerticalInk(gray, width, xx, yy, sy)) {
                                registered = true;
                                break;
                            }
                        }
                        if (!registered) foreign = true;
                    }
                    if (accounted) owned++;
                    if (foreign) independent++;
                }
                if (samples == 0 || owned < samples * .50f || independent >= samples * .50f)
                    return false;
            }
        }
        return true;
    }

    static boolean registeredFiveRawRules(
            byte[] gray, int width, int height, StaffPitchTrack track, int x, float gap) {
        return FiniteTenutoStaffCounter.registeredFiveRawRules(gray, width, height, track, x, gap);
    }

    /** Positive continuous raw membership; no paper is removed or recolored. */
    static boolean sameVerticalInk(byte[] gray, int width, int x, int first, int last) {
        for (int y = Math.min(first, last); y <= Math.max(first, last); y++)
            if ((gray[y * width + x] & 255) >= 235) return false;
        return true;
    }
}
