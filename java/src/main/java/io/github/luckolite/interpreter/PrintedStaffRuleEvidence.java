// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static io.github.luckolite.interpreter.OmrScoreInterpreter.median;
import static io.github.luckolite.interpreter.OmrScoreInterpreter.printedStaffPitch;

import io.github.luckolite.interpreter.OmrScoreInterpreter.Staff;
import java.util.ArrayList;
import java.util.List;

/** Checks raw staff rules through gaps, faded ink, and deskew. */
final class PrintedStaffRuleEvidence {
    private PrintedStaffRuleEvidence() {}

    /**
     * Skew spreads page-wide peaks. Several short, independent strips can still establish the
     * complete five-rule spacing without trusting semantic paint.
     */
    static float[] regionalStaffPitch(byte[] gray, int width, int height, Staff staff) {
        if (gray == null) return null;
        int stripWidth = Math.min(width, Math.max(80, Math.round(staff.gap * 10)));
        int top = Math.max(0, Math.round(staff.top - staff.gap * 2));
        int bottom = Math.min(height, Math.round(staff.bottom + staff.gap * 2));
        List<float[]> pitches = new ArrayList<>();
        int lastLeft = -1;
        float[] best = null;
        for (int strip = 0; strip < 7; strip++) {
            int left =
                    Math.max(
                            0,
                            Math.min(
                                    width - stripWidth,
                                    Math.round(width * (.15f + strip * .12f) - stripWidth * .5f)));
            if (left != lastLeft) {
                best = pitchInStrip(gray, width, left, top, bottom - top, stripWidth, staff);
                lastLeft = left;
            }
            if (best != null) pitches.add(best);
        }
        if (pitches.isEmpty()) return null;
        float[] gaps = new float[pitches.size()], bottoms = new float[pitches.size()];
        for (int i = 0; i < pitches.size(); i++) {
            gaps[i] = pitches.get(i)[1];
            bottoms[i] = pitches.get(i)[0];
        }
        float gap = median(gaps), base = median(bottoms);
        int consistent = 0;
        for (float[] pitch : pitches)
            if (Math.abs(pitch[1] - gap) <= gap * .08f && Math.abs(pitch[0] - base) <= gap * .6f)
                consistent++;
        float slope = 0;
        if (consistent >= 3) {
            double sx = 0, sy = 0, sxx = 0, sxy = 0;
            int n = 0;
            float first = width, last = 0;
            for (float[] pitch : pitches)
                if (Math.abs(pitch[1] - gap) <= gap * .08f
                        && Math.abs(pitch[0] - base) <= gap * .6f) {
                    sx += pitch[2];
                    sy += pitch[0];
                    sxx += pitch[2] * pitch[2];
                    sxy += pitch[2] * pitch[0];
                    n++;
                    first = Math.min(first, pitch[2]);
                    last = Math.max(last, pitch[2]);
                }
            if (last - first >= width * .25f && n * sxx - sx * sx > 0) {
                float fitted = (float) ((n * sxy - sx * sy) / (n * sxx - sx * sx));
                float intercept = (float) ((sy - fitted * sx) / n);
                int fits = 0;
                for (float[] pitch : pitches)
                    if (Math.abs(pitch[0] - (intercept + fitted * pitch[2])) <= gap * .20f) fits++;
                if (fits >= consistent && Math.abs(fitted) * width <= gap * 2) {
                    slope = fitted;
                    base = intercept + slope * width * .5f;
                }
            }
        }
        return consistent * 2 > pitches.size()
                        && continuousPrintedRules(gray, width, height, base, gap, slope) >= 4
                ? new float[] {base, gap, consistent, slope}
                : null;
    }

    private static float[] pitchInStrip(byte[] gray, int width, int left, int top, int height,
            int stripWidth, Staff staff) {
        int offset = top * width + left;
        int maxThickness = Math.max(3, Math.round(staff.gap * .4f));
        int[] thinStrength = RawStaffRasterSupport.thinRowStrength(
                gray, offset, width, stripWidth, height, maxThickness);
        float[] best = null;
        float distance = Float.MAX_VALUE;
        for (var raw :
                RawStaffLineDetector.detectFromStrength(
                        thinStrength,
                        Math.max(24, Math.round(stripWidth * .55f)),
                        height)) {
            if (Math.abs(raw.top() + top - staff.top) > staff.gap * 1.6f
                    || Math.abs(raw.bottom() + top - staff.bottom) > staff.gap * 1.6f) continue;
            float[] pitch = printedStaffPitch(gray, offset, width, stripWidth, height, raw, .55f);
            if (pitch == null
                    || pitch[1] < staff.gap * .75f
                    || pitch[1] > staff.gap * 1.4f) continue;
            float d = Math.abs(pitch[0] + top - staff.pitchBottom);
            if (d < distance) {
                distance = d;
                best = new float[] {pitch[0] + top, pitch[1], left + stripWidth * .5f};
            }
        }
        return best;
    }

    static boolean completeInterruptedStaff(
            byte[] gray,
            int width,
            int height,
            RawStaffLineDetector.StaffLines staff,
            float slope) {
        int step = Math.max(1, width / 512), radius = Math.max(1, Math.round(staff.gap() * .15f));
        int flank = Math.max(2, Math.round(staff.gap() * .32f));
        int partialRules = 0;
        for (int i = 0; i < 9; i++) {
            float row = i < 5 ? staff.rows()[i] : (staff.rows()[i - 5] + staff.rows()[i - 4]) * .5f;
            int supported = 0, samples = 0;
            for (int x = 0; x < width; x += step) {
                int y = Math.round(row + slope * (x - width * .5f));
                samples++;
                for (int yy = Math.max(flank, y - radius);
                        yy <= Math.min(height - 1 - flank, y + radius);
                        yy++) {
                    int ink = gray[yy * width + x] & 255;
                    if (i < 5
                            ? ink <= 205
                                    && (gray[(yy - flank) * width + x] & 255) >= ink + 12
                                    && (gray[(yy + flank) * width + x] & 255) >= ink + 12
                            : ink <= 180) {
                        supported++;
                        break;
                    }
                }
            }
            // One rule can cross denser notation, but the other four must
            // retain the stronger page-wide thin-ink support.
            if (i < 5) {
                if (supported < samples * .70f || supported < samples * .75f && ++partialRules > 1)
                    return false;
            } else if (supported >= samples * .4f) return false;
        }
        return true;
    }

    static boolean completeContrastedFadedStaff(
            byte[] gray,
            int width,
            int height,
            RawStaffLineDetector.StaffLines staff,
            float slope) {
        int radius = Math.max(1, Math.round(staff.gap() * .15f)),
                flank = Math.max(2, Math.round(staff.gap() * .22f));
        for (int i = -2; i <= 10; i++) {
            float row = staff.top() + i * staff.gap() * .5f;
            int supported = 0, samples = 0;
            for (int x = Math.round(width * .1f); x < width * .94f; x += Math.max(1, width / 512)) {
                int center = Math.round(row + slope * (x - width * .5f));
                samples++;
                for (int y = Math.max(flank, center - radius);
                        y <= Math.min(height - 1 - flank, center + radius);
                        y++) {
                    int ink = gray[y * width + x] & 255;
                    if (ink <= 225
                            && (gray[(y - flank) * width + x] & 255) >= ink + 12
                            && (gray[(y + flank) * width + x] & 255) >= ink + 12) {
                        supported++;
                        break;
                    }
                }
            }
            boolean rule = i >= 0 && i <= 8 && i % 2 == 0;
            if (samples < 24
                    || (rule ? supported < Math.round(samples * .75f) : supported >= samples * .4f))
                return false;
        }
        return true;
    }

    static boolean completeFadedStaff(
            byte[] gray,
            int width,
            int height,
            RawStaffLineDetector.StaffLines staff,
            float slope) {
        int step = Math.max(1, width / 512), radius = Math.max(1, Math.round(staff.gap() * .15f));
        for (int i = 0; i < 9; i++) {
            float row = i < 5 ? staff.rows()[i] : (staff.rows()[i - 5] + staff.rows()[i - 4]) * .5f;
            int dark = 0, samples = 0;
            for (int x = 0; x < width; x += step) {
                int y = Math.round(row + slope * (x - width * .5f));
                samples++;
                for (int yy = Math.max(0, y - radius); yy <= Math.min(height - 1, y + radius); yy++)
                    if ((gray[yy * width + x] & 255) < 205) {
                        dark++;
                        break;
                    }
            }
            if (i < 5 ? dark < samples * .75f : dark >= samples * .4f) return false;
        }
        return true;
    }

    /** Verify all five sloped rules in the printed page, with clear spaces between them. */
    static boolean completePrintedDeskewedStaff(
            byte[] gray,
            int width,
            int height,
            RawStaffLineDetector.StaffLines staff,
            float slope) {
        if (gray == null || gray.length != width * height) return false;
        int step = Math.max(1, width / 512), radius = Math.max(1, Math.round(staff.gap() * .15f));
        for (int i = 0; i < 9; i++) {
            float row = i < 5 ? staff.rows()[i] : (staff.rows()[i - 5] + staff.rows()[i - 4]) * .5f;
            int dark = 0, samples = 0;
            for (int x = 0; x < width; x += step) {
                int y = Math.round(row + slope * (x - width * .5f));
                samples++;
                for (int yy = Math.max(0, y - radius); yy <= Math.min(height - 1, y + radius); yy++)
                    if ((gray[yy * width + x] & 255) < 180) {
                        dark++;
                        break;
                    }
            }
            if (i < 5 ? dark < samples * .55f : dark >= samples * .5f)
                return completePrintedDeskewedSpan(gray, width, height, staff, slope);
        }
        return true;
    }

    /** Short systems must prove five printed rules across their own extent. */
    private static boolean completePrintedDeskewedSpan(
            byte[] gray,
            int width,
            int height,
            RawStaffLineDetector.StaffLines staff,
            float slope) {
        int step = Math.max(1, width / 512), radius = Math.max(1, Math.round(staff.gap() * .15f));
        int first = -1, last = -1;
        for (int x = 0; x < width; x += step) {
            int lines = 0, spaces = 0;
            for (int i = 0; i < 9; i++) {
                float row =
                        i < 5 ? staff.rows()[i] : (staff.rows()[i - 5] + staff.rows()[i - 4]) * .5f;
                int y = Math.round(row + slope * (x - width * .5f));
                boolean dark = false;
                for (int yy = Math.max(0, y - radius); yy <= Math.min(height - 1, y + radius); yy++)
                    if ((gray[yy * width + x] & 255) < 180) {
                        dark = true;
                        break;
                    }
                if (dark) {
                    if (i < 5) lines++;
                    else spaces++;
                }
            }
            if (lines >= 4 && spaces <= 1) {
                if (first < 0) first = x;
                last = x;
            }
        }
        if (first < 0 || last - first < Math.max(staff.gap() * 12, width * .18f)) return false;
        for (int i = 0; i < 9; i++) {
            float row = i < 5 ? staff.rows()[i] : (staff.rows()[i - 5] + staff.rows()[i - 4]) * .5f;
            int dark = 0, samples = 0;
            for (int x = first; x <= last; x += step) {
                int y = Math.round(row + slope * (x - width * .5f));
                samples++;
                for (int yy = Math.max(0, y - radius); yy <= Math.min(height - 1, y + radius); yy++)
                    if ((gray[yy * width + x] & 255) < 180) {
                        dark++;
                        break;
                    }
            }
            if (i < 5 ? dark < samples * .75f : dark >= samples * .35f) return false;
        }
        return true;
    }

    static boolean unambiguousDeskewedRules(
            int[] strength, RawStaffLineDetector.StaffLines staff, int width) {
        int radius = Math.max(1, Math.round(staff.gap() * .15f));
        for (int row : staff.rows()) {
            int peak = 0;
            for (int y = Math.max(0, row - radius);
                    y <= Math.min(strength.length - 1, row + radius);
                    y++) peak = Math.max(peak, strength[y]);
            if (peak < width * .25f) return false;
        }
        for (int i = 0; i < 4; i++) {
            int middle = Math.round((staff.rows()[i] + staff.rows()[i + 1]) * .5f);
            for (int y = Math.max(0, middle - radius);
                    y <= Math.min(strength.length - 1, middle + radius);
                    y++) if (strength[y] >= width * .20f) return false;
        }
        return true;
    }

    /**
     * A local strip can land entirely between repeated occlusions and make a broken rule look
     * continuous. Recheck the fitted five rules across the page: four must remain independently
     * traceable, leaving room for one rule to be covered by ordinary notation.
     */
    static int continuousPrintedRules(
            byte[] gray, int width, int height, float bottom, float gap, float slope) {
        int strong = 0, radius = Math.max(1, Math.round(gap * .22f));
        for (int line = 0; line < 5; line++) {
            int columns = 0;
            float base = bottom - line * gap, halfWidth = width * .5f;
            float required = width * .84f;
            for (int x = 0; x < width && columns < required && columns + (width - x) >= required; ) {
                int center = Math.round(base + slope * (x - halfWidth));
                int first = Math.max(0, center - radius), last = Math.min(height - 1, center + radius);
                // A linear prediction that rounds to the same row at both ends stays there.
                if (x <= width - Long.BYTES
                        && Math.round(base + slope * (x + 7 - halfWidth)) == center) {
                    columns += RawStaffRasterSupport.darkColumns(gray, first * width + x,
                            width, last - first + 1);
                    x += Long.BYTES;
                } else {
                    for (int y = first; y <= last; y++)
                        if ((gray[y * width + x] & 255) <= 170) {
                            columns++;
                            break;
                        }
                    x++;
                }
            }
            if (columns >= required) strong++;
        }
        return strong;
    }
}
