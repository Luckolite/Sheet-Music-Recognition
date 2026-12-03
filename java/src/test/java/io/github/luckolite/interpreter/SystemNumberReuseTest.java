// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.*;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/** Original synthetic staff, raw OCR input and explicit caller-owned provider controls. */
public final class SystemNumberReuseTest {
    private final int width = 680, height = 520;
    private final byte[] labels = new byte[width * height], gray = new byte[width * height];
    private final List<MeasureRegion> measures = List.of(
            new MeasureRegion(.3f, .54f, .25f, .42f), new MeasureRegion(.55f, .88f, .25f, .42f));

    public SystemNumberReuseTest() {
        Arrays.fill(gray, (byte) 185);
        for (int line = 0; line < 5; line++) {
            for (int x = 45; x < width - 35; x++) {
                int y = Math.round(160 + line * 10 + .061f * (x - width * .5f));
                labels[y * width + x] = 4;
                gray[y * width + x] = 40;
            }
        }
    }

    private static class Stateful implements PortableOcr.Inference {
        int calls, failAt = -1;
        @Override public float[][] detect(float[] pixels, int w, int h) throws IOException {
            if (++calls == failAt) throw new IOException("read " + calls);
            return new float[1][1];
        }
        @Override public float[][] recognize(float[] pixels, int w, int h) {
            throw new AssertionError("Blank detector output has no text regions");
        }
        @Override public List<String> dictionary() { return List.of(""); }
    }

    private static final class Stable extends Stateful implements PortableOcr.RepeatableNumberInference {
        boolean eligible = true;
        @Override public boolean canReuseSystemNumberText() { return eligible; }
    }

    @Test public void callerOwnedProviderStillSeesSecondPassAndPropagatesFailure() throws Exception {
        var stateful = new Stateful();
        var ocr = new MusicalOcr(stateful, new MeterFontMatcher(new File("java/assets/Bravura.otf")));
        var page = ocr.systemNumberReads(labels, gray, width, height);
        page.supplement(measures, List.of());
        assertTrue(stateful.calls >= 3);
        stateful.failAt = stateful.calls + 1;
        IOException expected = assertThrows(IOException.class, () -> page.firstMeasureNumber(measures));
        assertEquals("read " + stateful.failAt, expected.getMessage());
    }

    @Test public void eligiblePageReusesExactCropAndScaleOrderUntilAdmissionEnds() throws Exception {
        var stable = new Stable();
        var expected = new ArrayList<PrintedSystemNumberOcr.Raster>();
        for (var crop : PrintedSystemNumberOcr.candidates(labels, gray, width, height, measures)) {
            for (int scale : new int[] {3, 5, 7})
                expected.add(PrintedSystemNumberOcr.raster(gray, width, height, crop, scale));
        }
        assertFalse(expected.isEmpty());
        int[] calls = {0};
        var page = new PrintedSystemNumberOcr.PageReads(labels, gray, width, height, (pixels,w,h) -> {
            var want = expected.get(calls[0]++ % expected.size());
            assertEquals(want.width(), w);
            assertEquals(want.height(), h);
            assertArrayEquals(want.pixels(), pixels);
            return new OcrText("12", List.of());
        }, stable);
        assertTrue(page.supplement(measures, List.of()).isEmpty());
        assertEquals(expected.size(), calls[0]);
        int eager = PrintedSystemNumberOcr.firstMeasureNumber(labels, gray, width, height,
                measures, (pixels,w,h) -> "12");
        assertEquals(eager, page.firstMeasureNumber(measures));
        assertEquals(expected.size(), calls[0]);
        stable.eligible = false;
        assertEquals(eager, page.firstMeasureNumber(measures));
        assertEquals(expected.size() * 2, calls[0]);
    }
}
