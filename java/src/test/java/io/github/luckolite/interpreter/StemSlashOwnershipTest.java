package io.github.luckolite.interpreter;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StemSlashOwnershipTest {
    private static final int WIDTH = 140;
    private static final int HEIGHT = 126;
    private static final float GAP = 17.25f;

    @Test
    public void takesTheThickSlantedWingsOffTheNoteRosterOnlyWithBothInkPlanes() throws Exception {
        byte[] prepared = page(246, true, true, false);
        byte[] original = page(164, true, true, false);
        assertTrue(owns(prepared, original));

        byte[] removedWings = page(164, false, true, false);
        assertFalse(owns(prepared, removedWings));
        assertFalse(owns(page(246, false, true, false), original));
        assertFalse(owns(prepared, page(164, true, false, false)));
    }

    @Test
    public void leavesTheSideAttachedChordHeadAlone() throws Exception {
        byte[] prepared = page(246, false, true, true);
        byte[] original = page(164, false, true, true);
        assertFalse(owns(prepared, original));
    }

    private static boolean owns(byte[] prepared, byte[] original) throws Exception {
        var component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        var constructor = component.getDeclaredConstructor(int.class, int.class, int.class,
                int.class, int.class, float.class, float.class);
        constructor.setAccessible(true);
        Object possibleSlash = constructor.newInstance(202, 67, 88, 45, 60, 77.45f, 52.64f);
        Object halfNote = constructor.newInstance(317, 56, 78, 90, 107, 67.15f, 98.55f);
        var proof = OmrScoreInterpreter.class.getDeclaredMethod("broadStemSlash",
                byte[].class, byte[].class, int.class, int.class, component, component, float.class);
        proof.setAccessible(true);
        return (boolean) proof.invoke(null, prepared, original, WIDTH, HEIGHT,
                possibleSlash, halfNote, GAP);
    }

    private static byte[] page(int paper, boolean slash, boolean cap, boolean chord) {
        byte[] ink = new byte[WIDTH * HEIGHT];
        Arrays.fill(ink, (byte) paper);
        for (int line : new int[] {14, 31, 48, 65, 82}) {
            Arrays.fill(ink, line * WIDTH, (line + 2) * WIDTH, (byte) 25);
        }
        for (int y = 90; y <= 107; y++) {
            for (int x = 56; x <= 78; x++) {
                double across = (x - 67) / 11f;
                double down = (y - 98.5 + (x - 67) * .22) / 8f;
                double ellipse = across * across + down * down;
                if (ellipse <= 1 && ellipse >= .39) ink[y * WIDTH + x] = 25;
            }
        }
        Arrays.fill(ink, 98 * WIDTH + 50, 98 * WIDTH + 85, (byte) 25);
        for (int y = cap ? 40 : 47; y <= 98; y++) {
            Arrays.fill(ink, y * WIDTH + 76, y * WIDTH + 79, (byte) 25);
        }
        if (slash) {
            for (int x = 67; x <= 88; x++) {
                int bottom = 60 - Math.round((x - 67) * .35f);
                for (int y = bottom - 9; y <= bottom; y++) ink[y * WIDTH + x] = 25;
            }
        }
        if (chord) {
            for (int y = 46; y <= 59; y++) {
                for (int x = 57; x <= 77; x++) {
                    double across = (x - 67) / 10f;
                    double down = (y - 52 + (x - 67) * .2) / 7f;
                    if (across * across + down * down <= 1) ink[y * WIDTH + x] = 25;
                }
            }
        }
        return ink;
    }
}
