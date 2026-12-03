// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.Test;

public class AlternatingRestLedTripletsTest {
    @Test
    public void writtenRestPairsRetainIndependentQuarterPulses() {
        var score = repaired(score(3, true, false));
        assertEquals(6, score.beamSource().groups().size());
        assertEquals(18, AlternatingRestLedTriplets.onsets(score).size());
        try (var session = ScoreNoteTiming.beginTimingSession(score)) {
            for (int i = 0; i < score.notes().size(); i++) {
                var note = score.notes().get(i);
                assertEquals(i % 9 / 3.0, ScoreNoteTiming.beatInMeasure(note, score.notes(), 3), 1.e-8);
                assertEquals(i % 3 == 0 ? 1 : 1.0 / 3,
                        ScoreNoteTiming.resolvedWrittenDurationBeats(note, score.notes(), 3), 1.e-8);
            }
        }
    }

    @Test
    public void explicitCommonTimeProtectsOrdinaryEighthPairs() {
        var ordinary = score(4, true, false);
        assertSame(ordinary, repaired(ordinary));
    }

    @Test
    public void unmatchedRestDisqualifiesTheWholePattern() {
        var unmatched = score(3, true, true);
        assertSame(unmatched, repaired(unmatched));
    }

    @Test
    public void unresolvedBeamCannotCorroborateItsNeighbor() {
        var incomplete = score(3, false, false);
        assertSame(incomplete, repaired(incomplete));
    }

    @Test
    public void ruledNumeralNeedsTwoMatchingDetachedMarks() {
        int width = 1000, height = 500;
        var score = score(3, true, false);
        var notes = new ArrayList<>(score.notes());
        var numeral = note(0, .495f, 0, 0, 1, 0, 8);
        notes.add(numeral);
        var owners = new ArrayList<>(java.util.stream.IntStream.range(0, notes.size() - 1).boxed().toList());
        owners.add(-1);
        var beam = score.beamSource();
        var origins = new ArrayList<>(beam.noteOrigins());
        origins.add(Optional.of(new ScoreBeamSource.Anchor(0, notes.size() - 1)));
        score = score.withNotes(notes, owners).withBeamSource(
                new ScoreBeamSource(beam.groups(), beam.detachedColumns(), origins));

        var raster = new byte[width * height];
        java.util.Arrays.fill(raster, (byte) 255);
        int x = Math.round((.05f + .43f * numeral.positionInMeasure()) * width);
        int y = Math.round(numeral.pageY() * height);
        int first = Math.round((.05f + .43f * .18f) * width);
        int last = Math.round((.05f + .43f * .80f) * width);
        int referenceY = Math.round((.65f - 2 * .02f) * height) - 105;
        drawThree(raster, width, first - 12, referenceY);
        drawThree(raster, width, x - 12, y - 6);
        for (int line : new int[] {y - 2, y + 22})
            java.util.Arrays.fill(raster, line * width + x - 55, line * width + x + 55, (byte) 0);
        assertEquals(19, AlternatingRestLedTriplets.apply(score, raster, width, height).notes().size());

        drawThree(raster, width, last - 12, referenceY);
        var updated = AlternatingRestLedTriplets.apply(score, raster, width, height);
        assertEquals(18, updated.notes().size());
        assertEquals(18, AlternatingRestLedTriplets.onsets(updated).size());
        assertEquals(6, updated.beamSource().groups().size());

        for (int row = y - 10; row <= y + 23; row++)
            java.util.Arrays.fill(raster, row * width + x - 18, row * width + x + 18, (byte) 255);
        for (int dy = -10; dy <= 10; dy++)
            for (int dx = -14; dx <= 14; dx++)
                if (dx * dx / 196. + dy * dy / 100. <= 1) raster[(y + dy) * width + x + dx] = 0;
        for (int line : new int[] {y - 2, y + 22})
            java.util.Arrays.fill(raster, line * width + x - 55, line * width + x + 55, (byte) 0);
        assertEquals(19, AlternatingRestLedTriplets.apply(score, raster, width, height).notes().size());
    }

    private static void drawThree(byte[] raster, int width, int left, int top) {
        String[] glyph = {
                "....####....", "...######...", "..###..###..", "..###...###.", ".......####.",
                "....######..", "....#####...", ".......###..", "..##....###.", ".###....###.",
                ".###...###..", ".########...", "..######....", "....##......"
        };
        for (int y = 0; y < glyph.length; y++)
            for (int x = 0; x < glyph[y].length(); x++)
                if (glyph[y].charAt(x) == '#')
                    for (int dy = 0; dy < 2; dy++)
                        for (int dx = 0; dx < 2; dx++)
                            raster[(top + 2 * y + dy) * width + left + 2 * x + dx] = 0;
    }

    private static ScorePageInterpretation repaired(ScorePageInterpretation score) {
        return AlternatingRestLedTriplets.apply(score, new byte[160 * 120], 160, 120);
    }

    private static ScorePageInterpretation score(int meter, boolean allGroups, boolean shiftedRest) {
        var notes = new ArrayList<ScoreNoteEvent>();
        var rests = new ArrayList<ScoreRestEvent>();
        var origins = new ArrayList<Optional<ScoreBeamSource.Anchor>>();
        var groups = new ArrayList<ScoreBeamSource.Group>();
        for (int bar = 0; bar < 2; bar++) {
            for (int pulse = 0; pulse < 3; pulse++) {
                float x = .08f + pulse * .31f;
                int staff = pulse == 1 ? 0 : 1, stem = pulse == 1 ? -1 : 1;
                var q = new ScoreBeamSource.Anchor(0, notes.size());
                var a = new ScoreBeamSource.Anchor(0, notes.size() + 1);
                var b = new ScoreBeamSource.Anchor(0, notes.size() + 2);
                origins.addAll(List.of(Optional.of(q), Optional.of(a), Optional.of(b)));
                notes.add(note(bar, x, 1, -1, 0, 1, -5));
                notes.add(note(bar, x + .10f, staff, stem, 1, 0, 2));
                notes.add(note(bar, x + .20f, staff, stem, 1, 0, 4));
                if (allGroups || bar == 0 || pulse != 1)
                    groups.add(new ScoreBeamSource.Group("pair:" + bar + ":" + pulse,
                            List.of(new ScoreBeamSource.Column(List.of(a)), new ScoreBeamSource.Column(List.of(b))),
                            List.of(1), List.of()));
                float offset = shiftedRest && bar == 1 && pulse == 1 ? .08f : 0;
                rests.add(new ScoreRestEvent(bar, x + offset, staff == 0 ? .3f : .6f, .02f, staff, 2, .5));
            }
        }
        return new ScorePageInterpretation(List.of(new MeasureRegion(.05f, .48f, .1f, .7f),
                new MeasureRegion(.49f, .96f, .1f, .7f)), notes)
                .withRests(rests).withMeterChanges(List.of(new ScoreMeterChange(0, meter, 4)))
                .withBeamSource(new ScoreBeamSource(groups, List.of(), origins));
    }

    private static ScoreNoteEvent note(int bar, float x, int staff, int stem, int beams, int beats, int step) {
        return new ScoreNoteEvent(bar, x, step, staff, 2, (staff == 0 ? .33f : .65f) - step * .02f,
                false, 0, beams, ScoreNoteEvent.ACCIDENTAL_FROM_KEY,
                beats, 1, 0, 0, staff == 0 ? 30 : 18, false, 0, false, 0, 0, 1, stem,
                ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL);
    }
}
