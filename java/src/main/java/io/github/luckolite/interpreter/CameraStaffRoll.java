// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Rectifies in-plane rotation when a crop removes the paper boundaries. */
final class CameraStaffRoll {
    private CameraStaffRoll() {}

    static CameraPerspective detect(byte[] labels, byte[] gray, int width, int height) {
        if (labels == null || gray == null || width < 128 || height < 128
                || (long) width * height != labels.length || gray.length != labels.length) return null;
        float slope = OmrMeasurePostProcessor.estimateCroppedRoll(labels, width, height);
        if (Math.abs(slope) < .155f) return null;

        double cosine = 1 / Math.sqrt(1 + slope * slope), sine = slope * cosine;
        double centerX = width * .5, centerY = height * .5;
        double left = width, right = -width, top = height, bottom = -height;
        int leftStaff = 0, rightStaff = 0, leftPrinted = 0, rightPrinted = 0;
        for (int y = 0; y < height; y++) {
            double dy = y + .5 - centerY;
            for (int x = 0; x < width; x++) {
                int i = y * width + x;
                byte label = labels[i];
                if (label == 0) continue;
                double dx = x + .5 - centerX;
                double u = cosine * dx + sine * dy, v = cosine * dy - sine * dx;
                left = Math.min(left, u);
                right = Math.max(right, u);
                top = Math.min(top, v);
                bottom = Math.max(bottom, v);
                if (label == OmrMeasurePostProcessor.STAFF) {
                    boolean printed = (gray[i] & 255) <= 185;
                    if (u < 0) {
                        leftStaff++;
                        if (printed) leftPrinted++;
                    } else {
                        rightStaff++;
                        if (printed) rightPrinted++;
                    }
                }
            }
        }
        // A steep label alias cannot authorize a source transform without real ink on both sides.
        if (leftStaff == 0 || rightStaff == 0 || leftPrinted < leftStaff * .45
                || rightPrinted < rightStaff * .45 || right - left < width * .55
                || bottom - top < Math.min(width, height) * .12) return null;

        double pad = Math.max(4, Math.min(width, height) * .015);
        for (double margin : new double[] {pad, 1}) {
            double l = left - margin, r = right + margin, t = top - margin, b = bottom + margin;
            var frame = CameraPerspective.fromRollCorners(
                    source(l, t, cosine, sine, centerX, centerY),
                    source(r, t, cosine, sine, centerX, centerY),
                    source(r, b, cosine, sine, centerX, centerY),
                    source(l, b, cosine, sine, centerX, centerY),
                    (int) Math.round(width * (b - t) / (r - l)));
            if (frame != null) return frame;
        }
        return null;
    }

    private static CameraPerspective.Point source(
            double u, double v, double cosine, double sine, double centerX, double centerY) {
        return new CameraPerspective.Point(
                (cosine * u - sine * v + centerX) / (2 * centerX),
                (sine * u + cosine * v + centerY) / (2 * centerY));
    }
}
