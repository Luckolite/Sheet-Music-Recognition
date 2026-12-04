// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** Rest-owned directions require an identified silent glyph and complete local printed rails. */
final class PrintedRestDirection {
    /** Release requires the unique printed rest and its resolved written duration. */
    static double release(
            ScorePageInterpretation score, ExpressionColumns.Column column, float beats,
            double start) {
        if (ScoreExpressionDetector.USE_CACHED_REST_RELEASE_ONSET
                && (!Double.isFinite(start) || start < 0)) return Double.NaN;
        ScoreRestEvent target = null;
        for (var rest : score.rests())
            if (rest.measureIndex() == column.measure()
                    && rest.staffIndex() == column.staff()
                    && rest.staffCount() == column.count()
                    && Math.abs(rest.positionInMeasure() - column.position()) <= .018f) {
                if (target != null || rest.isFullMeasure()) return Double.NaN;
                target = rest;
            }
        if (target == null) return Double.NaN;
        if (!ScoreExpressionDetector.USE_CACHED_REST_RELEASE_ONSET) {
            start = onset(score, column.measure(), column.staff(), column.count(),
                    column.position(), beats);
        }
        double duration = target.resolvedDurationBeats(beats), end = start + duration;
        if ((!ScoreExpressionDetector.USE_CACHED_REST_RELEASE_ONSET
                        && (!Double.isFinite(start) || start < 0))
                || !Double.isFinite(duration)
                || duration <= 0
                || !Double.isFinite(end)
                || end <= start
                || end > beats) return Double.NaN;
        return end;
    }

    static boolean allows(ScoreExpressiveEvent.Kind kind) {
        return switch (kind) {
            case RITARDANDO,
                            RALLENTANDO,
                            RITENUTO,
                            ACCELERANDO,
                            A_TEMPO,
                            TEMPO_PRIMO,
                            TEMPO_MARKING,
                            SAME_TEMPO,
                            METRIC_MODULATION ->
                    true;
            default -> false;
        };
    }

    static ScoreRestEvent find(
            ScorePageInterpretation score,
            List<PlayingTechniqueDetector.Staff> staffs,
            PlayingTechniqueDetector.Word word,
            byte[] gray,
            int w,
            int h) {
        return find(score, staffs, word, gray, w, h, false, false);
    }

    static ScoreRestEvent findPedalCaption(
            ScorePageInterpretation score,
            List<PlayingTechniqueDetector.Staff> staffs,
            PlayingTechniqueDetector.Word word,
            byte[] gray,
            int w,
            int h) {
        if (!ExpressiveDirectionText.pedalRingCaption(word.text())) return null;
        return find(score, staffs, word, gray, w, h, true, false);
    }

    static ScoreRestEvent tempoRest(
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Staff> staffs,
            PlayingTechniqueDetector.Word word, byte[] gray, int width, int height) {
        return find(score, staffs, word, gray, width, height, false, true);
    }

    static boolean allowsPedalCaption(ScoreExpressiveEvent.Kind kind, String text) {
        return kind == ScoreExpressiveEvent.Kind.UNRESOLVED_DIRECTION
                && ExpressiveDirectionText.pedalRingCaption(text);
    }

    static boolean pedalCaption(ScoreExpressiveEvent event) {
        return event.kind() == ScoreExpressiveEvent.Kind.UNRESOLVED_DIRECTION
                && !event.evidence().isEmpty()
                && event.targetEventId()
                        .filter(id -> id.startsWith("expression-rest-column:"))
                        .isPresent()
                && event.evidence().stream()
                        .allMatch(
                                e ->
                                        e.sourceId().equals("printed-expression-word")
                                                && allowsPedalCaption(
                                                        event.kind(), e.printedText()));
    }

    private static boolean uniqueFullRest(ScorePageInterpretation score, ScoreRestEvent rest) {
        return rest.isFullMeasure() && onlyWrittenRest(score, rest);
    }

    private static boolean onlyWrittenRest(ScorePageInterpretation score, ScoreRestEvent rest) {
        for (var note : score.notes())
            if (note.measureIndex() == rest.measureIndex()
                    && note.staffIndex() == rest.staffIndex()
                    && note.staffCount() == rest.staffCount()) return false;
        for (var other : score.rests())
            if (other != rest
                    && other.measureIndex() == rest.measureIndex()
                    && other.staffIndex() == rest.staffIndex()
                    && other.staffCount() == rest.staffCount()) return false;
        return true;
    }

    private static ScoreRestEvent find(
            ScorePageInterpretation score,
            List<PlayingTechniqueDetector.Staff> staffs,
            PlayingTechniqueDetector.Word word,
            byte[] gray,
            int w,
            int h,
            boolean caption, boolean tempo) {
        if (gray == null || w <= 0 || h <= 0 || gray.length != (long) w * h) return null;
        float x = word.left() * w, top = word.top() * h, bottom = word.bottom() * h;
        if (!Float.isFinite(x)
                || !Float.isFinite(top)
                || !Float.isFinite(bottom)
                || !Float.isFinite(word.right())
                || word.right() < word.left()
                || word.right() > 1
                || x < 0
                || x >= w
                || top < 0
                || bottom >= h
                || bottom < top) return null;
        float ownerX = caption ? (word.left() + word.right()) * .5f : word.left();
        float probeX = ownerX * w, right = word.right() * w;
        PlayingTechniqueDetector.Staff firstStaff = null;
        float[] firstRules = null;
        IdentityHashMap<PlayingTechniqueDetector.Staff, float[]> otherRules = null;
        IdentityHashMap<PlayingTechniqueDetector.Staff, Float> captionTops = null;
        ScoreRestEvent best = null;
        float rank = Float.MAX_VALUE;
        boolean ambiguous = false;
        for (var rest : score.rests()) {
            if (rest.measureIndex() < 0
                    || rest.measureIndex() >= score.measures().size()
                    || !Float.isFinite(rest.pageY())
                    || !Float.isFinite(rest.positionInMeasure())
                    || rest.positionInMeasure() < 0
                    || rest.positionInMeasure() > 1) continue;
            var m = score.measures().get(rest.measureIndex());
            boolean beginsOutside = ownerX < m.left();
            if (ownerX > m.right()
                    || caption && (beginsOutside || word.right() > m.right() || !uniqueFullRest(score, rest)))
                continue;
            if (beginsOutside && (tempo || word.right() <= m.left() || word.right() > m.right()
                    || !centeredWholeGlyph(rest) || !onlyWrittenRest(score, rest)
                    || ExpressiveDirectionText.parse(word.text()).stream().noneMatch(d -> switch (d.kind()) {
                        case RALLENTANDO, RITARDANDO, ACCELERANDO -> true;
                        default -> false;
                    }))) continue;
            float rx = (m.left() + rest.positionInMeasure() * (m.right() - m.left())) * w;
            float dx = tempo ? Math.abs(rx - x)
                    : Math.max(0, Math.max(x - rx, rx - right));
            for (var staff : staffs) {
                float gap = staff.gap(), center = (staff.top() + staff.bottom()) * .5f;
                if (staff.index() != rest.staffIndex()
                        || staff.count() != rest.staffCount()
                        || !Float.isFinite(gap)
                        || gap < 6
                        || gap > Math.min(w, h) / 8f
                        || center / h < m.top()
                        || center / h > m.bottom()
                        || Math.abs(rest.pageY() * h - center) > gap * 2.5f
                        || (dx > gap * (tempo ? 1.35f : 3) && !measureStartWholeRest(score, rest, word, gap, w)))
                    continue;
                float[] rules;
                if (beginsOutside) {
                    // This probe depends on the measure edge, so it cannot use the staff cache.
                    float edge = m.left() * w;
                    float probe = edge + gap;
                    if (edge - x > .65f * gap || probe >= m.right() * w) continue;
                    rules = PrintedDirectionStaff.printedRules(gray, w, h, probe, staff.bottom(), gap);
                } else if (firstStaff == staff) {
                    rules = firstRules;
                } else if (firstStaff == null) {
                    firstStaff = staff;
                    firstRules = rules = PrintedDirectionStaff.printedRules(
                            gray, w, h, probeX, staff.bottom(), gap);
                } else {
                    if (otherRules == null) otherRules = new IdentityHashMap<>();
                    rules = otherRules.get(staff);
                    if (rules == null && !otherRules.containsKey(staff)) {
                        rules = PrintedDirectionStaff.printedRules(gray, w, h, probeX, staff.bottom(), gap);
                        otherRules.put(staff, rules);
                    }
                }
                if (rules == null
                        || Math.abs(rules[0] - staff.bottom()) > gap * .5f
                        || Math.abs(rules[1] - gap) > gap * .15f) continue;
                float localTop = rules[0] - rules[1] * 4;
                if (beginsOutside && !behindPrintedBoundary(gray, w, h, x, localTop, rules[0], rules[1]))
                    continue;
                float observedTop = top;
                if (caption && top < rules[0] + gap * .25f && bottom > rules[0]) {
                    if (captionTops == null) captionTops = new IdentityHashMap<>();
                    float[] captionRules = rules;
                    float body = captionTops.computeIfAbsent(staff,
                            key -> CaptionRuleSeparator.bodyTop(gray, w, h, word, captionRules[0], captionRules[1]));
                    if (Float.isFinite(body)) observedTop = body;
                }
                float vertical =
                        bottom <= localTop - gap * .25f
                                ? (localTop - bottom) / gap
                                : observedTop >= rules[0] + gap * .25f
                                        ? (observedTop - rules[0]) / gap
                                        : Float.POSITIVE_INFINITY;
                // An OCR margin can touch the top line even though the tempo word is above it.
                if (tempo && top <= localTop - gap && bottom <= localTop + gap * .3f)
                    vertical = Math.max(0, (localTop - bottom) / gap);
                if (vertical > 4.5f) continue;
                float distance = vertical + dx / gap * (tempo ? .3f : .05f);
                if (distance < rank - .1f) {
                    best = rest;
                    rank = distance;
                    ambiguous = false;
                } else if (Math.abs(distance - rank) <= .1f && best != rest) ambiguous = true;
            }
        }
        if (ambiguous) return null;
        return best != null
                ? best
                : caption ? null : PrintedMultiRestDirection.find(score, staffs, word, gray, w, h);
    }

    private static boolean centeredWholeGlyph(ScoreRestEvent rest) {
        return rest.durationBeats() == 4 && rest.positionInMeasure() >= .40f
                && rest.positionInMeasure() <= .60f;
    }

    /** Allow decoder bar margins only after a complete physical rail precedes the caption. */
    private static boolean behindPrintedBoundary(
            byte[] gray, int width, int height, float x, float top, float bottom, float gap) {
        int a = Math.round(top), b = Math.round(bottom);
        if (a < 0 || b >= height) return false;
        for (int px = Math.max(0, Math.round(x - .7f * gap)); px <= x; px++)
            if (OmrMeasurePostProcessor.verticalRuleAt(gray, width, px, a, b, gap)) return true;
        return false;
    }

    /** A leading direction can precede the centered glyph of an otherwise silent bar. */
    private static boolean measureStartWholeRest(
            ScorePageInterpretation score,
            ScoreRestEvent rest,
            PlayingTechniqueDetector.Word word,
            float gap,
            int width) {
        if (rest.durationBeats() != 4
                || rest.positionInMeasure() < .35f
                || rest.positionInMeasure() > .65f) return false;
        var measure = score.measures().get(rest.measureIndex());
        float center =
                measure.left() + rest.positionInMeasure() * (measure.right() - measure.left());
        if ((word.left() - measure.left()) * width > 2 * gap || word.right() >= center)
            return false;
        for (var n : score.notes())
            if (n.measureIndex() == rest.measureIndex()
                    && n.staffIndex() == rest.staffIndex()
                    && n.staffCount() == rest.staffCount()) return false;
        for (var r : score.rests())
            if (r != rest
                    && r.measureIndex() == rest.measureIndex()
                    && r.staffIndex() == rest.staffIndex()
                    && r.staffCount() == rest.staffCount()) return false;
        return true;
    }

    static double onset(
            ScorePageInterpretation score,
            int measure,
            int staff,
            int count,
            float position,
            float beats) {
        if (measure < 0
                || measure >= score.measures().size()
                || !Float.isFinite(beats)
                || beats <= 0) return Double.NaN;
        ScoreRestEvent target = null;
        for (var r : score.rests())
            if (r.measureIndex() == measure
                    && r.staffIndex() == staff
                    && r.staffCount() == count
                    && Math.abs(r.positionInMeasure() - position) <= .018f) {
                if (target != null) return Double.NaN;
                target = r;
            }
        if (target == null)
            return PrintedMultiRestDirection.provedOnset(score, measure, staff, count, position);
        // Legacy whole-glyph events can retain their four-beat shape in a shorter silent bar.
        // The measured rest owns its start even when its serialized duration cannot fit the meter.
        if (target.isFullMeasure() || beats < 4 && centeredWholeGlyph(target))
            return onlyWrittenRest(score, target) ? 0 : Double.NaN;
        return RestFermataClock.provedOnset(target, score.rests(), score.notes(), beats);
    }

    static List<Integer> currentTargetIndices(
            ScorePageInterpretation score, int measure, int staff, int count, float position) {
        if (measure < 0 || measure >= score.measures().size()) return List.of();
        var indices = new ArrayList<Integer>();
        for (int i = 0; i < score.rests().size(); i++) {
            var r = score.rests().get(i);
            if (r.measureIndex() == measure
                    && r.staffIndex() == staff
                    && r.staffCount() == count
                    && Math.abs(r.positionInMeasure() - position) <= .018f) indices.add(i);
        }
        return List.copyOf(indices);
    }
}
