// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** Isolated dynamic words and long straight hairpins, outside the five-line staff. */
final class ScoreDynamicsDetector {
    private ScoreDynamicsDetector() {}

    private static final String HAIRPIN_CAPTION = "printed-hairpin-caption:";

    static boolean ownsHairpinCaption(ScoreExpressiveEvent event) {
        return event.kind() == ScoreExpressiveEvent.Kind.UNRESOLVED_DIRECTION
                && event.eventId().startsWith(HAIRPIN_CAPTION);
    }

    static List<PlayingTechniqueDetector.Staff> alignStaffs(
            List<PlayingTechniqueDetector.Staff> staffs, List<ScoreNoteEvent> notes, int height) {
        List<PlayingTechniqueDetector.Staff> result = new ArrayList<>();
        if (staffs.isEmpty()) return result;
        // Staff geometry is immutable; reuse each note's distances without picking one tie owner.
        float[] centers = new float[staffs.size()], reach = new float[staffs.size()];
        int[] closest = new int[staffs.size()];
        List<Map<Integer, Integer>> allVotes = new ArrayList<>();
        int index = 0;
        for (var staff : staffs) {
            centers[index] = (staff.top() + staff.bottom()) * .5f;
            reach[index++] = staff.gap() * 5;
            allVotes.add(new HashMap<>());
        }
        for (var note : notes) {
            float y = note.pageY() * height, nearest = Float.POSITIVE_INFINITY;
            int lane = note.staffCount() * 16 + note.staffIndex();
            int count = 0;
            for (int s = 0; s < centers.length; s++) {
                float distance = Math.abs(y - centers[s]);
                if (distance < nearest) {
                    nearest = distance;
                    count = 0;
                }
                if (distance == nearest) closest[count++] = s;
                else if (Float.isNaN(distance)) allVotes.get(s).merge(lane, 1, Integer::sum);
            }
            for (int i = 0; i < count; i++) {
                int s = closest[i];
                if (!(nearest > reach[s])) allVotes.get(s).merge(lane, 1, Integer::sum);
            }
        }
        index = 0;
        for (var staff : staffs) {
            Map<Integer, Integer> votes = allVotes.get(index++);
            int lane = staff.count() * 16 + staff.index(), best = 0;
            for (var vote : votes.entrySet())
                if (vote.getValue() > best) {
                    best = vote.getValue();
                    lane = vote.getKey();
                }
            result.add(
                    new PlayingTechniqueDetector.Staff(
                            staff.top(), staff.bottom(), staff.gap(), lane % 16, lane / 16));
        }
        return result;
    }

    /** Isolated letter-sized raw components grouped into a word, without staff lines or beams. */
    static List<PlayingTechniqueDetector.Word> symbolBoxes(
            byte[] gray, List<PlayingTechniqueDetector.Staff> staffs, int width, int height) {
        if (staffs.isEmpty()) return List.of();
        List<int[]> boxes = new ArrayList<>();
        new PrintedInkComponents().scan(gray, width, 0, 0, width, height, 144, (left, top, endX, endY, n) -> {
            if (n < 3) return true;
            int right = endX - 1, bottom = endY - 1;
            var staff = owner(staffs, top, bottom, 8f);
            if (staff == null) return true;
            float gap = staff.gap();
            // A nearby hairpin must not glue itself to mf/mp and make the whole
            // group too wide to be a word. Hairpins are detected independently.
            if (right - left >= gap * 4 && right - left > (bottom - top) * 4) return true;
            // Keep small adjacent letters too, so the p in "pizz." is not accepted as piano.
            if (bottom - top >= gap * .2
                    && bottom - top <= gap * 3
                    && right - left >= gap * .12
                    && right - left <= gap * 8)
                boxes.add(new int[] {left, top, right + 1, bottom + 1, staffs.indexOf(staff)});
            return true;
        });
        // A faded printed mark may have no pixels at the ordinary component threshold.
        // These are shape proposals only: the music-font matcher still proves its identity.
        for (var b : FaintDynamicGlyphComponents.find(gray, width, height)) {
            var staff = owner(staffs, b.top(), b.bottom() - 1, 8f);
            if (staff == null) continue;
            float gap = staff.gap();
            int w = b.right() - b.left(), h = b.bottom() - b.top();
            if (w - 1 >= gap * 4 && w - 1 > (h - 1) * 4) continue;
            if (h - 1 >= gap * .2 && h - 1 <= gap * 3 && w - 1 >= gap * .12 && w - 1 <= gap * 8)
                boxes.add(
                        new int[] {
                            b.left(), b.top(), b.right(), b.bottom(), staffs.indexOf(staff)
                        });
        }
        boxes.sort(Comparator.<int[]>comparingInt(b -> b[4]).thenComparingInt(b -> b[0]));
        List<int[]> joined = new ArrayList<>();
        for (int[] b : boxes) {
            int[] a = null;
            float gap = staffs.get(b[4]).gap();
            for (int i = joined.size() - 1; i >= 0; i--) {
                var candidate = joined.get(i);
                if (candidate[4] != b[4]) break;
                if (b[0] - candidate[2] < gap * .5
                        && b[0] >= candidate[0]
                        && Math.max(candidate[1], b[1]) < Math.min(candidate[3], b[3])) {
                    a = candidate;
                    break;
                }
            }
            if (a != null) {
                a[1] = Math.min(a[1], b[1]);
                a[2] = Math.max(a[2], b[2]);
                a[3] = Math.max(a[3], b[3]);
            } else joined.add(b);
        }
        List<PlayingTechniqueDetector.Word> result = new ArrayList<>();
        for (int[] b : joined) {
            float gap = staffs.get(b[4]).gap();
            if (b[3] - b[1] >= gap * .55
                    && b[3] - b[1] <= gap * 3
                    && b[2] - b[0] >= gap * .3
                    && b[2] - b[0] <= gap * 8)
                result.add(
                        new PlayingTechniqueDetector.Word(
                                "",
                                b[0] / (float) width,
                                b[1] / (float) height,
                                b[2] / (float) width,
                                b[3] / (float) height));
        }
        // Fragmented letter bodies may touch or overlap in row extent while their actual pixels
        // stay disconnected. Retain original boxes and offer the complete body only
        // as an additional proposal; the font matcher still proves its identity.
        for (int i = 0; i < joined.size(); i++) {
            int[] a = joined.get(i);
            float gap = staffs.get(a[4]).gap();
            if (a[3] - a[1] < gap * .55f) continue;
            for (int j = i + 1; j < joined.size(); j++) {
                int[] b = joined.get(j);
                // Joining preserves staff order and the left edge of the first member.
                if (a[4] != b[4] || b[0] >= a[2]) break;
                if (Math.max(a[1], b[1]) > Math.min(a[3], b[3])
                        || Math.max(a[0], b[0]) >= Math.min(a[2], b[2])) continue;
                int left = Math.min(a[0], b[0]), right = Math.max(a[2], b[2]);
                int top = Math.min(a[1], b[1]), bottom = Math.max(a[3], b[3]);
                if (b[3] - b[1] < gap * .55f
                        || bottom - top > gap * 3
                        || right - left > gap * 8) continue;
                result.add(
                        new PlayingTechniqueDetector.Word(
                                "",
                                left / (float) width,
                                top / (float) height,
                                right / (float) width,
                                bottom / (float) height));
            }
        }
        return result;
    }

    /**
     * Coordinate-free, complete letter bodies for supplemental bounded dynamic OCR. Original OCR
     * and glyph decisions stay authoritative; these boxes carry no level.
     */
    static List<PlayingTechniqueDetector.Word> paperSymbolBoxes(
            byte[] gray,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            int width,
            int height) {
        if (gray == null || gray.length != (long) width * height || staffs.isEmpty())
            return List.of();
        byte[] normalized = RestPaperTone.normalize(gray, width, height, staffs.get(0).gap());
        if (normalized == gray) return List.of();
        List<PlayingTechniqueDetector.Word> result = new ArrayList<>();
        for (var measure : measures)
            for (var staff : staffs) {
                float gap = staff.gap(), center = (staff.top() + staff.bottom()) * .5f / height;
                if (center < measure.top() - gap / height
                        || center > measure.bottom() + gap / height) continue;
                int left = Math.max(0, (int) Math.floor(measure.left() * width - gap * .75f));
                int right = Math.min(width, (int) Math.ceil(measure.right() * width + gap * .75f));
                if (right <= left) continue;
                var local =
                        PrintedDirectionStaff.local(
                                staff, measures, notes, gray, width, height, (left + right) * .5f);
                if (local == null) continue;
                int top = Math.max(0, (int) Math.floor(local.bottom() - gap * .5f));
                int bottom = Math.min(height, (int) Math.ceil(local.bottom() + gap * 8));
                if (bottom <= top) continue;
                int w = right - left, h = bottom - top;
                byte[] crop = new byte[w * h];
                for (int y = 0; y < h; y++)
                    System.arraycopy(normalized, (top + y) * width + left, crop, y * w, w);
                var localCrop =
                        new PlayingTechniqueDetector.Staff(
                                local.top() - top,
                                local.bottom() - top,
                                local.gap(),
                                local.index(),
                                local.count());
                for (var box : symbolBoxes(crop, List.of(localCrop), w, h)) {
                    float x0 = left + box.left() * w, x1 = left + box.right() * w;
                    float y0 = top + box.top() * h, y1 = top + box.bottom() * h;
                    if (x0 <= left + 1 || x1 >= right - 1 || y0 <= top + 1 || y1 >= bottom - 1)
                        continue;
                    boolean head = false;
                    for (var note : notes) {
                        if (note.measureIndex() < 0
                                || note.measureIndex() >= measures.size()
                                || note.staffIndex() != staff.index()
                                || note.staffCount() != staff.count()) continue;
                        var region = measures.get(note.measureIndex());
                        float nx =
                                (region.left()
                                                + note.positionInMeasure()
                                                        * (region.right() - region.left()))
                                        * width;
                        float ny = note.pageY() * height;
                        if (nx >= x0 - gap * .65f
                                && nx <= x1 + gap * .65f
                                && ny >= y0 - gap * .65f
                                && ny <= y1 + gap * .65f) {
                            head = true;
                            break;
                        }
                    }
                    if (head) continue;
                    var proposal =
                            new PlayingTechniqueDetector.Word(
                                    "", x0 / width, y0 / height, x1 / width, y1 / height);
                    boolean duplicate = false;
                    for (var old : result)
                        if (Math.abs(old.left() - proposal.left()) * width < gap * .5f
                                && Math.abs(old.top() - proposal.top()) * height < gap * .5f
                                && Math.abs(old.right() - proposal.right()) * width < gap * .5f
                                && Math.abs(old.bottom() - proposal.bottom()) * height < gap * .5f)
                            duplicate = true;
                    if (!duplicate) result.add(proposal);
                }
            }
        return List.copyOf(result);
    }

    /**
     * Chord rows use their nearby printed staff, even if dynamic ownership chose another system.
     */
    static boolean uprightChordF(
            PlayingTechniqueDetector.Word word,
            List<PlayingTechniqueDetector.Staff> staffs,
            byte[] gray,
            int width,
            int height) {
        for (var staff : staffs) if (uprightChordF(word, staff, gray, width, height)) return true;
        return false;
    }

    /** An upright capital F above a staff is a chord root, not the italic forte glyph. */
    static boolean uprightChordF(
            PlayingTechniqueDetector.Word word,
            PlayingTechniqueDetector.Staff staff,
            byte[] gray,
            int width,
            int height) {
        if (word == null
                || staff == null
                || !word.text().trim().equalsIgnoreCase("f")
                || gray == null
                || width <= 0
                || height <= 0
                || gray.length != (long) width * height
                || !Float.isFinite(staff.gap())
                || staff.gap() <= 0
                || word.bottom() * height > staff.top() - staff.gap() * .25f
                || staff.top() - word.bottom() * height > staff.gap() * 5.5f) return false;
        int x0 = Math.max(0, Math.round(word.left() * width)),
                x1 = Math.min(width, Math.round(word.right() * width));
        int y0 = Math.max(0, Math.round(word.top() * height)),
                y1 = Math.min(height, Math.round(word.bottom() * height));
        if (word.text().strip().equals("F")
                && croppedChordE(gray, width,
                        Math.max(0, x0 - Math.round(staff.gap() * .25f)),
                        Math.max(0, y0 - Math.round(staff.gap() * .25f)),
                        Math.min(width, x1 + Math.round(staff.gap() * .2f)),
                        Math.min(y1 + Math.round(staff.gap() * .9f),
                                Math.round(staff.top() - staff.gap() * .25f)),
                        staff.gap())) return true;
        int left = x1, right = -1, top = y1, bottom = -1;
        for (int y = y0; y < y1; y++)
            for (int x = x0; x < x1; x++)
                if ((gray[y * width + x] & 255) < 145) {
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                    top = Math.min(top, y);
                    bottom = Math.max(bottom, y);
                }
        int w = right - left + 1, h = bottom - top + 1;
        if (w < 5
                || h < 9
                || w < h * .35f
                || w > h * .9f
                || h < staff.gap() * .8f
                || h > staff.gap() * 2.5f) return false;
        int stemColumns = 0;
        for (int x = left; x <= right; x++) {
            int ink = 0;
            for (int y = top; y <= bottom; y++) if ((gray[y * width + x] & 255) < 145) ink++;
            if (ink >= h * .9f) {
                if (x - left > w * .3f) return false;
                stemColumns++;
            }
        }
        if (stemColumns < 1 || stemColumns > w * .35f) return false;
        int upper = 0, middle = 0, openRows = 0, lowerInk = 0, lowerArea = 0;
        for (int y = top; y <= bottom; y++) {
            int ink = 0;
            for (int x = left; x <= right; x++) if ((gray[y * width + x] & 255) < 145) ink++;
            float row = (y - top) / (float) h;
            if (row < .2f && ink >= w * .8f) upper++;
            if (row >= .35f && row <= .65f && ink >= w * .75f) middle++;
            if (row >= .2f && row < .4f) {
                int rightInk = 0;
                for (int x = left + Math.round(w * .4f); x <= right; x++)
                    if ((gray[y * width + x] & 255) < 145) rightInk++;
                if (rightInk == 0) openRows++;
            }
            if (row >= .68f)
                for (int x = left + Math.max(1, Math.round(w * .4f)); x <= right; x++) {
                    lowerArea++;
                    if ((gray[y * width + x] & 255) < 145) lowerInk++;
                }
        }
        return upper >= Math.max(1, h * .05f)
                && middle >= Math.max(1, h * .05f)
                && openRows >= Math.max(1, h * .1f)
                && lowerArea > 0
                && lowerInk <= lowerArea * .015f;
    }

    /** A narrow OCR crop can read the top of an upright E chord as a forte F. */
    private static boolean croppedChordE(
            byte[] gray, int width, int x0, int y0, int x1, int y1, float gap) {
        int left = x1, right = -1, top = y1, bottom = -1;
        for (int y = y0; y < y1; y++)
            for (int x = x0; x < x1; x++)
                if ((gray[y * width + x] & 255) < 145) {
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                    top = Math.min(top, y);
                    bottom = Math.max(bottom, y);
                }
        int w = right - left + 1, h = bottom - top + 1;
        if (h < gap || h > gap * 2.5f || w < h * .45f || w > h * .87f) return false;
        boolean upright = false;
        for (int x = left; x <= left + w * .22f; x++) {
            int solid = 0;
            for (int y = top; y <= bottom; y++)
                if ((gray[y * width + x] & 255) < 145) solid++;
            upright |= solid >= h * .93f;
        }
        if (!upright) return false;
        int rails = 0, blankBands = 0;
        for (int y = top; y <= bottom; y++) {
            int ink = 0, rightInk = 0;
            for (int x = left; x <= right; x++)
                if ((gray[y * width + x] & 255) < 145) {
                    ink++;
                    if (x - left >= w * .4f) rightInk++;
                }
            float row = (y - top) / (float) h;
            if (ink >= w * .78f)
                rails |= row < .22f ? 1 : row > .76f ? 4 : row >= .32f && row <= .66f ? 2 : 0;
            if (rightInk == 0)
                blankBands |= row >= .22f && row < .37f ? 1 : row >= .60f && row < .76f ? 2 : 0;
        }
        return rails == 7 && blankBands == 3;
    }

    static float level(String text) {
        if (text == null) return Float.NaN;
        String token =
                SuddenDynamicText.parse(text)
                        .map(SuddenDynamicText.Mark::level)
                        .orElseGet(
                                () ->
                                        text.trim()
                                                .toLowerCase(Locale.ROOT)
                                                .replaceAll("[.,:;]$", ""));
        // OCR can merge the sudden-dynamic qualifier with its level. Only accept
        // a complete qualified level, so ordinary words and lyrics stay excluded.
        token = token.replaceFirst("^(?:subito|sub)\\.?\\s*(?=(?:ppp|pp|p|mp|mf|fff|ff|f)$)", "");
        // OCR may retain a printed level and its subdued-delivery qualifier in one box.
        // Only a complete leading level with this musical suffix carries numeric loudness.
        token =
                token.replaceFirst(
                        "^(ppp|pp|p|mp|mf|fff|ff|f)\\s+sotto(?:\\s+voce)?(?:\\s+e\\s+(?:dolce|cantabile|espressivo|lacrimoso))?$",
                        "$1");
        // A complete known delivery instruction may share an OCR box with its leading level.
        token =
                token.replaceFirst(
                        "^(ppp|pp|p|mp|mf|fff|ff|f)\\s*(?:animato|scherzando|furioso|legato|espressivo|dolce|cantabile|marcato|sostenuto|tranquillo|agitato)$",
                        "$1");
        // A complete dynamic plus standard delivery modifiers retains its literal level.
        // Do not accept arbitrary trailing words or search inside lyrics.
        token =
                token.replaceFirst(
                        "^(ppp|pp|p|mp|mf|fff|ff|f)\\s+(?:(?:molto|poco|sempre|piu|pi\u00f9)\\s+)?(?:animato|scherzando|furioso|legato|espressivo|dolce|cantabile|marcato|sostenuto|tranquillo|agitato|maestoso|grazioso|giocoso|appassionato|leggiero)(?:\\s+con\\s+(?:brio|fuoco|anima))?$",
                        "$1");
        return switch (token) {
            case "ppp" -> -18;
            case "pp" -> -12;
            case "p" -> -8;
            case "mp" -> -4;
            case "m" -> -2;
            case "mf" -> 0;
            case "f" -> 3;
            case "ff" -> 6;
            case "fff" -> 9;
            default -> Float.NaN;
        };
    }

    static boolean dynamicLine(String text) {
        return text != null
                && (Float.isFinite(level(text))
                        || text.trim()
                                .toLowerCase(Locale.ROOT)
                                .matches(
                                        "(?:(?:subito|sub|sempre|poco|a|pi\u00f9|piu|cantabile|sostenuto|marcato|dolce|tranquillo|espressivo|crescendo|diminuendo|cresc|dim|decrescendo|decresc|ppp|pp|p|mp|m|mf|fff|ff|f)[.,:;]?\\s*)+"));
    }

    static List<String> packedLevels(String text) {
        if (text == null || Float.isFinite(level(text))) return List.of();
        var matcher =
                java.util.regex.Pattern.compile(
                                "^(mf|mp|fff|ff|f|ppp|pp|p)(mf|mp|fff|ff|f|ppp|pp|p)$")
                        .matcher(text.trim().toLowerCase(Locale.ROOT).replaceAll("[.,:;]$", ""));
        return matcher.matches() ? List.of(matcher.group(1), matcher.group(2)) : List.of();
    }

    static List<String> joinedDirection(String text) {
        if (text == null) return List.of();
        var matcher =
                java.util.regex.Pattern.compile(
                                "^(ppp|pp|p|mf|mp|fff|ff|f)(crescendo|cresc|diminuendo|dimin|dim|decrescendo|decresc)[.,:;]?$")
                        .matcher(text.trim().toLowerCase(Locale.ROOT));
        return matcher.matches() ? List.of(matcher.group(1), matcher.group(2)) : List.of();
    }

    static int textDirection(String text) {
        if (text == null) return 0;
        return switch (text.toLowerCase(Locale.ROOT).replaceAll("[.,:;]$", "")) {
            case "cresc", "crescendo" -> 1;
            case "dim", "dimin", "diminuendo", "decresc", "decrescendo" -> -1;
            default -> 0;
        };
    }

    /** Keep identical token splitting and raw-ink checks in desktop and Android OCR. */
    static List<PlayingTechniqueDetector.Word> ocrWords(
            String line, PlayingTechniqueDetector.Word word, byte[] gray, int width, int height) {
        if (!dynamicLine(line) && textDirection(word.text()) == 0) return List.of();
        if (CompoundDynamicEvidence.literal(word)) {
            if (!CompoundDynamicEvidence.valid(word)) return List.of();
            float middle = word.left() + (word.right() - word.left()) * .5f;
            var f =
                    new PlayingTechniqueDetector.Word(
                            "f", word.left(), word.top(), middle, word.bottom());
            var p =
                    new PlayingTechniqueDetector.Word(
                            "p", middle, word.top(), word.right(), word.bottom());
            // Keep one original identity, but do not confer visual admission here.
            return containsInk(f, gray, width, height) && containsInk(p, gray, width, height)
                    ? List.of(
                            new PlayingTechniqueDetector.Word(
                                    "fp", word.left(), word.top(), word.right(), word.bottom()))
                    : List.of();
        }
        var packed = packedLevels(word.text());
        if (packed.isEmpty()) packed = joinedDirection(word.text());
        if (!packed.isEmpty()) {
            float split =
                    word.left()
                            + (word.right() - word.left())
                                    * packed.get(0).length()
                                    / (packed.get(0).length() + packed.get(1).length());
            float[] edges = {word.left(), split, word.right()};
            var result = new ArrayList<PlayingTechniqueDetector.Word>();
            for (int i = 0; i < 2; i++) {
                var part =
                        new PlayingTechniqueDetector.Word(
                                packed.get(i), edges[i], word.top(), edges[i + 1], word.bottom());
                if (containsInk(part, gray, width, height)) result.add(part);
            }
            return List.copyOf(result);
        }
        if (isSuddenLevel(line)
                && Float.isFinite(level(word.text()))
                && level(line) == level(word.text())) {
            word =
                    new PlayingTechniqueDetector.Word(
                            line.trim(), word.left(), word.top(), word.right(), word.bottom());
        }
        return (Float.isFinite(level(word.text())) || textDirection(word.text()) != 0)
                        && containsInk(word, gray, width, height)
                ? List.of(word)
                : List.of();
    }

    static boolean isSuddenLevel(String text) {
        return SuddenDynamicText.parse(text).isPresent();
    }

    static String glyphLevelText(String text) {
        return SuddenDynamicText.parse(text).map(SuddenDynamicText.Mark::level).orElse(text);
    }

    /** Glyph refinement changes bounds without erasing a verified sudden instruction. */
    static PlayingTechniqueDetector.Word recognizedWord(
            String glyph,
            PlayingTechniqueDetector.Word box,
            List<PlayingTechniqueDetector.Word> literalWords) {
        String text = glyph;
        for (var literal : literalWords) {
            if (isSuddenLevel(literal.text())
                    && level(literal.text()) == level(glyph)
                    && literal.left() < box.right()
                    && literal.right() > box.left()
                    && literal.top() < box.bottom()
                    && literal.bottom() > box.top()) {
                text = literal.text();
                break;
            }
        }
        return new PlayingTechniqueDetector.Word(
                text, box.left(), box.top(), box.right(), box.bottom());
    }

    static boolean containsInk(
            PlayingTechniqueDetector.Word word, byte[] gray, int width, int height) {
        int left = Math.max(0, Math.round(word.left() * width)),
                right = Math.min(width, Math.round(word.right() * width));
        int top = Math.max(0, Math.round(word.top() * height)),
                bottom = Math.min(height, Math.round(word.bottom() * height));
        if (right <= left || bottom <= top) return false;
        int ink = 0;
        for (int y = top; y < bottom; y++)
            for (int x = left; x < right; x++) if ((gray[y * width + x] & 255) < 145) ink++;
        return ink >= Math.max(4, (right - left) * (bottom - top) * .035);
    }

    static List<ScoreDynamicChange> detect(
            List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            byte[] gray,
            int width,
            int height) {
        return detectWithEvidence(words, staffs, measures, notes, gray, width, height).changes();
    }

    record Detection(List<ScoreDynamicChange> changes, List<ScoreExpressiveEvent> events) {
        Detection {
            changes = List.copyOf(changes);
            events = List.copyOf(events);
        }
    }

    static Detection detectWithEvidence(
            List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            byte[] gray,
            int width,
            int height) {
        return detectWithEvidence(words, staffs, measures, notes, gray, width, height, null);
    }

    static Detection detectWithEvidence(
            List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            byte[] gray, int width, int height, byte[] original) {
        return detectDirectionCore(words, staffs, measures, notes, gray, width, height, gray, true,
                original);
    }

    /** A narrow engraved forte can sit below a curved local staff but touch its nominal band. */
    private static void recoverCurvedForte(
            List<ScoreDynamicChange> levels, List<PrintedHairpinArrival.Level> arrivals,
            List<PlayingTechniqueDetector.Word> words, List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes, byte[] gray, byte[] original,
            int width, int height, int left, int right, int top, int bottom, int inkCount) {
        int w = right - left + 1, h = bottom - top + 1;
        if (original == null || original == gray || original.length != gray.length
                || h < 14 || h > 92 || w < h * .44f || w > h * .59f
                || inkCount < w * h * .19f || inkCount > w * h * .42f) return;
        float center = (left + right) * .5f;
        var nominal = staffs.stream().filter(staff -> staff.count() == 1
                && Math.abs(top - staff.bottom()) <= staff.gap() * .3f).findFirst().orElse(null);
        if (nominal == null) return;
        var local = PrintedDirectionStaff.local(nominal, measures, notes, gray, width, height, center);
        var source = PrintedDirectionStaff.local(nominal, measures, notes, original, width, height, center);
        if (local == null || source == null || top - local.bottom() < local.gap() * .6f
                || top - local.bottom() > local.gap() * 1.7f
                || Math.abs(source.bottom() - local.bottom()) > local.gap() * .2f
                || h < local.gap() * 2 || h > local.gap() * 2.8f
                || !narrowForteInk(gray, width, height, left, right, top, bottom, local.gap())
                || !narrowForteInk(original, width, height, left, right, top, bottom, local.gap())) return;
        var word = new PlayingTechniqueDetector.Word("f", left / (float) width, top / (float) height,
                (right + 1) / (float) width, (bottom + 1) / (float) height);
        if (words.stream().anyMatch(old -> CompoundDynamicEvidence.overlaps(old, word))) return;
        float anchor = literalAnchor(word, local, measures, notes, width, height);
        var at = slot(anchor, local, measures, notes, width, height);
        if (at == null || onsetKind(at, local, notes) != 2) return;
        var measure = measures.get(at.measure());
        if ((center - measure.left() * width) < 0 || center - measure.left() * width > local.gap() * 2)
            return;
        if (addChange(levels, local, at, at, level("f"), 0, false))
            arrivals.add(new PrintedHairpinArrival.Level(word, local, at.measure(), at.position(), true));
    }

    private static boolean narrowForteInk(byte[] gray, int width, int height,
            int left, int right, int top, int bottom, float gap) {
        int w = right - left + 1, h = bottom - top + 1;
        int limit = ShadedInkWindow.limit(gray, width, height, left, top, right, bottom, 145);
        byte[] mask = new byte[w * h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                if ((gray[(top + y) * width + left + x] & 255) < limit)
                    mask[y * w + x] = 1;
        return ForteInkShape.matches(mask, w, 0, w - 1, 0, h - 1, Math.min(gap, w * .53f));
    }

    /** A freestanding italic piano glyph needs an opening chord or adjacent wedge jaws. */
    private static void recoverOpeningPiano(
            List<ScoreDynamicChange> levels, List<PrintedHairpinArrival.Level> arrivals,
            List<PlayingTechniqueDetector.Word> words, List<GrandStaffDynamics.Pair> shared,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes, byte[] prepared, byte[] original,
            int width, int height, int left, int right, int top, int bottom, int inkCount) {
        int w = right - left + 1, h = bottom - top + 1;
        if (original == null || original == prepared || original.length != prepared.length
                || w < h * .61f || w > h * .85f || inkCount < w * h * .38f || inkCount > w * h * .63f
                || shared.isEmpty()) return;
        var owner = GrandStaffDynamics.between(shared, top, bottom);
        if (owner == null || owner.index() != 0 || owner.count() != 2) return;
        float gap = owner.gap();
        if (gap < 11 || gap > 26 || h < gap * 1.65f || h > gap * 2.45f
                || top - owner.bottom() < gap * 3 || top - owner.bottom() > gap * 6
                || left < gap || right + gap * 1.45f >= width || bottom + gap * .3f >= height) return;
        var at = slot(right / (float) width, owner, measures, notes, width, height);
        if (at == null || onsetKind(at, owner, notes) != 2 || at.position > .20f) return;
        var bar = measures.get(at.measure);
        float x = (bar.left() + at.position * (bar.right() - bar.left())) * width;
        if (x < left + w * .6f || x - right > gap * .52f) return;
        for (var note : notes)
            if (note.measureIndex() == at.measure && note.staffIndex() == owner.index()
                    && note.staffCount() == owner.count()
                    && (at.position - note.positionInMeasure()) * (bar.right() - bar.left()) * width
                            > owner.gap() * .22f
                    && note.kind() == ScoreNoteEvent.Kind.PITCHED
                    && (note.articulations() & NoteOrnament.GRACE) == 0) return;
        if (!clearBeforePiano(prepared, width, left, top, h, gap)
                || !clearBeforePiano(original, width, left, top, h, gap)
                || !italicPianoBowl(prepared, width, left, top, w, h)
                || !italicPianoBowl(original, width, left, top, w, h)) return;
        if (!openingPianoChord(notes, owner, at, (bar.right() - bar.left()) * width)
                && !(openPrintedJaws(prepared, width, right, top, bottom, gap)
                        && openPrintedJaws(original, width, right, top, bottom, gap))) return;
        var word = new PlayingTechniqueDetector.Word("p", left / (float) width, top / (float) height,
                (right + 1) / (float) width, (bottom + 1) / (float) height);
        if (words.stream().anyMatch(old -> Float.isFinite(level(old.text()))
                && CompoundDynamicEvidence.overlaps(old, word))) return;
        if (addChange(levels, owner, at, at, level("p"), 0, true))
            arrivals.add(new PrintedHairpinArrival.Level(word, owner, at.measure, at.position, true));
    }

    private static boolean openingPianoChord(List<ScoreNoteEvent> notes,
            PlayingTechniqueDetector.Staff owner, Slot at, float measureWidth) {
        int upperStep = Integer.MIN_VALUE;
        boolean upperChord = false, lowerQuarter = false;
        for (var note : notes) {
            if (note.measureIndex() != at.measure || note.staffCount() != owner.count()
                    || Math.abs(note.positionInMeasure() - at.position) * measureWidth > owner.gap() * .22f
                    || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || note.beamCount() != 0 || note.unbeamedDurationBeats() != 1
                    || note.augmentationDots() != 0 || note.tupletDivisor() != 1
                    || (note.articulations() & NoteOrnament.GRACE) != 0) continue;
            if (note.staffIndex() == owner.index()) {
                if (upperStep != Integer.MIN_VALUE && upperStep != note.staffStep()) upperChord = true;
                upperStep = note.staffStep();
            } else if (note.staffIndex() == owner.index() + 1) {
                lowerQuarter = true;
            }
        }
        return upperChord && lowerQuarter;
    }

    private static boolean clearBeforePiano(byte[] gray, int width, int left, int top, int h, float gap) {
        int first = left - Math.round(gap * .72f), last = left - Math.round(gap * .12f);
        int dark = 0, rows = 0;
        for (int y = top + Math.round(h * .12f); y <= top + Math.round(h * .83f); y++) {
            if (rowTone(gray, width, y, first, last, false) < 145) dark++;
            rows++;
        }
        return dark <= rows * .13f;
    }

    private static boolean italicPianoBowl(byte[] gray, int width, int left, int top, int w, int h) {
        int a = left + Math.round(w * .28f), b = left + Math.round(w * .46f);
        int c = left + Math.round(w * .50f), d = left + Math.round(w * .68f);
        int e = left + Math.round(w * .74f), f = left + Math.round(w * .90f);
        int open = 0, count = 0;
        for (int y = top + Math.round(h * .22f); y <= top + Math.round(h * .48f); y++) {
            int leftArm = rowTone(gray, width, y, a, b, false);
            int rightArm = rowTone(gray, width, y, e, f, false);
            int hole = rowTone(gray, width, y, c, d, true);
            if (Math.max(leftArm, rightArm) < 135 && hole >= 149
                    && hole - Math.max(leftArm, rightArm) >= 52) open++;
            count++;
        }
        if (open < count * .68f) return false;
        int upper = top + Math.round(h * .09f), lower = top + Math.round(h * .55f);
        if (rowTone(gray, width, upper, c, d, true) >= 141
                || rowTone(gray, width, lower, c, d, true) >= 145) return false;
        int descender = 0, stem = left + Math.round(w * .16f);
        for (int y = top + Math.round(h * .68f); y <= top + Math.round(h * .88f); y++)
            if (rowTone(gray, width, y, stem, b, false) < 139
                    && rowTone(gray, width, y, d, f, false) >= 177) descender++;
        return descender >= h * .16f;
    }

    private static boolean openPrintedJaws(byte[] gray, int width, int right, int top, int bottom, float gap) {
        int first = right + Math.round(gap * .34f), last = right + Math.round(gap * 1.08f);
        int upper = top + Math.round(gap * .46f), lower = bottom - Math.round(gap * .11f);
        int hits = 0;
        for (int x = first; x <= last; x++) {
            int a = 255, b = 255;
            for (int dy = -2; dy <= 2; dy++) {
                a = Math.min(a, gray[(upper + dy) * width + x] & 255);
                b = Math.min(b, gray[(lower + dy) * width + x] & 255);
            }
            int paper = gray[((upper + lower) / 2) * width + x] & 255;
            if (a < 176 && b < 176 && paper - Math.max(a, b) >= 35) hits++;
        }
        return hits >= (last - first + 1) * .72f;
    }

    private static int rowTone(byte[] gray, int width, int y, int first, int last, boolean light) {
        int v = light ? 0 : 255;
        for (int x = first; x <= last; x++) {
            int tone = gray[y * width + x] & 255;
            v = light ? Math.max(v, tone) : Math.min(v, tone);
        }
        return v;
    }



    private static int nextDirectionInk(byte[] gray, int start) {
        int p = start;
        while (PackedRasterBytes.PREFER_PACKED_DIRECTION_SCAN && p <= gray.length - Long.BYTES) {
            long word = PackedRasterBytes.readLittleEndian(gray, p);
            // With each high bit set, subtracting 17 stays within each byte.
            // Both high-bit tests pass only when all eight tones are at least 145.
            long highBits = 0x8080808080808080L;
            if (((word & (word - 0x1111111111111111L)) & highBits) != highBits) {
                int end = p + Long.BYTES;
                for (; p < end; p++)
                    if ((gray[p] & 255) < 145) return p;
            } else {
                p += Long.BYTES;
            }
        }
        while (p < gray.length && (gray[p] & 255) >= 145) p++;
        return p;
    }

    static Detection detectDirectionCore(
            List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            byte[] gray,
            int width,
            int height,
            byte[] ownershipGray,
            boolean paperProposals) {
        return detectDirectionCore(words, staffs, measures, notes, gray, width, height,
                ownershipGray, paperProposals, null);
    }

    private static Detection detectDirectionCore(
            List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            byte[] gray,
            int width,
            int height,
            byte[] ownershipGray,
            boolean paperProposals, byte[] original) {
        List<ScoreDynamicChange> result = new ArrayList<>();
        var compounds = new HashMap<ScoreDynamicChange, PlayingTechniqueDetector.Word>();
        var arrivalLevels = new ArrayList<PrintedHairpinArrival.Level>();
        var openPairs = new LinkedHashMap<ScoreDynamicChange, OpenHairpinPairs.Shape>();
        Set<ScoreDynamicChange> closedDiminuendos = null;
        List<CompleteOpposedHairpinPair.Shape> completeOpposedShapes = List.of();
        List<CompleteFaintHairpinArms.Shape> completeFaintShapes = List.of();
        List<ShadedHairpinFragments.Shape> interruptedLongShapes = List.of();
        List<FlatClosing> flatClosingShapes = List.of();
        Map<ScoreDynamicChange, PlayingTechniqueDetector.Word> lexicalWords = new HashMap<>();
        Map<String, ScoreExpressiveEvent> hairpinCaptions = new LinkedHashMap<>();
        float minimumGap = Float.MAX_VALUE, maximumGap = 0;
        for (var staff : staffs)
            if (Float.isFinite(staff.gap()) && staff.gap() > 0) {
                minimumGap = Math.min(minimumGap, staff.gap());
                maximumGap = Math.max(maximumGap, staff.gap());
            }
        var shared = GrandStaffDynamics.bracedPairs(staffs, measures, gray, width, height, original);
        var directionFloors = new DirectionFloors(staffs, notes, measures, height);
        ContextualMfAdmission contextualMf = null;
        for (var word : words) {
            boolean compound = CompoundDynamicEvidence.qualified(word);
            float db = compound ? level("f") : level(word.text());
            if (!Float.isFinite(db)) continue;
            if (PrintedDynamicNoteOwnership.containsBeamedHead(word, measures, notes)) continue;
            if (PrintedDynamicNoteOwnership.containsOwnedMordent(
                    word, staffs, measures, notes, ownershipGray, width, height, original)) continue;
            var owner = directionFloors.owner(word.top() * height, word.bottom() * height);
            if (owner == null)
                owner =
                        PrintedDirectionStaff.at(
                                staffs,
                                measures,
                                notes,
                                ownershipGray,
                                width,
                                height,
                                (word.left() + word.right()) * width * .5f,
                                word.top() * height,
                                word.bottom() * height);
            if (owner == null)
                owner =
                        provedLowerWordOwner(
                                word, staffs, measures, notes, ownershipGray, width, height);
            if (owner == null) continue;
            if (word.bottom() - word.top() > owner.gap() * 3 / height
                    && !ShadedTallDynamicWord.proved(
                            word, ownershipGray, width, height, owner.gap())) {
                if (!"mf".equalsIgnoreCase(word.text())) continue;
                if (contextualMf == null)
                    contextualMf =
                            new ContextualMfAdmission(
                                    ownershipGray, width, height, staffs, measures, notes);
                if (!contextualMf.proved(word, owner)) continue;
            }
            if (uprightChordF(word, staffs, ownershipGray, width, height)) continue;
            if (BoxedRehearsalF.proved(word, owner, staffs, ownershipGray, width, height)) continue;
            var common =
                    GrandStaffDynamics.directionPart(
                            shared, owner, word.top() * height, word.bottom() * height);
            var target = common == null ? owner : common;
            float anchor = literalAnchor(word, target, measures, notes, width, height);
            var at = slot(anchor, target, measures, notes, width, height);
            if (at == null) continue;
            int onset = onsetKind(at, target, notes);
            if (onset == 0) {
                float adjusted =
                        PrintedDynamicInkColumn.anchor(
                                word,
                                target,
                                measures,
                                notes,
                                ownershipGray,
                                width,
                                height,
                                anchor,
                                at.measure());
                if (Float.floatToIntBits(adjusted) != Float.floatToIntBits(anchor)) {
                    at = slot(adjusted, target, measures, notes, width, height);
                    if (at == null) continue;
                    onset = onsetKind(at, target, notes);
                }
            }
            if (onset == 0 && !compound && common == null && at.measure() == 0) {
                var chord = openingForteChord(word, target, measures.get(0), notes,
                        ownershipGray, original, width, height);
                if (chord != null) {
                    at = chord;
                    onset = 2;
                }
            }
            if (compound) {
                if (onset != 0)
                    addCompound(result, compounds, word, target, at, common != null);
                continue;
            }
            boolean added = addChange(result, target, at, at, db, 0, common != null);
            if (ownershipGray != null
                    && ownershipGray.length == (long) width * height
                    && containsInk(word, ownershipGray, width, height)
                    && (added || hasExactLevel(result, target, at, db))) {
                arrivalLevels.add(
                        new PrintedHairpinArrival.Level(
                                word, target, at.measure, at.position, onset == 2));
            }
        }
        if (gray != null && gray.length == width * height) {
            boolean originalRaster = gray == ownershipGray;
            int firstInk = nextDirectionInk(gray, 0);
            var components = new PackedInkFlood(gray, width, height, 145, 2, firstInk);
            int[] queue = components.queue;
            var completeFaint =
                    paperProposals && originalRaster
                            ? new CompleteFaintHairpinArms.Page(gray, width, height, staffs)
                            : null;
            var strokes = new ArrayList<HairpinContinuation.Stroke>();
            var wedges = new ArrayList<HairpinContinuation.Wedge>();
            var fragments = new ArrayList<ShadedHairpinFragments.Rail>();
            var faintPairCores = new ArrayList<ShadedHairpinFragments.Rail>();
            var completeOpposed =
                    originalRaster
                            ? new CompleteOpposedHairpinPair.Collector(gray, width, height)
                            : null;
            int n;
            while ((n = components.next()) != 0) {
                int left = components.left, right = components.right, top = components.top, bottom = components.bottom;
                int w = right - left + 1, h = bottom - top + 1;
                if (paperProposals && w < h * .6f)
                    recoverCurvedForte(result, arrivalLevels, words, staffs, measures, notes, gray, original,
                            width, height, left, right, top, bottom, n);
                if (paperProposals && originalRaster && w < h)
                    recoverOpeningPiano(result, arrivalLevels, words, shared, measures, notes,
                            gray, original, width, height, left, right, top, bottom, n);
                var owner = directionFloors.componentOwner(top, bottom);
                if (owner == null
                        && w >= minimumGap * 3
                        && h <= maximumGap * 3
                        && w >= h * 2.5f)
                    owner =
                            PrintedDirectionStaff.at(
                                    staffs,
                                    measures,
                                    notes,
                                    ownershipGray,
                                    width,
                                    height,
                                    (left + right) * .5f,
                                    top,
                                    bottom);
                if (owner == null) owner = HairpinContinuation.distantOwner(staffs, top, bottom);
                if (owner == null) continue;
                float gap = owner.gap();
                if (completeFaint != null)
                    completeFaint.candidate(owner, queue, n, left, right, top, bottom);
                // Compact hairpins beside a printed level can have a steeper opening.
                // Isolated >/< still need the ordinary long, shallow shape.
                boolean compactSize = w >= gap * 3 && w <= gap * 6 && h <= gap * 1.75f;
                boolean qualifiedShort =
                        compactSize && w >= h * 2.5f
                                && precedingPrintedLevel(
                                        words, gray, width, height, left, top, bottom, gap);
                float maxComponentInk = w * Math.max(8, gap);
                boolean shadedFragment = !originalRaster
                        && w >= gap * 2 && h <= gap * 3 && n <= maxComponentInk;
                boolean tooShort = !qualifiedShort && (w < gap * 4 || w < h * 4);
                boolean tooLarge = h > gap * 3 || n > maxComponentInk;
                if (completeFaint != null
                        && compactSize
                        && (qualifiedShort
                                || w < h * 2.5f
                                        && precedingPrintedLevel(
                                                words,
                                                ownershipGray,
                                                width,
                                                height,
                                                left,
                                                top,
                                                bottom,
                                                gap)))
                    completeFaint.compactCandidate(owner, queue, n, left, right, top, bottom);
                boolean opposedCandidate = completeOpposed != null && tooShort;
                boolean faintPairCore = originalRaster
                        && w >= gap * 2
                        && h <= gap
                        && w >= h * 4
                        && n <= maxComponentInk;
                boolean possibleSystemEnd = originalRaster && w < h * 4 && w >= h * 3
                        && w >= gap * 4 && w <= gap * 8 && h <= gap * 2 && top > owner.bottom();
                boolean possibleHairpin = !tooLarge && (!tooShort || possibleSystemEnd);
                boolean curved = CurvedHairpinInk.eligible(original, gray, width, height,
                        owner, measures, left, right, top, bottom, n);
                int boundedEnd = CurvedHairpinInk.adjacentBarEnd(original, gray, width, height,
                        owner, measures, left, right, top, bottom, n);
                if (!opposedCandidate && !faintPairCore && !shadedFragment && !possibleHairpin
                        && !curved && boundedEnd < 0) continue;
                int[] upper = new int[w], lower = new int[w];
                Arrays.fill(upper, Integer.MAX_VALUE);
                Arrays.fill(lower, Integer.MIN_VALUE);
                for (int i = 0; i < n; i++) {
                    int pixel = queue[i], y = pixel / width;
                    int x = pixel - y * width - left;
                    upper[x] = Math.min(upper[x], y);
                    lower[x] = Math.max(lower[x], y);
                }
                if (opposedCandidate)
                    completeOpposed.candidate(owner, left, right, top, bottom, n, upper, lower);
                if (faintPairCore)
                    faintPairCores.addAll(
                            ShadedHairpinFragments.pieces(owner, left, right, upper, lower));
                if (shadedFragment)
                    fragments.addAll(
                            ShadedHairpinFragments.pieces(owner, left, right, upper, lower));
                if (boundedEnd >= 0 && hairpinDirection(upper, lower, gap) == 0) {
                    var bounded = CurvedHairpinInk.proveAcrossBar(gray, original, width, height, owner,
                            measures, notes, boundedEnd, left, right, top, bottom, upper, lower);
                    if (bounded != null) {
                        var onset = slot(left / (float) width, owner, measures, notes, width, height);
                        if (onset != null && onset.measure == bounded.measure() - 1
                                && onsetKind(onset, owner, notes) == 2) {
                            addChange(result, owner, onset, new Slot(bounded.measure(), 1),
                                    0, bounded.direction(), false);
                            continue;
                        }
                    }
                }
                if (!possibleHairpin && !curved) continue;
                int direction = 0;
                if (tooShort && !curved) {
                    direction = hairpinDirection(upper, lower, gap);
                    if (direction == 0
                            || !openHairpinInterior(gray, width, left, upper, lower, gap)
                            || !PrintedHairpinBoundary.atSystemEnd(
                                    gray, width, height, owner, measures, left, right)) continue;
                }

                if (qualifiedShort && !openHairpinInterior(gray, width, left, upper, lower, gap))
                    continue;
                var stroke = HairpinContinuation.stroke(owner, left, right, upper, lower);
                if (stroke != null) strokes.add(stroke);
                if (h < gap * .4) continue;
                if (!tooShort) direction = hairpinDirection(upper, lower, gap);
                int curvedDirection = 0;
                if (direction == 0 && curved) {
                    curvedDirection = CurvedHairpinInk.prove(gray, original,
                            width, height, left, right, top, bottom, upper, lower, gap);
                    direction = curvedDirection;
                }
                if (direction == 0 && possibleHairpin)
                    direction = unequalHairpinTips(gray, original, width, height,
                            left, right, top, bottom, upper, lower, gap);
                int literalDirection = direction;
                if (direction == 0) {
                    var faint =
                            FaintHairpinArms.recover(
                                    gray, width, height, queue[0], left, right, top, bottom, upper,
                                    lower, gap);
                    if (faint != null) {
                        var recoveredOwner = directionFloors.owner(faint.top(), faint.bottom());
                        if (recoveredOwner == null)
                            recoveredOwner =
                                    PrintedDirectionStaff.at(
                                            staffs,
                                            measures,
                                            notes,
                                            ownershipGray,
                                            width,
                                            height,
                                            (left + right) * .5f,
                                            faint.top(),
                                            faint.bottom());
                        if (recoveredOwner == null)
                            recoveredOwner =
                                    HairpinContinuation.distantOwner(
                                            staffs, faint.top(), faint.bottom());
                        if (owner.equals(recoveredOwner)) {
                            top = faint.top();
                            bottom = faint.bottom();
                            upper = faint.upper();
                            lower = faint.lower();
                            direction = faint.direction();
                        }
                    }
                }
                var common = GrandStaffDynamics.directionPart(shared, owner, top, bottom);
                if (direction != 0) {
                    int priorPairResultSize = result.size();
                    boolean terminal = false;
                    if ((curvedDirection != 0 || literalDirection == 1) && common == null) {
                        var from = slot(left / (float) width, owner, measures, notes, width, height);
                        var to = slot(right / (float) width, owner, measures, notes, width, height);
                        if (from != null && to != null && from.measure() == to.measure()
                                && to.position() >= .96f && to.position() < 1f
                                && (curvedDirection != 0
                                        ? CurvedHairpinInk.provedTerminalSeparator(gray, original, width, height,
                                                owner, measures, notes, to.measure(), right)
                                        : to.position() >= .97f && onsetKind(from, owner, notes) == 2
                                                && CurvedHairpinInk.openCrescendoEndsAtDivider(gray, original,
                                                        width, height, owner, measures, notes, to.measure(),
                                                        left, right, top, bottom, upper, lower))) {
                            addChange(result, owner, from, new Slot(to.measure(), 1), 0, direction, false);
                            terminal = true;
                        }
                    }
                    if (!terminal)
                        addWithArrival(
                                result,
                                common == null ? owner : common,
                                left / (float) width,
                                right / (float) width,
                                0,
                                direction,
                                measures,
                                notes,
                                width,
                                height,
                                common != null,
                                arrivalLevels,
                                ownershipGray);
                    if (!terminal && literalDirection == -1 && common == null
                            && result.size() > priorPairResultSize) {
                        var observed = result.get(priorPairResultSize);
                        var onset = slot(left / (float) width, owner, measures, notes, width, height);
                        if (onset != null && onsetKind(onset, owner, notes) == 2
                                && (observed.endMeasureIndex() == onset.measure + 1
                                        || observed.endMeasureIndex() == onset.measure
                                                && observed.endPosition() >= .95f)
                                && CurvedHairpinInk.closesBeforeDivider(gray, original, width, height, owner,
                                        measures, notes, onset.measure, left, right, top, bottom, upper, lower)) {
                            if (closedDiminuendos == null) closedDiminuendos = new HashSet<>();
                            closedDiminuendos.add(observed);
                        }
                    }
                    if (completeOpposed != null
                            && common == null
                            && literalDirection != 0
                            && result.size() > priorPairResultSize)
                        completeOpposed.acceptedLong(
                                owner, left, right, top, bottom, n, upper, lower);
                    if (common == null) {
                        int a = Math.min(w - 1, Math.max(0, w / 20)),
                                b = Math.max(0, w - 1 - w / 20);
                        if (upper[a] != Integer.MAX_VALUE && upper[b] != Integer.MAX_VALUE)
                            wedges.add(
                                    new HairpinContinuation.Wedge(
                                            owner,
                                            left,
                                            right,
                                            lower[a] - upper[a],
                                            lower[b] - upper[b],
                                            direction,
                                            direction == 1 && HairpinContinuation.pairedOutgoing(
                                                    original, gray, width, height, owner, measures,
                                                    left, right, upper, lower)));
                    }
                }
            }
            if (completeOpposed != null) completeOpposedShapes = completeOpposed.finish();
            if (completeFaint != null) completeFaintShapes = completeFaint.finish();
            if (paperProposals && originalRaster)
                interruptedLongShapes = ShadedHairpinFragments.recoverLongInterrupted(
                        faintPairCores, ownershipGray, original, width, height);
            if (paperProposals && originalRaster)
                flatClosingShapes = flatClosingDiminuendos(
                        faintPairCores, measures, notes, ownershipGray, original, width, height);
            for (var shape : FaintHairpinPair.recover(faintPairCores, ownershipGray, width, height))
                addWithArrival(
                        result,
                        shape.staff(),
                        shape.left() / (float) width,
                        shape.right() / (float) width,
                        0,
                        shape.direction(),
                        measures,
                        notes,
                        width,
                        height,
                        false,
                        arrivalLevels,
                        ownershipGray);
            if (paperProposals)
                recoverStaffJoinedDiminuendos(result, arrivalLevels, shared, staffs, measures, notes,
                        ownershipGray, original, width, height);
            for (var shape : OpenHairpinPairs.detect(ownershipGray, width, height, staffs)) {
                // The paired arms were traced in the space below this upper staff.
                boolean common = shape.staff().count() == 2
                        && shared.stream().anyMatch(pair -> pair.upper().equals(shape.staff()));
                var proposed = new ArrayList<ScoreDynamicChange>();
                addWithArrival(
                        proposed,
                        shape.staff(),
                        shape.left() / (float) width,
                        shape.right() / (float) width,
                        0,
                        shape.direction(),
                        measures,
                        notes,
                        width,
                        height,
                        common,
                        arrivalLevels,
                        ownershipGray);
                for (var change : proposed) {
                    double a = change.measureIndex() + change.positionInMeasure();
                    double b = change.endMeasureIndex() + change.endPosition();
                    boolean retained = false;
                    for (var old : result) {
                        if (old.direction() != change.direction()
                                || !sameDynamicPart(old, shape.staff(), common)) continue;
                        double c = old.measureIndex() + old.positionInMeasure();
                        double d = old.endMeasureIndex() + old.endPosition();
                        double overlap = Math.min(b, d) - Math.max(a, c);
                        if (overlap > 0 && overlap >= Math.min(b - a, d - c) * .8) {
                            retained = true;
                            break;
                        }
                    }
                    if (!retained) {
                        result.add(change);
                        openPairs.put(change, shape);
                    }
                }
            }
            for (var shape :
                    ShadedHairpinFragments.recover(fragments, ownershipGray, width, height))
                addWithArrival(
                        result,
                        shape.staff(),
                        shape.left() / (float) width,
                        shape.right() / (float) width,
                        0,
                        shape.direction(),
                        measures,
                        notes,
                        width,
                        height,
                        false,
                        arrivalLevels,
                        ownershipGray);
            for (var link :
                    HairpinContinuation.links(
                            wedges, strokes, staffs, measures, notes, gray, original, width, height)) {
                var from =
                        slot(
                                link.from().left() / (float) width,
                                link.from().staff(),
                                measures,
                                notes,
                                width,
                                height);
                var end = link.boundedMeasure() >= 0 ? new Slot(link.boundedMeasure(), 1)
                        : slot(
                                link.right() / (float) width,
                                link.staff(),
                                measures,
                                notes,
                                width,
                                height);
                if (from == null || end == null) continue;
                var originalEnd =
                        slot(
                                link.from().right() / (float) width,
                                link.from().staff(),
                                measures,
                                notes,
                                width,
                                height);
                boolean interrupted = false;
                for (var level : result)
                    if (level.direction() == 0
                            && sameDynamicPart(level, link.staff(), false)
                            && originalEnd != null
                            && (level.measureIndex() > originalEnd.measure
                                    || level.measureIndex() == originalEnd.measure
                                            && level.positionInMeasure() > originalEnd.position)
                            && (level.measureIndex() < end.measure
                                    || level.measureIndex() == end.measure
                                            && level.positionInMeasure() < end.position))
                        interrupted = true;
                if (interrupted) continue;
                // A nearby explicit level on this row supplies the arrival anchor.
                for (var level : result)
                    if (link.boundedMeasure() < 0 && level.direction() == 0
                            && sameDynamicPart(level, link.staff(), false)
                            && level.measureIndex() >= end.measure
                            && level.measureIndex() <= end.measure + 1) {
                        var region = measures.get(level.measureIndex());
                        float y = (link.staff().top() + link.staff().bottom()) * .5f / height;
                        float x =
                                (region.left()
                                                + level.positionInMeasure()
                                                        * (region.right() - region.left()))
                                        * width;
                        if (y >= region.top()
                                && y <= region.bottom()
                                && x >= link.right()
                                && x - link.right() <= link.staff().gap() * 4)
                            end = new Slot(level.measureIndex(), level.positionInMeasure());
                    }
                for (int i = 0; i < result.size(); i++) {
                    var old = result.get(i);
                    if (old.direction() == link.from().direction()
                            && old.measureIndex() == from.measure
                            && Math.abs(old.positionInMeasure() - from.position) < .001
                            && sameDynamicPart(old, link.from().staff(), false))
                        result.set(
                                i,
                                new ScoreDynamicChange(
                                        old.measureIndex(),
                                        old.positionInMeasure(),
                                        old.staffIndex(),
                                        old.staffCount(),
                                        end.measure,
                                        end.position,
                                        old.decibels(),
                                        old.direction(),
                                        old.sharedStaffs(),
                                        old.fixedTarget(),
                                        old.sharedTiming()));
                }
            }
            if (completeOpposed != null && paperProposals)
                joinAdjacentHairpins(result, completeOpposed.handoffs(original), measures, notes, width, height);
        }
        // Written cresc./dim. continues across systems until the next printed level (or
        // the page boundary). Do not invent geometry-sized note durations for the ramp.
        var dashedEnds = new HashMap<PlayingTechniqueDetector.Word, Integer>();
        if (paperProposals)
            for (var word : words) {
                if (!PrintedCrescendoDashes.caption(word.text())) continue;
                var owner = directionFloors.owner(word.top() * height, word.bottom() * height);
                if (owner == null) continue;
                float center = (owner.top() + owner.bottom()) * .5f / height;
                int endMeasure = -1;
                for (int i = 0; i < measures.size(); i++) {
                    var region = measures.get(i);
                    if (center >= region.top() && center <= region.bottom()
                            && (endMeasure < 0 || region.right() > measures.get(endMeasure).right()))
                        endMeasure = i;
                }
                int nextMeasure = endMeasure + 1;
                if (endMeasure < 0 || nextMeasure >= measures.size()) continue;
                var nextRegion = measures.get(nextMeasure);
                PlayingTechniqueDetector.Staff nextStaff = null;
                for (var lane : staffs) {
                    float nextCenter = (lane.top() + lane.bottom()) * .5f / height;
                    if (lane.top() > owner.top() && lane.index() == owner.index()
                            && lane.count() == owner.count() && nextCenter >= nextRegion.top()
                            && nextCenter <= nextRegion.bottom()) {
                        nextStaff = lane;
                        break;
                    }
                }
                if (nextStaff == null) continue;
                float nextAttack = Float.POSITIVE_INFINITY;
                for (var note : notes)
                    if (note.measureIndex() == nextMeasure && note.staffIndex() == owner.index()
                            && note.staffCount() == owner.count())
                        nextAttack = Math.min(nextAttack,
                                (nextRegion.left() + note.positionInMeasure()
                                        * (nextRegion.right() - nextRegion.left())) * width);
                if (!Float.isFinite(nextAttack) || !PrintedCrescendoDashes.reachesBarline(
                        word, gray, width, height, owner.gap(),
                        Math.round(measures.get(endMeasure).right() * width))) continue;
                if (!PrintedCrescendoDashes.resumes(gray, width, height, nextStaff.gap(),
                        nextAttack, nextStaff.bottom()))
                    dashedEnds.put(word, endMeasure);
            }
        if (paperProposals)
            for (var word : words) {
                Integer printedEnd = dashedEnds.get(word);
                int direction = printedEnd == null ? textDirection(word.text()) : 1;
                if (printedEnd == null && direction == 1 && dashedEnds.keySet().stream().anyMatch(
                        full -> word.left() >= full.left() && word.right() <= full.right()
                                && word.top() >= full.top() && word.bottom() <= full.bottom()))
                    continue;
                if (direction == 0) continue;
                // The broad and tight OCR passes can return the same token with nested boxes.
                // Keep the tighter printed onset when the boxes cover the same short word.
                if (printedEnd == null && words.stream().anyMatch(tight ->
                        word.text().strip().equalsIgnoreCase(tight.text().strip())
                                && tight.left() >= word.left() && tight.right() <= word.right()
                                && tight.top() >= word.top() && tight.bottom() <= word.bottom()
                                && tight.right() - tight.left() >= (word.right() - word.left()) * .65f
                                && tight.bottom() - tight.top() >= (word.bottom() - word.top()) * .5f
                                && (tight.right() - tight.left()) * (tight.bottom() - tight.top())
                                        < (word.right() - word.left()) * (word.bottom() - word.top()) * .85f))
                    continue;
                var owner = directionFloors.owner(word.top() * height, word.bottom() * height);
                if (owner == null) continue;
                var common =
                        GrandStaffDynamics.directionPart(
                                shared, owner, word.top() * height, word.bottom() * height);
                if (common != null) owner = common;
                Slot a = slot(word.left(), owner, measures, notes, width, height);
                if (a == null) continue;
                var wordAttack = printedDiminuendoAttack(word, a, owner, measures, notes, gray, original, width, height);
                if (wordAttack != null) a = wordAttack;
                // A direction printed beside an absolute level begins with that level.
                for (var c : result)
                    if (c.direction() == 0
                            && c.measureIndex() == a.measure
                            && c.staffIndex() == owner.index()
                            && c.positionInMeasure() <= a.position
                            && a.position - c.positionInMeasure()
                                    < owner.gap()
                                            * 5
                                            / (width
                                                    * (measures.get(a.measure).right()
                                                            - measures.get(a.measure).left())))
                        a = new Slot(a.measure, c.positionInMeasure());
                Slot end = new Slot(printedEnd == null ? measures.size() - 1 : printedEnd, 1);
                for (var c : result)
                    if (c.direction() == 0
                            && sameDynamicPart(c, owner, common != null)
                            && (c.measureIndex() > a.measure
                                    || c.measureIndex() == a.measure
                                            && c.positionInMeasure() > a.position + .025f)
                            && (c.measureIndex() < end.measure
                                    || c.measureIndex() == end.measure
                                            && c.positionInMeasure() < end.position))
                        end = new Slot(c.measureIndex(), c.positionInMeasure());
                ScoreDynamicChange duplicate = null;
                for (var c : result)
                    if (c.direction() == direction
                            && c.measureIndex() == a.measure
                            && c.staffIndex() == owner.index()
                            && Math.abs(c.positionInMeasure() - a.position) < .025f) {
                        duplicate = c;
                        break;
                    }
                if (duplicate != null && printedEnd == null
                        && duplicate.staffCount() == owner.count()
                        && !lexicalWords.containsKey(duplicate)
                        && word.text().strip().matches("(?i)dimin[.]?")
                        && onsetKind(new Slot(duplicate.measureIndex(), duplicate.positionInMeasure()),
                                owner, notes) == 2) {
                    // Keep the literal caption at the proved wedge start without adding another ramp.
                    String target = ExpressionColumns.target(duplicate.measureIndex(), owner.index(),
                            owner.count(), duplicate.positionInMeasure(), false);
                    String id = HAIRPIN_CAPTION + target;
                    hairpinCaptions.putIfAbsent(id, new ScoreExpressiveEvent(id,
                            ScoreExpressiveEvent.Kind.UNRESOLVED_DIRECTION,
                            Optional.empty(), Optional.empty(), ScoreExpressiveEvent.Scope.UNRESOLVED,
                            owner.index(), owner.count(), Optional.of(target),
                            ScoreExpressiveEvent.Strength.UNSPECIFIED, "",
                            List.of(new ScoreExpressiveEvent.Evidence(ScoreExpressionDetector.SOURCE, 0,
                                    word.left(), owner.index(), owner.count(), word.text().strip()))));
                }
                if (duplicate == null && (end.measure > a.measure || end.position > a.position)) {
                    var change =
                            new ScoreDynamicChange(
                                    a.measure,
                                    a.position,
                                    owner.index(),
                                    owner.count(),
                                    end.measure,
                                    end.position,
                                    0,
                                    direction,
                                    common != null);
                    result.add(change);
                    if (printedEnd == null)
                        lexicalWords.put(change, word);
                }
            }
        // A keyboard brace inside an ensemble shares only its two staves, not the
        // soloist or every other part. Materialize those lanes in the existing wire format.
        List<ScoreDynamicChange> scoped = new ArrayList<>();
        List<ScoreExpressiveEvent> events = new ArrayList<>(hairpinCaptions.values());
        for (var c : result) {
            int first = scoped.size();
            if (c.sharedStaffs() && c.staffCount() > 2) {
                for (int staff = c.staffIndex(); staff <= c.staffIndex() + 1; staff++)
                    scoped.add(
                            new ScoreDynamicChange(
                                    c.measureIndex(),
                                    c.positionInMeasure(),
                                    staff,
                                    c.staffCount(),
                                    c.endMeasureIndex(),
                                    c.endPosition(),
                                    c.decibels(),
                                    c.direction(),
                                    false,
                                    c.fixedTarget(),
                                    false));
            } else scoped.add(c);
            var compound = compounds.get(c);
            if (compound != null)
                for (int i = first; i < scoped.size(); i++)
                    events.add(ScoreDynamicContinuation.compoundEvidence(scoped.get(i), compound.left()));
            var word = lexicalWords.get(c);
            if (word != null)
                for (int i = first; i < scoped.size(); i++)
                    events.add(
                            ScoreDynamicContinuation.evidence(
                                    scoped.get(i), word.text(), word.left()));
        }
        var paper = paperProposals && !staffs.isEmpty()
                ? RestPaperTone.estimate(gray, width, height, staffs.get(0).gap()) : null;
        if (paper != null) {
            for (float level : new float[] {340f, 190f, 180f}) {
                byte[] normalized = paper.normalize(level);
                var proposed =
                        detectDirectionCore(
                                words,
                                staffs,
                                measures,
                                notes,
                                normalized,
                                width,
                                height,
                                gray,
                                false, null);
                for (var change : proposed.changes()) {
                    if (change.direction() == 0) continue;
                    boolean claimed = false;
                    for (var old : scoped)
                        if (old.direction() == change.direction()
                                && old.measureIndex() == change.measureIndex()
                                && old.staffIndex() == change.staffIndex()
                                && old.staffCount() == change.staffCount()
                                && Math.abs(
                                                old.positionInMeasure()
                                                        - change.positionInMeasure())
                                        < .06f) claimed = true;
                        else if (old.direction() == change.direction()
                                && old.staffIndex() == change.staffIndex()
                                && old.staffCount() == change.staffCount()
                                && old.sharedStaffs() == change.sharedStaffs()
                                && old.measureIndex() == change.measureIndex()
                                && old.endMeasureIndex() == change.endMeasureIndex()
                                && old.positionInMeasure() < change.positionInMeasure()
                                && Math.abs(old.endPosition() - change.endPosition()) < .012f
                                && change.endPosition() > change.positionInMeasure()
                                && change.endMeasureIndex() == change.measureIndex())
                            claimed = true;
                    if (!claimed) scoped.add(change);
                }
            }
        }
        // Complete optional pairs never participate in any legacy recovery or normalization.
        // Use the same conservative claim window as the normalized recovery immediately above.
        for (var shape : completeOpposedShapes) {
            var proposed = new ArrayList<ScoreDynamicChange>();
            addWithArrival(
                    proposed,
                    shape.staff(),
                    shape.left() / (float) width,
                    shape.right() / (float) width,
                    0,
                    shape.direction(),
                    measures,
                    notes,
                    width,
                    height,
                    false,
                    arrivalLevels,
                    ownershipGray);
            for (var change : proposed) {
                boolean claimed = false;
                for (var old : scoped)
                    if (old.direction() == change.direction()
                            && old.measureIndex() == change.measureIndex()
                            && old.staffIndex() == change.staffIndex()
                            && old.staffCount() == change.staffCount()
                            && Math.abs(old.positionInMeasure() - change.positionInMeasure())
                                    < .06f) claimed = true;
                if (!claimed) scoped.add(change);
            }
        }
        // Every original recovery and optional opposed pair retains its claim priority.
        for (var shape : completeFaintShapes) {
            var owner = directionFloors.owner(shape.top(), shape.bottom());
            if (owner == null)
                owner =
                        PrintedDirectionStaff.at(
                                staffs,
                                measures,
                                notes,
                                ownershipGray,
                                width,
                                height,
                                (shape.left() + shape.right()) * .5f,
                                shape.top(),
                                shape.bottom());
            if (owner == null)
                owner = HairpinContinuation.distantOwner(staffs, shape.top(), shape.bottom());
            if (!shape.staff().equals(owner)
                    || GrandStaffDynamics.directionPart(shared, owner, shape.top(), shape.bottom())
                            != null) continue;
            if (shape.requiresPrintedLevel()
                    && !precedingPrintedLevel(
                            words,
                            ownershipGray,
                            width,
                            height,
                            shape.left(),
                            shape.top(),
                            shape.bottom(),
                            owner.gap())) continue;
            var proposed = new ArrayList<ScoreDynamicChange>();
            addWithArrival(
                    proposed,
                    owner,
                    shape.left() / (float) width,
                    shape.right() / (float) width,
                    0,
                    shape.direction(),
                    measures,
                    notes,
                    width,
                    height,
                    false,
                    arrivalLevels,
                    ownershipGray);
            for (var change : proposed) {
                boolean claimed = false;
                for (var old : scoped)
                    if (old.direction() == change.direction()
                            && old.measureIndex() == change.measureIndex()
                            && old.staffIndex() == change.staffIndex()
                            && old.staffCount() == change.staffCount()
                            && Math.abs(old.positionInMeasure() - change.positionInMeasure())
                                    < .06f) claimed = true;
                if (!claimed) scoped.add(change);
            }
        }
        for (var shape : interruptedLongShapes) {
            var owner = shape.staff();
            Slot from = slot(shape.left() / (float) width, owner, measures, notes, width, height);
            Slot to = slot(shape.right() / (float) width, owner, measures, notes, width, height);
            if (from == null || to == null || from.measure != to.measure || to.position <= from.position
                    || onsetKind(from, owner, notes) != 2 || onsetKind(to, owner, notes) != 2) continue;
            boolean common = shared.stream().anyMatch(pair -> pair.upper().equals(owner));
            if (scoped.stream().anyMatch(old -> old.direction() == 1 && sameDynamicPart(old, owner, common)
                    && old.measureIndex() + old.positionInMeasure() < to.measure + to.position
                    && old.endMeasureIndex() + old.endPosition() > from.measure + from.position)) continue;
            addChange(scoped, owner, from, to, 0, shape.direction(), common);
        }
        if (paperProposals) {
            var terminal = terminalDiminuendos(shared, measures, notes, ownershipGray, original, width, height);
            if (!terminal.isEmpty()) {
                var combined = new ArrayList<>(flatClosingShapes);
                combined.addAll(terminal);
                flatClosingShapes = combined;
            }
        }
        for (var shape : flatClosingShapes) {
            boolean common = shared.stream().anyMatch(pair -> pair.upper().equals(shape.owner()));
            boolean occupied = scoped.stream().anyMatch(old -> old.direction() == -1
                    && sameDynamicPart(old, shape.owner(), common)
                    && old.measureIndex() + old.positionInMeasure() < shape.end().measure + shape.end().position
                    && old.endMeasureIndex() + old.endPosition() > shape.start().measure + shape.start().position);
            if (!occupied) addChange(scoped, shape.owner(), shape.start(), shape.end(), 0, -1, common);
        }
        if (paperProposals && original != null && original != ownershipGray)
            recoverAttackBoundCrescendos(scoped, shared, measures, notes, ownershipGray, original, width, height);
        joinOpenPairs(scoped, openPairs, staffs, measures, width, height);
        if (paperProposals) for (var pair : openPairs.entrySet()) {
            var change = pair.getKey();
            if (!scoped.contains(change)) continue;
            var shape = pair.getValue();
            var staff = shape.staff();
            if (change.measureIndex() == 0 && change.positionInMeasure() <= .05f
                    && Math.abs(HairpinContinuation.leftEdge(staff, measures, height)
                            * width - shape.left()) <= staff.gap() * 2)
                ScoreDynamicContinuation.addHairpinEdge(events, change, true,
                        shape.first() / staff.gap(), shape.left() / (float) width);
            if (change.endMeasureIndex() == measures.size() - 1 && change.endPosition() >= .95f
                    && Math.abs(HairpinContinuation.rightEdge(staff, measures, height)
                            * width - shape.right()) <= staff.gap() * 2)
                ScoreDynamicContinuation.addHairpinEdge(events, change, false,
                        shape.last() / staff.gap(), shape.right() / (float) width);
        }
        // Bind the dividers after wedge pairing and recovery have used the observed shapes.
        if (closedDiminuendos != null)
            for (int i = 0; i < scoped.size(); i++) {
                var wedge = scoped.get(i);
                if (closedDiminuendos.contains(wedge))
                    scoped.set(i, new ScoreDynamicChange(wedge.measureIndex(), wedge.positionInMeasure(),
                            wedge.staffIndex(), wedge.staffCount(), wedge.measureIndex(), 1,
                            wedge.decibels(), wedge.direction(), wedge.sharedStaffs(),
                            wedge.fixedTarget(), wedge.sharedTiming()));
            }
        scoped.sort(
                Comparator.comparingInt(ScoreDynamicChange::measureIndex)
                        .thenComparingDouble(ScoreDynamicChange::positionInMeasure)
                        .thenComparingInt(c -> c.direction() == 0 ? 0 : 1));
        if (PairedDynamicWedges.RETAIN_IN_DETECTOR && paperProposals)
            PairedDynamicWedges.retain(events, arrivalLevels, measures, notes,
                    ownershipGray, width, height);
        return new Detection(scoped, events);
    }

    private static void joinAdjacentHairpins(List<ScoreDynamicChange> result,
            List<CompleteOpposedHairpinPair.Handoff> handoffs, List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes, int width, int height) {
        for (var pair : handoffs) {
            var staff = pair.staff();
            var start = slot(pair.firstLeft() / (float) width, staff, measures, notes, width, height);
            var open = slot(pair.firstRight() / (float) width, staff, measures, notes, width, height);
            var attack = slot(pair.secondLeft() / (float) width, staff, measures, notes, width, height);
            if (start == null || open == null || attack == null || start.measure != open.measure
                    || open.measure != attack.measure || open.position >= attack.position
                    || onsetKind(start, staff, notes) != 2 || onsetKind(attack, staff, notes) != 2) continue;
            var bar = measures.get(attack.measure);
            float x = (bar.left() + attack.position * (bar.right() - bar.left())) * width;
            if (x < pair.secondLeft() || x - pair.secondLeft() > staff.gap() * .95f
                    || x - pair.firstRight() > staff.gap() * 2f) continue;
            boolean earlierAttack = notes.stream().anyMatch(note -> note.measureIndex() == open.measure
                    && note.staffIndex() == staff.index() && note.staffCount() == staff.count()
                    && note.positionInMeasure() > open.position && note.positionInMeasure() < attack.position
                    && (note.articulations() & NoteOrnament.GRACE) == 0);
            if (earlierAttack) continue;
            boolean interrupted = result.stream().anyMatch(level -> level.direction() == 0
                    && sameDynamicPart(level, staff, false) && level.measureIndex() == open.measure
                    && level.positionInMeasure() > open.position && level.positionInMeasure() <= attack.position);
            if (interrupted) continue;
            long down = result.stream().filter(wedge -> wedge.direction() == -1
                    && sameDynamicPart(wedge, staff, false) && wedge.measureIndex() == attack.measure
                    && wedge.positionInMeasure() == attack.position).count();
            if (down != 1) continue;
            for (int i = 0; i < result.size(); i++) {
                var old = result.get(i);
                if (old.direction() != 1 || !sameDynamicPart(old, staff, false) || old.fixedTarget()
                        || old.measureIndex() != start.measure || old.positionInMeasure() != start.position
                        || old.endMeasureIndex() != open.measure || old.endPosition() != open.position) continue;
                result.set(i, new ScoreDynamicChange(old.measureIndex(), old.positionInMeasure(), old.staffIndex(),
                        old.staffCount(), attack.measure, attack.position, old.decibels(), old.direction(),
                        old.sharedStaffs(), old.fixedTarget(), old.sharedTiming()));
            }
        }
    }

    private static void joinOpenPairs(
            List<ScoreDynamicChange> changes,
            Map<ScoreDynamicChange, OpenHairpinPairs.Shape> shapes,
            List<PlayingTechniqueDetector.Staff> staffs, List<MeasureRegion> measures,
            int width, int height) {
        for (var from : shapes.entrySet()) {
            var first = from.getKey();
            int firstIndex = changes.indexOf(first);
            if (firstIndex < 0 || first.endPosition() < .95f) continue;
            ScoreDynamicChange next = null;
            for (var to : shapes.entrySet()) {
                var second = to.getKey();
                if (second.measureIndex() != first.endMeasureIndex() + 1
                        || second.positionInMeasure() > .05f
                        || !changes.contains(second)
                        || !HairpinContinuation.followsOnNextSystem(
                                from.getValue(), to.getValue(), staffs, measures, width, height))
                    continue;
                if (next != null) {
                    next = null;
                    break;
                }
                next = second;
            }
            if (next == null) continue;
            double boundary = first.endMeasureIndex() + first.endPosition();
            double resume = next.measureIndex() + next.positionInMeasure();
            boolean interrupted = changes.stream().anyMatch(level ->
                    level.direction() == 0 && level.staffCount() == first.staffCount()
                            && level.staffIndex() == first.staffIndex()
                            && level.measureIndex() + level.positionInMeasure() > boundary
                            && level.measureIndex() + level.positionInMeasure() <= resume);
            if (interrupted) continue;
            changes.set(firstIndex, new ScoreDynamicChange(
                    first.measureIndex(), first.positionInMeasure(), first.staffIndex(),
                    first.staffCount(), next.endMeasureIndex(), next.endPosition(),
                    first.decibels(), first.direction(), first.sharedStaffs(),
                    first.fixedTarget(), first.sharedTiming()));
            changes.remove(next);
        }
    }
    static boolean openHairpinInterior(
            byte[] gray, int width, int left, int[] upper, int[] lower, float gap) {
        int eligible = 0, open = 0;
        for (int x = 0; x < upper.length; x++) {
            if (upper[x] == Integer.MAX_VALUE || lower[x] - upper[x] < gap * .5f) continue;
            eligible++;
            if ((gray[((upper[x] + lower[x]) / 2) * width + left + x] & 255) >= 145) open++;
        }
        return eligible >= upper.length / 4 && open >= eligible * .8f;
    }

    private static boolean precedingPrintedLevel(
            List<PlayingTechniqueDetector.Word> words,
            byte[] gray,
            int width,
            int height,
            int left,
            int top,
            int bottom,
            float gap) {
        for (var word : words) {
            if (!Float.isFinite(level(word.text()))) continue;
            // A literal OCR box can include the following hairpin. Require ink
            // before the wedge, independently of ink inside the wedge itself.
            float prefixRight = Math.min(word.right(), (left - gap * .25f) / width);
            float separation = left - prefixRight * width;
            float centerDistance =
                    Math.abs((word.top() + word.bottom()) * height * .5f - (top + bottom) * .5f);
            if (word.left() * width < left
                    && left - word.left() * width <= gap * 6
                    && separation <= gap * 3
                    && centerDistance <= gap * .9f
                    && containsInk(
                            new PlayingTechniqueDetector.Word(
                                    word.text(),
                                    word.left(),
                                    word.top(),
                                    prefixRight,
                                    word.bottom()),
                            gray,
                            width,
                            height)) return true;
        }
        return false;
    }

    private static boolean sameDynamicPart(
            ScoreDynamicChange change, PlayingTechniqueDetector.Staff owner, boolean pair) {
        if (change.staffCount() != owner.count()) return false;
        int changeLast = change.staffIndex() + (change.sharedStaffs() ? 1 : 0),
                ownerLast = owner.index() + (pair ? 1 : 0);
        return change.staffIndex() <= ownerLast && owner.index() <= changeLast;
    }

    /** A pair of crossing downstems can connect a diminuendo to the preceding staff rule. */
    private record FlatClosing(Slot start, Slot end, PlayingTechniqueDetector.Staff owner) {}

    /** A compressed closing wedge runs between a beamed attack and the next printed quarter chord. */
    private static List<FlatClosing> flatClosingDiminuendos(
            List<ShadedHairpinFragments.Rail> cores, List<MeasureRegion> bars, List<ScoreNoteEvent> notes,
            byte[] prepared, byte[] original, int width, int height) {
        if (prepared == null || original == null || prepared == original
                || prepared.length != (long) width * height || original.length != prepared.length)
            return List.of();
        var result = new ArrayList<FlatClosing>();
        for (var lower : cores) {
            var owner = lower.staff();
            float gap = owner.gap();
            double y = lower.intercept() + lower.slope() * lower.left();
            if (owner.index() != 0 || owner.count() != 2 || gap < 10 || gap > 25
                    || lower.right() - lower.left() < gap * 3 || Math.abs(lower.slope()) > .035
                    || y < owner.bottom() + gap * 1.25 || y > owner.bottom() + gap * 4.8) continue;
            var lane = slot(lower.left() / (float) width, owner, bars, notes, width, height);
            if (lane == null) continue;
            var bar = bars.get(lane.measure);
            float bw = (bar.right() - bar.left()) * width;
            float startDistance = gap * 1.3f;
            ScoreNoteEvent start = null;
            for (var note : notes) {
                if (note.measureIndex() != lane.measure || note.staffIndex() != 0
                        || note.staffCount() != 2 || note.kind() != ScoreNoteEvent.Kind.PITCHED
                        || note.beamCount() == 0 || (note.articulations() & NoteOrnament.GRACE) != 0) continue;
                float x = bar.left() * width + note.positionInMeasure() * bw;
                float distance = Math.abs(x - lower.left());
                if (distance < startDistance) {
                    startDistance = distance;
                    start = note;
                }
            }
            if (start == null) continue;
            for (var end : notes) {
                if (!closingQuarterHead(end, lane.measure)) continue;
                float x = bar.left() * width + end.positionInMeasure() * bw;
                if (x - lower.left() < gap * 5.5f || x - lower.left() > gap * 8.6f
                        || x - lower.right() < gap || x - lower.right() > gap * 3.8f
                        || notes.stream().noneMatch(peer -> peer != end && closingQuarterHead(peer, lane.measure)
                                && Math.abs(peer.positionInMeasure() - end.positionInMeasure()) * bw < gap * .25f)
                        || !ShadedHairpinFragments.provesFlatClosing(
                                lower, Math.round(x), prepared, original, width, height)) continue;
                var shape = new FlatClosing(new Slot(lane.measure, start.positionInMeasure()),
                        new Slot(lane.measure, end.positionInMeasure()), owner);
                result.add(shape);
                break;
            }
        }
        return result;
    }


    private static void recoverAttackBoundCrescendos(List<ScoreDynamicChange> changes,
            List<GrandStaffDynamics.Pair> shared, List<MeasureRegion> bars, List<ScoreNoteEvent> notes,
            byte[] prepared, byte[] original, int width, int height) {
        for (var pair : shared) {
            var upper = pair.upper();
            var lower = pair.lower();
            float gap = upper.gap();
            if (upper.index() != 0 || upper.count() != 2 || gap < 12 || gap > 25
                    || lower.top() - upper.bottom() < gap * 8 || lower.top() - upper.bottom() > gap * 12)
                continue;
            for (int m = 0; m < bars.size(); m++) {
                var bar = bars.get(m);
                float span = (bar.right() - bar.left()) * width;
                if (span < gap * 15 || span > gap * 27
                        || bar.top() * height > (upper.top() + upper.bottom()) * .5f
                        || bar.bottom() * height < (lower.top() + lower.bottom()) * .5f) continue;
                float first = 1, last = 0;
                int upperAttacks = 0, lowerAttacks = 0;
                for (var note : notes) {
                    if (note.measureIndex() != m || note.staffCount() != 2
                            || note.kind() != ScoreNoteEvent.Kind.PITCHED || note.beamCount() != 1
                            || note.augmentationDots() != 0 || (note.articulations() & NoteOrnament.GRACE) != 0)
                        continue;
                    if (note.staffIndex() == 0 && note.stemDirection() == 1) {
                        first = Math.min(first, note.positionInMeasure());
                        last = Math.max(last, note.positionInMeasure());
                        upperAttacks++;
                    } else if (note.staffIndex() == 1 && note.stemDirection() == -1) lowerAttacks++;
                }
                if (upperAttacks < 5 || upperAttacks > 8 || lowerAttacks < 4 || lowerAttacks > 8
                        || first > .22f || last < .84f) continue;
                float left = bar.left() * width;
                if (!ShadedHairpinFragments.provesAttackBoundCrescendo(prepared, original, width, height,
                        upper, lower, Math.round(left + first * span), Math.round(left + last * span))) continue;
                var from = new Slot(m, first);
                var to = new Slot(m, last);
                if (changes.stream().anyMatch(old -> old.direction() == 1 && sameDynamicPart(old, upper, true)
                        && old.measureIndex() + old.positionInMeasure() < to.measure + to.position
                        && old.endMeasureIndex() + old.endPosition() > from.measure + from.position)) continue;
                addChange(changes, upper, from, to, 0, 1, true);
            }
        }
    }

    private static List<FlatClosing> terminalDiminuendos(List<GrandStaffDynamics.Pair> shared,
            List<MeasureRegion> bars, List<ScoreNoteEvent> notes,
            byte[] prepared, byte[] original, int width, int height) {
        if (prepared == null || original == null || prepared == original
                || prepared.length != (long) width * height || original.length != prepared.length)
            return List.of();
        var result = new ArrayList<FlatClosing>();
        for (var pair : shared) {
            var upper = pair.upper();
            var lower = pair.lower();
            float gap = upper.gap();
            if (upper.index() != 0 || upper.count() != 2 || gap < 12 || gap > 25
                    || lower.top() - upper.bottom() < gap * 8 || lower.top() - upper.bottom() > gap * 12)
                continue;
            int index = -1;
            for (int i = 0; i < bars.size(); i++) {
                var bar = bars.get(i);
                if (bar.top() * height <= (upper.top() + upper.bottom()) * .5f
                        && bar.bottom() * height >= (lower.top() + lower.bottom()) * .5f
                        && (index < 0 || bar.right() > bars.get(index).right())) index = i;
            }
            if (index < 0) continue;
            var bar = bars.get(index);
            float left = bar.left() * width, span = (bar.right() - bar.left()) * width;
            if (span < gap * 14 || span > gap * 27) continue;
            float first = 1, last = 0;
            int attacks = 0;
            for (var note : notes) {
                if (note.measureIndex() != index || note.staffIndex() != upper.index()
                        || note.staffCount() != upper.count() || note.kind() != ScoreNoteEvent.Kind.PITCHED
                        || (note.articulations() & NoteOrnament.GRACE) != 0) continue;
                first = Math.min(first, note.positionInMeasure());
                last = Math.max(last, note.positionInMeasure());
                attacks++;
            }
            if (attacks < 5 || first > .20f || last < .86f
                    || !ShadedHairpinFragments.provesTerminalDiminuendo(prepared, original, width, height,
                            upper, lower, Math.round(left + first * span), Math.round(left + last * span),
                            Math.round(bar.right() * width))) continue;
            result.add(new FlatClosing(new Slot(index, first), new Slot(index, 1), upper));
        }
        return result;
    }


    private static boolean closingQuarterHead(ScoreNoteEvent note, int measure) {
        return note.measureIndex() == measure && note.staffIndex() == 0 && note.staffCount() == 2
                && note.kind() == ScoreNoteEvent.Kind.PITCHED && note.beamCount() == 0
                && note.unbeamedDurationBeats() == 1 && note.augmentationDots() == 0
                && note.tupletDivisor() == 1 && (note.articulations() & NoteOrnament.GRACE) == 0;
    }


    private static void recoverStaffJoinedDiminuendos(List<ScoreDynamicChange> result,
            List<PrintedHairpinArrival.Level> arrivals, List<GrandStaffDynamics.Pair> shared,
            List<PlayingTechniqueDetector.Staff> staffs, List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes, byte[] prepared, byte[] original, int width, int height) {
        if (original == null || prepared == original || original.length != prepared.length) return;
        for (var staff : staffs) {
            float gap = staff.gap(), center = (staff.top() + staff.bottom()) * .5f / height;
            if (staff.count() != 2 || staff.index() != 0 || gap < 12 || gap > 27) continue;
            for (var bar : measures) {
                int left = Math.max(0, Math.round(bar.left() * width));
                int right = Math.min(width - 1, Math.round(bar.right() * width));
                int span = right - left + 1;
                if (center < bar.top() || center > bar.bottom() || span < gap * 7 || span > gap * 36) continue;
                float first = left + span * .18f, last = left + span * .78f;
                var a = PrintedDirectionStaff.local(staff, measures, notes, prepared, width, height, first);
                var b = PrintedDirectionStaff.local(staff, measures, notes, prepared, width, height, last);
                if (a == null || b == null || Math.abs(a.bottom() - b.bottom()) > gap * .45f) continue;
                float slope = (b.bottom() - a.bottom()) / (last - first);
                var ready = staffJoinedDiminuendo(prepared, width, height, left, right,
                        a.bottom() + (left - first) * slope, slope, gap);
                if (ready == null) continue;
                var sourceA = PrintedDirectionStaff.local(staff, measures, notes, original, width, height, first);
                var sourceB = PrintedDirectionStaff.local(staff, measures, notes, original, width, height, last);
                if (sourceA == null || sourceB == null || Math.abs(a.bottom() - sourceA.bottom()) > gap * .16f
                        || Math.abs(b.bottom() - sourceB.bottom()) > gap * .16f) continue;
                float sourceSlope = (sourceB.bottom() - sourceA.bottom()) / (last - first);
                var raw = staffJoinedDiminuendo(original, width, height, left, right,
                        sourceA.bottom() + (left - first) * sourceSlope, sourceSlope, gap);
                if (raw == null || Math.abs(ready.left() - raw.left()) > gap * .24f
                        || Math.abs(ready.right() - raw.right()) > gap * .24f
                        || Math.abs(ready.firstBridge() - raw.firstBridge()) > gap * .18f
                        || Math.abs(ready.lastBridge() - raw.lastBridge()) > gap * .18f) continue;
                boolean common = shared.stream().anyMatch(pair -> pair.upper().equals(staff));
                addWithArrival(result, staff, ready.left() / (float) width, ready.right() / (float) width,
                        0, -1, measures, notes, width, height, common, arrivals, prepared);
            }
        }
    }

    record StaffJoinedWedge(int left, int right, int firstBridge, int lastBridge) {}

    static StaffJoinedWedge staffJoinedDiminuendo(byte[] source, int width, int height,
            int left, int right, float staffFloor, float slope, float gap) {
        int w = right - left + 1, h = Math.round(gap * 1.95f), cut = Math.round(gap * .27f);
        byte[] strip = new byte[w * h];
        int[] floors = new int[w];
        for (int x = 0; x < w; x++) {
            int floor = Math.round(staffFloor + x * slope);
            if (floor < 0 || floor + cut + h >= height) return null;
            floors[x] = floor;
            for (int y = 0; y < h; y++) strip[y * w + x] = source[(floor + cut + y) * width + left + x];
        }
        var parts = new PackedInkFlood(strip, w, h, 145, 2, 0);
        StaffJoinedWedge found = null;
        int count;
        while ((count = parts.next()) != 0) {
            int len = parts.right - parts.left + 1;
            if (len < gap * 6 || len > gap * 14 || parts.top > gap * .12f
                    || parts.bottom - parts.top < gap * .68f || count > len * gap * .56f
                    || parts.left <= 0 || parts.right >= w - 1 || parts.bottom >= h - 1) continue;
            int[] upper = new int[len], lower = new int[len];
            Arrays.fill(upper, Integer.MAX_VALUE);
            for (int i = 0; i < count; i++) {
                int pixel = parts.queue[i], x = pixel % w - parts.left, y = pixel / w;
                upper[x] = Math.min(upper[x], y);
                lower[x] = Math.max(lower[x], y);
            }
            int bridges = 0, firstBridge = -1, lastBridge = -1, removed = 0;
            for (int k = 0; k < len; k++) {
                int x = parts.left + k;
                if (upper[k] == Integer.MAX_VALUE || upper[k] > gap * .16f) continue;
                int end = floors[x] + cut + upper[k], dark = 0;
                for (int y = floors[x]; y <= end; y++)
                    if ((source[y * width + left + x] & 255) < 155) dark++;
                if (dark < end - floors[x]) continue;
                if (k > gap * .62f && k < len - gap * .62f) {
                    if (lastBridge < 0) firstBridge = x;
                    if (lastBridge < 0 || x - lastBridge > gap * .65f) bridges++;
                    lastBridge = x;
                }
                upper[k] = Integer.MAX_VALUE;
                removed++;
            }
            if (bridges != 2 || removed > gap * .72f
                    || lower[len / 12] - upper[len / 12] < gap * .76f
                    || lower[len - 1] - upper[len - 1] > gap * .35f
                    || hairpinDirection(upper, lower, gap) != -1
                    || !openHairpinInterior(strip, w, parts.left, upper, lower, gap)) continue;
            if (found != null) return null;
            found = new StaffJoinedWedge(left + parts.left, left + parts.right,
                    left + firstBridge, left + lastBridge);
        }
        return found;
    }

    /** A slightly longer open arm can fold the full envelope back onto itself. */
    static int unequalHairpinTips(byte[] prepared, byte[] original, int width, int height,
            int left, int right, int top, int bottom, int[] upper, int[] lower, float gap) {
        if (original == null || original == prepared || original.length != prepared.length
                || right - left + 1 > gap * 9 || bottom - top > gap * 1.8f) return 0;
        int direction = trimmedHairpinTip(prepared, width, left, upper, lower, gap);
        if (direction == 0) return 0;
        int pad = Math.max(2, Math.round(gap * .22f));
        int x = Math.max(0, left - pad), y = Math.max(0, top - pad);
        int w = Math.min(width - 1, right + pad) - x + 1;
        int h = Math.min(height - 1, bottom + pad) - y + 1;
        byte[] crop = new byte[w * h];
        for (int row = 0; row < h; row++) System.arraycopy(original, (y + row) * width + x, crop, row * w, w);
        var components = new PackedInkFlood(crop, w, h, 145, 2, 0);
        int result = 0, count;
        while ((count = components.next()) != 0) {
            if (Math.abs(x + components.left - left) > pad || Math.abs(x + components.right - right) > pad
                    || Math.abs(y + components.top - top) > pad || Math.abs(y + components.bottom - bottom) > pad)
                continue;
            int span = components.right - components.left + 1;
            int[] rawUpper = new int[span], rawLower = new int[span];
            Arrays.fill(rawUpper, Integer.MAX_VALUE);
            for (int i = 0; i < count; i++) {
                int pixel = components.queue[i], row = pixel / w, col = pixel % w - components.left;
                rawUpper[col] = Math.min(rawUpper[col], row);
                rawLower[col] = Math.max(rawLower[col], row);
            }
            if (trimmedHairpinTip(crop, w, components.left, rawUpper, rawLower, gap) != direction) continue;
            if (result != 0) return 0;
            result = direction;
        }
        return result;
    }

    private static int trimmedHairpinTip(byte[] ink, int width, int left, int[] upper, int[] lower, float gap) {
        int end = upper.length - 1;
        for (int sign : new int[] {1, -1}) {
            int edge = sign > 0 ? end : 0, closed = end - edge;
            if (upper[edge] == Integer.MAX_VALUE || upper[closed] == Integer.MAX_VALUE
                    || lower[edge] - upper[edge] > gap * .34f
                    || lower[closed] - upper[closed] > gap * .34f) continue;
            for (int trim = 1; trim <= Math.round(gap * .31f); trim++) {
                int open = edge - sign * trim;
                if (upper[open] == Integer.MAX_VALUE) break;
                int aperture = lower[open] - upper[open];
                if (aperture < gap * .58f) continue;
                int from = Math.min(closed, open), to = Math.max(closed, open) + 1;
                int[] u = Arrays.copyOfRange(upper, from, to), l = Arrays.copyOfRange(lower, from, to);
                if (aperture <= gap * 1.6f && hairpinDirection(u, l, gap) == sign
                        && openHairpinInterior(ink, width, left + from, u, l, gap)) return sign;
                break;
            }
        }
        return 0;
    }

    static int hairpinDirection(int[] upper, int[] lower, float gap) {
        int w = upper.length;
        double[] u = new double[8], l = new double[8];
        for (int b = 0; b < 8; b++) {
            int count = 0;
            for (int x = b * w / 8; x < (b + 1) * w / 8; x++)
                if (upper[x] != Integer.MAX_VALUE) {
                    u[b] += upper[x];
                    l[b] += lower[x];
                    count++;
                }
            if (count < Math.max(1, w / 8 * .8)) return 0;
            u[b] /= count;
            l[b] /= count;
        }
        double opening = (l[7] - u[7]) - (l[0] - u[0]);
        if (Math.abs(opening) < gap * .4) return 0;
        if ((u[7] - u[0]) * (l[7] - l[0]) >= 0) return 0;
        for (int b = 0; b < 8; b++)
            if (Math.abs(u[b] - (u[0] + (u[7] - u[0]) * b / 7)) > Math.max(1.4, gap * .14)
                    || Math.abs(l[b] - (l[0] + (l[7] - l[0]) * b / 7)) > Math.max(1.4, gap * .14))
                return 0;
        return opening > 0 ? 1 : -1;
    }

    private static PlayingTechniqueDetector.Staff owner(
            List<PlayingTechniqueDetector.Staff> staffs, float top, float bottom) {
        return owner(staffs, top, bottom, 4.5f);
    }

    private static PlayingTechniqueDetector.Staff owner(
            List<PlayingTechniqueDetector.Staff> staffs, float top, float bottom, float limit) {
        PlayingTechniqueDetector.Staff best = null;
        float score = Float.MAX_VALUE;
        for (var staff : staffs) {
            float distance;
            if (top >= Math.round(staff.bottom() + staff.gap() * .25f))
                distance = (top - staff.bottom()) / staff.gap();
            else if (bottom <= Math.round(staff.top() - staff.gap() * .25f))
                distance = (staff.top() - bottom) / staff.gap() + .75f;
            else continue;
            if (distance <= limit && distance < score) {
                score = distance;
                best = staff;
            }
        }
        return best;
    }

    /** Ledger-heavy parts place directions beyond the nominal five-line staff. */
    static PlayingTechniqueDetector.Staff directionOwner(
            List<PlayingTechniqueDetector.Staff> staffs,
            float top,
            float bottom,
            List<ScoreNoteEvent> notes,
            List<MeasureRegion> measures,
            int height) {
        var best = owner(staffs, top, bottom);
        float score = Float.MAX_VALUE;
        for (var staff : staffs) {
            float center = (staff.top() + staff.bottom()) * .5f / height, floor = staff.bottom();
            for (var note : notes) {
                if (note.staffIndex() != staff.index()
                        || note.staffCount() != staff.count()
                        || note.measureIndex() < 0
                        || note.measureIndex() >= measures.size()) continue;
                var measure = measures.get(note.measureIndex());
                if (center < measure.top() || center > measure.bottom()) continue;
                floor = Math.max(floor, note.pageY() * height + staff.gap() * 1.5f);
            }
            if (floor <= staff.bottom() + staff.gap() * 2) floor = staff.bottom();
            float distance;
            if (top >= Math.round(staff.bottom() + staff.gap() * .25f)) {
                distance = Math.max(0, (top - floor) / staff.gap());
            } else if (bottom <= Math.round(staff.top() - staff.gap() * .25f))
                distance = (staff.top() - bottom) / staff.gap() + .75f;
            else continue;
            if (distance <= 4.5f && distance < score) {
                score = distance;
                best = staff;
            }
        }
        return best;
    }

    /** Call-local floors: detection reads these immutable records without modifying its lists. */
    /** A narrowly separated literal dynamic may use a unique head-backed, five-rail local frame. */
    static PlayingTechniqueDetector.Staff provedLowerWordOwner(
            PlayingTechniqueDetector.Word word,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            byte[] gray,
            int width,
            int height) {
        if (gray == null
                || width <= 0
                || height <= 0
                || gray.length != (long) width * height
                || !Float.isFinite(word.top())
                || !Float.isFinite(word.bottom())
                || word.top() < 0
                || word.bottom() > 1
                || word.bottom() <= word.top()
                || !Float.isFinite(level(word.text()))
                || !containsInk(word, gray, width, height)) return null;
        PlayingTechniqueDetector.Staff accepted = null;
        float x = (word.left() + word.right()) * width * .5f,
                top = word.top() * height,
                bottom = word.bottom() * height;
        for (var staff : staffs) {
            if (top < staff.bottom() || top - staff.bottom() > staff.gap() * 5.5f) continue;
            var local = PrintedDirectionStaff.local(staff, measures, notes, gray, width, height, x);
            if (local == null
                    || top < local.bottom() + local.gap() * .25f
                    || top - local.bottom() > local.gap() * 5f
                    || bottom - top > local.gap() * 3f) continue;
            if (accepted != null) return null;
            accepted = local;
        }
        return accepted;
    }

    private static final class DirectionFloors {
        private final List<PlayingTechniqueDetector.Staff> staffs;
        private final List<ScoreNoteEvent> notes;
        private final List<MeasureRegion> measures;
        private final int height;
        private PlayingTechniqueDetector.Staff[] keys;
        private float[] floors;
        private long[] componentRows;
        private PlayingTechniqueDetector.Staff[] componentOwners;

        DirectionFloors(
                List<PlayingTechniqueDetector.Staff> staffs,
                List<ScoreNoteEvent> notes,
                List<MeasureRegion> measures,
                int height) {
            this.staffs = staffs;
            this.notes = notes;
            this.measures = measures;
            this.height = height;
        }

        PlayingTechniqueDetector.Staff owner(float top, float bottom) {
            var best = ScoreDynamicsDetector.owner(staffs, top, bottom);
            float score = Float.MAX_VALUE;
            int position = 0;
            for (var staff : staffs) {
                float floor = floor(position++, staff);
                float distance;
                if (top >= Math.round(staff.bottom() + staff.gap() * .25f)) {
                    distance = Math.max(0, (top - floor) / staff.gap());
                } else if (bottom <= Math.round(staff.top() - staff.gap() * .25f))
                    distance = (staff.top() - bottom) / staff.gap() + .75f;
                else continue;
                if (distance <= 4.5f && distance < score) {
                    score = distance;
                    best = staff;
                }
            }
            return best;
        }

        PlayingTechniqueDetector.Staff componentOwner(int top, int bottom) {
            if (componentRows == null) {
                componentRows = new long[128];
                componentOwners = new PlayingTechniqueDetector.Staff[componentRows.length];
            }
            // Row bounds are nonnegative. Reserve zero for an unused slot.
            long rows = ((long) top << 32) + bottom + 1L;
            int index = (top * 31 + bottom) & (componentRows.length - 1);
            if (componentRows[index] != rows) {
                componentOwners[index] = owner(top, bottom);
                componentRows[index] = rows;
            }
            return componentOwners[index];
        }

        private float floor(int position, PlayingTechniqueDetector.Staff staff) {
            if (keys != null && position < keys.length && keys[position] == staff)
                return floors[position];
            float center = (staff.top() + staff.bottom()) * .5f / height, floor = staff.bottom();
            for (var note : notes) {
                if (note.staffIndex() != staff.index()
                        || note.staffCount() != staff.count()
                        || note.measureIndex() < 0
                        || note.measureIndex() >= measures.size()) continue;
                var measure = measures.get(note.measureIndex());
                if (center < measure.top() || center > measure.bottom()) continue;
                floor = Math.max(floor, note.pageY() * height + staff.gap() * 1.5f);
            }
            if (floor <= staff.bottom() + staff.gap() * 2) floor = staff.bottom();
            if (keys == null) {
                keys = new PlayingTechniqueDetector.Staff[staffs.size()];
                floors = new float[keys.length];
            }
            // Position and object identity keep equal staff records in separate original slots.
            if (position < keys.length) {
                floors[position] = floor;
                keys[position] = staff;
            }
            return floor;
        }
    }

    /** The three displaced heads of an opening chord can share one printed forte. */
    private static Slot openingForteChord(PlayingTechniqueDetector.Word word,
            PlayingTechniqueDetector.Staff staff, MeasureRegion bar, List<ScoreNoteEvent> notes,
            byte[] prepared, byte[] original, int width, int height) {
        if (!word.text().equals("f") || staff.count() != 1 || prepared == null || original == null
                || original == prepared || original.length != (long) width * height
                || prepared.length != original.length) return null;
        float gap = staff.gap(), span = (bar.right() - bar.left()) * width;
        int left = Math.round(word.left() * width), right = Math.round(word.right() * width);
        int top = Math.round(word.top() * height), bottom = Math.round(word.bottom() * height);
        if (left < 1 || right >= width || top < 0 || bottom >= height
                || right - left < gap * 1.25f || right - left > gap * 2.2f
                || bottom - top < gap * 2 || bottom - top > gap * 2.85f
                || top - staff.bottom() < gap * 1.2f || top - staff.bottom() > gap * 2.6f
                || span <= 0) return null;
        float earliest = Float.POSITIVE_INFINITY;
        for (var note : notes)
            if (note.measureIndex() == 0 && note.staffIndex() == staff.index()
                    && note.staffCount() == 1) earliest = Math.min(earliest, note.positionInMeasure());
        float column = bar.left() * width + earliest * span;
        if (!Float.isFinite(column) || column < left || column > right
                || Math.abs(column - (left + right) * .5f) > gap * .65f) return null;
        int heads = 0, low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        for (var note : notes) {
            if (note.measureIndex() != 0 || note.staffIndex() != staff.index()
                    || note.staffCount() != 1) continue;
            float x = bar.left() * width + note.positionInMeasure() * span;
            if (x > right) continue;
            if (x < left || x - column > gap * .17f || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || (note.articulations() & NoteOrnament.GRACE) != 0) return null;
            heads++;
            low = Math.min(low, note.staffStep());
            high = Math.max(high, note.staffStep());
        }
        if (heads < 3 || high - low < 4
                || !narrowForteInk(prepared, width, height, left - 1, right, top, bottom, gap)
                || !narrowForteInk(original, width, height, left - 1, right, top, bottom, gap)) return null;
        return new Slot(0, earliest);
    }

    // Italic dynamic marks can overhang the preceding bar while their body belongs to the next.
    private static float literalAnchor(
            PlayingTechniqueDetector.Word word,
            PlayingTechniqueDetector.Staff staff,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            int width,
            int height) {
        float anchor = printedLiteralAnchor(word, staff, measures, notes, width, height);
        if (!isSuddenLevel(word.text()))
            return narrowLiteralAttack(word, staff, measures, notes, width, height, anchor);
        Slot target = slot(anchor, staff, measures, notes, width, height);
        if (target == null) return anchor;
        var region = measures.get(target.measure);
        float bestDistance = staff.gap() * 3, best = anchor;
        boolean ambiguous = false;
        for (var note : notes) {
            if (note.measureIndex() != target.measure
                    || note.staffIndex() != staff.index()
                    || note.staffCount() != staff.count()) continue;
            float x = region.left() + note.positionInMeasure() * (region.right() - region.left());
            float distance = Math.abs(x - anchor) * width;
            if (distance < bestDistance - .1f) {
                bestDistance = distance;
                best = x;
                ambiguous = false;
            } else if (Math.abs(distance - bestDistance) < .1f
                    && Math.abs(x - best) * width > .1f) {
                ambiguous = true;
            }
        }
        return ambiguous ? anchor : best;
    }

    // A short engraved dynamic can be centered under a note while its left serif
    // lies just beyond the ordinary one-gap tolerance. Require one unambiguous
    // note column through the glyph body, and retain the established bar owner.
    static float narrowLiteralAttack(
            PlayingTechniqueDetector.Word word,
            PlayingTechniqueDetector.Staff staff,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            int width,
            int height,
            float anchor) {
        if (width <= 0
                || !Float.isFinite(word.left())
                || !Float.isFinite(word.right())
                || !Float.isFinite(staff.gap())
                || staff.gap() <= 0
                || word.right() <= word.left()
                || (word.right() - word.left()) * width > staff.gap() * 4) return anchor;
        var target = slot(anchor, staff, measures, notes, width, height);
        var middle =
                slot((word.left() + word.right()) * .5f, staff, measures, notes, width, height);
        if (target == null || middle == null || target.measure != middle.measure) return anchor;
        var region = measures.get(target.measure);
        float center = (word.left() + word.right()) * .5f;
        float best = anchor, bestDistance = staff.gap() * .6f;
        boolean found = false, ambiguous = false;
        boolean compound = CompoundDynamicEvidence.qualified(word);
        float firstX = Float.POSITIVE_INFINITY, lastX = Float.NEGATIVE_INFINITY;
        for (var note : notes) {
            if (note.measureIndex() != target.measure
                    || note.staffIndex() != staff.index()
                    || note.staffCount() != staff.count()
                    || !Float.isFinite(note.positionInMeasure())) continue;
            float x = region.left() + note.positionInMeasure() * (region.right() - region.left());
            if (x < word.left() || x > word.right()) continue;
            float distance = Math.abs(x - center) * width;
            if (compound && distance < staff.gap() * .6f) {
                // Displaced heads can share an attack. A second covered column
                // outside a compact chord's width makes the placement ambiguous.
                firstX = Math.min(firstX, x);
                lastX = Math.max(lastX, x);
                if ((lastX - firstX) * width > staff.gap() * .5f) return anchor;
            }
            if (!found && distance < bestDistance) {
                best = x;
                bestDistance = distance;
                found = true;
            } else if (found && distance < staff.gap() * .6f) {
                if (!compound && Math.abs(x - best) * width > staff.gap() * .1f) ambiguous = true;
                else if (distance < bestDistance) {
                    best = x;
                    bestDistance = distance;
                }
            }
        }
        return found && !ambiguous ? best : anchor;
    }

    private static float printedLiteralAnchor(
            PlayingTechniqueDetector.Word word,
            PlayingTechniqueDetector.Staff staff,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            int width,
            int height) {
        float center = (word.left() + word.right()) * .5f, gap = staff.gap() / width;
        if (word.right() - word.left() > gap * 4) return word.left();
        Slot left = slot(word.left(), staff, measures, notes, width, height);
        Slot middle = slot(center, staff, measures, notes, width, height);
        if (left != null) {
            var collapsed = measures.get(left.measure());
            int next = left.measure() + 1;
            while (next < measures.size() && collapsed.equals(measures.get(next))) next++;
            if (next > left.measure() + 1 && next < measures.size()) {
                var entry = measures.get(next);
                if (center < entry.left() && entry.left() - center <= gap
                        && word.right() >= entry.left() && word.right() - entry.left() <= gap
                        && Math.abs(entry.top() - collapsed.top()) <= staff.gap() / height) {
                    float first = Float.POSITIVE_INFINITY;
                    for (var note : notes)
                        if (note.measureIndex() == next && note.staffIndex() == staff.index()
                                && note.staffCount() == staff.count()
                                && (note.articulations() & NoteOrnament.GRACE) == 0)
                            first = Math.min(first, note.positionInMeasure());
                    // The mark straddles the entry boundary after the repeated physical
                    // multirest region. Its first sounding column owns the attack level.
                    if (first * (entry.right() - entry.left()) <= gap * 2.5f)
                        return entry.left() + first * (entry.right() - entry.left());
                }
            }
        }
        if (left == null && middle != null) {
            var first = measures.get(middle.measure);
            // A leading italic mark can end beside the opening bar while its serif is
            // outside the left-anchor tolerance. Its body must still reach that bar.
            if (word.right() <= first.left() && first.left() - word.right() <= gap) return center;
        }
        if (left == null || middle == null || middle.measure != left.measure + 1)
            return word.left();
        var next = measures.get(middle.measure);
        if (word.left() < next.left()
                && next.left() - word.left() <= gap * 1.5f
                && center >= next.left()
                && center - next.left() <= gap * 1.5f) return center;
        return word.left();
    }

    private record Slot(int measure, float position) {}

    /** Zero for no onset, one for grace only, two for an ordinary onset. */
    private static int onsetKind(
            Slot at, PlayingTechniqueDetector.Staff owner, List<ScoreNoteEvent> notes) {
        int kind = 0;
        for (var note : notes) {
            if (note.measureIndex() != at.measure || note.staffIndex() != owner.index()
                    || note.staffCount() != owner.count()
                    || note.positionInMeasure() != at.position) continue;
            if ((note.articulations() & NoteOrnament.GRACE) == 0) return 2;
            kind = 1;
        }
        return kind;
    }

    private static boolean hasExactLevel(
            List<ScoreDynamicChange> result, PlayingTechniqueDetector.Staff owner, Slot at, float db) {
        for (var change : result)
            if (change.direction() == 0 && change.measureIndex() == at.measure
                    && change.positionInMeasure() == at.position
                    && change.staffIndex() == owner.index() && change.staffCount() == owner.count()
                    && change.decibels() == db) return true;
        return false;
    }

    /** The slanted first letter can place the OCR edge outside the actual attack column. */
    private static Slot printedDiminuendoAttack(PlayingTechniqueDetector.Word word, Slot unowned,
            PlayingTechniqueDetector.Staff staff, List<MeasureRegion> measures, List<ScoreNoteEvent> notes,
            byte[] prepared, byte[] original, int width, int height) {
        float gap = staff.gap();
        if (!word.text().strip().equalsIgnoreCase("dim.") || staff.count() != 1 || gap < 9 || gap > 27
                || original == null || prepared == null || original == prepared
                || original.length != (long) width * height || prepared.length != original.length
                || onsetKind(unowned, staff, notes) != 0) return null;
        int left = Math.round(word.left() * width), right = Math.round(word.right() * width);
        int top = Math.round(word.top() * height), bottom = Math.round(word.bottom() * height);
        if (left < 0 || right > width || top < 0 || bottom > height || right - left < 3.2f * gap
                || right - left > 5.8f * gap || bottom - top < 1.35f * gap || bottom - top > 3.1f * gap)
            return null;
        float a = dimInitial(prepared, width, height, left, top, right, bottom, gap);
        if (!Float.isFinite(a)) return null;
        float b = dimInitial(original, width, height, left, top, right, bottom, gap);
        if (!(Math.abs(a - b) <= .13f * gap)) return null;
        float center = (a + b) * .5f;
        var bar = measures.get(unowned.measure);
        Slot resolved = null;
        for (var note : notes) {
            if (note.measureIndex() != unowned.measure || note.staffIndex() != staff.index()
                    || note.staffCount() != staff.count() || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.tiedFromPrevious() || (note.articulations() & NoteOrnament.GRACE) != 0) continue;
            float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
            if (Math.abs(x - center) > .30f * gap) continue;
            if (resolved != null) return null;
            float y = note.pageY() * height;
            if (!offRuleHead(prepared, width, height, x, y, gap)
                    || !offRuleHead(original, width, height, x, y, gap)) return null;
            resolved = new Slot(unowned.measure, note.positionInMeasure());
        }
        return resolved;
    }

    private record DimLetter(int left, int top, int right, int bottom) {
        int width() { return right - left; }
        int height() { return bottom - top; }
    }

    private static float dimInitial(byte[] ink, int width, int height, int left, int top, int right,
            int bottom, float gap) {
        int tone = ShadedInkWindow.limit(ink, width, height, left, top, right - 1, bottom - 1, 132);
        var letters = new ArrayList<DimLetter>(3);
        var dots = new ArrayList<DimLetter>(2);
        boolean complete = new PrintedInkComponents().scan(ink, width, left, top, right, bottom, tone,
                (l, t, r, b, area) -> {
                    if (l <= left || t <= top || r >= right || b >= bottom) return true;
                    if (area >= .16f * gap * gap) letters.add(new DimLetter(l, t, r, b));
                    else if (area >= .036f * gap * gap && r - l <= gap * .43f && b - t <= gap * .43f)
                        dots.add(new DimLetter(l, t, r, b));
                    return letters.size() <= 3 && dots.size() <= 3;
                });
        if (!complete || letters.size() != 3) return Float.NaN;
        letters.sort(Comparator.comparingInt(DimLetter::left));
        var initial = letters.get(0);
        var second = letters.get(1);
        var third = letters.get(2);
        if (initial.width() < .92f * gap || initial.width() > 1.62f * gap
                || initial.height() < 1.32f * gap || initial.height() > 1.83f * gap
                || second.width() < .38f * gap || second.width() > .79f * gap
                || third.width() < 1.29f * gap || third.width() > 2.05f * gap
                || second.top() - initial.top() < .32f * gap || third.top() - initial.top() < .32f * gap
                || Math.abs(initial.bottom() - second.bottom()) > .20f * gap
                || Math.abs(initial.bottom() - third.bottom()) > .20f * gap
                || second.left() < initial.right() || second.left() - initial.right() > .28f * gap
                || third.left() < second.right() || third.left() - second.right() > .28f * gap)
            return Float.NaN;
        if (dots.stream().noneMatch(mark -> mark.left() >= third.right() - 1
                && mark.left() - third.right() <= .30f * gap
                && Math.abs(mark.bottom() - third.bottom()) <= .15f * gap)) return Float.NaN;
        return (initial.left() + initial.right()) * .5f;
    }

    private static boolean offRuleHead(byte[] ink, int width, int height, float x, float y, float gap) {
        int x0 = Math.round(x - .49f * gap), x1 = Math.round(x + .49f * gap), row = Math.round(y);
        int near = Math.round(.30f * gap), far = Math.round(.52f * gap);
        if (x0 < 0 || x1 >= width || row - far < 0 || row + far >= height) return false;
        int tone = ShadedInkWindow.limit(ink, width, height, x0, row - far, x1, row + far, 130);
        for (int side : new int[] {-1, 1}) {
            int supportingRows = 0;
            for (int offset = near; offset <= far; offset++) {
                int py = row + side * offset;
                int count = 0;
                for (int px = x0; px <= x1; px++)
                    if ((ink[py * width + px] & 255) <= tone) count++;
                if (count >= (x1 - x0 + 1) * .34f) supportingRows++;
            }
            if (supportingRows < 2) return false;
        }
        return true;
    }

    private static Slot slot(
            float x,
            PlayingTechniqueDetector.Staff staff,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            int width,
            int height) {
        int found = -1;
        float distance = Float.MAX_VALUE, y = (staff.top() + staff.bottom()) * .5f / height;
        float verticalTolerance = staff.gap() / height;
        for (int m = 0; m < measures.size(); m++) {
            var r = measures.get(m);
            if (y < r.top() - verticalTolerance || y > r.bottom() + verticalTolerance)
                continue;
            float d = Math.max(r.left() - x, Math.max(0, x - r.right()));
            if (d < distance) {
                distance = d;
                found = m;
            }
        }
        if (found < 0 || distance > staff.gap() * 3 / width) return null;
        var r = measures.get(found);
        float position = Math.max(0, Math.min(1, (x - r.left()) / (r.right() - r.left())));
        float nearest = staff.gap() / width / (r.right() - r.left()), printed = position;
        for (var note : notes)
            if (note.measureIndex() == found && note.staffIndex() == staff.index()) {
                float d = Math.abs(note.positionInMeasure() - printed);
                if (d < nearest) {
                    nearest = d;
                    position = note.positionInMeasure();
                    if (d == 0) break;
                }
            }
        return new Slot(found, position);
    }

    /** One visual compound, one actual note onset, and one ordered attack/sustain pair. */
    private static void addCompound(
            List<ScoreDynamicChange> result,
            Map<ScoreDynamicChange, PlayingTechniqueDetector.Word> compounds,
            PlayingTechniqueDetector.Word word,
            PlayingTechniqueDetector.Staff owner,
            Slot at,
            boolean shared) {
        var attack =
                new ScoreDynamicChange(
                        at.measure,
                        at.position,
                        owner.index(),
                        owner.count(),
                        at.measure,
                        at.position,
                        level("f"),
                        0,
                        shared);
        var sustain =
                new ScoreDynamicChange(
                        at.measure,
                        at.position,
                        owner.index(),
                        owner.count(),
                        at.measure,
                        at.position,
                        level("p"),
                        0,
                        shared);
        for (int i = 0; i + 1 < result.size(); i++)
            if (result.get(i).equals(attack) && result.get(i + 1).equals(sustain)) return;
        // Independent near-position deduplication must not split this atomic pair.
        result.add(attack);
        result.add(sustain);
        compounds.put(attack, word);
    }

    private static void addWithArrival(
            List<ScoreDynamicChange> result,
            PlayingTechniqueDetector.Staff owner,
            float left,
            float right,
            float db,
            int direction,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            int width,
            int height,
            boolean shared,
            List<PrintedHairpinArrival.Level> levels,
            byte[] gray) {
        Slot a = slot(left, owner, measures, notes, width, height);
        if (a == null) return;
        Slot b = slot(right, owner, measures, notes, width, height);
        if (b == null
                || b.measure < a.measure
                || b.measure == a.measure && b.position < a.position) return;
        if (direction != 0 && a.measure == b.measure && b.position - a.position < .04) return;
        if (direction != 0) {
            var arrival =
                    PrintedHairpinArrival.resolve(
                            levels,
                            owner,
                            right * width,
                            b.measure,
                            b.position,
                            measures,
                            width,
                            height);
            var column = arrival.column().orElse(null);
            if (column != null) {
                b = new Slot(column.measure(), column.position());
            } else if (!arrival.observed() && onsetKind(b, owner, notes) == 0
                    && PrintedHairpinBoundary.proved(
                            gray, width, height, owner, measures.get(b.measure), right * width)) {
                b = new Slot(b.measure, 1);
            }
        }
        addChange(result, owner, a, b, db, direction, shared);
    }

    private static boolean addChange(
            List<ScoreDynamicChange> result, PlayingTechniqueDetector.Staff owner,
            Slot a, Slot b, float db, int direction, boolean shared) {
        var change =
                new ScoreDynamicChange(
                        a.measure,
                        a.position,
                        owner.index(),
                        owner.count(),
                        b.measure,
                        b.position,
                        db,
                        direction,
                        shared);
        for (var old : result)
                if (old.staffIndex() == change.staffIndex()
                    && old.staffCount() == change.staffCount()
                    && old.measureIndex() == change.measureIndex()
                    && Math.abs(old.positionInMeasure() - change.positionInMeasure()) < .025
                    && old.direction() == direction
                    && old.decibels() == db) return false;
        result.add(change);
        return true;
    }
}
