// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;
import java.util.stream.IntStream;
import org.junit.Test;
import static org.junit.Assert.*;

public final class OverlappingTripletChordClockTest {
    private static final int W = 600, H = 360;
    private static final MeasureRegion BAR = new MeasureRegion(90f / W, 448f / W, 128f / H, 259f / H);
    private static final int[] X = {110, 160, 186, 218, 300, 302, 333, 366, 399, 432};
    private static final int[] Y = {241, 225, 249, 241, 241, 193, 233, 217, 209, 193};

    private static ScorePageInterpretation score(ScoreMeterChange meter) {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < X.length; i++) {
            boolean triplet = i == 0 || i == 1 || i == 3 || i == 4 || i == 6 || i == 7;
            float rest = i == 0 || i == 3 ? 1f / 3f : i == 2 ? .5f : 0;
            notes.add(new ScoreNoteEvent(0, position(X[i]), i, 0, 1, Y[i] / (float) H, false, 0,
                    i < 5 ? 1 : 2, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0, triplet ? 3 : 1,
                    rest, 0, 30, false, 0, false, 0, 0, triplet ? 2 : 1, 1));
        }
        var anchors = IntStream.range(0, X.length).mapToObj(i -> new ScoreBeamSource.Anchor(0, i)).toList();
        var c = List.of(new ScoreBeamSource.Column(List.of(anchors.get(4), anchors.get(5))),
                new ScoreBeamSource.Column(List.of(anchors.get(6))),
                new ScoreBeamSource.Column(List.of(anchors.get(8))),
                new ScoreBeamSource.Column(List.of(anchors.get(9))));
        var beams = new ScoreBeamSource(List.of(new ScoreBeamSource.Group("first", c.subList(0, 2), List.of(1), List.of()),
                new ScoreBeamSource.Group("last", c.subList(2, 4), List.of(3), List.of())), List.of(),
                anchors.stream().map(Optional::of).toList());
        var rests = List.of(rest(130, 1. / 3.), rest(200, .5), rest(270, 1. / 3.));
        return new ScorePageInterpretation(List.of(BAR), notes, 1, List.of(), List.of(),
                List.of(meter), rests, List.of(), List.of(), List.of()).withBeamSource(beams);
    }

    private static float position(int x) { return (x - 90) / 358f; }

    private static ScoreRestEvent rest(int x, double beats) {
        return new ScoreRestEvent(0, position(x), .55f, .04f, 0, 1, beats);
    }

    private static byte[] raster() throws Exception {
        byte[] ink = new byte[W * H];
        Arrays.fill(ink, (byte) 255);
        for (int y = 161; y <= 225; y += 16) put(ink, 40, y, 570, y, 85);
        put(ink, 453, 161, 455, 225, 20);
        for (int i = 4; i < 10; i++) {
            for (int row = Y[i] - 6; row <= Y[i] + 6; row++) {
                int radius = Math.max(4, 10 - Math.abs(row - Y[i]) / 2);
                put(ink, X[i] - radius, row, X[i] + radius, row, 20);
            }
        }
        int[] sx = {310, 343, 376, 409, 442};
        int[] ny = {241, 233, 217, 209, 193};
        for (int i = 0; i < sx.length; i++) {
            int y = Math.round(160 - (sx[i] - 310) * .20f);
            put(ink, sx[i] - 1, y - (i >= 3 ? 12 : 0), sx[i] + 1, ny[i], 20);
        }
        for (int col = sx[0]; col <= sx[4]; col++) {
            int y = Math.round(160 - (col - 310) * .20f);
            put(ink, col, y, col, y + 6, 20);
            if (col >= sx[1] && col < sx[3]) put(ink, col, y + 12, col, y + 18, 20);
            if (col >= sx[3]) put(ink, col, y - 12, col, y - 6, 20);
        }
        bracket(ink, 207, 245, 271, 306, 138, 0);
        bracket(ink, 307, 360, 387, 445, 117, -.12f);
        return ink;
    }

    private static void bracket(byte[] page, int left, int near, int far, int right,
            int top, float slope) throws Exception {
        for (int x = left; x <= right; x++) {
            if (x > near && x < far) continue;
            int y = Math.round(top + (x - left) * slope);
            put(page, x, y - 1, x, y + 1, 20);
        }
        put(page, left, top, left + 2, top + 15, 20);
        int end = Math.round(top + (right - left) * slope);
        put(page, right - 2, end, right, end + 15, 20);
        var glyph = CurledTupletThreeTest.glyph(3, 20, 0, -.10f, 1f);
        int y0 = Math.round(top + ((near + far) * .5f - left) * slope) - 10;
        int x0 = (near + far - glyph.width()) / 2;
        for (int y = 0; y < glyph.height(); y++)
            for (int x = 0; x < glyph.width(); x++)
                page[(y0 + y) * W + x0 + x] =
                        glyph.gray()[(glyph.top() + y) * 100 + glyph.left() + x];
    }

    private static void put(byte[] page, int left, int top, int right, int bottom, int tone) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(page, y * W + left, y * W + right + 1, (byte) tone);
    }

    @Test
    public void closesOnlyThePhysicallySharedChordAndItsBeamedRun() throws Exception {
        var in = score(new ScoreMeterChange(0, 4, 4));
        var prepared = raster();
        var source = prepared.clone();
        var out = OverlappingTripletChordClock.restore(in, null, prepared, source, W, H);
        assertNotSame(in, out);
        assertEquals(List.of(1, 3, 3, 3), out.beamSource().groups().get(0).bridges());
        assertEquals(2, out.beamSource().groups().get(0).columns().get(0).members().size());
        assertEquals(1, out.notes().get(5).beamCount());
        assertEquals(3, out.notes().get(5).tupletDivisor());
        assertEquals(1, out.notes().get(6).tupletDivisor());
        assertEquals(in.rests(), out.rests());
        assertSame(out, OverlappingTripletChordClock.restore(out, null, prepared, source, W, H));

        put(source, 308, 212, 312, 220, 255);
        assertSame(in, OverlappingTripletChordClock.restore(in, null, prepared, source, W, H));
        var otherMeter = score(new ScoreMeterChange(0, 3, 4));
        assertSame(otherMeter, OverlappingTripletChordClock.restore(otherMeter, null, prepared, prepared.clone(), W, H));
    }
}
