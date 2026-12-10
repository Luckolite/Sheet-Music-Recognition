// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.lang.reflect.Constructor;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.Test;
import static org.junit.Assert.*;

public class ScoreNoteEventKindTest {
    private static final List<String> LEGACY_FIELDS =
            List.of(
                    "measureIndex",
                    "positionInMeasure",
                    "staffStep",
                    "staffIndex",
                    "staffCount",
                    "pageY",
                    "tiedFromPrevious",
                    "augmentationDots",
                    "beamCount",
                    "writtenAccidental",
                    "unbeamedDurationBeats",
                    "tupletDivisor",
                    "followingRestBeats",
                    "articulations",
                    "clefBottomDiatonic",
                    "crossStaffBeam",
                    "leadingRestBeats",
                    "compactOpening",
                    "octaveShift",
                    "boundaryTies",
                    "tupletNormalNotes",
                    "stemDirection");
    private static final Object[] LEGACY_VALUES = {
        3,
        .61f,
        8,
        1,
        2,
        .42f,
        true,
        2,
        2,
        ScoreNoteEvent.ACCIDENTAL_SHARP,
        1f,
        5,
        1.25f,
        NoteArticulation.ACCENT | NoteArticulation.TENUTO,
        ScoreNoteEvent.CLEF_TENOR,
        false,
        .75f,
        false,
        -1,
        9,
        3,
        -1
    };

    @Test
    public void keepsAll22ExistingComponentsAndTheirCompleteConstructor() throws Exception {
        var fields =
                Arrays.stream(ScoreNoteEvent.class.getRecordComponents())
                        .map(RecordComponent::getName)
                        .toList();
        assertEquals(26, fields.size());
        assertEquals(LEGACY_FIELDS, fields.subList(0, 22));
        assertEquals("kind", fields.get(22));
        assertEquals("visualSize", fields.get(23));
        assertEquals(List.of("harmonicSemitones", "openStringTouch"), fields.subList(24, 26));
        ScoreNoteEvent legacy = (ScoreNoteEvent) constructor(22).newInstance(LEGACY_VALUES);
        ScoreNoteEvent legacyKind =
                (ScoreNoteEvent) constructor(23).newInstance(appendKind(LEGACY_VALUES));
        assertEquals(ScoreNoteEvent.Kind.PITCHED, legacy.kind());
        assertEquals(ScoreNoteEvent.Kind.PITCHED, legacyKind.kind());
        assertEquals(ScoreNoteEvent.VisualSize.FULL, legacy.visualSize());
        assertEquals(ScoreNoteEvent.VisualSize.FULL, legacyKind.visualSize());
        assertEquals(30, legacy.diatonicPitchIdentity());
        Map<String, Object> values = values(legacy);
        for (int i = 0; i < 22; i++)
            assertEquals(LEGACY_FIELDS.get(i), LEGACY_VALUES[i], values.get(LEGACY_FIELDS.get(i)));
    }

    @Test
    public void everyLegacyConstructorDefaultsToPitched() throws Exception {
        Set<Integer> expected =
                Set.of(5, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23);
        Set<Integer> observed =
                Arrays.stream(ScoreNoteEvent.class.getConstructors())
                        .filter(c -> c.getParameterCount() <= 23)
                        .map(Constructor::getParameterCount)
                        .collect(Collectors.toSet());
        assertEquals("No existing constructor may disappear", expected, observed);
        for (int count : expected) {
            ScoreNoteEvent legacy =
                    (ScoreNoteEvent)
                            constructor(count)
                                    .newInstance(
                                            count == 23
                                                    ? appendKind(LEGACY_VALUES)
                                                    : Arrays.copyOf(LEGACY_VALUES, count));
            assertEquals(
                    "Constructor with " + count + " parameters",
                    ScoreNoteEvent.Kind.PITCHED,
                    legacy.kind());
            assertEquals(
                    "Legacy constructor defaults visual size to FULL",
                    ScoreNoteEvent.VisualSize.FULL,
                    legacy.visualSize());
            assertEquals(0, legacy.harmonicSemitones());
            assertNull(legacy.openStringTouch());
        }
    }

    @Test
    public void everyExistingCopyPreservesKindAndEveryUnchangedField() throws Exception {
        var source = unpitched();
        Map<String, Object> before = values(source);
        assertCopy(source, source.withStemDirection(1), Map.of("stemDirection", 1));
        assertCopy(source, source.withPositionInMeasure(.75f), Map.of("positionInMeasure", .75f));
        assertCopy(
                source,
                source.withTupletRatio(7, 4),
                Map.of("tupletDivisor", 7, "tupletNormalNotes", 4));
        assertCopy(source, source.withBoundaryTies(6), Map.of("boundaryTies", 6));
        assertCopy(source, source.withOctaveShift(2), Map.of("octaveShift", 2));
        assertCopy(source, source.withCompactOpening(), Map.of("compactOpening", true));
        assertCopy(source, source.withLeadingRest(2f), Map.of("leadingRestBeats", 2f));
        assertCopy(source, source.withFollowingRest(2f), Map.of("followingRestBeats", 2f));
        assertCopy(
                source,
                source.withCrossStaffBeam(),
                Map.of("crossStaffBeam", true, "unbeamedDurationBeats", 0f));
        assertCopy(
                source,
                source.withClef(ScoreNoteEvent.CLEF_BASS),
                Map.of("clefBottomDiatonic", 18));
        assertCopy(
                source,
                source.withArticulations(NoteArticulation.TENUTO),
                Map.of("articulations", NoteArticulation.TENUTO));
        assertCopy(
                source,
                source.withKind(ScoreNoteEvent.Kind.PITCHED),
                Map.of("kind", ScoreNoteEvent.Kind.PITCHED));
        assertCopy(
                source,
                source.withVisualSize(ScoreNoteEvent.VisualSize.CUE),
                Map.of("visualSize", ScoreNoteEvent.VisualSize.CUE));
        assertCopy(source, source.withWrittenAccidental(ScoreNoteEvent.ACCIDENTAL_FLAT),
                Map.of("writtenAccidental", ScoreNoteEvent.ACCIDENTAL_FLAT));
        var pitched = source.withKind(ScoreNoteEvent.Kind.PITCHED);
        assertCopy(pitched, pitched.withWrittenAccidental(ScoreNoteEvent.ACCIDENTAL_FLAT),
                Map.of("writtenAccidental", ScoreNoteEvent.ACCIDENTAL_FLAT));
        assertCopy(source, source.withStaffStep(source.staffStep() + 1), Map.of("staffStep", source.staffStep() + 1));
        assertCopy(source, source.withBeamAndStem(3, -1), Map.of("beamCount", 3, "stemDirection", -1));
        assertCrossedBassCopy(source);
        assertCopy(source, source.withBeamCount(3), Map.of("beamCount", 3));
        assertCopy(source, source.withoutAugmentationDots(), Map.of("augmentationDots", 0));
        assertCrossedUpperCopy(source.withCrossStaffBeam());
        assertRhythmCopies(source);
        var touch = new ScoreNoteEvent.OpenStringTouch(4, .5f, 0);
        assertCopy(pitched, pitched.withHarmonicSemitones(24), Map.of("harmonicSemitones", 24));
        assertCopy(pitched, pitched.withOpenStringTouch(touch), Map.of("openStringTouch", touch));
        assertEquals("Copies cannot mutate their source", before, values(source));
        Set<String> copies =
                Arrays.stream(ScoreNoteEvent.class.getDeclaredMethods())
                        .filter(
                                m ->
                                        m.getName().startsWith("with")
                                                && m.getReturnType() == ScoreNoteEvent.class)
                        .map(m -> m.getName())
                        .collect(Collectors.toSet());
        assertEquals(
                "Each copy method needs a retention control",
                Set.of(
                        "withStemDirection",
                        "withPositionInMeasure",
                        "withStaffStep",
                        "withBeamAndStem",
                        "withBeamCount",
                        "withoutAugmentationDots",
                        "withBeamDotsAndStem",
                        "withCrossedBassDyad",
                        "withCrossedBassQuarter",
                        "withCrossedUpperDyad",
                        "withTupletRatio",
                        "withBoundaryTies",
                        "withOctaveShift",
                        "withWrittenAccidental",
                        "withCompactOpening",
                        "withLeadingRest",
                        "withFollowingRest",
                        "withCrossStaffBeam",
                        "withoutCrossStaffBeam",
                        "withoutIncomingTie",
                        "withClef",
                        "withArticulations",
                        "withKind",
                        "withVisualSize",
                        "withHarmonicSemitones",
                        "withOpenStringTouch"),
                copies);
    }

    @Test
    public void everyExistingCopyAlsoKeepsPitchedClassification() throws Exception {
        var source = unpitched().withKind(ScoreNoteEvent.Kind.PITCHED);
        assertCopy(source, source.withStemDirection(1), Map.of("stemDirection", 1));
        assertCopy(source, source.withPositionInMeasure(.75f), Map.of("positionInMeasure", .75f));
        assertCopy(
                source,
                source.withTupletRatio(7, 4),
                Map.of("tupletDivisor", 7, "tupletNormalNotes", 4));
        assertCopy(source, source.withBoundaryTies(6), Map.of("boundaryTies", 6));
        assertCopy(source, source.withOctaveShift(2), Map.of("octaveShift", 2));
        assertCopy(source, source.withCompactOpening(), Map.of("compactOpening", true));
        assertCopy(source, source.withLeadingRest(2f), Map.of("leadingRestBeats", 2f));
        assertCopy(source, source.withFollowingRest(2f), Map.of("followingRestBeats", 2f));
        assertCopy(
                source,
                source.withCrossStaffBeam(),
                Map.of("crossStaffBeam", true, "unbeamedDurationBeats", 0f));
        assertCopy(
                source,
                source.withClef(ScoreNoteEvent.CLEF_BASS),
                Map.of("clefBottomDiatonic", 18));
        assertCopy(
                source,
                source.withArticulations(NoteArticulation.TENUTO),
                Map.of("articulations", NoteArticulation.TENUTO));
        assertCrossedBassCopy(source.withCrossStaffBeam());
        assertCrossedUpperCopy(source.withCrossStaffBeam());
        assertRhythmCopies(source);
    }

    private static void assertRhythmCopies(ScoreNoteEvent source) throws Exception {
        assertCopy(source, source.withoutIncomingTie(), Map.of("tiedFromPrevious", false));
        assertCopy(source, source.withBeamAndStem(3, 1, .75f),
                Map.of("beamCount", 3, "stemDirection", 1, "unbeamedDurationBeats", .75f));
        assertCopy(source, source.withBeamDotsAndStem(3, 1, 1),
                Map.of("beamCount", 3, "augmentationDots", 1, "stemDirection", 1));
        assertCopy(source, source.withBeamDotsAndStem(3, 1, 1, .75f),
                Map.of("beamCount", 3, "augmentationDots", 1, "stemDirection", 1,
                        "unbeamedDurationBeats", .75f));
        var crossing = source.withCrossStaffBeam();
        assertCopy(crossing, crossing.withoutCrossStaffBeam(), Map.of("crossStaffBeam", false));
    }

    @Test
    public void unpitchedGeometryCannotBorrowPitchFromAnyClefOrOctave() {
        var source = unpitched();
        for (int clef :
                List.of(
                        ScoreNoteEvent.CLEF_UNKNOWN,
                        ScoreNoteEvent.CLEF_BASS,
                        ScoreNoteEvent.CLEF_TENOR,
                        ScoreNoteEvent.CLEF_ALTO,
                        ScoreNoteEvent.CLEF_TREBLE,
                        ScoreNoteEvent.CLEF_TREBLE_OTTAVA)) {
            for (int octave : List.of(-2, -1, 0, 1, 2)) {
                var copy = source.withClef(clef).withOctaveShift(octave);
                assertThrows(IllegalStateException.class, copy::diatonicPitchIdentity);
            }
        }
        assertThrows(IllegalStateException.class, source::diatonicPitchIdentity);
        assertEquals(
                "Classification requires an explicit typed change",
                ScoreNoteEvent.Kind.UNPITCHED,
                source.kind());
    }

    @Test
    public void unpitchedRetainsWrittenRhythmAndOpticalGeometry() {
        var note = unpitched();
        assertEquals(3, note.measureIndex());
        assertEquals(.61f, note.positionInMeasure(), 0f);
        assertEquals(8, note.staffStep());
        assertEquals(.42f, note.pageY(), 0f);
        assertEquals(2, note.augmentationDots());
        assertEquals(2, note.beamCount());
        assertEquals(1f, note.unbeamedDurationBeats(), 0f);
        assertEquals(3d / 5, note.durationScale(), 0d);
        assertEquals(9, note.boundaryTies());
        assertEquals(-1, note.stemDirection());
    }

    @Test
    public void classificationParticipatesInRecordIdentityAndNeverDefaultsNull() {
        var unpitched = unpitched();
        var pitched = unpitched.withKind(ScoreNoteEvent.Kind.PITCHED);
        assertNotEquals(unpitched, pitched);
        assertEquals(2, Set.of(unpitched, pitched).size());
        assertThrows(IllegalArgumentException.class, () -> unpitched.withKind(null));
    }

    private static ScoreNoteEvent unpitched() {
        return unpitched(1);
    }

    private static ScoreNoteEvent unpitched(int staff) {
        return new ScoreNoteEvent(
                3,
                .61f,
                8,
                staff,
                2,
                .42f,
                true,
                2,
                2,
                ScoreNoteEvent.ACCIDENTAL_SHARP,
                1f,
                5,
                1.25f,
                NoteArticulation.ACCENT | NoteArticulation.TENUTO,
                ScoreNoteEvent.CLEF_TENOR,
                false,
                .75f,
                false,
                -1,
                9,
                3,
                -1,
                ScoreNoteEvent.Kind.UNPITCHED);
    }

    private static Object[] appendKind(Object[] values) {
        Object[] result = Arrays.copyOf(values, 23);
        result[22] = ScoreNoteEvent.Kind.PITCHED;
        return result;
    }

    private static Constructor<?> constructor(int count) {
        return Arrays.stream(ScoreNoteEvent.class.getConstructors())
                .filter(c -> c.getParameterCount() == count)
                .findFirst()
                .orElseThrow();
    }

    private static Map<String, Object> values(ScoreNoteEvent note) throws Exception {
        var values = new LinkedHashMap<String, Object>();
        for (RecordComponent component : ScoreNoteEvent.class.getRecordComponents())
            values.put(component.getName(), component.getAccessor().invoke(note));
        return values;
    }

    private static void assertCrossedBassCopy(ScoreNoteEvent source) throws Exception {
        assertCopy(source, source.withCrossedBassQuarter(), Map.of(
                "staffStep", source.clefBottomDiatonic() + source.staffStep() - ScoreNoteEvent.CLEF_BASS,
                "staffIndex", 1,
                "followingRestBeats", 2f,
                "clefBottomDiatonic", ScoreNoteEvent.CLEF_BASS,
                "crossStaffBeam", false,
                "stemDirection", -1));
        var bass = unpitched().withClef(ScoreNoteEvent.CLEF_BASS).withTupletRatio(3, 2);
        assertCopy(
                source,
                source.withCrossedBassDyad(bass),
                Map.of(
                        "staffStep", source.clefBottomDiatonic() + source.staffStep() - ScoreNoteEvent.CLEF_BASS,
                        "staffIndex", bass.staffIndex(),
                        "augmentationDots", bass.augmentationDots(),
                        "beamCount", 1,
                        "unbeamedDurationBeats", 0f,
                        "tupletDivisor", 3,
                        "clefBottomDiatonic", ScoreNoteEvent.CLEF_BASS,
                        "crossStaffBeam", false,
                        "tupletNormalNotes", 2,
                        "stemDirection", -1));
    }

    private static void assertCrossedUpperCopy(ScoreNoteEvent source) throws Exception {
        var upper = unpitched(0).withClef(ScoreNoteEvent.CLEF_TREBLE)
                .withPositionInMeasure(.75f).withFollowingRest(.25f).withLeadingRest(.5f);
        assertCopy(source, source.withCrossedUpperDyad(upper), Map.of(
                "positionInMeasure", .75f,
                "staffStep", source.clefBottomDiatonic() + source.staffStep() - ScoreNoteEvent.CLEF_TREBLE,
                "staffIndex", 0,
                "followingRestBeats", .25f,
                "clefBottomDiatonic", ScoreNoteEvent.CLEF_TREBLE,
                "crossStaffBeam", false,
                "leadingRestBeats", .5f));
    }

    private static void assertCopy(
            ScoreNoteEvent source, ScoreNoteEvent copy, Map<String, Object> changes)
            throws Exception {
        Map<String, Object> expected = values(source);
        expected.putAll(changes);
        assertEquals(expected, values(copy));
    }
}
