// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public final class JoinedLowerChordLedgerTest {
    private static final int W = 320, H = 320;

    @Test
    public void twoShortRulesAndAContrastWitnessedDownstrokeProveTheLowerSpace() {
        var raw = ink(228, 199);
        var gray = ink(252, 161);
        assertTrue(proves(gray, raw));
    }

    @Test
    public void onePlaneMissingAShortRuleOrShaftCannotProveOwnership() {
        var ink = ink(248, 165);
        var absent = ink.clone();
        box(absent, 143, 191, 176, 197, 248);
        assertFalse(proves(ink, absent));
        assertFalse(proves(absent, ink));

        absent = ink.clone();
        box(absent, 147, 178, 154, 189, 248);
        assertFalse(proves(ink, absent));
    }

    @Test
    public void aLongLineOrAHeadOnItsOwnLedgerCannotSupplyTheSpace() {
        var ink = ink(248, 165);
        var longRule = ink.clone();
        box(longRule, 120, 193, 202, 195, 145);
        assertFalse(proves(ink, longRule));
        var centered = ink.clone();
        box(centered, 145, 204, 176, 206, 120);
        assertFalse(proves(ink, centered));
    }

    @Test
    public void aThreeRailShaftCannotRecoverAQuarterChordMember() {
        var ink = ink(248, 165);
        var beamed = ink.clone();
        box(beamed, 149, 218, 182, 220, 100);
        box(beamed, 149, 224, 182, 226, 100);
        box(beamed, 149, 230, 182, 232, 100);
        assertFalse(proves(ink, beamed));
        assertFalse(proves(beamed, ink));
    }

    @Test
    public void theCommonUpperShaftQualifiesOnlyWithBothRegionsAndNoOpposingStem() {
        var raw = paleUpperChord(231, 203);
        var gray = paleUpperChord(251, 175);
        var heads = java.util.List.of(new ShadedLedgerRule.ChordHead(58, 150, 170),
                new ShadedLedgerRule.ChordHead(100, 150, 170),
                new ShadedLedgerRule.ChordHead(140, 150, 170));
        assertTrue(ShadedLedgerRule.joinedUpperDownstem(gray, raw, W, H, heads, 22));

        var gap = raw.clone();
        box(gap, 148, 112, 153, 128, 231);
        assertFalse(ShadedLedgerRule.joinedUpperDownstem(gray, gap, W, H, heads, 22));

        var opposed = gray.clone();
        box(opposed, 169, 107, 171, 140, 70);
        assertFalse(ShadedLedgerRule.joinedUpperDownstem(opposed, raw, W, H, heads, 22));
        assertFalse(ShadedLedgerRule.joinedUpperDownstem(raw, opposed, W, H, heads, 22));
    }

    private static byte[] paleUpperChord(int paper, int stroke) {
        var ink = new byte[W * H];
        Arrays.fill(ink, (byte) paper);
        box(ink, 150, 58, 152, 160, stroke);
        for (int y : new int[] {58, 100, 140}) box(ink, 150, y - 4, 170, y + 4, 86);
        return ink;
    }

    private static boolean proves(byte[] prepared, byte[] raw) {
        return ShadedLedgerRule.joinedLowerSpace(prepared, raw, W, H,
                160, 205, 149, 128, 149, 150, 22);
    }

    private static byte[] ink(int paper, int pale) {
        var ink = new byte[W * H];
        Arrays.fill(ink, (byte) paper);
        box(ink, 99, 149, 221, 151, 140);
        box(ink, 149, 126, 151, 229, pale);
        box(ink, 145, 171, 175, 173, 106);
        box(ink, 145, 193, 175, 195, 106);
        for (int dy = -7; dy <= 7; dy++) {
            int reach = (int) Math.floor(10 * Math.sqrt(1 - dy * dy / 49.0));
            box(ink, 160 - reach, 205 + dy, 160 + reach, 205 + dy, 60);
        }
        return ink;
    }

    private static void box(byte[] ink, int left, int top, int right, int bottom, int shade) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(ink, y * W + left, y * W + right + 1, (byte) shade);
    }
}
