// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** A bowed page with independently supported upper, lower and side boundaries. */
final class CameraCurvedPaper {
    private static final int SAMPLES = 25;
    private static final int MIN_SUPPORT = 17;
    private static final double EDGE_ERROR = .007;
    private static final double MARGIN = .012;
    private final Curve top, bottom, left, right;

    private record Sample(double x, double y) {}
    record Curve(double quadratic, double slope, double center) {
        double at(double x) { return center + x * (slope + x * quadratic); }
        double shift(double x) { return x * (slope + x * quadratic); }
    }

    private CameraCurvedPaper(Curve top, Curve bottom, Curve left, Curve right) {
        this.top = top;
        this.bottom = bottom;
        this.left = left;
        this.right = right;
    }

    static CameraCurvedPaper detect(byte[] gray, int width, int height) {
        if (width < 512 || height < 512 || height < width * 1.15
                || gray.length != (long) width * height) return null;
        Curve top = edge(gray, width, height, false, false);
        if (top == null || top.quadratic < .17 || Math.abs(top.slope / top.quadratic) >= .29) return null;
        Curve bottom = edge(gray, width, height, false, true);
        if (bottom == null || bottom.quadratic > -.17
                || Math.abs(bottom.slope / bottom.quadratic) >= .29) return null;
        double bodyHeight = bottom.center - top.center;
        double bend = Math.min(top.quadratic, -bottom.quadratic);
        if (bodyHeight <= .60 || bodyHeight >= .98
                || Math.max(top.quadratic, -bottom.quadratic) >= 2.4 * bend) return null;
        // The top and bottom shifts make a concave vertical scale, so its minimum is at an edge.
        if (bottom.at(-.5) - top.at(-.5) < bodyHeight * .55
                || bottom.at(.5) - top.at(.5) < bodyHeight * .55) return null;
        Curve left = edge(gray, width, height, true, false);
        Curve right = edge(gray, width, height, true, true);
        if (!straightSide(left, .01, .25) || !straightSide(right, .75, .99)) return null;
        return new CameraCurvedPaper(top, bottom, left, right);
    }

    private static boolean straightSide(Curve edge, double minimum, double maximum) {
        return edge != null && minimum < edge.center && edge.center < maximum
                && Math.abs(edge.quadratic) <= .12 && Math.abs(edge.slope) <= .12;
    }

    private static Curve edge(byte[] gray, int width, int height, boolean transpose, boolean reverse) {
        int span = transpose ? height : width, axis = transpose ? width : height;
        int depth = (int) Math.round(axis * .24);
        int radius = Math.max(5, (int) Math.round(axis * .006));
        int half = Math.max(4, (int) Math.round(span * .006));
        var samples = new ArrayList<Sample>();
        var sums = new int[depth + 1];
        for (int step = 0; step < SAMPLES; step++) {
            double position = .19 + .62 * step / (SAMPLES - 1);
            int column = (int) Math.round(span * position);
            for (int index = 0; index < depth; index++) {
                int row = reverse ? axis - 1 - index : index;
                int base = transpose ? row + (column - half) * width : row * width + column - half;
                int stride = transpose ? width : 1;
                int end = base + 2 * half * stride;
                int total = 0;
                for (int offset = base; offset < end; offset += stride) total += gray[offset] & 255;
                sums[index + 1] = sums[index] + total;
            }
            int best = 0, minimum = 21 * 2 * half * radius;
            for (int index = radius; index < depth - radius; index++) {
                int contrast = sums[index + radius] - 2 * sums[index] + sums[index - radius];
                if (contrast >= minimum && (best == 0 || contrast > minimum)) {
                    best = index;
                    minimum = contrast;
                }
            }
            if (best != 0) {
                double fixed = best / (double) axis;
                samples.add(new Sample(position - .5, reverse ? 1 - fixed : fixed));
            }
        }
        return fit(samples);
    }

    private static Curve fit(List<Sample> samples) {
        if (samples.size() < MIN_SUPPORT) return null;
        List<Sample> best = List.of();
        double bestError = Double.POSITIVE_INFINITY;
        for (int first = 0; first < samples.size() - 12; first += 2)
            for (int last = first + 12; last < samples.size(); last += 2) {
                Curve trial = through(samples.get(first), samples.get((first + last) / 2), samples.get(last));
                List<Sample> inliers = new ArrayList<>();
                double error = 0;
                for (Sample sample : samples) {
                    double distance = Math.abs(trial.at(sample.x) - sample.y);
                    if (distance <= EDGE_ERROR) {
                        inliers.add(sample);
                        error += distance;
                    }
                }
                if (inliers.size() > best.size() || inliers.size() == best.size() && error < bestError) {
                    best = inliers;
                    bestError = error;
                }
            }
        if (best.size() < MIN_SUPPORT || best.get(best.size() - 1).x - best.get(0).x < .46) return null;
        return leastSquares(best);
    }

    private static Curve through(Sample a, Sample b, Sample c) {
        double ab = (b.y - a.y) / (b.x - a.x);
        double bc = (c.y - b.y) / (c.x - b.x);
        double bend = (bc - ab) / (c.x - a.x);
        double slope = ab - bend * (a.x + b.x);
        return new Curve(bend, slope, a.y - a.x * (slope + a.x * bend));
    }

    private static Curve leastSquares(List<Sample> samples) {
        double sx = 0, sxx = 0, sxxx = 0, sxxxx = 0, sy = 0, sxy = 0, sxxy = 0;
        double n = samples.size();
        for (Sample sample : samples) {
            double x = sample.x, xx = x * x;
            sx += x;
            sxx += xx;
            sxxx += xx * x;
            sxxxx += xx * xx;
            sy += sample.y;
            sxy += x * sample.y;
            sxxy += xx * sample.y;
        }
        double u = sxx * n - sx * sx;
        double v = sxxx * n - sxx * sx;
        double w = sxxxx * n - sxx * sxx;
        double by = sxy * n - sx * sy;
        double ay = sxxy * n - sxx * sy;
        double determinant = u * w - v * v;
        double bend = (u * ay - v * by) / determinant;
        double slope = (w * by - v * ay) / determinant;
        return new Curve(bend, slope, (sy - bend * sxx - slope * sx) / n);
    }

    boolean contains(double x, double y) {
        return left.at(y - .5) - MARGIN <= x && x <= right.at(y - .5) + MARGIN
                && top.at(x - .5) - MARGIN <= y && y <= bottom.at(x - .5) + MARGIN;
    }

    void maskOutside(byte[] labels, byte[] gray, byte[] corrected, int width, int height) {
        double[] topY = new double[width], bottomY = new double[width];
        for (int x = 0; x < width; x++) {
            double position = (x + .5) / width - .5;
            topY[x] = top.at(position) - MARGIN;
            bottomY[x] = bottom.at(position) + MARGIN;
        }
        for (int y = 0; y < height; y++) {
            double position = (y + .5) / height;
            int first = (int) Math.ceil((left.at(position - .5) - MARGIN) * width - .5);
            int last = (int) Math.floor((right.at(position - .5) + MARGIN) * width - .5);
            for (int x = 0, row = y * width; x < width; x++)
                if (x < first || x > last || position < topY[x] || position > bottomY[x]) {
                    labels[row + x] = 0;
                    gray[row + x] = (byte) 255;
                    if (corrected != null) corrected[row + x] = (byte) 255;
                }
        }
    }

    CameraPerspective.Rasters rectify(byte[] labels, byte[] gray, byte[] corrected, int width, int height) {
        if (width < 2 || height < 2 || gray.length != (long) width * height
                || labels.length != gray.length || corrected.length != gray.length) return null;
        byte[] cleanedLabels = labels.clone(), cleanedGray = gray.clone();
        byte[] cleanedCorrected = corrected == gray ? cleanedGray : corrected.clone();
        maskOutside(cleanedLabels, cleanedGray, cleanedCorrected, width, height);
        byte[] analysisLabels = new byte[labels.length], analysisGray = new byte[gray.length];
        byte[] analysisCorrected = corrected == gray ? analysisGray : new byte[corrected.length];
        double[] offset = new double[width], scale = new double[width];
        for (int x = 0; x < width; x++) {
            double unitX = x / (double) (width - 1);
            double atTop = sourceY(unitX, 0);
            offset[x] = atTop * (height - 1);
            scale[x] = sourceY(unitX, 1) - atTop;
        }
        for (int y = 0; y < height; y++)
            for (int x = 0, i = y * width; x < width; x++, i++) {
                double pixel = y * scale[x] + offset[x];
                int nearest = (int) Math.rint(pixel);
                analysisLabels[i] = nearest < 0 || nearest >= height ? 0 : cleanedLabels[nearest * width + x];
                analysisGray[i] = interpolate(cleanedGray, width, height, x, pixel);
                if (analysisCorrected != analysisGray)
                    analysisCorrected[i] = interpolate(cleanedCorrected, width, height, x, pixel);
            }
        return new CameraPerspective.Rasters(analysisLabels, analysisGray, analysisCorrected, width, height);
    }

    private static byte interpolate(byte[] raster, int width, int height, int x, double pixel) {
        int row = (int) Math.floor(pixel);
        double fraction = pixel - row;
        int above = row < 0 || row >= height ? 255 : raster[row * width + x] & 255;
        int below = row + 1 < 0 || row + 1 >= height ? 255 : raster[(row + 1) * width + x] & 255;
        return (byte) Math.round(above + fraction * (below - above));
    }

    SheetInterpreter.Annotations rectify(SheetInterpreter.Annotations input) {
        return new SheetInterpreter.Annotations(
                numbers(input.measureNumbers()), numbers(input.tempoNumbers()), numbers(input.restCounts()),
                words(input.words()), input.meters(), words(input.tabWords()));
    }

    private List<SheetInterpreter.NumberToken> numbers(List<SheetInterpreter.NumberToken> tokens) {
        var result = new ArrayList<SheetInterpreter.NumberToken>();
        for (var token : tokens)
            if (contains((token.left() + token.right()) / 2, (token.top() + token.bottom()) / 2))
                result.add(new SheetInterpreter.NumberToken(token.value(), token.left(),
                        upperAnalysisY(token.left(), token.right(), token.top()), token.right(),
                        lowerAnalysisY(token.left(), token.right(), token.bottom()), token.annotationLeft()));
        return List.copyOf(result);
    }

    private List<SheetInterpreter.Word> words(List<SheetInterpreter.Word> tokens) {
        var result = new ArrayList<SheetInterpreter.Word>();
        for (var token : tokens)
            if (contains((token.left() + token.right()) / 2, (token.top() + token.bottom()) / 2))
                result.add(new SheetInterpreter.Word(token.text(), token.left(),
                        upperAnalysisY(token.left(), token.right(), token.top()), token.right(),
                        lowerAnalysisY(token.left(), token.right(), token.bottom()), token.admission()));
        return List.copyOf(result);
    }

    private float upperAnalysisY(double left, double right, double y) {
        return (float) unit(analysisYBound(left, right, y, true));
    }

    private float lowerAnalysisY(double left, double right, double y) {
        return (float) unit(analysisYBound(left, right, y, false));
    }

    private double analysisYBound(double left, double right, double y, boolean upper) {
        double a = analysisY(left, y), b = analysisY(right, y);
        double bound = upper ? Math.min(a, b) : Math.max(a, b);
        // In centered x, the inverse is (n0 + n1*x + n2*x²) / (d0 + d1*x + d2*x²).
        // Its derivative has the following quadratic numerator; the cubic terms cancel.
        double d0 = bottom.center - top.center;
        double d1 = bottom.slope - top.slope, d2 = bottom.quadratic - top.quadratic;
        double n0 = y * d0;
        double n1 = top.center * bottom.slope - bottom.center * top.slope;
        double n2 = top.center * bottom.quadratic - bottom.center * top.quadratic;
        double quadratic = n2 * d1 - n1 * d2;
        double linear = 2 * (n2 * d0 - n0 * d2);
        double constant = n1 * d0 - n0 * d1;
        if (Math.abs(quadratic) < 1e-12)
            return Math.abs(linear) < 1e-12 ? bound
                    : includeAnalysisExtremum(left, right, y, upper, bound, -constant / linear);
        double discriminant = linear * linear - 4 * quadratic * constant;
        if (discriminant < 0) return bound;
        double root = -.5 * (linear + Math.copySign(Math.sqrt(discriminant), linear));
        bound = includeAnalysisExtremum(left, right, y, upper, bound, root / quadratic);
        return root == 0 ? bound : includeAnalysisExtremum(left, right, y, upper, bound, constant / root);
    }

    private double includeAnalysisExtremum(double left, double right, double y, boolean upper,
            double bound, double centeredX) {
        double x = centeredX + .5;
        if (!(left < x && x < right)) return bound;
        double inner = analysisY(x, y);
        return upper ? Math.min(bound, inner) : Math.max(bound, inner);
    }

    private double analysisY(double x, double y) {
        double atTop = sourceY(x, 0);
        return (y - atTop) / (sourceY(x, 1) - atTop);
    }

    CameraPerspective.Point source(double x, double y) {
        return new CameraPerspective.Point(x, sourceY(x, y));
    }

    private double sourceY(double x, double y) {
        double t = top.shift(x - .5), b = bottom.shift(x - .5);
        return y + (t * (bottom.center - y) + b * (y - top.center)) / (bottom.center - top.center);
    }

    MeasureRegion sourceRegion(MeasureRegion region) {
        float sourceTop = (float) unit(yBound(region.left(), region.right(), region.top(), true));
        float sourceBottom = (float) unit(yBound(region.left(), region.right(), region.bottom(), false));
        return new MeasureRegion(region.left(), region.right(), sourceTop, sourceBottom, region.cadenceQuarterBeats());
    }

    private double yBound(double left, double right, double y, boolean upper) {
        double yLeft = sourceY(left, y), yRight = sourceY(right, y);
        double bend = top.quadratic * (bottom.center - y) + bottom.quadratic * (y - top.center);
        double slope = top.slope * (bottom.center - y) + bottom.slope * (y - top.center);
        double vertex = .5 - slope / (2 * bend);
        double inner = left < vertex && vertex < right ? sourceY(vertex, y) : yLeft;
        return upper ? Math.min(Math.min(yLeft, yRight), inner) : Math.max(Math.max(yLeft, yRight), inner);
    }

    List<Curve> verticalCurves() {
        return List.of(top, bottom);
    }

    private static double unit(double value) {
        return Math.min(1, Math.max(0, value));
    }
}
