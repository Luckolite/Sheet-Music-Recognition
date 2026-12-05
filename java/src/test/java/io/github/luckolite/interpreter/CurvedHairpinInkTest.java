// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class CurvedHairpinInkTest {
    private static final int WIDTH = 640, HEIGHT = 230;
    private static final List<PlayingTechniqueDetector.Staff> STAFFS =
            List.of(new PlayingTechniqueDetector.Staff(14, 78, 16, 0, 1));
    private static final List<MeasureRegion> CLOSING =
            List.of(new MeasureRegion(.10f, .90f, .01f, .40f));

    @Test public void curvedArmsBelongToTheLastBarWhenBothPlanesAgree() {
        byte[] prepared = draw(false, false), original = draw(true, false);
        var changes = detect(prepared, original, CLOSING);
        assertEquals(1, changes.size());
        assertEquals(1, changes.get(0).direction());
        assertEquals(0, changes.get(0).measureIndex());
        assertEquals(0, changes.get(0).endMeasureIndex());
    }

    @Test public void oneArmAndNonterminalWedgesDoNotQualify() {
        byte[] prepared = draw(false, false), original = draw(true, false);
        assertEquals(List.of(), detect(prepared, draw(true, true), CLOSING));
        assertEquals(List.of(), detect(draw(false, true), original, CLOSING));
        assertEquals(List.of(), detect(prepared, original,
                List.of(new MeasureRegion(.10f, .97f, .01f, .40f))));
    }

    @Test public void narrowLiteralCrescendoStopsAtItsPairedDivider() {
        var staff = new PlayingTechniqueDetector.Staff(60, 124, 16, 0, 1);
        var bar = new MeasureRegion(40f / WIDTH, 482f / WIDTH, .15f, .70f);
        var next = new MeasureRegion(499f / WIDTH, .94f, .15f, .70f);
        var notes = Arrays.stream(new int[] {296, 372, 443}).mapToObj(x ->
                new ScoreNoteEvent(0, (x - 40f) / (482 - 40), 3, 0, 1,
                        100f / HEIGHT, false, 0, 0, 2, 2)).toList();
        byte[] prepared = literalCrescendo(false, true), original = literalCrescendo(true, true);
        var full = literalCrescendoEnd(staff, bar, next, notes, prepared, original);
        assertEquals(1f, full, .00001);
        var bars = List.of(bar, next);
        assertTrue(pairedLiteralDivider(prepared, original, staff, bars, notes));
        assertFalse(pairedLiteralDivider(prepared, literalCrescendo(true, false), staff, bars, notes));
        assertFalse(pairedLiteralDivider(literalCrescendo(false, false), original, staff, bars, notes));
    }

    private static boolean pairedLiteralDivider(byte[] prepared, byte[] original,
            PlayingTechniqueDetector.Staff staff, List<MeasureRegion> bars, List<ScoreNoteEvent> notes) {
        int[] upper = new int[175], lower = new int[175];
        for (int i = 0; i < upper.length; i++) {
            float t = i / 174f;
            upper[i] = Math.round(166 - 11 * t) - 1;
            lower[i] = Math.round(166 + 11 * t) + 1;
        }
        return CurvedHairpinInk.openCrescendoEndsAtDivider(prepared, original, WIDTH, HEIGHT, staff,
                bars, notes, 0, 296, 470, 154, 178, upper, lower);
    }

    private static float literalCrescendoEnd(PlayingTechniqueDetector.Staff staff, MeasureRegion bar,
            MeasureRegion next, List<ScoreNoteEvent> notes, byte[] prepared, byte[] original) {
        return ScoreDynamicsDetector.detectWithEvidence(List.of(), List.of(staff), List.of(bar, next), notes,
                prepared, WIDTH, HEIGHT, original).changes().stream()
                .filter(change -> change.direction() == 1 && change.measureIndex() == 0)
                .findFirst().orElseThrow().endPosition();
    }

    private static byte[] literalCrescendo(boolean original, boolean divider) {
        byte[] raster = new byte[WIDTH * HEIGHT];
        Arrays.fill(raster, (byte) (original ? 197 : 255));
        for (int y = 60; y <= 124; y += 16)
            for (int row = y; row <= y + 1; row++)
                Arrays.fill(raster, row * WIDTH + 30, row * WIDTH + 600, (byte) 20);
        if (divider)
            for (int y = 60; y <= 125; y++)
                Arrays.fill(raster, y * WIDTH + 490, y * WIDTH + 493, (byte) 20);
        for (int x = 296; x <= 470; x++) {
            float t = (x - 296) / 174f;
            stroke(raster, x, Math.round(166 - 11 * t), original);
            stroke(raster, x, Math.round(166 + 11 * t), original);
        }
        return raster;
    }

    private static List<ScoreDynamicChange> detect(byte[] prepared, byte[] original,
            List<MeasureRegion> bars) {
        return ScoreDynamicsDetector.detectWithEvidence(
                List.of(), STAFFS, bars, List.of(), prepared, WIDTH, HEIGHT, original).changes();
    }

    private static byte[] draw(boolean original, boolean singleArm) {
        byte[] raster = new byte[WIDTH * HEIGHT];
        Arrays.fill(raster, (byte) (original ? 215 : 249));
        for (int x = 80; x <= 575; x++) {
            float t = (x - 80) / 495f;
            float center = 92 + 10 * t + 31 * t * t;
            int top = Math.round(center - 14 * t);
            int bottom = Math.round(center + 14 * t);
            stroke(raster, x, top, original);
            if (!singleArm) stroke(raster, x, bottom, original);
        }
        return raster;
    }

    private static void stroke(byte[] raster, int x, int y, boolean original) {
        for (int dy = -1; dy <= 1; dy++) raster[(y + dy) * WIDTH + x] = (byte) (original ? 54 : 39);
    }
}
