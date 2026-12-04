// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Anchors explicit navigation words and already-verified glyphs to printed bar boundaries. */
final class ScoreNavigationDetector {
    private static final Pattern NAVIGATION_SEPARATORS = Pattern.compile("[\\s.,:;]");
    private static final Pattern PUNCTUATED_DA_CAPO = Pattern.compile("(?i)d\\s*\\.\\s*c\\s*\\.?");
    private static final Pattern TRAILING_CODA_ARTIFACT = Pattern.compile("\\s*(?:[1-9][0-9]*\\.|[-–—φΦ𝄌])$");

    private static final Pattern NUMBERED_CODA =
            Pattern.compile("^(.*\\bcoda)\\s+([1-9][0-9]?)(?:\\s*𝄌){0,2}$",
                    Pattern.CASE_INSENSITIVE);

    private static final Pattern RETURN_REPEAT_INSTRUCTION =
            Pattern.compile("\\(\\s*(with|without)\\s+repeats?\\s*\\)");

    record Glyph(ScorePlaybackDirection.Kind kind, float centerX, float top, float bottom) {}

    private record Phrase(
            ScorePlaybackDirection.Kind kind, float left, float right, float top, float bottom,
            String codaNumber, String printedText) {
        Phrase(ScorePlaybackDirection.Kind kind, float left, float right, float top, float bottom) {
            this(kind, left, right, top, bottom, "", "");
        }

        boolean numbered() {
            return !codaNumber.isEmpty();
        }

        ScorePlaybackDirection direction(int boundary, int width, int height) {
            if (!numbered()) return new ScorePlaybackDirection(boundary, kind);
            String destination = "printed-coda:" + codaNumber;
            String id = kind == ScorePlaybackDirection.Kind.CODA ? destination
                    : "printed-coda-command:" + kind.wireId() + ":" + codaNumber + ":" + boundary
                            + ":" + Math.round(left * width) + ":" + Math.round(top * height);
            return new ScorePlaybackDirection(boundary, kind, new ScorePlaybackDirection.Details(
                    0, id, kind == ScorePlaybackDirection.Kind.TO_CODA ? destination : "",
                    kind.jump() ? destination : "", "", 2, List.of(), java.util.Optional.empty(),
                    ScorePlaybackDirection.AfterJumpRepeats.DEFAULT, printedText, List.of()));
        }

        Glyph glyph() {
            return new Glyph(kind, (left + right) * .5f, top, bottom);
        }
    }


    private static ScorePlaybackDirection withReturnRepeatInstruction(
            ScorePlaybackDirection direction, Phrase phrase, List<PlayingTechniqueDetector.Word> words,
            PlayingTechniqueDetector.Staff staff, int width, int height) {
        if (phrase == null || !direction.kind().jump()) return direction;
        float lineHeight = (phrase.bottom() - phrase.top()) * height;
        float phraseWidth = (phrase.right() - phrase.left()) * width;
        if (lineHeight <= 0 || phraseWidth <= 0) return direction;
        PlayingTechniqueDetector.Word qualifier = null;
        ScorePlaybackDirection.AfterJumpRepeats policy = ScorePlaybackDirection.AfterJumpRepeats.DEFAULT;
        for (var word : words) {
            var text = word.text().strip().toLowerCase(Locale.ROOT);
            var match = RETURN_REPEAT_INSTRUCTION.matcher(text);
            if (!match.matches()) continue;
            float wordHeight = (word.bottom() - word.top()) * height;
            float wordWidth = (word.right() - word.left()) * width;
            float lineGap = (word.top() - phrase.bottom()) * height;
            float horizontalOverlap = (Math.min(phrase.right(), word.right())
                    - Math.max(phrase.left(), word.left())) * width;
            if (lineGap < -.30f * lineHeight || lineGap > .75f * lineHeight
                    || wordHeight < .55f * lineHeight || wordHeight > 1.6f * lineHeight
                    || horizontalOverlap < .72f * Math.min(phraseWidth, wordWidth)
                    || word.bottom() * height > staff.top() + .25f * staff.gap()) continue;
            if (qualifier != null && !qualifier.equals(word)) return direction;
            qualifier = word;
            policy = match.group(1).equals("with") ? ScorePlaybackDirection.AfterJumpRepeats.PLAY
                    : ScorePlaybackDirection.AfterJumpRepeats.SKIP;
        }
        if (qualifier == null) return direction;
        var details = direction.details();
        String id = details.eventId().isEmpty()
                ? "printed-return-repeat:" + direction.kind().wireId() + ":" + direction.measureBoundary()
                        + ":" + Math.round(phrase.left() * width) + ":" + Math.round(phrase.top() * height)
                : details.eventId();
        return new ScorePlaybackDirection(direction.measureBoundary(), direction.kind(),
                new ScorePlaybackDirection.Details(details.quarterBeatOffset(), id,
                        details.targetId(), details.codaTargetId(), details.repeatGroupId(),
                        details.totalPlays(), details.passes(), details.end(), policy,
                        phrase.printedText().strip() + " " + qualifier.text().strip(), details.evidence()));
    }

    private record PairedCoda(Glyph glyph, int boundary, PlayingTechniqueDetector.Staff staff) {}

    private ScoreNavigationDetector() {}

    static ScorePlaybackDirection.Kind kind(String text) {
        if (text == null) return null;
        if (NavigationEvidencePolicy.EXTENDED_PRINTED_DIRECTIONS) {
            var matcher = NUMBERED_CODA.matcher(text.strip());
            if (matcher.matches()) return numberedCodaKind(matcher.group(1));
        }
        return plainKind(text);
    }

    private static ScorePlaybackDirection.Kind plainKind(String text) {
        if (text == null) return null;
        String trimmed = text.trim();
        if (trimmed.equals("𝄋")) return ScorePlaybackDirection.Kind.SEGNO;
        if (trimmed.equals("𝄌")) return ScorePlaybackDirection.Kind.CODA;
        String clean = navigationText(text.toLowerCase(Locale.ROOT));
        return switch (clean) {
            case "dsalcoda", "dalsegnoalcoda" -> ScorePlaybackDirection.Kind.DAL_SEGNO_AL_CODA;
            case "dc", "dacapo" -> ScorePlaybackDirection.Kind.DA_CAPO;
            case "ds", "dalsegno" -> ScorePlaybackDirection.Kind.DAL_SEGNO;
            case "dcalfine", "dacapoalfine" -> ScorePlaybackDirection.Kind.DA_CAPO_AL_FINE;
            case "dsalfine", "dalsegnoalfine" -> ScorePlaybackDirection.Kind.DAL_SEGNO_AL_FINE;
            case "dcalcoda", "dacapoalcoda" -> ScorePlaybackDirection.Kind.DA_CAPO_AL_CODA;
            case "fine" -> ScorePlaybackDirection.Kind.FINE;
            case "tocoda" -> ScorePlaybackDirection.Kind.TO_CODA;
            case "coda" -> ScorePlaybackDirection.Kind.CODA;
            case "segno" -> ScorePlaybackDirection.Kind.SEGNO;
            default -> null;
        };
    }

    private static String navigationText(String text) {
        int first = 0;
        while (first < text.length()) {
            char c = text.charAt(first);
            // Keep the runtime's existing regex rules for Unicode whitespace.
            if (c > 127) return NAVIGATION_SEPARATORS.matcher(text).replaceAll("");
            if (navigationSeparator(c)) break;
            first++;
        }
        if (first == text.length()) return text;
        var clean = new StringBuilder(text.length()).append(text, 0, first);
        for (int i = first + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c > 127) return NAVIGATION_SEPARATORS.matcher(text).replaceAll("");
            if (!navigationSeparator(c)) clean.append(c);
        }
        return clean.toString();
    }

    private static boolean navigationSeparator(char c) {
        return c == ' ' || c >= '\t' && c <= '\r' || c == '.' || c == ',' || c == ':' || c == ';';
    }

    private static Phrase phrase(String text, float left, float right, float top, float bottom) {
        if (NavigationEvidencePolicy.EXTENDED_PRINTED_DIRECTIONS) {
            var matcher = NUMBERED_CODA.matcher(text.strip());
            if (matcher.matches()) {
                var named = numberedCodaKind(matcher.group(1));
                if (named != null)
                    return new Phrase(named, left, right, top, bottom, matcher.group(2), text.strip());
            }
        }
        var plain = plainKind(text);
        return plain == null ? null : new Phrase(plain, left, right, top, bottom, "",
                NavigationEvidencePolicy.EXTENDED_PRINTED_DIRECTIONS ? text.strip() : "");
    }

    private static ScorePlaybackDirection.Kind numberedCodaKind(String prefix) {
        var kind = plainKind(prefix.replace("𝄋", ""));
        return kind == ScorePlaybackDirection.Kind.TO_CODA || kind == ScorePlaybackDirection.Kind.CODA
                || kind == ScorePlaybackDirection.Kind.DAL_SEGNO_AL_CODA
                || kind == ScorePlaybackDirection.Kind.DA_CAPO_AL_CODA ? kind : null;
    }

    private static boolean embeddedNumberedSegno(Glyph mark, Phrase phrase, int width, int height) {
        if (!phrase.numbered() || phrase.kind() != ScorePlaybackDirection.Kind.DAL_SEGNO_AL_CODA)
            return false;
        float lineHeight = Math.max(phrase.bottom() - phrase.top(), mark.bottom() - mark.top()) * height;
        float vertical = Math.abs(phrase.top() + phrase.bottom() - mark.top() - mark.bottom()) * height * .5f;
        float fromStart = (mark.centerX() - phrase.left()) * width;
        return fromStart >= lineHeight * .2f && mark.centerX() < (phrase.left() + phrase.right()) * .5f
                && vertical <= lineHeight * .4f;
    }

    private static boolean attachedCodaSymbol(
            Glyph mark, Phrase phrase, List<MeasureRegion> measures, int width, int height) {
        if (phrase.kind() != ScorePlaybackDirection.Kind.CODA
                && phrase.kind() != ScorePlaybackDirection.Kind.TO_CODA
                && phrase.kind() != ScorePlaybackDirection.Kind.DAL_SEGNO_AL_CODA
                && phrase.kind() != ScorePlaybackDirection.Kind.DA_CAPO_AL_CODA) return false;
        float lineHeight =
                Math.max(phrase.bottom() - phrase.top(), mark.bottom() - mark.top()) * height;
        if (lineHeight <= 0) return false;
        float vertical =
                Math.abs((phrase.top() + phrase.bottom() - mark.top() - mark.bottom()) * .5f)
                        * height;
        float following = (mark.centerX() - phrase.right()) * width;
        if (phrase.kind() == ScorePlaybackDirection.Kind.CODA)
            return codaGlyphBefore(mark, phrase, width, height);
        // Closely aligned text and symbol form one instruction even when the
        // symbol sits on the outgoing side of a visually nearby boundary.
        if (phrase.kind() == ScorePlaybackDirection.Kind.TO_CODA
                && vertical <= .25f * lineHeight
                && following >= 0
                && following <= .8f * lineHeight) return true;
        // A coda centred on the following barline has independent destination ownership.
        for (int i = 1; i < measures.size(); i++) {
            var before = measures.get(i - 1);
            var after = measures.get(i);
            if (before.top() >= after.bottom() || after.top() >= before.bottom()) continue;
            if (mark.bottom() + lineHeight / height >= after.top()
                    && mark.bottom() < after.bottom()
                    && phrase.right() <= before.right()
                    && phrase.left() >= before.left() - lineHeight / width
                    && before.right() < mark.centerX()
                    && after.left() >= before.right()
                    && Math.abs(after.left() - mark.centerX()) * width <= lineHeight * .25f)
                return false;
        }
        return vertical <= lineHeight * .6f
                && following >= -lineHeight * .5f
                && following <= lineHeight * 1.3f;
    }

    /** Tall passages and section headings can raise a Coda phrase over its terminal bar. */
    private static boolean rightAlignedSystemCodaPhrase(
            Phrase phrase, PlayingTechniqueDetector.Staff staff, List<MeasureRegion> measures,
            int width, int height) {
        if (phrase == null || staff.index() != 0) return false;
        float center = (staff.top() + staff.bottom()) * .5f / height;
        float slack = staff.gap() / height;
        MeasureRegion last = null;
        for (var bar : measures)
            if (center >= bar.top() - slack && center <= bar.bottom() + slack
                    && (last == null || bar.right() > last.right())) last = bar;
        if (last == null) return false;
        float x = (phrase.left() + phrase.right()) * .5f;
        return x >= last.left() && x <= last.right()
                && Math.abs(phrase.right() - last.right()) * width <= 2 * staff.gap();
    }

    /** An elevated sign above a complete jump can own the immediately following bar. */
    private static PairedCoda pairedRaisedCoda(
            Phrase phrase, List<Glyph> marks, List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures, int width, int height) {
        if (phrase.kind() != ScorePlaybackDirection.Kind.DAL_SEGNO_AL_CODA
                && phrase.kind() != ScorePlaybackDirection.Kind.DA_CAPO_AL_CODA) return null;
        PairedCoda result = null;
        for (var staff : staffs) {
            if (staff.index() != 0 || staff.gap() <= 0) continue;
            float gap = staff.gap();
            float commandDistance = (staff.top() - phrase.bottom() * height) / gap;
            if (commandDistance <= 6 || commandDistance > 8) continue;
            float center = (staff.top() + staff.bottom()) * .5f / height;
            for (var glyph : marks) {
                if (glyph.kind() != ScorePlaybackDirection.Kind.CODA) continue;
                float signDistance = (staff.top() - glyph.bottom() * height) / gap;
                float separation = (phrase.top() - glyph.bottom()) * height / gap;
                if (signDistance > NavigationCodaGlyphs.MAX_PAIRED_STAFF_DISTANCE
                        || separation < -.25f || separation > 1
                        || Math.abs(glyph.centerX() - phrase.right()) * width > gap * .75f)
                    continue;
                for (int boundary = 1; boundary < measures.size(); boundary++) {
                    var before = measures.get(boundary - 1);
                    var after = measures.get(boundary);
                    float boundaryWidth = (after.left() - before.right()) * width;
                    if (center < Math.max(before.top(), after.top())
                            || center > Math.min(before.bottom(), after.bottom())
                            || boundaryWidth < 0 || boundaryWidth > 2 * gap
                            || phrase.left() < before.left() || phrase.left() >= before.right()
                            || glyph.centerX() < before.right() - gap * .25f / width
                            || glyph.centerX() > after.left() + gap * .25f / width)
                        continue;
                    if (result != null) return null;
                    result = new PairedCoda(glyph, boundary, staff);
                }
            }
        }
        return result;
    }

    private static boolean codaGlyphBefore(Glyph mark, Phrase phrase, int width, int height) {
        float lineHeight = Math.max(phrase.bottom() - phrase.top(), mark.bottom() - mark.top()) * height;
        float vertical = Math.abs((phrase.top() + phrase.bottom() - mark.top() - mark.bottom()) * .5f)
                * height;
        float before = (phrase.left() - mark.centerX()) * width;
        return mark.kind() == ScorePlaybackDirection.Kind.CODA
                && lineHeight > 0 && vertical <= .25f * lineHeight
                && before >= 0 && before <= .7f * lineHeight;
    }

    /** A right-aligned word just below a system closes its final written bar. */
    private static int trailingBelowBoundary(Phrase phrase, List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures, int width, int height) {
        int boundary = -1;
        float x = (phrase.left() + phrase.right()) * .5f;
        for (var staff : staffs) {
            float gap = staff.gap();
            float distance = phrase.top() * height - staff.bottom();
            if (staff.index() + 1 != staff.count() || !(gap >= 5)
                    || distance < 0 || distance > 2.25f * gap) continue;
            float center = (staff.top() + staff.bottom()) * .5f / height;
            int last = -1;
            for (int i = 0; i < measures.size(); i++) {
                var bar = measures.get(i);
                if (center >= bar.top() && center <= bar.bottom()
                        && (last < 0 || bar.right() >= measures.get(last).right())) last = i;
            }
            if (last < 0) continue;
            var bar = measures.get(last);
            if (x < bar.left() || x > bar.right()
                    || Math.abs(phrase.right() - bar.right()) * width > 2 * gap) continue;
            if (boundary != -1 && boundary != last + 1) return -1;
            boundary = last + 1;
        }
        return boundary;
    }

    private static Phrase mergedCodaTrigger(PlayingTechniqueDetector.Word word, List<Glyph> glyphs) {
        String text = word.text().strip();
        var suffix = TRAILING_CODA_ARTIFACT.matcher(text);
        if (!suffix.find() || kind(text.substring(0, suffix.start())) != ScorePlaybackDirection.Kind.TO_CODA)
            return null;
        for (Glyph glyph : glyphs) {
            if (glyph.kind() == ScorePlaybackDirection.Kind.CODA
                    && glyph.centerX() >= (word.left() + word.right()) * .5f
                    && glyph.centerX() < word.right()
                    && glyph.top() >= word.top() && glyph.bottom() <= word.bottom())
                return new Phrase(ScorePlaybackDirection.Kind.TO_CODA, word.left(), glyph.centerX(),
                        word.top(), word.bottom());
        }
        return null;
    }

    private static boolean splitChordNames(
            PlayingTechniqueDetector.Word left, PlayingTechniqueDetector.Word right,
            List<MeasureRegion> measures) {
        if (!left.text().strip().equalsIgnoreCase("D")
                || !right.text().strip().equalsIgnoreCase("C")) return false;
        float centerY = (left.top() + left.bottom() + right.top() + right.bottom()) * .25f;
        float leftX = (left.left() + left.right()) * .5f;
        float rightX = (right.left() + right.right()) * .5f;
        for (int i = 1; i < measures.size(); i++) {
            var before = measures.get(i - 1);
            var after = measures.get(i);
            if (centerY >= Math.max(before.top(), after.top())
                    && centerY <= Math.min(before.bottom(), after.bottom())
                    && leftX >= before.left() && leftX <= before.right()
                    && before.right() <= after.left()
                    && rightX >= after.left() && rightX <= after.right()) return true;
        }
        return false;
    }

    static List<PlayingTechniqueDetector.Word> withPdfDestinations(
            List<PlayingTechniqueDetector.Word> words, List<TablatureDecoder.Word> nativeWords) {
        var result = new ArrayList<>(words);
        for (var word : nativeWords) {
            if (word.text().equals("𝄋") || word.text().equals("𝄌"))
                result.add(new PlayingTechniqueDetector.Word(
                        word.text(), word.left(), word.top(), word.right(), word.bottom()));
        }
        return result;
    }

    static List<ScorePlaybackDirection> detect(
            List<PlayingTechniqueDetector.Word> input,
            List<Glyph> glyphs,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures,
            int width,
            int height) {
        if (width <= 0 || height <= 0 || staffs == null || measures == null) return List.of();
        var marks = new ArrayList<Glyph>();
        if (glyphs != null) marks.addAll(glyphs);
        var phrases = new ArrayList<Phrase>();
        var punctuatedDaCapo = NavigationEvidencePolicy.EXTENDED_PRINTED_DIRECTIONS ? new java.util.HashSet<Phrase>() : null;
        var words = new ArrayList<PlayingTechniqueDetector.Word>();
        if (input != null) words.addAll(input);
        words.sort(
                Comparator.comparingDouble(PlayingTechniqueDetector.Word::top)
                        .thenComparingDouble(PlayingTechniqueDetector.Word::left));
        for (var word : words) {
            Phrase longest = phrase(word.text(), word.left(), word.right(), word.top(), word.bottom());
            if (longest == null) longest = mergedCodaTrigger(word, marks);
            // OCR can merge a complete jump and the following tempo/style text
            // into one box, with the intervening symbol read as a wider space.
            int separator = word.text().indexOf("  ");
            if (longest == null && separator > 0) {
                var prefix = kind(word.text().substring(0, separator));
                if (prefix == ScorePlaybackDirection.Kind.DAL_SEGNO_AL_CODA
                        || prefix == ScorePlaybackDirection.Kind.DA_CAPO_AL_CODA) {
                    float edge = word.left()
                            + (word.right() - word.left()) * separator / word.text().length();
                    longest = new Phrase(prefix, word.left(), edge, word.top(), word.bottom());
                }
            }
            // OCR may split D.C./D.S., al, and Fine/Coda. Prefer the complete
            // phrase over its plain-jump prefix; join immediate same-line words only.
            var line = new ArrayList<PlayingTechniqueDetector.Word>();
            line.add(word);
            for (var next : words)
                if (next != word
                        && next.left() >= word.right()
                        && Math.abs((next.top() + next.bottom() - word.top() - word.bottom()) * .5f)
                                <= Math.max(next.bottom() - next.top(), word.bottom() - word.top())
                                        * .5f) line.add(next);
            line.sort(Comparator.comparingDouble(PlayingTechniqueDetector.Word::left));
            String text = word.text();
            float right = word.right(), bottom = word.bottom();
            for (int i = 1; i < Math.min(5, line.size()); i++) {
                var next = line.get(i);
                float h = Math.max(bottom - word.top(), next.bottom() - next.top());
                if ((next.left() - right) * width > h * height * 1.3f) break;
                text += " " + next.text();
                right = next.right();
                bottom = Math.max(bottom, next.bottom());
                var joined = phrase(text, word.left(), right, word.top(), bottom);
                // Bare chord names can straddle a barline. Keep complete instructions.
                if (joined != null && !(NavigationEvidencePolicy.EXTENDED_PRINTED_DIRECTIONS && i == 1 && joined.kind() == ScorePlaybackDirection.Kind.DA_CAPO
                        && splitChordNames(word, next, measures))) longest = joined;
            }
            if (longest != null) {
                phrases.add(longest);
                if (NavigationEvidencePolicy.EXTENDED_PRINTED_DIRECTIONS && longest.kind() == ScorePlaybackDirection.Kind.DA_CAPO
                        && PUNCTUATED_DA_CAPO.matcher(word.text().strip()).matches())
                    punctuatedDaCapo.add(longest);
            }
        }
        // Use the complete printed phrase to assign any adjacent Coda symbol.
        var completePhrases = phrases.stream()
                .filter(phrase -> phrases.stream().noneMatch(other ->
                        other != phrase
                                && other.left() <= phrase.left()
                                && other.right() >= phrase.right()
                                && (other.left() < phrase.left() || other.right() > phrase.right())
                                && Math.abs(other.bottom() - phrase.bottom()) <= .5f * Math.max(
                                        other.bottom() - other.top(), phrase.bottom() - phrase.top())))
                .toList();
        var result = new ArrayList<ScorePlaybackDirection>();
        var pairedPhrases = new java.util.HashSet<Phrase>();
        var pairedGlyphs = new java.util.HashSet<Glyph>();
        for (var phrase : completePhrases) {
            if (NavigationEvidencePolicy.EXTENDED_PRINTED_DIRECTIONS && phrase.numbered()) continue;
            var pair = pairedRaisedCoda(phrase, marks, staffs, measures, width, height);
            if (pair == null || !pairedGlyphs.add(pair.glyph())) continue;
            pairedPhrases.add(phrase);
            var direction = new ScorePlaybackDirection(pair.boundary(), phrase.kind());
            result.add(NavigationEvidencePolicy.EXTENDED_PRINTED_DIRECTIONS
                    ? withReturnRepeatInstruction(direction, phrase, words, pair.staff(), width, height)
                    : direction);
            result.add(new ScorePlaybackDirection(pair.boundary(), ScorePlaybackDirection.Kind.CODA));
        }
        marks.removeAll(pairedGlyphs);
        var codaGlyphsByPhrase = new java.util.HashMap<Phrase, Glyph>();
        for (var phrase : completePhrases) {
            if (phrase.kind() != ScorePlaybackDirection.Kind.TO_CODA
                    && phrase.kind() != ScorePlaybackDirection.Kind.CODA) continue;
            var matches = marks.stream().filter(mark -> codaGlyphBefore(mark, phrase, width, height)).toList();
            if (matches.size() == 1) codaGlyphsByPhrase.put(phrase, matches.get(0));
        }
        marks.removeIf(mark -> mark.kind() == ScorePlaybackDirection.Kind.CODA
                && (codaGlyphsByPhrase.containsValue(mark) || completePhrases.stream().anyMatch(phrase ->
                        attachedCodaSymbol(mark, phrase, measures, width, height))));
        if (NavigationEvidencePolicy.EXTENDED_PRINTED_DIRECTIONS)
            marks.removeIf(mark -> mark.kind() == ScorePlaybackDirection.Kind.SEGNO
                && completePhrases.stream().anyMatch(phrase -> embeddedNumberedSegno(mark, phrase, width, height)));
        var phrasesByGlyph = NavigationEvidencePolicy.EXTENDED_PRINTED_DIRECTIONS ? new java.util.IdentityHashMap<Glyph, Phrase>() : null;
        var leadingTriggers = new java.util.HashSet<Glyph>();
        var raisedCodaPhrases = new java.util.HashMap<Glyph, Phrase>();
        var belowSystemPhrases = NavigationEvidencePolicy.EXTENDED_PRINTED_DIRECTIONS ? new java.util.HashMap<Glyph, Phrase>() : null;
        var labelledDestinations = new java.util.HashSet<Glyph>();
        for (var phrase : completePhrases) {
            if (pairedPhrases.contains(phrase)) continue;
            var symbol = codaGlyphsByPhrase.get(phrase);
            boolean leadingTrigger = symbol != null && phrase.kind() == ScorePlaybackDirection.Kind.TO_CODA;
            var mark = leadingTrigger
                    ? new Glyph(phrase.kind(), symbol.centerX(), phrase.top(), phrase.bottom())
                    : phrase.glyph();
            marks.add(mark);
            if (NavigationEvidencePolicy.EXTENDED_PRINTED_DIRECTIONS) {
                phrasesByGlyph.put(mark, phrase);
                if (phrase.kind() == ScorePlaybackDirection.Kind.FINE || punctuatedDaCapo.contains(phrase))
                    belowSystemPhrases.put(mark, phrase);
            }
            if (phrase.kind() == ScorePlaybackDirection.Kind.DAL_SEGNO_AL_CODA
                    || phrase.kind() == ScorePlaybackDirection.Kind.DA_CAPO_AL_CODA
                    || phrase.kind() == ScorePlaybackDirection.Kind.TO_CODA)
                raisedCodaPhrases.put(mark, phrase);
            if (leadingTrigger) leadingTriggers.add(mark);
            else if (symbol != null) labelledDestinations.add(mark);
        }
        ScorePlaybackDirection terminalDaCapo = null;
        for (var mark : marks) {
            var below = NavigationEvidencePolicy.EXTENDED_PRINTED_DIRECTIONS ? belowSystemPhrases.get(mark) : null;
            if (NavigationEvidencePolicy.EXTENDED_PRINTED_DIRECTIONS && below != null) {
                int boundary = trailingBelowBoundary(below, staffs, measures, width, height);
                boolean dc = mark.kind() == ScorePlaybackDirection.Kind.DA_CAPO;
                if (boundary >= 0 && (!dc || boundary == measures.size())) {
                    var direction = new ScorePlaybackDirection(boundary, mark.kind());
                    if (!result.contains(direction)) result.add(direction);
                    if (dc) terminalDaCapo = direction;
                    continue;
                }
            }
            PlayingTechniqueDetector.Staff owner = null;
            float best = Float.MAX_VALUE;
            boolean labelledDestination = labelledDestinations.contains(mark);
            for (var staff : staffs) {
                float distance = (staff.top() - mark.bottom() * height) / staff.gap();
                float limit =
                        mark.kind() == ScorePlaybackDirection.Kind.SEGNO
                                ? NavigationSegnoGlyphs.MAX_STAFF_DISTANCE
                                : labelledDestination ? NavigationCodaGlyphs.MAX_LABELLED_STAFF_DISTANCE : 6f;
                // Glyph boxes and staff rules round independently on the raster.
                if (distance < -1.2f) continue;
                if (distance > limit + 1f / staff.gap()
                        && (distance > 8 || !rightAlignedSystemCodaPhrase(
                                raisedCodaPhrases.get(mark), staff, measures, width, height))) continue;
                if (Math.abs(distance) < best) {
                    best = Math.abs(distance);
                    owner = staff;
                }
            }
            if (owner == null) continue;
            int picked = -1, firstOnStaff = -1, previousOnStaff = -1;
            boolean segno = mark.kind() == ScorePlaybackDirection.Kind.SEGNO;
            boolean leadingTrigger = leadingTriggers.contains(mark);
            float nearest = Float.MAX_VALUE;
            float center = (owner.top() + owner.bottom()) * .5f / height;
            for (int m = 0; m < measures.size(); m++) {
                var bar = measures.get(m);
                if (center < bar.top() - owner.gap() / height
                        || center > bar.bottom() + owner.gap() / height) continue;
                if (firstOnStaff < 0) firstOnStaff = m;
                if ((segno || leadingTrigger) && previousOnStaff == m - 1 && previousOnStaff >= 0) {
                    var previous = measures.get(previousOnStaff);
                    // The gap between regions is the shared barline. Segno opens its next measure.
                    // A Coda trigger placed in that gap closes its previous measure.
                    float gap = bar.left() - previous.right();
                    // A proved raster Segno may overhang the final edge of the preceding bar.
                    float leftSlack = segno && glyphs != null && glyphs.contains(mark)
                            ? .35f * owner.gap() / width : 0;
                    if (gap >= 0 && gap * width <= owner.gap() * 2
                            && mark.centerX() >= previous.right() - leftSlack
                            && mark.centerX() <= bar.left()) {
                        picked = leadingTrigger ? previousOnStaff : m;
                        nearest = 0;
                        break;
                    }
                }
                previousOnStaff = m;
                float distance =
                        mark.centerX() < bar.left()
                                ? bar.left() - mark.centerX()
                                : mark.centerX() > bar.right() ? mark.centerX() - bar.right() : 0;
                if (distance < nearest) {
                    nearest = distance;
                    picked = m;
                }
            }
            boolean outgoing = mark.kind().outgoing();
            // A destination may precede the clef and a full seven-accidental signature.
            float headerAllowance = !outgoing && picked == firstOnStaff ? 16 : 8;
            if (picked < 0 || nearest * width > owner.gap() * headerAllowance) continue;
            if (labelledDestination && best > 6 + 1f / owner.gap() && picked != firstOnStaff) continue;
            // Expanded multi-rests share a printed rectangle. Outgoing directions
            // occur after its final logical bar, not after its first repetition.
            if (outgoing)
                while (picked + 1 < measures.size()
                        && measures.get(picked).equals(measures.get(picked + 1))) picked++;
            int boundary = picked + (outgoing ? 1 : 0);
            ScorePlaybackDirection direction;
            if (NavigationEvidencePolicy.EXTENDED_PRINTED_DIRECTIONS) {
                var sourcePhrase = phrasesByGlyph.get(mark);
                direction = sourcePhrase == null ? new ScorePlaybackDirection(boundary, mark.kind())
                        : sourcePhrase.direction(boundary, width, height);
                direction = withReturnRepeatInstruction(direction, sourcePhrase, words, owner, width, height);
            } else direction = new ScorePlaybackDirection(boundary, mark.kind());
            if (!result.contains(direction)) result.add(direction);
        }
        // A final D.C. paired with a unique earlier Fine stops at that printed cue.
        if (NavigationEvidencePolicy.EXTENDED_PRINTED_DIRECTIONS && terminalDaCapo != null
                && result.stream().filter(d -> d.kind().jump()).count() == 1
                && result.stream().filter(d -> d.kind() == ScorePlaybackDirection.Kind.FINE
                                && d.measureBoundary() > 0 && d.measureBoundary() < measures.size()).count() == 1) {
            result.set(result.indexOf(terminalDaCapo),
                    new ScorePlaybackDirection(measures.size(), ScorePlaybackDirection.Kind.DA_CAPO_AL_FINE));
        }
        // An unlabelled coda at a To Coda trigger is the sign in that instruction.
        // A coda at the D.S./D.C. jump boundary can still be its separate destination.
        if (NavigationEvidencePolicy.EXTENDED_PRINTED_DIRECTIONS) {
            result.removeIf(direction -> direction.kind() == ScorePlaybackDirection.Kind.CODA
                    && direction.details().eventId().isEmpty()
                    && result.stream().anyMatch(other -> other.measureBoundary() == direction.measureBoundary()
                            && (other.kind() == ScorePlaybackDirection.Kind.TO_CODA
                                    || other.kind() == ScorePlaybackDirection.Kind.CODA
                                            && !other.details().eventId().isEmpty())));
        } else {
            result.removeIf(direction -> direction.kind() == ScorePlaybackDirection.Kind.CODA
                    && result.contains(new ScorePlaybackDirection(
                            direction.measureBoundary(), ScorePlaybackDirection.Kind.TO_CODA)));
        }
        result.sort(
                Comparator.comparingInt(ScorePlaybackDirection::measureBoundary)
                        .thenComparingInt(d -> d.kind().wireId()));
        return List.copyOf(result);
    }
}
