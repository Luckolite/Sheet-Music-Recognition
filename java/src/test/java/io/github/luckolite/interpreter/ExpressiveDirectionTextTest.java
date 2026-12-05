// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static io.github.luckolite.interpreter.ScoreExpressiveEvent.*;

public class ExpressiveDirectionTextTest {

    @Test
    public void staffStripDirectionsSurviveWithoutDuplicatingAlreadyReadWords() {
        var word = new PlayingTechniqueDetector.Word("sf", .2f, .5f, .24f, .57f);
        var already = new PlayingTechniqueDetector.Word("fz", .4f, .5f, .44f, .57f);
        var plain = new PlayingTechniqueDetector.Word("f", .5f, .5f, .54f, .57f);
        var prose = new PlayingTechniqueDetector.Word("ethereal", .7f, .5f, .84f, .57f);
        var output = new ArrayList<>(List.of(already));
        ExpressiveDirectionText.appendStaffStripWords(output, List.of(word, already, plain, prose));
        assertEquals(List.of(already, word), output);
    }


    @Test
    public void retainsStandalonePrintedEspressAbbreviation() {
        for (String caption : List.of("espress", "Espress.", "ESPRESS")) {
            var direction = one(caption, Kind.UNRESOLVED_DIRECTION);
            assertEquals(caption, direction.printedText());
        }
        assertTrue(ExpressiveDirectionText.parse("espress coffee").isEmpty());
        assertTrue(ExpressiveDirectionText.parse("espressing").isEmpty());
        assertTrue(ExpressiveDirectionText.parse("espresso").isEmpty());
    }

    @Test
    public void acceptsWholeSlowerAndThePrintedRallantandoSpelling() {
        assertEquals("slower", one("Slower", Kind.RITENUTO).qualifierText());
        one("rallantando", Kind.RALLENTANDO);
        assertTrue(ExpressiveDirectionText.parse("a slower melody").isEmpty());
    }

    @Test
    public void normalizesPrintedReturnsWithASeparateDynamicOrFasterQualifier() {
        assertEquals("", one("p atempo", Kind.A_TEMPO).qualifierText());
        for (String text : List.of("a tempo ma più mosso", "a tempo ma pi� mosso"))
            assertEquals("ma piu mosso", one(text, Kind.A_TEMPO).qualifierText());
    }

    private ExpressiveDirectionText.Direction one(String text, Kind kind) {
        var values = ExpressiveDirectionText.parse(text);
        assertEquals(1, values.size());
        var value = values.get(0);
        assertEquals(kind, value.kind());
        assertEquals(text, value.printedText());
        return value;
    }

    @Test
    public void completeBowCaptionsPreservePrintedTextWithoutAssigningPlayback() {
        for (String text : List.of("M. staccato volant", "Sp. Staccato", "G.B. portato",
                "Détaché", "Martelé", "segue")) {
            assertTrue(ExpressiveDirectionText.isBowCaption(text));
            assertEquals(Strength.UNSPECIFIED, one(text, Kind.UNRESOLVED_DIRECTION).strength());
        }
        for (String text : List.of("please segue to the next section", "G.B.", "not staccato")) {
            assertFalse(ExpressiveDirectionText.isBowCaption(text));
            assertTrue(ExpressiveDirectionText.parse(text).isEmpty());
        }
    }

    @Test
    public void gradualAndImmediateSlowingStayDifferent() {
        one("rit.", Kind.RITARDANDO);
        one("Rallentando", Kind.RALLENTANDO);
        one("riten.", Kind.RITENUTO);
    }

    @Test
    public void negatedTempoPhrasesRetainEvidenceWithoutOppositeAction() {
        for (String text :
                List.of(
                        "senza rall.",
                        "no rit.",
                        "non ritardando",
                        "without slowing, no rallentando",
                        "not accelerando",
                        "senza molto rall.",
                        "no poco rit.",
                        "without a poco a poco accelerando")) {
            var value = one(text, Kind.UNRESOLVED_DIRECTION);
            assertEquals(Strength.UNSPECIFIED, value.strength());
            assertFalse(value.qualifierText().isBlank());
        }
        one("senza pedale", Kind.PEDAL_UP);
    }

    @Test
    public void independentNegatedModifiersDoNotNegateTheTempoAction() {
        one("non legato, ritardando", Kind.RITARDANDO);
        one("rit. non troppo", Kind.RITARDANDO);
        one("rall. non legato", Kind.RALLENTANDO);
        var compound = ExpressiveDirectionText.parse("molto rall. senza pedale");
        assertEquals(
                Set.of(Kind.RALLENTANDO, Kind.PEDAL_UP),
                compound.stream()
                        .map(ExpressiveDirectionText.Direction::kind)
                        .collect(java.util.stream.Collectors.toSet()));
        var tempo =
                compound.stream()
                        .filter(value -> value.kind() == Kind.RALLENTANDO)
                        .findFirst()
                        .orElseThrow();
        assertEquals(Strength.MOLTO, tempo.strength());
        assertEquals("senza pedale", tempo.qualifierText().replace("molto", "").trim());
    }

    @Test
    public void negationBelongsToEachMatchedActionInCompoundDirections() {
        var faster = ExpressiveDirectionText.parse("senza rall. e accel.");
        assertEquals(
                Set.of(Kind.UNRESOLVED_DIRECTION, Kind.ACCELERANDO),
                faster.stream()
                        .map(ExpressiveDirectionText.Direction::kind)
                        .collect(java.util.stream.Collectors.toSet()));
        var slower = ExpressiveDirectionText.parse("rit. senza accelerando");
        assertEquals(
                Set.of(Kind.RITARDANDO, Kind.UNRESOLVED_DIRECTION),
                slower.stream()
                        .map(ExpressiveDirectionText.Direction::kind)
                        .collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    public void strengthWorksBeforeAndAfterTheMark() {
        assertEquals(Strength.MOLTO, one("molto rall.", Kind.RALLENTANDO).strength());
        assertEquals(Strength.MOLTO, one("rall. molto", Kind.RALLENTANDO).strength());
        assertEquals(Strength.POCO, one("poco rit.", Kind.RITARDANDO).strength());
    }

    @Test
    public void restorationRetainsItsFasterQualifierAndRawAccents() {
        var value = one("a tempo (più presto)", Kind.A_TEMPO);
        assertTrue(value.qualifierText().contains("piu presto"));
        one("Tempo I", Kind.TEMPO_PRIMO);
        one("L’istesso tempo", Kind.SAME_TEMPO);
    }

    @Test
    public void compoundCrescendoAndSlowingShareFullPrintedEvidence() {
        String phrase = "crescendo e rall. a poco a poco";
        var values = ExpressiveDirectionText.parse(phrase);
        assertEquals(
                Set.of(Kind.CRESCENDO, Kind.RALLENTANDO),
                values.stream()
                        .map(ExpressiveDirectionText.Direction::kind)
                        .collect(java.util.stream.Collectors.toSet()));
        for (var value : values) {
            assertEquals(phrase, value.printedText());
            assertEquals(Strength.UNSPECIFIED, value.strength());
            assertTrue(value.qualifierText().contains("a poco a poco"));
        }
    }

    @Test
    public void attacksAreNotPersistentDynamicLevels() {
        one("sf", Kind.SFORZANDO);
        one("sfz", Kind.SFORZATO);
        one("sfp", Kind.SFORZANDO_PIANO);
    }

    @Test
    public void pedalReleaseIsNotAlsoPedalDown() {
        one("Ped.", Kind.PEDAL_DOWN);
        one("senza pedale", Kind.PEDAL_UP);
        one("senza ped.", Kind.PEDAL_UP);
        one("senza Ped", Kind.PEDAL_UP);
    }

    @Test
    public void progressionWithoutLeadingAIsNotAQuietStrengthModifier() {
        var value = one("poco a poco cresc.", Kind.CRESCENDO);
        assertEquals(Strength.UNSPECIFIED, value.strength());
        assertTrue(value.qualifierText().contains("poco a poco"));
    }

    @Test
    public void verifiedUnsupportedVocabularyRemainsDistinct() {
        one("stringendo sempre", Kind.UNRESOLVED_DIRECTION);
        one("Molto più vivo", Kind.UNRESOLVED_DIRECTION);
    }

    @Test
    public void ordinaryProseAndPrefixLookalikesAreNotMusicalEvents() {
        assertTrue(ExpressiveDirectionText.parse("The artist wrote a beautiful piece").isEmpty());
        assertTrue(ExpressiveDirectionText.parse("riddle saffron pedalboard").isEmpty());
        assertTrue(ExpressiveDirectionText.parse(null).isEmpty());
    }

    @Test
    public void multipleRulesReuseProgressionWithoutLeakingIntoLaterCalls() {
        String plain = "molto rall. e poco cresc. e Ped.";
        var expected =
                List.of(
                        new ExpressiveDirectionText.Direction(
                                Kind.RALLENTANDO,
                                Strength.MOLTO,
                                plain,
                                "molto   e poco cresc. e ped."),
                        new ExpressiveDirectionText.Direction(
                                Kind.CRESCENDO,
                                Strength.POCO,
                                plain,
                                "molto rall. e poco   e ped."),
                        new ExpressiveDirectionText.Direction(
                                Kind.PEDAL_DOWN,
                                Strength.UNSPECIFIED,
                                plain,
                                "molto rall. e poco cresc. e"));
        assertEquals(expected, ExpressiveDirectionText.parse(plain));
        String progression = "molto rall. e poco cresc. a poco a poco";
        assertEquals(
                List.of(
                        new ExpressiveDirectionText.Direction(
                                Kind.RALLENTANDO,
                                Strength.UNSPECIFIED,
                                progression,
                                "molto   e poco cresc. a poco a poco"),
                        new ExpressiveDirectionText.Direction(
                                Kind.CRESCENDO,
                                Strength.UNSPECIFIED,
                                progression,
                                "molto rall. e poco   a poco a poco")),
                ExpressiveDirectionText.parse(progression));
        assertTrue(ExpressiveDirectionText.parse("artist a poco a poco").isEmpty());
        assertTrue(ExpressiveDirectionText.parse(null).isEmpty());
        assertTrue(ExpressiveDirectionText.parse(" \t\n").isEmpty());
        assertEquals(expected, ExpressiveDirectionText.parse(plain));
    }

    @Test
    public void composedAndDecomposedMarksRetainCompleteDirectionsAndPrintedText() {
        for (String printed :
                List.of(
                        "Mólto räll. e póco crésc.",
                        "Mo\u0301lto ra\u0308ll. e po\u0301co cre\u0301sc.")) {
            var values = ExpressiveDirectionText.parse(printed);
            assertEquals(
                    List.of(
                            new ExpressiveDirectionText.Direction(
                                    Kind.RALLENTANDO,
                                    Strength.MOLTO,
                                    printed,
                                    "molto   e poco cresc."),
                            new ExpressiveDirectionText.Direction(
                                    Kind.CRESCENDO, Strength.POCO, printed, "molto rall. e poco")),
                    values);
            for (var value : values) assertSame(printed, value.printedText());
        }
        assertEquals(Strength.POCO, one("poco rall.", Kind.RALLENTANDO).strength());
        assertEquals(Strength.MOLTO, one("molto rall.", Kind.RALLENTANDO).strength());
    }

    @Test
    public void completeHistoricalTempoHeadingsRetainTheirPrintedEvidence() {
        assertEquals("allegro non molto", one("Alleqro nen molto", Kind.TEMPO_MARKING).qualifierText());
        assertEquals("allegro", one("Allegro Soto", Kind.TEMPO_MARKING).qualifierText());
        assertEquals("lento", one("Lento Tutti", Kind.TEMPO_MARKING).qualifierText());
        assertEquals("largo", one("D Largo Interlude", Kind.TEMPO_MARKING).qualifierText());
        assertTrue(ExpressiveDirectionText.parse("the Allegro solo follows").isEmpty());
        assertTrue(ExpressiveDirectionText.parse("Orrido Vento Al Mare").isEmpty());
    }

    @Test
    public void distinguishesAnIsolatedForzandoFromProse() {
        var marks = ExpressiveDirectionText.parse("fz");
        assertEquals(1, marks.size());
        assertEquals(ScoreExpressiveEvent.Kind.SFORZATO, marks.get(0).kind());
        assertEquals("fz", marks.get(0).printedText());
        assertTrue(ExpressiveDirectionText.parse("sample fz label").isEmpty());
    }
}
