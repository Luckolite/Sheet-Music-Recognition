// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

final class RepeatedPianoRestAliases {
    private RepeatedPianoRestAliases() {}

    /** Each italic piano letter must own a closed counter and the tail beneath it. */
    static List<ScoreRestEvent> remove(List<ScoreRestEvent> rests,
            List<MeasureRegion> measures, List<SixteenthRestDetector.Staff> staffs,
            byte[] gray, byte[] source, int width, int height) {
        if (rests.size() < 2 || gray == null || source == null || gray.length != (long) width * height
                || gray.length != source.length) return rests;
        boolean[] removed = null;
        for (int i = 0; i < rests.size(); i++) {
            var a = rests.get(i);
            if (!upperEighth(a) || removed != null && removed[i]) continue;
            var measure = measures.get(a.measureIndex());
            float ax = restX(measure, a, width), ay = a.pageY() * height;
            float gap = pianoBandGap(staffs, ay);
            if (gap == 0 || !pianoLetterHeight(a, height, gap)) continue;
            for (int j = i + 1; j < rests.size(); j++) {
                var b = rests.get(j);
                if (!upperEighth(b) || b.measureIndex() != a.measureIndex()
                        || removed != null && removed[j] || !pianoLetterHeight(b, height, gap)) continue;
                float bx = restX(measure, b, width), by = b.pageY() * height;
                float spacing = Math.abs(ax - bx);
                if (spacing < .90f * gap || spacing > 1.70f * gap || Math.abs(ay - by) > .20f * gap)
                    continue;
                var left = pianoCounter(source, width, height, ax, ay, gap);
                var right = pianoCounter(source, width, height, bx, by, gap);
                if (left == null || right == null || Math.abs(left.y() - right.y()) > .20f * gap)
                    continue;
                if (gray != source && (!sameCounter(left, pianoCounter(gray, width, height, ax, ay, gap), gap)
                        || !sameCounter(right, pianoCounter(gray, width, height, bx, by, gap), gap))) continue;
                if (removed == null) removed = new boolean[rests.size()];
                removed[i] = removed[j] = true;
                break;
            }
        }
        if (removed == null) return rests;
        var retained = new ArrayList<ScoreRestEvent>(rests.size());
        for (int i = 0; i < rests.size(); i++) if (!removed[i]) retained.add(rests.get(i));
        return List.copyOf(retained);
    }

    private static boolean upperEighth(ScoreRestEvent rest) {
        return rest.staffCount() == 2 && rest.staffIndex() == 0 && rest.durationBeats() == .5
                && rest.kind() == ScoreRestEvent.Kind.LITERAL;
    }

    private static float pianoBandGap(List<SixteenthRestDetector.Staff> staffs, float y) {
        float gap = 0;
        boolean lower = false;
        for (var staff : staffs) {
            if (staff.count() != 2 || staff.gap() < 9 || staff.gap() > 26) continue;
            if (staff.index() == 0 && y - staff.bottom() > 1.2f * staff.gap()
                    && y - staff.bottom() < 4.6f * staff.gap()) gap = staff.gap();
            if (staff.index() == 1 && staff.top() - y > .55f * staff.gap()
                    && staff.top() - y < 3.6f * staff.gap()) lower = true;
        }
        return lower ? gap : 0;
    }

    private static boolean pianoLetterHeight(ScoreRestEvent rest, int height, float gap) {
        return rest.pageHeight() * height >= .98f * gap && rest.pageHeight() * height <= 1.92f * gap;
    }

    private record PianoCounter(float x, float y) {}

    private static boolean sameCounter(PianoCounter a, PianoCounter b, float gap) {
        return b != null && Math.abs(a.x() - b.x()) <= .18f * gap
                && Math.abs(a.y() - b.y()) <= .18f * gap;
    }

    private static PianoCounter pianoCounter(byte[] ink, int width, int height, float cx, float cy, float gap) {
        int left = Math.round(cx - .78f * gap), right = Math.round(cx + .83f * gap);
        int top = Math.round(cy - gap), bottom = Math.round(cy + gap);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return null;
        int w = right - left + 1, h = bottom - top + 1;
        byte[] pixels = new byte[w * h];
        int[] queue = new int[pixels.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if ((ink[(top + y) * width + left + x] & 255) >= 168) pixels[y * w + x] = 1;
            }
        }
        PianoCounter found = null;
        for (int seed = 0; seed < pixels.length; seed++) {
            if (pixels[seed] != 1) continue;
            int count = 1, minX = w, maxX = 0, minY = h, maxY = 0;
            pixels[seed] = 2;
            queue[0] = seed;
            for (int i = 0; i < count; i++) {
                int at = queue[i], x = at % w, y = at / w;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                if (x > 0 && pixels[at - 1] == 1) { pixels[at - 1] = 2; queue[count++] = at - 1; }
                if (x + 1 < w && pixels[at + 1] == 1) { pixels[at + 1] = 2; queue[count++] = at + 1; }
                if (y > 0 && pixels[at - w] == 1) { pixels[at - w] = 2; queue[count++] = at - w; }
                if (y + 1 < h && pixels[at + w] == 1) { pixels[at + w] = 2; queue[count++] = at + w; }
            }
            if (minX == 0 || maxX == w - 1 || minY == 0 || maxY == h - 1
                    || count < .065f * gap * gap || count > .20f * gap * gap) continue;
            int cw = maxX - minX + 1, ch = maxY - minY + 1;
            float x = left + (minX + maxX) * .5f, y = top + (minY + maxY) * .5f;
            if (cw < .19f * gap || cw > .46f * gap || ch < .46f * gap || ch > .90f * gap
                    || x < cx - .24f * gap || x > cx + .45f * gap
                    || y < cy - .55f * gap || y > cy - .07f * gap
                    || !pianoDescender(ink, width, top + maxY, left + minX, left + maxX, gap)) continue;
            if (found != null) return null;
            found = new PianoCounter(x, y);
        }
        return found;
    }

    private static boolean pianoDescender(byte[] ink, int width, int bowlBottom,
            int bowlLeft, int bowlRight, float gap) {
        int tailLeft = bowlLeft - Math.round(.76f * gap), tailRight = bowlLeft - Math.round(.20f * gap);
        int first = bowlBottom + Math.round(.45f * gap), last = bowlBottom + Math.round(.60f * gap);
        if (tailLeft < 0 || last >= ink.length / width) return false;
        for (int y = first; y <= last; y++) {
            int tail = 0, paper = 0;
            for (int x = tailLeft; x <= tailRight; x++) if ((ink[y * width + x] & 255) < 145) tail++;
            for (int x = bowlLeft; x <= bowlRight; x++) if ((ink[y * width + x] & 255) >= 168) paper++;
            if (tail < .14f * gap || paper < (bowlRight - bowlLeft + 1) * .72f) return false;
        }
        return true;
    }

    private static float restX(MeasureRegion measure, ScoreRestEvent rest, int width) {
        return width * (measure.left() + (measure.right() - measure.left()) * rest.positionInMeasure());
    }
}
