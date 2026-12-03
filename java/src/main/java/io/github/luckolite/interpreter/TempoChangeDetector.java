// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Conservative detector for printed note-equals-number tempo marks. */
final class TempoChangeDetector {
    static final java.util.regex.Pattern ISOLATED_DIGITS =
            java.util.regex.Pattern.compile("([0-9]{2,3})[)\\]]?");
    private static final java.util.regex.Pattern DECIMAL_EQUATION =
            java.util.regex.Pattern.compile("^[Jj♩♪.]?\\s*=\\s*([0-9]{2,3})\\.([0-9]{1,17})$");
    static final java.util.regex.Pattern RANGE_EQUATION =
            java.util.regex.Pattern.compile("^[^=0-9]*=\\s*([0-9]{2,3})\\s*[-–—]\\s*([0-9]{2,3})\\s*[)\\]]?$");

    private static final int MIN_HALF_NOTE_RATE = 20;

    private TempoChangeDetector() {}

    /** OCR may drop the note and equals sign while retaining a separate BPM numeral. */
    static List<MeasureNumberReconciler.NumberToken> withIsolatedDigits(
            List<MeasureNumberReconciler.NumberToken> tokens,
            List<PlayingTechniqueDetector.Word> words,
            byte[] gray,
            int width,
            int height) {
        var result = new ArrayList<>(tokens);
        if (gray == null || gray.length != width * height) return List.copyOf(result);
        for (var word : words) {
            String text = word.text().trim();
            // A split OCR word can retain the equation's closing parenthesis or bracket.
            // Its original raster box still has to prove both the equals sign and beat note.
            var isolated = ISOLATED_DIGITS.matcher(text);
            boolean merged = !isolated.matches();
            MeasureNumberReconciler.NumberToken token;
            if (merged) {
                token = equalsPrefixedDigits(word, gray, width, height);
                if (token == null) continue;
            } else {
                int value = Integer.parseInt(isolated.group(1));
                if (value < MIN_HALF_NOTE_RATE || value > 400) continue;
                token =
                        new MeasureNumberReconciler.NumberToken(
                                value, word.left(), word.top(), word.right(), word.bottom());
            }
            int value = token.value();
            int equals = TempoEquationInk.equalsSignLeft(token, gray, width, height);
            if (equals < 0) continue;
            var bounded = TempoEquationInk.printedDigitBounds(token, gray, width, height);
            {
                int[] anchor = {-1};
                int digitHeight = TempoEquationInk.printedDigitHeight(bounded, gray, width, height);
                double unit =
                        TempoEquationInk.printedBeatUnitWithDigitHeight(
                                bounded, gray, width, height, equals, 200, digitHeight, anchor);
                if (!Double.isFinite(unit))
                    unit =
                            TempoEquationInk.printedBeatUnitWithDigitHeight(
                                    bounded, gray, width, height, equals, 165, digitHeight, anchor);
                if (!Double.isFinite(unit) || anchor[0] < 0 || value < 24 && unit < 2) continue;
                // The printed beat note owns the direction start, before OCR's equals/digit edge.
                token =
                        new MeasureNumberReconciler.NumberToken(
                                value,
                                bounded.left(),
                                bounded.top(),
                                bounded.right(),
                                bounded.bottom(),
                                anchor[0] / (float) width);
            }
            final var accepted = token;
            // Replace only an overlapping OCR estimate that cannot prove its equals sign.
            result.removeIf(
                    old ->
                            old.value() == accepted.value()
                                    && old.left() < word.right()
                                    && old.right() > word.left()
                                    && old.top() < word.bottom()
                                    && old.bottom() > word.top()
                                    && TempoEquationInk.equalsSignLeft(old, gray, width, height) < 0);
            if (result.stream()
                    .noneMatch(
                            old ->
                                    old.value() == accepted.value()
                                            && old.left() < word.right()
                                            && old.right() > word.left()
                                            && old.top() < word.bottom()
                                            && old.bottom() > word.top())) result.add(accepted);
        }
        return List.copyOf(result);
    }

    /** Merged OCR still needs separate printed digits and a complete optical tempo equation. */
    private static MeasureNumberReconciler.NumberToken equalsPrefixedDigits(
            PlayingTechniqueDetector.Word word, byte[] gray, int width, int height) {
        String text = word.text().trim();
        var match =
                java.util.regex.Pattern.compile(
                                "^(?:[Jj♩♪]\\s*\\.?\\s*)?=\\s*([0-9]{2,3})(?![0-9])")
                        .matcher(text);
        if (!match.find() || text.substring(match.end()).trim().matches("[-–—/].*|[.,]\\s*[0-9].*"))
            return null;
        int value = Integer.parseInt(match.group(1)), digits = match.group(1).length();
        if (value < MIN_HALF_NOTE_RATE
                || value > 400
                || width < 1
                || height < 1
                || gray.length != (long) width * height
                || !Float.isFinite(word.left())
                || !Float.isFinite(word.right())
                || !Float.isFinite(word.top())
                || !Float.isFinite(word.bottom())
                || word.left() < 0
                || word.top() < 0
                || word.right() > 1
                || word.bottom() > 1) return null;
        int left = Math.round(word.left() * width),
                right = Math.min(width - 1, Math.round(word.right() * width));
        int top = Math.round(word.top() * height),
                bottom = Math.min(height - 1, Math.round(word.bottom() * height));
        int w = right - left + 1, h = bottom - top + 1;
        if (w < 1 || h < 3 || (long) w * h > 500_000) return null;
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[w * h];
        List<int[]> parts = new ArrayList<>();
        for (int sy = 0; sy < h; sy++)
            for (int sx = 0; sx < w; sx++) {
                int seed = sy * w + sx;
                if (seen[seed] || (gray[(top + sy) * width + left + sx] & 255) > 155) continue;
                int read = 0, count = 1, minX = sx, maxX = sx, minY = sy, maxY = sy;
                seen[seed] = true;
                queue[0] = seed;
                while (read < count) {
                    int at = queue[read++], x = at % w, y = at / w;
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                    for (int dy = -1; dy <= 1; dy++)
                        for (int dx = -1; dx <= 1; dx++) {
                            int nx = x + dx, ny = y + dy;
                            if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                            int next = ny * w + nx;
                            if (!seen[next]
                                    && (gray[(top + ny) * width + left + nx] & 255) <= 155) {
                                seen[next] = true;
                                queue[count++] = next;
                            }
                        }
                }
                if (count >= 3)
                    parts.add(new int[] {left + minX, top + minY, left + maxX, top + maxY, count});
            }
        parts.sort(Comparator.comparingInt(p -> p[0]));
        int[] first = null, previous = null;
        int n = 0, l = width, r = -1, t = height, b = -1;
        for (int[] part : parts) {
            int pw = part[2] - part[0] + 1, ph = part[3] - part[1] + 1;
            if (ph < h * .35f) continue;
            if (first == null && TempoEquationInk.beforePrintedEquals(part, parts, h)) continue;
            if (pw > ph * .95f) return null;
            if (first == null) first = part;
            int fh = first[3] - first[1] + 1;
            if (Math.abs(part[1] - first[1]) > Math.max(2, fh * .2f)
                    || Math.abs(part[3] - first[3]) > Math.max(2, fh * .2f)
                    || previous != null
                            && (part[0] <= previous[2] || part[0] - previous[2] > fh * .65f))
                return null;
            l = Math.min(l, part[0]);
            r = Math.max(r, part[2]);
            t = Math.min(t, part[1]);
            b = Math.max(b, part[3]);
            previous = part;
            if (++n == digits) break;
        }
        return n == digits
                ? new MeasureNumberReconciler.NumberToken(
                        value,
                        l / (float) width,
                        t / (float) height,
                        r / (float) width,
                        b / (float) height)
                : null;
    }

    static List<ScoreTempoChange> detect(
            List<MeasureNumberReconciler.NumberToken> tokens,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures) {
        return detectProved(tokens, gray, width, height, measures, java.util.Map.of(),
                java.util.Map.of(), new TempoDirectionGeometry(gray, width, height, measures));
    }

    private static List<ScoreTempoChange> detectProved(
            List<MeasureNumberReconciler.NumberToken> tokens,
            byte[] gray, int width, int height, List<MeasureRegion> measures,
            java.util.Map<MeasureNumberReconciler.NumberToken, Integer> provedEquals,
            java.util.Map<MeasureNumberReconciler.NumberToken, Double> decimalRates,
            TempoDirectionGeometry geometry) {
        return detectProved(tokens, gray, width, height, measures, provedEquals, decimalRates, geometry, null, List.of());
    }

    private static List<ScoreTempoChange> detectProved(
            List<MeasureNumberReconciler.NumberToken> tokens,
            byte[] gray, int width, int height, List<MeasureRegion> measures,
            java.util.Map<MeasureNumberReconciler.NumberToken, Integer> provedEquals,
            java.util.Map<MeasureNumberReconciler.NumberToken, Double> decimalRates,
            TempoDirectionGeometry geometry, List<BeatGlyph> beatGlyphs,
            List<PlayingTechniqueDetector.Word> words) {
        if (tokens == null
                || tokens.isEmpty()
                || gray == null
                || gray.length != width * height
                || width <= 0
                || height <= 0
                || measures == null
                || measures.isEmpty()) return List.of();
        var result = new ArrayList<ProvedTempo>();
        // Measure boxes include clefs and ledger ink above the actual staff.
        // Use a verified five-line top for direction ownership, never for score geometry.
        // The verified staff top is needed only after a token has an actual tempo equation.
        // Keep the original eager failure route for malformed lists or overflow-sized rasters.
        List<MeasureRegion> directionMeasures =
                TempoHeadingOwnership.canDeferStaffSearch(tokens, gray, width, height, measures)
                        ? null
                        : geometry.measures();
        for (MeasureNumberReconciler.NumberToken token : tokens) {
            if (token.value() < MIN_HALF_NOTE_RATE || token.value() > 400) continue;
            double rate = decimalRates.getOrDefault(token, (double) token.value());
            boolean provedApproximation = provedEquals.containsKey(token);
            int equalsLeft =
                    provedApproximation
                            ? provedEquals.get(token)
                            : TempoEquationInk.equalsSignLeft(token, gray, width, height);
            if (equalsLeft < 0) continue;
            if (directionMeasures == null)
                directionMeasures = geometry.measures();
            token = TempoEquationInk.printedDigitBounds(token, gray, width, height);
            float equationLeft = TempoEquationInk.provedEquationLeft(token, gray, width, height, equalsLeft);
            // A direction such as "Lento, poco rubato (quarter = c. 88)" starts at the
            // change; the digits can extend to the next bar. Keep their ink box for symbol
            // recognition, but attach the change to the start of its OCR direction line.
            var anchor =
                    new MeasureNumberReconciler.NumberToken(
                            token.value(),
                            token.annotationLeft(),
                            token.top(),
                            token.annotationLeft() + (token.right() - token.left()),
                            token.bottom());
            int measureIndex =
                    TempoHeadingOwnership.nearestFollowingMeasure(
                            anchor,
                            directionMeasures,
                            token.annotationLeft() >= token.left() - .001f);
            // OCR may include the tempo note/equal sign in a line starting left of
            // the first bar. The verified digits may still clearly belong to the
            // opening staff. Do not relax ink checks or relocate later directions.
            if (measureIndex < 0 && TempoHeadingOwnership.nearestFollowingMeasure(token, directionMeasures, true) == 0)
                measureIndex = 0;
            // A section label can enlarge the original direction area above the verified staff.
            // Only a complete OCR/optical equation may use that retained measure envelope.
            if (measureIndex < 0 && provedApproximation)
                measureIndex = TempoHeadingOwnership.approximateFollowingMeasure(anchor, measures);
            if (measureIndex < 0)
                measureIndex =
                        provedOpeningTempo(
                                token, gray, width, height, equalsLeft, directionMeasures, geometry, false);
            if (measureIndex < 0)
                measureIndex =
                        provedElevatedSystemTempo(
                                token, gray, width, height, equalsLeft, directionMeasures, geometry);
            boolean heading = measureIndex < 0;
            if (heading)
                measureIndex = TempoHeadingOwnership.sectionHeadingOwner(token, gray, width, height, equalsLeft, words, directionMeasures, geometry);
            if (measureIndex < 0) continue;
            int afterCountedRest = TempoHeadingOwnership.followingRestEquation(
                    token, gray, width, height, equalsLeft, measureIndex, directionMeasures);
            if (afterCountedRest >= 0) measureIndex = afterCountedRest;
            int namedBoundary = TempoHeadingOwnership.namedTempoBoundary(
                    token, equalsLeft, measureIndex, words, directionMeasures, gray, width, height);
            if (namedBoundary >= 0) measureIndex = namedBoundary;
            MeasureRegion measure = directionMeasures.get(measureIndex);
            float position =
                    (Math.min(anchor.left(), equationLeft) - measure.left())
                            / Math.max(.0001f, measure.right() - measure.left());
            // Engravers place the number to the right of the note/equal sign. Snap a mark printed
            // near the barline to beat zero instead of delaying the change by the text width.
            position = Math.max(0f, Math.min(1f, position));
            if (measureIndex == 0 && token.bottom() <= measure.top()) position = 0f;
            if (heading || afterCountedRest >= 0 || namedBoundary >= 0 || position < .22f) position = 0f;
            double unit = TempoEquationInk.printedBeatUnit(token, gray, width, height, equalsLeft);

            // A low printed rate must independently prove a hollow beat note at both thresholds.
            if (rate < 30 && (unit != 2 && unit != 3
                    || TempoEquationInk.printedBeatUnit(token, gray, width, height, equalsLeft, 200) != unit
                    || TempoEquationInk.printedBeatUnit(token, gray, width, height, equalsLeft, 165) != unit)) continue;
            BeatGlyph glyph = null;
            if (beatGlyphs != null) {
                int digitHeight = TempoEquationInk.printedDigitHeight(token, gray, width, height);
                int[] light = new int[8], dark = new int[8];
                double a = TempoEquationInk.printedBeatUnitWithDigitHeight(token, gray, width, height, equalsLeft, 200, digitHeight, light);
                double b = TempoEquationInk.printedBeatUnitWithDigitHeight(token, gray, width, height, equalsLeft, 165, digitHeight, dark);
                if (Double.isFinite(a) && Math.abs(a - b) < .001
                        && Math.abs(light[2] - dark[2]) <= 2 && Math.abs(light[3] - dark[3]) <= 2
                        && light[7] < measure.top() * height)
                    glyph = new BeatGlyph(
                            measureIndex, light[4], light[5], light[6], light[7], light[2], light[3]);
            }
            result.add(new ProvedTempo(
                    new ScoreTempoChange(measureIndex, position, rate * unit, unit),
                    token, equalsLeft, glyph));
        }
        result.sort(Comparator.comparingInt((ProvedTempo mark) -> mark.change().measureIndex())
                .thenComparingDouble(mark -> mark.change().positionInMeasure()));
        List<ScoreTempoChange> deduplicated = new ArrayList<>();
        for (int first = 0; first < result.size();) {
            int measure = result.get(first).change().measureIndex();
            int end = first + 1;
            while (end < result.size() && result.get(end).change().measureIndex() == measure) end++;
            var sameMeasure = result.subList(first, end);
            for (int index = first; index < end; index++) {
                var mark = result.get(index);
                if (sameMeasure.size() > 1 && isPartialTempoAlias(mark, sameMeasure, width, height))
                    continue;
                if (mark.glyph() != null) beatGlyphs.add(mark.glyph());
                var change = mark.change();
                if (!deduplicated.isEmpty()) {
                    var previous = deduplicated.get(deduplicated.size() - 1);
                    if (previous.measureIndex() == measure && previous.bpm() == change.bpm()) continue;
                }
                deduplicated.add(change);
            }
            first = end;
        }
        return List.copyOf(deduplicated);
    }

    static final java.util.regex.Pattern NAMED_TEMPO_HEADING =
            java.util.regex.Pattern.compile("(?iu)^(?:agitato|vivace|allegro|presto|prestissimo|"
                    + "andante|adagio|largo|lento|moderato)(?:\\h+(?:assai|molto|non molto|con brio|"
                    + "ma non troppo))?\\b");

    record ProvedTempo(
            ScoreTempoChange change, MeasureNumberReconciler.NumberToken digits,
            int equalsLeft, BeatGlyph glyph) {}

    private static boolean isPartialTempoAlias(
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

    /** A proved equation may sit high above the rails to clear an elevated notehead. */
    static ScorePageInterpretation recoverAboveLedgerTempos(
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs, byte[] gray, int width, int height) {
        if (score.notes().isEmpty() || score.meterChanges().isEmpty()
                || words.isEmpty() || staffs.isEmpty() || gray == null
                || width <= 0 || height <= 0 || (long) width * height != gray.length) return score;
        List<ScoreTempoChange> added = new ArrayList<>();
        var meter = new ScoreMeterMap(Float.NaN, score.meterChanges());
        for (var token : withIsolatedDigits(List.of(), words, gray, width, height)) {
            var digits = TempoEquationInk.printedDigitBounds(token, gray, width, height);
            int equals = TempoEquationInk.equalsSignLeft(digits, gray, width, height);
            if (equals < 0) continue;
            int digitHeight = TempoEquationInk.printedDigitHeight(digits, gray, width, height);
            int[] light = new int[8], dark = new int[8];
            double pulse = TempoEquationInk.printedBeatUnitWithDigitHeight(
                    digits, gray, width, height, equals, 200, digitHeight, light);
            if (!Double.isFinite(pulse) || pulse != TempoEquationInk.printedBeatUnitWithDigitHeight(
                    digits, gray, width, height, equals, 165, digitHeight, dark)
                    || Math.abs(light[2] - dark[2]) > 2 || Math.abs(light[7] - dark[7]) > 2) continue;
            double bpm = pulse * token.value();
            var note = highTempoOwner(score, staffs, light[2], light[7], width, height);
            if (note == null || score.tempoChanges().stream()
                    .anyMatch(mark -> mark.measureIndex() == note.measureIndex() && mark.bpm() == bpm)) continue;
            float beats = meter.beatsInMeasure(note.measureIndex());
            if (!Float.isFinite(beats) || beats <= 0) continue;
            try (var timing = ScoreNoteTiming.beginTimingSession(score)) {
                var placement = ScoreNoteTiming.writtenPlacement(note, score.notes(), beats).orElse(null);
                if (placement == null || placement.grace() || placement.onsetBeats() < 0
                        || placement.onsetBeats() >= beats) continue;
                var change = new ScoreTempoChange(note.measureIndex(),
                        (float) (placement.onsetBeats() / beats), bpm, pulse);
                if (!added.contains(change)) added.add(change);
            }
        }
        if (added.isEmpty()) return score;
        added.addAll(score.tempoChanges());
        added.sort(Comparator.comparingInt(ScoreTempoChange::measureIndex)
                .thenComparingDouble(ScoreTempoChange::positionInMeasure));
        return score.withTempoChanges(added);
    }

    private static ScoreNoteEvent highTempoOwner(
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Staff> staffs,
            int glyphX, int glyphBottom, int width, int height) {
        ScoreNoteEvent selected = null;
        float nearest = Float.POSITIVE_INFINITY;
        boolean ambiguous = false;
        for (var staff : staffs) {
            float gap = staff.gap();
            if (gap < 6 || staff.top() - glyphBottom < gap * 7
                    || staff.top() - glyphBottom > gap * 13) continue;
            float center = (staff.top() + staff.bottom()) * .5f / height;
            for (var note : score.notes()) {
                if (note.staffIndex() != staff.index() || note.staffCount() != staff.count()
                        || note.kind() != ScoreNoteEvent.Kind.PITCHED || note.crossStaffBeam()) continue;
                var bar = score.measures().get(note.measureIndex());
                float y = note.pageY() * height;
                if (center < bar.top() || center > bar.bottom()
                        || staff.top() - y < gap * 4 || y - glyphBottom < gap * 1.5f
                        || y - glyphBottom > gap * 6) continue;
                float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
                if (x < glyphX - gap * .3f || x - glyphX > gap * 2.4f) continue;
                float distance = Math.abs(x - glyphX);
                if (distance < nearest - 1) {
                    selected = note;
                    nearest = distance;
                    ambiguous = false;
                } else if (Math.abs(distance - nearest) <= 1
                        && (note.measureIndex() != selected.measureIndex()
                            || note.staffIndex() != selected.staffIndex()
                            || Math.abs(note.positionInMeasure() - selected.positionInMeasure()) > .003f)) {
                    ambiguous = true;
                }
            }
        }
        return ambiguous ? null : selected;
    }

    /** A complete equation may precede the playable edge of the opening system. */
    static int provedOpeningTempo(
            MeasureNumberReconciler.NumberToken token,
            byte[] gray,
            int width,
            int height,
            int equals,
            List<MeasureRegion> measures, TempoDirectionGeometry geometry, boolean provedBeat) {
        if (measures.isEmpty()) return -1;
        int first = 0;
        for (int i = 1; i < measures.size(); i++) {
            var a = measures.get(i);
            var b = measures.get(first);
            if (a.top() < b.top() - .002f
                    || Math.abs(a.top() - b.top()) <= .002f && a.left() < b.left()) first = i;
        }
        var opening = measures.get(first);
        for (var staff : geometry.staffs()) {
            if (Math.abs(staff.top() - opening.top() * height) > staff.gap() * .3f
                    || staff.bottom() > opening.bottom() * height) continue;
            float y = token.bottom() * height;
            if (y >= staff.top() || staff.top() - y > staff.gap() * 8) continue;
            float left = opening.left() * width - staff.gap() * 10;
            float right = opening.right() * width;
            for (var m : measures)
                if (Math.abs(m.top() - opening.top()) * height < staff.gap())
                    right = Math.max(right, m.right() * width);
            if (token.annotationLeft() * width < left || token.right() * width > right) continue;
            if (provedBeat || Double.isFinite(TempoEquationInk.printedBeatUnit(token, gray, width, height, equals, 200))
                    || Double.isFinite(TempoEquationInk.printedBeatUnit(token, gray, width, height, equals, 165)))
                return first;
        }
        return -1;
    }

    /** A complete tempo equation may sit above a chord row at a later system start. */
    private static int provedElevatedSystemTempo(
            MeasureNumberReconciler.NumberToken token,
            byte[] gray, int width, int height, int equals, List<MeasureRegion> measures) {
        return provedElevatedSystemTempo(token, gray, width, height, equals, measures,
                new TempoDirectionGeometry(gray, width, height, measures));
    }

    private static int provedElevatedSystemTempo(
            MeasureNumberReconciler.NumberToken token,
            byte[] gray,
            int width,
            int height,
            int equals,
            List<MeasureRegion> measures, TempoDirectionGeometry geometry) {
        float cx = (token.left() + token.right()) * .5f, cy = (token.top() + token.bottom()) * .5f;
        for (var m : measures)
            if (cx >= m.left() - .025f
                    && cx <= m.right() + .025f
                    && cy > m.top() + .002f
                    && cy < m.bottom()) return -1;
        if (!Double.isFinite(TempoEquationInk.printedBeatUnit(token, gray, width, height, equals, 200))
                && !Double.isFinite(TempoEquationInk.printedBeatUnit(token, gray, width, height, equals, 165)))
            return -1;
        int found = -1;
        for (var staff : geometry.staffs()) {
            float gap = staff.gap(), y = token.bottom() * height;
            if (y >= staff.top() || staff.top() - y > gap * 8) continue;
            int first = -1;
            for (int i = 0; i < measures.size(); i++) {
                var m = measures.get(i);
                if (Math.abs(m.top() * height - staff.top()) > gap * .3f
                        || staff.bottom() > m.bottom() * height) continue;
                if (first < 0 || m.left() < measures.get(first).left()) first = i;
            }
            if (first < 0) continue;
            var m = measures.get(first);
            if (Math.abs(token.annotationLeft() - m.left()) * width > gap * 3
                    || token.right() > m.right()) continue;
            if (found >= 0 && found != first) return -1;
            found = first;
        }
        return found;
    }

    record BeatGlyph(int measure, int left, int right, int top, int bottom, int headX, int headY) {}

    static List<ScoreTempoChange> detectWithWords(
            List<MeasureNumberReconciler.NumberToken> tokens,
            List<PlayingTechniqueDetector.Word> words,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures) {
        return detectWithWords(tokens, words, gray, width, height, measures, null);
    }

    static List<ScoreTempoChange> detectWithWords(
            List<MeasureNumberReconciler.NumberToken> tokens,
            List<PlayingTechniqueDetector.Word> words,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures, List<BeatGlyph> beatGlyphs) {
        if (words == null
                || gray == null
                || width <= 0
                || height <= 0
                || (long) width * height != gray.length)
            return detect(tokens, gray, width, height, measures);
        var all = new ArrayList<MeasureNumberReconciler.NumberToken>();
        if (tokens != null) all.addAll(tokens);
        var proved = new java.util.HashMap<MeasureNumberReconciler.NumberToken, Integer>();
        var decimalRates = new java.util.HashMap<MeasureNumberReconciler.NumberToken, Double>();
        for (var word : words) {
            if (word == null || word.text() == null) continue;
            var range = TempoEquationInk.printedTempoRange(word, gray, width, height);
            if (range != null) {
                // A whole OCR line owns both endpoints. Do not let a split numeral create
                // an independent tempo event inside the same printed equation.
                all.removeIf(token -> token != null && token.left() < word.right() && token.right() > word.left()
                        && token.top() < word.bottom() && token.bottom() > word.top());
                all.add(range.lower());
                proved.put(range.lower(), range.equalsLeft());
                continue;
            }
            var decimal = DECIMAL_EQUATION.matcher(word.text().trim());
            if (decimal.matches()) {
                double rate = Double.parseDouble(decimal.group(1) + "." + decimal.group(2));
                var integerPart = equalsPrefixedDigits(
                        new PlayingTechniqueDetector.Word("=" + decimal.group(1),
                                word.left(), word.top(), word.right(), word.bottom()),
                        gray, width, height);
                if (integerPart != null && rate >= 30 && rate <= 400
                        && TempoEquationInk.hasPrintedDecimalPoint(integerPart, gray, width, height)) {
                    all.add(integerPart);
                    decimalRates.put(integerPart, rate);
                }
                continue;
            }
            String text = word.text().strip();
            int open = text.indexOf('(');
            boolean wrapped = open > 0 && text.endsWith(")")
                    && open <= 96 && Character.isLetter(text.codePointAt(0));
            var match = APPROXIMATE_EQUATION.matcher(wrapped ? text.substring(open + 1, text.length() - 1).strip() : text);
            if (!match.matches()) continue;
            int value = Integer.parseInt(match.group(1)), count = match.group(1).length();
            if (value < 30
                    || value > 400
                    || !Float.isFinite(word.left())
                    || !Float.isFinite(word.right())
                    || !Float.isFinite(word.top())
                    || !Float.isFinite(word.bottom())
                    || word.left() < 0
                    || word.top() < 0
                    || word.right() > 1
                    || word.bottom() > 1) continue;
            int left = Math.round(word.left() * width),
                    right = Math.min(width - 1, Math.round(word.right() * width));
            int top = Math.round(word.top() * height),
                    bottom = Math.min(height - 1, Math.round(word.bottom() * height));
            int h = bottom - top + 1;
            if (h < 3
                    || right <= left
                    || right - left > 12 * h
                    || (long) (right - left + 1) * h > 500_000) continue;
            // The final numeral is a bounded sequence of separate vertical ink groups.
            if (wrapped) {
                while (right >= left && !TempoEquationInk.tempoColumnHasInk(gray, width, right, top, bottom)) right--;
                int closing = right;
                while (right >= left && TempoEquationInk.tempoColumnHasInk(gray, width, right, top, bottom)) right--;
                if (right <= left || closing - right > h / 3) continue;
            }
            int groups = 0, digitLeft = -1, digitRight = -1;
            boolean inside = false;
            for (int x = right; x >= left; x--) {
                boolean ink = false;
                for (int y = top; y <= bottom; y++)
                    if ((gray[y * width + x] & 255) <= 155) {
                        ink = true;
                        break;
                    }
                if (ink) {
                    if (!inside) {
                        groups++;
                        if (groups > count) break;
                    }
                    if (digitRight < 0) digitRight = x;
                    digitLeft = x;
                } else if (inside && groups == count) break;
                inside = ink;
            }
            if (groups != count || digitLeft <= left || digitRight < digitLeft) continue;
            var digits =
                    equalsPrefixedDigits(
                            new PlayingTechniqueDetector.Word(
                                    "=" + value,
                                    digitLeft / (float) width,
                                    word.top(),
                                    digitRight / (float) width,
                                    word.bottom()),
                            gray,
                            width,
                            height);
            if (digits == null) continue;
            int dh = TempoEquationInk.printedDigitHeight(digits, gray, width, height);
            if (!wrapped && digitLeft - left > dh * 7) continue;
            int equationLeft = wrapped ? Math.max(left, digitLeft - dh * 7) : left;
            int eq = TempoEquationInk.equalsSignLeft(digits, gray, width, height, 125, equationLeft);
            if (eq < 0) eq = TempoEquationInk.equalsSignLeft(digits, gray, width, height, 175, equationLeft);
            if (eq < equationLeft || digitLeft - eq > dh * 6) continue;
            int[] anchor = {-1, -1};
            double unit =
                    TempoEquationInk.printedBeatUnitWithDigitHeight(
                            digits, gray, width, height, eq, 200, dh, anchor);
            if (!Double.isFinite(unit))
                unit =
                        TempoEquationInk.printedBeatUnitWithDigitHeight(
                                digits, gray, width, height, eq, 165, dh, anchor);
            if (!Double.isFinite(unit) || anchor[0] < Math.max(0, left - 2 * dh) || anchor[0] >= eq)
                continue;
            var accepted =
                    new MeasureNumberReconciler.NumberToken(
                            value,
                            digits.left(),
                            digits.top(),
                            digits.right(),
                            digits.bottom(),
                            wrapped ? word.left() : anchor[1] / (float) width);
            all.add(accepted);
            proved.put(accepted, eq);
        }
        var geometry = new TempoDirectionGeometry(gray, width, height, measures);
        var ordinary = detectProved(all, gray, width, height, measures, proved, decimalRates, geometry, beatGlyphs, words);
        if (measures == null || measures.isEmpty() || words.isEmpty()
                || all.size() > 10000 || words.size() > 10000) return ordinary;
        if (all.isEmpty()) {
            int first = OpeningPartTempo.firstMeasure(measures);
            if (first < 0) return ordinary;
            float openingTop = measures.get(first).top();
            if (words.stream().noneMatch(word -> word != null && word.text() != null
                    && word.top() < openingTop
                    && ISOLATED_DIGITS.matcher(word.text().trim()).matches())) return ordinary;
        }
        var contextualMeasures = geometry.measures();
        int physicalOpening = OpeningPartTempo.firstMeasure(contextualMeasures);
        if (ordinary.stream()
                .anyMatch(
                        event ->
                                event.measureIndex() == physicalOpening
                                        && event.positionInMeasure() == 0f)) return ordinary;
        var crossedFlag = TempoHeadingOwnership.crossedFlagOpening(words, gray, width, height, contextualMeasures,
                physicalOpening, geometry);
        if (crossedFlag != null) {
            var result = new ArrayList<>(ordinary);
            result.add(crossedFlag.change());
            result.sort(Comparator.comparingInt(ScoreTempoChange::measureIndex)
                    .thenComparingDouble(ScoreTempoChange::positionInMeasure));
            if (beatGlyphs != null) beatGlyphs.add(crossedFlag.glyph());
            return List.copyOf(result);
        }
        if (all.isEmpty()) return ordinary;
        var ownedLaterEquations = new java.util.HashSet<PlayingTechniqueDetector.Word>();
        for (var token : all)
            for (var word : words) {
                if (!OpeningPartTempo.equationWord(word, token)) continue;
                int equals = TempoEquationInk.equalsSignLeft(token, gray, width, height);
                if (equals < 0) continue;
                var bounded = TempoEquationInk.printedDigitBounds(token, gray, width, height);
                if (!Double.isFinite(TempoEquationInk.printedBeatUnit(bounded, gray, width, height, equals, 200))
                        && !Double.isFinite(
                                TempoEquationInk.printedBeatUnit(bounded, gray, width, height, equals, 165)))
                    continue;
                var literal = detectProved(List.of(token), gray, width, height, measures,
                        proved, java.util.Map.of(), geometry);
                if (literal.stream()
                        .anyMatch(
                                event ->
                                        event.measureIndex() == physicalOpening
                                                && event.positionInMeasure() > 0f
                                                && ordinary.contains(event)))
                    ownedLaterEquations.add(word);
            }
        var contextual = new ArrayList<ScoreTempoChange>();
        for (var token : all)
            for (var word : words) {
                if (!OpeningPartTempo.equationWord(word, token)) continue;
                int equals = TempoEquationInk.equalsSignLeft(token, gray, width, height);
                if (equals < 0) continue;
                var bounded = TempoEquationInk.printedDigitBounds(token, gray, width, height);
                double unit = TempoEquationInk.printedBeatUnit(bounded, gray, width, height, equals, 200);
                if (!Double.isFinite(unit))
                    unit = TempoEquationInk.printedBeatUnit(bounded, gray, width, height, equals, 165);
                if (!Double.isFinite(unit)) continue;
                int owner =
                        OpeningPartTempo.owner(
                                word,
                                words,
                                gray,
                                width,
                                height,
                                contextualMeasures,
                                ownedLaterEquations,
                                geometry.staffs());
                if (owner < 0) continue;
                double rate = decimalRates.getOrDefault(token, (double) token.value());
                var event = new ScoreTempoChange(owner, 0, rate * unit, unit);
                if (!contextual.contains(event)) contextual.add(event);
            }
        if (contextual.size() != 1 || ordinary.contains(contextual.get(0))) return ordinary;
        var result = new ArrayList<ScoreTempoChange>(ordinary);
        result.add(contextual.get(0));
        result.sort(
                Comparator.comparingInt(ScoreTempoChange::measureIndex)
                        .thenComparingDouble(ScoreTempoChange::positionInMeasure));
        return List.copyOf(result);
    }

    private static final java.util.regex.Pattern APPROXIMATE_EQUATION =
            java.util.regex.Pattern.compile(
                        "^[♩♪♫♬√J.•]?\\s*=\\s*(?:ca\\.?|c\\.|circa|~|\u2248)\\s*([0-9]{2,3})$",
                        java.util.regex.Pattern.CASE_INSENSITIVE);

    record TempoRange(MeasureNumberReconciler.NumberToken lower, int equalsLeft) { }

}
