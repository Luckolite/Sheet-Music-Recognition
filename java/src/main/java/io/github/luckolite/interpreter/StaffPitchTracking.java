// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import static io.github.luckolite.interpreter.StaffPitchRasterEvidence.straightRules;
import static io.github.luckolite.interpreter.StaffPitchTrack.USES_STRIDED_TRACK_WINDOWS;
import static io.github.luckolite.interpreter.StaffPitchTrack.completeRules;
import static io.github.luckolite.interpreter.StaffPitchTrack.contrastCount;
import static io.github.luckolite.interpreter.StaffPitchTrack.needsContrast;

/** Tracks complete five-line windows across the page with the platform raster layout. */
final class StaffPitchTracking {
    static StaffPitchTrack detect(
            byte[] gray,
            int width,
            int height,
            float top,
            float bottom,
            float gap,
            boolean subtle,
            boolean measures) {
        if (gray == null || gap < 3) return null;
        int stripWidth, minimumSamples;
        boolean validFrame;
        float minimumSpan, lastCenter;
        if (USES_STRIDED_TRACK_WINDOWS) {
            stripWidth = Math.min(width, Math.max(80, Math.round(gap * 10)));
            validFrame = width > 0 && height > 0 && gray.length == (long) width * height
                    && Float.isFinite(top) && Float.isFinite(bottom) && Float.isFinite(gap)
                    && top >= 0 && bottom < height && bottom > top;
            minimumSamples = subtle ? 6 : 4;
            minimumSpan = width * (subtle ? .6f : .36f);
            lastCenter = StaffPitchRasterEvidence.stripLeft(width, stripWidth, 12) + stripWidth * .5f;
            float firstCenter = StaffPitchRasterEvidence.stripLeft(width, stripWidth, 0) + stripWidth * .5f;
            if (validFrame && lastCenter - firstCenter < minimumSpan) return null;
        }
        if (!subtle && straightRules(gray, width, height, bottom, gap, true)) return null;
        boolean broadlyStraight = straightRules(gray, width, height, bottom, gap);
        if (!USES_STRIDED_TRACK_WINDOWS) {
            stripWidth = Math.min(width, Math.max(80, Math.round(gap * 10)));
            // Full-width windows all have the same sample x; their span cannot reach
            // the positive coverage required below. Keep invalid inputs on their old path.
            if (stripWidth == width
                    && width > 0
                    && height > 0
                    && gray.length == (long) width * height
                    && Float.isFinite(top)
                    && Float.isFinite(bottom)
                    && Float.isFinite(gap)
                    && top >= 0
                    && bottom < height
                    && bottom > top) return null;
        }
        int first = Math.max(0, Math.round(top - gap * 6)),
                last = Math.min(height, Math.round(bottom + gap * 6));
        if (last <= first) return null;
        List<float[]> samples = new ArrayList<>();
        byte[] local, contrasted;
        int localHeight, flank, contrastFlank;
        int[] symbolStrength;
        int priorLeft;
        if (USES_STRIDED_TRACK_WINDOWS) {
            local = subtle ? null : new byte[stripWidth * (last - first)];
            symbolStrength = subtle ? new int[last - first] : null;
            contrastFlank = Math.max(2, Math.round(gap * .32f));
            contrasted = null;
            priorLeft = -1;
        } else {
            local = new byte[stripWidth * (last - first)];
            localHeight = last - first;
            flank = Math.max(2, Math.round(gap * .32f));
            symbolStrength = subtle ? new int[localHeight] : null;
            priorLeft = -1;
        }
        // Intervening windows can still prove a curve across an obscured rule.
        for (int strip = 0; strip < 13; strip++) {
            int left = StaffPitchRasterEvidence.stripLeft(width, stripWidth, strip);
            float center;
            if (USES_STRIDED_TRACK_WINDOWS) {
                center = left + stripWidth * .5f;
                // Later geometry checks can only discard points or shorten their span.
                if (validFrame && (samples.size() + 13 - strip < minimumSamples
                        || samples.isEmpty() && lastCenter - center < minimumSpan))
                    return null;
                if (!subtle) StaffPitchRasterEvidence.copyStrip(gray, width, first, last, left, local, stripWidth);
            } else {
                StaffPitchRasterEvidence.copyStrip(gray, width, first, last, left, local, stripWidth);
            }
            RawStaffLineDetector.StaffLines best = null;
            float distance = Float.MAX_VALUE;
            // A shaded photograph can put the paper itself below the fixed ink
            // threshold. Project only locally contrasted strokes in that case;
            // still validate every proposed rule against the original pixels.
            byte[] projection = local;
            if (subtle) {
                if (USES_STRIDED_TRACK_WINDOWS) {
                    int delta = left - priorLeft;
                    boolean sliding = priorLeft >= 0 && 2L * delta < stripWidth;
                    if (!sliding || delta != 0) {
                        int flankOffset = contrastFlank * width;
                        for (int y = contrastFlank; y < symbolStrength.length - contrastFlank; y++) {
                            int start = (first + y) * width + left;
                            if (sliding) {
                                symbolStrength[y] += contrastCount(gray, start + stripWidth - delta, delta, flankOffset)
                                        - contrastCount(gray, start - delta, delta, flankOffset);
                            } else {
                                symbolStrength[y] = contrastCount(gray, start, stripWidth, flankOffset);
                            }
                        }
                    }
                    priorLeft = left;
                } else {
                    int delta = left - priorLeft, flankOffset = flank * width;
                    if (left != priorLeft)
                        for (int y = flank; y < localHeight - flank; y++) {
                            int at = (first + y) * width + left;
                            if (priorLeft >= 0 && delta > 0 && delta < stripWidth / 2) {
                                symbolStrength[y] += contrastCount(gray, at + stripWidth - delta, delta, flankOffset)
                                        - contrastCount(gray, at - delta, delta, flankOffset);
                            } else {
                                symbolStrength[y] = contrastCount(gray, at, stripWidth, flankOffset);
                            }
                        }
                    priorLeft = left;
                }
            } else if (needsContrast(local, stripWidth, USES_STRIDED_TRACK_WINDOWS ? last - first : localHeight,
                    stripWidth * .5f, bottom - first, gap)) {
                if (USES_STRIDED_TRACK_WINDOWS) {
                    if (contrasted == null) contrasted = new byte[local.length];
                    projection = contrasted;
                    Arrays.fill(projection, (byte) 255);
                    int rowFlank = contrastFlank;
                    for (int y = rowFlank; y < last - first - rowFlank; y++)
                        for (int x = 0; x < stripWidth; x++) {
                            int at = y * stripWidth + x, ink = local[at] & 255;
                            if (ink <= 170
                                    && (local[at - rowFlank * stripWidth] & 255) >= ink + 12
                                    && (local[at + rowFlank * stripWidth] & 255) >= ink + 12)
                                projection[at] = local[at];
                        }
                } else {
                    projection = new byte[local.length];
                    Arrays.fill(projection, (byte) 255);
                    int offset = flank * stripWidth;
                    for (int y = flank; y < localHeight - flank; y++)
                        for (int at = y * stripWidth, end = at + stripWidth; at < end; at++)
                            if (StaffPitchRasterEvidence.isContrastedStaffPixel(local, at, offset, 170)) projection[at] = local[at];
                }
            }
            var candidates =
                    subtle
                            ? RawStaffLineDetector.detectFromStrength(
                                    symbolStrength,
                                    Math.max(24, Math.round(stripWidth * .25f)),
                                    last - first)
                            : RawStaffLineDetector.detect(projection, stripWidth, last - first);
            for (var lines : candidates) {
                // A four-rule semantic group can be divided into four intervals,
                // compressing its seed to about three quarters of the true gap.
                // Complete raw rules, nearby phase and broad track agreement below
                // must still independently establish any larger spacing.
                if (lines.gap() < gap * (subtle ? .88f : .8f)
                        || lines.gap() > gap * (subtle ? 1.12f : 1.45f)) continue;
                float d = Math.abs(lines.bottom() + first - bottom);
                if (subtle && d > gap * .65f) continue;
                // Broad straight-rule evidence anchors the physical staff phase.
                // A locally shifted group must be unambiguous before replacing
                // it; nearby tilted groups can safely keep their existing track.
                if (USES_STRIDED_TRACK_WINDOWS) {
                    if (!completeRules(gray, stripWidth, last - first, lines,
                            subtle || broadlyStraight && d > gap * .6f, subtle ? 225 : 170,
                            first * width + left, width)) continue;
                } else {
                    if (!completeRules(
                            local,
                            stripWidth,
                            last - first,
                            lines,
                            subtle || broadlyStraight && d > gap * .6f,
                            subtle ? 225 : 170)) continue;
                }
                // Incomplete semantic stripes can compress or widen the seed's
                // spacing. A complete raw group may recalibrate that seed only
                // while its outer rule remains close to the same physical staff.
                if ((lines.gap() < gap * .88f || lines.gap() > gap * 1.12f) && d > gap * 1.5f)
                    continue;
                if (d < distance) {
                    distance = d;
                    best = lines;
                }
            }
            if (best != null)
                samples.add(
                        new float[] {USES_STRIDED_TRACK_WINDOWS ? center : left + stripWidth * .5f, best.bottom() + first, best.gap()});
        }
        if (samples.size() < 4) return null;
        List<Float> gaps = new ArrayList<>();
        for (float[] sample : samples) gaps.add(sample[2]);
        float typicalGap = StaffPitchRasterEvidence.median(gaps);
        samples.removeIf(a -> Math.abs(a[2] - typicalGap) > typicalGap * .08f);
        if (samples.size() < 4) return null;
        List<Float> slopes = new ArrayList<>();
        for (int i = 0; i < samples.size(); i++)
            for (int j = i + 1; j < samples.size(); j++) {
                float[] a = samples.get(i), b = samples.get(j);
                slopes.add((b[1] - a[1]) / (b[0] - a[0]));
            }
        float slope = StaffPitchRasterEvidence.median(slopes);
        if (Math.abs(slope) * width > typicalGap * 8 + (measures ? 1 : 0)) return null;
        List<Float> intercepts = new ArrayList<>();
        for (float[] sample : samples) intercepts.add(sample[1] - slope * sample[0]);
        float intercept = StaffPitchRasterEvidence.median(intercepts);
        samples.removeIf(a -> Math.abs(a[1] - intercept - slope * a[0]) > typicalGap * .8f);
        if (samples.size() < 4) return null;
        samples.sort(Comparator.comparingDouble(a -> a[0]));
        if (samples.get(samples.size() - 1)[0] - samples.get(0)[0] < width * .36f) return null;
        if (subtle
                && (samples.size() < 6
                        || samples.get(samples.size() - 1)[0] - samples.get(0)[0] < width * .6f))
            return null;
        float min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
        for (float[] p : samples) {
            min = Math.min(min, p[1]);
            max = Math.max(max, p[1]);
        }
        if (subtle && max - min > typicalGap * 1.25f) return null;
        if (max - min < typicalGap * .8f) {
            // Even a sub-line tilt can move the local search onto the adjacent
            // rule near a page edge. Accept it only with dense, broadly spaced
            // five-rule samples agreeing on a smooth trend; sparse ledger ink
            // or alternating offsets must not create a new pitch reference.
            if (!subtle && max - min < typicalGap * .4f
                    || samples.size() < 6
                    || samples.get(samples.size() - 1)[0] - samples.get(0)[0] < width * .6f)
                return null;
            float variation = 0;
            for (int i = 1; i < samples.size(); i++) {
                float change = Math.abs(samples.get(i)[1] - samples.get(i - 1)[1]);
                // Missing windows increase the distance between valid samples;
                // constrain the slope rather than treating that gap as an abrupt jump.
                float distance = samples.get(i)[0] - samples.get(i - 1)[0];
                if (change > typicalGap * .35f * distance / (width * .12f)) return null;
                variation += change;
            }
            if (variation > max - min + typicalGap * .25f) return null;
        }
        return new StaffPitchTrack(samples);
    }
}
