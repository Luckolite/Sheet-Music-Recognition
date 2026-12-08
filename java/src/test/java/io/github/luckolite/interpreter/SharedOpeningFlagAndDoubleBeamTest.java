// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SharedOpeningFlagAndDoubleBeamTest {
    private static final int WIDTH = 280, HEIGHT = 255, GAP = 17;
    private static final int CX = 95, CY = 137, PEER_X = 126, PEER_Y = 147;
    private static final int FLAG_TIP = 72, BEAM_TIP = 199;

    private static void draw(byte[] raster, int x1, int x2, int y1, int y2, int tone) {
        for (int y = y1; y <= y2; y++)
            Arrays.fill(raster, y * WIDTH + x1, y * WIDTH + x2 + 1, (byte) tone);
    }

    private static void head(byte[] raster, int x, int y) {
        for (int dy = -6; dy <= 6; dy++) {
            int radius = (int) Math.floor(9 * Math.sqrt(1 - dy * dy / 49.0));
            draw(raster, x - radius, x + radius, y + dy, y + dy, 24);
        }
    }

    private static byte[] engraving() {
        var raster = new byte[WIDTH * HEIGHT];
        Arrays.fill(raster, (byte) 239);
        head(raster, CX, CY);
        head(raster, PEER_X, PEER_Y);
        draw(raster, CX - 8, CX - 6, CY, BEAM_TIP, 26);
        draw(raster, PEER_X - 8, PEER_X - 6, PEER_Y, BEAM_TIP, 26);
        draw(raster, CX - 8, PEER_X - 6, BEAM_TIP - 7, BEAM_TIP, 25);
        draw(raster, CX - 8, PEER_X - 6, BEAM_TIP - 21, BEAM_TIP - 14, 25);
        int shaft = CX + 7;
        draw(raster, shaft, shaft + 2, FLAG_TIP, CY, 27);
        for (int dy = 0; dy < 21; dy++) {
            int offset = dy < 10 ? dy : 16 - dy / 2;
            draw(raster, shaft + offset, shaft + offset + 3, FLAG_TIP + dy, FLAG_TIP + dy, 25);
        }
        return raster;
    }

    private static ScoreNoteEvent note(float position, int y, int step, int beams) {
        return new ScoreNoteEvent(0, position, step, 0, 2, y / (float) HEIGHT,
                false, 0, beams, ScoreNoteEvent.ACCIDENTAL_FROM_KEY);
    }

    private static boolean admits(byte[] prepared, byte[] raw) throws ReflectiveOperationException {
        var omr = OmrScoreInterpreter.class.getName();
        var component = Class.forName(omr + "$Component");
        var componentFactory = component.getDeclaredConstructor(
                int.class, int.class, int.class, int.class, int.class, float.class, float.class);
        componentFactory.setAccessible(true);
        var detected = Class.forName(omr + "$DetectedNote");
        var detectedFactory = detected.getDeclaredConstructor(ScoreNoteEvent.class, component, float.class);
        detectedFactory.setAccessible(true);
        var openingNote = note(.1f, CY, 0, 1);
        var openingHead = componentFactory.newInstance(198, CX - 9, CX + 9, CY - 6, CY + 6, (float) CX, (float) CY);
        var peerHead = componentFactory.newInstance(198, PEER_X - 9, PEER_X + 9,
                PEER_Y - 6, PEER_Y + 6, (float) PEER_X, (float) PEER_Y);
        var owner = detectedFactory.newInstance(openingNote, openingHead, (float) GAP);
        var peer = detectedFactory.newInstance(note(.25f, PEER_Y, -1, 2), peerHead, (float) GAP);
        var proof = OmrScoreInterpreter.class.getDeclaredMethod("sharedOpeningFlagAndDoubleBeam",
                ScoreNoteEvent.class, detected, List.class, byte[].class, byte[].class, int.class, int.class);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, openingNote, owner, List.of(owner, peer), prepared, raw, WIDTH, HEIGHT);
    }

    @Test
    public void oneFilledOvalOwnsBothTheEighthFlagAndTheSixteenthRails() throws Exception {
        var original = engraving();
        assertTrue(admits(original, original.clone()));
    }

    @Test
    public void requiresBothFlagsAndTheTwoConnectingRailBands() throws Exception {
        var original = engraving();
        var noFlag = original.clone();
        draw(noFlag, CX + 10, CX + 26, FLAG_TIP, FLAG_TIP + 25, 239);
        var noSecondRail = original.clone();
        draw(noSecondRail, CX - 5, PEER_X - 9, BEAM_TIP - 21, BEAM_TIP - 14, 239);
        for (var cut : List.of(noFlag, noSecondRail)) {
            assertFalse(admits(original, cut));
            assertFalse(admits(cut, original));
        }
    }

    @Test
    public void sharedHeadKeepsIndependentEighthAndSixteenthDurations() {
        var flagged = note(.1f, CY, 0, 0).withBeamDotsAndStem(0, 0, 1, .5f);
        var beamed = note(.1f, CY, 0, 2).withBeamDotsAndStem(2, 0, -1, 0);
        var later = note(.25f, PEER_Y, -1, 2).withBeamDotsAndStem(2, 0, -1, 0);
        var notes = List.of(flagged, beamed, later);
        assertEquals(.5, ScoreNoteTiming.resolvedWrittenDurationBeats(flagged, notes, 4), 0);
        assertEquals(.25, ScoreNoteTiming.resolvedWrittenDurationBeats(beamed, notes, 4), 0);
        assertTrue(ScoreNoteTiming.hasIndependentDuration(flagged, notes));
        assertFalse(ScoreNoteTiming.hasIndependentDuration(flagged, List.of(flagged, later)));
    }
}
