// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** An isolated ink component spanning two physical heads, on the requested side. */
final class DetachedPrintedBow {
    private DetachedPrintedBow() {}

    static PrintedSlurContours.Bow above(byte[] gray, int width, int height, StaffPitchTrack track,
            float leftX, float leftY, float rightX, float rightY, float gap) {
        if (rightX - leftX < gap * 1.3f || rightX - leftX > gap * 6f) return null;
        float upperHead = Math.min(leftY, rightY);
        return fit(gray, width, height, track, leftX, leftY, rightX, rightY, gap, -1,
                Math.round(leftX - gap * .55f), Math.round(upperHead - gap * 2.75f),
                Math.round(rightX + gap * .55f), Math.round(upperHead - gap * .30f), 130);
    }

    static PrintedSlurContours.Bow aboveShortGrace(byte[] gray, int width, int height,
            StaffPitchTrack track, float startX, float startY, float endX, float endY, float gap) {
        if (endX - startX < gap * 1.25f || endX - startX > gap * 3f) return null;
        float upperHead = Math.min(startY, endY);
        int left = Math.round(startX - gap * .55f);
        int top = Math.round(upperHead - gap * 2.75f);
        int right = Math.round(endX + gap * .55f);
        int bottom = Math.round(upperHead + gap * .15f);
        var bow = fit(gray, width, height, track, startX, startY, endX, endY, gap, -1,
                left, top, right, bottom, 100);
        return bow != null ? bow : fit(gray, width, height, track, startX, startY, endX, endY, gap, -1,
                left, top, right, bottom, 75);
    }

    private static PrintedSlurContours.Bow fit(byte[] gray, int width, int height, StaffPitchTrack track,
            float startX, float startY, float endX, float endY, float gap, int side,
            int left, int top, int right, int bottom, int threshold) {
        if (track == null || !track.verifiedAt(startX) || !track.verifiedAt(endX)
                || left < 0 || right >= width || top < 0 || bottom >= height
                || left >= right || top >= bottom) return null;
        var window = RawNumeralComponents.captureLongWindow(gray, width, height, left, top, right, bottom, threshold);
        PrintedSlurContours.Bow selected = null;
        for (var ink : window.components()) {
            if (Math.abs(ink.left - startX) > .45f * gap || Math.abs(ink.right - endX) > .45f * gap
                    || ink.top <= top || ink.bottom >= bottom || ink.left <= left || ink.right >= right) continue;
            int span = ink.right - ink.left + 1;
            int[] first = new int[span], last = new int[span], count = new int[span];
            Arrays.fill(first, Integer.MAX_VALUE);
            for (int i = 0; i < ink.size(); i++) {
                int pixel = ink.pixel(i), y = pixel / width, x = pixel % width - ink.left;
                first[x] = Math.min(first[x], y);
                last[x] = Math.max(last[x], y);
                count[x]++;
            }
            var runs = new ArrayList<PrintedSlurContours.ForeignRun>();
            for (int x = 0; x < span; x++) {
                if (count[x] == 0 || count[x] != last[x] - first[x] + 1
                        || count[x] > gap * .47f) break;
                runs.add(new PrintedSlurContours.ForeignRun(ink.left + x,
                        List.of(new PrintedSlurContours.RawBand(first[x], last[x]))));
            }
            if (runs.size() != span) continue;
            var bow = PrintedSlurContours.fitPixelCells(runs, track);
            if (bow == null || bow.above() != (side < 0)) continue;
            float startClear = side * (bow.start().y() - startY);
            float endClear = side * (bow.end().y() - endY);
            if (startClear < gap * .30f || startClear > gap * 2.3f
                    || endClear < gap * .30f || endClear > gap * 2.3f) continue;
            if (selected != null) return null;
            selected = bow;
        }
        return selected;
    }

}
