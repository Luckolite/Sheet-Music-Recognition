// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.ArtificialHarmonics.DiamondSizes;
import io.github.luckolite.interpreter.ArtificialHarmonics.ProbeSigns;

/** Raster evidence for a hollow harmonic touch diamond. */
final class HarmonicDiamondRaster {
    private HarmonicDiamondRaster() {}

    static boolean diamondEvidence(
            byte[] g, byte[] labels, int w, int h, float x, float y, float gap, boolean crowded) {
        if (gap < 8) return false;
        int horizontal = Math.round(gap * .4f), vertical = Math.round(gap * .25f);
        int total = 16;
        int allowedMisses = total - (int) Math.ceil(total * (crowded ? .9f : .94f));
        for (int dx = -horizontal; dx <= horizontal; dx++) {
            float cx = x + dx;
            for (int dy = -vertical; dy <= vertical; dy++) {
                float cy = y + dy;
                candidate:
                for (float size : DiamondSizes.VALUES) {
                    float r = gap * size;
                    int misses = 0, symbolHits = 0;
                    for (int side = 0; side < 4; side++)
                        for (int i = 1; i <= 4; i++) {
                            float t = i / 5f, px = (1 - t) * r, py = t * r;
                            if (side == 1) {
                                px = -px;
                            }
                            if (side == 2) {
                                px = -px;
                                py = -py;
                            }
                            if (side == 3) py = -py;
                            int xx = Math.round(cx + px), yy = Math.round(cy + py);
                            int support = diamondSideSupport(g, labels, w, h, xx, yy);
                            if (support == 0 && ++misses > allowedMisses) continue candidate;
                            if (support == 2) symbolHits++;
                        }
                    int hit = total - misses;
                    // Model support belongs to the four diamond sides, not neighboring staff/stem
                    // ink.
                    if (labels != null && symbolHits < Math.max(8, (hit + 1) / 2)) continue;
                    // Side samples alone also fit a tilted oval at small staff sizes.
                    // A touch diamond has four actual vertices, including its high and low tips.
                    int centerX = Math.round(cx), centerY = Math.round(cy);
                    for (int sign : ProbeSigns.VALUES) {
                        int vx = Math.round(cx + sign * r), vy = Math.round(cy + sign * r);
                        if (!(ArtificialHarmonics.dark(g, w, h, vx, centerY)
                                || ArtificialHarmonics.dark(g, w, h, vx, centerY - 1)
                                || ArtificialHarmonics.dark(g, w, h, vx, centerY + 1))) continue candidate;
                        if (!(ArtificialHarmonics.dark(g, w, h, centerX, vy)
                                || ArtificialHarmonics.dark(g, w, h, centerX - 1, vy)
                                || ArtificialHarmonics.dark(g, w, h, centerX + 1, vy))) continue candidate;
                    }
                    // An enclosed paper counter proves a thick hollow outline even when
                    // its small opening occupies less of a fixed center sample rectangle.
                    if (labels != null
                            && hit == total
                            && ArtificialHarmonics.enclosedCounter(g, w, h, cx, cy, r, r * .4f)
                            && diamondExterior(g, w, h, cx, cy, r, gap, y + 1.5f * gap))
                        return true;
                    int clear = 0, inside = 0;
                    int left = Math.round(cx - r * .25f), right = Math.round(cx + r * .25f);
                    int upper = Math.round(cy - r * .3f), lower = Math.round(cy + r * .3f);
                    int ruleLeft = Math.round(cx - r - 3), ruleRight = Math.round(cx + r + 3);
                    for (int yy = upper; yy <= lower; yy++) {
                        // Ignore a staff or ledger line crossing the hollow center.
                        if (ArtificialHarmonics.dark(g, w, h, ruleLeft, yy) && ArtificialHarmonics.dark(g, w, h, ruleRight, yy)) continue;
                        for (int xx = left; xx <= right; xx++) {
                            inside++;
                            if (!ArtificialHarmonics.dark(g, w, h, xx, yy)) clear++;
                        }
                    }
                    if (inside < 4 || (!crowded && clear < inside * .65)) continue;
                    int outside = 0;
                    for (int a : ProbeSigns.VALUES)
                        for (int b : ProbeSigns.VALUES)
                            if (!ArtificialHarmonics.dark(
                                    g,
                                    w,
                                    h,
                                    Math.round(cx + a * r * .75f),
                                    Math.round(cy + b * r * .75f))) outside++;
                    if (crowded) {
                        if ((hit == total && clear >= inside * .8)
                                || (hit >= total * .9f && clear >= inside * .6 && outside >= 3))
                            return true;
                    } else if (outside == 4) return true;
                }
            }
        }
        return false;
    }

    /** Returns no ink, raw ink, or raw ink with semantic support in the three-pixel probe. */
    private static int diamondSideSupport(
            byte[] gray, byte[] labels, int width, int height, int x, int y) {
        if (y < 0 || y >= height) return 0;
        int row = y * width;
        byte symbol = OmrMeasurePostProcessor.SYMBOL;
        if (x > 0 && x < width - 1) {
            int at = row + x;
            if ((gray[at] & 255) >= 165
                    && (gray[at - 1] & 255) >= 165
                    && (gray[at + 1] & 255) >= 165) return 0;
            return labels != null
                            && (labels[at] == symbol || labels[at - 1] == symbol || labels[at + 1] == symbol)
                    ? 2 : 1;
        }
        int from = Math.max(0, x - 1), to = Math.min(width - 1, x + 1);
        for (int column = from; column <= to; column++) {
            if ((gray[row + column] & 255) >= 165) continue;
            if (labels != null) {
                for (int labelColumn = from; labelColumn <= to; labelColumn++)
                    if (labels[row + labelColumn] == symbol) return 2;
            }
            return 1;
        }
        return 0;
    }

    /** Re-read a hollow diamond between two continuous staff rules. */
    static boolean ruleCrossedDiamond(
            byte[] gray, int width, int height, float x, float y, float gap) {
        float radius = gap * .68f;
        if (!ArtificialHarmonics.enclosedCounter(gray, width, height, x, y, radius, gap * .24f)
                || ArtificialHarmonics.enclosedCounter(gray, width, height, x, y + gap * .5f, radius, gap * .24f))
            return false;
        boolean above = false, below = false;
        int centerRow = Math.round(y), maxDistance = Math.round(gap * .65f);
        for (int d = Math.round(gap * .37f); d <= maxDistance && !(above && below); d++) {
            if (!above) above = horizontalRule(gray, width, height, centerRow - d, x, radius);
            if (!below) below = horizontalRule(gray, width, height, centerRow + d, x, radius);
        }
        if (!above || !below) return false;
        int minX = Math.round(x - gap * .26f), maxX = Math.round(x + gap * .26f);
        int minY = Math.round(y - gap * .19f), maxY = Math.round(y + gap * .19f);
        for (int cy = minY; cy <= maxY; cy++)
            for (int cx = minX; cx <= maxX; cx++) {
                if (!ArtificialHarmonics.enclosedCounter(gray, width, height, cx, cy, gap * .53f, gap * .14f)) continue;
                candidate:
                for (float size : DiamondSizes.VALUES) {
                    float r = gap * size;
                    int incompleteSides = 0;
                    for (int dx : ProbeSigns.VALUES)
                        for (int dy : ProbeSigns.VALUES) {
                            int darkSide = 0;
                            for (float fraction : new float[] {.25f, .5f, .75f}) {
                                int xx = Math.round(cx + dx * r * fraction);
                                int yy = Math.round(cy + dy * r * (1 - fraction));
                                // Rounded coordinates can fall just outside a sloped edge.
                                if (ArtificialHarmonics.dark(gray, width, height, xx, yy)
                                        || ArtificialHarmonics.dark(gray, width, height, xx - dx, yy)) darkSide++;
                            }
                            if (darkSide < 2 || darkSide == 2 && ++incompleteSides > 1)
                                continue candidate;
                        }
                    // Engraving against a rule or shaft can displace one corner sample.
                    // Keep the counter, exterior and shared-shaft proof for that case.
                    if (diamondExterior(gray, width, height, cx, cy, r, gap, y + 1.5f * gap))
                        return true;
                }
            }
        return false;
    }

    /** A paired hollow diamond can meet a ledger at its lower tip. */
    static boolean ledgerJoinedDiamond(
            byte[] gray, int width, int height, float x, float y, float stoppedY,
            float gap, int direction) {
        for (int cy = Math.round(y - gap * .15f); cy <= Math.round(y + gap * .15f); cy++)
            for (int cx = Math.round(x - gap * .3f); cx <= Math.round(x + gap * .3f); cx++) {
                if (ArtificialHarmonics.dark(gray, width, height, cx, cy)
                        || !ArtificialHarmonics.enclosedCounter(gray, width, height, cx, cy, gap * .53f, gap * .14f))
                    continue;
                for (float size : DiamondSizes.VALUES) {
                    float radius = gap * size;
                    boolean ledger = false;
                    int lastRow = Math.round(cy + radius * 1.2f);
                    for (int row = Math.round(cy + radius * .65f); row <= lastRow && !ledger; row++)
                        ledger = horizontalRule(gray, width, height, row, cx, radius * .85f);
                    if (!ledger) continue;
                    int shaftX = Math.round(cx + direction * radius * .9f);
                    int shaftY = Math.round(cy + radius * 1.15f);
                    if (shaftY >= stoppedY - gap * .35f
                            || !ArtificialHarmonics.dark(gray, width, height, shaftX, shaftY)) continue;
                    boolean outline = true;
                    for (int dx : ProbeSigns.VALUES)
                        for (int dy : ProbeSigns.VALUES) {
                            int outside = 0;
                            for (float fraction : new float[] {.25f, .5f, .75f}) {
                                float px = dx * radius * fraction;
                                float py = dy * radius * (1 - fraction);
                                outline &= ArtificialHarmonics.dark(gray, width, height,
                                        Math.round(cx + px), Math.round(cy + py));
                                if (!ArtificialHarmonics.dark(gray, width, height, Math.round(cx + px * 1.35f),
                                        Math.round(cy + py * 1.35f))) outside++;
                            }
                            if (dy < 0 && outside < 2 || dy > 0 && dx != direction && outside == 0)
                                outline = false;
                        }
                    if (outline) return true;
                }
            }
        return false;
    }

    static boolean diamondExterior(
            byte[] gray, int w, int h, float cx, float cy, float r, float gap, float stoppedY) {
        int unexplained = 0;
        boolean ownedQuadrant = false;
        for (int a : ProbeSigns.VALUES) {
            int firstX = Math.round(cx + a * r * (1 - .4f) * 1.25f);
            int secondX = Math.round(cx + a * r * (1 - .6f) * 1.25f);
            for (int b : ProbeSigns.VALUES) {
                boolean localPaper = false;
                int localOwned = 0;
                for (int probe = 0; probe < 2; probe++) {
                    float t = probe == 0 ? .4f : .6f;
                    int x = probe == 0 ? firstX : secondX;
                    int y = Math.round(cy + b * r * t * 1.25f);
                    if (!ArtificialHarmonics.dark(gray, w, h, x, y)) {
                        localPaper = true;
                        continue;
                    }
                    if (probe == 1 && !localPaper && (ownedQuadrant || localOwned == 0))
                        return false;

                    if (horizontalRule(gray, w, h, y, cx, r)
                            || outwardStemBeforeHead(gray, w, h, x, y, cx, cy, r, gap, stoppedY)) {
                        localOwned++;
                    } else if (++unexplained > 2) {
                        return false;
                    }
                }
                if (localPaper) continue;
                // At least three quadrants must show paper at a near probe.
                if (localOwned != 2
                        || ArtificialHarmonics.dark(gray, w, h, Math.round(cx + a * r * 1.1f),
                                Math.round(cy + b * r * 1.1f))) return false;
                ownedQuadrant = true;
            }
        }
        return true;
    }

    static boolean horizontalRule(byte[] gray, int w, int h, int y, float cx, float r) {
        int from = Math.round(cx - r * 1.5f);
        int to = Math.round(cx + r * 1.5f);
        if (!ArtificialHarmonics.dark(gray, w, h, from, y) || !ArtificialHarmonics.dark(gray, w, h, to, y)) return false;
        int span = to - from + 1;
        float requiredHits = span * .9f;
        int possibleHits = span;
        int row = y * w;
        for (int pixel = row + from + 1, end = row + to; pixel < end; pixel++) {
            if ((gray[pixel] & 255) >= 165 && --possibleHits < requiredHits) return false;
        }
        int limit = Math.max(1, Math.round(r * .5f));
        return thinRuleEndpoint(gray, w, h, from, y, limit)
                && thinRuleEndpoint(gray, w, h, to, y, limit);
    }

    private static boolean thinRuleEndpoint(byte[] gray, int w, int h, int x, int y, int limit) {
        int thickness = 1;
        for (int direction : ProbeSigns.VALUES)
            for (int d = 1; d <= limit; d++) {
                if (!ArtificialHarmonics.dark(gray, w, h, x, y + direction * d)) break;
                if (++thickness > limit) return false;
            }
        return true;
    }

    private static boolean outwardStemBeforeHead(
            byte[] gray,
            int w,
            int h,
            int x,
            int y,
            float cx,
            float cy,
            float r,
            float gap,
            float stoppedY) {
        int direction = y >= cy ? 1 : -1;
        int endpoint = y + direction * Math.round(r * 2);
        // Measure the stem in the gap between the heads, before its filled-head attachment.
        if (direction > 0) endpoint = Math.min(endpoint, Math.round(stoppedY - gap * .5f));
        int distance = direction * (endpoint - y);
        if (distance < 2) return false;
        if (direction > 0) {
            int from = Math.round(stoppedY + gap * .2f), to = Math.round(stoppedY + gap * 1.2f);
            if (!stemCoverage(gray, w, h, x, from, to)) return false;
        } else if (distance < Math.round(r * .5f)) return false;
        if (!stemCoverage(gray, w, h, x, Math.min(y, endpoint), Math.max(y, endpoint)))
            return false;
        int limit = Math.max(1, Math.round(r * .5f)), outward = x < cx ? -1 : 1;
        boolean reachesLimit = true;
        for (int d = 1; d <= limit; d++) {
            if (!ArtificialHarmonics.dark(gray, w, h, x + outward * d, y)) {
                reachesLimit = false;
                break;
            }
        }
        if (reachesLimit) return false;

        int farThickness = 1;
        for (int side : ProbeSigns.VALUES)
            for (int d = 1; d <= limit; d++) {
                if (!ArtificialHarmonics.dark(gray, w, h, x + side * d, endpoint)) break;
                if (++farThickness > limit) return false;
            }
        return true;
    }

    private static boolean stemCoverage(byte[] gray, int w, int h, int x, int from, int to) {
        float required = (to - from + 1) * .9f;
        if (required <= 0) return true;
        if (x < 0 || x >= w) return false;
        int first = Math.max(0, from), last = Math.min(h - 1, to);
        int possible = last - first + 1;
        if (possible < required) return false;
        for (int y = first, pixel = first * w + x; y <= last; y++, pixel += w) {
            if ((gray[pixel] & 255) >= 165 && --possible < required) return false;
        }
        return true;
    }

    static boolean enclosedCounter(
            byte[] gray, int w, int h, float cx, float cy, float r,
            float verticalTolerance, int minArea) {
        int left = (int) Math.floor(cx - r), top = (int) Math.floor(cy - r);
        int right = (int) Math.ceil(cx + r), bottom = (int) Math.ceil(cy + r);
        if (left < 0 || top < 0 || right >= w || bottom >= h) return false;
        int width = right - left + 1, height = bottom - top + 1;
        int minimumDimension = minArea == 1 ? 3 : 4;
        if (width < minimumDimension || height < minimumDimension
                || (long) (width - 2) * (height - 2) < minArea) return false;
        int rasterBase = top * w + left;
        int needed = minArea == 1 ? 1 : 2;
        // Each occupied row and column of a closed component has a light
        // run bounded by dark pixels on both sides.
        if (!hasBoundedLightRuns(gray, rasterBase + w, height - 2, w, width, 1, needed)
                || !hasBoundedLightRuns(gray, rasterBase + 1, width - 2, 1, height, w, needed))
            return false;

        boolean[] visited = new boolean[width * height];
        int[] queue = null;
        for (int iy = 0; iy < height; iy++)
            for (int ix = 0, first = iy * width, seed = rasterBase + iy * w;
                    ix < width; ix++, first++, seed++) {
                if (visited[first]) continue;
                visited[first] = true;
                if ((gray[seed] & 255) < 165) continue;
                if (queue == null) queue = new int[visited.length];
                int head = 0, tail = 1;
                boolean boundary = ix == 0 || iy == 0 || ix == width - 1 || iy == height - 1;
                long sumX = 0, sumY = 0;
                boolean spansX = false, spansY = false;
                queue[0] = first;
                while (head < tail) {
                    int value = queue[head++], y = value / width, x = value - y * width;
                    if (!boundary) {
                        boundary = x == 0 || y == 0 || x == width - 1 || y == height - 1;
                        sumX += x;
                        sumY += y;
                        spansX |= x != ix;
                        spansY |= y != iy;
                    }
                    int pixel = rasterBase + y * w + x;
                    if (x > 0 && !visited[value - 1]) {
                        visited[value - 1] = true;
                        if ((gray[pixel - 1] & 255) >= 165) queue[tail++] = value - 1;
                    }
                    if (x < width - 1 && !visited[value + 1]) {
                        visited[value + 1] = true;
                        if ((gray[pixel + 1] & 255) >= 165) queue[tail++] = value + 1;
                    }
                    if (y > 0 && !visited[value - width]) {
                        visited[value - width] = true;
                        if ((gray[pixel - w] & 255) >= 165) queue[tail++] = value - width;
                    }
                    if (y < height - 1 && !visited[value + width]) {
                        visited[value + width] = true;
                        if ((gray[pixel + w] & 255) >= 165) queue[tail++] = value + width;
                    }
                }
                if (boundary || tail < minArea) continue;
                if ((minArea == 1 || spansX && spansY)
                        && Math.abs(left + sumX / (float) tail - cx) <= r * .4f
                        && Math.abs(top + sumY / (float) tail - cy) <= verticalTolerance) return true;
            }
        return false;
    }

    private static boolean hasBoundedLightRuns(
            byte[] gray, int start, int lines, int lineStride,
            int length, int pixelStride, int needed) {
        for (int line = 0; line < lines; line++, start += lineStride) {
            boolean dark = false, boundedStart = false;
            for (int p = 0, index = start; p < length; p++, index += pixelStride) {
                if ((gray[index] & 255) < 165) {
                    if (boundedStart) {
                        if (--needed == 0) return true;
                        break;
                    }
                    dark = true;
                } else if (dark) {
                    boundedStart = true;
                }
            }
        }
        return false;
    }
}
