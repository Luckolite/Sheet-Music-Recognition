// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;

/** Reattaches a printed mark only when its local optical proof agrees with the retained pitch. */
final class PrintedLocalAccidentalInk {
    private PrintedLocalAccidentalInk() {}

    static List<SourceLocalAccidental.ProvedMark> find(ScorePageInterpretation score,
            IntPredicate alreadyPrinted, byte[] raw, byte[] gray, int width, int height) {
        if (width <= 0 || height <= 0 || raw == null || gray == null
                || raw.length != (long) width * height || gray.length != raw.length
                || score.notes().size() > 4096) return List.of();
        var notes = score.notes();
        var proved = new ArrayList<SourceLocalAccidental.ProvedMark>();
        for (int owner = 0; owner < notes.size(); owner++) {
            var note = notes.get(owner);
            if (alreadyPrinted.test(owner) || !eligible(note)) continue;
            var bar = score.measures().get(note.measureIndex());
            float gap = (bar.bottom() - bar.top()) * height / 8.2f;
            if (gap < 9 || gap > 27) continue;
            float x = headX(bar, note, width);
            float y = note.pageY() * height;
            float clearance = Float.NEGATIVE_INFINITY;
            if (owner > 0 && notes.get(owner - 1).measureIndex() == note.measureIndex())
                clearance = headX(bar, notes.get(owner - 1), width) + gap * .32f;
            if (clearance >= x - gap
                    || owner + 1 < notes.size() && notes.get(owner + 1).measureIndex() == note.measureIndex()
                            && headX(bar, notes.get(owner + 1), width) - x < gap * .65f) continue;
            int sign = note.writtenAccidental();
            if ((note.articulations() & NoteOrnament.GRACE) != 0) {
                if (sign == ScoreNoteEvent.ACCIDENTAL_SHARP
                        && (note.articulations() & NoteOrnament.GRACE_SLASH) != 0
                        && owner + 1 < notes.size() && samePitchLane(note, notes.get(owner + 1))
                        && compactSharp(gray, width, height, x, y, gap, clearance)
                        && (gray == raw || compactSharp(raw, width, height, x, y, gap, clearance)))
                    proved.add(new SourceLocalAccidental.ProvedMark(note, sign, false));
                continue;
            }
            boolean afterGrace = owner > 0 && samePitchLane(note, notes.get(owner - 1))
                    && (notes.get(owner - 1).articulations() & NoteOrnament.GRACE) != 0;
            if (switch (sign) {
                case ScoreNoteEvent.ACCIDENTAL_SHARP ->
                        agree(raw, gray, width, height, x, y, gap, clearance, 1.95f, .86f, sign)
                        || agree(raw, gray, width, height, x, y, gap, clearance, 2.25f, 1.05f, sign)
                        || note.tiedFromPrevious() && agree(raw, gray, width, height, x, y, gap,
                                clearance, 1.65f, .95f, sign)
                        || afterGrace && agree(raw, gray, width, height, x, y, gap * .85f, clearance,
                                2.05f, .70f, sign);
                case ScoreNoteEvent.ACCIDENTAL_NATURAL ->
                        agree(raw, gray, width, height, x, y, gap, clearance, 1.95f, 1.05f, sign)
                        || agree(raw, gray, width, height, x, y, gap, clearance, 2.55f, .86f, sign)
                        || agree(raw, gray, width, height, x, y, gap, clearance, 1.75f, 1.08f, sign);
                case ScoreNoteEvent.ACCIDENTAL_FLAT ->
                        agree(raw, gray, width, height, x, y, gap, clearance, 2.65f, .70f, sign)
                        || agree(raw, gray, width, height, x, y, gap, clearance, 1.95f, .70f, sign);
                default -> false;
            }) proved.add(new SourceLocalAccidental.ProvedMark(note, sign, false));
        }
        return proved;
    }

    /** A ledger head can sit close to the natural's lower right spine. */
    static boolean provesCloseNatural(byte[] raw, byte[] gray, int width, int height,
            float x, float y, float gap, float clearance) {
        return agree(raw, gray, width, height, x, y, gap, clearance, 1.95f, .80f,
                ScoreNoteEvent.ACCIDENTAL_NATURAL);
    }

    private static boolean eligible(ScoreNoteEvent note) {
        int sign = note.writtenAccidental();
        return note.staffCount() == 1 && note.kind() == ScoreNoteEvent.Kind.PITCHED
                && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && (sign == ScoreNoteEvent.ACCIDENTAL_FLAT || sign == ScoreNoteEvent.ACCIDENTAL_NATURAL
                        || sign == ScoreNoteEvent.ACCIDENTAL_SHARP);
    }

    private static boolean samePitchLane(ScoreNoteEvent a, ScoreNoteEvent b) {
        return a.measureIndex() == b.measureIndex() && a.staffIndex() == b.staffIndex()
                && a.staffCount() == b.staffCount() && a.diatonicPitchIdentity() == b.diatonicPitchIdentity();
    }

    /** Tiny crossed sharps can have their clear center struck through by the staff. */
    private static boolean compactSharp(byte[] gray, int width, int height, float x, float y,
            float gap, float clearance) {
        int start = Math.max(Math.round(x - gap * 1.42f), (int) Math.ceil(clearance));
        int end = Math.round(x - gap * .36f);
        if (start < 2 || end + 2 >= width || y - gap < 2 || y + gap >= height - 2) return false;
        boolean[] stems = new boolean[Math.max(0, end - start + 1)];
        for (int c = start; c <= end; c++)
            stems[c - start] = shaftInk(gray, width, c, y, gap, -.86f, -.55f)
                    && shaftInk(gray, width, c, y, gap, .46f, .69f);
        for (int left = start; left < end; left++) {
            if (!stems[left - start]) continue;
            for (int right = left + Math.round(gap * .26f);
                    right <= Math.min(end, left + Math.round(gap * .53f)); right++) {
                if (stems[right - start] && pairedMiniatureBars(gray, width, height, left, right, y, gap))
                    return true;
            }
        }
        return false;
    }

    private static boolean shaftInk(byte[] gray, int width, int x, float y,
            float gap, float from, float to) {
        int support = 0;
        for (int row = Math.round(y + from * gap); row <= Math.round(y + to * gap); row++) {
            int pixel = row * width + x;
            if ((gray[pixel - 1] & 255) < 172 || (gray[pixel] & 255) < 172
                    || (gray[pixel + 1] & 255) < 172) support++;
        }
        return support >= 3;
    }

    private static boolean pairedMiniatureBars(byte[] gray, int width, int height, int left, int right,
            float y, float gap) {
        for (float slope : new float[] {.30f, .42f, .55f}) {
            for (int upper = Math.round(y - gap * .63f); upper <= y - gap * .24f; upper++) {
                if (!miniatureBar(gray, width, left, right, upper, slope)) continue;
                int start = Math.max(Math.round(y + gap * .10f), upper + Math.round(gap * .51f));
                int end = Math.min(Math.round(y + gap * .54f), upper + Math.round(gap * .93f));
                for (int lower = start; lower <= end; lower++) {
                    if (!miniatureBar(gray, width, left, right, lower, slope)) continue;
                    int middle = (upper + lower) / 2;
                    int x = (left + right) / 2;
                    if ((gray[middle * width + x] & 255) >= 171
                            || FlagRootStaffRule.matches(gray, width, height, middle, x, gap, 155))
                        return true;
                }
            }
        }
        return false;
    }

    private static boolean miniatureBar(byte[] gray, int width, int left, int right,
            int center, float slope) {
        int misses = 0;
        for (int x = left - 1; x <= right + 1; x++) {
            int y = Math.round(center - slope * (x - (left + right) * .5f));
            int i = y * width + x;
            if ((gray[i - width] & 255) < 160 || (gray[i] & 255) < 160
                    || (gray[i + width] & 255) < 160) continue;
            if (x == left - 1 || x == right + 1 || ++misses > 1) return false;
        }
        return true;
    }

    private static float headX(MeasureRegion bar, ScoreNoteEvent note, int width) {
        return (bar.left() + (bar.right() - bar.left()) * note.positionInMeasure()) * width;
    }

    private static boolean agree(byte[] raw, byte[] gray, int width, int height,
            float x, float y, float gap, float clearance, float leftGaps, float rightGaps, int sign) {
        int left = Math.max(Math.round(x - leftGaps * gap), (int) Math.ceil(clearance));
        int right = Math.round(x - rightGaps * gap);
        if (left < 0 || right >= width || right - left < gap * .65f) return false;
        return proves(gray, width, height, x, y, gap, left, right, sign)
                && (raw == gray || proves(raw, width, height, x, y, gap, left, right, sign));
    }

    private static boolean proves(byte[] gray, int width, int height, float x, float y, float gap,
            int left, int right, int sign) {
        return switch (sign) {
            case ScoreNoteEvent.ACCIDENTAL_SHARP ->
                    OmrScoreInterpreter.provesBoundedSharpInk(gray, width, height, x, y, gap, left, right);
            case ScoreNoteEvent.ACCIDENTAL_NATURAL ->
                    OmrScoreInterpreter.provesBoundedNaturalInk(gray, width, height, x, y, gap, left, right);
            case ScoreNoteEvent.ACCIDENTAL_FLAT ->
                    OmrScoreInterpreter.provesBoundedFlatInk(gray, width, height, y, gap, left, right);
            default -> false;
        };
    }
}
