package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public final class LedgerStaccatoCoreTest {
    private static final int WIDTH = 480, HEIGHT = 280, X = 166, Y = 82, GAP = 18;
    private final byte[] labels = new byte[WIDTH * HEIGHT];
    private final byte[] prepared = new byte[WIDTH * HEIGHT];
    private final byte[] original = new byte[WIDTH * HEIGHT];

    public LedgerStaccatoCoreTest() {
        Arrays.fill(prepared, (byte) 250);
        Arrays.fill(original, (byte) 133);
        for (int line = 0; line < 5; line++)
            for (int x = 32; x < WIDTH - 32; x++)
                ink(x, Y + (line + 4) * GAP, 4);
        for (int row = 0; row < 3; row++)
            for (int x = X - 13; x <= X + 13; x++)
                ink(x, Y + row * GAP, 4);
        for (int y = Y - 6; y <= Y + 6; y++)
            for (int x = X - 11; x <= X + 11; x++)
                if (Math.pow((x - X) / 11.0, 2) + Math.pow((y - Y) / 6.0, 2) <= 1) ink(x, y, 2);
        for (int y = Y + 5; y <= Y + 4 * GAP; y++) ink(X - 9, y, 1);
        int[] offsets = {0, -1, -2, -2, -1, 0}, spans = {2, 3, 4, 4, 3, 2};
        for (int dy = 0; dy < spans.length; dy++) {
            for (int x = offsets[dy] - 1; x <= offsets[dy] + spans[dy]; x++)
                original[(Y - 23 + dy) * WIDTH + X + x] = (byte) 44;
            for (int x = offsets[dy]; x < offsets[dy] + spans[dy]; x++) {
                int p = (Y - 23 + dy) * WIDTH + X + x;
                labels[p] = 5;
                prepared[p] = (byte) 36;
            }
        }
    }

    @Test public void readsUnderfilledCoreOnlyWithBothOriginalFeatures() {
        assertEquals(NoteArticulation.STACCATO, staccato(prepared, original));
        byte[] missingDot = original.clone(), missingRail = original.clone(), missingShaft = original.clone();
        erase(missingDot, X - 7, X + 7, Y - 25, Y - 15, (byte) 133);
        erase(missingRail, X + 7, X + 16, Y + 2*GAP - 2, Y + 2*GAP + 2, (byte) 133);
        erase(missingShaft, X - 15, X - 4, Y + 5, Y + 2*GAP - 2, (byte) 133);
        assertEquals(0, staccato(prepared, missingDot));
        assertEquals(0, staccato(prepared, missingRail));
        assertEquals(0, staccato(prepared, missingShaft));
    }

    @Test public void rejectsAnUnprovedPreparedLedgerOrDot() {
        byte[] missingRail = prepared.clone(), missingDot = prepared.clone();
        erase(missingRail, X - 17, X - 7, Y + 2 * GAP - 2, Y + 2 * GAP + 2, (byte) 250);
        erase(missingDot, X - 7, X + 7, Y - 25, Y - 15, (byte) 250);
        assertEquals(0, staccato(missingRail, original));
        assertEquals(0, staccato(missingDot, original));
    }

    private int staccato(byte[] prep, byte[] raw) {
        var head = new NoteArticulationDetector.Anchor(X, Y, GAP, 0, null,
                Y + 4 * GAP, Y + 8 * GAP, 0, 1);
        return NoteArticulationDetector.detect(labels, prep, WIDTH, HEIGHT, List.of(head), raw)[0]
                & NoteArticulation.STACCATO;
    }

    private void ink(int x, int y, int label) {
        int pixel = y * WIDTH + x;
        labels[pixel] = (byte) label;
        prepared[pixel] = (byte) 28;
        original[pixel] = (byte) 38;
    }

    private static void erase(byte[] page, int left, int right, int top, int bottom, byte tone) {
        for (int y = top; y <= bottom; y++) Arrays.fill(page, y * WIDTH + left, y * WIDTH + right + 1, tone);
    }
}
