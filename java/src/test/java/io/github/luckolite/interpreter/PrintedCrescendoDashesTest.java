// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class PrintedCrescendoDashesTest {
    private static final int WIDTH = 600, HEIGHT = 250;
    private final List<PlayingTechniqueDetector.Staff> staffs = List.of(
            new PlayingTechniqueDetector.Staff(24, 64, 10, 0, 1),
            new PlayingTechniqueDetector.Staff(131, 171, 10, 0, 1));
    private final List<MeasureRegion> bars = List.of(
            new MeasureRegion(.1f, .92f, .08f, .28f),
            new MeasureRegion(.1f, .92f, .50f, .71f));

    @Test
    public void joinsSlopingDashesWithOneStartAcrossTheSystemBreak() throws Exception {
        byte[] original = raster();
        var words = new ArrayList<PlayingTechniqueDetector.Word>();
        PrintedCrescendoDashes.supplementLinked(
                words, original.clone(), original, WIDTH, HEIGHT, staffs, bars,
                (crop, scale) -> word(crop, scale, "(cresc.)-"));
        assertEquals(1, words.size());
        assertEquals("cresc.", words.get(0).text());
        assertTrue(words.get(0).left() > .5f);
        assertTrue(words.get(0).top() < .5f);
        var level = new PlayingTechniqueDetector.Word("f", .5f, .78f, .52f, .81f);
        var dynamics = ScoreDynamicsDetector.detect(List.of(words.get(0), level),
                staffs, bars, List.of(), null, WIDTH, HEIGHT);
        var ramp = dynamics.stream().filter(change -> change.direction() == 1).toList();
        assertEquals(1, ramp.size());
        assertEquals(0, ramp.get(0).measureIndex());
        assertEquals(1, ramp.get(0).endMeasureIndex());
    }

    @Test
    public void onePlaneMissingOrUnparenthesizedReminderCannotJoin() throws Exception {
        byte[] intact = raster();
        byte[] erased = raster();
        Arrays.fill(erased, WIDTH * 175, erased.length, (byte) 255);
        for (byte[][] pair : List.of(new byte[][] {intact, erased}, new byte[][] {erased, intact})) {
            var found = new ArrayList<PlayingTechniqueDetector.Word>();
            PrintedCrescendoDashes.supplementLinked(
                    found, pair[0], pair[1], WIDTH, HEIGHT, staffs, bars,
                    (crop, scale) -> { throw new AssertionError("OCR without raster agreement"); });
            assertTrue(found.isEmpty());
        }
        var found = new ArrayList<PlayingTechniqueDetector.Word>();
        PrintedCrescendoDashes.supplementLinked(
                found, intact.clone(), intact, WIDTH, HEIGHT, staffs, bars,
                (crop, scale) -> word(crop, scale, "cresc.-"));
        assertTrue(found.isEmpty());
    }

    private static byte[] raster() {
        byte[] result = new byte[WIDTH * HEIGHT];
        Arrays.fill(result, (byte) 255);
        for (int i = 0; i < 6; i++) {
            int x = 421 + 24 * i;
            int y = 86 + i;
            Arrays.fill(result, y * WIDTH + x, y * WIDTH + x + 6, (byte) 0);
        }
        for (int i = 0; i < 7; i++) {
            int x = 125 + 23 * i;
            int y = 191 + i;
            Arrays.fill(result, y * WIDTH + x, y * WIDTH + x + 6, (byte) 0);
        }
        return result;
    }

    private static OcrText word(PaperDynamicWord.Crop crop, int scale, String continuation) {
        String text = crop.top() < 140 ? "cresc.-" : continuation;
        var box = new OcrText.Box(15 * scale, 4 * scale, 57 * scale, 24 * scale);
        var line = new OcrText.Line(text, box, List.of());
        return new OcrText(text, List.of(new OcrText.Block(text, box, List.of(line))));
    }
}
