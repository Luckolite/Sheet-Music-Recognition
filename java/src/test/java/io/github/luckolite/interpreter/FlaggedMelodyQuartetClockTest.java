// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.*;

public class FlaggedMelodyQuartetClockTest {
    private static final int W = 660, H = 375;
    private static final int[] X = {133, 169, 205, 241, 277, 313, 349, 385};
    private static final int[] STEP = {-1, -2, -1, -2, -2, -3, -3, -4};
    private static final int[] UP_X = {X[0], X[2], X[6]};
    private static final int[] UP_STEP = {1, 5, -1};
    private static final int[] UP_TIP = {62, 37, 74};
    private static final int STAFF_BOTTOM = 148, GAP = 17;
    private static final MeasureRegion BAR = new MeasureRegion(100f / W, 408f / W, 50f / H, 329f / H);
    private static final List<MeasureRegion> ROW = List.of(BAR,
            new MeasureRegion(418f / W, 510f / W, BAR.top(), BAR.bottom()),
            new MeasureRegion(520f / W, 650f / W, BAR.top(), BAR.bottom()));

    private static int upperY(int step) {
        return Math.round(STAFF_BOTTOM - step * GAP * .5f);
    }

    private static ScoreNoteEvent note(int x, int y, int step, int staff, int beam, int stem) {
        return new ScoreNoteEvent(0, (x - 100f) / 308, step, staff, 2, y / (float) H,
                false, 0, beam, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, beam == 0 ? 1 : 0)
                .withStemDirection(stem);
    }

    private static List<ScoreNoteEvent> notes(int firstBeams) {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < X.length; i++) notes.add(note(X[i], upperY(STEP[i]), STEP[i], 0, 2, -1));
        for (int i = 0; i < UP_X.length; i++)
            notes.add(note(UP_X[i], upperY(UP_STEP[i]), UP_STEP[i], 0, i == 0 ? firstBeams : i == 1 ? 0 : 1, 1));
        notes.add(note(X[0], 253, 6, 1, 0, -1));
        notes.add(note(X[0], 287, 2, 1, 0, -1));
        notes.add(note(X[4], 321, -2, 1, 0, 1));
        notes.sort(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
        return notes;
    }

    private static byte[] engraving() {
        byte[] ink = new byte[W * H];
        Arrays.fill(ink, (byte) 239);
        for (int top : new int[]{STAFF_BOTTOM - 4 * GAP, 236})
            for (int row = 0; row < 5; row++) draw(ink, top + row * GAP, top + row * GAP, 97, 416, 63);
        draw(ink, 77, 308, 99, 101, 35);
        draw(ink, 77, 308, 412, 414, 35);
        for (int i = 0; i < X.length; i++) {
            int y = upperY(STEP[i]);
            draw(ink, y, 237, X[i] - 9, X[i] - 7, 48);
            draw(ink, y - 4, y + 4, X[i] - 7, X[i] + 6, 41);
        }
        for (int i : new int[]{0, 4}) {
            draw(ink, 216, 223, X[i] - 9, X[i + 3] - 7, 48);
            draw(ink, 230, 237, X[i] - 9, X[i + 3] - 7, 48);
        }
        for (int i = 0; i < UP_X.length; i++) {
            int y = upperY(UP_STEP[i]), shaft = UP_X[i] + 8, tip = UP_TIP[i];
            draw(ink, tip, y, shaft, shaft + 2, 36);
            draw(ink, y - 4, y + 4, UP_X[i] - 7, UP_X[i] + 8, 37);
            if (i == 1) continue;
            for (int dy = 0; dy < 22; dy++) {
                int offset = dy < 11 ? dy : 17 - dy / 2;
                draw(ink, tip + dy, tip + dy, shaft + offset, shaft + offset + 2, 31);
            }
        }
        draw(ink, 253, 331, X[0] - 9, X[0] - 7, 43);
        draw(ink, 250, 257, X[0] - 8, X[0] + 7, 48);
        draw(ink, 283, 291, X[0] - 8, X[0] + 7, 48);
        draw(ink, 250, 321, X[4] + 8, X[4] + 10, 38);
        draw(ink, 317, 325, X[4] - 8, X[4] + 9, 45);
        return ink;
    }

    private static void draw(byte[] ink, int top, int bottom, int left, int right, int tone) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(ink, y * W + left, y * W + right + 1, (byte) tone);
    }

    @Test
    public void timingKeepsTheThreeMelodyAttacksSeparateFromEightSixteenths() {
        var notes = notes(1);
        var rhythm = OpposedSixteenthVoice.eighthQuarterOverQuartets(notes.stream()
                .filter(n -> n.staffIndex() == 0).toList(), false);
        assertNotNull(rhythm);
        for (int i = 0; i < 8; i++) {
            var voice = rhythm.moving().get(i);
            assertEquals(i * .25, ScoreNoteTiming.beatInMeasure(voice, notes, 2), 0);
            assertEquals(.25, ScoreNoteTiming.resolvedWrittenDurationBeats(voice, notes, 2), 0);
        }
        double[] onsets = {0, .5, 1.5}, lengths = {.5, 1, .5};
        for (int i = 0; i < onsets.length; i++) {
            var melody = rhythm.melody().get(i);
            assertEquals(onsets[i], ScoreNoteTiming.beatInMeasure(melody, notes, 2), 0);
            assertEquals(lengths[i], ScoreNoteTiming.resolvedWrittenDurationBeats(melody, notes, 2), 0);
        }
    }

    @Test
    public void flaggedQuartetProofRetainsTheFallbackWhenAPlaneLosesItsFlag() {
        var input = new ScorePageInterpretation(ROW, notes(2));
        byte[] ink = engraving();
        float[] spans = {4, 4, 4};
        var repaired = WrittenTwoBeatSpans.apply(input, new ScoreMeterChange(0, 4, 4),
                ink, ink.clone(), W, H, spans);
        assertArrayEquals(new float[]{2, 4, 4}, spans, 0);
        assertEquals(1, repaired.notes().stream().filter(n -> n.staffIndex() == 0 && n.stemDirection() == 1)
                .findFirst().orElseThrow().beamCount());
        byte[] missingFlag = ink.clone();
        draw(missingFlag, UP_TIP[0], UP_TIP[0] + 23, UP_X[0] + 12, UP_X[0] + 24, 239);
        for (var planes : List.of(List.of(ink, missingFlag), List.of(missingFlag, ink))) {
            float[] control = {4, 4, 4};
            assertEquals(input.notes(), WrittenTwoBeatSpans.apply(input, new ScoreMeterChange(0, 4, 4),
                    planes.get(0), planes.get(1), W, H, control).notes());
            assertArrayEquals(new float[]{4, 4, 4}, control, 0);
        }
    }
}
