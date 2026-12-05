package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public final class ClippedOpeningLedgerBeamTest {
    private static final int WIDTH = 500;
    private static final int HEIGHT = 290;
    private static final int HEAD_X = 190;
    private static final int HEAD_Y = 83;
    private static final int PEER_LEFT = 272;
    private static final int GAP = 18;

    @Test
    public void recoversOnlyAnOpeningHeadWithTwoLedgersAndAFullBeam() {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 235);
        byte[] labels = new byte[gray.length];
        draw(gray, labels, 181, 76, 200, 91, OmrMeasurePostProcessor.NOTEHEAD);
        draw(gray, labels, 272, 138, 291, 155, OmrMeasurePostProcessor.NOTEHEAD);
        draw(gray, labels, 177, 92, 204, 93, OmrMeasurePostProcessor.STAFF);
        draw(gray, labels, 177, 110, 204, 111, OmrMeasurePostProcessor.STAFF);
        draw(gray, labels, 180, 84, 183, 205, OmrMeasurePostProcessor.STEM_OR_REST);
        draw(gray, labels, 270, 146, 273, 205, OmrMeasurePostProcessor.STEM_OR_REST);
        draw(gray, labels, 180, 198, 302, 205, OmrMeasurePostProcessor.SYMBOL);

        assertTrue(proved(labels, gray));

        byte[] brokenBeam = gray.clone();
        erase(brokenBeam, 224, 198, 228, 205);
        assertFalse(proved(labels, brokenBeam));

        byte[] noLedgerWings = gray.clone();
        erase(noLedgerWings, 185, 110, 204, 111);
        assertFalse(proved(labels, noLedgerWings));

        byte[] noPeerShaft = gray.clone();
        erase(noPeerShaft, 269, 162, 274, 194);
        assertFalse(proved(labels, noPeerShaft));
    }

    private static boolean proved(byte[] labels, byte[] gray) {
        return OmrMeasurePostProcessor.openingLedgerBeam(
                labels, gray, WIDTH, HEIGHT, HEAD_X, HEAD_Y, PEER_LEFT, new float[] {200, GAP});
    }

    private static void draw(byte[] gray, byte[] labels, int left, int top, int right, int bottom, byte tag) {
        for (int y = top; y <= bottom; y++) {
            Arrays.fill(gray, y * WIDTH + left, y * WIDTH + right + 1, (byte) 36);
            Arrays.fill(labels, y * WIDTH + left, y * WIDTH + right + 1, tag);
        }
    }

    private static void erase(byte[] gray, int left, int top, int right, int bottom) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(gray, y * WIDTH + left, y * WIDTH + right + 1, (byte) 235);
    }
}
