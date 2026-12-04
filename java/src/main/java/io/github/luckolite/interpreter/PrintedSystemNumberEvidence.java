// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.PrintedSystemNumberOcr.Crop;
import io.github.luckolite.interpreter.PrintedSystemNumberOcr.Raster;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Raster geometry and repeated-reading agreement for printed system numbers. */
abstract class PrintedSystemNumberEvidence {
    /**
     * Recover one complete raw-ink component clipped at the left crop edge.
     * Strict <145 matches existing global symbol-component semantics. This
     * changes only crop bounds; OCR thresholds, image samples, and readings stay fixed.
     */
    static Crop includeCompleteLeftInk(
            byte[] gray, int width, int height, Crop crop, float staffGap) {
        if (staffGap <= 0) return crop;
        int cropLeft = crop.left();
        if (cropLeft <= 0) return crop;
        int cropTop = crop.top(), cropRight = crop.right(), cropBottom = crop.bottom();
        int haloLeft = Math.max(0, cropLeft - Math.max(1, (int) Math.ceil(staffGap * 2f)));
        int haloTop = cropTop, haloRight = cropRight, haloBottom = cropBottom;
        int regionWidth = haloRight - haloLeft, regionHeight = haloBottom - haloTop;
        if (regionWidth <= 0 || regionHeight <= 0) return crop;
        long area = (long) regionWidth * regionHeight;
        if (area > 1_000_000) return crop;
        // A fully inked edge column belongs to a single component touching the halo.
        // Any component crossing the crop edge must visit this column.
        int edge = haloTop * width + cropLeft;
        int lastEdge = (haloBottom - 1) * width + cropLeft;
        if ((gray[edge] & 255) < 145 && (gray[lastEdge] & 255) < 145) {
            int at = edge + width;
            while (at < lastEdge && (gray[at] & 255) < 145) at += width;
            if (at >= lastEdge) return crop;
        }
        boolean[] seen = null;
        int[] queue = null;
        int expandedLeft = -1;
        int maxWidth = Math.max(5, Math.round(staffGap * 2f));
        int minHeight = Math.max(5, Math.round(staffGap * .8f));
        int maxHeight = Math.max(minHeight, Math.round(staffGap * 3f));
        int[] dx = {-1, 0, 1, -1, 1, -1, 0, 1};
        int[] dy = {-1, -1, -1, 0, 0, 1, 1, 1};
        int sx = cropLeft - haloLeft;
        // Every 8-connected component crossing the crop edge must visit this column.
        for (int sy = 1; sy < regionHeight - 1; sy++) {
            int start = sy * regionWidth + sx;
            if ((gray[(haloTop + sy) * width + cropLeft] & 255) >= 145
                    || (seen != null && seen[start])) continue;
            if (seen == null) {
                seen = new boolean[(int) area];
                queue = new int[(int) area];
            }
            int head = 0, tail = 0;
            queue[tail++] = start;
            seen[start] = true;
            int minX = sx, maxX = sx, minY = sy, maxY = sy;
            boolean touchesHalo = false;
            while (head < tail) {
                int at = queue[head++], x = at % regionWidth, y = at / regionWidth;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                if (x == 0 || x == regionWidth - 1 || y == 0 || y == regionHeight - 1)
                    touchesHalo = true;
                for (int k = 0; k < dx.length; k++) {
                    int nx = x + dx[k], ny = y + dy[k];
                    if (nx < 0 || ny < 0 || nx >= regionWidth || ny >= regionHeight) continue;
                    int next = ny * regionWidth + nx;
                    if (!seen[next]
                            && (gray[(haloTop + ny) * width + haloLeft + nx] & 255) < 145) {
                        seen[next] = true;
                        queue[tail++] = next;
                    }
                }
            }
            int componentWidth = maxX - minX + 1, componentHeight = maxY - minY + 1;
            boolean crosses = haloLeft + minX < cropLeft && haloLeft + maxX >= cropLeft;
            if (!touchesHalo
                    && crosses
                    && componentWidth <= maxWidth
                    && componentHeight >= minHeight
                    && componentHeight <= maxHeight) {
                if (expandedLeft >= 0) return crop;
                expandedLeft = haloLeft + minX - 1;
            }
        }
        return expandedLeft >= 0 && expandedLeft < cropLeft
                ? new Crop(
                        Math.max(0, expandedLeft),
                        cropTop,
                        cropRight,
                        cropBottom,
                        crop.systemMeasure())
                : crop;
    }

    static Raster raster(byte[] gray, int width, int height, Crop crop, int scale) {
        if (gray == null
                || width <= 0
                || height <= 0
                || (long) width * height != gray.length
                || crop == null) throw new IllegalArgumentException("Invalid number crop");
        int left = crop.left(), top = crop.top(), right = crop.right(), bottom = crop.bottom();
        if (left < 0
                || top < 0
                || right > width
                || bottom > height
                || right <= left
                || bottom <= top
                || scale < 1
                || scale > 7) throw new IllegalArgumentException("Invalid number crop");
        int w = right - left, h = bottom - top, border = 20;
        int outWidth = w * scale + border * 2, outHeight = h * scale + border * 2;
        if ((long) outWidth * outHeight > 2_000_000)
            throw new IllegalArgumentException("Number crop too large");
        byte[] pixels = PortableOcr.copyGrayCrop(
                gray, width, left, top, w, h, scale, border);
        return new Raster(pixels, outWidth, outHeight);
    }

    static int positiveNumber(String text) {
        if (text == null) return 0;
        String digits = text.trim();
        if (digits.isEmpty() || digits.length() > 3) return 0;
        int value = 0;
        for (int i = 0; i < digits.length(); i++) {
            int digit = digits.charAt(i) - '0';
            if (digit < 0 || digit > 9) return 0;
            value = 10 * value + digit;
        }
        return value;
    }

    static int agreedNumber(List<String> readings) {
        if (readings == null) return 0;
        Map<Integer, Integer> counts = new HashMap<>();
        for (String text : readings) {
            int value = positiveNumber(text);
            if (value > 0) counts.merge(value, 1, Integer::sum);
        }
        int best = 0, votes = 1;
        boolean tied = false;
        for (var entry : counts.entrySet()) {
            if (entry.getValue() > votes) {
                best = entry.getKey();
                votes = entry.getValue();
                tied = false;
            } else if (entry.getValue() == votes) tied = true;
        }
        return tied ? 0 : best;
    }

    static boolean overlaps(
            float al, float at, float ar, float ab, float bl, float bt, float br, float bb) {
        return Math.max(al, bl) < Math.min(ar, br) && Math.max(at, bt) < Math.min(ab, bb);
    }

    static OcrText.Element singleNumberElement(OcrText text, String fullText) {
        OcrText.Element element = null;
        int lineCount = 0;
        for (var block : text.blocks()) {
            lineCount += block.lines().size();
            if (block.text().length() > 256 || !fullText.equals(block.text().trim())
                    || lineCount > 32) return null;
            for (var line : block.lines()) {
                if (line.text().length() > 256 || !fullText.equals(line.text().trim()))
                    return null;
                if (line.elements().isEmpty()) continue;
                if (element != null || line.elements().size() != 1) return null;
                element = line.elements().get(0);
                if (element.text().length() > 256 || !fullText.equals(element.text().trim()))
                    return null;
            }
        }
        return element;
    }
}
