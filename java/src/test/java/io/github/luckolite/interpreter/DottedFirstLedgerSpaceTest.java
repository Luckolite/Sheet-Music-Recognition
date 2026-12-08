// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import org.junit.Test;

public final class DottedFirstLedgerSpaceTest {
    private static final int WIDTH = 380, HEIGHT = 300, GAP = 18;
    private static final int UPPER_TOP = 128, UPPER_BOTTOM = UPPER_TOP + 4 * GAP;
    private static final int LEAD_X = 158, LEAD_Y = 92, NEXT_X = 252, NEXT_Y = 103;
    private static final MeasureRegion BAR = new MeasureRegion(.07f, .94f, .20f, .96f);

    @Test
    public void pairedSourceProvesDottedHeadAboveItsOnlyLedger() throws Exception {
        assertTrue(proved(image(253, 17), image(237, 63)));
    }

    @Test
    public void theDotAndTheConnectingRailMustSurviveBothPlanes() throws Exception {
        var prepared = image(253, 17);
        var original = image(237, 63);
        for (boolean raw : new boolean[] {false, true}) {
            for (int[] bounds : new int[][] {{178, 87, 191, 101}, {197, 41, 223, 52}}) {
                var erased = (raw ? original : prepared).clone();
                rectangle(erased, bounds[0], bounds[1], bounds[2], bounds[3], raw ? 237 : 253);
                assertFalse(proved(raw ? prepared : erased, raw ? erased : original));
            }
        }
    }

    @Test
    public void aLedgerThroughTheOvalKeepsItsLinePitch() throws Exception {
        var prepared = image(253, 17);
        var original = image(237, 63);
        rectangle(original, 141, LEAD_Y - 1, 177, LEAD_Y + 2, 63);
        assertFalse(proved(prepared, original));
    }

    @Test
    public void provedLocalHeadCannotInterruptAnIndependentCrossStaffRail() {
        var notes = List.of(beamed(1, .3f, 0), beamed(0, .4f, 1), beamed(0, .5f, 0));
        var heads = List.of(new CrossStaffBeamDetector.Head(120, 260, 10),
                new CrossStaffBeamDetector.Head(140, 110, 10),
                new CrossStaffBeamDetector.Head(160, 200, 10));
        var localOwners = new BitSet();
        localOwners.set(1);
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        rectangle(gray, 126, 140, 127, 261, 0);
        rectangle(gray, 166, 140, 167, 201, 0);
        rectangle(gray, 126, 138, 167, 143, 0);

        assertEquals(notes, CrossStaffBeamDetector.mark(notes, heads, gray, WIDTH, HEIGHT));
        assertEquals(List.of(notes.get(0).withCrossStaffBeam(), notes.get(1),
                        notes.get(2).withCrossStaffBeam()),
                CrossStaffBeamDetector.mark(notes, heads, gray, WIDTH, HEIGHT, localOwners));

        rectangle(gray, 141, 136, 153, 145, 255);
        assertEquals(notes, CrossStaffBeamDetector.mark(notes, heads, gray, WIDTH, HEIGHT, localOwners));
    }

    private static ScoreNoteEvent beamed(int staff, float x, int dots) {
        return new ScoreNoteEvent(0, x, 5, staff, 2, .6f, false, dots, 1);
    }

    private static boolean proved(byte[] prepared, byte[] original) throws Exception {
        var component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var type = OmrScoreInterpreter.Staff.class;
        var constructor = component.getDeclaredConstructor(
                int.class, int.class, int.class, int.class, int.class, float.class, float.class);
        constructor.setAccessible(true);
        var lead = constructor.newInstance(290, LEAD_X - 10, LEAD_X + 10,
                LEAD_Y - 8, LEAD_Y + 8, (float) LEAD_X, (float) LEAD_Y);
        var next = constructor.newInstance(290, NEXT_X - 10, NEXT_X + 10,
                NEXT_Y - 8, NEXT_Y + 8, (float) NEXT_X, (float) NEXT_Y);
        var staff = new OmrScoreInterpreter.Staff(UPPER_TOP, UPPER_BOTTOM, GAP);
        staff.count = 2;
        var proof = OmrScoreInterpreter.class.getDeclaredMethod("pairedDottedFirstLedgerSpace",
                byte[].class, byte[].class, int.class, int.class, component,
                type, type, List.class, List.class);
        proof.setAccessible(true);
        return (Boolean) proof.invoke(null, prepared, original, WIDTH, HEIGHT, lead, staff, staff,
                List.of(lead, next), List.of(BAR));
    }

    private static byte[] image(int paper, int ink) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) paper);
        for (int y = UPPER_TOP; y <= UPPER_BOTTOM; y += GAP)
            rectangle(gray, 29, y - 1, 351, y + 2, ink);
        rectangle(gray, 141, 100, 177, 103, ink);
        rectangle(gray, 236, NEXT_Y - 1, 269, NEXT_Y + 2, ink);
        oval(gray, LEAD_X, LEAD_Y, 11, 8, ink);
        oval(gray, NEXT_X, NEXT_Y, 11, 8, ink);
        rectangle(gray, 166, 41, 169, LEAD_Y + 1, ink);
        rectangle(gray, 260, 42, 263, NEXT_Y + 1, ink);
        rectangle(gray, 166, 42, 263, 49, ink);
        rectangle(gray, 252, 55, 263, 61, ink);
        oval(gray, 184, 94, 3, 3, ink);
        return gray;
    }

    private static void oval(byte[] gray, int centerX, int centerY, int rx, int ry, int tone) {
        for (int dy = -ry; dy <= ry; dy++) {
            for (int dx = -rx; dx <= rx; dx++) {
                if (dx * dx * ry * ry + dy * dy * rx * rx <= rx * rx * ry * ry)
                    gray[(centerY + dy) * WIDTH + centerX + dx] = (byte) tone;
            }
        }
    }

    private static void rectangle(byte[] gray, int left, int top, int right, int bottom, int tone) {
        for (int y = top; y < bottom; y++)
            Arrays.fill(gray, y * WIDTH + left, y * WIDTH + right, (byte) tone);
    }
}
