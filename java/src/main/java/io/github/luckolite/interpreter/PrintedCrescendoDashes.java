// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/** Evidence for a printed progressive direction ending at the current system's barline. */
final class PrintedCrescendoDashes {
    private static final Pattern CAPTION = Pattern.compile(
            "(?iu)^\\s*cresc(?:endo)?\\.?\\s+poco\\s+a\\s+poco\\s*$");

    private PrintedCrescendoDashes() {}

    static boolean caption(String text) {
        return text != null && CAPTION.matcher(text).matches();
    }

    static boolean reachesBarline(
            PlayingTechniqueDetector.Word word, byte[] gray, int width, int height,
            float gap, int barline) {
        if (!caption(word.text()) || gray == null || gap <= 0) return false;
        return periodicRun(gray, width, height, gap,
                Math.round(word.right() * width - gap * .25f), barline,
                Math.round(word.top() * height), Math.round(word.bottom() * height), true);
    }

    static boolean resumes(
            byte[] gray, int width, int height, float gap, float firstAttack, float staffBottom) {
        return periodicRun(gray, width, height, gap,
                Math.round(firstAttack - gap), Math.round(firstAttack + gap * 12),
                Math.round(staffBottom + gap * .5f), Math.round(staffBottom + gap * 5), false);
    }

    private static boolean periodicRun(
            byte[] gray, int width, int height, float gap,
            int left, int right, int top, int bottom, boolean reachEnd) {
        int look = Math.max(2, Math.round(gap * .34f));
        left = Math.max(0, left);
        right = Math.min(width, right);
        top = Math.max(look, top);
        bottom = Math.min(height - look, bottom);
        if (right - left < gap * 7) return false;
        for (int y = top; y < bottom; y++) {
            int first = -1, previous = -1, count = 0, lastEnd = -1;
            for (int x = left; x < right;) {
                if (!dashInk(gray, width, x, y, look)) {
                    x++;
                    continue;
                }
                int start = x++;
                while (x < right && dashInk(gray, width, x, y, look)) x++;
                int length = x - start;
                if (length < gap * .27f || length > gap * .85f) continue;
                if (first < 0) first = start;
                if (previous >= 0 && (start - previous < gap || start - previous > gap * 1.75f)) {
                    count = 0;
                    break;
                }
                previous = start;
                lastEnd = x;
                count++;
            }
            if (count >= 6 && first - left <= gap * 1.5f && (!reachEnd || right - lastEnd <= gap))
                return true;
        }
        return false;
    }


    @FunctionalInterface
    interface CropReader {
        OcrText read(PaperDynamicWord.Crop crop, int scale) throws Exception;
    }

    private static final Pattern START_WORD = Pattern.compile("(?iu)cresc(?:endo)?\\.?\\s*[-_â€“â€”]*");
    private static final Pattern CONTINUED_WORD =
            Pattern.compile("(?iu)\\(cresc(?:endo)?\\.?\\)\\s*[-_â€“â€”]*");

    private record Dash(int left, int right, int y) {}

    /**
     * Locate a run of physically printed dashes in both rasters before asking for local OCR.
     * The parenthesized next-system reminder confirms continuation and creates no second ramp.
     */
    static void supplementLinked(
            List<PlayingTechniqueDetector.Word> words,
            byte[] prepared, byte[] original, int width, int height,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures, CropReader reader) {
        if (width <= 0 || height <= 0 || original == null || prepared == null
                || original.length != (long) width * height || prepared.length != original.length)
            return;
        int remaining = 8;
        for (var staff : staffs) {
            if (remaining == 0) break;
            float gap = staff.gap();
            if (!Float.isFinite(gap) || gap < 4 || gap > 110) continue;
            float center = (staff.top() + staff.bottom()) * .5f / height;
            int last = -1;
            for (int i = 0; i < measures.size(); i++) {
                var bar = measures.get(i);
                if (center >= bar.top() && center <= bar.bottom()
                        && (last < 0 || bar.right() > measures.get(last).right())) last = i;
            }
            if (last < 0 || last + 1 >= measures.size()) continue;
            var next = measures.get(last + 1);
            if (center >= next.top() && center <= next.bottom()) continue;
            var continued = staffs.stream().filter(lane -> {
                float row = (lane.top() + lane.bottom()) * .5f / height;
                return lane.top() > staff.top() && lane.index() == staff.index()
                        && lane.count() == staff.count() && row >= next.top() && row <= next.bottom();
            }).findFirst().orElse(null);
            if (continued == null || !(continued.gap() >= gap * .7f && continued.gap() <= gap * 1.4f))
                continue;
            int edge = Math.round(measures.get(last).right() * width);
            var starters = pairedRuns(prepared, original, width, height, staff,
                    Math.round(edge - 19 * gap), edge + Math.round(gap), true);
            if (starters.isEmpty()) continue;
            int opening = Math.round(next.left() * width);
            var reminders = pairedRuns(prepared, original, width, height, continued,
                    opening, Math.round(opening + 25 * continued.gap()), false).stream()
                    .filter(dash -> dash.left() - opening <= 9 * continued.gap()).toList();
            if (reminders.isEmpty()) continue;
            remaining--;
            var startBox = firstWord(starters, gap, width, height, START_WORD, reader);
            if (startBox == null || words.stream().anyMatch(old ->
                    ScoreDynamicsDetector.textDirection(old.text()) == 1
                            && old.left() < startBox.right() && old.right() > startBox.left()
                            && old.top() < startBox.bottom() && old.bottom() > startBox.top()))
                continue;
            if (firstWord(reminders, continued.gap(), width, height, CONTINUED_WORD, reader) != null)
                words.add(startBox);
        }
    }

    private static PlayingTechniqueDetector.Word firstWord(
            List<Dash> candidates, float gap, int width, int height, Pattern literal,
            CropReader reader) {
        for (int i = 0; i < Math.min(4, candidates.size()); i++) {
            var found = word(candidates.get(i), gap, width, height, literal, reader);
            if (found != null) return found;
        }
        return null;
    }

    private static PlayingTechniqueDetector.Word word(
            Dash first, float gap, int width, int height, Pattern literal, CropReader reader) {
        var crop = new PaperDynamicWord.Crop(
                Math.max(0, Math.round(first.left() - 5.9f * gap)),
                Math.max(0, Math.round(first.y() - 2.05f * gap)),
                Math.min(width, Math.round(first.left() + .72f * gap)),
                Math.min(height, Math.round(first.y() + .72f * gap)));
        if (crop.right() <= crop.left() || crop.bottom() <= crop.top()) return null;
        OcrText twice, thrice;
        try {
            twice = reader.read(crop, 2);
            thrice = reader.read(crop, 3);
        } catch (Exception unavailable) {
            // Keep the ordinary dynamic pass if one optional local crop cannot be read.
            return null;
        }
        if (!literal.matcher(twice.text().strip()).matches()
                || !literal.matcher(thrice.text().strip()).matches()) return null;
        var block = twice.blocks();
        if (block.size() != 1 || block.get(0).lines().size() != 1) return null;
        var box = block.get(0).lines().get(0).box();
        if (box == null || box.left < 0 || box.top < 0
                || box.right > (crop.right() - crop.left()) * 2
                || box.bottom > (crop.bottom() - crop.top()) * 2) return null;
        float left = crop.left() + box.left / 2f;
        float right = Math.min(first.left(), crop.left() + box.right / 2f);
        if (right - left < gap * 2 || right - left > gap * 5.8f || box.bottom <= box.top)
            return null;
        return new PlayingTechniqueDetector.Word(
                "cresc.", left / width, (crop.top() + box.top / 2f) / height,
                right / width, (crop.top() + box.bottom / 2f) / height);
    }

    private static List<Dash> pairedRuns(byte[] prepared, byte[] original, int width, int height,
            PlayingTechniqueDetector.Staff staff, int left, int right, boolean atEdge) {
        var a = slopingRuns(prepared, width, height, staff, left, right, atEdge);
        if (a.isEmpty() || prepared == original) return a;
        return slopingRuns(original, width, height, staff, left, right, atEdge).stream()
                .filter(b -> a.stream().anyMatch(candidate ->
                        Math.abs(candidate.left() - b.left()) <= staff.gap() * .5f
                                && Math.abs(candidate.y() - b.y()) <= staff.gap() * .3f))
                .toList();
    }

    private static List<Dash> slopingRuns(
            byte[] gray, int width, int height, PlayingTechniqueDetector.Staff staff,
            int left, int right, boolean atEdge) {
        float gap = staff.gap();
        int look = Math.max(2, Math.round(gap * .34f));
        int top = Math.max(look, Math.round(staff.bottom() + gap * .55f));
        int bottom = Math.min(height - look, Math.round(staff.bottom() + gap * 4.5f));
        left = Math.max(0, left);
        right = Math.min(width, right);
        var dashes = new ArrayList<Dash>();
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right;) {
                if (!dashInk(gray, width, x, y, look)) {
                    x++;
                    continue;
                }
                int start = x++;
                while (x < right && dashInk(gray, width, x, y, look)) x++;
                if (x - start < .30f * gap || x - start > .92f * gap) continue;
                dashes.add(new Dash(start, x, y));
                if (dashes.size() > 400) return List.of();
            }
        }
        dashes.sort(Comparator.comparingInt(Dash::left));
        var result = new ArrayList<Dash>();
        for (int i = 0; i < dashes.size(); i++) {
            var first = dashes.get(i);
            if (result.stream().anyMatch(old ->
                    Math.abs(old.left() - first.left()) < .5f * gap
                            && Math.abs(old.y() - first.y()) < .5f * gap)) continue;
            for (int j = i + 1; j < dashes.size(); j++) {
                var second = dashes.get(j);
                int spacing = second.left() - first.left();
                if (spacing < gap * 1.75f) continue;
                if (spacing > gap * 3.45f) break;
                if (Math.abs(second.y() - first.y()) > .25f * gap) continue;
                int count = 2;
                var previous = second;
                for (int k = j + 1; k < dashes.size(); k++) {
                    var next = dashes.get(k);
                    int distance = next.left() - previous.left();
                    if (distance < .73f * spacing) continue;
                    if (distance > 1.27f * spacing) break;
                    if (Math.abs(next.y() - previous.y()) > .25f * gap) continue;
                    previous = next;
                    count++;
                }
                if (count >= 5 && (!atEdge || right - previous.right() <= 2.5f * gap)) {
                    result.add(first);
                    break;
                }
            }
            if (result.size() == 12) break;
        }
        return result;
    }

    private static boolean dashInk(byte[] gray, int width, int x, int y, int look) {
        int value = gray[y * width + x] & 255;
        int above = gray[(y - look) * width + x] & 255;
        int below = gray[(y + look) * width + x] & 255;
        return value + 65 <= Math.min(above, below);
    }
}
