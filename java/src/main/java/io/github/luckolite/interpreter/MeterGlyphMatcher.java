// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Conservative fallback for stacked music-font numerals that ordinary text OCR omits. */
public final class MeterGlyphMatcher {
    public record Reading(String text, float topScore, float bottomScore) {}

    private record Match(int value, float score) {}

    private record Ranking(Match winner, float runnerScore) {}

    public record Glyph(int width, int height, boolean[] ink) {}

    @FunctionalInterface
    public interface Rasterizer {
        Glyph render(String glyphs, int size);
    }

    private static final int[] NUMERATORS = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
    private static final int[] DENOMINATORS = {2, 4, 8, 16, 32};
    private static final int[] WHOLE_DENOMINATORS = {1, 2, 4, 8, 16, 32};
    private static final int[] CORE_THRESHOLDS = {60, 75, 90};
    private static final float[] COMPACT_RATIOS = {.8f, .9f};

    private static final String[] GLYPH_TEXT = new String[33];
    static {
        for (int value = 1; value < GLYPH_TEXT.length; value++) {
            char last = (char) (0xe080 + value % 10);
            GLYPH_TEXT[value] = value < 10
                    ? String.valueOf(last)
                    : new String(new char[] {(char) (0xe080 + value / 10), last});
        }
    }

    /** Reuses small raw masks for one fixed, deterministic font rasterizer. */
    static Rasterizer cachedFontRasterizer(Rasterizer render) {
        var masks = Collections.synchronizedMap(
                new LinkedHashMap<FontKey, Glyph>(256, .75f, true) {
                    @Override
                    protected boolean removeEldestEntry(Map.Entry<FontKey, Glyph> eldest) {
                        return size() > 512;
                    }
                });
        return (glyphs, size) -> {
            var key = new FontKey(glyphs, size);
            Glyph mask = masks.get(key);
            if (mask != null) return mask;
            mask = render.render(glyphs, size);
            if (mask.width() > 0 && mask.height() > 0 && mask.ink().length <= 4096)
                masks.put(key, mask);
            return mask;
        };
    }

    private record FontKey(String glyphs, int size) {}

    private final Rasterizer rasterizer;

    public MeterGlyphMatcher(Rasterizer rasterizer) {
        this.rasterizer = java.util.Objects.requireNonNull(rasterizer);
    }

    public Reading read(int[] pixels, int width, int height, int middle, int firstLine, float gap) {
        return read(pixels, width, height, middle, firstLine, gap, "", "");
    }

    public Reading read(
            int[] pixels,
            int width,
            int height,
            int middle,
            int firstLine,
            float gap,
            String upperEvidence,
            String lowerEvidence) {
        return read(
                pixels, width, height, middle, firstLine, gap, upperEvidence, lowerEvidence, null);
    }

    public Reading read(
            int[] pixels,
            int width,
            int height,
            int middle,
            int firstLine,
            float gap,
            String upperEvidence,
            String lowerEvidence,
            boolean[] ignored) {
        Reading original =
                readStandard(
                        pixels,
                        width,
                        height,
                        middle,
                        firstLine,
                        gap,
                        upperEvidence,
                        lowerEvidence,
                        ignored);
        if (!original.text().isBlank()
                || original.topScore() < .65f
                || original.bottomScore() < .65f) return original;
        Reading accepted = null;
        int[] core = new int[pixels.length];
        for (int threshold : CORE_THRESHOLDS) {
            for (int i = 0; i < core.length; i++)
                core[i] = (pixels[i] & 255) < threshold ? 0xff000000 : 0xffffffff;
            Reading retry =
                    readStandard(core, width, height, middle, firstLine, gap, "", "", ignored);
            if (retry.text().isBlank()
                    || (accepted != null && !accepted.text().equals(retry.text())))
                return readCounterCorroboratedSixEight(
                        pixels, width, height, middle, firstLine, gap, upperEvidence, lowerEvidence, ignored,
                        original);
            if (accepted == null
                    || Math.min(retry.topScore(), retry.bottomScore())
                            < Math.min(accepted.topScore(), accepted.bottomScore()))
                accepted = retry;
        }
        String[] digits = accepted.text().split("/");
        if ((!upperEvidence.isBlank() && !upperEvidence.equals(digits[0]))
                || (!lowerEvidence.isBlank() && !lowerEvidence.equals(digits[1]))) return original;
        return accepted;
    }

    /** Used only after the same complete numeral pair is proved on a second staff. */
    Reading readPairedDuple(int[] pixels, int width, int height, int middle, int firstLine, float gap) {
        var upper = matches(pixels, width, height, 0, middle, firstLine, gap,
                NUMERATORS, null, false);
        var lower = matches(pixels, width, height, middle, height, firstLine, gap,
                DENOMINATORS, null, false);
        var top = upper.winner();
        var bottom = lower.winner();
        boolean proved = top.value() == 2 && bottom.value() == 4
                && Math.min(top.score(), bottom.score()) >= .82f
                && top.score() - upper.runnerScore() >= .065f
                && bottom.score() - lower.runnerScore() >= .12f;
        return new Reading(proved ? "2/4" : "", top.score(), bottom.score());
    }

    /** Keep font confidence and require independent printed counters for the narrow six/eight tie. */
    private Reading readCounterCorroboratedSixEight(int[] pixels, int width, int height, int middle,
            int firstLine, float gap, String upperEvidence, String lowerEvidence, boolean[] ignored,
            Reading original) {
        if (ignored != null || (!upperEvidence.isBlank() && !upperEvidence.equals("6"))
                || (!lowerEvidence.isBlank() && !lowerEvidence.equals("8"))
                || !RoundedMeterCounters.sixEightTopology(pixels, width, height, firstLine, gap))
            return original;
        int[] core = new int[pixels.length];
        Reading accepted = null;
        for (int threshold : CORE_THRESHOLDS) {
            for (int i = 0; i < core.length; i++)
                core[i] = (pixels[i] & 255) < threshold ? 0xff000000 : 0xffffffff;
            var reading = readAt(core, width, height, middle, firstLine, gap, "6", "8", null);
            if (!"6/8".equals(reading.text())) return original;
            if (accepted == null || Math.min(reading.topScore(), reading.bottomScore())
                    < Math.min(accepted.topScore(), accepted.bottomScore())) accepted = reading;
        }
        return accepted;
    }

    private Reading readStandard(
            int[] pixels,
            int width,
            int height,
            int middle,
            int firstLine,
            float gap,
            String upperEvidence,
            String lowerEvidence,
            boolean[] ignored) {
        Reading original =
                readAt(
                        pixels,
                        width,
                        height,
                        middle,
                        firstLine,
                        gap,
                        upperEvidence,
                        lowerEvidence,
                        ignored);
        if (!original.text().isBlank()
                || !upperEvidence.isBlank()
                || !lowerEvidence.isBlank()
                || !Float.isFinite(gap)
                || gap < 6) return original;
        // Engraved numerals may sit below or above the staff midpoint. Keep the
        // physical rail positions fixed while testing nearby digit boundaries.
        Reading accepted = null;
        int agreeing = 0;
        int step = Math.max(1, Math.round(gap * .14f));
        int radius = Math.round(gap * .8f);
        for (int offset = -radius; offset <= radius; offset += step) {
            if (Math.abs(offset) < step) continue;
            Reading retry =
                    readAt(pixels, width, height, middle + offset, firstLine, gap, "", "", ignored);
            if (retry.text().isBlank()) continue;
            if (accepted != null && !accepted.text().equals(retry.text())) return original;
            if (accepted == null
                    || Math.min(retry.topScore(), retry.bottomScore())
                            > Math.min(accepted.topScore(), accepted.bottomScore()))
                accepted = retry;
            agreeing++;
        }
        return agreeing >= 2 ? accepted : original;
    }

    private Reading readAt(
            int[] pixels,
            int width,
            int height,
            int middle,
            int firstLine,
            float gap,
            String upperEvidence,
            String lowerEvidence,
            boolean[] ignored) {
        return readAt(pixels, width, height, middle, firstLine, gap, upperEvidence,
                lowerEvidence, ignored, DENOMINATORS);
    }

    Reading readWholeDenominator(
            int[] pixels, int width, int height, int middle, int firstLine, float gap,
            boolean[] ignored, String expectedNumerator) {
        var reading = readAt(
                pixels, width, height, middle, firstLine, gap,
                expectedNumerator, "1", ignored, WHOLE_DENOMINATORS);
        return reading.text().endsWith("/1") && Math.min(reading.topScore(), reading.bottomScore()) >= .84f
                ? reading : new Reading("", reading.topScore(), reading.bottomScore());
    }

    private Reading readAt(
            int[] pixels, int width, int height, int middle, int firstLine, float gap,
            String upperEvidence, String lowerEvidence, boolean[] ignored, int[] denominators) {
        if (ignored != null && ignored.length != pixels.length)
            throw new IllegalArgumentException("Meter exclusion size");
        if (width < gap * 1.35f || height < 12 || middle < 6 || middle > height - 6)
            return new Reading("", 0, 0);
        Match top =
                match(
                        pixels,
                        width,
                        height,
                        0,
                        middle,
                        firstLine,
                        gap,
                        NUMERATORS,
                        upperEvidence,
                        ignored);
        Match bottom =
                match(
                        pixels,
                        width,
                        height,
                        middle,
                        height,
                        firstLine,
                        gap,
                        denominators,
                        lowerEvidence,
                        ignored);
        if (top.value() == 0 || bottom.value() == 0)
            return new Reading("", top.score(), bottom.score());
        return new Reading(top.value() + "/" + bottom.value(), top.score(), bottom.score());
    }

    private Match match(
            int[] pixels,
            int width,
            int height,
            int first,
            int last,
            int firstLine,
            float gap,
            int[] values,
            String corroborated,
            boolean[] ignored) {
        var normal =
                matches(
                        pixels,
                        width,
                        height,
                        first,
                        last,
                        firstLine,
                        gap,
                        values,
                        ignored,
                        false);
        Match winner = normal.winner();
        if (winner.value() == 0) return winner;
        if (accepts(winner.value(), winner.score(), normal.runnerScore(), corroborated))
            return winner;
        if (winner.score() >= .80f) {
            var weighted =
                    matches(
                            pixels,
                            width,
                            height,
                            first,
                            last,
                            firstLine,
                            gap,
                            values,
                            ignored,
                            true);
            Match retry = weighted.winner();
            if (retry.value() == winner.value()
                    && retry.score() >= winner.score() + .05f
                    && accepts(retry.value(), retry.score(), weighted.runnerScore(), corroborated))
                return retry;
        }
        // A narrow engraving can preserve the winning digit while missing a uniform-size template.
        // Keep the original identity and confidence/separation requirements for this bounded retry.
        if (winner.score() >= .80f) {
            Match compactBest = null;
            for (float ratio : COMPACT_RATIOS) {
                var compact =
                        matches(
                                pixels,
                                width,
                                height,
                                first,
                                last,
                                firstLine,
                                gap,
                                values,
                                ignored,
                                false,
                                ratio);
                Match retry = compact.winner();
                if (retry.value() != winner.value()
                        || retry.score() < winner.score() + .03f
                        || !accepts(
                                retry.value(), retry.score(), compact.runnerScore(), corroborated))
                    continue;
                if (compactBest == null || retry.score() > compactBest.score()) compactBest = retry;
            }
            if (compactBest != null) return compactBest;
        }
        return new Match(0, winner.score());
    }

    private Ranking matches(
            int[] pixels,
            int width,
            int height,
            int first,
            int last,
            int firstLine,
            float gap,
            int[] values,
            boolean[] ignored,
            boolean bold) {
        return matches(
                pixels,
                width,
                height,
                first,
                last,
                firstLine,
                gap,
                values,
                ignored,
                bold,
                1f);
    }

    private Ranking matches(
            int[] pixels,
            int width,
            int height,
            int first,
            int last,
            int firstLine,
            float gap,
            int[] values,
            boolean[] ignored,
            boolean bold,
            float widthRatio) {
        int h = last - first;
        int railRadius = Math.max(1, Math.round(gap * .12f));
        int[] rails = new int[5];
        for (int n = 0; n < rails.length; n++) rails[n] = Math.round(firstLine + n * gap);

        int words = (width + Long.SIZE - 1) / Long.SIZE;
        boolean packed = words == 1 || words == 2;
        long[] sourceBits = packed ? new long[words * h] : null;
        long[] validBits = packed ? new long[words * h] : null;
        PrefixRows prefix = null;
        int sourceCount;
        if (packed) {
            sourceCount = packRows(pixels, ignored, width, first, h, rails, railRadius,
                    words, sourceBits, validBits);
        } else {
            prefix = prefixRows(pixels, ignored, width, first, h, rails, railRadius);
            sourceCount = prefix.inkCount();
        }
        if (sourceCount < gap * 3) return new Ranking(new Match(0, 0), 0);
        long[] glyphRows = packed ? new long[words * (h + 8)] : null;
        long[] shiftedRows = packed ? new long[glyphRows.length] : null;
        int winner = 0;
        float winningScore = -1, runnerScore = 0;
        int minSize = Math.round(gap * 2.1f), maxSize = Math.round(gap * 5.15f);
        int sizeStep = Math.max(2, Math.round(gap * .18f));
        for (int value : values) {
            float best = 0;
            String glyphs = GLYPH_TEXT[value];
            for (int size = minSize; size <= maxSize; size += sizeStep) {
                Glyph glyph = rasterizer.render(glyphs, size);
                if (widthRatio != 1f) glyph = widthScaled(glyph, widthRatio);
                if (bold) glyph = weighted(glyph);
                int gw = glyph.width(), gh = glyph.height();
                if (gw < 1 || gh < 1 || gw > width + 8 || gh > h + 8) continue;
                if (words == 1 && gw <= Long.SIZE) {
                    best = Math.max(best, bestPackedInk(glyph, width, sourceCount, sourceBits, validBits, glyphRows, shiftedRows));
                    continue;
                }
                if (words == 2 && gw <= Long.SIZE * 2) {
                    best = Math.max(best, bestPackedWideInk(glyph, width, sourceCount, sourceBits, validBits, glyphRows, shiftedRows));
                    continue;
                }
                if (prefix == null)
                    prefix = prefixRows(pixels, ignored, width, first, h, rails, railRadius);
                best = Math.max(best, bestRunGlyph(glyph, width, h, sourceCount, prefix));
            }
            if (best > winningScore) {
                runnerScore = Math.max(0, winningScore);
                winner = value;
                winningScore = best;
            } else if (best > runnerScore) {
                runnerScore = best;
            }
        }
        return new Ranking(new Match(winner, winningScore), runnerScore);
    }

    private static float bestRunGlyph(
            Glyph glyph, int width, int h, int sourceCount, PrefixRows prefix) {
        int gw = glyph.width(), gh = glyph.height();
        float best = 0;
        var runs = GlyphRuns.from(glyph);
        int[] rowRuns = runs.rows(), bounds = runs.bounds();
        int[] source = prefix.source(), valid = prefix.valid();
        int stride = width + 1;
        for (int dx = -4; dx <= width - gw + 4; dx++) {
            for (int dy = -4; dy <= h - gh + 4; dy++) {
                int tp = 0, targetCount = 0;
                int gyStart = Math.max(0, -dy), gyEnd = Math.min(gh, h - dy);
                int row = (gyStart + dy) * stride;
                for (int gy = gyStart; gy < gyEnd; gy++, row += stride) {
                    if (valid[row + width] == 0) continue;
                    for (int i = rowRuns[gy], end = rowRuns[gy + 1]; i < end; i += 2) {
                        int left = Math.max(0, dx + bounds[i]);
                        int right = Math.min(width, dx + bounds[i + 1]);
                        if (left >= right) continue;
                        tp += source[row + right] - source[row + left];
                        targetCount += valid[row + right] - valid[row + left];
                    }
                }
                float score = 2f * tp / Math.max(1, sourceCount + targetCount);
                best = Math.max(best, score);
            }
        }
        return best;
    }

    private static int packRows(
            int[] pixels, boolean[] ignored, int width, int first, int h, int[] rails,
            int railRadius, int words, long[] sourceBits, long[] validBits) {
        int sourceCount = 0;
        for (int y = 0, page = first * width; y < h; y++, page += width) {
            if (onRail(first + y, rails, railRadius)) continue;
            for (int word = 0; word < words; word++) {
                long ink = 0, visible = 0;
                int start = word * Long.SIZE;
                int end = Math.min(width, start + Long.SIZE);
                for (int x = start; x < end; x++) {
                    if (ignored != null && ignored[page + x]) continue;
                    long bit = 1L << x;
                    visible |= bit;
                    if ((pixels[page + x] & 255) < 150) ink |= bit;
                }
                int index = y * words + word;
                sourceBits[index] = ink;
                validBits[index] = visible;
                sourceCount += Long.bitCount(ink);
            }
        }
        return sourceCount;
    }

    private static boolean onRail(int row, int[] rails, int radius) {
        for (int rail : rails) if (Math.abs(row - rail) <= radius) return true;
        return false;
    }

    private record PrefixRows(int[] source, int[] valid, int inkCount) {}

    // Cumulative counts let each translated ink run score in two subtractions.
    private static PrefixRows prefixRows(
            int[] pixels, boolean[] ignored, int width, int first, int height,
            int[] rails, int railRadius) {
        int stride = width + 1;
        int[] source = new int[stride * height], valid = new int[source.length];
        int inkCount = 0;
        for (int y = 0, dest = 0, page = first * width; y < height;
                y++, dest += stride, page += width) {
            if (onRail(first + y, rails, railRadius)) continue;
            int rowInk = 0, rowValid = 0;
            for (int x = 0; x < width; x++) {
                if (ignored == null || !ignored[page + x]) {
                    rowValid++;
                    if ((pixels[page + x] & 255) < 150) rowInk++;
                }
                source[dest + x + 1] = rowInk;
                valid[dest + x + 1] = rowValid;
            }
            inkCount += rowInk;
        }
        return new PrefixRows(source, valid, inkCount);
    }

    private static long[] maskedInk(long[] source, long[] valid) {
        long[] ink = new long[source.length];
        for (int i = 0; i < ink.length; i++) ink[i] = source[i] & valid[i];
        return ink;
    }

    static float bestPacked(Glyph glyph, int width, int sourceCount, long[] source, long[] valid) {
        return bestPackedInk(glyph, width, sourceCount, maskedInk(source, valid), valid,
                new long[glyph.height()], new long[glyph.height()]);
    }

    static float bestPackedWide(Glyph glyph, int width, int sourceCount, long[] source, long[] valid) {
        return bestPackedWideInk(glyph, width, sourceCount, maskedInk(source, valid), valid,
                new long[2 * glyph.height()], new long[2 * glyph.height()]);
    }

    private static float bestPackedInk(
            Glyph glyph, int width, int sourceCount, long[] source, long[] valid,
            long[] rows, long[] shifted) {
        int gw = glyph.width(), gh = glyph.height(), height = source.length;
        for (int y = 0, i = 0; y < gh; y++) {
            long bits = 0;
            for (int x = 0; x < gw; x++, i++) {
                if (glyph.ink()[i]) bits |= 1L << x;
            }
            rows[y] = bits;
        }
        int[] targets = interiorTargets(width, gw, gh, height, rows, valid);
        int[] rectangleInk = targets == null ? null : new int[height + 1];
        float best = 0;
        for (int dx = -4; dx <= Math.min(width - 1, width - gw + 4); dx++) {
            for (int y = 0; y < gh; y++) {
                shifted[y] = dx < 0 ? rows[y] >>> -dx : rows[y] << dx;
            }
            if (targets != null && dx >= 0 && dx + gw <= width) {
                long window = (-1L >>> (Long.SIZE - gw)) << dx;
                for (int y = 0; y < height; y++)
                    rectangleInk[y + 1] = rectangleInk[y] + Long.bitCount(source[y] & window);
                for (int dy = -4; dy <= height - gh + 4; dy++) {
                    int first = Math.max(0, -dy), end = Math.min(gh, height - dy);
                    if (first >= end) continue;
                    int target = targets[dy + 4];
                    int denom = Math.max(1, sourceCount + target);
                    int upper = Math.min(target, rectangleInk[end + dy] - rectangleInk[first + dy]);
                    if (cannotBeat(upper, denom, best)) continue;
                    int tp = 0;
                    for (int y = first; y < end; y++)
                        tp += Long.bitCount(shifted[y] & source[y + dy]);
                    best = Math.max(best, 2f * tp / denom);
                }
                continue;
            }
            for (int dy = -4; dy <= height - gh + 4; dy++) {
                int tp = 0, targetCount = 0;
                int end = Math.min(gh, height - dy);
                for (int y = Math.max(0, -dy); y < end; y++) {
                    tp += Long.bitCount(shifted[y] & source[y + dy]);
                    targetCount += Long.bitCount(shifted[y] & valid[y + dy]);
                }
                best = Math.max(best, 2f * tp / Math.max(1, sourceCount + targetCount));
            }
        }
        return best;
    }


    private static boolean cannotBeat(int upper, int denominator, float best) {
        // All operands of the original quotient are exactly represented at normal crop sizes.
        // The binary64 product of this binary32 incumbent and an exact small integer is exact.
        return upper <= 1 << 23 && denominator <= 1 << 24
                ? 2.0 * upper <= (double) best * denominator
                : 2f * upper / denominator <= best;
    }

    /** Unclipped horizontal shifts preserve target counts on full-width visible rows. */
    private static int[] interiorTargets(
            int width, int glyphWidth, int glyphHeight, int height, long[] rows, long[] valid) {
        if (width - glyphWidth < 3 || height - glyphHeight + 9 <= 0) return null;
        long full = -1L >>> (Long.SIZE - width);
        for (long mask : valid)
            if (mask != 0 && mask != full) return null;

        int[] rowCounts = new int[glyphHeight];
        for (int y = 0; y < glyphHeight; y++) rowCounts[y] = Long.bitCount(rows[y]);
        int[] targets = new int[height - glyphHeight + 9];
        for (int dy = -4; dy <= height - glyphHeight + 4; dy++) {
            int count = 0;
            int end = Math.min(glyphHeight, height - dy);
            for (int y = Math.max(0, -dy); y < end; y++)
                if (valid[y + dy] != 0) count += rowCounts[y];
            targets[dy + 4] = count;
        }
        return targets;
    }

    private static float bestPackedWideInk(
            Glyph glyph, int width, int sourceCount, long[] source, long[] valid,
            long[] rows, long[] shifted) {
        int gw = glyph.width(), gh = glyph.height(), height = source.length / 2;
        for (int y = 0, i = 0; y < gh; y++) {
            long low = 0, high = 0;
            int lowEnd = Math.min(gw, Long.SIZE);
            for (int x = 0; x < lowEnd; x++, i++)
                if (glyph.ink()[i]) low |= 1L << x;
            for (int x = lowEnd; x < gw; x++, i++)
                if (glyph.ink()[i]) high |= 1L << x;
            rows[2 * y] = low;
            rows[2 * y + 1] = high;
        }
        float best = 0;
        for (int dx = -4; dx <= Math.min(width - 1, width - gw + 4); dx++) {
            shiftWideRows(rows, shifted, gh * 2, dx);
            for (int dy = -4; dy <= height - gh + 4; dy++) {
                int tp = 0, targetCount = 0;
                int end = 2 * Math.min(gh, height - dy);
                int begin = 2 * Math.max(0, -dy);
                int offset = 2 * dy;
                if (dx + gw <= Long.SIZE) {
                    for (int y = begin; y < end; y += 2) {
                        tp += Long.bitCount(shifted[y] & source[y + offset]);
                        targetCount += Long.bitCount(shifted[y] & valid[y + offset]);
                    }
                } else {
                    for (int y = begin; y < end; y++) {
                        tp += Long.bitCount(shifted[y] & source[y + offset]);
                        targetCount += Long.bitCount(shifted[y] & valid[y + offset]);
                    }
                }
                best = Math.max(best, 2f * tp / Math.max(1, sourceCount + targetCount));
            }
        }
        return best;
    }

    private static void shiftWideRows(long[] rows, long[] shifted, int words, int dx) {
        if (dx < 0) {
            for (int y = 0; y < words; y += 2) {
                long high = rows[y + 1];
                shifted[y] = (rows[y] >>> -dx) | (high << (Long.SIZE + dx));
                shifted[y + 1] = high >>> -dx;
            }
        } else if (dx == 0) {
            System.arraycopy(rows, 0, shifted, 0, words);
        } else if (dx < Long.SIZE) {
            for (int y = 0; y < words; y += 2) {
                long low = rows[y];
                shifted[y] = low << dx;
                shifted[y + 1] = (rows[y + 1] << dx) | (low >>> (Long.SIZE - dx));
            }
        } else {
            for (int y = 0; y < words; y += 2) {
                shifted[y] = 0;
                shifted[y + 1] = rows[y] << (dx - Long.SIZE);
            }
        }
    }

    private record GlyphRuns(int[] rows, int[] bounds) {
        static GlyphRuns from(Glyph glyph) {
            int width = glyph.width(), height = glyph.height();
            boolean[] ink = glyph.ink();
            int[] rows = new int[height + 1];
            int[] bounds = new int[(width + (width & 1)) * height];
            int count = 0;
            for (int y = 0; y < height; y++) {
                int row = y * width, x = 0;
                while (x < width) {
                    if (!ink[row + x]) {
                        x++;
                        continue;
                    }
                    bounds[count++] = x++;
                    while (x < width && ink[row + x]) x++;
                    bounds[count++] = x;
                }
                rows[y + 1] = count;
            }
            return new GlyphRuns(rows, bounds);
        }
    }

    private static Glyph widthScaled(Glyph glyph, float ratio) {
        int w = Math.max(1, Math.round(glyph.width() * ratio)), h = glyph.height();
        if (glyph.width() < 1 || h < 1) return glyph;
        boolean[] ink = new boolean[w * h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                ink[y * w + x] =
                        glyph.ink()[
                                y * glyph.width()
                                        + Math.min(
                                                glyph.width() - 1,
                                                (int) Math.floor((x + .5) * glyph.width() / w))];
        return new Glyph(w, h, ink);
    }

    /** One-pixel orthogonal stroke expansion models heavier printed ink. */
    private static Glyph weighted(Glyph glyph) {
        int w = glyph.width() + 2, h = glyph.height() + 2;
        boolean[] ink = new boolean[w * h];
        for (int y = 0; y < glyph.height(); y++)
            for (int x = 0; x < glyph.width(); x++)
                if (glyph.ink()[y * glyph.width() + x])
                    for (int dy = -1; dy <= 1; dy++)
                        for (int dx = -1; dx <= 1; dx++)
                            if (Math.abs(dx) + Math.abs(dy) <= 1)
                                ink[(y + 1 + dy) * w + x + 1 + dx] = true;
        return new Glyph(w, h, ink);
    }

    static boolean accepts(int winner, float score, float runnerUp, String corroborated) {
        return score >= .84f
                && (score - runnerUp >= .05f || Integer.toString(winner).equals(corroborated));
    }
}
