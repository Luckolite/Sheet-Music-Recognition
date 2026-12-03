// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class LaterCutTimeSharpOwnershipTest {
    @Test
    public void aRealLaterCutSurvivesAKeyLabel() {
        var page = new HeaderSymbolNormalizationTest.Page(true, true);
        var crop = CommonTimeMeter.candidates(page.labels, page.gray, page.w, page.h, 80, 16, 0)
                .get(0).crop();
        labelDarkPixelsAsKey(page, crop);
        assertTrue(CommonTimeMeter.keyOwnsCut(page.labels, page.gray, page.w, page.h, crop));
        assertFalse(CommonTimeMeter.hasCenteredSharp(page.gray, page.w, page.h, crop));

        var regions = List.of(new MeasureRegion(.1f, .96f, .02f, .12f),
                new MeasureRegion(.1f, .96f, .15f, .85f));
        assertEquals(List.of(new ScoreMeterChange(1, 2, 2)),
                MeterChangeDetector.commonTimeReadings(page.labels, page.gray, page.w, page.h,
                        regions, List.of()));
    }

    @Test
    public void aKeyLabelNeedsThePhysicalTwoShaftsAndCrossbars() {
        var page = new HeaderSymbolNormalizationTest.Page(true, true);
        page.eraseSign();
        for (int x : new int[]{120, 129}) {
            for (int y = 97; y <= 128; y++) {
                dark(page, x, y);
                dark(page, x + 1, y);
            }
        }
        for (int y : new int[]{108, 118}) {
            for (int x = 119; x <= 132; x++) {
                dark(page, x, y);
                dark(page, x, y + 1);
                dark(page, x, y + 2);
            }
        }
        var crop = new MeterChangeDetector.Crop(112, 77, 138, 150, 80, 16);
        assertTrue(CommonTimeMeter.keyOwnsCut(page.labels, page.gray, page.w, page.h, crop));
        assertTrue(CommonTimeMeter.hasCenteredSharp(page.gray, page.w, page.h, crop));
    }

    private static void dark(HeaderSymbolNormalizationTest.Page page, int x, int y) {
        int pixel = y * page.w + x;
        page.gray[pixel] = 0;
        page.labels[pixel] = OmrMeasurePostProcessor.CLEF_OR_KEY;
    }

    private static void labelDarkPixelsAsKey(HeaderSymbolNormalizationTest.Page page,
            MeterChangeDetector.Crop crop) {
        for (int y = crop.top(); y < crop.bottom(); y++)
            for (int x = crop.left(); x < crop.right(); x++)
                if ((page.gray[y * page.w + x] & 255) < 155)
                    page.labels[y * page.w + x] = OmrMeasurePostProcessor.CLEF_OR_KEY;
    }
}
