// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Written pitch and duration checks for source-owned harmonic events. */
final class HarmonicEventNotation {
    private HarmonicEventNotation() {}

    static Map<String, Object> noteIdentity(ScoreNoteEvent note, int key) throws IOException {
        int clef = note.clefBottomDiatonic();
        boolean guessed = clef == ScoreNoteEvent.CLEF_UNKNOWN;
        if (guessed)
            clef =
                    note.staffCount() > 1 && note.staffIndex() > 0
                            ? ScoreNoteEvent.CLEF_BASS
                            : ScoreNoteEvent.CLEF_TREBLE;
        if (note.kind() == ScoreNoteEvent.Kind.UNPITCHED) {
            if (clef != ScoreNoteEvent.CLEF_BASS
                    && clef != ScoreNoteEvent.CLEF_TREBLE
                    && clef != 22
                    && clef != 24
                    && clef != 25
                    && clef != 32
                    && clef != 37)
                throw new IOException("Unpitched display clef must be a supported retained clef");
            long display = (long) clef + note.staffStep();
            if (display < 0 || display > 69)
                throw new IOException("Unpitched display octave must be 0..9");
        }
        int diatonic = clef + note.staffStep(),
                letter = Math.floorMod(diatonic, 7),
                octave = Math.floorDiv(diatonic, 7);
        var identity = new LinkedHashMap<String, Object>();
        if (note.kind() == ScoreNoteEvent.Kind.UNPITCHED) {
            if (note.octaveShift() != 0)
                throw new IOException(
                        "Unpitched source octave shifts need explicit instrument semantics");
            int guitar = note.articulations() & TabEffect.ALL;
            boolean neutralDead = guitar == TabEffect.encode(TabEffect.DEAD, 0);
            if (note.tiedFromPrevious()
                    || note.boundaryTies() != 0
                    || (note.articulations() & NoteOrnament.GRACE) != 0
                    || NoteOrnament.type(note.articulations()) != NoteOrnament.NONE
                    || NoteOrnament.tremoloBeams(note.articulations()) != 0
                    || guitar != 0 && !neutralDead)
                throw new IOException(
                        "Unpitched source ties and tonal performance marks need explicit instrument"
                            + " semantics");
            if (octave < 0 || octave > 9)
                throw new IOException("Unpitched display octave must be 0..9");
            identity.put("kind", note.kind().name());
            identity.put("displayStep", "CDEFGAB".substring(letter, letter + 1));
            identity.put("displayOctave", octave);
            identity.put("clefBottomDiatonic", clef);
        } else {
            int accidental = note.writtenAccidental();
            if (accidental == ScoreNoteEvent.ACCIDENTAL_FROM_KEY) {
                accidental = 0;
                int[] order =
                        key >= 0
                                ? new int[] {3, 0, 4, 1, 5, 2, 6}
                                : new int[] {6, 2, 5, 1, 4, 0, 3};
                for (int i = 0; i < Math.abs(key); i++)
                    if (order[i] == letter) accidental = key > 0 ? 1 : -1;
            }
            int midi =
                    (octave + 1 + note.octaveShift()) * 12
                            + new int[] {0, 2, 4, 5, 7, 9, 11}[letter]
                            + ScoreNoteEvent.accidentalSemitones(accidental);
            if (note.harmonicSemitones() == 24 && note.octaveShift() == 0) {
                // A stemless whole-note fourth is assigned only after proving the
                // actual touch interval, which may include a written accidental.
                boolean wholeFourth;
                if (HarmonicTouchSourcePolicy.STEMLESS_WHOLE_EVENT_FOURTH)
                    wholeFourth = note.unbeamedDurationBeats() == ScoreNoteEvent.DURATION_WHOLE
                            && note.beamCount() == 0 && note.stemDirection() == 0;
                int touch = HarmonicTouchSourcePolicy.STEMLESS_WHOLE_EVENT_FOURTH && wholeFourth
                        ? midi + 5 : ScoreTiePitchGuard.writtenMidi(
                                diatonic + 3, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, key);
                if (touch - midi == 5 && midi + 24 <= 127) {
                    identity.put("writtenMidi", midi);
                    identity.put("harmonicTouchMidi", touch);
                    identity.put("artificialHarmonicFourth", true);
                    if (HarmonicTouchSourcePolicy.STEMLESS_WHOLE_EVENT_FOURTH && wholeFourth)
                        identity.put("stemlessWholeArtificialHarmonicFourth", true);
                    if (note.beamCount() == 2 && note.unbeamedDurationBeats() == 0
                            && note.augmentationDots() == 0 && note.tupletDivisor() == 1
                            && note.stemDirection() != 0)
                        identity.put("beamedArtificialHarmonicFourth", true);
                    midi += 24;
                }
            }
            identity.put("midi", midi);
        }
        identity.put("clefInferred", guessed);
        return identity;
    }

    static boolean completeCompoundQuarter(Map<String, Object> event, double left, double right) {
        return Boolean.FALSE.equals(event.get("durationFallback"))
                && Boolean.FALSE.equals(event.get("tiedFromPrevious"))
                && !event.containsKey("writtenPlacement")
                && event.get("durationBeats") instanceof Number duration
                && duration.doubleValue() == 1
                && event.get("startBeat") instanceof Number onset
                && left <= onset.doubleValue() && onset.doubleValue() + 1 <= right;
    }
}
