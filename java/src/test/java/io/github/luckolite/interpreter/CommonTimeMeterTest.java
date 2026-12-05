// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

/** Original geometry only; no score scans, glyph fonts or model assets. */
public class CommonTimeMeterTest {
    private HeaderSymbolNormalizationTest.Page page(boolean cut) {
        return new HeaderSymbolNormalizationTest.Page(cut, true);
    }

    private int read(HeaderSymbolNormalizationTest.Page p) {
        return CommonTimeMeter.read(p.gray, p.w, p.h, 110, 142, 80, 16, 0);
    }

    @Test
    public void darkOpeningCNeedsAnOpenRightSideAcrossTheWholeSign() {
        var p = page(false);
        for (int y = 88; y <= 136; y++)
            for (int x = 110; x <= 142; x++) {
                int index = y * p.w + x;
                if (p.gray[index] == 0 && p.labels[index] != OmrMeasurePostProcessor.STAFF)
                    p.labels[index] = OmrMeasurePostProcessor.SYMBOL;
            }
        assertNotNull(CommonTimeMeter.darkOpeningSign(p.labels, p.gray, p.w, p.h, 80, 16, 94, 161, 4));
        for (int y = 101; y <= 123; y++)
            for (int x = 137; x <= 142; x++) {
                int index = y * p.w + x;
                p.gray[index] = 0;
                if (p.labels[index] != OmrMeasurePostProcessor.STAFF)
                    p.labels[index] = OmrMeasurePostProcessor.SYMBOL;
            }
        assertNull(CommonTimeMeter.darkOpeningSign(p.labels, p.gray, p.w, p.h, 80, 16, 94, 161, 4));
    }


    @Test
    public void darkCoreRecoversBlurredOpeningCut() {
        var p = blurredOpeningCut();
        assertTrue(CommonTimeMeter.candidates(p.labels, p.gray, p.w, p.h, 80, 16, 0).isEmpty());
        assertEquals(List.of(new ScoreMeterChange(0, 2, 2)),
                MeterChangeDetector.commonTimeReadings(
                        p.labels, p.gray, p.w, p.h, opening(p), List.of()));
    }

    @Test
    public void openingCutNeedsItsStrokeAndIndependentSymbolOwnership() {
        var p = blurredOpeningCut();
        for (int y = 84; y <= 140; y++)
            for (int x = 125; x <= 127; x++)
                if (p.labels[y * p.w + x] != OmrMeasurePostProcessor.STAFF)
                    p.gray[y * p.w + x] = (byte) 255;
        assertTrue(MeterChangeDetector.commonTimeReadings(
                p.labels, p.gray, p.w, p.h, opening(p), List.of()).isEmpty());

        p = blurredOpeningCut();
        for (int i = 0; i < p.labels.length; i++)
            if (p.labels[i] == OmrMeasurePostProcessor.SYMBOL)
                p.labels[i] = OmrMeasurePostProcessor.CLEF_OR_KEY;
        assertTrue(MeterChangeDetector.commonTimeReadings(
                p.labels, p.gray, p.w, p.h, opening(p), List.of()).isEmpty());
    }

    private static List<MeasureRegion> opening(HeaderSymbolNormalizationTest.Page p) {
        return List.of(new MeasureRegion(150f / p.w, 450f / p.w, 68f / p.h, 155f / p.h));
    }

    private HeaderSymbolNormalizationTest.Page blurredOpeningCut() {
        var p = page(true);
        for (int y = 88; y <= 136; y++)
            for (int x = 110; x <= 142; x++) {
                int pos = y * p.w + x;
                if (p.labels[pos] == OmrMeasurePostProcessor.STAFF) continue;
                if (p.gray[pos] == 0) p.labels[pos] = OmrMeasurePostProcessor.SYMBOL;
                else if (x < 129 && y >= 103 && y <= 121) p.gray[pos] = (byte) 142;
            }
        return p;
    }


    @Test
    public void openCIsFourFour() {
        assertEquals(4, read(page(false)));
    }

    @Test
    public void centralCutIsTwoTwo() {
        assertEquals(2, read(page(true)));
    }

    @Test
    public void keyOwnershipRequiresTheInkOfTheCutCandidate() {
        var p = page(true);
        var crop = CommonTimeMeter.candidates(p.labels, p.gray, p.w, p.h, 80, 16, 0).get(0).crop();
        assertFalse(CommonTimeMeter.keyOwnsCut(p.labels, p.gray, p.w, p.h, crop));
        for (int y = crop.top(); y < crop.bottom(); y++)
            for (int x = crop.left(); x < crop.right(); x++)
                if ((p.gray[y * p.w + x] & 255) < 155)
                    p.labels[y * p.w + x] = OmrMeasurePostProcessor.CLEF_OR_KEY;
        assertTrue(CommonTimeMeter.keyOwnsCut(p.labels, p.gray, p.w, p.h, crop));
    }

    @Test
    public void candidateRequiresPrintedClef() {
        var p = new HeaderSymbolNormalizationTest.Page(true, false);
        assertTrue(CommonTimeMeter.candidates(p.labels, p.gray, p.w, p.h, 80, 16, 0).isEmpty());
    }

    @Test
    public void commonAndCutKeepDistinctBeatUnits() {
        for (boolean cut : new boolean[] {false, true}) {
            var p = page(cut);
            var r = CommonTimeMeter.candidates(p.labels, p.gray, p.w, p.h, 80, 16, 0);
            assertEquals(1, r.size());
            assertEquals(cut ? 2 : 4, r.get(0).numerator());
            assertEquals(cut ? 2 : 4, r.get(0).denominator());
        }
    }

    @Test
    public void boundedScanRequiresTheWholePrintedSign() {
        var p = page(false);
        var full = CommonTimeMeter.candidates(p.labels, p.gray, p.w, p.h, 80, 16, 0);
        assertEquals(full,
                CommonTimeMeter.candidates(p.labels, p.gray, p.w, p.h, 80, 16, 0, 96, 160));
        assertTrue(CommonTimeMeter.candidates(p.labels, p.gray, p.w, p.h, 80, 16, 0, 115, 160).isEmpty());
        assertTrue(CommonTimeMeter.candidates(p.labels, p.gray, p.w, p.h, 80, 16, 0, 96, 131).isEmpty());
    }

    @Test
    public void closedOvalIsNotC() {
        var p = page(false);
        for (int y = 101; y <= 123; y++) for (int x = 137; x <= 142; x++) p.gray[y * p.w + x] = 0;
        assertEquals(0, read(p));
    }

    @Test
    public void filledHeadIsNotC() {
        var p = page(false);
        p.eraseSign();
        p.note(126, 112, 16, 12, false);
        assertEquals(0, read(p));
    }

    @Test
    public void hollowHeadIsNotC() {
        var p = page(false);
        p.eraseSign();
        p.note(126, 112, 16, 9, true);
        assertEquals(0, read(p));
    }

    @Test
    public void pairedHollowHeadsAreNotC() {
        var p = page(false);
        p.eraseSign();
        p.note(126, 104, 16, 7, true);
        p.note(126, 120, 16, 7, true);
        assertEquals(0, read(p));
    }

    @Test
    public void stemOrBarAloneIsNotCutC() {
        var p = page(true);
        p.eraseSign();
        for (int y = 80; y <= 144; y++) p.gray[y * p.w + 126] = 0;
        assertEquals(0, read(p));
    }

    @Test
    public void noLeftArcIsNotC() {
        var p = page(false);
        for (int y = 100; y <= 124; y++)
            for (int x = 110; x < 120; x++) p.gray[y * p.w + x] = (byte) 255;
        p.staff();
        assertEquals(0, read(p));
    }

    @Test
    public void onlyOneTerminalIsNotC() {
        var p = page(false);
        for (int y = 115; y <= 140; y++)
            for (int x = 128; x <= 144; x++) p.gray[y * p.w + x] = (byte) 255;
        p.staff();
        assertEquals(0, read(p));
    }

    @Test
    public void sourceMasksStayUntouched() {
        var p = page(true);
        var labels = p.labels.clone();
        var gray = p.gray.clone();
        CommonTimeMeter.candidates(p.labels, p.gray, p.w, p.h, 80, 16, 0);
        assertArrayEquals(labels, p.labels);
        assertArrayEquals(gray, p.gray);
    }

    @Test
    public void zigZagQuarterRestIsNotCutC() {
        var p = page(true);
        p.eraseSign();
        for (int y = 88; y <= 126; y++) {
            int x = y < 104 ? 122 + (y - 88) / 2 : y < 112 ? 130 - (y - 104) : 122 + (y - 112) / 2;
            for (int dx = -2; dx <= 2; dx++) p.gray[y * p.w + x + dx] = 0;
        }
        for (int y = 120; y <= 135; y++)
            for (int x = 115; x <= 128; x++) {
                double outer = Math.pow((x - 122) / 7d, 2) + Math.pow((y - 127) / 8d, 2);
                double inner = Math.pow((x - 122) / 4d, 2) + Math.pow((y - 127) / 5d, 2);
                if (outer <= 1 && inner >= 1 && x < 126) p.gray[y * p.w + x] = 0;
            }
        p.staff();
        assertEquals(0, read(p));
    }
    @Test
    public void terminalCutOnlyStartsTheFollowingMeasure() {
        var printed = terminalPage(true, true);
        var score = new ScorePageInterpretation(List.of(
                new MeasureRegion(20f / printed.w, 106f / printed.w, 48f / printed.h, 176f / printed.h)),
                List.of());
        var recovered = TerminalCutTime.apply(score, printed.gray, printed.w, printed.h);
        assertEquals(List.of(new ScoreMeterChange(1, 2, 2)), recovered.meterChanges());
        assertEquals(score.measures(), recovered.measures());
        assertSame(recovered, TerminalCutTime.apply(recovered, printed.gray, printed.w, printed.h));
        for (var control : List.of(terminalPage(false, true), terminalPage(true, false)))
            assertSame(score, TerminalCutTime.apply(score, control.gray, control.w, control.h));
    }

    private HeaderSymbolNormalizationTest.Page terminalPage(boolean cut, boolean doubleBar) {
        var page = new HeaderSymbolNormalizationTest.Page(cut, false);
        for (int y = 0; y < page.h; y++)
            for (int x = 154; x < page.w; x++) page.gray[y * page.w + x] = (byte) 255;
        for (int y = 80; y <= 144; y++) {
            page.gray[y * page.w + 101] = page.gray[y * page.w + 102] = 0;
            if (doubleBar) page.gray[y * page.w + 95] = page.gray[y * page.w + 96] = 0;
        }
        return page;
    }


    @Test public void fractionalStaffRulesDoNotTurnAFlatIntoCommonTime() {
        assertEquals(0, CommonTimeMeter.read(halfPixelStaff(false), WIDTH, HEIGHT,
                90, 135, TOP, GAP, 0));
        assertEquals(4, CommonTimeMeter.read(halfPixelStaff(true), WIDTH, HEIGHT,
                90, 127, TOP, GAP, 0));
    }

    private static final int WIDTH = 300, HEIGHT = 200, TOP = 60;
    private static final float GAP = 17.5f;
    private static byte[] halfPixelStaff(boolean common) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        java.util.Arrays.fill(gray, (byte) 255);
        for (int line = 0; line < 5; line++) {
            int center = Math.round(TOP + line * GAP);
            for (int y = center - 1; y <= center + 2; y++)
                java.util.Arrays.fill(gray, y * WIDTH + 25, y * WIDTH + 275, (byte) 20);
        }
        if (common) {
            for (int y = 71; y <= 118; y++)
                for (int x = 90; x <= 128; x++) {
                    double outer = Math.pow((x - 109) / 18d, 2) + Math.pow((y - 95) / 23d, 2);
                    double inner = Math.pow((x - 109) / 13d, 2) + Math.pow((y - 95) / 17d, 2);
                    if (outer <= 1 && inner >= 1 && (x < 117 || Math.abs(y - 95) >= 12))
                        gray[y * WIDTH + x] = 15;
                }
            return gray;
        }
        for (int y = 66; y <= 106; y++)
            java.util.Arrays.fill(gray, y * WIDTH + 90, y * WIDTH + 94, (byte) 15);
        for (int y = 84; y <= 106; y++)
            for (int x = 91; x <= 107; x++) {
                double outer = Math.pow((x - 95) / 12d, 2) + Math.pow((y - 92) / 9d, 2);
                if (outer <= 1 && (x >= 101 || y <= 87 || y >= 97)) gray[y * WIDTH + x] = 15;
            }
        return gray;
    }
}
