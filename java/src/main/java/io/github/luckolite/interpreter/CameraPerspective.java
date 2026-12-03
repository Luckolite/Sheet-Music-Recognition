// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Objects;

/** Rectifies a proved strongly foreshortened portrait sheet and tracks its source frame. */
final class CameraPerspective {
    private static final double PORTRAIT_HEIGHT = 11.0 / 8.5;
    private static final long MAX_PIXELS = 20_000_000;
    private final double a, b, c, d, e, f, g, h;
    private final int rollHeight;

    record Point(double x, double y) {}

    record Rasters(byte[] labels, byte[] gray, byte[] corrected, int width, int height) {}

    private record Box(float left, float top, float right, float bottom) {}

    private CameraPerspective(Point tl, Point tr, Point br, Point bl, int rollHeight) {
        this.rollHeight = rollHeight;
        double dx1 = tr.x - br.x, dx2 = bl.x - br.x, dx3 = tl.x - tr.x + br.x - bl.x;
        double dy1 = tr.y - br.y, dy2 = bl.y - br.y, dy3 = tl.y - tr.y + br.y - bl.y;
        double divisor = dx1 * dy2 - dx2 * dy1;
        g = (dx3 * dy2 - dx2 * dy3) / divisor;
        h = (dx1 * dy3 - dx3 * dy1) / divisor;
        a = tr.x - tl.x + g * tr.x;
        b = bl.x - tl.x + h * bl.x;
        c = tl.x;
        d = tr.y - tl.y + g * tr.y;
        e = bl.y - tl.y + h * bl.y;
        f = tl.y;
    }

    static CameraPerspective fromCorners(Point tl, Point tr, Point br, Point bl, boolean sideTilt) {
        double top = tr.x - tl.x, bottom = br.x - bl.x;
        double left = bl.y - tl.y, right = br.y - tr.y;
        if (Math.min(top, bottom) < .40 || Math.min(left, right) < .48) return null;
        double near = sideTilt ? Math.max(left, right) : Math.max(top, bottom);
        double far = sideTilt ? Math.min(left, right) : Math.min(top, bottom);
        double longOther = sideTilt ? Math.max(top, bottom) : Math.max(left, right);
        double shortOther = sideTilt ? Math.min(top, bottom) : Math.min(left, right);
        if (far > .82 * near || longOther > 1.45 * shortOther) return null;
        return checkedCorners(tl, tr, br, bl);
    }

    static CameraPerspective fromObliqueCorners(Point tl, Point tr, Point br, Point bl,
            double frameAspect) {
        return fromObliqueCorners(tl, tr, br, bl, frameAspect, .48);
    }

    static CameraPerspective fromObliqueCorners(Point tl, Point tr, Point br, Point bl,
            double frameAspect, double minimumVisibleHeight) {
        return fromObliqueCorners(tl, tr, br, bl, frameAspect, minimumVisibleHeight, false);
    }

    static CameraPerspective fromObliqueCorners(Point tl, Point tr, Point br, Point bl,
            double frameAspect, double minimumVisibleHeight, boolean transposedEdge) {
        return fromObliqueCorners(tl, tr, br, bl, frameAspect, .40, minimumVisibleHeight, transposedEdge);
    }

    static CameraPerspective fromObliqueCorners(Point tl, Point tr, Point br, Point bl,
            double frameAspect, double minimumVisibleWidth, double minimumVisibleHeight, boolean transposedEdge) {
        double top = tr.x - tl.x, bottom = br.x - bl.x;
        double left = bl.y - tl.y, right = br.y - tr.y;
        if (!(Math.min(top, bottom) > 0 && Math.min(left, right) > 0)) return null;
        // An oblique edge can have a small projection even when its visible span
        // is long. Convert the perpendicular components to the same pixel units.
        double topLength = Math.hypot(top, (tr.y - tl.y) * frameAspect);
        double bottomLength = Math.hypot(bottom, (br.y - bl.y) * frameAspect);
        double leftLength = Math.hypot(left, (bl.x - tl.x) / frameAspect);
        double rightLength = Math.hypot(right, (br.x - tr.x) / frameAspect);
        if (Math.min(topLength, bottomLength) < minimumVisibleWidth
                || Math.min(leftLength, rightLength) < minimumVisibleHeight) return null;
        double widthRatio = Math.min(top, bottom) / Math.max(top, bottom);
        double heightRatio = Math.min(left, right) / Math.max(left, right);
        if (widthRatio < (transposedEdge ? .53 : .62) || heightRatio < .62) return null;
        // Camera roll can hide a real near/far length difference in the axis projections.
        double horizontalLengthRatio = Math.min(topLength, bottomLength) / Math.max(topLength, bottomLength);
        // Only a separately witnessed, near-equal physical edge can offset its foreshortened projection.
        if (transposedEdge && horizontalLengthRatio < .83) return null;
        double verticalLengthRatio = Math.min(leftLength, rightLength) / Math.max(leftLength, rightLength);
        if (Math.min(widthRatio, heightRatio) > .87
                && Math.min(horizontalLengthRatio, verticalLengthRatio) > .87) return null;
        return checkedCorners(tl, tr, br, bl);
    }

    static CameraPerspective fromRollCorners(Point tl, Point tr, Point br, Point bl, int outputHeight) {
        if (outputHeight < 1) return null;
        return checkedCorners(tl, tr, br, bl, outputHeight);
    }

    static CameraPerspective checkedCorners(Point tl, Point tr, Point br, Point bl) {
        return checkedCorners(tl, tr, br, bl, 0);
    }

    private static CameraPerspective checkedCorners(Point tl, Point tr, Point br, Point bl, int rollHeight) {
        Point[] corners = {tl, tr, br, bl};
        for (int i = 0; i < corners.length; i++) {
            Point a = corners[i], b = corners[(i + 1) % 4], c = corners[(i + 2) % 4];
            if (!(a.x >= -.02 && a.x <= 1.02 && a.y >= 0 && a.y <= 1)
                    || !((b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x) > 0)) return null;
        }
        return new CameraPerspective(tl, tr, br, bl, rollHeight);
    }

    Point source(double x, double y) {
        double w = g * x + h * y + 1;
        return new Point((a * x + b * y + c) / w, (d * x + e * y + f) / w);
    }

    Point analysis(double x, double y) {
        double ax = a - x * g, bx = b - x * h, ay = d - y * g, by = e - y * h;
        double dx = x - c, dy = y - f, divisor = ax * by - bx * ay;
        return new Point((dx * by - bx * dy) / divisor, (ax * dy - dx * ay) / divisor);
    }

    SheetInterpreter.Annotations rectify(SheetInterpreter.Annotations annotations) {
        if (annotations == SheetInterpreter.Annotations.EMPTY) return annotations;
        return new SheetInterpreter.Annotations(
                annotations.measureNumbers().stream().map(this::number).filter(Objects::nonNull).toList(),
                annotations.tempoNumbers().stream().map(this::number).filter(Objects::nonNull).toList(),
                annotations.restCounts().stream().map(this::number).filter(Objects::nonNull).toList(),
                annotations.words().stream().map(this::word).filter(Objects::nonNull).toList(),
                annotations.meters(),
                annotations.tabWords().stream().map(this::word).filter(Objects::nonNull).toList());
    }

    private SheetInterpreter.NumberToken number(SheetInterpreter.NumberToken token) {
        Box box = analysisBox(token.left(), token.top(), token.right(), token.bottom());
        if (box == null) return null;
        float glyphLeft = unit(analysis(token.annotationLeft(), (token.top() + token.bottom()) / 2).x);
        return new SheetInterpreter.NumberToken(token.value(), box.left, box.top, box.right, box.bottom, glyphLeft);
    }

    private SheetInterpreter.Word word(SheetInterpreter.Word token) {
        Box box = analysisBox(token.left(), token.top(), token.right(), token.bottom());
        return box == null ? null : new SheetInterpreter.Word(token.text(), box.left, box.top, box.right,
                box.bottom, token.admission());
    }

    private Box analysisBox(double left, double top, double right, double bottom) {
        Point center = analysis((left + right) / 2, (top + bottom) / 2);
        if (!(center.x >= 0 && center.x <= 1 && center.y >= 0 && center.y <= 1)) return null;
        Point tl = analysis(left, top), tr = analysis(right, top);
        Point bl = analysis(left, bottom), br = analysis(right, bottom);
        float mappedLeft = unit(Math.min(Math.min(tl.x, tr.x), Math.min(bl.x, br.x)));
        float mappedRight = unit(Math.max(Math.max(tl.x, tr.x), Math.max(bl.x, br.x)));
        float mappedTop = unit(Math.min(Math.min(tl.y, tr.y), Math.min(bl.y, br.y)));
        float mappedBottom = unit(Math.max(Math.max(tl.y, tr.y), Math.max(bl.y, br.y)));
        if (!(mappedLeft < mappedRight && mappedTop < mappedBottom)) return null;
        return new Box(mappedLeft, mappedTop, mappedRight, mappedBottom);
    }

    private static float unit(double value) {
        return (float) Math.min(1, Math.max(0, value));
    }

    Rasters rectify(byte[] labels, byte[] gray, byte[] corrected, int width, int height) {
        int outputHeight = rollHeight > 0 ? rollHeight : (int) Math.round(width * PORTRAIT_HEIGHT);
        if (width <= 0 || height <= 0 || (long) width * outputHeight > MAX_PIXELS
                || gray.length != (long) width * height || labels.length != gray.length
                || corrected.length != gray.length) return null;
        int length = width * outputHeight;
        byte[] rectLabels = new byte[length], rectGray = new byte[length];
        byte[] rectCorrected = corrected == gray ? rectGray : new byte[length];
        for (int y = 0; y < outputHeight; y++) {
            double v = (y + .5) / outputHeight;
            for (int x = 0, i = y * width; x < width; x++, i++) {
                double u = (x + .5) / width;
                double w = g * u + h * v + 1;
                double px = (a * u + b * v + c) / w * width - .5;
                double py = (d * u + e * v + f) / w * height - .5;
                int nx = (int) Math.floor(px + .5), ny = (int) Math.floor(py + .5);
                rectLabels[i] = nx < 0 || nx >= width || ny < 0 || ny >= height ? 0 : labels[ny * width + nx];
                rectGray[i] = interpolate(gray, width, height, px, py);
                if (rectCorrected != rectGray) rectCorrected[i] = interpolate(corrected, width, height, px, py);
            }
        }
        return new Rasters(rectLabels, rectGray, rectCorrected, width, outputHeight);
    }

    private static byte interpolate(byte[] raster, int width, int height, double x, double y) {
        if (x < 0 || x > width - 1 || y < 0 || y > height - 1) {
            // Source pixels cover half a pixel beyond their centers. Agree with nearest-label
            // sampling at the crop instead of erasing ink within the physical source bounds.
            if (x < -.5 || x >= width - .5 || y < -.5 || y >= height - .5) return (byte) 255;
            x = Math.max(0, Math.min(width - 1, x));
            y = Math.max(0, Math.min(height - 1, y));
        }
        int left = (int) x, top = (int) y;
        int right = Math.min(width - 1, left + 1), bottom = Math.min(height - 1, top + 1);
        double fraction = x - left;
        double a = (raster[top * width + left] & 255) * (1 - fraction) + (raster[top * width + right] & 255) * fraction;
        double b = (raster[bottom * width + left] & 255) * (1 - fraction) + (raster[bottom * width + right] & 255) * fraction;
        return (byte) Math.round(a + (b - a) * (y - top));
    }
}
