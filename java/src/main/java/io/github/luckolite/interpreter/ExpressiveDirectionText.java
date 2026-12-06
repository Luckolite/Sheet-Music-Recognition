// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;
import static io.github.luckolite.interpreter.ScoreExpressiveEvent.*;

/** Text semantics only: no guessed BPM, duration, staff ownership or engraving-to-beat conversion. */
public final class ExpressiveDirectionText {
    public record Direction(
            Kind kind, Strength strength, String printedText, String qualifierText) {}

    private record Rule(Kind kind, Pattern pattern) {}

    private static Rule rule(Kind kind, String expression) {
        return new Rule(kind, Pattern.compile("(?<![a-z])(?:" + expression + ")(?![a-z])"));
    }

    private static final Rule PEDAL_RING =
            rule(Kind.UNRESOLVED_DIRECTION, "^\\s*let\\s+(?:the\\s+)?pedal\\s+ring[.!]?\\s*$");
    private static final Rule PEDAL_RELEASE = rule(Kind.PEDAL_UP, "senza\\s+(?:pedale|ped\\.?)");
    private static final Pattern PROGRESSION = Pattern.compile("\\b(?:a\\s+)?poco\\s+a\\s+poco\\b");
    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern LEADING_STRENGTH = Pattern.compile("\\b(poco|molto)\\s*$");
    private static final Pattern TRAILING_STRENGTH = Pattern.compile("^\\s*(poco|molto)\\b");
    private static final String NEGATION_WORD = "(?:no|non|not|senza|without)";
    private static final String TEMPO_MODIFIER =
            "(?:(?:a\\s+)?poco\\s+a\\s+poco|poco|molto|sempre)";
    private static final Pattern NEGATION_PREFIX =
            Pattern.compile("\\b" + NEGATION_WORD + "\\s+(?:" + TEMPO_MODIFIER + "\\s+)*$");
    private static final Pattern BARE_NEGATION_QUALIFIER =
            Pattern.compile(
                    "\\s*" + NEGATION_WORD + "(?:\\s+" + TEMPO_MODIFIER + ")*[\\s.,;:()!]*");
    private static final String BOW_CAPTION = "^\\s*(?:segue|(?:(?:m|sp|fr|g\\.\\s*b|h\\.\\s*b)\\.?\\s+)?(?:staccato(?:\\s+volant)?|portato|spiccato|detache|martele))[.!]?\\s*$";
    private static final Pattern BOW_CAPTION_PATTERN = Pattern.compile(BOW_CAPTION);
    private static final String SHORT_BOW_CAPTION = "^\\s*(?:sp\\.|fr\\.|m\\.|[gh]\\.\\s*b\\.)\\s*$";
    private static final Pattern SHORT_BOW_CAPTION_PATTERN = Pattern.compile(SHORT_BOW_CAPTION);
    static final String FASTER_RESTORATION = "ma piu mosso";
    static final String SECTION_SLOWER = "slower";
    static final String SECTION_MOSSO = "mosso";
    static final String SECTION_QUICKLY = "quickly";
    private static final Pattern MODERATED_ALLEGRO = Pattern.compile("alle[gq]ro n[oe]n molto");
    private static final Pattern TEMPO_PART_CAPTION = Pattern.compile(
            "([a-z]+) (?:solo|soto|tutti|iutti)");
    private static final Pattern REHEARSAL_TEMPO_CAPTION = Pattern.compile(
            "^[A-Z] +([A-Z][a-z]+) +[A-Z][a-z].*$");
    private static final Set<String> TEMPO_MARKINGS = Set.of(
            "adagiosissimo", "molto adagio", "largo", "lento", "adagio", "andante",
            "allegro", "presto", "prestissimo");
    private static final Pattern TRAILING_CAPTION_PUNCTUATION = Pattern.compile("[.!]$");
    private static final Pattern RESTORATION_CAPTION = Pattern.compile(
            "(?:(?:ppp|pp|p|mp|mf|f|ff|fff)\\s+)?a\\s*tempo"
                    + "(\\s+ma\\s+pi[u�]\\s+mosso)?[.!]?");


    private static final List<Rule> RULES =
            List.of(
                    rule(Kind.RITARDANDO, "ritardando|ritard\\.?|rit\\.?"),
                    rule(Kind.RALLENTANDO, "rall[ea]ntando|rallent\\.?|rall\\.?"),
                    rule(Kind.RITENUTO, "ritenuto|riten\\.?|rite\\.?"),
                    rule(Kind.ACCELERANDO, "accelerando|accel\\.?|gradually\\s+faster"),
                    rule(Kind.A_TEMPO, "a\\s+tempo"),
                    rule(Kind.TEMPO_PRIMO, "tempo\\s+(?:primo|i)"),
                    rule(Kind.SAME_TEMPO, "l\\s*['’]?\\s*istesso\\s+tempo|istesso\\s+tempo"),
                    rule(Kind.CRESCENDO, "crescendo|cresc\\.?"),
                    rule(Kind.DIMINUENDO, "diminuendo|dimin\\.?|dim\\.?|decrescendo|decresc\\.?"),
                    rule(Kind.SFORZANDO_PIANO, "sfp"),
                    rule(Kind.SFORZATO, "sfz|sforzato|^\\s*fz\\s*$"),
                    rule(Kind.SFORZANDO, "sf|sforzando"),
                    rule(Kind.BREATH, "breath(?:\\s+mark)?"),
                    rule(Kind.CAESURA, "caesura"),
                    rule(Kind.PEDAL_DOWN, "ped\\.?|pedale"),
                    PEDAL_RELEASE,
                    PEDAL_RING,
                    rule(Kind.UNRESOLVED_DIRECTION, BOW_CAPTION),
                    rule(Kind.UNRESOLVED_DIRECTION, "^\\s*espress[.!]?\\s*$"),
                    rule(Kind.UNRESOLVED_DIRECTION,
                            "^\\s*(?:" + EnglishCharacterOcrContext.INTENSITY + ")[.!]?\\s*$"),
                    rule(
                            Kind.UNRESOLVED_DIRECTION,
                            "stringendo(?:\\s+sempre)?|(?:molto\\s+)?piu\\s+vivo"
                                    + "|^\\s*(?:[mpf]{1,3}\\s+)?faster\\s*[-.!]*\\s*$"
                                    + "|scherzando|agitato|festoso|espressivo|dolce(?:\\s+e\\s+cantabile)?"
                                    + "|cantabile|con\\s+(?:brio|fuoco|anima)|tranquillo|grazioso"
                                    + "|sostenut[oaie](?=[.!]?\\s*$)"
                                    + "|^\\s*(?:vib\\.?|vibrato)(?:\\s*\\(abrupt\\s+cut[- ]off\\))?\\s*$"
                                    + "|^\\s*(?:(?:ppp|pp|p|mp|mf|fff|ff|f)\\s+)?"
                                    + "(?:(?:molto|poco|sempre)\\s+)?legato[.!]?\\s*$"
                                    // English character directions need the complete OCR line;
                                    // never a prose substring.
                                    + "|^\\s*(?:ad\\s+libitum|with\\s+power|delicately|sweetly|flowing|triumphantly|ethereal|with\\s+(?:driving\\s+intensity|liberation)|like\\s+an\\s+echo)[.!]?\\s*$"
                                    + "|giocoso|maestoso|appassionato|leggiero|free\\s+time|^\\s*(?:freely|gently)(?:\\s*(?:,|and)\\s*(?:freely|gently))*[.!]?\\s*$"));

    private ExpressiveDirectionText() {}

    /** Keep staff-strip direction reads for expressive binding as well as articulation. */
    static void appendStaffStripWords(List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Word> acquired) {
        for (var word : acquired)
            if (staffStripDirection(word) && !words.contains(word)) words.add(word);
    }

    static boolean staffStripDirection(PlayingTechniqueDetector.Word word) {
        return EnglishCharacterOcrContext.admitted(word) && !parse(word.text()).isEmpty();
    }


    static boolean isBowCaption(String text) {
        return text != null && BOW_CAPTION_PATTERN.matcher(normalized(text)).matches();
    }

    static boolean isShortBowCaption(String text) {
        return text != null && SHORT_BOW_CAPTION_PATTERN.matcher(normalized(text)).matches();
    }

    static boolean pedalRingCaption(String printed) {
        return printed != null
                && PEDAL_RING.pattern().matcher(printed.toLowerCase(Locale.ROOT)).matches();
    }

    /** Cached positive kinds still need the original text's action-specific negation guard. */
    static boolean hasTempoNegation(ScoreExpressiveEvent event) {
        if (!changingTempo(event.kind())) return false;
        for (var evidence : event.evidence())
            if (negatesTempo(event.kind(), normalized(evidence.printedText()))) return true;
        String qualifier = normalized(event.qualifierText());
        return BARE_NEGATION_QUALIFIER.matcher(qualifier).matches()
                || negatesTempo(event.kind(), qualifier);
    }

    private static boolean negatesTempo(Kind kind, String text) {
        for (var rule : RULES) {
            if (rule.kind() != kind) continue;
            var match = rule.pattern().matcher(text);
            while (match.find())
                if (NEGATION_PREFIX.matcher(text.substring(0, match.start())).find()) return true;
        }
        return false;
    }

    private static String normalized(String printed) {
        return COMBINING_MARKS.matcher(Normalizer.normalize(printed, Normalizer.Form.NFD))
                .replaceAll("").toLowerCase(Locale.ROOT).replace('’', '\'');
    }

    static boolean changingTempo(Kind kind) {
        return kind == Kind.RITARDANDO || kind == Kind.RALLENTANDO
                || kind == Kind.RITENUTO || kind == Kind.ACCELERANDO;
    }

    public static List<Direction> parse(String printed) {
        if (printed == null || printed.isBlank()) return List.of();
        String normalized = normalized(printed);
        String caption = normalized.strip();
        var restoration = restorationCaption(printed, caption);
        if (restoration != null) return List.of(restoration);
        var sectional = sectionalTempoCaption(printed, caption);
        if (sectional != null) return List.of(sectional);
        if (SuddenDynamicText.parse(printed).isPresent())
            return List.of(
                    new Direction(Kind.UNRESOLVED_DIRECTION, Strength.UNSPECIFIED, printed, ""));
        var result = new ArrayList<Direction>();
        int progression = -1;
        for (var rule : RULES) {
            var match = rule.pattern().matcher(normalized);
            if (!match.find()) continue;
            if (rule.kind() == Kind.PEDAL_DOWN
                    && PEDAL_RELEASE.pattern().matcher(normalized).find()) continue;
            String before = normalized.substring(0, match.start()),
                    after = normalized.substring(match.end());
            // a poco a poco describes progression; its raw phrase remains available to policy.
            Strength strength = Strength.UNSPECIFIED;
            if (progression < 0) progression = PROGRESSION.matcher(normalized).find() ? 1 : 0;
            if (progression == 0) {
                var leading = LEADING_STRENGTH.matcher(before);
                var trailing = TRAILING_STRENGTH.matcher(after);
                String modifier =
                        leading.find()
                                ? leading.group(1)
                                : trailing.find() ? trailing.group(1) : "";
                strength =
                        modifier.equals("poco")
                                ? Strength.POCO
                                : modifier.equals("molto") ? Strength.MOLTO : Strength.UNSPECIFIED;
            }
            // Keep the complete compound phrase rather than losing modifiers during tokenization.
            String qualifiers = (before + " " + after).trim();
            Kind kind = rule.kind();
            if (changingTempo(kind) && NEGATION_PREFIX.matcher(before).find()) {
                // Negation must govern this action, rather than an independent pedal or
                // articulation modifier elsewhere in the complete phrase.
                kind = Kind.UNRESOLVED_DIRECTION;
                strength = Strength.UNSPECIFIED;
            }
            if (kind != Kind.UNRESOLVED_DIRECTION
                    || result.stream().noneMatch(value -> value.kind() == Kind.UNRESOLVED_DIRECTION))
                result.add(new Direction(kind, strength, printed, qualifiers));
        }
        MetricModulationText.parse(printed)
                .ifPresent(
                        pulses ->
                                result.add(
                                        new Direction(
                                                Kind.METRIC_MODULATION,
                                                Strength.UNSPECIFIED,
                                                printed,
                                                pulses.encode())));
        return List.copyOf(result);
    }

    static Direction restorationCaption(String printed) {
        return printed == null ? null : restorationCaption(printed, normalized(printed).strip());
    }

    private static Direction restorationCaption(String printed, String caption) {
        var match = RESTORATION_CAPTION.matcher(caption);
        if (!match.matches()) return null;
        return new Direction(Kind.A_TEMPO, Strength.UNSPECIFIED, printed,
                match.group(1) == null ? "" : FASTER_RESTORATION);
    }

    static String rehearsalTempoLabel(String printed) {
        if (printed == null || printed.length() > 160) return null;
        var match = REHEARSAL_TEMPO_CAPTION.matcher(printed.strip());
        if (!match.matches()) return null;
        String tempo = normalized(match.group(1));
        return TEMPO_MARKINGS.contains(tempo) ? tempo : null;
    }

    static boolean tempoPartCaption(String printed) {
        return printed != null && TEMPO_PART_CAPTION
                .matcher(stripCaptionPunctuation(normalized(printed).strip())).matches();
    }

    static Direction sectionalTempoCaption(String printed) {
        return printed == null ? null : sectionalTempoCaption(printed, normalized(printed).strip());
    }

    private static String stripCaptionPunctuation(String caption) {
        return TRAILING_CAPTION_PUNCTUATION.matcher(caption).replaceFirst("");
    }

    private static Direction sectionalTempoCaption(String printed, String caption) {
        String label = stripCaptionPunctuation(caption);
        if (MODERATED_ALLEGRO.matcher(label).matches()) label = "allegro non molto";
        else {
            var part = TEMPO_PART_CAPTION.matcher(label);
            if (part.matches()) label = part.group(1);
        }
        if (TEMPO_MARKINGS.contains(label) || label.equals("allegro non molto"))
            return new Direction(Kind.TEMPO_MARKING, Strength.UNSPECIFIED, printed, label);
        if (caption.equals("mosso") || caption.equals("mosso.") || caption.equals("mosso!"))
            return new Direction(Kind.A_TEMPO, Strength.UNSPECIFIED, printed, SECTION_MOSSO);
        if (label.equals(SECTION_QUICKLY))
            return new Direction(Kind.A_TEMPO, Strength.UNSPECIFIED, printed, SECTION_QUICKLY);
        if (label.equals("slightly slower"))
            return new Direction(Kind.RITENUTO, Strength.POCO, printed, SECTION_SLOWER);
        if (!label.equals("slower")) {
            String rehearsal = rehearsalTempoLabel(printed);
            return rehearsal == null ? null
                    : new Direction(Kind.TEMPO_MARKING, Strength.UNSPECIFIED, printed, rehearsal);
        }
        return new Direction(Kind.RITENUTO, Strength.UNSPECIFIED, printed, SECTION_SLOWER);
    }
}
