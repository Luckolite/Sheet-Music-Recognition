// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
// Adapted from Music Sheets: standalone package and platform-independent diagnostics.
package io.github.luckolite.interpreter;

/**
 * One written notehead and its rhythm, tie and accidental metadata.
 * A nonzero harmonic offset raises the sounding pitch while preserving the written pitch.
 */
public record ScoreNoteEvent(
        int measureIndex,
        float positionInMeasure,
        int staffStep,
        int staffIndex,
        int staffCount,
        float pageY,
        boolean tiedFromPrevious,
        int augmentationDots,
        int beamCount,
        int writtenAccidental,
        float unbeamedDurationBeats,
        int tupletDivisor,
        float followingRestBeats,
        int articulations,
        int clefBottomDiatonic,
        boolean crossStaffBeam,
        float leadingRestBeats,
        boolean compactOpening,
        int octaveShift,
        int boundaryTies,
        int tupletNormalNotes,
        int stemDirection,
        Kind kind,
        VisualSize visualSize,
        int harmonicSemitones,
        OpenStringTouch openStringTouch) {

    /** Printed glyph scale is independent of pitch classification, rhythm, and performance. */
    public enum VisualSize {
        FULL,
        CUE
    }

    /** The written diamond attached to this attack; sounding pitch depends on the instrument. */
    public record OpenStringTouch(int staffStep, float pageY, int writtenAccidental) {
        public OpenStringTouch {
            if (staffStep < -35 || staffStep > 35 || !Float.isFinite(pageY) || pageY < 0 || pageY > 1
                    || writtenAccidental < ACCIDENTAL_DOUBLE_FLAT || writtenAccidental > ACCIDENTAL_DOUBLE_SHARP)
                throw new IllegalArgumentException("Invalid open-string harmonic touch");
        }
    }

    /** Legacy callers have no separate sounding harmonic pitch. */
    public ScoreNoteEvent(
            int measureIndex,
            float positionInMeasure,
            int staffStep,
            int staffIndex,
            int staffCount,
            float pageY,
            boolean tiedFromPrevious,
            int augmentationDots,
            int beamCount,
            int writtenAccidental,
            float unbeamedDurationBeats,
            int tupletDivisor,
            float followingRestBeats,
            int articulations,
            int clefBottomDiatonic,
            boolean crossStaffBeam,
            float leadingRestBeats,
            boolean compactOpening,
            int octaveShift,
            int boundaryTies,
            int tupletNormalNotes,
            int stemDirection,
            Kind kind,
            VisualSize visualSize) {
        this(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                leadingRestBeats,
                compactOpening,
                octaveShift,
                boundaryTies,
                tupletNormalNotes,
                stemDirection,
                kind,
                visualSize,
                0,
                null);
    }

    /** Legacy callers have ordinary-size glyphs. */
    public ScoreNoteEvent(
            int measureIndex,
            float positionInMeasure,
            int staffStep,
            int staffIndex,
            int staffCount,
            float pageY,
            boolean tiedFromPrevious,
            int augmentationDots,
            int beamCount,
            int writtenAccidental,
            float unbeamedDurationBeats,
            int tupletDivisor,
            float followingRestBeats,
            int articulations,
            int clefBottomDiatonic,
            boolean crossStaffBeam,
            float leadingRestBeats,
            boolean compactOpening,
            int octaveShift,
            int boundaryTies,
            int tupletNormalNotes,
            int stemDirection,
            Kind kind) {
        this(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                leadingRestBeats,
                compactOpening,
                octaveShift,
                boundaryTies,
                tupletNormalNotes,
                stemDirection,
                kind,
                VisualSize.FULL);
    }

    ScoreNoteEvent withPositionInMeasure(float position) {
        return new ScoreNoteEvent(
                measureIndex, position, staffStep, staffIndex, staffCount, pageY, tiedFromPrevious,
                augmentationDots, beamCount, writtenAccidental, unbeamedDurationBeats, tupletDivisor,
                followingRestBeats, articulations, clefBottomDiatonic, crossStaffBeam, leadingRestBeats,
                compactOpening, octaveShift, boundaryTies, tupletNormalNotes, stemDirection, kind,
                visualSize, harmonicSemitones, openStringTouch);
    }

    public ScoreNoteEvent withVisualSize(VisualSize value) {
        return new ScoreNoteEvent(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                leadingRestBeats,
                compactOpening,
                octaveShift,
                boundaryTies,
                tupletNormalNotes,
                stemDirection,
                kind,
                value,
                harmonicSemitones,
                openStringTouch);
    }

    public ScoreNoteEvent withHarmonicSemitones(int semitones) {
        return new ScoreNoteEvent(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                leadingRestBeats,
                compactOpening,
                octaveShift,
                boundaryTies,
                tupletNormalNotes,
                stemDirection,
                kind,
                visualSize,
                semitones,
                openStringTouch);
    }

    public ScoreNoteEvent withOpenStringTouch(OpenStringTouch touch) {
        return new ScoreNoteEvent(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                leadingRestBeats,
                compactOpening,
                octaveShift,
                boundaryTies,
                tupletNormalNotes,
                stemDirection,
                kind,
                visualSize,
                harmonicSemitones,
                touch);
    }

    /** Pitch classification is explicit; a cross-shaped head alone does not imply percussion. */
    public enum Kind {
        PITCHED,
        UNPITCHED
    }

    /** Existing callers without printed shaft evidence keep an unknown direction. */
    public ScoreNoteEvent(
            int measureIndex,
            float positionInMeasure,
            int staffStep,
            int staffIndex,
            int staffCount,
            float pageY,
            boolean tiedFromPrevious,
            int augmentationDots,
            int beamCount,
            int writtenAccidental,
            float unbeamedDurationBeats,
            int tupletDivisor,
            float followingRestBeats,
            int articulations,
            int clefBottomDiatonic,
            boolean crossStaffBeam,
            float leadingRestBeats,
            boolean compactOpening,
            int octaveShift,
            int boundaryTies,
            int tupletNormalNotes,
            int stemDirection) {
        this(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                leadingRestBeats,
                compactOpening,
                octaveShift,
                boundaryTies,
                tupletNormalNotes,
                stemDirection,
                Kind.PITCHED);
    }

    /** Change classification explicitly while retaining written rhythm and optical evidence. */
    public ScoreNoteEvent withKind(Kind value) {
        return new ScoreNoteEvent(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                leadingRestBeats,
                compactOpening,
                octaveShift,
                boundaryTies,
                tupletNormalNotes,
                stemDirection,
                value,
                visualSize,
                harmonicSemitones,
                openStringTouch);
    }

    /** Existing callers without printed shaft evidence keep an unknown direction. */
    public ScoreNoteEvent(
            int measureIndex,
            float positionInMeasure,
            int staffStep,
            int staffIndex,
            int staffCount,
            float pageY,
            boolean tiedFromPrevious,
            int augmentationDots,
            int beamCount,
            int writtenAccidental,
            float unbeamedDurationBeats,
            int tupletDivisor,
            float followingRestBeats,
            int articulations,
            int clefBottomDiatonic,
            boolean crossStaffBeam,
            float leadingRestBeats,
            boolean compactOpening,
            int octaveShift,
            int boundaryTies,
            int tupletNormalNotes) {
        this(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                leadingRestBeats,
                compactOpening,
                octaveShift,
                boundaryTies,
                tupletNormalNotes,
                0);
    }

    ScoreNoteEvent withBeamCount(int beams) {
        return withBeamAndStem(beams, stemDirection);
    }

    ScoreNoteEvent withoutAugmentationDots() {
        return withBeamDotsAndStem(beamCount, 0, stemDirection);
    }

    ScoreNoteEvent withBeamAndStem(int beams, int direction) {
        return withBeamAndStem(beams, direction, unbeamedDurationBeats);
    }

    ScoreNoteEvent withBeamAndStem(int beams, int direction, float duration) {
        return withBeamDotsAndStem(beams, augmentationDots, direction, duration);
    }

    ScoreNoteEvent withBeamDotsAndStem(int beams, int dots, int direction) {
        return withBeamDotsAndStem(beams, dots, direction, unbeamedDurationBeats);
    }

    ScoreNoteEvent withBeamDotsAndStem(int beams, int dots, int direction, float duration) {
        return new ScoreNoteEvent(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                dots,
                beams,
                writtenAccidental,
                duration,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                leadingRestBeats,
                compactOpening,
                octaveShift,
                boundaryTies,
                tupletNormalNotes,
                direction,
                kind,
                visualSize,
                harmonicSemitones,
                openStringTouch);
    }

    /** Legacy tuplets retain their former ratios; explicit normal counts preserve 5:3 and other ratios. */
    public ScoreNoteEvent withStemDirection(int direction) {
        if (!ScoreNoteSourcePolicy.DIRECT_STEM_COPY) return withBeamAndStem(beamCount, direction);
        return new ScoreNoteEvent(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                leadingRestBeats,
                compactOpening,
                octaveShift,
                boundaryTies,
                tupletNormalNotes,
                direction,
                kind,
                visualSize,
                harmonicSemitones,
                openStringTouch);
    }

    /** Legacy tuplets retain their former ratios; explicit normal counts preserve 5:3 and other ratios. */
    public ScoreNoteEvent(
            int measureIndex,
            float positionInMeasure,
            int staffStep,
            int staffIndex,
            int staffCount,
            float pageY,
            boolean tiedFromPrevious,
            int augmentationDots,
            int beamCount,
            int writtenAccidental,
            float unbeamedDurationBeats,
            int tupletDivisor,
            float followingRestBeats,
            int articulations,
            int clefBottomDiatonic,
            boolean crossStaffBeam,
            float leadingRestBeats,
            boolean compactOpening,
            int octaveShift,
            int boundaryTies) {
        this(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor == 2 || tupletDivisor == 4 || tupletDivisor == NESTED_SEXTUPLET_ACTUAL
                        ? 1 : tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                leadingRestBeats,
                compactOpening,
                octaveShift,
                boundaryTies,
                defaultTupletNormalNotes(tupletDivisor));
    }

    public static int defaultTupletNormalNotes(int actual) {
        if (!ScoreNoteSourcePolicy.EXTENDED_PRINTED_TUPLETS)
            return switch (actual) {
                case 3 -> 2;
                case 5, 6, 7 -> 4;
                default -> 1;
            };
        return switch (actual) {
            case 3 -> 2;
            case 5, 6, 7 -> 4;
            case 8 -> 8;
            default -> 1;
        };
    }

    public ScoreNoteEvent withTupletRatio(int actual, int normal) {
        if (actual != 1
                && actual != 2
                && actual != 3
                && actual != 4
                && actual != 5
                && actual != 6
                && actual != 7
                && actual != NESTED_SEXTUPLET_ACTUAL
                && (!ScoreNoteSourcePolicy.EXTENDED_PRINTED_TUPLETS
                        || actual != 8 && actual != DENSE_TUPLET_ACTUAL))
            throw new IllegalArgumentException("Unsupported tuplet actual count");
        return new ScoreNoteEvent(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                actual,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                leadingRestBeats,
                compactOpening,
                octaveShift,
                boundaryTies,
                normal,
                stemDirection,
                kind,
                visualSize,
                harmonicSemitones,
                openStringTouch);
    }

    /** Optical evidence only: incoming above/below, then outgoing above/below. */
    public static final int BOUNDARY_TIES_ALL = 15;

    public ScoreNoteEvent(
            int measureIndex,
            float positionInMeasure,
            int staffStep,
            int staffIndex,
            int staffCount,
            float pageY,
            boolean tiedFromPrevious,
            int augmentationDots,
            int beamCount,
            int writtenAccidental,
            float unbeamedDurationBeats,
            int tupletDivisor,
            float followingRestBeats,
            int articulations,
            int clefBottomDiatonic,
            boolean crossStaffBeam,
            float leadingRestBeats,
            boolean compactOpening,
            int octaveShift) {
        this(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                leadingRestBeats,
                compactOpening,
                octaveShift,
                0);
    }

    ScoreNoteEvent withoutIncomingTie() {
        if (!tiedFromPrevious) return this;
        return new ScoreNoteEvent(measureIndex, positionInMeasure, staffStep, staffIndex, staffCount,
                pageY, false, augmentationDots, beamCount, writtenAccidental, unbeamedDurationBeats,
                tupletDivisor, followingRestBeats, articulations, clefBottomDiatonic, crossStaffBeam,
                leadingRestBeats, compactOpening, octaveShift, boundaryTies, tupletNormalNotes,
                stemDirection, kind, visualSize, harmonicSemitones, openStringTouch);
    }

    public ScoreNoteEvent withBoundaryTies(int evidence) {
        return new ScoreNoteEvent(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                leadingRestBeats,
                compactOpening,
                octaveShift,
                evidence,
                tupletNormalNotes,
                stemDirection,
                kind,
                visualSize,
                harmonicSemitones,
                openStringTouch);
    }

    /** Compatibility constructor: notes without an octave mark keep their written register. */
    public ScoreNoteEvent(
            int measureIndex,
            float positionInMeasure,
            int staffStep,
            int staffIndex,
            int staffCount,
            float pageY,
            boolean tiedFromPrevious,
            int augmentationDots,
            int beamCount,
            int writtenAccidental,
            float unbeamedDurationBeats,
            int tupletDivisor,
            float followingRestBeats,
            int articulations,
            int clefBottomDiatonic,
            boolean crossStaffBeam,
            float leadingRestBeats,
            boolean compactOpening) {
        this(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                leadingRestBeats,
                compactOpening,
                0);
    }

    /** The lower head sits on the bass staff, while the printed shared shaft owns its upper voice. */
    ScoreNoteEvent withCrossedUpperDyad(ScoreNoteEvent upper) {
        int step = clefBottomDiatonic + staffStep - upper.clefBottomDiatonic;
        return new ScoreNoteEvent(measureIndex, upper.positionInMeasure, step, upper.staffIndex, staffCount,
                pageY, tiedFromPrevious, augmentationDots, beamCount, writtenAccidental, unbeamedDurationBeats,
                tupletDivisor, upper.followingRestBeats, articulations, upper.clefBottomDiatonic, false,
                upper.leadingRestBeats, compactOpening, octaveShift, boundaryTies, tupletNormalNotes,
                stemDirection, kind, visualSize, harmonicSemitones, openStringTouch);
    }

    /** Keep the source head geometry and pitch while binding a detached quarter to the bass part. */
    ScoreNoteEvent withCrossedBassQuarter() {
        return new ScoreNoteEvent(measureIndex, positionInMeasure, clefBottomDiatonic + staffStep - CLEF_BASS,
                1, staffCount, pageY, tiedFromPrevious, augmentationDots, beamCount, writtenAccidental,
                unbeamedDurationBeats, tupletDivisor, 2, articulations, CLEF_BASS, false,
                leadingRestBeats, compactOpening, octaveShift, boundaryTies, tupletNormalNotes,
                -1, kind, visualSize, harmonicSemitones, openStringTouch);
    }

    ScoreNoteEvent withCrossedBassDyad(ScoreNoteEvent bass) {
        int bassClef = bass.clefBottomDiatonic == CLEF_UNKNOWN ? CLEF_BASS : bass.clefBottomDiatonic;
        int step = clefBottomDiatonic + staffStep - bassClef;
        return new ScoreNoteEvent(measureIndex, positionInMeasure, step, bass.staffIndex, staffCount,
                pageY, tiedFromPrevious, bass.augmentationDots, 1, writtenAccidental, 0,
                bass.tupletDivisor, followingRestBeats, articulations, bassClef, false,
                leadingRestBeats, compactOpening, octaveShift, boundaryTies, bass.tupletNormalNotes,
                -1, kind, visualSize, harmonicSemitones, openStringTouch);
    }


    ScoreNoteEvent withStaffStep(int step) {
        return new ScoreNoteEvent(measureIndex, positionInMeasure, step, staffIndex, staffCount,
                pageY, tiedFromPrevious, augmentationDots, beamCount, writtenAccidental, unbeamedDurationBeats,
                tupletDivisor, followingRestBeats, articulations, clefBottomDiatonic, crossStaffBeam,
                leadingRestBeats, compactOpening, octaveShift, boundaryTies, tupletNormalNotes,
                stemDirection, kind, visualSize, harmonicSemitones, openStringTouch);
    }

    ScoreNoteEvent withWrittenAccidental(int accidental) {
        return new ScoreNoteEvent(measureIndex, positionInMeasure, staffStep, staffIndex, staffCount,
                pageY, tiedFromPrevious, augmentationDots, beamCount, accidental, unbeamedDurationBeats,
                tupletDivisor, followingRestBeats, articulations, clefBottomDiatonic, crossStaffBeam,
                leadingRestBeats, compactOpening, octaveShift, boundaryTies, tupletNormalNotes,
                stemDirection, kind, visualSize, harmonicSemitones, openStringTouch);
    }

    public ScoreNoteEvent withOctaveShift(int shift) {
        if (shift < -2 || shift > 2)
            throw new IllegalArgumentException("Octave shift must be -2..2");
        return new ScoreNoteEvent(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                leadingRestBeats,
                compactOpening,
                shift,
                boundaryTies,
                tupletNormalNotes,
                stemDirection,
                kind,
                visualSize,
                harmonicSemitones,
                openStringTouch);
    }

    /** Source-compatible constructor for callers without opening-measure geometry. */
    public ScoreNoteEvent(
            int measureIndex,
            float positionInMeasure,
            int staffStep,
            int staffIndex,
            int staffCount,
            float pageY,
            boolean tiedFromPrevious,
            int augmentationDots,
            int beamCount,
            int writtenAccidental,
            float unbeamedDurationBeats,
            int tupletDivisor,
            float followingRestBeats,
            int articulations,
            int clefBottomDiatonic,
            boolean crossStaffBeam,
            float leadingRestBeats) {
        this(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                leadingRestBeats,
                false);
    }

    public ScoreNoteEvent withCompactOpening() {
        return new ScoreNoteEvent(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                leadingRestBeats,
                true,
                octaveShift,
                boundaryTies,
                tupletNormalNotes,
                stemDirection,
                kind,
                visualSize,
                harmonicSemitones,
                openStringTouch);
    }

    public ScoreNoteEvent(
            int measureIndex,
            float positionInMeasure,
            int staffStep,
            int staffIndex,
            int staffCount,
            float pageY,
            boolean tiedFromPrevious,
            int augmentationDots,
            int beamCount,
            int writtenAccidental,
            float unbeamedDurationBeats,
            int tupletDivisor,
            float followingRestBeats,
            int articulations,
            int clefBottomDiatonic,
            boolean crossStaffBeam) {
        this(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                0);
    }

    public ScoreNoteEvent withLeadingRest(float beats) {
        return new ScoreNoteEvent(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                beats,
                compactOpening,
                octaveShift,
                boundaryTies,
                tupletNormalNotes,
                stemDirection,
                kind,
                visualSize,
                harmonicSemitones,
                openStringTouch);
    }

    ScoreNoteEvent withFollowingRest(float beats) {
        return new ScoreNoteEvent(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                beats,
                articulations,
                clefBottomDiatonic,
                crossStaffBeam,
                leadingRestBeats,
                compactOpening,
                octaveShift,
                boundaryTies,
                tupletNormalNotes,
                stemDirection,
                kind,
                visualSize,
                harmonicSemitones,
                openStringTouch);
    }

    public ScoreNoteEvent(
            int measureIndex,
            float positionInMeasure,
            int staffStep,
            int staffIndex,
            int staffCount,
            float pageY,
            boolean tiedFromPrevious,
            int augmentationDots,
            int beamCount,
            int writtenAccidental,
            float unbeamedDurationBeats,
            int tupletDivisor,
            float followingRestBeats,
            int articulations,
            int clefBottomDiatonic) {
        this(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                false);
    }

    ScoreNoteEvent withoutCrossStaffBeam() {
        return new ScoreNoteEvent(
                measureIndex, positionInMeasure, staffStep, staffIndex, staffCount, pageY, tiedFromPrevious,
                augmentationDots, beamCount, writtenAccidental, unbeamedDurationBeats, tupletDivisor,
                followingRestBeats, articulations, clefBottomDiatonic, false, leadingRestBeats, compactOpening,
                octaveShift, boundaryTies, tupletNormalNotes, stemDirection, kind, visualSize, harmonicSemitones,
                openStringTouch);
    }

    public ScoreNoteEvent withCrossStaffBeam() {
        return new ScoreNoteEvent(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                Math.max(1, beamCount),
                writtenAccidental,
                0,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clefBottomDiatonic,
                true,
                leadingRestBeats,
                compactOpening,
                octaveShift,
                boundaryTies,
                tupletNormalNotes,
                stemDirection,
                kind,
                visualSize,
                harmonicSemitones,
                openStringTouch);
    }

    public static final int CLEF_UNKNOWN = -1;
    public static final int CLEF_TREBLE = 30; // E4, C=0 diatonic numbering
    public static final int CLEF_ALTO = 24; // F3; middle C on the third line
    public static final int CLEF_TENOR = 22; // D3; middle C on the fourth line
    public static final int CLEF_TREBLE_OTTAVA = 37; // E5, treble clef with 8 above
    public static final int CLEF_BASS = 18; // G2
    public static final int CLEF_BASS_OTTAVA = 25; // G3, bass clef with 8 above
    public static final int CLEF_BASS_QUINDICESIMA = 32; // G4, bass clef with 15 above

    public ScoreNoteEvent(
            int measureIndex,
            float positionInMeasure,
            int staffStep,
            int staffIndex,
            int staffCount,
            float pageY,
            boolean tiedFromPrevious,
            int augmentationDots,
            int beamCount,
            int writtenAccidental,
            float unbeamedDurationBeats,
            int tupletDivisor,
            float followingRestBeats,
            int articulations) {
        this(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                articulations,
                CLEF_UNKNOWN);
    }

    public static int physicalClefBottomDiatonic(int clef) {
        return switch (clef) {
            case CLEF_BASS_OTTAVA, CLEF_BASS_QUINDICESIMA -> CLEF_BASS;
            case CLEF_TREBLE_OTTAVA -> CLEF_TREBLE;
            default -> clef;
        };
    }

    public static int intrinsicClefOctaves(int clef) {
        return switch (clef) {
            case CLEF_BASS_QUINDICESIMA -> 2;
            case CLEF_BASS_OTTAVA, CLEF_TREBLE_OTTAVA -> 1;
            default -> 0;
        };
    }

    public ScoreNoteEvent withClef(int clef) {
        return new ScoreNoteEvent(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                articulations,
                clef,
                crossStaffBeam,
                leadingRestBeats,
                compactOpening,
                octaveShift,
                boundaryTies,
                tupletNormalNotes,
                stemDirection,
                kind,
                visualSize,
                harmonicSemitones,
                openStringTouch);
    }

    public int diatonicPitchIdentity() {

        if (kind == Kind.UNPITCHED)
            throw new IllegalStateException("An unpitched event has no diatonic pitch");
        return staffStep + (clefBottomDiatonic == CLEF_UNKNOWN ? 0 : clefBottomDiatonic);
    }

    public ScoreNoteEvent(
            int measureIndex,
            float positionInMeasure,
            int staffStep,
            int staffIndex,
            int staffCount,
            float pageY,
            boolean tiedFromPrevious,
            int augmentationDots,
            int beamCount,
            int writtenAccidental,
            float unbeamedDurationBeats,
            int tupletDivisor,
            float followingRestBeats) {
        this(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                0);
    }

    public ScoreNoteEvent withArticulations(int marks) {
        return new ScoreNoteEvent(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                followingRestBeats,
                marks,
                clefBottomDiatonic,
                crossStaffBeam,
                leadingRestBeats,
                compactOpening,
                octaveShift,
                boundaryTies,
                tupletNormalNotes,
                stemDirection,
                kind,
                visualSize,
                harmonicSemitones,
                openStringTouch);
    }

    public ScoreNoteEvent(
            int measureIndex,
            float positionInMeasure,
            int staffStep,
            int staffIndex,
            int staffCount,
            float pageY,
            boolean tiedFromPrevious,
            int augmentationDots,
            int beamCount,
            int writtenAccidental,
            float unbeamedDurationBeats,
            int tupletDivisor) {
        this(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                tupletDivisor,
                0);
    }

    public static final int ACCIDENTAL_DOUBLE_FLAT = -2;
    public static final int ACCIDENTAL_FLAT = -1;
    public static final int ACCIDENTAL_NATURAL = 0;
    public static final int ACCIDENTAL_SHARP = 1;
    public static final int ACCIDENTAL_DOUBLE_SHARP = 3;

    public static int accidentalSemitones(int accidental) {
        return accidental == ACCIDENTAL_DOUBLE_SHARP ? 2 : accidental;
    }

    /** No local glyph: use the key signature unless an earlier accidental carries in the measure. */
    public static final int ACCIDENTAL_FROM_KEY = 2;

    /** Zero means the optical pass could not safely distinguish quarter/half/whole. */
    public static final float DURATION_UNKNOWN = 0f;

    public static final float DURATION_QUARTER = 1f;
    public static final float DURATION_HALF = 2f;
    public static final float DURATION_WHOLE = 4f;

    public ScoreNoteEvent(
            int measureIndex,
            float positionInMeasure,
            int staffStep,
            int staffIndex,
            int staffCount,
            float pageY,
            boolean tiedFromPrevious,
            int augmentationDots,
            int beamCount,
            int writtenAccidental,
            float unbeamedDurationBeats) {
        this(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                unbeamedDurationBeats,
                1);
    }

    static final int NESTED_SEXTUPLET_ACTUAL = 9;
    static final int NESTED_SEXTUPLET_NORMAL = 4;
    static final int DENSE_TUPLET_ACTUAL = 35;
    static final int DENSE_TUPLET_NORMAL = 4;

    /** Printed 35:4 membership distinguishes this run from ordinary clustered attacks. */
    public boolean isDensePrintedTuplet() {
        return tupletDivisor == DENSE_TUPLET_ACTUAL;
    }

    /** Quarter-beat multiplier from the printed actual and normal note counts. */
    public double durationScale() {
        return tupletNormalNotes / (double) tupletDivisor;
    }

    public ScoreNoteEvent(
            int measureIndex,
            float positionInMeasure,
            int staffStep,
            int staffIndex,
            int staffCount,
            float pageY,
            boolean tiedFromPrevious,
            int augmentationDots,
            int beamCount,
            int writtenAccidental) {
        this(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                writtenAccidental,
                DURATION_UNKNOWN);
    }

    public ScoreNoteEvent(
            int measureIndex,
            float positionInMeasure,
            int staffStep,
            int staffIndex,
            int staffCount) {
        this(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                .5f,
                false,
                0,
                0,
                ACCIDENTAL_FROM_KEY,
                DURATION_UNKNOWN);
    }

    public ScoreNoteEvent(
            int measureIndex,
            float positionInMeasure,
            int staffStep,
            int staffIndex,
            int staffCount,
            float pageY,
            boolean tiedFromPrevious) {
        this(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                0,
                0,
                ACCIDENTAL_FROM_KEY,
                DURATION_UNKNOWN);
    }

    public ScoreNoteEvent(
            int measureIndex,
            float positionInMeasure,
            int staffStep,
            int staffIndex,
            int staffCount,
            float pageY,
            boolean tiedFromPrevious,
            int augmentationDots) {
        this(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                0,
                ACCIDENTAL_FROM_KEY,
                DURATION_UNKNOWN);
    }

    public ScoreNoteEvent(
            int measureIndex,
            float positionInMeasure,
            int staffStep,
            int staffIndex,
            int staffCount,
            float pageY,
            boolean tiedFromPrevious,
            int augmentationDots,
            int beamCount) {
        this(
                measureIndex,
                positionInMeasure,
                staffStep,
                staffIndex,
                staffCount,
                pageY,
                tiedFromPrevious,
                augmentationDots,
                beamCount,
                ACCIDENTAL_FROM_KEY,
                DURATION_UNKNOWN);
    }

    static boolean validHarmonicSemitones(Kind kind, int semitones) {
        return semitones == 0 || (kind == Kind.PITCHED && semitones > 0 && semitones <= 36);
    }

    public ScoreNoteEvent {
        if (openStringTouch != null && kind != Kind.PITCHED)
            throw new IllegalArgumentException("An open-string touch requires a pitched anchor");
        if (!validHarmonicSemitones(kind, harmonicSemitones))
            throw new IllegalArgumentException("Invalid sounding harmonic offset");
        if (visualSize == null) throw new IllegalArgumentException("A visual size is required");
        if (kind == null) throw new IllegalArgumentException("A note kind is required");
        if (stemDirection < -1 || stemDirection > 1)
            throw new IllegalArgumentException("Invalid printed stem direction");
        if (!TabTieIdentity.valid(boundaryTies))
            throw new IllegalArgumentException("Invalid boundary tie evidence");
        if (octaveShift < -2 || octaveShift > 2)
            throw new IllegalArgumentException("Octave shift must be -2..2");
        if (!Float.isFinite(leadingRestBeats) || leadingRestBeats < 0 || leadingRestBeats > 16)
            leadingRestBeats = 0;
        if (clefBottomDiatonic != CLEF_TREBLE
                && clefBottomDiatonic != CLEF_BASS_OTTAVA
                && clefBottomDiatonic != CLEF_BASS_QUINDICESIMA
                && clefBottomDiatonic != CLEF_BASS
                && clefBottomDiatonic != CLEF_TREBLE_OTTAVA
                && clefBottomDiatonic != CLEF_ALTO
                && clefBottomDiatonic != CLEF_TENOR) clefBottomDiatonic = CLEF_UNKNOWN;
        articulations &= NoteArticulation.ALL;
        // A legacy all-bits mask carries no independently witnessed grace slash.
        if (articulations == -1 || (articulations & NoteOrnament.GRACE) == 0)
            articulations &= ~NoteOrnament.GRACE_SLASH;
        if (!Float.isFinite(followingRestBeats)
                || followingRestBeats < 0
                || followingRestBeats > 16) followingRestBeats = 0;
        if (tupletDivisor != 2
                && tupletDivisor != 3
                && tupletDivisor != 4
                && tupletDivisor != 5
                && tupletDivisor != 6
                && tupletDivisor != 7
                && tupletDivisor != NESTED_SEXTUPLET_ACTUAL
                && (!ScoreNoteSourcePolicy.EXTENDED_PRINTED_TUPLETS
                        || tupletDivisor != 8 && tupletDivisor != DENSE_TUPLET_ACTUAL)) tupletDivisor = 1;
        if (tupletNormalNotes < 1
                || tupletNormalNotes > 16
                || tupletDivisor == 1 && tupletNormalNotes != 1
                || tupletDivisor == NESTED_SEXTUPLET_ACTUAL && tupletNormalNotes != NESTED_SEXTUPLET_NORMAL
                || tupletDivisor == DENSE_TUPLET_ACTUAL && tupletNormalNotes != DENSE_TUPLET_NORMAL)
            throw new IllegalArgumentException("Invalid tuplet normal count");
        augmentationDots = Math.max(0, Math.min(2, augmentationDots));
        beamCount = Math.max(0, Math.min(4, beamCount));
        if (writtenAccidental < ACCIDENTAL_DOUBLE_FLAT
                || writtenAccidental > ACCIDENTAL_DOUBLE_SHARP)
            writtenAccidental = ACCIDENTAL_FROM_KEY;
        if (!Float.isFinite(unbeamedDurationBeats)
                || unbeamedDurationBeats < .25f
                || unbeamedDurationBeats > DURATION_WHOLE) unbeamedDurationBeats = DURATION_UNKNOWN;
    }
}
