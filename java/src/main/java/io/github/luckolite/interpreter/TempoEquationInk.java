// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static io.github.luckolite.interpreter.TempoChangeDetector.RANGE_EQUATION;
import io.github.luckolite.interpreter.TempoChangeDetector.TempoRange;
import io.github.luckolite.interpreter.TempoChangeDetector.BeatGlyph;
import io.github.luckolite.interpreter.TempoChangeDetector.ProvedTempo;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Proof of printed tempo equation ink, including notes, digits, and equals signs. */
final class TempoEquationInk {
    private TempoEquationInk() {}

    private record InkRun(int left, int right, int top, int bottom) {
        int height() { return bottom - top + 1; }
    }

    /** OCR can include the beat glyph even when its text begins at the equals sign. */
    static boolean beforePrintedEquals(int[] part, List<int[]> parts, int height) {
        for (int i = 0; i < parts.size(); i++) {
            var a = parts.get(i);
            int aw = a[2] - a[0] + 1, ah = a[3] - a[1] + 1;
            if (a[0] <= part[2]
                    || a[0] - part[2] > height
                    || aw < 3
                    || aw < ah * 2
                    || ah > height * .2f) continue;
            for (int j = i + 1; j < parts.size(); j++) {
                var b = parts.get(j);
                int bw = b[2] - b[0] + 1, bh = b[3] - b[1] + 1;
                if (bw < 3 || bw < bh * 2 || bh > height * .2f) continue;
                float separation = Math.abs((a[1] + a[3] - b[1] - b[3]) * .5f);
                int overlap = Math.min(a[2], b[2]) - Math.max(a[0], b[0]) + 1;
                if (overlap >= Math.max(aw, bw) * .7f
                        && separation >= 2
                        && separation <= height * .5f) return true;
            }
        }
        return false;
    }

    /** Retain an earlier verbal prefix, but never let OCR padding move a proved equation right. */
    static float provedEquationLeft(
            MeasureNumberReconciler.NumberToken token,
            byte[] gray,
            int width,
            int height,
            int equals) {
        int digitHeight = printedDigitHeight(token, gray, width, height);
        int[] light = {-1, -1}, dark = {-1, -1};
        double a =
                printedBeatUnitWithDigitHeight(
                        token, gray, width, height, equals, 200, digitHeight, light);
        double b =
                printedBeatUnitWithDigitHeight(
                        token, gray, width, height, equals, 165, digitHeight, dark);
        if (!Double.isFinite(a)
                || !Double.isFinite(b)
                || Math.abs(a - b) > .001
                || light[0] < 0
                || dark[0] < 0
                || Math.abs(light[0] - dark[0]) > 2) return token.annotationLeft();
        return Math.min(token.annotationLeft(), Math.min(light[0], dark[0]) / (float) width);
    }

    static List<ScoreNoteEvent> withoutBeatGlyphs(
            List<ScoreNoteEvent> notes, List<MeasureRegion> measures,
            List<BeatGlyph> glyphs, int width, int height) {
        if (glyphs.isEmpty()) return notes;
        var filtered = new ArrayList<>(notes);
        for (var glyph : glyphs) {
            int owner = -1;
            for (int i = 0; i < filtered.size(); i++) {
                var note = filtered.get(i);
                if (note.measureIndex() != glyph.measure()
                        || note.kind() != ScoreNoteEvent.Kind.PITCHED
                        || note.staffStep() < 9 || note.tiedFromPrevious() || note.beamCount() != 0
                        || (note.articulations() & NoteOrnament.GRACE) != 0) continue;
                var bar = measures.get(note.measureIndex());
                float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
                float y = note.pageY() * height;
                if (x < glyph.left() || x > glyph.right() || y < glyph.top() || y > glyph.bottom()
                        || Math.abs(x - glyph.headX()) > (glyph.right() - glyph.left()) * .46f
                        || Math.abs(y - glyph.headY()) > (glyph.bottom() - glyph.top()) * .23f) continue;
                if (owner >= 0) { owner = -1; break; }
                owner = i;
            }
            if (owner < 0) continue;
            var alias = filtered.remove(owner);
            float rests = alias.leadingRestBeats() + alias.followingRestBeats();
            if (rests > 0 && owner < filtered.size()) {
                var next = filtered.get(owner);
                if (next.measureIndex() == alias.measureIndex()
                        && next.staffIndex() == alias.staffIndex()
                        && next.staffCount() == alias.staffCount()
                        && next.leadingRestBeats() < rests)
                    filtered.set(owner, next.withLeadingRest(rests));
            }
        }
        return filtered.size() == notes.size() ? notes : List.copyOf(filtered);
    }

    static boolean tempoColumnHasInk(byte[] gray, int width, int x, int top, int bottom) {
        for (int y = top; y <= bottom; y++) if ((gray[y * width + x] & 255) <= 155) return true;
        return false;
    }

    /** A range is one tempo direction. Use its lower bound and verify the printed dash and equation. */
    static TempoRange printedTempoRange(
            PlayingTechniqueDetector.Word word, byte[] gray, int width, int height) {
        var syntax = RANGE_EQUATION.matcher(word.text().trim());
        if (!syntax.matches() || !Float.isFinite(word.left()) || !Float.isFinite(word.right())
                || !Float.isFinite(word.top()) || !Float.isFinite(word.bottom())
                || word.left() < 0 || word.top() < 0 || word.right() > 1 || word.bottom() > 1)
            return null;
        int lower = Integer.parseInt(syntax.group(1)), upper = Integer.parseInt(syntax.group(2));
        if (lower < 30 || upper < lower || upper > 400) return null;
        int left = Math.round(word.left() * width), right = Math.round(word.right() * width);
        int top = Math.round(word.top() * height), bottom = Math.round(word.bottom() * height);
        if (left >= right || top >= bottom || (long) (right - left) * (bottom - top) > 500_000)
            return null;
        var runs = new ArrayList<InkRun>();
        int start = -1, runTop = bottom, runBottom = top;
        for (int x = left; x <= right; x++) {
            int first = bottom, last = -1;
            if (x < right) for (int y = top; y < bottom; y++) {
                if ((gray[y * width + x] & 255) < 155) {
                    first = Math.min(first, y);
                    last = y;
                }
            }
            if (last >= 0) {
                if (start < 0) start = x;
                runTop = Math.min(runTop, first);
                runBottom = Math.max(runBottom, last);
            } else if (start >= 0) {
                runs.add(new InkRun(start, x - 1, runTop, runBottom));
                start = -1;
                runTop = bottom;
                runBottom = top;
            }
        }
        TempoRange result = null;
        for (int index = 1; index + 1 < runs.size(); index++) {
            var dash = runs.get(index);
            var lastDigit = runs.get(index - 1);
            var firstUpper = runs.get(index + 1);
            int digitHeight = Math.min(lastDigit.height(), firstUpper.height());
            if (digitHeight < 6 || dash.height() > digitHeight * .25f
                    || dash.right() - dash.left() + 1 < dash.height() * 2
                    || dash.top() <= Math.max(lastDigit.top(), firstUpper.top())
                    || dash.bottom() >= Math.min(lastDigit.bottom(), firstUpper.bottom())) continue;
            TempoRange candidate = null;
            int digitTop = lastDigit.top(), digitBottom = lastDigit.bottom();
            for (int i = index - 1; i >= 0 && i >= index - syntax.group(1).length(); i--) {
                var firstDigit = runs.get(i);
                if (firstDigit.height() < digitHeight * .65f) break;
                digitTop = Math.min(digitTop, firstDigit.top());
                digitBottom = Math.max(digitBottom, firstDigit.bottom());
                var token = new MeasureNumberReconciler.NumberToken(lower,
                        firstDigit.left() / (float) width, digitTop / (float) height,
                        (lastDigit.right() + 1) / (float) width, (digitBottom + 1) / (float) height,
                        word.left());
                int equals = equalsSignLeft(token, gray, width, height);
                if (equals < left || equals >= firstDigit.left()) continue;
                double unit = printedBeatUnit(token, gray, width, height, equals, 200);
                if (!Double.isFinite(unit)) unit = printedBeatUnit(token, gray, width, height, equals, 165);
                if (Double.isFinite(unit)) candidate = new TempoRange(token, equals);
            }
            if (candidate == null) continue;
            if (result != null) return null;
            result = candidate;
        }
        return result;
    }

    static boolean hasPrintedDecimalPoint(
            MeasureNumberReconciler.NumberToken integerPart, byte[] gray, int width, int height) {
        int edge = Math.round(integerPart.right() * width);
        int top = Math.round(integerPart.top() * height);
        int bottom = Math.round(integerPart.bottom() * height);
        int digitHeight = bottom - top + 1;
        int limit = Math.min(width - 1, edge + Math.round(digitHeight * .5f));
        int first = -1, last = -1;
        for (int x = edge + 1; x <= limit; x++) {
            boolean hasInk = false;
            for (int y = top; y <= bottom; y++) {
                if ((gray[y * width + x] & 255) > 155) continue;
                if (y < bottom - digitHeight * .35f) return false;
                hasInk = true;
            }
            if (!hasInk) {
                if (first >= 0) break;
                continue;
            }
            if (first < 0) first = x;
            last = x;
        }
        return first > edge + 1 && last < limit && last - first + 1 >= 2
                && last - first + 1 <= digitHeight * .35f;
    }

    /** OCR direction padding may cross the staff even though the actual digits do not. */
    static MeasureNumberReconciler.NumberToken printedDigitBounds(
            MeasureNumberReconciler.NumberToken token, byte[] gray, int width, int height) {
        int top = height, bottom = -1, count = 0;
        for (int y = Math.max(0, Math.round(token.top() * height));
                y <= Math.min(height - 1, Math.round(token.bottom() * height));
                y++)
            for (int x = Math.max(0, Math.round(token.left() * width));
                    x <= Math.min(width - 1, Math.round(token.right() * width));
                    x++)
                if ((gray[y * width + x] & 255) <= 125) {
                    top = Math.min(top, y);
                    bottom = Math.max(bottom, y);
                    count++;
                }
        if (count < 6 || bottom - top < 3) return token;
        // Generous OCR padding can include a separated slur or staff stroke.
        // Retain the dominant tall digit band only when every other band is thin.
        List<int[]> bands = new ArrayList<>();
        int start = -1;
        for (int y = top; y <= bottom + 1; y++) {
            boolean ink = false;
            if (y <= bottom)
                for (int x = Math.max(0, Math.round(token.left() * width));
                        x <= Math.min(width - 1, Math.round(token.right() * width));
                        x++)
                    if ((gray[y * width + x] & 255) <= 125) {
                        ink = true;
                        break;
                    }
            if (ink && start < 0) start = y;
            if (!ink && start >= 0) {
                bands.add(new int[] {start, y - 1});
                start = -1;
            }
        }
        if (bands.size() > 1) {
            int[] main =
                    bands.stream()
                            .max(Comparator.comparingInt(b -> b[1] - b[0]))
                            .orElseThrow(java.util.NoSuchElementException::new);
            int span = main[1] - main[0] + 1;
            boolean separate = span >= 6;
            for (int[] band : bands)
                if (band != main) {
                    int clearance = Math.max(main[0] - band[1] - 1, band[0] - main[1] - 1);
                    if (band[1] - band[0] + 1 > span * .3f || clearance < span * .3f)
                        separate = false;
                }
            if (separate) {
                top = main[0];
                bottom = main[1];
            }
        }
        return new MeasureNumberReconciler.NumberToken(
                token.value(),
                token.left(),
                top / (float) height,
                token.right(),
                (bottom + 1) / (float) height,
                token.annotationLeft());
    }

    /** Two separated, short horizontal ink bands immediately left of the BPM digits. */
    static int equalsSignLeft(
            MeasureNumberReconciler.NumberToken token, byte[] gray, int width, int height) {
        int strong = equalsSignLeft(token, gray, width, height, 125);
        if (strong >= 0) return strong;
        // Faded scans may retain two separated rules only at a lighter level.
        // Require pale paper first; do not turn shadow texture into an equals sign.
        int unit = Math.max(3, Math.round((token.bottom() - token.top()) * height));
        int left = Math.max(0, Math.round(token.left() * width) - unit * 2);
        int right = Math.min(width - 1, Math.round(token.right() * width));
        int top = Math.max(0, Math.round(token.top() * height)),
                bottom = Math.min(height - 1, Math.round(token.bottom() * height));
        int total = 0, paper = 0;
        for (int y = top; y <= bottom; y++)
            for (int x = left; x <= right; x++) {
                total++;
                if ((gray[y * width + x] & 255) >= 230) paper++;
            }
        return total > 0 && paper >= total * .6f
                ? equalsSignLeft(token, gray, width, height, 175)
                : -1;
    }

    static int equalsSignLeft(
            MeasureNumberReconciler.NumberToken token,
            byte[] gray,
            int width,
            int height,
            int inkLimit) {
        return equalsSignLeft(token, gray, width, height, inkLimit, -1);
    }

    static int equalsSignLeft(
            MeasureNumberReconciler.NumberToken token,
            byte[] gray,
            int width,
            int height,
            int inkLimit,
            int provedTextLeft) {
        int tokenLeft = Math.max(0, Math.round(token.left() * width));
        int tokenRight = Math.min(width - 1, Math.round(token.right() * width));
        int tokenTop = Math.max(0, Math.round(token.top() * height));
        int tokenBottom = Math.min(height - 1, Math.round(token.bottom() * height));
        int tokenWidth = Math.max(2, tokenRight - tokenLeft + 1);
        int tokenHeight = Math.max(3, tokenBottom - tokenTop + 1);
        // Whole-line OCR can pad small tempo digits with the taller direction
        // text or parentheses. Size the equals strokes from the digits' ink,
        // not that padding, while preserving the original search/anchor bounds.
        int inkTop = height, inkBottom = -1;
        for (int y = tokenTop; y <= tokenBottom; y++)
            for (int x = tokenLeft; x <= tokenRight; x++)
                if ((gray[y * width + x] & 255) <= inkLimit) {
                    inkTop = Math.min(inkTop, y);
                    inkBottom = Math.max(inkBottom, y);
                }
        if (inkBottom >= inkTop) tokenHeight = Math.max(3, inkBottom - inkTop + 1);
        int left = Math.max(0, tokenLeft - Math.max(tokenWidth, tokenHeight * 2));
        if (provedTextLeft >= 0) left = Math.max(0, provedTextLeft);
        int right = Math.min(width - 1, tokenLeft - 1);
        int top = Math.max(0, tokenTop - tokenHeight / 4);
        int bottom = Math.min(height - 1, tokenBottom + tokenHeight / 4);
        if (right < left || bottom < top) return -1;
        // An equals sign is two disconnected, aligned horizontal strokes. Counting arbitrary
        // dark scanlines also counts letter tops/bottoms in titles such as "Op. 101".
        int rw = right - left + 1, rh = bottom - top + 1;
        boolean[] visited = new boolean[rw * rh];
        int[] queue = new int[rw * rh];
        List<int[]> bands = new ArrayList<>();
        for (int sy = 0; sy < rh; sy++)
            for (int sx = 0; sx < rw; sx++) {
                int seed = sy * rw + sx;
                if (visited[seed] || (gray[(top + sy) * width + left + sx] & 0xff) > inkLimit)
                    continue;
                int read = 0, size = 1, minX = sx, maxX = sx, minY = sy, maxY = sy;
                queue[0] = seed;
                visited[seed] = true;
                while (read < size) {
                    int point = queue[read++], x = point % rw, y = point / rw;
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                    for (int dy = -1; dy <= 1; dy++)
                        for (int dx = -1; dx <= 1; dx++) {
                            int nx = x + dx, ny = y + dy;
                            if (nx < 0 || ny < 0 || nx >= rw || ny >= rh) continue;
                            int next = ny * rw + nx;
                            if (!visited[next]
                                    && (gray[(top + ny) * width + left + nx] & 0xff) <= inkLimit) {
                                visited[next] = true;
                                queue[size++] = next;
                            }
                        }
                }
                int bw = maxX - minX + 1, bh = maxY - minY + 1;
                if (bw >= Math.max(3, Math.round(tokenHeight * .22f))
                        && bw >= bh * 2
                        && bw <= tokenHeight * 1.5f
                        && bh <= Math.max(2, tokenHeight * .28f))
                    bands.add(new int[] {minX, maxX, minY, maxY});
            }
        int minimumSeparation = Math.max(2, Math.round(tokenHeight * .12f));
        int maximumSeparation = Math.max(minimumSeparation, Math.round(tokenHeight * .82f));
        for (int first = 0; first < bands.size(); first++)
            for (int second = first + 1; second < bands.size(); second++) {
                int[] a = bands.get(first), b = bands.get(second);
                float separation = Math.abs((b[2] + b[3] - a[2] - a[3]) * .5f);
                int overlap = Math.min(a[1], b[1]) - Math.max(a[0], b[0]) + 1;
                int wider = Math.max(a[1] - a[0] + 1, b[1] - b[0] + 1);
                if (overlap >= wider * .7f
                        && separation >= minimumSeparation
                        && separation <= maximumSeparation) return left + Math.min(a[0], b[0]);
            }
        return -1;
    }

    /** Quarter-beat length of a tempo note, retaining hollow heads, flags and augmentation dots. */
    static double printedBeatUnit(
            MeasureNumberReconciler.NumberToken token,
            byte[] gray,
            int width,
            int height,
            int equalsLeft) {
        int digitHeight = printedDigitHeight(token, gray, width, height);
        int[] light = {-1, -1};
        double normal =
                printedBeatUnitWithDigitHeight(
                        token, gray, width, height, equalsLeft, 200, digitHeight, light);
        double core =
                printedBeatUnitWithDigitHeight(
                        token, gray, width, height, equalsLeft, 165, digitHeight);
        if ((normal == .5 || normal == .75) && equalsLeft - light[1] > digitHeight) {
            int[] dark = {-1, -1};
            double separated = printedBeatUnitWithDigitHeight(
                    token, gray, width, height, equalsLeft, 125, digitHeight, dark);
            // Dark ink can separate a closer beat note from an abutting tempo word.
            // Require a different stem near the equals sign before replacing a flag.
            if ((separated == 1 || separated == 1.5)
                    && dark[1] - light[1] >= digitHeight * .65f
                    && equalsLeft - dark[1] <= digitHeight * .75f) return separated;
        }
        if (!Double.isFinite(normal)) normal = Double.isFinite(core) ? core : 1;
        if (!Double.isFinite(core)) core = normal;
        // A light scan bridge can attach the dot to its notehead. Only use the
        // darker segmentation to recover a complete dot, not to erase faint ink.
        return core == normal * 1.5 || normal == 1 && (core == 2 || core == 3) ? core : normal;
    }

    static double printedBeatUnit(
            MeasureNumberReconciler.NumberToken token,
            byte[] gray,
            int width,
            int height,
            int equalsLeft,
            int inkLimit) {
        return printedBeatUnitWithDigitHeight(
                token,
                gray,
                width,
                height,
                equalsLeft,
                inkLimit,
                printedDigitHeight(token, gray, width, height));
    }

    static int printedDigitHeight(
            MeasureNumberReconciler.NumberToken token, byte[] gray, int width, int height) {
        int unit = Math.max(3, Math.round((token.bottom() - token.top()) * height));
        // OCR boxes may include generous vertical padding (ML Kit's 38px box surrounds
        // 23px digits here). Measure the printed ink before comparing note/dot geometry.
        int inkTop = height, inkBottom = -1;
        for (int y = Math.max(0, Math.round(token.top() * height));
                y <= Math.min(height - 1, Math.round(token.bottom() * height));
                y++)
            for (int x = Math.max(0, Math.round(token.left() * width));
                    x <= Math.min(width - 1, Math.round(token.right() * width));
                    x++)
                if ((gray[y * width + x] & 255) <= 125) {
                    inkTop = Math.min(inkTop, y);
                    inkBottom = Math.max(inkBottom, y);
                }
        if (inkBottom >= inkTop) unit = Math.max(3, inkBottom - inkTop + 1);
        return unit;
    }

    static double printedBeatUnitWithDigitHeight(
            MeasureNumberReconciler.NumberToken token,
            byte[] gray,
            int width,
            int height,
            int equalsLeft,
            int inkLimit,
            int unit) {
        return printedBeatUnitWithDigitHeight(
                token, gray, width, height, equalsLeft, inkLimit, unit, null);
    }

    static double printedBeatUnitWithDigitHeight(
            MeasureNumberReconciler.NumberToken token,
            byte[] gray,
            int width,
            int height,
            int equalsLeft,
            int inkLimit,
            int unit,
            int[] anchor) {
        int left = Math.max(0, equalsLeft - unit * 3), right = equalsLeft - 1;
        int top = Math.max(0, Math.round(token.top() * height) - unit);
        int bottom = Math.min(height - 1, Math.round(token.bottom() * height) + unit / 3);
        int rw = right - left + 1, rh = bottom - top + 1;
        if (rw <= 0 || rh <= 0) return Double.NaN;
        boolean[] seen = new boolean[rw * rh];
        int[] queue = new int[seen.length];
        List<int[]> parts = new ArrayList<>();
        for (int sy = 0; sy < rh; sy++)
            for (int sx = 0; sx < rw; sx++) {
                int seed = sy * rw + sx;
                if (seen[seed] || (gray[(top + sy) * width + left + sx] & 255) > inkLimit) continue;
                int count = 1, read = 0, minX = sx, maxX = sx, minY = sy, maxY = sy;
                seen[seed] = true;
                queue[0] = seed;
                while (read < count) {
                    int at = queue[read++], x = at % rw, y = at / rw;
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                    for (int dy = -1; dy <= 1; dy++)
                        for (int dx = -1; dx <= 1; dx++) {
                            int nx = x + dx, ny = y + dy;
                            if (nx < 0 || ny < 0 || nx >= rw || ny >= rh) continue;
                            int next = ny * rw + nx;
                            if (!seen[next]
                                    && (gray[(top + ny) * width + left + nx] & 255) <= inkLimit) {
                                seen[next] = true;
                                queue[count++] = next;
                            }
                        }
                }
                parts.add(new int[] {left + minX, left + maxX, top + minY, top + maxY, count});
            }
        // The beat note sits closest to the equals sign. An adjacent tempo word
        // can contain a tall filled letter that otherwise satisfies the glyph bounds.
        parts.sort(Comparator.<int[]>comparingInt(part -> part[1]).reversed());
        for (int[] note : parts) {
            int nw = note[1] - note[0] + 1, nh = note[3] - note[2] + 1;
            if (nh < unit * .85f || nh > unit * 2.8f || nw < unit * .25f || nw > unit * 1.5f)
                continue;
            // Small metronome glyphs can be shorter than adjacent bold BPM digits.
            // Admit the smaller silhouette only when its head encloses a paper pocket.
            int[] pocket = closedTempoHead(gray, width, note, unit, inkLimit);
            if (nh < unit * 1.2f && pocket == null) continue;
            // The head's centre is dark for a quarter; a half-note centre remains paper.
            int cy = note[3] - Math.max(1, Math.round(unit * .12f));
            int headLeft = note[1], headRight = note[0];
            for (int x = note[0]; x <= note[1]; x++)
                if ((gray[cy * width + x] & 255) <= 200) {
                    headLeft = Math.min(headLeft, x);
                    headRight = Math.max(headRight, x);
                }
            int cx = (headLeft + headRight) / 2;
            boolean hollow = pocket != null;
            if (hollow) {
                cx = pocket[0];
                cy = pocket[1];
            } else if ((gray[cy * width + cx] & 255) > 125) continue;
            // Locate the long upright stem independently of the flag's bounding box.
            int stem = -1, best = 0;
            for (int x = note[0]; x <= note[1]; x++) {
                int ink = 0;
                for (int y = note[2]; y < note[2] + nh * 2 / 3; y++)
                    if ((gray[y * width + x] & 255) <= inkLimit) ink++;
                if (ink >= best) {
                    best = ink;
                    stem = x;
                }
            }
            if (stem < 0 || best < nh * .5f) continue;
            int flaggedRows = 0, firstFlagRow = note[3];
            for (int y = note[2]; y < note[2] + nh * 2 / 3; y++) {
                boolean protrudes = false;
                for (int x = stem + Math.max(2, Math.round(unit * .2f)); x <= note[1]; x++)
                    if ((gray[y * width + x] & 255) <= inkLimit) {
                        protrudes = true;
                        break;
                    }
                if (protrudes) {
                    if (flaggedRows == 0) firstFlagRow = y;
                    flaggedRows++;
                }
            }
            // A flag branches near the stem tip. Lower protrusions can be the
            // light edge of the equals sign joined to the stem in a small glyph.
            boolean flagged = flaggedRows >= Math.max(3, Math.round(unit * .25f))
                    && firstFlagRow - note[2] <= nh * .4f;
            if (hollow && flagged) continue;
            double beat = hollow ? 2 : flagged ? .5 : 1;
            if (anchor != null) {
                anchor[0] = note[0];
                if (anchor.length > 1) anchor[1] = stem;
                if (anchor.length >= 8) {
                    anchor[2] = cx;
                    anchor[3] = cy;
                    System.arraycopy(note, 0, anchor, 4, 4);
                }
            }
            for (int[] dot : parts) {
                int dw = dot[1] - dot[0] + 1, dh = dot[3] - dot[2] + 1;
                float gap = dot[0] - note[1], dy = Math.abs((dot[2] + dot[3]) * .5f - cy);
                boolean closeDot = gap < unit * .6f && dy <= unit * .22f;
                boolean spacedRoundDot =
                        gap <= unit * .8f
                                && dy <= unit * .3f
                                && equalsLeft - dot[1] >= unit * .2f
                                && Math.abs(dw - dh) <= Math.max(dw, dh) * .3f;
                // The light fringe of '=' can extend left of its dark-core bound.
                // It is clipped by this search window, unlike a complete printed dot.
                // A score stem clipped at a vertical edge is not a complete tempo dot.
                if (dot[1] < right
                        && dot[2] > top
                        && dot[3] < bottom
                        && gap > 0
                        && (closeDot || spacedRoundDot)
                        && dw >= 2
                        && dh >= 2
                        && dw <= unit * .35f
                        && dh <= unit * .35f
                        && dot[4] >= dw * dh * .45f) return beat * 1.5;
            }
            return beat;
        }
        return Double.NaN;
    }

    /** A half head needs a paper pocket enclosed by ink, not merely a light letter edge. */
    private static int[] closedTempoHead(
            byte[] gray, int width, int[] note, int unit, int inkLimit) {
        int w = note[1] - note[0] + 1, h = note[3] - note[2] + 1;
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[w * h];
        for (int start = 0; start < seen.length; start++) {
            if (seen[start]
                    || (gray[(note[2] + start / w) * width + note[0] + start % w] & 255)
                            <= inkLimit) continue;
            int size = 1, take = 0, minX = w, maxX = 0, minY = h, maxY = 0;
            boolean edge = false;
            queue[0] = start;
            seen[start] = true;
            while (take < size) {
                int p = queue[take++], x = p % w, y = p / w;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                if (x == 0 || x == w - 1 || y == 0 || y == h - 1) edge = true;
                for (int[] d : new int[][] {{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) {
                    int nx = x + d[0], ny = y + d[1];
                    if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue;
                    int next = ny * w + nx;
                    if (!seen[next]
                            && (gray[(note[2] + ny) * width + note[0] + nx] & 255) > inkLimit) {
                        seen[next] = true;
                        queue[size++] = next;
                    }
                }
            }
            if (!edge
                    && size >= Math.max(2, unit * unit * .008f)
                    && size <= unit * unit * .18f
                    && maxX - minX + 1 >= unit * .12f
                    && maxY - minY + 1 >= unit * .08f
                    && maxX - minX + 1 <= unit * .8f
                    && maxY - minY + 1 <= Math.round(unit * .45f)
                    && minY >= h - unit * .6f)
                return new int[] {note[0] + (minX + maxX) / 2, note[2] + (minY + maxY) / 2};
        }
        return null;
    }

    static boolean isPartialTempoAlias(
            ProvedTempo mark, List<ProvedTempo> alternatives, int width, int height) {
        var partial = mark.digits();
        for (var alternative : alternatives) {
            var complete = alternative.digits();
            if (partial.value() == complete.value()) continue;
            float digitHeight = (complete.bottom() - complete.top()) * height;
            float extraWidth = (complete.right() - complete.left()
                    - partial.right() + partial.left()) * width;
            // A contained digit read with the same equals sign belongs to the wider OCR numeral.
            if (digitHeight >= 3 && extraWidth >= digitHeight * .2f
                    && Math.abs(mark.equalsLeft() - alternative.equalsLeft()) <= digitHeight * .6f
                    && (complete.left() - partial.left()) * width <= 2
                    && (partial.right() - complete.right()) * width <= 2
                    && Math.min(complete.bottom(), partial.bottom())
                            - Math.max(complete.top(), partial.top())
                            >= (partial.bottom() - partial.top()) * .8f) return true;
        }
        return false;
    }
}
