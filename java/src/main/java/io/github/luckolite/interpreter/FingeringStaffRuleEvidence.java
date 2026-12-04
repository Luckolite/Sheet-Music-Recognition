// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static io.github.luckolite.interpreter.FingeringAnnotationFilter.SINGLE_SEGUE;
import static io.github.luckolite.interpreter.FingeringAnnotationFilter.captionComponents;
import static io.github.luckolite.interpreter.FingeringAnnotationFilter.captionGlyphHead;

import io.github.luckolite.interpreter.FingeringAnnotationFilter.ChordFingering;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** Staff-rule crossings, stem ownership and raster geometry of fingering annotations. */
final class FingeringStaffRuleEvidence {
    private FingeringStaffRuleEvidence() {}

    /** Detached printed lettering can inherit a nearby beam without having a written shaft. */
    static List<ScoreNoteEvent> detachedSegueBeamAliases(
            List<PlayingTechniqueDetector.Word> words, List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes,
            byte[] gray, int width, int height) {
        Set<ScoreNoteEvent> rejected = Collections.newSetFromMap(new IdentityHashMap<>());
        for (var word : words) {
            if (word.text() == null || !SINGLE_SEGUE.matcher(word.text().strip()).matches())
                continue;
            float left = word.left() * width, right = word.right() * width;
            float top = word.top() * height, bottom = word.bottom() * height;
            for (var staff : staffs) {
                float gap = staff.gap(), floor = staff.bottom();
                if (staff.index() != 0 || staff.count() != 1 || gap < 10 || gap > 25
                        || top < floor || top > floor + gap * .50f
                        || bottom < floor + gap * 2 || bottom > floor + gap * 3.2f
                        || right - left < gap * 5 || right - left > gap * 7.5f)
                    continue;
                int measure = detachedCaptionMeasure(measures, word, staff, height);
                if (measure < 0) continue;
                var region = measures.get(measure);
                var proposals = notes.stream()
                        .filter(n -> n.measureIndex() == measure && captionGlyphHead(n, false, -5, -1)
                                && (n.beamCount() == 2 || n.beamCount() == 3)
                                && n.unbeamedDurationBeats() == 0
                                && insideInk(n, region, staff, List.of(word), gray, width, height))
                        .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure)).toList();
                if (proposals.size() == 2
                        && ownsDetachedSegueGlyphs(proposals, region, staff, word, gray, width, height))
                    rejected.addAll(proposals);
            }
        }
        return rejected.isEmpty() ? notes : notes.stream().filter(n -> !rejected.contains(n)).toList();
    }

    private static boolean ownsDetachedSegueGlyphs(
            List<ScoreNoteEvent> aliases, MeasureRegion bar, PlayingTechniqueDetector.Staff staff,
            PlayingTechniqueDetector.Word word, byte[] gray, int width, int height) {
        var graph = captionComponents(gray, width, height, staff, word);
        if (graph == null) return false;
        float gap = staff.gap();
        var glyphs = graph.components().stream()
                .filter(c -> c.left > graph.left && c.right < graph.right
                        && c.top > graph.top && c.bottom < graph.bottom
                        && c.top > staff.bottom() + gap * .55f
                        && c.right - c.left >= gap * .55f
                        && c.bottom - c.top >= gap && c.bottom - c.top <= gap * 2
                        && c.size() >= gap * 4)
                .sorted(Comparator.comparingInt(c -> c.left)).toList();
        if (glyphs.size() < 3 || glyphs.size() > 5) return false;
        var first = glyphs.get(0);
        var last = glyphs.get(glyphs.size() - 1);
        if (first.right - first.left > gap * 1.1f || last.right - first.left < gap * 4)
            return false;
        float left = bar.left() * width, span = (bar.right() - bar.left()) * width;
        var upper = aliases.get(0);
        var descender = aliases.get(1);
        return Math.abs(first.top - last.top) <= gap * .20f
                && last.bottom - first.bottom >= gap * .33f
                && FingeringNumeralEvidence.ownsTextCenter(first, left + span * upper.positionInMeasure(), upper.pageY() * height, width)
                && FingeringNumeralEvidence.ownsTextCenter(last, left + span * descender.positionInMeasure(),
                        descender.pageY() * height, width)
                && descender.pageY() * height > first.bottom;
    }

    private static int detachedCaptionMeasure(
            List<MeasureRegion> measures, PlayingTechniqueDetector.Word word,
            PlayingTechniqueDetector.Staff staff, int height) {
        int selected = -1;
        for (int i = 0; i < measures.size(); i++) {
            var bar = measures.get(i);
            if (bar.cadenceQuarterBeats() != 0 || word.left() < bar.left() || word.right() > bar.right()
                    || staff.top() < bar.top() * height || staff.bottom() > bar.bottom() * height) continue;
            if (selected >= 0) return -1;
            selected = i;
        }
        return selected;
    }

    static List<PrintedFingeringDigits.Mark> captureChordFingeringThrees(List<PlayingTechniqueDetector.Word> words,
            ScorePageInterpretation score, byte[] gray, byte[] raw, int width, int height) {
        return chordFingeringThrees(words, score.measures(), score.notes(), gray, raw, width, height).stream()
                .map(mark -> new PrintedFingeringDigits.Mark(mark.owner(), 3, PrintedFingeringDigits.Placement.BELOW))
                .distinct().toList();
    }

    static List<ChordFingering> chordFingeringThrees(List<PlayingTechniqueDetector.Word> words,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes, byte[] gray, byte[] raw, int width, int height) {
        if (gray == null || raw == null || gray.length != (long) width * height || gray.length != raw.length)
            return List.of();
        var result = new ArrayList<ChordFingering>();
        for (var word : words) {
            if (!"3".equals(word.text()) && !"43".equals(word.text())) continue;
            float wordLeft = word.left() * width, wordRight = word.right() * width;
            int top = Math.round(word.top() * height), bottom = Math.round(word.bottom() * height);
            int left = Math.round("3".equals(word.text()) ? wordLeft
                    : wordRight - .44f * (wordRight - wordLeft));
            int right = Math.round(wordRight);
            float digitX = (left + right) * .5f, digitY = (top + bottom) * .5f;
            ChordFingering match = null;
            boolean ambiguous = false;
            for (int i = 0; i < notes.size(); i++) {
                var lower = notes.get(i);
                if (!FingeringNumeralEvidence.chordFingeringHead(lower)) continue;
                var bar = measures.get(lower.measureIndex());
                float gap = (bar.bottom() - bar.top()) * height / 8.2f;
                float x = fingeringHeadX(bar, lower, width), y = lower.pageY() * height;
                if (gap < 12 || gap > 23 || Math.abs(digitX - x) > .48f * gap
                        || digitY - y < 4.85f * gap || digitY - y > 6.65f * gap
                        || right - left < 1.1f * gap || right - left > 1.9f * gap
                        || bottom - top < 1.25f * gap || bottom - top > 2.65f * gap) continue;
                int upper = FingeringNumeralEvidence.chordFingeringPartner(notes, i, bar, width, height, gap, x, y);
                if (upper < 0) continue;
                var companion = notes.get(upper);
                float ax = fingeringHeadX(bar, companion, width), ay = companion.pageY() * height;
                var observed = staffRuleThree(gray, width, height, left, top, right, bottom, digitX, digitY, gap);
                if (observed == null || !Arrays.equals(observed,
                        staffRuleThree(raw, width, height, left, top, right, bottom, digitX, digitY, gap))
                        || !ownsFingeringShaft(gray, width, height, x, y, ax, ay, observed[0], gap)
                        || !ownsFingeringShaft(raw, width, height, x, y, ax, ay, observed[0], gap)) continue;
                if (match != null) {
                    ambiguous = true;
                    break;
                }
                match = new ChordFingering(i, left, observed[0], right, observed[1]);
            }
            if (!ambiguous && match != null) result.add(match);
        }
        return result;
    }

    /** A typographic loop across the lowest staff rule can appear as a second head. */
    static List<ScoreNoteEvent> removeStaffRuleFingeringLobes(
            List<PlayingTechniqueDetector.Word> words, List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes, byte[] gray, int width, int height) {
        var digits = words.stream().filter(word -> word.text() != null
                && (word.text().strip().equals("3") || word.text().strip().equals("8"))).toList();
        if (digits.isEmpty()) return notes;
        List<ScoreNoteEvent> removed = new ArrayList<>();
        for (var note : notes) {
            int index = note.measureIndex();
            if (index < 0 || index >= measures.size()
                    || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || note.staffIndex() != 0 || note.staffCount() != 1 || note.staffStep() != 0
                    || note.stemDirection() != 0 || note.beamCount() != 3 || note.tupletDivisor() != 1
                    || note.augmentationDots() != 0 || note.unbeamedDurationBeats() != 0
                    || note.tiedFromPrevious() || note.boundaryTies() != 0
                    || (note.articulations() & NoteOrnament.GRACE) != 0) continue;
            var measure = measures.get(index);
            float x = fingeringHeadX(measure, note, width), y = note.pageY() * height;
            for (var staff : staffs) {
                float gap = staff.gap();
                if (staff.index() != 0 || staff.count() != 1 || gap < 10 || gap > 25
                        || staff.top() < measure.top() * height || staff.bottom() > measure.bottom() * height
                        || Math.abs(y - staff.bottom()) > gap * .48f) continue;
                for (var digit : digits) {
                    float left = digit.left() * width, right = digit.right() * width;
                    float top = digit.top() * height, bottom = digit.bottom() * height;
                    if (x <= left || x >= right || y <= top || y >= bottom
                            || Math.abs((left + right) * .5f - x) > gap * .23f
                            || right - left < gap * .95f || right - left > gap * 1.75f
                            || bottom - top < gap * 1.2f || bottom - top > gap * 2.15f
                            || printedStemBeyondWord(gray, width, height, x, y, top, bottom, gap)
                            || !twoLobesOnStaffRule(gray, width, height, x, y, gap, left, right, bottom)
                            || !hasIndependentUpperBeam(gray, width, height, measure, notes, note, x, y, gap))
                        continue;
                    removed.add(note);
                    break;
                }
                if (removed.contains(note)) break;
            }
        }
        return removed.isEmpty() ? notes : notes.stream().filter(note -> !removed.contains(note)).toList();
    }

    static float fingeringHeadX(MeasureRegion measure, ScoreNoteEvent note, int width) {
        return (measure.left() + (measure.right() - measure.left()) * note.positionInMeasure()) * width;
    }

    static boolean hasIndependentUpperBeam(
            byte[] gray, int width, int height, MeasureRegion measure, List<ScoreNoteEvent> notes,
            ScoreNoteEvent alias, float x, float y, float gap) {
        ScoreNoteEvent left = null, center = null, right = null;
        for (var note : notes) {
            if (note.measureIndex() != alias.measureIndex() || note.staffIndex() != 0
                    || note.staffCount() != 1 || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.stemDirection() != -1 || note.beamCount() != 2
                    || note.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || (note.articulations() & NoteOrnament.GRACE) != 0) continue;
            float dx = fingeringHeadX(measure, note, width) - x, dy = y - note.pageY() * height;
            if (dy < gap * 5.1f || dy > gap * 7.7f) continue;
            if (Math.abs(dx) <= gap * .24f) {
                if (center != null) return false;
                center = note;
            } else if (dx >= -gap * 2.35f && dx <= -gap * 1.64f) {
                if (left != null) return false;
                left = note;
            } else if (dx <= gap * 2.35f && dx >= gap * 1.64f) {
                if (right != null) return false;
                right = note;
            }
        }
        if (left == null || center == null || right == null) return false;
        float a = left.pageY() * height, b = center.pageY() * height, c = right.pageY() * height;
        if (b - a < gap * .34f || b - a > gap * .68f
                || c - b < gap * .34f || c - b > gap * .68f) return false;
        float centerX = fingeringHeadX(measure, center, width);
        return PrintedTupletBeamOwner.connectedHeads(gray, width, height,
                    fingeringHeadX(measure, left, width), a, centerX, b, gap, -1)
                && PrintedTupletBeamOwner.connectedHeads(gray, width, height,
                    centerX, b, fingeringHeadX(measure, right, width), c, gap, -1);
    }

    /** OCR can call a notehead and its short ledger a digit. An attached shaft
     * continuing well outside that text box is independent musical evidence. */
    static boolean printedStemBeyondWord(
            byte[] gray,
            int width,
            int height,
            float x,
            float y,
            float top,
            float bottom,
            float gap) {
        int limit = 170;
        int local =
                BeamInkThreshold.at(
                        gray,
                        width,
                        height,
                        Math.round(x),
                        Math.round(top - gap),
                        Math.round(bottom + gap),
                        gap);
        if (local < 153) limit = Math.min(limit, local + 15);
        for (int direction : new int[] {-1, 1})
            for (int offset = Math.round(gap * .35f); offset <= Math.round(gap * .9f); offset++) {
                int xx = Math.round(x) - direction * offset;
                if (xx < 0 || xx >= width) continue;
                int end =
                        Math.round(
                                direction < 0
                                        ? Math.min(y - gap * 2, top - gap * .7f)
                                        : Math.max(y + gap * 2, bottom + gap * .7f));
                if (end < 0 || end >= height || Math.abs(end - y) > gap * 5) continue;
                int ink = 0, total = 0, run = 0, longestBlank = 0;
                for (int yy = Math.round(y); direction * (end - yy) >= 0; yy += direction) {
                    total++;
                    if ((gray[yy * width + xx] & 255) < limit) {
                        ink++;
                        run = 0;
                    } else {
                        run++;
                        longestBlank = Math.max(longestBlank, run);
                    }
                }
                if (total >= gap * 1.9f
                        && ink >= total * .9f
                        && longestBlank <= Math.max(1, Math.round(gap * .15f))) return true;
            }
        return false;
    }

    static boolean twoLobesOnStaffRule(
            byte[] gray, int width, int height, float x, float y, float gap,
            float opticalLeft, float opticalRight, float opticalBottom) {
        int l = Math.round(opticalLeft), r = Math.round(opticalRight);
        int margin = Math.round(gap * .45f);
        int start = Math.round(y - gap * .55f), end = Math.round(y + gap * .18f);
        if (l < margin || r + margin >= width || start < gap || end + gap >= height) return false;
        int lineTop = -1, lineBottom = -1;
        for (int row = start; row <= end; row++) {
            boolean connects = true;
            for (int offset = 1; offset <= margin; offset++) {
                if ((gray[row * width + l-offset] & 255) > 165
                        || (gray[row * width + r+offset] & 255) > 165) connects = false;
            }
            if (!connects) continue;
            if (lineBottom >= 0 && lineBottom + 1 != row) return false;
            if (lineTop < 0) lineTop = row;
            lineBottom = row;
        }
        if (lineTop < 0 || lineBottom - lineTop + 1 > gap * .31f
                || y - lineBottom < .6f || y - lineBottom > gap * .24f) return false;
        int t = lineTop - Math.round(gap * .76f), bottom = Math.round(opticalBottom);
        if (t < 0 || bottom >= height || bottom <= lineBottom) return false;
        var topInk = RawNumeralComponents.capture(gray, width, height, l, t, r, lineTop - 1, () -> {}, () -> {});
        var bottomInk = RawNumeralComponents.capture(
                gray, width, height, l, lineBottom + 1, r, bottom, () -> {}, () -> {});
        var upper = joinedLobe(topInk, l, r, x, gap, .40f, .77f);
        var lower = joinedLobe(bottomInk, l, r, x, gap, .20f, .48f);
        if (upper == null || lower == null || upper.top <= t || upper.bottom != lineTop - 1
                || lower.top != lineBottom + 1 || lower.bottom >= bottom
                || y < lower.top || y > lower.bottom) return false;
        int openingRows = 0;
        for (int row = upper.top + 1; row < upper.bottom; row++) {
            boolean leftInk = false, rightInk = false;
            int white = 0;
            for (int col = upper.left; col <= upper.right; col++) {
                if ((gray[row * width + col] & 255) <= 165) {
                    if (col < x) leftInk = true;
                    else if (col > x) rightInk = true;
                } else if (leftInk && !rightInk) white++;
            }
            if (leftInk && rightInk && white >= 2) openingRows++;
        }
        return openingRows >= 2;
    }

    static RawNumeralComponents.Component joinedLobe(
            RawNumeralComponents ink, int left, int right, float x, float gap, float minHeight, float maxHeight) {
        RawNumeralComponents.Component found = null;
        for (var shape : ink.components()) {
            float w = shape.right - shape.left + 1, h = shape.bottom - shape.top + 1;
            if (w < gap * .55f || w > gap * .99f || h < gap * minHeight || h > gap * maxHeight
                    || shape.left <= left || shape.right >= right
                    || Math.abs((shape.left + shape.right) * .5f - x) > gap * .22f) continue;
            if (found != null) return null;
            found = shape;
        }
        return found;
    }

    static int[] staffRuleThree(byte[] ink, int width, int height, int left, int top,
            int right, int bottom, float x, float y, float gap) {
        int reach = Math.round(.30f * gap);
        if (left < reach || right + reach >= width || top < 2 || bottom + 2 >= height
                || printedStemBeyondWord(ink, width, height, x, y, top, bottom, gap)) return null;
        int stride = right - left + 1, rows = bottom - top + 1;
        byte[] glyphInk = new byte[stride * rows];
        for (int row = top; row <= bottom; row++) {
            boolean rule = true;
            for (int dx = 1; dx <= reach; dx++)
                if ((ink[row * width + left - dx] & 255) >= 165
                        || (ink[row * width + right + dx] & 255) >= 165) rule = false;
            int to = (row - top) * stride;
            if (rule) Arrays.fill(glyphInk, to, to + stride, (byte) 255);
            else System.arraycopy(ink, row * width + left, glyphInk, to, stride);
        }
        var lobes = RawNumeralComponents.capture(glyphInk, stride, rows, 0, 0, stride - 1, rows - 1,
                165, () -> {}, () -> {}).components().stream()
                .filter(c -> c.size() >= gap * gap * .07f).sorted(Comparator.comparingInt(c -> c.top)).toList();
        if (lobes.size() != 2) return null;
        var a = lobes.get(0);
        var b = lobes.get(1);
        if (b.top - a.bottom < 2 || b.top - a.bottom > .34f * gap
                || b.bottom - a.top < .9f * gap || b.bottom - a.top > 1.45f * gap
                || a.left > b.right || b.left > a.right || Math.abs(a.right - b.right) > .43f * gap)
            return null;
        return new int[]{top + a.top, top + b.bottom};
    }

    static boolean insideInk(ScoreNoteEvent n, MeasureRegion region,
            PlayingTechniqueDetector.Staff staff, List<PlayingTechniqueDetector.Word> words,
            byte[] gray, int width, int height) {
        float x=(region.left()+n.positionInMeasure()*(region.right()-region.left()))*width;
        float y=n.pageY()*height, gap=staff.gap();
        for (var word:words) {
            float t=word.top()*height,b=word.bottom()*height;
            if (x<word.left()*width || x>word.right()*width || y<t || y>b
                    || printedStemBeyondWord(gray,width,height,x,y,t,b,gap)) continue;
            int ink=0;
            for(int yy=Math.max(0,Math.round(y-gap*.33f));yy<=Math.min(height-1,Math.round(y+gap*.33f));yy++) {
                float staffLine=(staff.bottom()-yy)/gap;
                if(staffLine>=-.22f && staffLine<=4.22f
                        && Math.abs(staffLine-Math.round(staffLine))<.22f) continue;
                for(int xx=Math.max(0,Math.round(x-gap*.34f));xx<=Math.min(width-1,Math.round(x+gap*.34f));xx++)
                    if((gray[yy*width+xx]&255)<160) ink++;
            }
            if (ink>=gap*.7f) return true;
        }
        return false;
    }

    static boolean opposingFingerCurve(byte[] ink, int width, int height,
            float x, float floor, float gap, boolean opening) {
        int left = Math.round(x + (opening ? -1.35f : .30f) * gap);
        int right = Math.round(x + (opening ? -.37f : 1.2f) * gap);
        int first = Math.round(floor - gap), last = Math.round(floor + 1.2f * gap);
        int center = Math.round(floor);
        int clear = Math.round(gap * .22f);
        if (left < 0 || right >= width || first < 0 || last >= height) return false;
        for (int side : new int[] {-1, 1}) {
            var columns = new ArrayList<Float>();
            for (int row = center + side * clear; row >= first && row <= last; row += side) {
                int body = 0, sum = 0;
                for (int col = left; col <= right; col++) {
                    if ((ink[row * width + col] & 255) >= 165) continue;
                    body++;
                    sum += col;
                }
                if (body > 0 && body <= gap * .48f) columns.add(sum / (float)body);
                else if (!columns.isEmpty()) break;
            }
            if (columns.size() < 5) return false;
            int n = columns.size();
            float near = (columns.get(0) + columns.get(1)) * .5f;
            float far = (columns.get(n - 1) + columns.get(n - 2)) * .5f;
            if ((opening ? 1 : -1) * (far - near) < gap * .08f) return false;
        }
        return true;
    }

    static boolean ownsFingeringShaft(byte[] ink, int width, int height, float x, float y,
            float ax, float ay, int digitTop, float gap) {
        var budget = new PrintedBeamShafts.Budget(70_000);
        for (var shaft : PrintedBeamShafts.at(ink, width, height, x, y, gap, budget)) {
            if (shaft.direction() != 1 || shaft.endY() > digitTop || digitTop - shaft.endY() > 2.45f * gap)
                continue;
            for (var upper : PrintedBeamShafts.at(ink, width, height, ax, ay, gap, budget))
                if (upper.direction() == 1 && upper.left() <= shaft.right() && shaft.left() <= upper.right()
                        && Math.abs(shaft.endY() - upper.endY()) <= 2) return true;
        }
        return false;
    }

    static int verticalInk(byte[] gray,int width,int x,int y,int radius) {
        int dark=0;
        for(int dy=-radius;dy<=radius;dy++) if((gray[(y+dy)*width+x]&255)<165) dark++;
        return dark;
    }
}
