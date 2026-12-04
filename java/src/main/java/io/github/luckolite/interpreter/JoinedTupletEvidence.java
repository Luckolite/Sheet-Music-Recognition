// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.TripletRhythmDetector.Glyph;
import io.github.luckolite.interpreter.TripletRhythmDetector.OwnedPrintedThree;
import java.util.List;

/** Distinguishes joined tuplet numerals from nearby captions and beams. */
final class JoinedTupletEvidence {
    private JoinedTupletEvidence() {}

    /**
     * Cheap candidate filter only: two horizontal arms separated by original paper. Full exact
     * printed-group/curve/glyph proof is still required before any ratio changes.
     */
    static boolean hasJoinedBracketCandidate(
            byte[] gray, int width, int height, float x1, float x3, float headTop, float gap) {
        if (gray == null
                || width < 1
                || height < 1
                || gray.length != (long) width * height
                || !Float.isFinite(gap)
                || gap < 4
                || !Float.isFinite(x1)
                || !Float.isFinite(x3)
                || !Float.isFinite(headTop)
                || x1 >= x3) return false;
        float middle = (x1 + x3) * .5f;
        int l = Math.max(0, Math.round(x1 - gap * .3f)),
                lr = Math.min(width - 1, Math.round(middle - gap * .65f));
        int rl = Math.max(0, Math.round(middle + gap * .65f)),
                r = Math.min(width - 1, Math.round(x3 + gap * .3f));
        int top = Math.max(0, Math.round(headTop - gap * 7)),
                bottom = Math.min(height - 1, Math.round(headTop - gap));
        if (lr - l < gap || r - rl < gap) return false;
        for (int y = top; y <= bottom; y++) {
            int left = 0, right = 0;
            boolean gapPaper = false;
            for (int x = l; x <= lr; x++) if ((gray[y * width + x] & 255) <= 165) left++;
            if (left < (lr - l + 1) * .60f) continue;
            for (int x = rl; x <= r; x++) if ((gray[y * width + x] & 255) <= 165) right++;
            if (right < (r - rl + 1) * .60f) continue;
            for (int x = lr + 1; x < rl; x++)
                if ((gray[y * width + x] & 255) == 255) {
                    gapPaper = true;
                    break;
                }
            if (gapPaper) return true;
        }
        return false;
    }

    /** A partial numeral between neighboring glyphs on the same text baseline is caption ink. */
    static boolean joinedNumeralSharesCaption(
            byte[] gray, int width, int height, int left, int top, int right, int bottom, float gap) {
        int firstRow = Math.max(0, top - Math.round(gap * .45f));
        int lastRow = Math.min(height - 1, bottom + Math.round(gap * .2f));
        int firstColumn = Math.max(0, left - Math.round(gap * 2.5f));
        int lastColumn = Math.min(width - 1, right + Math.round(gap * 3.5f));
        int runStart = -1, runTop = height, runBottom = -1;
        int before = 0, after = 0;
        for (int x = firstColumn; x <= lastColumn + 1; x++) {
            int inkTop = height, inkBottom = -1;
            if (x <= lastColumn)
                for (int y = firstRow; y <= lastRow; y++) {
                    if ((gray[y * width + x] & 255) >= 150) continue;
                    inkTop = Math.min(inkTop, y);
                    inkBottom = y;
                }
            if (inkBottom >= 0) {
                if (runStart < 0) runStart = x;
                runTop = Math.min(runTop, inkTop);
                runBottom = Math.max(runBottom, inkBottom);
            } else if (runStart >= 0) {
                int span = x - runStart, glyphHeight = runBottom - runTop + 1;
                if (span >= gap * .33f && span <= gap * 1.6f
                        && glyphHeight >= (bottom - top + 1) * .72f
                        && Math.abs(runBottom - bottom) <= gap * .45f) {
                    if (x <= left) before++;
                    if (runStart > right) after++;
                }
                runStart = -1;
                runTop = height;
                runBottom = -1;
            }
        }
        return before > 0 && after > 0 && before + after >= 3;
    }

    static boolean hasCompetingJoinedBeamOwner(
            Glyph glyph,
            ScoreNoteEvent first,
            List<ScoreNoteEvent> heads,
            MeasureRegion bar,
            byte[] gray,
            int width,
            int height,
            float gap,
            float ownDistance,
            List<OwnedPrintedThree> proven) {
        float cx = (glyph.left() + glyph.right()) * .5f;
        for (var a : heads) {
            if (a.measureIndex() != first.measureIndex()
                    || a.staffCount() != first.staffCount()
                    || a.staffIndex() == first.staffIndex()
                    || a.beamCount() < 1
                    || a.stemDirection() == 0) continue;
            float ax = (bar.left() + a.positionInMeasure() * (bar.right() - bar.left())) * width;
            if (ax >= cx || cx - ax > gap * 26) continue;
            for (var b : heads) {
                if (b.measureIndex() != a.measureIndex()
                        || b.staffCount() != a.staffCount()
                        || b.staffIndex() != a.staffIndex()
                        || b.beamCount() != a.beamCount()
                        || b.stemDirection() != a.stemDirection()) continue;
                float bx =
                        (bar.left() + b.positionInMeasure() * (bar.right() - bar.left())) * width;
                if (bx <= cx || bx - ax > gap * 26) continue;
                float other =
                        PrintedTupletBeamOwner.joinedDistance(
                                gray,
                                width,
                                height,
                                ax,
                                a.pageY() * height,
                                bx,
                                b.pageY() * height,
                                gap,
                                a.stemDirection(),
                                glyph.left(),
                                glyph.top(),
                                glyph.right(),
                                glyph.bottom());
                if (Float.isFinite(other) && other <= ownDistance + gap * .1f) {
                    boolean alreadyOwned = false;
                    for (var proof : proven) {
                        if (proof.measure() != a.measureIndex()
                                || proof.staff() != a.staffIndex()
                                || proof.count() != a.staffCount()
                                || proof.direction() != a.stemDirection()
                                || proof.beams() != a.beamCount()
                                || Math.abs(proof.firstX() - ax) > gap * .4f
                                || Math.abs(proof.lastX() - bx) > gap * .4f
                                || a.pageY() * height < proof.firstTop() - gap * .4f
                                || a.pageY() * height > proof.firstBottom() + gap * .4f
                                || b.pageY() * height < proof.lastTop() - gap * .4f
                                || b.pageY() * height > proof.lastBottom() + gap * .4f) continue;
                        var known = proof.glyph();
                        boolean separate =
                                Math.abs(
                                                        (known.left()
                                                                        + known.right()
                                                                        - glyph.left()
                                                                        - glyph.right())
                                                                * .5f)
                                                > gap * .35f
                                        || Math.abs(
                                                        (known.top()
                                                                        + known.bottom()
                                                                        - glyph.top()
                                                                        - glyph.bottom())
                                                                * .5f)
                                                > gap * .35f;
                        if (separate && proof.distance() + gap * .1f < other) {
                            alreadyOwned = true;
                            break;
                        }
                    }
                    if (!alreadyOwned) return true;
                }
            }
        }
        return false;
    }
}
