// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** Printed extension geometry only; callers must prove direction and musical ownership. */
final class PrintedDashChains {
    record Run(float left, float right, float y, int dashes) {}

    record Spacing(float maximumGap, int minimumCount, double maximumVariation) {}

    @FunctionalInterface
    interface MarkShape {
        boolean accepts(int width, int height, int ink);
    }

    private static final List<Spacing> DASH_SPACING =
            List.of(new Spacing(1.5f, 8, .45), new Spacing(4f, 4, .15));

    private record Mark(int left, int right, int top, int bottom) {
        float y() {
            return (top + bottom) * .5f;
        }
    }

    static List<Run> detect(byte[] gray, int width, int height, float gap) {
        return detect(gray, width, height, gap, false);
    }

    static List<Run> detect(byte[] gray, int width, int height, float gap, boolean roundThickness) {
        double thickness = roundThickness ? Math.ceil(gap * .2f) : gap * .2f;
        return detect(gray, width, height, gap,
                (w, h, ink) -> w >= 2 && w <= gap * 1.4f
                        && h <= Math.max(3, thickness) && w >= 2 * h && ink >= w * .65f,
                DASH_SPACING);
    }

    static List<Run> detect(
            byte[] gray, int width, int height, float gap, MarkShape shape, List<Spacing> spacing) {
        if (gray == null
                || width < 1
                || height < 1
                || (long) width * height != gray.length
                || !Float.isFinite(gap)
                || gap < 4) return List.of();

        var marks = new ArrayList<Mark>();
        new PrintedInkComponents().scan(gray, width, 0, 0, width, height, 164,
                (left, top, right, bottom, ink) -> {
                    if (shape.accepts(right - left, bottom - top, ink))
                        marks.add(new Mark(left, right - 1, top, bottom - 1));
                    return true;
                });

        marks.sort(Comparator.comparingDouble(Mark::y));
        var result = new ArrayList<Run>();
        var row = new ArrayList<Mark>();
        float rowY = 0;
        for (var mark : marks) {
            if (!row.isEmpty() && mark.y() - rowY > Math.max(2, gap * .15f)) {
                collect(row, gap, width, height, result, spacing);
                row.clear();
            }
            if (row.isEmpty()) rowY = mark.y();
            row.add(mark);
        }
        collect(row, gap, width, height, result, spacing);
        return List.copyOf(result);
    }

    private static void collect(
            List<Mark> row, float gap, int width, int height, List<Run> out, List<Spacing> spacing) {
        row.sort(Comparator.comparingInt(Mark::left));
        for (var pass : spacing)
            collectSorted(row, gap, width, height, out, pass);
    }

    /** Sparse extension dashes need tighter spacing consistency than dense chains. */
    private static void collectSorted(
            List<Mark> row,
            float gap,
            int width,
            int height,
            List<Run> out,
            Spacing spacing) {
        int start = 0;
        for (int i = 1; i <= row.size(); i++) {
            if (i != row.size() && row.get(i).left() - row.get(i - 1).right() <= gap * spacing.maximumGap())
                continue;
            int count = i - start;
            if (count >= spacing.minimumCount()) {
                var first = row.get(start);
                var last = row.get(i - 1);
                double mean = (last.left() - first.left()) / (double) (count - 1),
                        variance = 0,
                        y = 0;
                for (int j = start; j < i; j++) {
                    y += row.get(j).y();
                    if (j > start) {
                        double d = row.get(j).left() - row.get(j - 1).left() - mean;
                        variance += d * d;
                    }
                }
                if (mean > 0
                        && last.right() - first.left() >= gap * 8
                        && Math.sqrt(variance / (count - 1)) / mean <= spacing.maximumVariation()) {
                    var run =
                            new Run(
                                    first.left() / (float) width,
                                    (last.right() + 1f) / width,
                                    (float) (y / count / height),
                                    count);
                    if (!out.contains(run)) out.add(run);
                }
            }
            start = i;
        }
    }
}
