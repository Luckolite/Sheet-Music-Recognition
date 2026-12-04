// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.SheetInterpreter.NumberToken;
import io.github.luckolite.interpreter.PrintedSystemNumberOcr.Crop;
import io.github.luckolite.interpreter.PrintedSystemNumberOcr.Raster;
import io.github.luckolite.interpreter.PrintedSystemNumberOcr.Reading;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    /** Resolves only a single numeric element with a two-scale value and box consensus. */
    static NumberToken resolveNumberConsensus(
            int cropLeft, int cropTop, int cropRight, int cropBottom, int cropSystemMeasure,
            int width, int height, List<OcrText> reads, int[] ocrScales) {
        if (width <= 0
                || height <= 0
                || (long) width * height > 20_000_000L
                || reads == null
                || reads.size() != 3
                || cropSystemMeasure < 0
                || cropLeft < 0
                || cropTop < 0
                || cropRight > width
                || cropBottom > height
                || cropRight <= cropLeft
                || cropBottom <= cropTop
                || (long) ((cropRight - cropLeft) * 7 + 40) * ((cropBottom - cropTop) * 7 + 40)
                        > 2_000_000L) return null;
        var valid = new ArrayList<NumberToken>();
        for (int i = 0; i < reads.size(); i++) {
            OcrText text = reads.get(i);
            if (text == null
                    || text.text().length() > 256
                    || text.blocks().isEmpty()
                    || text.blocks().size() > 8) continue;
            String fullText = text.text().trim();
            int value;
            OcrText.Box box;
            if (PrintedSystemNumberPolicy.USE_SINGLE_ELEMENT_VALIDATOR) {
                value = positiveNumber(fullText);
                if (value == 0) continue;
                OcrText.Element element = singleNumberElement(text, fullText);
                if (element == null) continue;
                box = element.box();
                if (box == null || box.width() <= 0 || box.height() <= 0)
                    continue;
            } else {
                if (!fullText.matches("[0-9]{1,3}")) continue;
                var numeric = new ArrayList<OcrText.Element>();
                int lineCount = 0, elementCount = 0;
                boolean oversized = false;
                for (var block : text.blocks()) {
                    if (block.text().length() > 256
                            || !fullText.equals(block.text().trim())
                            || block.lines().size() > 32) {
                        oversized = true;
                        break;
                    }
                    lineCount += block.lines().size();
                    if (lineCount > 32) {
                        oversized = true;
                        break;
                    }
                    for (var line : block.lines()) {
                        if (line.text().length() > 256
                                || !fullText.equals(line.text().trim())
                                || line.elements().size() > 64) {
                            oversized = true;
                            break;
                        }
                        elementCount += line.elements().size();
                        if (elementCount > 64) {
                            oversized = true;
                            break;
                        }
                        for (var element : line.elements()) {
                            if (element.text().length() > 256) {
                                oversized = true;
                                break;
                            }
                            if (element.text().trim().matches("[0-9]{1,3}")) numeric.add(element);
                        }
                        if (oversized) break;
                    }
                    if (oversized) break;
                }
                if (oversized
                        || elementCount != 1
                        || numeric.size() != 1
                        || !fullText.equals(numeric.get(0).text().trim())) continue;
                var element = numeric.get(0);
                try {
                    value = Integer.parseInt(element.text().trim());
                } catch (NumberFormatException ignored) {
                    continue;
                }
                box = element.box();
                if (value < 1 || value > 999 || box == null || box.width() <= 0 || box.height() <= 0)
                    continue;
            }
            int scale = ocrScales[i], border = 20;
            int contentRight = border + (cropRight - cropLeft) * scale;
            int contentBottom = border + (cropBottom - cropTop) * scale;
            if (box.left < border
                    || box.top < border
                    || box.right > contentRight
                    || box.bottom > contentBottom) continue;
            float left = (cropLeft + (box.left - border) / (float) scale) / width;
            float top = (cropTop + (box.top - border) / (float) scale) / height;
            float right = (cropLeft + (box.right - border) / (float) scale) / width;
            float bottom = (cropTop + (box.bottom - border) / (float) scale) / height;
            if (!Float.isFinite(left)
                    || !Float.isFinite(top)
                    || !Float.isFinite(right)
                    || !Float.isFinite(bottom)
                    || left < 0
                    || top < 0
                    || right > 1
                    || bottom > 1
                    || right <= left
                    || bottom <= top) continue;
            valid.add(new NumberToken(value, left, top, right, bottom, left));
        }
        for (int i = 0; i < valid.size(); i++)
            for (int j = i + 1; j < valid.size(); j++) {
                var a = valid.get(i);
                var b = valid.get(j);
                if (a.value() != b.value()
                        || !overlaps(
                                a.left(),
                                a.top(),
                                a.right(),
                                a.bottom(),
                                b.left(),
                                b.top(),
                                b.right(),
                                b.bottom())) continue;
                float left = Math.max(a.left(), b.left()), top = Math.max(a.top(), b.top());
                float right = Math.min(a.right(), b.right()),
                        bottom = Math.min(a.bottom(), b.bottom());
                return new NumberToken(a.value(), left, top, right, bottom, left);
            }
        return null;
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

    static List<Crop> candidates(byte[] labels, byte[] gray, int width, int height,
            List<MeasureRegion> measures) {
        if (labels == null || gray == null || width <= 0 || height <= 0
                || (long) width * height != labels.length || gray.length != labels.length
                || measures == null || measures.isEmpty()) return List.of();
        List<Crop> result;
        Map<Integer, Crop> cropsByMeasure;
        if (PrintedSystemNumberPolicy.INDEX_CROPS) cropsByMeasure = new LinkedHashMap<>();
        else result = new ArrayList<>();
        for (var seed : RegionalStaffSeeds.detect(labels, gray, width, height)) {
            var track = RegionalStaffSeeds.track(labels, gray, width, height, seed);
            if (track == null || !track.verified()) continue;
            int first = -1;
            float firstLeft;
            if (PrintedSystemNumberPolicy.INDEX_CROPS) firstLeft = 0;
            for (int i = 0; i < measures.size(); i++) {
                var measure = measures.get(i);
                if (PrintedSystemNumberPolicy.INDEX_CROPS
                        && first >= 0 && !(measure.left() < firstLeft)) continue;
                float x = (measure.left() + measure.right()) * width * .5f;
                float[] frame = track.at(x);
                float middle = frame[0] - frame[1] * 2;
                if (middle < measure.top() * height || middle > measure.bottom() * height) continue;
                if (PrintedSystemNumberPolicy.INDEX_CROPS) {
                    first = i;
                    firstLeft = measure.left();
                } else if (first < 0 || measure.left() < measures.get(first).left()) {
                    first = i;
                }
            }
            if (first < 0) continue;
            float gap;
            int left;
            int right;
            if (PrintedSystemNumberPolicy.INDEX_CROPS) {
                float firstX = firstLeft * width;
                gap = track.at(firstX)[1];
                left = Math.max(0, Math.round(firstX - gap * 7.5f));
                right = Math.min(width, Math.round(firstX - gap * 1.6f));
            } else {
                gap = track.at(measures.get(first).left() * width)[1];
                left = Math.max(0, Math.round(measures.get(first).left() * width - gap * 7.5f));
                right = Math.min(width, Math.round(measures.get(first).left() * width - gap * 1.6f));
            }
            float[] frame = track.at((left + right) * .5f);
            float localTop = frame[0] - frame[1] * 4;
            int top = Math.max(0, Math.round(localTop - gap * 4.7f));
            int bottom = Math.min(height, Math.round(localTop - gap * 1.5f));
            if (right - left < 8 || bottom - top < 8) continue;
            // A connected system has one numbering anchor above its highest staff.
            if (PrintedSystemNumberPolicy.INDEX_CROPS) {
                Crop previous = cropsByMeasure.get(first);
                if (previous != null && top >= previous.top()) continue;
                Crop crop = includeCompleteLeftInk(gray, width, height,
                        new Crop(left, top, right, bottom, first), gap);
                // Reinsert replacements to preserve encounter order for equal tops.
                cropsByMeasure.remove(first);
                cropsByMeasure.put(first, crop);
            } else {
                Crop crop = new Crop(left, top, right, bottom, first);
                crop = includeCompleteLeftInk(gray, width, height, crop, gap);
                Crop previous = null;
                for (Crop other : result) if (other.systemMeasure() == first) previous = other;
                if (previous == null) result.add(crop);
                else if (crop.top() < previous.top()) {
                    result.remove(previous);
                    result.add(crop);
                }
            }
        }
        if (PrintedSystemNumberPolicy.INDEX_CROPS) {
            var ordered = new ArrayList<>(cropsByMeasure.values());
            ordered.sort(Comparator.comparingInt(Crop::top));
            return List.copyOf(ordered);
        }
        result.sort(Comparator.comparingInt(Crop::top));
        return List.copyOf(result);
    }

    static int firstMeasureNumber(List<Reading> readings) {
        if (readings == null) return 0;
        Map<Integer, Set<Integer>> distinctVotes;
        Map<Integer, Map<Integer, Integer>> numberedVotes;
        if (PrintedSystemNumberPolicy.DISTINCT_VOTES) distinctVotes = new HashMap<>();
        else numberedVotes = new HashMap<>();
        for (Reading reading : readings) {
            if (reading == null || reading.value() <= 0 || reading.value() > 999
                    || reading.systemMeasure() < 0) continue;
            int first = reading.value() - reading.systemMeasure();
            if (first < 1) continue;
            if (PrintedSystemNumberPolicy.DISTINCT_VOTES) {
                distinctVotes.computeIfAbsent(first, ignored -> new HashSet<>()).add(reading.systemMeasure());
            } else {
                numberedVotes.computeIfAbsent(first, ignored -> new HashMap<>())
                        .put(reading.systemMeasure(), reading.value());
            }
        }
        int best = 0, support = 1;
        boolean tied = false;
        for (var entry : PrintedSystemNumberPolicy.DISTINCT_VOTES
                ? distinctVotes.entrySet() : numberedVotes.entrySet()) {
            int count = PrintedSystemNumberPolicy.DISTINCT_VOTES
                    ? ((Set<?>) entry.getValue()).size() : ((Map<?, ?>) entry.getValue()).size();
            if (count > support) {
                best = entry.getKey();
                support = count;
                tied = false;
            } else if (count == support) tied = true;
        }
        return tied ? 0 : best;
    }
}
