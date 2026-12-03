// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Proves a common written attack using every retained arpeggio member. */
final class ScoreArpeggioClock {
    private ScoreArpeggioClock() {}

    static List<ScoreArpeggioNotation.Member> planWithClock(
            ScorePageInterpretation score,
            Set<Integer> allowed,
            ScoreMeterMap meter,
            Map<Integer, ScoreNoteTiming.WrittenPlacement> retained) {
        var result = new ArrayList<ScoreArpeggioNotation.Member>();
        for (var event : score.expressiveEvents()) {
            var indices = ScoreArpeggioNotation.targetIndices(score, event);
            if (indices.isEmpty() || !allowed.containsAll(indices)) continue;
            double onset = Double.NaN;
            boolean proved = true;
            for (int index : indices) {
                var n = score.notes().get(index);
                float beats = meter.beatsInMeasure(n.measureIndex());
                var placement = retained.get(index);
                if (!retained.isEmpty() && placement == null)
                    throw new IllegalArgumentException(
                            "A retained arpeggio needs every source member clock");
                double start =
                        placement == null
                                ? ScoreNoteTiming.beatInMeasure(n, score.notes(), beats)
                                : placement.onsetBeats();
                double duration =
                        placement == null
                                ? ScoreNoteTiming.resolvedWrittenDurationBeats(
                                        n, score.notes(), beats)
                                : placement.durationBeats();
                double end = ScoreAnchor.computedOffset(n.measureIndex(), start + duration, meter);
                if (!ScoreArpeggioNotation.compatibleMember(start, end, beats, onset)) proved = false;
                onset = start;
            }
            if (!proved) continue;
            var attack =
                    new ScoreAnchor(score.notes().get(indices.get(0)).measureIndex(), onset)
                            .canonical(meter, score.measures().size());
            for (int index : indices)
                if (allowed.contains(index)) result.add(new ScoreArpeggioNotation.Member(event.eventId(), index, attack));
        }
        return List.copyOf(result);
    }
}
