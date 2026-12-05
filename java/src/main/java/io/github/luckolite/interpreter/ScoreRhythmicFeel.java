// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.IntPredicate;
import java.util.regex.Pattern;

/** Score-wide eighth-note feel changes anchored to their printed barlines. */
public final class ScoreRhythmicFeel {
    private static final String SOURCE = "printed-eighth-feel";
    private static final String OPENING_SOURCE = "printed-opening-eighth-feel";
    private static final Pattern SWING = Pattern.compile(
            "(?:swing\\s+(?:8ths?|eighths?)(?:\\s+[a-z♩♪♫.]?\\s*=\\s*\\d{2,3})?"
                    + "|rock\\s+swing|(?:back|return)\\s+to\\s+swing)[.!]?");
    // OCR can fuse the opening tempo and engraving equation with the parenthetical caption.
    private static final Pattern MELODY_SHUFFLE = RhythmicFeelSourcePolicy.ALLOW_MELODY_SCOPE ? Pattern.compile(
            "(?:(?:[a-z♩♪♫.]\\s*=\\s*\\d{2,3}\\s*;\\s*[a-z♩♪♫.=\\s]{1,18})?\\s*"
                    + "\\(shuffle\\s+feel\\s+only\\s+on\\s+the\\s+melody\\s+line\\)"
                    + "|shuffle\\s+feel\\s+only\\s+on\\s+the\\s+melody\\s+line)[.!]?") : null;
    private static final Pattern STRAIGHT = Pattern.compile(
            "(?:play\\s+straight|straight\\s+(?:8ths?|eighths?))[.!]?");

    public enum Feel {
        SWING("eighth-feel-v1:swing"),
        STRAIGHT("eighth-feel-v1:straight");

        private final String qualifier;

        Feel(String qualifier) {
            this.qualifier = qualifier;
        }
    }

    private ScoreRhythmicFeel() {}

    private static Feel parse(String printed) {
        if (RhythmicFeelSourcePolicy.ALLOW_MELODY_SCOPE) {
            String text = printed.strip().toLowerCase(Locale.ROOT);
            if (SWING.matcher(text).matches() || MELODY_SHUFFLE.matcher(text).matches()) return Feel.SWING;
            if (STRAIGHT.matcher(text).matches()) return Feel.STRAIGHT;
            return null;
        } else {
            String text = printed.stripLeading();
            if (text.isEmpty()) return null;
            char initial = Character.toLowerCase(text.charAt(0));
            if (initial != 's' && initial != 'r' && initial != 'b' && initial != 'p') return null;
            text = text.stripTrailing().toLowerCase(Locale.ROOT);
            if (initial != 'p' && SWING.matcher(text).matches()) return Feel.SWING;
            if ((initial == 'p' || initial == 's') && STRAIGHT.matcher(text).matches())
                return Feel.STRAIGHT;
            return null;
        }
    }

    private static boolean bareSwing(String printed) {
        return "Swing".equalsIgnoreCase(printed.strip());
    }

    /** Validate the original caption when loading a persisted or projected direction. */
    public static Optional<Feel> read(ScoreExpressiveEvent event) {
        String qualifier;
        if (RhythmicFeelSourcePolicy.ALLOW_MELODY_SCOPE) {
            if (event.kind() != ScoreExpressiveEvent.Kind.UNRESOLVED_DIRECTION
                    || event.start().filter(anchor -> anchor.quarterBeatOffset() == 0).isEmpty())
                return Optional.empty();
        } else {
            qualifier = event.qualifierText();
            if ((!Feel.SWING.qualifier.equals(qualifier) && !Feel.STRAIGHT.qualifier.equals(qualifier))
                    || event.kind() != ScoreExpressiveEvent.Kind.UNRESOLVED_DIRECTION
                    || event.scope() != ScoreExpressiveEvent.Scope.SCORE
                    || event.start().filter(anchor -> anchor.quarterBeatOffset() == 0).isEmpty())
                return Optional.empty();
        }
        for (var evidence : event.evidence()) {
            Feel feel;
            if (OPENING_SOURCE.equals(evidence.sourceId()) && bareSwing(evidence.printedText())) {
                feel = Feel.SWING;
            } else if (SOURCE.equals(evidence.sourceId())) {
                feel = parse(evidence.printedText());
            } else {
                continue;
            }
            if (RhythmicFeelSourcePolicy.ALLOW_MELODY_SCOPE) {
                if (feel == null || !feel.qualifier.equals(event.qualifierText())) continue;
                boolean solo = MELODY_SHUFFLE.matcher(evidence.printedText().strip().toLowerCase(Locale.ROOT)).matches();
                if (solo ? event.scope() == ScoreExpressiveEvent.Scope.PART
                        && event.staffIndex() == 0 && event.staffCount() == 1
                        : event.scope() == ScoreExpressiveEvent.Scope.SCORE) return Optional.of(feel);
            } else {
                if (feel != null && feel.qualifier.equals(qualifier)) return Optional.of(feel);
            }
        }
        return Optional.empty();
    }

    static List<ScoreExpressiveEvent> capture(
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs, int width, int height) {
        TreeMap<Integer, ScoreExpressiveEvent> changes = RhythmicFeelSourcePolicy.ALLOW_MELODY_SCOPE ? new TreeMap<>() : null;
        HashSet<Integer> ambiguous = RhythmicFeelSourcePolicy.ALLOW_MELODY_SCOPE ? new HashSet<>() : null;
        for (var word : words) {
            if (word == null || word.text() == null) continue;
            boolean opening = bareSwing(word.text());
            if (opening && score.firstMeasureNumber() > 1) continue;
            var feel = opening ? Feel.SWING : parse(word.text());
            if (feel == null || word.left() < 0 || word.right() > 1
                    || word.bottom() > 1 || word.top() < 0
                    || !(word.left() < word.right()) || !(word.top() < word.bottom())) continue;
            var binding = opening
                    ? RhythmicFeelBarline.bindOpeningCaption(score.measures(), staffs, words, word, width, height)
                    : RhythmicFeelBarline.bind(score.measures(), staffs, word, width, height);
            if (binding == null || (RhythmicFeelSourcePolicy.ALLOW_MELODY_SCOPE
                    ? ambiguous.contains(binding.measure())
                    : ambiguous != null && ambiguous.contains(binding.measure()))) continue;
            if (!RhythmicFeelSourcePolicy.ALLOW_MELODY_SCOPE && changes == null) changes = new TreeMap<>();
            var staff = binding.staff();
            boolean solo;
            if (RhythmicFeelSourcePolicy.ALLOW_MELODY_SCOPE) {
                solo = MELODY_SHUFFLE.matcher(word.text().strip().toLowerCase(Locale.ROOT)).matches();
                if (solo && staff.count() != 1) continue;
            }
            var event = new ScoreExpressiveEvent(
                    SOURCE + ":" + binding.measure() + ":" + feel.name(),
                    ScoreExpressiveEvent.Kind.UNRESOLVED_DIRECTION,
                    Optional.of(new ScoreAnchor(binding.measure(), 0)), Optional.empty(),
                    RhythmicFeelSourcePolicy.ALLOW_MELODY_SCOPE && solo ? ScoreExpressiveEvent.Scope.PART : ScoreExpressiveEvent.Scope.SCORE,
                    staff.index(), staff.count(),
                    Optional.empty(), ScoreExpressiveEvent.Strength.UNSPECIFIED, feel.qualifier,
                    List.of(new ScoreExpressiveEvent.Evidence(
                            opening ? OPENING_SOURCE : SOURCE, 0, word.left(),
                            staff.index(), staff.count(), word.text())));
            var previous = changes.putIfAbsent(binding.measure(), event);
            if (previous != null && !previous.qualifierText().equals(event.qualifierText())) {
                changes.remove(binding.measure());
                if (!RhythmicFeelSourcePolicy.ALLOW_MELODY_SCOPE && ambiguous == null) ambiguous = new HashSet<>();
                ambiguous.add(binding.measure());
            }
        }
        return !RhythmicFeelSourcePolicy.ALLOW_MELODY_SCOPE && changes == null ? List.of() : List.copyOf(changes.values());
    }

    public static boolean hasSwing(List<ScoreExpressiveEvent> expressions) {
        for (var event : expressions)
            if (Feel.SWING.qualifier.equals(event.qualifierText())
                    && read(event).orElse(null) == Feel.SWING) return true;
        return false;
    }

    public record Interval(double start, double end) {}

    private record Change(Feel feel, boolean solo) {
        Change merge(Change other) {
            if (feel != other.feel) return new Change(Feel.STRAIGHT, false);
            return new Change(feel, solo && other.solo);
        }
    }

    private record Pulse(int measure, int staff, int index) {}

    private static final class Pair {
        final ArrayList<ScoreNavigationNoteProjection.SourceNote> downbeat = new ArrayList<>();
        final ArrayList<ScoreNavigationNoteProjection.SourceNote> offbeat = new ArrayList<>();
        boolean downbeatRest;
        boolean offbeatRest;
    }

    /** Realize written pairs on a 2:1 grid while keeping the quarter-beat boundaries. */
    public static Map<Integer, Interval> swingPairs(
            List<ScoreNavigationNoteProjection.SourceNote> sounding, List<ScoreNoteEvent> written,
            ScoreMeterMap meter, List<ScoreExpressiveEvent> expressions) {
        return swingPairs(sounding, written, meter, expressions, RhythmicFeelSourcePolicy.ALLOW_MELODY_SCOPE ? null : ignored -> true);
    }

    public static Map<Integer, Interval> swingPairs(
            List<ScoreNavigationNoteProjection.SourceNote> sounding, List<ScoreNoteEvent> written,
            ScoreMeterMap meter, List<ScoreExpressiveEvent> expressions, IntPredicate eligible) {
        TreeMap<Integer, Change> scoped;
        TreeMap<Integer, Feel> changes;
        if (RhythmicFeelSourcePolicy.ALLOW_MELODY_SCOPE) {
            scoped = new TreeMap<Integer, Change>();
            for (var event : expressions)
                read(event).ifPresent(feel -> scoped.merge(event.start().orElseThrow().measureIndex(),
                        new Change(feel, event.scope() == ScoreExpressiveEvent.Scope.PART), Change::merge));
            if (scoped.values().stream().noneMatch(change -> change.feel() == Feel.SWING)) return Map.of();
        } else {
            changes = null;
            for (var event : expressions) {
                var feel = read(event);
                if (feel.isEmpty()) continue;
                if (changes == null) changes = new TreeMap<>();
                changes.merge(event.start().orElseThrow().measureIndex(), feel.orElseThrow(),
                        (old, next) -> old == next ? old : Feel.STRAIGHT);
            }
            if (changes == null || !changes.containsValue(Feel.SWING)) return Map.of();
        }
        var pulses = new HashMap<Pulse, Pair>();
        for (var sound : sounding) {
            var note = written.get(sound.sourceIndex());
            if (RhythmicFeelSourcePolicy.ALLOW_MELODY_SCOPE) {
                var feel = scoped.floorEntry(note.measureIndex());
                if (feel == null || feel.getValue().feel() != Feel.SWING || note.tupletDivisor() != 1
                        || feel.getValue().solo() && (note.staffIndex() != 0 || note.staffCount() != 1)
                        || note.tiedFromPrevious() || note.boundaryTies() != 0
                        || (note.articulations() & NoteOrnament.GRACE) != 0) continue;
            } else {
                var feel = changes.floorEntry(note.measureIndex());
                if (feel == null || feel.getValue() != Feel.SWING || !eligible.test(sound.sourceIndex())
                        || note.tupletDivisor() != 1
                        || note.tiedFromPrevious() || note.boundaryTies() != 0
                        || (note.articulations() & NoteOrnament.GRACE) != 0) continue;
            }
            double barStart = meter.startBeat(note.measureIndex());
            double barLength = meter.beatsInMeasure(note.measureIndex());
            double start = sound.startBeat() - barStart, end = sound.endBeat() - barStart;
            if (near(note.leadingRestBeats(), .5)) addRest(pulses, note, start - .5, barLength);
            if (near(note.followingRestBeats(), .5)) addRest(pulses, note, end, barLength);
            if (note.augmentationDots() == 0 && near(end - start, .5)) {
                int half = halfBeat(start, barLength);
                if (half >= 0) {
                    var pair = pairAt(pulses, note, half);
                    (half % 2 == 0 ? pair.downbeat : pair.offbeat).add(sound);
                }
            }
        }
        var adjusted = new HashMap<Integer, Interval>();
        for (var entry : pulses.entrySet()) {
            var pair = entry.getValue();
            if (pair.downbeat.isEmpty() && !pair.downbeatRest
                    || pair.offbeat.isEmpty() && !pair.offbeatRest) continue;
            var pulse = entry.getKey();
            double offbeat = meter.startBeat(pulse.measure()) + pulse.index() + 2d / 3;
            for (var note : pair.downbeat)
                adjusted.put(note.sourceIndex(), new Interval(note.startBeat(), offbeat));
            for (var note : pair.offbeat)
                adjusted.put(note.sourceIndex(), new Interval(offbeat, note.endBeat()));
        }
        return Map.copyOf(adjusted);
    }

    private static Pair pairAt(Map<Pulse, Pair> pulses, ScoreNoteEvent note, int half) {
        var pulse = new Pulse(note.measureIndex(), note.staffIndex(), half / 2);
        return pulses.computeIfAbsent(pulse, ignored -> new Pair());
    }

    private static void addRest(
            Map<Pulse, Pair> pulses, ScoreNoteEvent note, double start, double barLength) {
        int half = halfBeat(start, barLength);
        if (half < 0) return;
        var pair = pairAt(pulses, note, half);
        if (half % 2 == 0) pair.downbeatRest = true;
        else pair.offbeatRest = true;
    }

    private static int halfBeat(double start, double barLength) {
        int half = (int) Math.round(start * 2);
        return half >= 0 && near(start, half * .5) && half / 2 + 1 <= barLength + 1e-6
                ? half : -1;
    }

    private static boolean near(double first, double second) {
        return Math.abs(first - second) <= 1e-6;
    }
}
