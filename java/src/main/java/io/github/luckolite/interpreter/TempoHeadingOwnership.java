// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static io.github.luckolite.interpreter.TempoChangeDetector.ISOLATED_DIGITS;
import static io.github.luckolite.interpreter.TempoChangeDetector.NAMED_TEMPO_HEADING;
import io.github.luckolite.interpreter.TempoChangeDetector.ProvedTempo;
import io.github.luckolite.interpreter.TempoChangeDetector.BeatGlyph;
import java.util.List;

/** Locates the printed measure that owns a tempo heading or equation. */
final class TempoHeadingOwnership {
    private TempoHeadingOwnership() {}

    /** A combined rest direction can cross the barline before its separate printed equation. */
    static int followingRestEquation(
            MeasureNumberReconciler.NumberToken digits, byte[] gray, int width, int height,
            int equals, int measure, List<MeasureRegion> regions) {
        var rest = regions.get(measure);
        int after = measure + 1;
        while (after < regions.size() && regions.get(after).equals(rest)) after++;
        if (after == measure + 1 || after >= regions.size()) return -1;
        var end = regions.get(after);
        if (Math.abs(rest.top() - end.top()) > .003f
                || end.left() <= rest.right() || digits.annotationLeft() < rest.left()
                || digits.annotationLeft() > rest.right()) return -1;
        int dh = TempoEquationInk.printedDigitHeight(digits, gray, width, height);
        int[] light = new int[8], dark = new int[8];
        double a = TempoEquationInk.printedBeatUnitWithDigitHeight(digits, gray, width, height, equals, 200, dh, light);
        if (!Double.isFinite(a) || a != TempoEquationInk.printedBeatUnitWithDigitHeight(
                digits, gray, width, height, equals, 165, dh, dark)
                || Math.abs(light[0] - dark[0]) > 2 || light[7] >= end.top() * height) return -1;
        float x = light[0] / (float) width;
        return x >= end.left() && x - end.left() <= (end.right() - end.left()) * .22f ? after : -1;
    }

    /** A named heading near a bar edge owns the equation printed to its right. */
    static int namedTempoBoundary(
            MeasureNumberReconciler.NumberToken digits, int equals, int detected,
            List<PlayingTechniqueDetector.Word> words, List<MeasureRegion> measures,
            byte[] gray, int width, int height) {
        if (words.isEmpty() || words.size() > 10000) return -1;
        int unit = TempoEquationInk.printedDigitHeight(digits, gray, width, height);
        var existing = measures.get(detected);
        int result = -1;
        float distance = Float.POSITIVE_INFINITY;
        var headings = new java.util.ArrayList<>(words);
        var joined = new java.util.HashSet<PlayingTechniqueDetector.Word>();
        for (var word : words) {
            var complete = splitNamedTempoHeading(word, words, gray, width, height, unit);
            if (complete != null && joined.add(complete)) headings.add(complete);
        }
        for (var word : headings) {
            if (word == null || word.text() == null || word.left() > digits.annotationLeft() + .003f
                    || Math.abs(word.top() - digits.top()) * height > unit * .85f
                    || Math.abs(word.bottom() - digits.bottom()) * height > unit * .85f) continue;
            String text = word.text().strip();
            var name = NAMED_TEMPO_HEADING.matcher(text);
            if (!name.find()) continue;
            String tail = text.substring(name.end()).strip();
            boolean merged = !tail.isEmpty();
            if (merged) {
                if (!tail.matches("[^=0-9]*=\\h*" + digits.value() + "[.)\\]]?$")
                        || word.right() < digits.right() - .002f) continue;
            } else if (word.right() < digits.annotationLeft() - unit * (joined.contains(word) ? .95f : .5f) / width
                    || equals - word.right() * width > unit * (joined.contains(word) ? 2.05f : 1.75f)
                    || word.right() * width > equals + unit * .2f) continue;
            if (joined.contains(word) && !Double.isFinite(
                    TempoEquationInk.printedBeatUnitWithDigitHeight(digits, gray, width, height, equals, 165, unit))) continue;
            for (int i = 0; i < measures.size(); i++) {
                var bar = measures.get(i);
                float adjusted = Math.abs(word.left() - bar.left()) * width;
                if (Math.abs(bar.top() - existing.top()) > .003f || adjusted > unit * 1.7f
                        || word.right() <= bar.left() || equals < bar.left() * width) continue;
                if (adjusted < distance) {
                    distance = adjusted;
                    result = i;
                } else if (adjusted == distance && !bar.equals(measures.get(result))) return -1;
            }
        }
        return result;
    }

    private static final List<String> TEMPO_HEADING_MODIFIERS =
            List.of("assai", "molto", "non molto", "con brio", "ma non troppo");

    /** Overlapping header OCR windows may supply different words from a single printed row. */
    private static PlayingTechniqueDetector.Word splitNamedTempoHeading(
            PlayingTechniqueDetector.Word start, List<PlayingTechniqueDetector.Word> words,
            byte[] gray, int width, int height, int unit) {
        if (!OpeningPartTempo.valid(start)) return null;
        String name = start.text().trim();
        if (name.indexOf(' ') >= 0 || !TempoChangeDetector.isNamedTempoHeading(name)
                || !OpeningPartTempo.printedWord(start, gray, width, height)) return null;
        var previous = start;
        float top = start.top(), bottom = start.bottom();
        String modifier = "";
        for (int i = 0; i < 3; i++) {
            PlayingTechniqueDetector.Word closest = null;
            String expansion = "";
            for (var word : words) {
                if (!OpeningPartTempo.valid(word) || word.right() <= previous.right()
                        || Math.abs(word.top() - start.top()) * height > unit * .82f
                        || Math.abs(word.bottom() - start.bottom()) * height > unit * .66f) continue;
                float separation = (word.left() - previous.right()) * width;
                if (separation < -unit * .12f || separation > unit * .98f
                        || closest != null && word.left() >= closest.left()) continue;
                String part = word.text().trim().toLowerCase(java.util.Locale.ROOT);
                String extended = modifier.isEmpty() ? part : modifier + " " + part;
                if (TEMPO_HEADING_MODIFIERS.stream().noneMatch(m -> m.equals(extended) || m.startsWith(extended + " "))
                        || !OpeningPartTempo.printedWord(word, gray, width, height)) continue;
                closest = word;
                expansion = extended;
            }
            if (closest == null) return null;
            modifier = expansion;
            top = Math.min(top, closest.top());
            bottom = Math.max(bottom, closest.bottom());
            if (TEMPO_HEADING_MODIFIERS.contains(modifier))
                return new PlayingTechniqueDetector.Word(name + " " + modifier,
                        start.left(), top, closest.right(), bottom);
            previous = closest;
        }
        return null;
    }

    /** A stacked section heading can start left of the first playable bar. */
    static int sectionHeadingOwner(
            MeasureNumberReconciler.NumberToken digits, byte[] gray, int width, int height,
            int equals, List<PlayingTechniqueDetector.Word> words, List<MeasureRegion> measures,
            TempoDirectionGeometry geometry) {
        if (words.isEmpty() || words.size() > 10000 || digits.annotationLeft() >= digits.left()) return -1;
        var equation = java.util.regex.Pattern.compile(
                "^\\p{L}[^=]*=\\h*" + digits.value() + "[)\\]]?$");
        PlayingTechniqueDetector.Word caption = null;
        for (var word : words) {
            if (word == null || word.text() == null
                    || Math.abs(word.left() - digits.annotationLeft()) * width > 2
                    || word.right() < digits.right() - 2f / width
                    || word.top() > digits.top() || word.bottom() < digits.bottom()
                    || !equation.matcher(word.text().strip()).matches()) continue;
            caption = word;
            break;
        }
        if (caption == null) return -1;
        double light = TempoEquationInk.printedBeatUnit(digits, gray, width, height, equals, 200);
        if (!Double.isFinite(light) || TempoEquationInk.printedBeatUnit(digits, gray, width, height, equals, 165) != light)
            return -1;
        RawStaffLineDetector.StaffLines next = null;
        for (var staff : geometry.staffs()) {
            if (staff.top() > caption.bottom() * height) {
                next = staff;
                break;
            }
            if (staff.bottom() >= caption.top() * height) return -1;
        }
        if (next == null || next.top() - caption.bottom() * height > next.gap() * 12) return -1;
        float gap = next.gap();
        int first = -1;
        for (int i = 0; i < measures.size(); i++) {
            var bar = measures.get(i);
            if (Math.abs(bar.top() * height - next.top()) <= gap * .3f
                    && next.bottom() <= bar.bottom() * height
                    && (first < 0 || bar.left() < measures.get(first).left())) first = i;
        }
        if (first <= 0 || caption.left() >= measures.get(first).left()
                || (measures.get(first).left() - caption.left()) * width > gap * 7) return -1;
        for (var number : words) {
            if (number == null || number.text() == null || !number.text().strip().matches("[0-9]{1,4}")
                    || number.top() <= caption.bottom()
                    || next.top() - number.bottom() * height < 0
                    || next.top() - number.bottom() * height > gap * 2.5f
                    || Math.abs(number.left() - caption.left()) * width > gap * 2.75f) continue;
            for (var title : words)
                if (title != null && title.text() != null
                        && title.text().strip().matches("\\p{L}+(?:[\\h'’-]+\\p{L}+)+")
                        && Math.abs(title.left() - caption.left()) * width <= gap * 2
                        && Math.abs(title.top() - caption.bottom()) * height <= gap
                        && title.bottom() < number.top()) return first;
        }
        return -1;
    }

    static int approximateFollowingMeasure(
            MeasureNumberReconciler.NumberToken anchor, List<MeasureRegion> measures) {
        int best = nearestFollowingMeasure(anchor, measures, false);
        if (best < 0) return -1;
        var row = measures.get(best);
        float distance = Float.MAX_VALUE;
        for (int i = 0; i < measures.size(); i++) {
            var m = measures.get(i);
            if (Math.abs(m.top() - row.top()) > .002f
                    || Math.abs(m.bottom() - row.bottom()) > .002f
                    || nearestFollowingMeasure(anchor, List.of(m), false) < 0) continue;
            float horizontal =
                    Math.max(0, Math.max(m.left() - anchor.left(), anchor.left() - m.right()));
            if (horizontal < distance) {
                distance = horizontal;
                best = i;
            }
        }
        return best;
    }

    /** A large printed eighth-note flag may cross both equals strokes at an opening. */
    static ProvedTempo crossedFlagOpening(
            List<PlayingTechniqueDetector.Word> words, byte[] gray, int width, int height,
            List<MeasureRegion> measures, int opening, TempoDirectionGeometry geometry) {
        if (opening < 0) return null;
        ProvedTempo selected = null;
        var bar = measures.get(opening);
        for (var word : words) {
            if (word == null || word.text() == null || word.bottom() >= bar.top()
                    || word.right() > bar.right() || word.left() < 0 || word.top() < 0
                    || word.bottom() <= word.top() || word.right() <= word.left()) continue;
            var digits = ISOLATED_DIGITS.matcher(word.text().trim());
            if (!digits.matches()) continue;
            int value = Integer.parseInt(digits.group(1));
            if (value < 30 || value > 400) continue;
            var token = TempoEquationInk.printedDigitBounds(new MeasureNumberReconciler.NumberToken(
                    value, word.left(), word.top(), word.right(), word.bottom()), gray, width, height);
            if (TempoEquationInk.equalsSignLeft(token, gray, width, height) >= 0) continue;
            int digitHeight = TempoEquationInk.printedDigitHeight(token, gray, width, height);
            if (digitHeight < 8 || digitHeight > 60) continue;
            int digitLeft = Math.round(token.left() * width);
            int pulseScale = Math.round(digitHeight * 1.55f);
            for (int clip = digitLeft - Math.round(digitHeight * .85f);
                    clip <= digitLeft - Math.round(digitHeight * .7f); clip++) {
                if (clip < 0) continue;
                int equals = TempoEquationInk.equalsSignLeft(token, gray, width, height, 175, clip);
                if (equals < 0) continue;
                int[] light = new int[8], dark = new int[8];
                if (TempoEquationInk.printedBeatUnitWithDigitHeight(token, gray, width, height, equals, 200,
                            pulseScale, light) != .5
                        || TempoEquationInk.printedBeatUnitWithDigitHeight(token, gray, width, height, equals, 165,
                            pulseScale, dark) != .5
                        || light[5] != equals - 1 || Math.abs(light[1] - dark[1]) > 2
                        || Math.abs(light[2] - dark[2]) > 2 || light[7] >= bar.top() * height)
                    continue;
                // Two surviving stroke ends must have an independent flagged stem and head.
                var owned = new MeasureNumberReconciler.NumberToken(value, token.left(), token.top(),
                        token.right(), token.bottom(), light[0] / (float) width);
                if (provedOpeningTempo(owned, gray, width, height, equals, measures, geometry, true) != opening)
                    continue;
                var mark = new ScoreTempoChange(opening, 0, value * .5, .5);
                if (selected != null && !selected.change().equals(mark)) return null;
                var glyph = new BeatGlyph(opening, light[4], light[5], light[6], light[7],
                        light[2], light[3]);
                selected = new ProvedTempo(mark, owned, equals, glyph);
                break;
            }
        }
        return selected;
    }

    static boolean canDeferStaffSearch(
            List<MeasureNumberReconciler.NumberToken> tokens,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures) {
        if ((long) width * height != gray.length) return false;
        for (Object measure : measures) if (!(measure instanceof MeasureRegion)) return false;
        for (Object token : tokens)
            if (!(token instanceof MeasureNumberReconciler.NumberToken)) return false;
        return true;
    }

    static int nearestFollowingMeasure(
            MeasureNumberReconciler.NumberToken token,
            List<MeasureRegion> measures,
            boolean inferOpening) {
        float centerX = (token.left() + token.right()) * .5f;
        float centerY = (token.top() + token.bottom()) * .5f;
        for (MeasureRegion staff : measures) {
            if (centerX >= staff.left() - .025f
                    && centerX <= staff.right() + .025f
                    && centerY > staff.top() + .002f
                    && centerY < staff.bottom()) return -1;
        }
        int best = -1;
        float bestDistance = Float.MAX_VALUE, bestHorizontal = Float.MAX_VALUE;
        for (int index = 0; index < measures.size(); index++) {
            MeasureRegion measure = measures.get(index);
            float rowHeight = measure.bottom() - measure.top();
            if (centerX < measure.left() - .025f
                    || centerX > measure.right() + .025f
                    // Clefs, accidentals and ledger lines can OCR as digits with a spurious
                    // nearby '='. A tempo annotation belongs above the staff, not inside it.
                    // Take Flight's treble clef became 47 BPM at measure 13 on the phone.
                    || token.bottom() > measure.top() + Math.min(.002f, rowHeight * .05f)
                    || token.bottom() < measure.top() - Math.max(.015f, rowHeight * 1.1f)) continue;
            float distance = Math.abs(measure.top() - token.bottom());
            float horizontal =
                    Math.max(
                            0,
                            Math.max(
                                    measure.left() - token.left(), token.left() - measure.right()));
            // Equal staff-row distances must not let a neighboring bar's margin steal the start.
            if (distance < bestDistance
                    || distance == bestDistance && horizontal < bestHorizontal) {
                bestDistance = distance;
                bestHorizontal = horizontal;
                best = index;
            }
        }
        if (best < 0) return -1;
        MeasureRegion target = measures.get(best);
        float topmost = Float.MAX_VALUE;
        for (MeasureRegion measure : measures) topmost = Math.min(topmost, measure.top());
        float tolerance = Math.max(.012f, (target.bottom() - target.top()) * .22f);
        if (inferOpening
                && Math.abs(target.top() - topmost) <= tolerance
                && token.bottom() <= target.top()) {
            for (int index = 0; index < measures.size(); index++) {
                MeasureRegion measure = measures.get(index);
                if (Math.abs(measure.top() - target.top()) <= tolerance
                        && measure.left() < measures.get(best).left()) best = index;
            }
        }
        return best;
    }

    /** A complete equation may precede the playable edge of the opening system. */
    static int provedOpeningTempo(
            MeasureNumberReconciler.NumberToken token,
            byte[] gray,
            int width,
            int height,
            int equals,
            List<MeasureRegion> measures, TempoDirectionGeometry geometry,
            boolean provedBeat) {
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
}
