// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/** Independently numbered full-system brackets can own their closing repeat signs. */
final class PrintedNumberedRowLoops {
    private static final Pattern LABEL =
            Pattern.compile("\\s*\\|?\\s*([1-9])\\.(?:\\s*[A-Za-z].*)?\\s*");
    private static final Pattern TITLE = Pattern.compile("[\\p{L}][\\p{L}\\p{M} ’'-]{5,90}");
    private record Roof(int left, int y) {}

    private PrintedNumberedRowLoops() {}

    /** For an unnumbered internal page, require independent opening-page evidence. */
    static boolean openingHeading(ScorePageInterpretation score, List<PlayingTechniqueDetector.Word> words,
            byte[] gray, int width, int height) {
        if (score.meterChanges().stream().noneMatch(m -> m.measureIndex() == 0)) return false;
        float top = score.measures().get(0).top();
        return words.stream().anyMatch(word -> OpeningPartTempo.valid(word)
                && word.left() + word.right() >= .74f && word.left() + word.right() <= 1.26f
                && word.right() - word.left() >= .17f && word.bottom() - word.top() >= .015f
                && word.bottom() + .025f <= top
                && TITLE.matcher(word.text().strip()).matches() && word.text().contains(" ")
                && OpeningPartTempo.printedWord(word, gray, width, height));
    }

    static List<ScorePlaybackDirection> resolve(
            List<PrintedRepeatGlyphs.Mark> repeats, List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs, List<MeasureRegion> measures,
            byte[] gray, int width, int height, int page) {
        if (repeats.size() < 3 || repeats.size() > 9 || repeats.size() != staffs.size()
                || gray == null || width <= 0 || height <= 0 || gray.length != (long) width * height
                || repeats.stream().anyMatch(mark -> !mark.outgoing() || mark.staffCount() != 1)
                || staffs.stream().anyMatch(staff -> staff.index() != 0 || staff.count() != 1))
            return List.of();
        var closes = repeats.stream().sorted(Comparator.comparingInt(PrintedRepeatGlyphs.Mark::boundary)).toList();
        var rows = staffs.stream().sorted(Comparator.comparingDouble(PlayingTechniqueDetector.Staff::top)).toList();
        if (closes.get(closes.size() - 1).boundary() != measures.size()) return List.of();
        var result = new ArrayList<ScorePlaybackDirection>();
        int start = 0;
        for (int row = 0; row < rows.size(); row++) {
            var close = closes.get(row);
            int end = close.boundary();
            if (end - start < 2 || end > measures.size()) return List.of();
            var staff = rows.get(row);
            for (int m = start; m < end; m++)
                if (!owns(staff, measures.get(m), height)) return List.of();
            if (end < measures.size() && owns(staff, measures.get(end), height)) return List.of();
            var roof = roof(gray, width, height, measures.get(start), close, staff);
            int label = row + 1;
            if (roof == null || !label(gray, width, height, roof, staff.gap(), words, label)) return List.of();
            String group = "numbered-row-loop:" + page + ":" + start + ":" + end;
            result.add(direction(start, ScorePlaybackDirection.Kind.REPEAT_START, group, page,
                    roof.left() / (float) width, label + "."));
            result.add(direction(end, ScorePlaybackDirection.Kind.REPEAT_END, group, page,
                    close.x(), ""));
            start = end;
        }
        return List.copyOf(result);
    }

    private static boolean owns(PlayingTechniqueDetector.Staff staff, MeasureRegion bar, int height) {
        return staff.top() >= bar.top() * height - .4f * staff.gap()
                && staff.bottom() <= bar.bottom() * height + .4f * staff.gap();
    }

    private static Roof roof(byte[] gray, int width, int height, MeasureRegion first,
            PrintedRepeatGlyphs.Mark closing, PlayingTechniqueDetector.Staff staff) {
        float gap = staff.gap();
        if (!Float.isFinite(gap) || gap < 5 || gap > 60) return null;
        int left = Math.round(first.left() * width), right = Math.round(closing.x() * width);
        if (right - left < Math.max(20 * gap, width * .50f)) return null;
        int tolerance = Math.round(2 * gap);
        int start = Math.max(1, left - tolerance), stop = Math.min(width - 2, right + tolerance);
        int insideLeft = Math.max(start, left + tolerance), insideRight = Math.min(stop, right - tolerance);
        if (insideRight <= insideLeft) return null;
        int top = Math.max(0, Math.round(staff.top() - 7 * gap));
        int limit = Math.min(height - 1, Math.round(staff.top() - 1.8f * gap));
        for (int y = top; y <= limit; y++) {
            int ink = 0;
            for (int x = insideLeft; x <= insideRight; x++) if (dark(gray, width, x, y)) ink++;
            if (ink < (insideRight - insideLeft + 1) * .985f) continue;
            int leftHook = -1, rightHook = -1, depth = Math.round(gap * 1.45f);
            for (int x = start; x <= insideLeft; x++) {
                if (hook(gray, width, height, x, y, depth)) {
                    leftHook = x;
                    break;
                }
            }
            for (int x = stop; x >= insideRight; x--) {
                if (hook(gray, width, height, x, y, depth)) {
                    rightHook = x;
                    break;
                }
            }
            if (leftHook < 0 || rightHook < 0) continue;
            return new Roof(leftHook, y);
        }
        return null;
    }

    private static boolean hook(byte[] gray, int width, int height, int x, int y, int depth) {
        if (!dark(gray, width, x, y) || y + depth >= height) return false;
        int count = 0;
        for (int at = y + 1; at <= y + depth; at++) if (dark(gray, width, x, at)) count++;
        return count >= depth * .87f;
    }

    private static boolean label(byte[] gray, int width, int height, Roof roof, float gap,
            List<PlayingTechniqueDetector.Word> words, int expected) {
        for (var word : words) {
            if (!OpeningPartTempo.valid(word) || word.left() * width < roof.left() - gap * .85f
                    || word.left() * width > roof.left() + gap * 1.4f
                    || word.top() * height < roof.y() - gap * .7f
                    || word.bottom() * height > roof.y() + gap * 4f) continue;
            var matcher = LABEL.matcher(word.text());
            if (matcher.matches() && Integer.parseInt(matcher.group(1)) == expected
                    && labelInk(gray, width, height, roof, gap, word)) return true;
        }
        return false;
    }

    private static boolean labelInk(byte[] gray, int width, int height, Roof roof, float gap,
            PlayingTechniqueDetector.Word word) {
        int left = Math.max(Math.round(word.left() * width), roof.left() + Math.round(.24f * gap));
        int right = Math.min(width - 1, Math.min(Math.round(word.right() * width),
                roof.left() + Math.round(3 * gap)));
        int top = Math.max(Math.round(word.top() * height), roof.y() + Math.round(.24f * gap));
        int bottom = Math.min(height - 1, Math.round(word.bottom() * height));
        int ink = 0, first = right, last = left, upper = bottom, lower = top;
        for (int y = top; y <= bottom; y++)
            for (int x = left; x <= right; x++)
                if (dark(gray, width, x, y)) {
                    ink++;
                    first = Math.min(first, x);
                    last = Math.max(last, x);
                    upper = Math.min(upper, y);
                    lower = Math.max(lower, y);
                }
        return ink >= gap && last - first >= .3f * gap && lower - upper >= .55f * gap;
    }

    private static ScorePlaybackDirection direction(int boundary, ScorePlaybackDirection.Kind kind,
            String group, int page, float x, String label) {
        boolean start = kind == ScorePlaybackDirection.Kind.REPEAT_START;
        String id = group + (start ? ":start" : ":end");
        var source = new ScoreExpressiveEvent.Evidence(
                (start ? "printed-numbered-loop-roof:v1:" : "printed-repeat-end:v1:") + id,
                page, x, 0, 1, label);
        return new ScorePlaybackDirection(boundary, kind, new ScorePlaybackDirection.Details(
                0, id, "", "", group, 2, List.of(), Optional.empty(),
                ScorePlaybackDirection.AfterJumpRepeats.DEFAULT, label, List.of(source)));
    }

    private static boolean dark(byte[] gray, int width, int x, int y) {
        return (gray[y * width + x] & 255) < 170;
    }
}
