// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

/** A complete printed bracket can group three quarter notes across a wide engraving. */
final class PrintedQuarterTriplets {
    private PrintedQuarterTriplets() {}

    static ScorePageInterpretation recover(ScorePageInterpretation score,
            List<PlayingTechniqueDetector.Word> words, byte[] gray, byte[] source, int width, int height) {
        if (gray == null || source == null || gray.length != (long) width * height
                || source.length != gray.length) return score;
        var numerals = words.stream().filter(word -> word.text().strip().equals("3")).toList();
        var notes = score.notes();
        if (notes.size() < (numerals.isEmpty() ? 7 : 3)) return score;
        var lanes = new ArrayList<List<Integer>>(score.measures().size());
        for (int i = 0; i < score.measures().size(); i++) lanes.add(new ArrayList<>());
        for (int i = 0; i < notes.size(); i++) {
            var note = notes.get(i);
            if (note.measureIndex() >= 0 && note.measureIndex() < lanes.size()
                    && (note.articulations() & NoteOrnament.GRACE) == 0)
                lanes.get(note.measureIndex()).add(i);
        }
        var rests = new java.util.BitSet();
        for (var rest : score.rests()) rests.set(rest.measureIndex());
        List<ScoreNoteEvent> corrected = null;
        for (int m = 0; m < lanes.size(); m++) {
            var indices = lanes.get(m);
            if (rests.get(m)) continue;
            int first = 0;
            if (indices.size() == 7 && beginsWithTiedHalf(notes.get(indices.get(0)), notes.get(indices.get(1))))
                first = 1;
            else if (numerals.isEmpty() || indices.size() != 3 && indices.size() != 6) continue;
            int direction = first == 1 ? -1 : 1;
            var groups = indices.subList(first, indices.size());
            if (groups.stream().map(notes::get).anyMatch(note -> ineligible(note, direction))) continue;
            var bar = score.measures().get(m);
            float gap = (bar.bottom() - bar.top()) * height / 8.2f;
            if (gap < 10 || gap > 26) continue;
            boolean all = true;
            for (int i = first; i < indices.size(); i += 3) {
                var a = notes.get(indices.get(i));
                var b = notes.get(indices.get(i + 1));
                var c = notes.get(indices.get(i + 2));
                float left = x(bar, a, width), mid = x(bar, b, width), right = x(bar, c, width);
                float step = Math.min(mid - left, right - mid);
                float above = Math.min(a.pageY(), Math.min(b.pageY(), c.pageY())) * height;
                if (step < gap * 2 || step > gap * 8
                        || Math.abs(mid - (left + right) * .5f) > gap * .7f
                        || !(first == 1
                                ? curvedBracket(gray, source, width, height, gap, left, mid, right, above)
                                : numberedBracket(numerals, gray, source, width, height, bar, gap, left, mid, right))) {
                    all = false;
                    break;
                }
            }
            if (!all) continue;
            for (int i : groups) {
                if (isTriplet(notes.get(i))) continue;
                if (corrected == null) corrected = new ArrayList<>(notes);
                corrected.set(i, notes.get(i).withTupletRatio(3, 2));
            }
        }
        return corrected == null ? score : score.withNotes(corrected,
                IntStream.range(0, notes.size()).boxed().toList()).withClockContextSource(score.clockContextSource());
    }

    private static boolean beginsWithTiedHalf(ScoreNoteEvent half, ScoreNoteEvent first) {
        return half.staffCount() == 1 && half.kind() == ScoreNoteEvent.Kind.PITCHED
                && half.stemDirection() == -1 && half.unbeamedDurationBeats() == 2
                && half.beamCount() == 0 && half.augmentationDots() == 0 && half.tupletDivisor() == 1
                && first.tiedFromPrevious() && half.staffStep() == first.staffStep()
                && half.clefBottomDiatonic() == first.clefBottomDiatonic();
    }

    private static boolean ineligible(ScoreNoteEvent note, int direction) {
        return note.staffCount() != 1 || note.kind() != ScoreNoteEvent.Kind.PITCHED
                || note.stemDirection() != direction || note.unbeamedDurationBeats() != 1
                || note.augmentationDots() != 0 || note.beamCount() != 0
                || note.tupletDivisor() != 1 && !isTriplet(note);
    }

    private static boolean isTriplet(ScoreNoteEvent note) {
        return note.tupletDivisor() == 3 && note.tupletNormalNotes() == 2;
    }

    private static float x(MeasureRegion bar, ScoreNoteEvent note, int width) {
        return (bar.left() + (bar.right() - bar.left()) * note.positionInMeasure()) * width;
    }

    /** The centered 3 of a complete printed bracket is already owned by the triplet. */
    static boolean ownsMiddleNumeral(ScorePageInterpretation score, int middle, float numeralX, float numeralY,
            byte[] prepared, byte[] original, int width, int height) {
        var notes = score.notes();
        if (middle <= 0 || middle + 1 >= notes.size() || prepared == null || original == prepared
                || original == null || prepared.length != (long) width * height
                || original.length != prepared.length) return false;
        var a = notes.get(middle - 1);
        var b = notes.get(middle);
        var c = notes.get(middle + 1);
        int measure = b.measureIndex();
        if (measure < 0 || measure >= score.measures().size()
                || !bracketMember(a, measure) || !bracketMember(b, measure) || !bracketMember(c, measure))
            return false;
        var bar = score.measures().get(measure);
        float gap = (bar.bottom() - bar.top()) * height / 8.2f;
        float left = x(bar, a, width), center = x(bar, b, width), right = x(bar, c, width);
        float top = Math.min(a.pageY(), Math.min(b.pageY(), c.pageY())) * height;
        float stride = Math.min(center - left, right - center);
        if (gap < 10 || gap > 26 || stride < gap * 2 || stride > gap * 8
                || Math.abs(center - (left + right) * .5f) > gap * .7f
                || Math.abs(numeralX - center) > gap * .4f) return false;
        return curvedBracket(prepared, original, width, height, gap, left, center, right, top, numeralY);
    }

    private static boolean bracketMember(ScoreNoteEvent note, int measure) {
        return note.measureIndex() == measure && !note.crossStaffBeam()
                && (note.articulations() & NoteOrnament.GRACE) == 0
                && !ineligible(note, -1) && isTriplet(note);
    }

    /** Downstem triplets can place their brackets above a skewed staff and beneath a slur. */
    static boolean curvedBracket(byte[] gray, byte[] source, int width, int height,
            float gap, float left, float middle, float right, float topHead) {
        return curvedBracket(gray, source, width, height, gap, left, middle, right, topHead, Float.NaN);
    }

    private static boolean curvedBracket(byte[] gray, byte[] source, int width, int height,
            float gap, float left, float middle, float right, float topHead, float numeralY) {
        int first = Math.round(topHead - gap * 4), last = Math.round(topHead - gap * .65f);
        int midX = Math.round(middle);
        if (first < gap * 2 || last + gap * 2.3f >= height || left < gap * 1.6f || right + gap * 1.6f >= width)
            return false;
        int preparedCutoff = bracketCutoff(gray, width, midX, first, last, gap);
        int originalCutoff = source == gray ? preparedCutoff : bracketCutoff(source, width, midX, first, last, gap);
        int tolerance = Math.max(2, Math.round(gap * .18f));
        int start = Float.isFinite(numeralY) ? Math.max(first, Math.round(numeralY - gap * .35f)) : first;
        int end = Float.isFinite(numeralY) ? Math.min(last, Math.round(numeralY + gap * .35f)) : last;
        for (int y = start; y <= end; y++) {
            if (!curvedBracketAt(gray, width, height, gap, left, midX, right, y, preparedCutoff)) continue;
            if (source == gray) return true;
            for (int originalY = y - tolerance; originalY <= y + tolerance; originalY++)
                if (curvedBracketAt(source, width, height, gap, left, midX, right, originalY, originalCutoff))
                    return true;
        }
        return false;
    }

    private static int bracketCutoff(byte[] gray, int width, int x, int top, int bottom, float gap) {
        int[] histogram = new int[32];
        int radius = Math.round(gap), count = 0;
        for (int y = top; y <= bottom; y += 2)
            for (int col = x - radius; col <= x + radius; col += 2) {
                histogram[(gray[y * width + col] & 255) >>> 3]++;
                count++;
            }
        int target = Math.round(count * .85f), sum = 0, bucket = 0;
        while (bucket < histogram.length - 1 && (sum += histogram[bucket]) < target) bucket++;
        return Math.min(170, bucket * 8 - 24);
    }

    private static boolean curvedBracketAt(byte[] gray, int width, int height, float gap,
            float left, int middle, float right, int y, int cutoff) {
        if (!curvedArm(gray, width, gap, Math.round(left), middle, y, 1, cutoff)
                || !curvedArm(gray, width, gap, Math.round(right), middle, y, -1, cutoff)) return false;
        return bracketThree(gray, width, height, middle, y, gap, cutoff, .68f)
                || bracketThree(gray, width, height, middle, y, gap, cutoff - 12, .68f)
                // A separate curved slur can enter the very bottom of the numeral.
                || bracketThree(gray, width, height, middle, y, gap, cutoff, .50f);
    }

    private static boolean curvedArm(byte[] gray, int width, float gap, int note, int middle, int centerY,
            int inward, int cutoff) {
        int near = Math.round(gap * .95f), hook = Math.round(gap * .60f);
        int outer = Math.round(gap * .45f);
        for (int end = note - Math.round(gap * .5f); end <= note + near; end++) {
            int length = Math.abs(middle - end) - near;
            if (length < gap * 1.8f) continue;
            for (int inclination = -3; inclination <= 3; inclination++) {
                float slope = inclination * .04f;
                int endY = Math.round(centerY + slope * (end - middle));
                int vertical = 0;
                for (int d = 2; d <= hook; d++)
                    if (dark(gray, width, end - 1, endY + d, cutoff)
                            || dark(gray, width, end, endY + d, cutoff)
                            || dark(gray, width, end + 1, endY + d, cutoff)) vertical++;
                if (vertical < hook * .68f) continue;
                int carried = 0;
                for (int d = Math.round(gap * .18f); d <= outer; d++)
                    if (dark(gray, width, end - d * inward,
                            Math.round(centerY + slope * (end - d * inward - middle)), cutoff)) carried++;
                if (carried > 1) continue;
                int breaks = 0, allowance = Math.round(length * .08f);
                for (int d = 2; d <= length; d++) {
                    int x = end + d * inward;
                    int y = Math.round(centerY + slope * (x - middle));
                    if (!dark(gray, width, x, y - 1, cutoff) && !dark(gray, width, x, y, cutoff)
                            && !dark(gray, width, x, y + 1, cutoff) && ++breaks > allowance) break;
                }
                if (breaks <= allowance) return true;
            }
        }
        return false;
    }

    private static boolean bracketThree(byte[] gray, int width, int height, int x, int y, float gap, int cutoff,
            float below) {
        int left = Math.round(x - gap * .43f), right = Math.round(x + gap * .83f);
        int top = Math.round(y - gap * .76f), bottom = Math.round(y + gap * below);
        var cores = RawNumeralComponents.captureLongWindow(gray, width, height, left, top, right, bottom, cutoff);
        for (var core : cores.components()) {
            if (core.left <= left || core.right >= right || core.top <= top
                    || core.bottom - core.top < gap * .8f) continue;
            int[] pixels = new int[core.size()];
            for (int i = 0; i < pixels.length; i++) pixels[i] = core.pixel(i);
            if (TupletNumeralBeamBand.detachedThree(pixels, width,
                    core.left, core.top, core.right, core.bottom, gap)) return true;
        }
        return false;
    }

    private static boolean dark(byte[] gray, int width, int x, int y, int cutoff) {
        return (gray[y * width + x] & 255) < cutoff;
    }

    private static boolean numberedBracket(List<PlayingTechniqueDetector.Word> numerals, byte[] gray,
            byte[] source, int width, int height, MeasureRegion bar,
            float gap, float left, float mid, float right) {
        float upper = bar.top() * height;
        for (var digit : numerals) {
            float centerX = (digit.left() + digit.right()) * .5f * width;
            float centerY = (digit.top() + digit.bottom()) * .5f * height;
            if (Math.abs(centerX - mid) > gap || centerY < upper - gap * 1.5f || centerY > upper + gap * 1.6f)
                continue;
            int minY = Math.max(1, Math.round(digit.top() * height - gap * .2f));
            int maxY = Math.min(height - Math.round(gap) - 1, Math.round(digit.bottom() * height));
            for (int y = minY; y <= maxY; y++)
                if (hasArms(gray, width, y, gap, left, centerX, right)
                        && (source == gray || hasArms(source, width, y, gap, left, centerX, right)))
                    return true;
        }
        return false;
    }

    private static boolean hasArms(byte[] gray, int width, int y, float gap, float left, float center, float right) {
        int a = Math.round(left), b = Math.round(center - gap * 1.15f);
        int c = Math.round(center + gap * 1.15f), d = Math.round(right);
        int margin = Math.round(gap * 1.5f);
        if (a - margin < 0 || d + margin >= width || b - a < gap || d - c < gap) return false;
        for (int x = a; x <= b; x++) if (!dark(gray, width, x, y)) return false;
        for (int x = c; x <= d; x++) if (!dark(gray, width, x, y)) return false;
        int blank = 0;
        for (int x = b + 1; x < c && blank < 3; x++)
            blank = dark(gray, width, x, y) ? 0 : blank + 1;
        if (blank < 3) return false;
        int leftEnd = a, rightEnd = d;
        while (leftEnd > a - margin && dark(gray, width, leftEnd - 1, y)) leftEnd--;
        while (rightEnd < d + margin && dark(gray, width, rightEnd + 1, y)) rightEnd++;
        if (leftEnd == a - margin || rightEnd == d + margin) return false;
        return hook(gray, width, leftEnd, y, 1, gap) && hook(gray, width, rightEnd, y, -1, gap);
    }

    private static boolean hook(byte[] gray, int width, int end, int y, int inward, float gap) {
        for (int offset = 0; offset <= 2; offset++) {
            int x = end + inward * offset, count = 0, length = Math.round(gap * .65f);
            for (int d = 1; d <= length; d++) if (dark(gray, width, x, y + d)) count++;
            if (count >= length * .85f) return true;
        }
        return false;
    }

    private static boolean dark(byte[] gray, int width, int x, int y) {
        return dark(gray, width, x, y, 175);
    }
}
