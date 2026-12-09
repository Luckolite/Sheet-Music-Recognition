// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class CompactGraceLedgerPitchTest {
    private static final int WIDTH = 200, HEIGHT = 160, X = 100, Y = 42, GAP = 16, BOTTOM = 126;

    @Test
    public void identifiesTheShortLedgerThroughAGraceOvalOnBothPlanes() throws Exception {
        assertTrue(proves(raster(0, true, true), raster(0, true, true)));
    }

    @Test
    public void retainsTheSpaceWhenTheRuleSitsBelowTheOvalOrIsMissingFromOnePlane() throws Exception {
        assertFalse(proves(raster(6, true, true), raster(6, true, true)));
        assertFalse(proves(raster(0, true, true), raster(0, false, true)));
        assertFalse(proves(raster(0, true, false), raster(0, true, true)));
    }

    @Test
    public void tallerGraceRequiresAnAlreadyProvedSlashAndPairedLedgerInk() throws Exception {
        var ordinaryGrace = new ScoreNoteEvent(0, .3f, 11, 0, 1, .4f, false, 0, 1,
                ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0).withArticulations(NoteOrnament.GRACE);
        var slashed = ordinaryGrace.withArticulations(NoteOrnament.GRACE | NoteOrnament.GRACE_SLASH);
        byte[] prepared = raster(0, true, true), original = raster(0, true, true);
        assertEquals(slashed.withStaffStep(10), retainPitch(prepared, original, slashed));
        assertEquals(ordinaryGrace, retainPitch(prepared, original, ordinaryGrace));
        assertEquals(slashed, retainPitch(prepared, raster(0, false, true), slashed));
    }

    private static ScoreNoteEvent retainPitch(byte[] prepared, byte[] original, ScoreNoteEvent event)
            throws Exception {
        String name = OmrScoreInterpreter.class.getName();
        Class<?> component = Class.forName(name + "$Component");
        var head = component.getDeclaredConstructor(int.class, int.class, int.class,
                int.class, int.class, float.class, float.class);
        head.setAccessible(true);
        var note = Class.forName(name + "$DetectedNote").getDeclaredConstructor(
                ScoreNoteEvent.class, component, float.class);
        note.setAccessible(true);
        Object detected = note.newInstance(event,
                head.newInstance(96, X - 5, X + 5, Y - 7, Y + 7, (float) X, (float) Y), (float) GAP);
        var staff = new OmrScoreInterpreter.Staff(BOTTOM - GAP * 4, BOTTOM, GAP);
        var events = new ArrayList<>(List.of(event));
        var retain = OmrScoreInterpreter.class.getDeclaredMethod("retainCompactGraceLedgerPitches",
                byte[].class, byte[].class, int.class, int.class, List.class, List.class, List.class);
        retain.setAccessible(true);
        retain.invoke(null, prepared, original, WIDTH, HEIGHT, List.of(staff), List.of(detected), events);
        return events.get(0);
    }

    private static byte[] raster(int ledgerOffset, boolean leftWing, boolean rightWing) {
        byte[] ink = new byte[WIDTH * HEIGHT];
        Arrays.fill(ink, (byte) 245);
        for (int y = BOTTOM - 4 * GAP; y <= BOTTOM; y += GAP)
            Arrays.fill(ink, y * WIDTH + 25, y * WIDTH + 175, (byte) 28);
        for (int y = Y - 5; y <= Y + 5; y++)
            for (int x = X - 5; x <= X + 5; x++)
                if ((x - X) * (x - X) + (y - Y) * (y - Y) <= 29) ink[y * WIDTH + x] = 40;
        int rule = (Y + ledgerOffset) * WIDTH;
        if (leftWing) Arrays.fill(ink, rule + X - 10, rule + X + 1, (byte) 45);
        if (rightWing) Arrays.fill(ink, rule + X, rule + X + 10, (byte) 60);
        return ink;
    }

    private static boolean proves(byte[] prepared, byte[] source) throws Exception {
        Class<?> component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var constructor = component.getDeclaredConstructor(int.class, int.class, int.class,
                int.class, int.class, float.class, float.class);
        constructor.setAccessible(true);
        Object head = constructor.newInstance(96, X - 5, X + 5, Y - 5, Y + 5, (float) X, (float) Y);
        Method detector = OmrScoreInterpreter.class.getDeclaredMethod("pairedCompactGraceLedger",
                byte[].class, byte[].class, int.class, int.class, component, float.class, float.class);
        detector.setAccessible(true);
        return (Boolean) detector.invoke(null, prepared, source, WIDTH, HEIGHT, head, (float) BOTTOM, (float) GAP);
    }
}
