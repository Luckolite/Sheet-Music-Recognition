// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Remap proven key or meter previews onto the next playable boundary. */
final class VerifiedCourtesyKeyTail {
    static final boolean CHECK_TERMINAL_PREVIEWS = CourtesyTailPolicy.CHECK_TERMINAL_PREVIEWS;

    static ScorePageInterpretation apply(
            ScorePageInterpretation s, byte[] labels, byte[] gray, int width, int height) {
        if (s == null || s.measures().size() < 3) return s;
        var staffs =
                ScoreDynamicsDetector.alignStaffs(
                        OmrScoreInterpreter.techniqueStaffs(
                                labels, gray, width, height, s.measures()),
                        s.notes(),
                        height);
        // Keep recognized signatures until their preview measures can be mapped to actual time.
        s = CourtesyTailSelection.trimMeterTails(s, labels, gray, width, height, staffs);
        if (CHECK_TERMINAL_PREVIEWS) {
            s = trimOpeningMeterPocket(s, labels, gray, width, height, staffs);
            s = trimTerminalKeyOnly(s, labels, gray, width, height, staffs);
        }
        return CourtesyTailSelection.trimKeyTails(s, labels, gray, width, height, staffs);
    }

    /** A page-end key preview may have no timed key change until the following page. */
    private static ScorePageInterpretation trimTerminalKeyOnly(
            ScorePageInterpretation score, byte[] labels, byte[] gray, int width, int height,
            List<PlayingTechniqueDetector.Staff> staffs) {
        int cut = score.measures().size() - 1;
        if (cut < 1 || score.notes().stream().anyMatch(n -> n.measureIndex() == cut)
                || score.meterChanges().stream().anyMatch(m -> m.measureIndex() == cut)
                || score.multiRestGroups().stream().anyMatch(g -> g.firstMeasureIndex() <= cut
                        && g.firstMeasureIndex() + g.measureCount() > cut)
                || CourtesyTailOwnership.hasTimedOwners(score, cut, false)) return score;
        var tail = score.measures().get(cut);
        var prior = score.measures().get(cut - 1);
        if (tail.cadenceQuarterBeats() != 0 || prior.right() > tail.left()
                || Math.abs(tail.top() - prior.top()) > (tail.bottom() - tail.top()) * .25f)
            return score;
        PlayingTechniqueDetector.Staff owner = null;
        for (var staff : staffs) {
            float center = (staff.top() + staff.bottom()) * .5f / height;
            if (center < tail.top() || center > tail.bottom()) continue;
            if (owner != null || staff.count() != 1) return score;
            owner = staff;
        }
        if (owner == null || !CourtesyKeyTailInk.matches(labels, gray, width, height,
                Math.round(tail.left() * width), Math.round(tail.right() * width),
                Math.round(owner.top()), owner.gap())) return score;
        return CourtesyMeasureRemap.remove(score, cut);
    }

    /** A model boundary inside the opening meter can leave a clef-only region before the music. */
    private static ScorePageInterpretation trimOpeningMeterPocket(
            ScorePageInterpretation score, byte[] labels, byte[] gray, int width, int height,
            List<PlayingTechniqueDetector.Staff> staffs) {
        if (gray == null || score.measures().size() < 2
                || score.meterChanges().stream().noneMatch(m -> m.measureIndex() == 1)
                || score.meterChanges().stream().anyMatch(m -> m.measureIndex() == 0)
                || score.notes().stream().anyMatch(n -> n.measureIndex() == 0)
                || CourtesyTailOwnership.hasTimedOwners(score, 0, true)) return score;
        var pocket = score.measures().get(0);
        var music = score.measures().get(1);
        if (Math.abs(pocket.top() - music.top()) > (pocket.bottom() - pocket.top()) * .15f
                || pocket.right() > music.left() || pocket.cadenceQuarterBeats() != 0) return score;
        var lanes = staffs.stream().filter(s -> {
            float center = (s.top() + s.bottom()) * .5f / height;
            return center >= pocket.top() && center <= pocket.bottom();
        }).toList();
        if (lanes.size() != 1) return score;
        var staff = lanes.get(0);
        float gap = staff.gap();
        int split = Math.round((pocket.right() + music.left()) * width * .5f);
        int top = Math.round(staff.top()), bottom = Math.round(staff.bottom());
        int headerLeft = Math.max(0, Math.round(pocket.left() * width - gap * 3f));
        int radius = Math.max(2, Math.round(gap * .5f));
        if (gap < 6 || (pocket.right() - pocket.left()) * width > gap * 3.8f
                || (music.left() - pocket.right()) * width > gap * 1.35f
                || split - radius < 1 || split + radius >= width
                || top < 0 || bottom >= height) return score;
        int clefInk = 0;
        for (int x = headerLeft; x < split; x++)
            for (int y = top; y <= bottom; y++) {
                int at = y * width + x;
                if (labels[at] == OmrMeasurePostProcessor.CLEF_OR_KEY && (gray[at] & 255) < 180)
                    clefInk++;
            }
        if (clefInk < gap * gap * .5f) return score;
        for (int x = split - radius; x <= split + radius; x++)
            if (OmrMeasurePostProcessor.verticalRuleAt(gray, width, x, top, bottom, gap)
                    && !openingMeterNumeralRail(labels, gray, width, x, top, bottom, gap))
                return score;
        double firstAttack = score.notes().stream().filter(n -> n.measureIndex() == 1)
                .mapToDouble(ScoreNoteEvent::positionInMeasure).min().orElse(1);
        double firstRest = score.rests().stream().filter(r -> r.measureIndex() == 1)
                .mapToDouble(ScoreRestEvent::positionInMeasure).min().orElse(1);
        double firstContent = Math.min(firstAttack, firstRest);
        double x = (music.left() + firstContent * (music.right() - music.left())) * width;
        if (firstContent >= 1 || x - split < gap * 2.45f) return score;
        int first = score.firstMeasureNumber();
        return CourtesyMeasureRemap.remove(score, 0, first > 1 ? first + 1 : first);
    }

    /** A stacked symbol can mimic a full rule where its upper and lower strokes align. */
    private static boolean openingMeterNumeralRail(
            byte[] labels, byte[] gray, int width, int x, int top, int bottom, float gap) {
        int radius = Math.max(1, Math.round(gap * .12f));
        for (int col = Math.max(0, x - radius); col <= Math.min(width - 1, x + radius); col++) {
            int upper = 0, lower = 0, dark = 0;
            for (int y = top; y <= bottom; y++) {
                float row = (y - top) / gap;
                if (Math.abs(row - Math.round(row)) <= .22f) continue;
                int at = y * width + col;
                if ((gray[at] & 255) >= 180) continue;
                dark++;
                if (labels[at] == OmrMeasurePostProcessor.SYMBOL) {
                    if (row < 2) upper++;
                    else lower++;
                }
            }
            if (Math.min(upper, lower) >= gap * .6f && upper + lower >= dark * .82f)
                return true;
        }
        return false;
    }
}
