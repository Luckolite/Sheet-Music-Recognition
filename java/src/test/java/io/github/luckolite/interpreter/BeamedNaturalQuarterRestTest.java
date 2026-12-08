// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class BeamedNaturalQuarterRestTest {
    private static final int WIDTH = 240, HEIGHT = 500;
    private static final MeasureRegion BAR = new MeasureRegion(.05f, .95f, .10f, .774f);
    private static final ScoreRestEvent ALIAS = new ScoreRestEvent(
            0, position(103), 168f / HEIGHT, 53f / HEIGHT, 0, 2, 1);
    private static final ScoreRestEvent BASS = new ScoreRestEvent(
            0, position(158), 301f / HEIGHT, 50f / HEIGHT, 1, 2, 1);

    @Test
    public void aNaturalInsideAnUpbeamOwnsTheQuarterRestMask() {
        var page = page();
        assertEquals(List.of(BASS), remove(page, page.ink(), page.ink().clone()));
    }

    @Test
    public void missingSpineOrBeamInEitherOpticalPlaneKeepsTheRest() {
        var page = page();
        var withoutSpine = page.ink().clone();
        for (int y = 181; y <= 193; y++)
            Arrays.fill(withoutSpine, y * WIDTH + 108, y * WIDTH + 112, (byte) 255);
        var withoutBeam = page.ink().clone();
        for (int y = 112; y <= 138; y++)
            Arrays.fill(withoutBeam, y * WIDTH + 84, y * WIDTH + 93, (byte) 255);
        for (var cut : List.of(withoutSpine, withoutBeam)) {
            assertEquals(List.of(ALIAS, BASS), remove(page, cut, page.ink()));
            assertEquals(List.of(ALIAS, BASS), remove(page, page.ink(), cut));
        }
    }

    private static List<ScoreRestEvent> remove(Page page, byte[] prepared, byte[] original) {
        return BeamedNaturalRestOwnership.remove(List.of(ALIAS, BASS),
                List.of(note(70, 188, ScoreNoteEvent.ACCIDENTAL_FROM_KEY),
                        note(125, 169, ScoreNoteEvent.ACCIDENTAL_NATURAL)),
                List.of(BAR), page.labels(), prepared, original, WIDTH, HEIGHT);
    }

    private static ScoreNoteEvent note(int x, int y, int accidental) {
        return new ScoreNoteEvent(0, position(x), x == 70 ? 1 : 3, 0, 2,
                y / (float) HEIGHT, false, 0, 1, accidental);
    }

    private static float position(int x) {
        return (x / (float) WIDTH - BAR.left()) / (BAR.right() - BAR.left());
    }

    private record Page(byte[] labels, byte[] ink) {}

    private static Page page() {
        var labels = new byte[WIDTH * HEIGHT];
        var ink = new byte[labels.length];
        Arrays.fill(ink, (byte) 255);
        for (int y : new int[]{121, 140, 159, 178, 197})
            Arrays.fill(ink, y * WIDTH + 13, y * WIDTH + 226, (byte) 20);
        for (int x = 77; x <= 135; x++) {
            int y = Math.round(132 - (x - 77) * .25f);
            for (int d = -2; d <= 3; d++) ink[(y + d) * WIDTH + x] = 20;
        }
        for (int y = 132; y < 190; y++)
            Arrays.fill(ink, y * WIDTH + 78, y * WIDTH + 81, (byte) 20);
        for (int y = 118; y < 170; y++)
            Arrays.fill(ink, y * WIDTH + 133, y * WIDTH + 136, (byte) 20);
        for (int y = 141; y <= 183; y++) glyph(ink, labels, 97, 99, y);
        for (int y = 150; y <= 196; y++) glyph(ink, labels, 108, 110, y);
        for (int x = 98; x <= 109; x++) {
            int slant = (x - 98) / 3;
            for (int thick = 0; thick < 4; thick++) {
                glyph(ink, labels, x, x, 161 - slant + thick);
                glyph(ink, labels, x, x, 180 - slant + thick);
            }
        }
        return new Page(labels, ink);
    }

    private static void glyph(byte[] ink, byte[] labels, int low, int high, int y) {
        Arrays.fill(ink, y * WIDTH + low, y * WIDTH + high + 1, (byte) 16);
        Arrays.fill(labels, y * WIDTH + low, y * WIDTH + high + 1, OmrMeasurePostProcessor.CLEF_OR_KEY);
    }
}
