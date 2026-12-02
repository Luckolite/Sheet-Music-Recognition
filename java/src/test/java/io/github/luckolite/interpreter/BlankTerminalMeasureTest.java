package io.github.luckolite.interpreter;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class BlankTerminalMeasureTest {
    private static final int WIDTH = 600;
    private static final int HEIGHT = 240;
    private static final int TOP = 100;
    private static final int CLOSING_RULE = 450;
    private static final int MISREAD_EXTENT = 540;

    @Test public void blankTailAfterPrintedClosingRuleAddsNoMeasure() {
        var page = page();
        var regions = OmrMeasurePostProcessor.process(page.labels(), page.gray(), WIDTH, HEIGHT);
        assertEquals(3, regions.size());
        assertTrue(regions.get(2).right() < CLOSING_RULE / (float) WIDTH);
    }

    @Test public void terminalRestInkRetainsThePlayableInterval() {
        var page = page();
        for (int x = 472; x < 520; x++) {
            int radius = x <= 474 || x >= 517 ? 8 : 2;
            for (int y = TOP + 16 - radius; y <= TOP + 16 + radius; y++)
                page.gray()[y * WIDTH + x] = 0;
        }
        var regions = OmrMeasurePostProcessor.process(page.labels(), page.gray(), WIDTH, HEIGHT);
        assertEquals(4, regions.size());
        assertTrue(regions.get(3).right() > .85f);
    }

    private static StaffImage page() {
        byte[] gray = new byte[WIDTH * HEIGHT];
        byte[] labels = new byte[gray.length];
        Arrays.fill(gray, (byte) 255);
        for (int line = 0; line < 5; line++) {
            int row = (TOP + line * 8) * WIDTH;
            Arrays.fill(gray, row + 60, row + CLOSING_RULE + 1, (byte) 0);
            Arrays.fill(labels, row + 60, row + CLOSING_RULE + 1, OmrMeasurePostProcessor.STAFF);
            Arrays.fill(gray, row + MISREAD_EXTENT - 2, row + MISREAD_EXTENT + 1, (byte) 0);
            Arrays.fill(labels, row + MISREAD_EXTENT - 2, row + MISREAD_EXTENT + 1,
                    OmrMeasurePostProcessor.STAFF);
        }
        // Disconnected edge marks extend the inferred staff bounds beyond the real rule.
        for (int y = TOP + 3; y <= TOP + 29; y++) {
            gray[y * WIDTH + MISREAD_EXTENT] = 0;
            labels[y * WIDTH + MISREAD_EXTENT] = OmrMeasurePostProcessor.STEM_OR_REST;
        }
        for (int x : new int[] {60, 180, 300, CLOSING_RULE}) {
            for (int y = TOP - 3; y <= TOP + 35; y++) {
                gray[y * WIDTH + x] = 0;
                labels[y * WIDTH + x] = OmrMeasurePostProcessor.STEM_OR_REST;
            }
        }
        Arrays.fill(labels, (TOP + 16) * WIDTH + 247, (TOP + 16) * WIDTH + 255,
                OmrMeasurePostProcessor.NOTEHEAD);
        return new StaffImage(labels, gray);
    }

    private record StaffImage(byte[] labels, byte[] gray) {}
}
