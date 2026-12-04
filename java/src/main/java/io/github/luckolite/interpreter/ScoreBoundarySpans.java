// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Common measured opening and closing clocks and printed cadences. */
final class ScoreBoundarySpans {
    private ScoreBoundarySpans() {}

    static java.util.Map<Integer, Integer> cadences(java.util.List<MeasureRegion> regions) {
        var result = new java.util.LinkedHashMap<Integer, Integer>();
        for (int i = 0; i < regions.size(); i++) {
            int duration = regions.get(i).cadenceQuarterBeats();
            if (duration != 0) result.put(i, duration);
        }
        return java.util.Map.copyOf(result);
    }

    /** Resolve once from every current source part, before selection or engraved reflow. */
    static ScoreBoundaryClock resolve(ScorePageInterpretation source, float openingNominal) {
        int count = source.measures().size();
        if (count == 0) return ScoreBoundaryClock.legacy();
        var nominal = new ScoreMeterMap(openingNominal, source.meterChanges());
        double opening = ScoreOpeningDuration.provedQuarterBeats(source, nominal.beatsInMeasure(0));
        double closing =
                ScoreOpeningDuration.provedClosingQuarterBeats(
                        source, nominal.beatsInMeasure(count - 1));
        opening = Double.isFinite(opening) ? opening : nominal.beatsInMeasure(0);
        closing = Double.isFinite(closing) ? closing : nominal.beatsInMeasure(count - 1);
        if (count == 1) opening = closing;
        var result = new ScoreBoundaryClock(opening, closing);
        result.meter(source, openingNominal);
        return result;
    }
}
