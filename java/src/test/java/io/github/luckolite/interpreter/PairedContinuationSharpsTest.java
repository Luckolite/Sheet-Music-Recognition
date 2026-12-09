// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.lang.reflect.Constructor;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

/** Original geometric ink for a grand-staff continuation with no time signature. */
public class PairedContinuationSharpsTest {
    private static final int WIDTH = 420, HEIGHT = 420, GAP = 16;
    private static final int TREBLE_TOP = 68, BASS_TOP = 208;
    private static final int[] CENTERS = {94, 112, 130, 148};
    private static final int[] TREBLE_UNDER_TOP = {0, 3, -1, 2};
    private static final int[] BASS_UNDER_TOP = {2, 5, 1, 4};

    @Test
    public void bothStavesCanProveFourSharpsWithoutAPrintedMeter() throws Exception {
        assertEquals(4, read(true, true));
    }

    @Test
    public void fourthSharpMustBePresentOnEachStaffAndGrayPlane() throws Exception {
        assertEquals(0, read(false, false));
        assertEquals(0, read(true, false));
    }

    @Test
    public void croppedContinuationCanReplaceAPartialVoteOnlyWithAPairedCompleteKey() throws Exception {
        assertEquals(4, read(true, true, true, Map.of(2, 1)));
        assertEquals(0, read(true, false, true, Map.of(2, 1)));
        assertEquals(0, read(true, true, true, Map.of(-2, 1)));
        assertEquals(0, read(true, true, true, Map.of(2, 3)));
    }

    private static int read(boolean correctedFourth, boolean originalFourth) throws Exception {
        return read(correctedFourth, originalFourth, false, Map.of(2, 1));
    }

    private static int read(boolean correctedFourth, boolean originalFourth, boolean cropped,
            Map<Integer, Integer> votes) throws Exception {
        String owner = OmrScoreInterpreter.class.getName();
        Class<?> staff = Class.forName(owner + "$Staff");
        Class<?> component = Class.forName(owner + "$Component");
        Class<?> candidate = Class.forName(owner + "$AccidentalCandidate");
        var frame = constructor(staff, float.class, float.class, float.class);
        Object upper = frame.newInstance((float) TREBLE_TOP, (float) (TREBLE_TOP + 4 * GAP), (float) GAP);
        Object lower = frame.newInstance((float) BASS_TOP, (float) (BASS_TOP + 4 * GAP), (float) GAP);
        Object next = frame.newInstance(325f, 389f, (float) GAP);
        var index = staff.getDeclaredField("index");
        var count = staff.getDeclaredField("count");
        index.setAccessible(true);
        count.setAccessible(true);
        index.setInt(lower, 1);
        count.setInt(upper, 2);
        count.setInt(lower, 2);

        var body = constructor(component, int.class, int.class, int.class, int.class, int.class,
                float.class, float.class);
        var glyph = constructor(candidate, component, byte.class);
        var treble = body.newInstance(850, 45, 80, 42, 153, 62f, 99f);
        var bass = body.newInstance(510, 46, 76, 208, 256, 63f, 230f);
        List<?> clefs = List.of(glyph.newInstance(treble, OmrMeasurePostProcessor.CLEF_OR_KEY),
                glyph.newInstance(bass, OmrMeasurePostProcessor.CLEF_OR_KEY));
        var measure = new MeasureRegion(169f / WIDTH, .94f, .08f, .77f);
        var proof = OmrScoreInterpreter.class.getDeclaredMethod("recoverOpeningSharpFifths",
                byte[].class, byte[].class, int.class, int.class, MeasureRegion.class,
                List.class, List.class, Map.class);
        proof.setAccessible(true);
        return (int) proof.invoke(null, draw(correctedFourth), draw(originalFourth), WIDTH, HEIGHT,
                measure, cropped ? List.of(upper, lower) : List.of(upper, lower, next), clefs, votes);
    }

    private static Constructor<?> constructor(Class<?> owner, Class<?>... arguments) throws Exception {
        var constructor = owner.getDeclaredConstructor(arguments);
        constructor.setAccessible(true);
        return constructor;
    }

    private static byte[] draw(boolean lowerFourth) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 246);
        for (int top : new int[]{TREBLE_TOP, BASS_TOP}) {
            for (int y = top; y <= top + 4 * GAP; y += GAP)
                for (int x = 31; x < WIDTH - 26; x++) ink(gray, x, y);
        }
        for (int y = 42; y <= 153; y++)
            for (int x = 60; x <= 64; x++) ink(gray, x, y);
        for (int y = BASS_TOP; y <= BASS_TOP + 49; y++) {
            int curve = 75 - (y - BASS_TOP) / 4;
            for (int x = curve - 6; x <= curve; x++) ink(gray, x, y);
        }
        for (int dot : new int[]{BASS_TOP + GAP / 2, BASS_TOP + 3 * GAP / 2})
            for (int y = dot - 2; y <= dot + 2; y++)
                for (int x = 79; x <= 82; x++) ink(gray, x, y);
        for (int i = 0; i < CENTERS.length; i++) {
            sharp(gray, CENTERS[i], TREBLE_TOP + TREBLE_UNDER_TOP[i] * GAP / 2);
            if (i < 3 || lowerFourth) sharp(gray, CENTERS[i], BASS_TOP + BASS_UNDER_TOP[i] * GAP / 2);
        }
        return gray;
    }

    private static void sharp(byte[] gray, int cx, int cy) {
        for (int x : new int[]{cx - 5, cx + 4})
            for (int y = cy - 16; y <= cy + 15; y++) {
                ink(gray, x, y);
                ink(gray, x + 1, y);
            }
        for (int x = cx - 6; x <= cx + 6; x++) {
            for (int y : new int[]{cy - 5, cy + 5}) {
                ink(gray, x, y);
                ink(gray, x, y + 1);
                ink(gray, x, y + 2);
            }
        }
    }

    private static void ink(byte[] gray, int x, int y) {
        gray[y * WIDTH + x] = 24;
    }
}
