// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.Test;

public class ShortSixteenthMeasureTest {
    @Test
    public void neighboringCompleteDoubleRailsAdvanceAtWrittenSixteenthValues() {
        var score = score(true, false);
        assertEquals(16, ShortSixteenthMeasure.onsets(score).size());
        try (var session = ScoreNoteTiming.beginTimingSession(score)) {
            for (int i = 0; i < 16; i++) {
                var note = score.notes().get(i);
                assertEquals((i % 8) * .25, ScoreNoteTiming.beatInMeasure(note, score.notes(), 4), 1.e-8);
                assertEquals(.25, ScoreNoteTiming.resolvedWrittenDurationBeats(note, score.notes(), 4), 1.e-8);
            }
        }
    }

    @Test
    public void isolatedOrIncompleteGroupsDoNotOverrideTheClock() {
        assertTrue(ShortSixteenthMeasure.onsets(score(false, false)).isEmpty());
    }

    @Test
    public void explicitFourQuarterMeterOverridesTheLocalGuess() {
        var score = score(true, false).withMeterChanges(List.of(new ScoreMeterChange(0, 4, 4)));
        assertTrue(ShortSixteenthMeasure.onsets(score).isEmpty());
    }

    @Test
    public void adjacentBarsAcrossSystemsDoNotCorroborate() {
        assertTrue(ShortSixteenthMeasure.onsets(score(true, true)).isEmpty());
    }

    @Test
    public void aLiteralRestDisqualifiesTheLane() {
        var score = score(true, false).withRests(List.of(new ScoreRestEvent(2, .2f, .2f, .02f, 0, 2, .25)));
        assertTrue(ShortSixteenthMeasure.onsets(score).isEmpty());
    }

    @Test
    public void upwardQuartetsRequireTwoRailsAndSeparateGroups() {
        var bar = new MeasureRegion(.15f, .59f, .14f, .84f, 0);
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < 8; i++) {
            int x = 116 + i * 32, step = i % 4, y = 204 - step * 8;
            notes.add(new ScoreNoteEvent(0, (x / 640f - bar.left()) / (bar.right() - bar.left()),
                    step, 0, 2, y / 368f, false, 0, 2, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0, 1, 0,
                    0, 30, false, 0, false, 0, 0, 1, 1, ScoreNoteEvent.Kind.PITCHED,
                    ScoreNoteEvent.VisualSize.FULL));
        }
        var raw = new byte[640 * 368];
        java.util.Arrays.fill(raw, (byte) 218);
        for (int i = 0; i < 8; i++)
            draw(raw, 123 + i * 32, 141, 125 + i * 32, 204 - (i % 4) * 8);
        for (int x : new int[] {123, 251}) {
            draw(raw, x, 138, x + 98, 144);
            draw(raw, x, 150, x + 98, 156);
        }
        assertEquals(16, ShortSixteenthMeasure.sourceUpwardQuartets(notes, bar, raw, 640, 368), 1.e-4);
        var joined = raw.clone();
        draw(joined, 220, 138, 251, 144);
        assertEquals(0, ShortSixteenthMeasure.sourceUpwardQuartets(notes, bar, joined, 640, 368), 0);
        for (int y = 150; y <= 156; y++)
            java.util.Arrays.fill(raw, 640 * y + 252, 640 * y + 346, (byte) 218);
        assertEquals(0, ShortSixteenthMeasure.sourceUpwardQuartets(notes, bar, raw, 640, 368), 0);
    }

    @Test
    public void downstemQuartetsFollowSeparateSlopedRails() {
        var bar = new MeasureRegion(.15f, .59f, .14f, .84f, 0);
        var notes = new ArrayList<ScoreNoteEvent>();
        var raw = new byte[640 * 368];
        java.util.Arrays.fill(raw, (byte) 218);
        int[] steps = {6, 7, 6, 1, 4, 6, 4, 0};
        for (int i = 0; i < 8; i++) {
            int x = 116 + i * 32, step = steps[i], y = 194 - step * 8;
            notes.add(new ScoreNoteEvent(0, (x / 640f - bar.left()) / (bar.right() - bar.left()),
                    step, 0, 2, y / 368f, false, 0, 2, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0, 1, 0,
                    0, 30, false, 0, false, 0, 0, 1, -1, ScoreNoteEvent.Kind.PITCHED,
                    ScoreNoteEvent.VisualSize.FULL));
            draw(raw, x - 8, y, x - 6, 218 + (i % 4) * 12);
        }
        for (int startX : new int[] {108, 236}) {
            for (int x = 0; x <= 98; x++) {
                int y = 209 + Math.round(x * .375f);
                draw(raw, startX + x, y - 3, startX + x, y + 3);
                draw(raw, startX + x, y + 10, startX + x, y + 16);
            }
        }
        assertEquals(16, ShortSixteenthMeasure.sourceDownwardQuartets(notes, bar, raw, 640, 368), 1.e-4);
        for (int y = 222; y <= 262; y++)
            java.util.Arrays.fill(raw, y * 640 + 274, y * 640 + 288, (byte) 218);
        assertEquals(0, ShortSixteenthMeasure.sourceDownwardQuartets(notes, bar, raw, 640, 368), 0);
    }

    @Test
    public void alignedUpperUpstemsAndLowerDownstemsCanBothProveTheShortSpan() {
        var bar = new MeasureRegion(.18f, .62f, .068f, .805f, 0);
        var notes = new ArrayList<ScoreNoteEvent>();
        var raw = new byte[640 * 500];
        java.util.Arrays.fill(raw, (byte) 218);
        draw(raw, 114, 34, 116, 403);
        draw(raw, 396, 34, 398, 403);
        for (int staff = 0; staff < 2; staff++) {
            int direction = staff == 0 ? 1 : -1;
            for (int i = 0; i < 8; i++) {
                int x = 136 + i * 32, step = i % 4, y = (staff == 0 ? 181 : 318) - step * 8;
                notes.add(new ScoreNoteEvent(0, (x / 640f - bar.left()) / (bar.right() - bar.left()),
                        step, staff, 2, y / 500f, false, 0, 2, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0, 1,
                        0, 0, staff == 0 ? 30 : 18, false, 0, false, 0, 0, 1,
                        i == 6 ? 0 : direction, ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL));
                int shaft = x + direction * 8;
                draw(raw, shaft - 1, Math.min(y, staff == 0 ? 109 : 367),
                        shaft + 1, Math.max(y, staff == 0 ? 109 : 367));
            }
            for (int i : new int[] {0, 4}) {
                int x = 136 + i * 32 + direction * 8, upper = staff == 0 ? 106 : 350;
                draw(raw, x - 1, upper, x + 97, upper + 6);
                draw(raw, x - 1, upper + 13, x + 97, upper + 19);
            }
        }
        assertEquals(16, ShortSixteenthMeasure.sourceUpwardQuartets(notes.subList(0, 8), bar, raw, 640, 500), 1.e-4);
        assertEquals(16, ShortSixteenthMeasure.sourceDownwardQuartets(notes.subList(8, 16), bar, raw, 640, 500), 1.e-4);
        assertTrue(WrittenTwoBeatSpans.pairedSixteenthQuartets(
                List.of(bar), notes, 0, 0, 1, raw, raw, 640, 500));
        notes.set(6, notes.get(6).withBeamAndStem(2, -1));
        assertFalse(WrittenTwoBeatSpans.pairedSixteenthQuartets(
                List.of(bar), notes, 0, 0, 1, raw, raw, 640, 500));
    }

    @Test
    public void widenedSharpSpacingRequiresOriginalSpinesAndBothConnectors() {
        var prepared = new byte[640 * 180];
        java.util.Arrays.fill(prepared, (byte) 246);
        draw(prepared, 167, 69, 169, 113);
        draw(prepared, 175, 65, 177, 109);
        draw(prepared, 166, 80, 178, 82);
        draw(prepared, 166, 97, 178, 99);
        var shaded = new byte[prepared.length];
        for (int i = 0; i < prepared.length; i++)
            shaded[i] = (prepared[i] & 255) < 140 ? (byte) 114 : (byte) 178;
        assertTrue(AccidentalSlurSpines.confirmsPrintedSharp(prepared, shaded, 640, 180, 150, 197, 90, 16.5f));
        for (int y = 95; y < 102; y++)
            java.util.Arrays.fill(shaded, y * 640 + 166, y * 640 + 179, (byte) 178);
        assertFalse(AccidentalSlurSpines.confirmsPrintedSharp(prepared, shaded, 640, 180, 150, 197, 90, 16.5f));
    }

    @Test
    public void repeatedSteepBassQuartetsRecoverMissingSecondaryRailsAndKeepWrittenClock() {
        var boxes = List.of(new MeasureRegion(.04f, .109375f, .12f, .88f, 0),
                new MeasureRegion(.1171875f, .521875f, .12f, .88f, 0),
                new MeasureRegion(.55f, .9546875f, .12f, .88f, 0));
        var notes = new ArrayList<ScoreNoteEvent>();
        var origins = new ArrayList<Optional<ScoreBeamSource.Anchor>>();
        var source = new byte[640 * 400];
        java.util.Arrays.fill(source, (byte) 212);
        for (int cut : new int[] {73, 343, 611}) draw(source, cut - 1, 48, cut + 1, 352);
        int[] steps = {6, 7, 6, 1, 4, 6, 4, 0};
        for (int bar = 1; bar <= 2; bar++) {
            var box = boxes.get(bar);
            int first = Math.round(box.left() * 640) + 22;
            for (int i = 0; i < 8; i++) {
                int x = first + i * 32, y = 194 - steps[i] * 8;
                origins.add(Optional.of(new ScoreBeamSource.Anchor(0, notes.size())));
                notes.add(new ScoreNoteEvent(bar, (x / 640f - box.left()) / (box.right() - box.left()),
                        steps[i], 1, 2, y / 400f, false, 0, i == 5 ? 1 : 2, ScoreNoteEvent.ACCIDENTAL_FROM_KEY,
                        0, 1, 0, 0, 18, false, 0, false, 0, 0, 1,
                        i == 5 ? 0 : -1, ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL));
                draw(source, x - 8, y, x - 6, 218 + i % 4 * 12);
            }
            for (int half = 0; half < 2; half++) {
                int start = first - 8 + half * 4 * 32;
                for (int x = 0; x <= 98; x++) {
                    int y = 209 + Math.round(x * .375f);
                    draw(source, start + x, y - 3, start + x, y + 3);
                    draw(source, start + x, y + 10, start + x, y + 16);
                }
            }
        }
        var before = new ScorePageInterpretation(boxes, notes)
                .withBeamSource(new ScoreBeamSource(List.of(), List.of(), origins));
        assertEquals(16, ShortSixteenthMeasure.sourceDownwardQuartets(notes.subList(0,8), boxes.get(1), source, 640, 400), 1.e-4);
        assertEquals(16, ShortSixteenthMeasure.sourceDownwardQuartets(notes.subList(8,16), boxes.get(2), source, 640, 400), 1.e-4);
        assertTrue(WrittenTwoBeatSpans.contrastedDivider(boxes.get(1), .11328125f, source, 640, 400, 16));
        assertTrue(WrittenTwoBeatSpans.contrastedDivider(boxes.get(1), .5359375f, source, 640, 400, 16));
        assertTrue(WrittenTwoBeatSpans.contrastedDivider(boxes.get(2), .9546875f, source, 640, 400, 16));
        var after = ShortSixteenthMeasure.restoreBeamGroups(before, source, 640, 400);
        assertEquals(16, ShortSixteenthMeasure.onsets(after).size());
        try (var timing = ScoreNoteTiming.beginTimingSession(after)) {
            for (int i = 0; i < 16; i++) {
                var n = after.notes().get(i);
                assertEquals(notes.get(i).staffStep(), n.staffStep());
                assertEquals(2, n.beamCount());
                assertEquals((i % 8) * .25, ScoreNoteTiming.beatInMeasure(n, after.notes(), 4), 1.e-8);
                assertEquals(.25, ScoreNoteTiming.resolvedWrittenDurationBeats(n, after.notes(), 4), 1.e-8);
            }
        }
        for (int y = 212; y <= 260; y++)
            java.util.Arrays.fill(source, y * 640 + 409, y * 640 + 425, (byte) 212);
        var blocked = ShortSixteenthMeasure.restoreBeamGroups(before, source, 640, 400);
        assertEquals(before.notes(), blocked.notes());
        assertEquals(before.beamSource(), blocked.beamSource());
    }

    @Test
    public void adjacentUpstemQuartetsRestoreOnlyTheCompleteBassClocks() {
        var boxes = List.of(new MeasureRegion(.02f, .09f, .01f, .08f),
                new MeasureRegion(.1171875f, .521875f, .12f, .88f),
                new MeasureRegion(.55f, .9546875f, .12f, .88f));
        var notes = new ArrayList<ScoreNoteEvent>();
        var source = new byte[640 * 400];
        java.util.Arrays.fill(source, (byte) 212);
        for (int cut : new int[] {343, 611}) draw(source, cut - 1, 48, cut + 1, 352);
        for (int bar = 1; bar <= 2; bar++) {
            var box = boxes.get(bar);
            int first = Math.round(box.left() * 640) + 22;
            for (int i = 0; i < 8; i++) {
                int x = first + i * 32, step = i % 4, y = 294 - step * 8;
                notes.add(new ScoreNoteEvent(bar, (x / 640f - box.left()) / (box.right() - box.left()),
                        step, 1, 2, y / 400f, false, 0, i == 4 ? 3 : 2, ScoreNoteEvent.ACCIDENTAL_FROM_KEY,
                        0, 1, 0, 0, 18, false, 0, false, 0, 0, 1,
                        i % 2 == 0 ? 0 : 1, ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL));
                draw(source, x + 7, 229, x + 9, y);
            }
            for (int i : new int[] {0, 4}) {
                int x = first + i * 32 + 7;
                draw(source, x, 225, x + 98, 231);
                draw(source, x, 238, x + 98, 244);
            }
        }
        var upper = new ScoreNoteEvent(1, .45f, 3, 0, 2, .32f, false, 0, 0,
                ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 1);
        notes.add(upper);
        var before = new ScorePageInterpretation(boxes, notes)
                .withBeamSource(ScoreBeamSource.capture(0, notes.size(), List.of(), List.of()));
        var after = ShortSixteenthMeasure.restoreUpwardBassQuartets(before, source.clone(), source, 640, 400);
        var onsets = ShortSixteenthMeasure.onsets(after);
        assertEquals(16, onsets.size());
        assertEquals(upper, after.notes().get(16));
        assertFalse(onsets.containsKey(upper));
        for (int i = 0; i < 16; i++) {
            var note = after.notes().get(i);
            assertEquals((i % 8) * .25, onsets.get(note), 1.e-8);
            assertEquals(notes.get(i).staffStep(), note.staffStep());
            assertEquals(2, note.beamCount());
        }
        var noDivider = source.clone();
        for (int y = 48; y <= 352; y++)
            java.util.Arrays.fill(noDivider, y * 640 + 340, y * 640 + 347, (byte) 212);
        assertTrue(before == ShortSixteenthMeasure.restoreUpwardBassQuartets(
                before, source, noDivider, 640, 400));
        var broken = source.clone();
        for (int y = 236; y <= 246; y++)
            java.util.Arrays.fill(broken, y * 640 + 132, y * 640 + 190, (byte) 212);
        assertTrue(before == ShortSixteenthMeasure.restoreUpwardBassQuartets(
                before, broken, source, 640, 400));
        var thirdRail = source.clone();
        draw(thirdRail, 233, 251, 330, 257);
        assertTrue(before == ShortSixteenthMeasure.restoreUpwardBassQuartets(
                before, thirdRail, thirdRail, 640, 400));
        var contradiction = before.withMeterChanges(List.of(new ScoreMeterChange(0, 4, 4)));
        assertTrue(contradiction == ShortSixteenthMeasure.restoreUpwardBassQuartets(
                contradiction, source, source, 640, 400));
    }

    @Test
    public void lowDoubleRailsStaySeparateAcrossTheBottomStaffRule() {
        var page = lowQuartets();
        var raw = lowRailInk(true, false);
        var restored = ShortSixteenthMeasure.restoreBeamGroups(page, raw, 640, 368);
        assertEquals(16, ShortSixteenthMeasure.onsets(restored).size());
        assertEquals(page.notes(), restored.notes());
        assertTrue(ShortSixteenthMeasure.onsets(
                ShortSixteenthMeasure.restoreBeamGroups(page.withRests(List.of()), raw, 640, 368)).isEmpty());
        assertTrue(ShortSixteenthMeasure.onsets(ShortSixteenthMeasure.restoreBeamGroups(
                page, lowRailInk(false, false), 640, 368)).isEmpty());
        assertTrue(ShortSixteenthMeasure.onsets(ShortSixteenthMeasure.restoreBeamGroups(
                page, lowRailInk(true, true), 640, 368)).isEmpty());
    }

    @Test
    public void crossingThreePhysicalBassHeadsKeepsOneEightAttackVoice() {
        var page = crossedQuartets();
        var fixed = ShortSixteenthMeasure.restoreBeamGroups(page, crossedInk(true), 640, 368);
        assertEquals(2, fixed.beamSource().groups().size());
        var timing = ShortSixteenthMeasure.onsets(fixed);
        assertEquals(8, timing.size());
        for (int i = 0; i < 8; i++) {
            var note = fixed.notes().get(i);
            assertEquals(i * .25, timing.get(note), 1.e-8);
            assertEquals(page.notes().get(i).staffIndex(), note.staffIndex());
            assertEquals(page.notes().get(i).diatonicPitchIdentity(), note.diatonicPitchIdentity());
            assertEquals(i < 4, note.crossStaffBeam());
            assertEquals(0, note.followingRestBeats(), 0);
        }
        assertEquals(page.rests(), fixed.rests());
        assertTrue(ShortSixteenthMeasure.onsets(ShortSixteenthMeasure.restoreBeamGroups(
                page, crossedInk(false), 640, 368)).isEmpty());
        assertTrue(ShortSixteenthMeasure.onsets(fixed.withMeterChanges(
                List.of(new ScoreMeterChange(0, 4, 4)))).isEmpty());
    }

    @Test
    public void fullDupleQuartetAndSinglePairUseTheirLiteralClock() {
        int[] x = {110, 145, 180, 215, 250, 300};
        int[] y = {123, 112, 102, 118, 131, 134};
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < x.length; i++)
            notes.add(new ScoreNoteEvent(1, (x[i] - 72) / 248f, i % 4, 0, 2, y[i] / 480f,
                    false, 0, i == 2 ? 0 : 1, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, i == 2 ? 1 : 0,
                    1, 0, 0, 30, false, 0, false, 0, 0, 1, -1,
                    ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL));
        var grace = new ScoreNoteEvent(1, (276 - 72) / 248f, 3, 0, 2, 194 / 480f,
                false, 0, 1, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0, 1, 0, NoteOrnament.GRACE,
                30, false, 0, false, 0, 0, 1, 1,
                ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL);
        notes.add(5, grace);
        var page = new ScorePageInterpretation(List.of(new MeasureRegion(0, .1f, .1f, .9f),
                new MeasureRegion(72 / 640f, .5f, 30 / 480f, 440 / 480f)), notes)
                .withMeterChanges(List.of(new ScoreMeterChange(0, 2, 4)));
        byte[] raw = new byte[640 * 480];
        java.util.Arrays.fill(raw, (byte) 255);
        for (int i = 0; i < x.length; i++) {
            draw(raw, x[i] - 9, y[i] - 5, x[i] + 7, y[i] + 5);
            draw(raw, x[i] - 11, y[i], x[i] - 9, i < 4 ? 196 : 201);
        }
        draw(raw, 99, 166, 206, 177);
        draw(raw, 99, 185, 206, 196);
        draw(raw, 239, 186, 290, 201);
        var fixed = ShortSixteenthMeasure.restoreMixedDupleRails(page, raw, raw, 640, 480, 0);
        var onsets = ShortSixteenthMeasure.mixedDupleOnsets(fixed);
        assertEquals(6, fixed.notes().size());
        assertEquals(6, onsets.size());
        try (var session = ScoreNoteTiming.beginTimingSession(fixed)) {
            for (int i = 0; i < x.length; i++) {
                var event = fixed.notes().get(i);
                assertEquals(i < 4 ? i * .25 : 1 + (i - 4) * .5,
                        ScoreNoteTiming.beatInMeasure(event, fixed.notes(), 2), 1.e-8);
                assertEquals(i < 4 ? .25 : .5,
                        ScoreNoteTiming.resolvedWrittenDurationBeats(event, fixed.notes(), 2), 1.e-8);
            }
        }
        // A real upstem leaving the beam body vetoes deletion, even at the same predicted center.
        byte[] actualGrace = raw.clone();
        draw(actualGrace, 279, 169, 280, 195);
        var retained = ShortSixteenthMeasure.restoreMixedDupleRails(page, actualGrace, actualGrace, 640, 480, 0);
        assertEquals(7, retained.notes().size());
        assertTrue(retained.notes().contains(grace));
        assertEquals(6, ShortSixteenthMeasure.mixedDupleOnsets(retained).size());
        byte[] connected = raw.clone();
        draw(connected, 205, 186, 241, 195);
        assertTrue(ShortSixteenthMeasure.mixedDupleOnsets(
                ShortSixteenthMeasure.restoreMixedDupleRails(page, raw, connected, 640, 480, 0)).isEmpty());
        assertTrue(ShortSixteenthMeasure.mixedDupleOnsets(
                fixed.withMeterChanges(List.of(new ScoreMeterChange(0, 3, 4)))).isEmpty());
    }

    private static int[] crossedSteps() {
        return new int[]{8, 7, 8, 0, -1, -4, -3, 3};
    }

    private static int crossedY(int i) {
        return (i < 3 ? 280 : 110) - crossedSteps()[i] * 8;
    }

    private static ScorePageInterpretation crossedQuartets() {
        var notes = new ArrayList<ScoreNoteEvent>();
        var origins = new ArrayList<Optional<ScoreBeamSource.Anchor>>();
        for (int i = 0; i < 8; i++) {
            boolean lower = i < 3;
            origins.add(Optional.of(new ScoreBeamSource.Anchor(0, i)));
            notes.add(new ScoreNoteEvent(1, (18 + i * 31) / 248f, crossedSteps()[i], lower ? 1 : 0,
                    2, crossedY(i) / 368f, false, 0, 2, ScoreNoteEvent.ACCIDENTAL_FROM_KEY,
                    0, 1, i == 2 ? 4 : 0, 0, lower ? 18 : 30, false, 0, false, 0, 0, 1,
                    lower ? 1 : -1, ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL));
        }
        return new ScorePageInterpretation(List.of(new MeasureRegion(0, .10f, .2f, .8f),
                new MeasureRegion(90 / 640f, 338 / 640f, .2f, .8f)), notes)
                .withRests(List.of(new ScoreRestEvent(1, .48f, .65f, .012f, 1, 2, 4)))
                .withBeamSource(new ScoreBeamSource(List.of(), List.of(), origins));
    }

    private static byte[] crossedInk(boolean connected) {
        byte[] raw = new byte[640 * 368];
        java.util.Arrays.fill(raw, (byte) 255);
        for (int i = 0; i < 8; i++) {
            int x = 108 + i * 31, y = crossedY(i);
            draw(raw, x - 8, y - 4, x + 7, y + 4);
            if (!connected && i == 2) continue;
            int axis = x + (i < 3 ? 8 : -8);
            int top = i < 3 ? 163 - (axis - 116) / 5 + 13 : y;
            int bottom = i < 3 ? y : i == 3 ? 147 : 175;
            draw(raw, axis, top, axis + 2, bottom);
        }
        for (int x = 116; x <= 195; x++) {
            int y = 163 - (x - 116) / 5;
            draw(raw, x, y - 3, x, y + 3);
            draw(raw, x, y + 10, x, y + 16);
        }
        draw(raw, 224, 172, 319, 178);
        draw(raw, 224, 185, 319, 191);
        return raw;
    }

    private static ScorePageInterpretation lowQuartets() {
        var boxes = new ArrayList<MeasureRegion>();
        boxes.add(new MeasureRegion(0, .10f, .35f, .80f));
        var notes = new ArrayList<ScoreNoteEvent>();
        var rests = new ArrayList<ScoreRestEvent>();
        var origins = new ArrayList<Optional<ScoreBeamSource.Anchor>>();
        for (int m = 1; m <= 2; m++) {
            int left = m * 280 - 190;
            boxes.add(new MeasureRegion(left / 640f, (left + 248) / 640f, .35f, .80f));
            rests.add(new ScoreRestEvent(m, .5f, .7f, .02f, 1, 2, 4));
            for (int i = 0; i < 8; i++) {
                int step = steps(i);
                origins.add(Optional.of(new ScoreBeamSource.Anchor(0, notes.size())));
                notes.add(new ScoreNoteEvent(m, (18 + i * 31) / 248f, step, 0, 2,
                        (220 - 8 * step) / 368f, false, 0, 2, ScoreNoteEvent.ACCIDENTAL_FROM_KEY,
                        0, 1, 0, 0, 30, false, 0, false, 0, 0, 1, -1,
                        ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL));
            }
        }
        return new ScorePageInterpretation(boxes, notes).withRests(rests)
                .withBeamSource(new ScoreBeamSource(List.of(), List.of(), origins));
    }

    private static byte[] lowRailInk(boolean fourShafts, boolean joined) {
        byte[] raw = new byte[640 * 368];
        java.util.Arrays.fill(raw, (byte) 255);
        for (int y = 156; y <= 220; y += 16) draw(raw, 80, y - 1, 630, y + 2);
        for (int m = 1; m <= 2; m++) {
            int start = m * 280 - 172;
            for (int i = 0; i < 8; i++) {
                int x = start + i * 31, y = 220 - 8 * steps(i);
                draw(raw, x - 8, y - 4, x + 7, y + 4);
                if (fourShafts || i != 7) draw(raw, x - 8, y, x - 6, 222);
            }
            for (int first = 0; first < 8; first += 4) {
                int x = start + first * 31 - 8;
                draw(raw, x, 204, x + 94, 209);
                draw(raw, x, 217, x + 94, 222);
            }
            if (joined) draw(raw, start + 86, 204, start + 116, 209);
        }
        return raw;
    }

    private static int steps(int index) {
        return new int[]{8, 7, 8, 10, 8, 7, 8, 9}[index];
    }

    private static void draw(byte[] gray, int x0, int y0, int x1, int y1) {
        for (int y = y0; y <= y1; y++)
            java.util.Arrays.fill(gray, y * 640 + x0, y * 640 + x1 + 1, (byte) 0);
    }

    private static ScorePageInterpretation score(boolean complete, boolean newSystem) {
        var notes = new ArrayList<ScoreNoteEvent>();
        var origins = new ArrayList<Optional<ScoreBeamSource.Anchor>>();
        var groups = new ArrayList<ScoreBeamSource.Group>();
        for (int m = 1; m <= 2; m++) {
            var columns = new ArrayList<ScoreBeamSource.Column>();
            for (int i = 0; i < 8; i++) {
                var anchor = new ScoreBeamSource.Anchor(0, notes.size());
                origins.add(Optional.of(anchor));
                columns.add(new ScoreBeamSource.Column(List.of(anchor)));
                notes.add(new ScoreNoteEvent(m, .13f + i * .115f, i % 5, 0, 2, .20f - i % 5 * .007f,
                        false, 0, 2, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0, 1, 0, 0, 30, false, 0,
                        false, 0, 0, 1, -1, ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL));
            }
            groups.add(new ScoreBeamSource.Group("first:" + m, columns.subList(0, 4), List.of(3, 3, 3), List.of()));
            groups.add(new ScoreBeamSource.Group("last:" + m, columns.subList(4, 8),
                    complete || m == 1 ? List.of(3, 3, 3) : List.of(3, 1, 3), List.of()));
        }
        var boxes = List.of(new MeasureRegion(.05f, .30f, .08f, .33f),
                new MeasureRegion(.32f, .58f, .08f, .33f),
                new MeasureRegion(.60f, .86f, newSystem ? .38f : .08f, newSystem ? .63f : .33f));
        return new ScorePageInterpretation(boxes, notes)
                .withBeamSource(new ScoreBeamSource(groups, List.of(), origins));
    }
}
