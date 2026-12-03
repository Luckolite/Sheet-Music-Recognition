// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

/** Reads the paired curve and digit from a parenthetical fingering crop. */
final class ParentheticalFingeringGlyphs {
    private ParentheticalFingeringGlyphs() {}

    record Box(int left, int top, int right, int bottom) {
        int width() { return right - left + 1; }
        int height() { return bottom - top + 1; }
    }
    record Glyph(Box digit, Box curve, boolean opening, boolean ruleClipped) {}

    static Glyph read(byte[] image, int width, int height, int left, int top, int right, int bottom,
            boolean opening, float floor, float gap, List<MatchedDetachedThreeShape.Reference> references,
            boolean normalized, boolean compactClosingCurve) {
        int flank = Math.round(.9f * gap);
        if (left < flank || right + flank >= width || top < 0 || bottom >= height) return null;
        int stride = right - left + 1, tall = bottom - top + 1;
        if ((long) stride * tall > 16384) return null;
        var copied = new byte[stride * tall];
        var rule = new BitSet(tall);
        for (int y = top; y <= bottom; y++) {
            System.arraycopy(image, y * width + left, copied, (y - top) * stride, stride);
            if (Math.abs(y - floor) > .26f * gap) continue;
            int a = 0, b = 0;
            for (int x = 1; x <= flank; x++) {
                if ((image[y * width + left - x] & 255) < 165) a++;
                if ((image[y * width + right + x] & 255) < 165) b++;
            }
            if (Math.max(a, b) < .65f * flank) continue;
            Arrays.fill(copied, (y - top) * stride, (y - top + 1) * stride, (byte)255);
            rule.set(y - top);
        }
        var cc = RawNumeralComponents.capture(copied, stride, tall, 0, 0, stride - 1, tall - 1, () -> {}, () -> {});
        var curves = new ArrayList<Box>();
        var digits = new ArrayList<Box>();
        boolean clipped = false;
        for (var c : cc.components()) {
            var box = new Box(left + c.left, top + c.top, left + c.right, top + c.bottom);
            int direction = curve(c, stride, gap, rule, compactClosingCurve);
            if (direction == (opening ? 1 : -1)) {
                curves.add(box);
                clipped = c.top > 0 && rule.get(c.top - 1);
            }
            if (box.width() < .50f * gap || box.width() > 1.1f * gap
                    || box.height() < .80f * gap || box.height() > 1.4f * gap || c.size() < box.width() * box.height() * .25f)
                continue;
            var fit = JoinedDigitTemplates.inspect(image, width, height, new BitSet(),
                    box.left(), box.top(), box.right(), box.bottom(), () -> {});
            boolean openLobes = FingeringThreeInk.opening(image, width, null, box.left(), box.top(),
                    box.width(), box.height(), .17f, .46f)
                    && FingeringThreeInk.opening(image, width, null, box.left(), box.top(),
                            box.width(), box.height(), .57f, .83f);
            boolean literal = openLobes && fit != null && fit.scores()[3] >= .62f
                    && fit.scores()[3] >= fit.best() - .10f;
            if (literal || matchesFont(image, width, box, references, normalized)) digits.add(box);
        }
        if (curves.size() != 1 || digits.size() != 1) return null;
        var curve = curves.get(0);
        var digit = digits.get(0);
        int separation = opening ? digit.left() - curve.right() : curve.left() - digit.right();
        if (separation < -1 || separation > .42f * gap
                || curve.bottom() - digit.top() < .7f * digit.height()
                || Math.abs(curve.bottom() - digit.bottom()) > .5f * gap) return null;
        return new Glyph(digit, curve, opening, clipped);
    }

    private static boolean matchesFont(byte[] image, int width, Box box,
            List<MatchedDetachedThreeShape.Reference> references, boolean normalized) {
        var shape = MatchedDetachedThreeShape.vector(image, width, box.left(), box.top(), box.right(), box.bottom());
        float required = Math.max(.84f, JoinedDigitTemplates.maxEightSimilarity(shape) + .12f);
        int matches = 0;
        for (var reference : references) {
            for (var variant : normalized ? reference.normalized() : reference.raw()) {
                float dot = 0;
                for (int i = 0; i < shape.length; i++) dot += shape[i] * variant[i];
                if (dot < required) continue;
                matches++;
                break;
            }
        }
        return matches >= 2;
    }

    static int curve(RawNumeralComponents.Component c, int stride, float gap, BitSet rule,
            boolean compactClosingCurve) {
        int width = c.right - c.left + 1, height = c.bottom - c.top + 1;
        if (width < .25f * gap || width > .72f * gap || c.size() < height * 1.7f
                || c.size() > width * height * .65f) return 0;
        int[] columns = new int[3 * width];
        int[] counts = new int[3];
        for (int i = 0; i < c.size(); i++) {
            int pixel = c.pixel(i);
            float fraction = (pixel / stride - c.top) / (float) height;
            int band;
            if (fraction < .25f) band = 0;
            else if (fraction >= .38f && fraction < .62f) band = 1;
            else if (fraction >= .75f) band = 2;
            else continue;
            columns[band * width + pixel % stride - c.left]++;
            counts[band]++;
        }
        if (counts[0] == 0 || counts[1] == 0 || counts[2] == 0) return 0;
        float upper = median(columns, 0, width, counts[0], c.left);
        float middle = median(columns, width, width, counts[1], c.left);
        float lower = median(columns, 2 * width, width, counts[2], c.left);
        float bend = (upper + lower) * .5f - middle;
        if (height >= 1.35f * gap && height <= 2.7f * gap) {
            if (bend >= .10f * gap) return 1;
            if (bend <= -.10f * gap) return -1;
        }
        if (compactClosingCurve && height >= 1.26f * gap && height < 1.35f * gap && bend <= -.10f * gap)
            return -1;
        if (height >= 1.15f * gap && height < 1.35f * gap && bend >= .08f * gap
                && c.top > 0 && rule.get(c.top - 1)) return 1;
        return 0;
    }

    private static float median(int[] columns, int start, int width, int count, int left) {
        int low = (count - 1) / 2, high = count / 2;
        int first = 0, sum = 0;
        for (int x = 0; x < width; x++) {
            int next = sum + columns[start + x];
            if (sum <= low && low < next) first = left + x;
            if (high < next) return (first + left + x) * .5f;
            sum = next;
        }
        throw new IllegalStateException("Fingering column counts diverged");
    }
}
