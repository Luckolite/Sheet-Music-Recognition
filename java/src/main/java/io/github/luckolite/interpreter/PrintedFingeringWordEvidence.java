// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.PrintedFingeringDigits.Head;
import io.github.luckolite.interpreter.PrintedFingeringDigits.Mark;
import io.github.luckolite.interpreter.PrintedFingeringDigits.Placement;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

/** Printed word numerals, staff ownership and recurring fingering evidence. */
final class PrintedFingeringWordEvidence {
    private PrintedFingeringWordEvidence() {}

    record WordDigit(int left, int top, int right, int bottom) {
        float x() { return (left + right) * .5f; }
        boolean agrees(WordDigit other) {
            return Math.abs(left - other.left) <= 1 && Math.abs(top - other.top) <= 1
                    && Math.abs(right - other.right) <= 1 && Math.abs(bottom - other.bottom) <= 1;
        }
    }

    record ObservedFingering(int digit, RuledFingerInk raw, RuledFingerInk normalized) {}

    record RuledFingerInk(BitSet visible, BitSet pixels) {
        boolean matches(RuledFingerInk other) {
            var observed = (BitSet) visible.clone();
            observed.and(other.visible);
            if (observed.cardinality() < 440) return false;
            var p = (BitSet) pixels.clone();
            p.and(observed);
            var q = (BitSet) other.pixels.clone();
            q.and(observed);
            var union = (BitSet) p.clone();
            union.or(q);
            p.and(q);
            return p.cardinality() >= union.cardinality() * .78f;
        }
    }

    static void includeWordSequences(List<Mark> marks, List<PlayingTechniqueDetector.Word> words,
            List<Head> heads, byte[] raw, byte[] gray, int width, int height) {
        if (raw == null || gray == null || raw.length != (long) width * height || gray.length != raw.length)
            return;
        for (var word : words) {
            String digits = word.text().replace(" ", "");
            if (!digits.matches("[1-4]{1,4}")) continue;
            var targets = new ArrayList<Mark>();
            int left = Math.round(word.left() * width), right = Math.round(word.right() * width);
            int top = Math.round(word.top() * height), bottom = Math.round(word.bottom() * height);
            if (left < 0 || top < 0 || right >= width || bottom >= height
                    || right - left < (digits.length() == 1 ? 13 : 24) || right - left > 175 || bottom - top < 12 || bottom - top > 52)
                continue;
            var first = wordDigits(raw, width, height, left, top, right, bottom);
            var second = wordDigits(gray, width, height, left, top, right, bottom);
            if (first.size() != digits.length() || second.size() != first.size()) continue;
            Head previous = null;
            for (int i = 0; i < first.size(); i++) {
                var box = first.get(i);
                int digit = digits.charAt(i) - '0';
                if (!box.agrees(second.get(i)) || !matchesWordDigit(raw, width, height, box, digit)
                        || !matchesWordDigit(gray, width, height, second.get(i), digit)) break;
                Head owner = uniqueWordDigitOwner(heads, box);
                if (owner == null || previous != null && (owner.index() != previous.index() + 1
                        || owner.note().measureIndex() != previous.note().measureIndex()
                        || owner.note().stemDirection() != previous.note().stemDirection())
                        || !ownsWordDigit(raw, width, height, owner, box)
                        || !ownsWordDigit(gray, width, height, owner, second.get(i))) break;
                var mark = new Mark(owner.index(), digit, Placement.ABOVE);
                if (digits.length() == 1 && marks.stream().noneMatch(old ->
                        old.noteIndex() == mark.noteIndex() && old.placement() == Placement.BELOW)) break;
                if (marks.stream().anyMatch(old -> old.noteIndex() == mark.noteIndex()
                        && old.placement() == mark.placement() && old.digit() != mark.digit())) break;
                targets.add(mark);
                previous = owner;
            }
            if (targets.size() == digits.length())
                for (var mark : targets) if (!marks.contains(mark)) marks.add(mark);
        }
    }

    static List<WordDigit> wordDigits(byte[] ink, int width, int height,
            int left, int top, int right, int bottom) {
        return RawNumeralComponents.capture(ink, width, height, left, top, right, bottom,
                        165, () -> {}, () -> {}).components().stream()
                .filter(c -> c.top > top && c.bottom < bottom && c.left > left && c.right < right
                        && c.right - c.left >= 5 && c.right - c.left <= 27
                        && c.bottom - c.top >= 9 && c.bottom - c.top <= 30
                        && c.size() >= 45)
                .map(c -> new WordDigit(c.left, c.top, c.right, c.bottom))
                .sorted(Comparator.comparingInt(WordDigit::left)).toList();
    }

    private static boolean matchesWordDigit(byte[] ink, int width, int height, WordDigit box, int digit) {
        var read = JoinedDigitTemplates.inspect(ink, width, height, new BitSet(),
                box.left(), box.top(), box.right(), box.bottom(), () -> {});
        return read != null && read.scores()[digit] >= .55f && read.best() - read.scores()[digit] <= .039f;
    }

    private static Head uniqueWordDigitOwner(List<Head> heads, WordDigit box) {
        Head owner = null;
        for (var head : heads) {
            var note = head.note();
            double gap = head.gap(), distance = head.y() - box.bottom();
            if (gap < 10 || gap > 24 || Math.abs(head.x() - box.x()) > .53 * gap
                    || distance < .80 * gap || distance > 6 * gap || head.harmonic()
                    || !ClosedMonophonicSixteenths.regularQuartetHead(note)
                    || note.tupletDivisor() != 1 || note.augmentationDots() != 0) continue;
            if (owner != null) return null;
            owner = head;
        }
        return owner;
    }

    static boolean ownsWordDigit(byte[] ink, int width, int height, Head head, WordDigit box) {
        float gap = (float) head.gap() * (8f / 8.2f);
        var budget = new PrintedBeamShafts.Budget(40000);
        var shafts = PrintedBeamShafts.at(ink, width, height, (float) head.x(), (float) head.y(), gap, budget);
        if (budget.refused() || shafts.size() > 1) return false;
        if (shafts.isEmpty()) {
            if (head.note().stemDirection() != 1) return false;
            var stem = PairedTremoloInk.stem(ink, width, height, head.x(), head.y(), gap, 1);
            return stem != null && upperDigitAtTip(box, gap, stem.endY())
                    && hasHorizontalBeamAtTip(ink, width, height, stem.x(), stem.endY(), gap);
        }
        var shaft = shafts.get(0);
        if (shaft.direction() != -head.note().stemDirection()) return false;
        return shaft.direction() < 0 ? upperDigitAtTip(box, gap, shaft.endY())
                : head.y() - box.bottom() <= gap * 2.65f;
    }

    static boolean upperDigitAtTip(WordDigit box, float gap, int tip) {
        return box.bottom() <= tip + gap * .13f && tip - box.bottom() <= gap * 1.6f;
    }

    static boolean hasHorizontalBeamAtTip(byte[] ink, int width, int height, int x, int y, float gap) {
        int reach = Math.round(.65f * gap), vertically = Math.round(.24f * gap);
        if (x < reach || x + reach >= width || y < vertically || y + vertically >= height) return false;
        for (int side : new int[] {-1, 1}) {
            int confirmedRows = 0;
            for (int row = y - vertically; row <= y + vertically; row++) {
                int dark = 0;
                for (int d = 3; d <= reach; d++)
                    if ((ink[row * width + x + side * d] & 255) < 155) dark++;
                if (dark >= .84f * (reach - 2)) confirmedRows++;
            }
            if (confirmedRows >= Math.max(3, Math.round(.20f * gap))) return true;
        }
        return false;
    }

    static void includeStaffRuleFingerings(List<Mark> marks, List<Head> heads,
            byte[] raw, byte[] normalized, int width, int height) {
        includeStaffRuleFingerings(marks, heads, raw, normalized, width, height, List.of());
    }

    static void includeStaffRuleFingerings(List<Mark> marks, List<Head> heads,
            byte[] raw, byte[] normalized, int width, int height, List<ObservedFingering> references) {
        if (raw == null || normalized == null || raw.length != (long) width * height
                || normalized.length != raw.length) return;
        var indexes = new HashMap<Integer, Head>();
        for (var head : heads) indexes.put(head.index(), head);
        var upper = new HashSet<Integer>();
        for (var mark : marks) if (mark.placement() == Placement.ABOVE) upper.add(mark.noteIndex());
        for (var head : heads) {
            if (upper.contains(head.index()) || head.harmonic()
                    || !ClosedMonophonicSixteenths.regularQuartetHead(head.note())
                    || head.note().tupletDivisor() != 1 || head.note().augmentationDots() != 0
                    || head.gap() < 10 || head.gap() > 24) continue;
            int anchors = 0;
            for (int index = head.index() - 3; index <= head.index() + 3; index++) {
                Head neighbor = indexes.get(index);
                if (neighbor != null && upper.contains(index)
                        && Math.abs(neighbor.note().measureIndex() - head.note().measureIndex()) <= 1
                        && neighbor.note().stemDirection() == head.note().stemDirection()
                        && Math.abs(head.top() - neighbor.top()) < .25 * head.gap()
                        && Math.abs(head.bottom() - neighbor.bottom()) < .25 * head.gap()
                        && Math.abs(head.x() - neighbor.x()) < 7.5 * head.gap()) anchors++;
            }
            if (anchors < 2) continue;
            int first = readStaffRuleFingering(raw, width, height, head, references, false);
            if (first != 0 && first == readStaffRuleFingering(normalized, width, height, head, references, true))
                marks.add(new Mark(head.index(), first, Placement.ABOVE));
        }
    }

    private static int readStaffRuleFingering(byte[] pixels, int width, int height, Head head,
            List<ObservedFingering> references, boolean normalized) {
        double gap = head.gap();
        int x = (int) Math.round(head.x()), y = (int) Math.round(head.top() + 2.1 * gap);
        int near = (int) Math.round(.70 * gap), far = (int) Math.round(1.25 * gap);
        int radius = (int) Math.round(.24 * gap);
        if (x < far || x + far >= width || y - 2 * gap < 0 || y + gap >= height) return 0;
        int first = -1, last = -1;
        for (int row = y - radius; row <= y + radius; row++) {
            int left = 0, right = 0;
            for (int dx = near; dx <= far; dx++) {
                if ((pixels[row * width + x - dx] & 255) < 155) left++;
                if ((pixels[row * width + x + dx] & 255) < 155) right++;
            }
            if (Math.min(left, right) < .75 * (far - near + 1)) continue;
            if (last >= 0 && row != last + 1) return 0;
            if (first < 0) first = row;
            last = row;
        }
        int lineThickness = last - first + 1;
        if (first < 0 || lineThickness < 2 || lineThickness > Math.max(3, Math.round(.22 * gap))) return 0;
        int left = x - (int) Math.round(.76 * gap), right = 2 * x - left;
        int top = first - (int) Math.round(.99 * gap), bottom = last + (int) Math.round(.47 * gap);
        if (head.note().stemDirection() == 1) {
            var stem = PairedTremoloInk.stem(pixels, width, height, head.x(), head.y(), gap * 8 / 8.2, 1);
            if (stem == null) return 0;
            right = Math.min(right, stem.x() - 2);
            bottom = Math.min(bottom, stem.endY() - 2);
        }
        if (right <= x || bottom <= last + 2) return 0;
        var mask = new BitSet();
        for (int row = first; row <= last; row++) mask.set(row * width + left, row * width + right + 1);
        for (int row : new int[] {first - 1, last + 1}) {
            int rowOffset = row * width;
            for (int col = left; col < x && (pixels[rowOffset + col] & 255) < 182; col++)
                mask.set(rowOffset + col);
            for (int col = right; col > x && (pixels[rowOffset + col] & 255) < 182; col--)
                mask.set(rowOffset + col);
        }
        int observedLeft = right, observedRight = left, observedTop = bottom, observedBottom = top;
        int above = 0, below = 0;
        for (int row = top; row <= bottom; row++) {
            if (row >= first && row <= last) continue;
            for (int col = left; col <= right; col++) {
                if (mask.get(row * width + col) || (pixels[row * width + col] & 255) >= 165) continue;
                observedLeft = Math.min(observedLeft, col);
                observedRight = Math.max(observedRight, col);
                observedTop = Math.min(observedTop, row);
                observedBottom = Math.max(observedBottom, row);
                if (row < first) above++; else below++;
            }
        }
        if (Math.min(above, below) < 12 || observedLeft <= left || observedRight >= right
                || observedTop <= top || head.y() - observedBottom < .85 * gap)
            return 0;
        if (references.isEmpty()) {
            float bestMargin = 0;
            int digit = 0;
            for (int l = Math.max(left, observedLeft - 4); l <= observedLeft + 1; l++)
                for (int t = Math.max(top, observedTop - 3); t <= observedTop + 1; t++)
                    for (int r = observedRight - 1; r <= Math.min(right, observedRight + 1); r++)
                        for (int b = observedBottom - 1; b <= Math.min(bottom, observedBottom + 2); b++) {
                            var read = JoinedDigitTemplates.inspect(pixels, width, height, mask, l, t, r, b, () -> {});
                            if (read == null || read.independentInk() < 24) continue;
                            int winner = 0;
                            for (int d = 1; d < read.scores().length; d++)
                                if (read.scores()[d] > read.scores()[winner]) winner = d;
                            if (winner < 1 || winner > 3) continue;
                            float margin = read.best() - read.runner();
                            if (read.best() < (winner == 1 ? .49f : .61f)
                                    || margin < (winner == 1 ? .18f : .055f) || margin <= bestMargin
                                    || !ownsWordDigit(pixels, width, height, head, new WordDigit(l, t, r, b))) continue;
                            bestMargin = margin;
                            digit = winner;
                        }
            return digit;
        }
        int digit = 0;
        WordDigit strongestBox = null;
        double strongest = 0;
        for (int l = Math.max(left, observedLeft - 2); l <= observedLeft + 1; l++)
            for (int t = Math.max(top, observedTop - 2); t <= observedTop + 1; t++)
                for (int r = observedRight - 4; r <= Math.min(right, observedRight + 1); r++)
                    for (int b = observedBottom - 1; b <= Math.min(bottom, observedBottom + 1); b++) {
                        if (r - l < .62 * gap) continue;
                        var candidate = ruledFingerInk(pixels, width, mask, l, t, r, b);
                        for (int n = 1; n <= 4; n++) {
                            double proof = observedDigitAgreement(candidate, references, normalized, n);
                            if (proof > strongest) {
                                strongest = proof;
                                digit = n;
                                strongestBox = new WordDigit(l, t, r, b);
                            }
                        }
                    }
        return strongestBox != null && ownsWordDigit(pixels, width, height, head, strongestBox) ? digit : 0;
    }

    static List<ObservedFingering> observedFingeringSamples(List<PlayingTechniqueDetector.Word> words,
            List<Head> heads, List<Mark> marks, byte[] raw, byte[] normalized, int width, int height) {
        if (raw == null || normalized == null || raw.length != (long) width * height
                || normalized.length != raw.length) return List.of();
        var established = new HashMap<Integer, Integer>();
        for (var mark : marks)
            if (mark.placement() == Placement.ABOVE) established.put(mark.noteIndex(), mark.digit());
        var seen = new HashSet<Integer>();
        var samples = new ArrayList<ObservedFingering>();
        for (var word : words) {
            String digits = word.text().replace(" ", "");
            if (!digits.matches("[1-4]{1,4}")) continue;
            int l = Math.round(word.left() * width), t = Math.round(word.top() * height);
            int r = Math.round(word.right() * width), b = Math.round(word.bottom() * height);
            if (l < 0 || r >= width || t < 0 || b >= height
                    || r - l < 13 || r - l > 175 || b - t < 12 || b - t > 52) continue;
            var a = wordDigits(raw, width, height, l, t, r, b);
            var c = wordDigits(normalized, width, height, l, t, r, b);
            if (a.size() != digits.length() || c.size() != a.size()) continue;
            for (int i = 0; i < a.size(); i++) {
                var first = a.get(i);
                var second = c.get(i);
                int digit = digits.charAt(i) - '0';
                Head h = uniqueWordDigitOwner(heads, first);
                if (h == null || established.getOrDefault(h.index(), 0) != digit || seen.contains(h.index())
                        || !first.agrees(second)
                        || !matchesWordDigit(raw, width, height, first, digit)
                        || !matchesWordDigit(normalized, width, height, second, digit)
                        || !ownsWordDigit(raw, width, height, h, first)
                        || !ownsWordDigit(normalized, width, height, h, second)) continue;
                seen.add(h.index());
                samples.add(new ObservedFingering(digit,
                        ruledFingerInk(raw, width, new BitSet(), first.left(), first.top(), first.right(), first.bottom()),
                        ruledFingerInk(normalized, width, new BitSet(), second.left(), second.top(), second.right(), second.bottom())));
            }
        }
        return samples;
    }

    private static double observedDigitAgreement(RuledFingerInk glyph, List<ObservedFingering> references,
            boolean normalized, int digit) {
        float best = 0, corroborating = 0, rival = 0;
        boolean hasRival = false;
        for (var sample : references) {
            var ref = normalized ? sample.normalized() : sample.raw();
            var visible = (BitSet) ref.pixels().clone();
            visible.and(glyph.visible());
            var shared = (BitSet) visible.clone();
            shared.and(glyph.pixels());
            int overlap = shared.cardinality();
            float likeness = overlap / (float) Math.max(1, visible.cardinality() + glyph.pixels().cardinality() - overlap);
            if (sample.digit() != digit) {
                rival = Math.max(rival, likeness);
                hasRival = true;
            } else if (likeness > best) {
                corroborating = best;
                best = likeness;
            } else corroborating = Math.max(corroborating, likeness);
        }
        return hasRival && best >= .79f && corroborating >= .75f && (best + corroborating) * .5 - rival >= .11f
                ? (best + corroborating) * .5 - rival : 0;
    }

    static void includeOpposedQuartetFingerings(List<Mark> marks, List<Head> heads,
            byte[] raw, byte[] normalized, int width, int height) {
        if (raw == null || normalized == null || raw.length != (long) width * height
                || normalized.length != raw.length) return;
        var upper = new HashSet<Integer>();
        var lower = new HashSet<Integer>();
        for (var mark : marks)
            (mark.placement() == Placement.ABOVE ? upper : lower).add(mark.noteIndex());
        var byScoreOrder = heads.stream().sorted(Comparator.comparingInt(Head::index)).toList();
        for (int start = 0; start + 3 < byScoreOrder.size(); start++) {
            Head opening = byScoreOrder.get(start);
            if (!upper.contains(opening.index())) continue;
            var quartet = byScoreOrder.subList(start, start + 4);
            if (quartet.stream().noneMatch(h -> lower.contains(h.index()))) continue;
            boolean owned = true;
            for (int slot = 0; slot < quartet.size(); slot++) {
                Head head = quartet.get(slot);
                if (head.index() != opening.index() + slot
                        || head.note().measureIndex() != opening.note().measureIndex()
                        || !upper.contains(head.index()) || head.harmonic()
                        || head.note().stemDirection() != 1
                        || !ClosedMonophonicSixteenths.regularQuartetHead(head.note())
                        || head.note().tupletDivisor() != 1 || head.note().augmentationDots() != 0
                        || head.gap() < 10 || head.gap() > 24
                        || slot > 0 && (head.x() <= quartet.get(slot - 1).x()
                                || head.x() - quartet.get(slot - 1).x() > 3 * head.gap())) {
                    owned = false;
                    break;
                }
            }
            if (!owned) continue;
            var added = new ArrayList<Mark>();
            for (var head : quartet) {
                if (lower.contains(head.index())) continue;
                int first = readDetachedLowerFingering(raw, width, height, head);
                if (first < 0 || first != readDetachedLowerFingering(normalized, width, height, head)) {
                    owned = false;
                    break;
                }
                added.add(new Mark(head.index(), first, Placement.BELOW));
            }
            if (owned) for (var mark : added) {
                marks.add(mark);
                lower.add(mark.noteIndex());
            }
        }
    }

    private static int readDetachedLowerFingering(byte[] pixels, int width, int height, Head head) {
        double gap = head.gap();
        int left = (int) Math.round(head.x() - .64 * gap), right = (int) Math.round(head.x() + .64 * gap);
        int top = (int) Math.round(head.y() + .57 * gap), bottom = (int) Math.round(head.y() + 2.25 * gap);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return -1;
        var boxes = wordDigits(pixels, width, height, left, top, right, bottom);
        if (boxes.size() != 1) return -1;
        var box = boxes.get(0);
        if (Math.abs(box.x() - head.x()) > .30 * gap
                || box.bottom() - box.top() < .65 * gap
                || !ownsUpperShaft(pixels, width, height, head)) return -1;
        var read = JoinedDigitTemplates.inspect(pixels, width, height, new BitSet(),
                box.left(), box.top(), box.right(), box.bottom(), () -> {});
        if (read == null) return -1;
        if (read.digit() >= 0 && read.digit() <= 4) return read.digit();
        if (read.scores()[0] == read.best() && read.best() >= .69f && read.best() - read.runner() >= .045f
                && hasClosedZeroCounter(pixels, width, box)) return 0;
        return -1;
    }

    private static boolean hasClosedZeroCounter(byte[] pixels, int width, WordDigit box) {
        int center = Math.round(box.x());
        int glyphHeight = box.bottom() - box.top() + 1;
        if ((pixels[(box.top() + 2) * width + center] & 255) >= 165
                || (pixels[(box.bottom() - 2) * width + center] & 255) >= 165) return false;
        int first = box.top() + glyphHeight / 4;
        int last = box.bottom() - glyphHeight / 4;
        for (int row = first; row <= last; row++) {
            int offset = row * width;
            if ((pixels[offset + center] & 255) < 185) return false;
            boolean left = false, right = false;
            for (int col = box.left(); col < center - 1; col++) left |= (pixels[offset + col] & 255) < 155;
            for (int col = center + 2; col <= box.right(); col++) right |= (pixels[offset + col] & 255) < 155;
            if (!left || !right) return false;
        }
        return true;
    }

    static boolean ownsUpperShaft(byte[] pixels, int width, int height, Head head) {
        float gap = (float) head.gap() * (8f / 8.2f);
        var budget = new PrintedBeamShafts.Budget(40000);
        var shafts = PrintedBeamShafts.at(pixels, width, height, (float) head.x(), (float) head.y(), gap, budget);
        if (budget.refused() || shafts.size() > 1) return false;
        if (!shafts.isEmpty()) return shafts.get(0).direction() < 0;
        var stem = PairedTremoloInk.stem(pixels, width, height, head.x(), head.y(), gap, 1);
        return stem != null && hasHorizontalBeamAtTip(pixels, width, height, stem.x(), stem.endY(), gap);
    }

    static void includeDetachedQuartetFingering(List<Mark> marks, List<Head> heads,
            ScorePageInterpretation score, byte[] raw, byte[] normalized, int width, int height) {
        if (raw == null || normalized == null || raw.length != (long) width * height
                || normalized.length != raw.length) return;
        var indexed = new Head[score.notes().size()];
        for (var head : heads) indexed[head.index()] = head;
        var upper = new HashSet<Integer>();
        for (var mark : marks) if (mark.placement() == Placement.ABOVE) upper.add(mark.noteIndex());
        for (var beam : score.beamSource().resolve().groups()) {
            if (beam.source().tupletMark() != null || !beam.source().bridges().equals(List.of(3, 3, 3))
                    || !beam.source().hooks().isEmpty() || beam.columns().size() != 4) continue;
            Head missing = null;
            int known = 0;
            for (var column : beam.columns()) {
                if (!column.usable() || column.owners().size() != 1) break;
                var h = indexed[column.owners().get(0)];
                if (h == null || h.harmonic() || !ClosedMonophonicSixteenths.regularQuartetHead(h.note())
                        || h.note().stemDirection() != 1 || h.note().tupletDivisor() != 1
                        || h.note().augmentationDots() != 0 || h.gap() < 10 || h.gap() > 24) break;
                if (upper.contains(h.index())) known++;
                else if (missing == null) missing = h;
                else break;
            }
            if (missing == null || known != 3) continue;
            int first = readDetachedQuartetDigit(raw, width, height, missing);
            if (first > 0 && first == readDetachedQuartetDigit(normalized, width, height, missing)) {
                marks.add(new Mark(missing.index(), first, Placement.ABOVE));
                upper.add(missing.index());
            }
        }
    }

    private static int readDetachedQuartetDigit(byte[] pixels, int width, int height, Head head) {
        float gap = (float) (head.gap() * 8 / 8.2);
        var budget = new PrintedBeamShafts.Budget(40000);
        var shafts = PrintedBeamShafts.at(pixels, width, height, (float) head.x(), (float) head.y(), gap, budget);
        if (budget.refused() || shafts.size() != 1 || shafts.get(0).direction() >= 0) return 0;
        int first = (int) Math.round(head.x() - .64 * gap), last = (int) Math.round(head.x() + .64 * gap);
        int tip = shafts.get(0).endY();
        int top = tip - Math.round(2.1f * gap), bottom = tip - 2;
        if (first < 0 || last >= width || top < 0 || bottom >= height) return 0;
        var boxes = wordDigits(pixels, width, height, first, top, last, bottom);
        if (boxes.size() != 1) return 0;
        var box = boxes.get(0);
        if (Math.abs(box.x() - head.x()) > .30 * gap || !upperDigitAtTip(box, gap, tip)) return 0;
        var read = JoinedDigitTemplates.inspect(pixels, width, height, new BitSet(),
                box.left(), box.top(), box.right(), box.bottom(), () -> {});
        return read != null && read.digit() > 0 && read.digit() <= 4 && read.best() >= .71f
                && read.best() - read.runner() >= .17f ? read.digit() : 0;
    }

    static void includeHighLedgerQuartetFingerings(List<Mark> marks, List<Head> heads,
            ScorePageInterpretation score, byte[] raw, byte[] normalized, int width, int height) {
        if (raw == null || normalized == null || raw.length != (long) width * height
                || normalized.length != raw.length) return;
        var indexed = new Head[score.notes().size()];
        for (var head : heads) indexed[head.index()] = head;
        var retained = new HashMap<Integer, Integer>();
        for (var mark : marks)
            if (mark.placement() == Placement.ABOVE) retained.put(mark.noteIndex(), mark.digit());
        var rows = new HashMap<Integer, List<Head>>();
        var descendingMeasures = new HashMap<Integer, Boolean>();
        for (var beam : score.beamSource().resolve().groups()) {
            if (beam.source().tupletMark() != null || !beam.source().bridges().equals(List.of(3, 3, 3))
                    || !beam.source().hooks().isEmpty() || beam.columns().size() != 4) continue;
            var quartet = new ArrayList<Head>();
            for (var column : beam.columns()) {
                if (!column.usable() || column.owners().size() != 1) break;
                var h = indexed[column.owners().get(0)];
                if (h == null || h.harmonic() || h.note().staffStep() < 7
                        || (h.note().staffStep() < 11
                                && !descendingMeasures.computeIfAbsent(h.note().measureIndex(),
                                        measure -> descendingSixteenthMeasure(score, measure)))
                        || !ClosedMonophonicSixteenths.regularQuartetHead(h.note())
                        || h.note().stemDirection() != -1 || h.note().tupletDivisor() != 1
                        || h.note().augmentationDots() != 0 || h.gap() < 10 || h.gap() > 24
                        || !quartet.isEmpty() && h.note().measureIndex() != quartet.get(0).note().measureIndex())
                    break;
                quartet.add(h);
            }
            if (quartet.size() == 4 && quartet.stream().anyMatch(h -> retained.containsKey(h.index())))
                rows.computeIfAbsent(quartet.get(0).note().measureIndex(), unused -> new ArrayList<>()).addAll(quartet);
        }
        for (var row : rows.values()) {
            if (row.size() < 8 || row.stream().filter(h -> retained.containsKey(h.index())).count() < 4) continue;
            boolean descending = descendingMeasures.getOrDefault(row.get(0).note().measureIndex(), false);
            var examples = new ArrayList<ObservedFingering>();
            var alignedExamples = new ArrayList<ObservedFingering>();
            for (var h : row) {
                Integer digit = retained.get(h.index());
                if (digit == null || digit == 0) continue;
                var a = highLedgerDigit(raw, width, height, h, false);
                var b = highLedgerDigit(normalized, width, height, h, false);
                boolean centered = a != null && b != null && a.agrees(b);
                if (!centered && descending && digit == 3) {
                    a = highLedgerDigit(raw, width, height, h, true);
                    b = highLedgerDigit(normalized, width, height, h, true);
                }
                if (a == null || b == null || !a.agrees(b)) continue;
                var example = new ObservedFingering(digit,
                        ruledFingerInk(raw, width, new BitSet(), a.left(), a.top(), a.right(), a.bottom()),
                        ruledFingerInk(normalized, width, new BitSet(), b.left(), b.top(), b.right(), b.bottom()));
                if (centered) examples.add(example);
                if (descending) alignedExamples.add(example);
            }
            for (var h : row) {
                if (retained.containsKey(h.index())) continue;
                var a = highLedgerDigit(raw, width, height, h, false);
                var b = highLedgerDigit(normalized, width, height, h, false);
                if (a == null || b == null || !a.agrees(b)) continue;
                int digit = readHighLedgerDigit(raw, width, height, a, examples, alignedExamples, false);
                if (digit > 0 && digit == readHighLedgerDigit(normalized, width, height, b, examples, alignedExamples, true))
                    marks.add(new Mark(h.index(), digit, Placement.ABOVE));
            }
        }
    }

    private static boolean descendingSixteenthMeasure(ScorePageInterpretation score, int measure) {
        if (measure < 0 || measure >= score.measures().size()
                || score.measures().get(measure).cadenceQuarterBeats() != 0
                || score.rests().stream().anyMatch(rest -> rest.measureIndex() == measure))
            return false;
        var notes = score.notes().stream().filter(note -> note.measureIndex() == measure)
                .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure)).toList();
        if (notes.size() != 12 || notes.get(0).positionInMeasure() > .15f
                || notes.get(11).positionInMeasure() < .85f || notes.get(0).staffStep() < 11
                || notes.get(0).staffStep() - notes.get(11).staffStep() < 4)
            return false;
        int previous = notes.get(0).staffStep();
        for (var note : notes) {
            if (!ClosedMonophonicSixteenths.regularQuartetHead(note) || note.stemDirection() != -1
                    || note.tupletDivisor() != 1 || note.augmentationDots() != 0
                    || note.staffStep() > previous || previous - note.staffStep() > 2)
                return false;
            previous = note.staffStep();
        }
        return true;
    }

    static WordDigit highLedgerDigit(byte[] ink, int width, int height, Head h, boolean reference) {
        float gap = (float) (h.gap() * 8 / 8.2);
        var budget = new PrintedBeamShafts.Budget(40000);
        var shafts = PrintedBeamShafts.at(ink, width, height, (float) h.x(), (float) h.y(), gap, budget);
        if (budget.refused() || shafts.size() != 1 || shafts.get(0).direction() <= 0) return null;
        // Only an already owned reference can use the wider crop.
        float radius = reference ? .94f : .70f;
        int l = (int) Math.round(h.x() - radius * gap), r = (int) Math.round(h.x() + radius * gap);
        int t = (int) Math.round(h.y() - 2.60 * gap), b = (int) Math.round(h.y() - .57 * gap);
        if (l < 0 || t < 0 || r >= width || b >= height) return null;
        var boxes = wordDigits(ink, width, height, l, t, r, b);
        if (boxes.size() != 1) return null;
        var shape = boxes.get(0);
        float separation = reference ? 1.34f : h.note().staffStep() >= 11 ? 1.12f : 1.24f;
        return Math.abs(shape.x() - h.x()) <= (reference ? .41f : .29f) * gap
                && h.y() - shape.bottom() <= separation * gap ? shape : null;
    }

    static int readHighLedgerDigit(byte[] ink, int width, int height, WordDigit box,
            List<ObservedFingering> references, List<ObservedFingering> alignedExamples, boolean normalized) {
        var empty = new BitSet();
        var read = JoinedDigitTemplates.inspect(ink, width, height, empty,
                box.left(), box.top(), box.right(), box.bottom(), () -> {});
        if (read == null) return 0;
        if (read.digit() >= 1 && read.digit() <= 4 && read.best() >= .60f
                && read.best() - read.runner() >= .083f) return read.digit();
        if (read.scores()[3] == read.best() && read.best() >= .73f && read.best() - read.runner() >= .06f)
            return 3;
        var shape = ruledFingerInk(ink, width, empty, box.left(), box.top(), box.right(), box.bottom());
        double best = 0;
        int digit = 0;
        for (int candidate = 1; candidate <= 4; candidate++) {
            if (read.scores()[candidate] < .55f || read.best() - read.scores()[candidate] > .07f) continue;
            double proof = observedDigitAgreement(shape, references, normalized, candidate);
            if (proof > best) {
                digit = candidate;
                best = proof;
            }
        }
        if (digit == 0 && !alignedExamples.isEmpty() && read.scores()[3] >= .61f
                && (read.scores()[3] == read.best() || read.scores()[8] == read.best())
                && alignsWithObservedThrees(shape, alignedExamples, normalized)) return 3;
        return digit;
    }

    private static boolean alignsWithObservedThrees(RuledFingerInk glyph,
            List<ObservedFingering> references, boolean normalized) {
        double best = 0, second = 0, rival = 0;
        for (var sample : references) {
            var ref = normalized ? sample.normalized() : sample.raw();
            int bestShared = 0;
            for (int shiftY = -2; shiftY <= 2; shiftY++) {
                for (int shiftX = -1; shiftX <= 1; shiftX++) {
                    int shared = 0;
                    for (int at = glyph.pixels().nextSetBit(0); at >= 0; at = glyph.pixels().nextSetBit(at + 1)) {
                        int x = at % 20 + shiftX, y = at / 20 + shiftY;
                        if (x >= 0 && x < 20 && y >= 0 && y < 32 && ref.pixels().get(y * 20 + x))
                            shared++;
                    }
                    bestShared = Math.max(bestShared, shared);
                }
            }
            double likeness = bestShared / (double) Math.max(1,
                    glyph.pixels().cardinality() + ref.pixels().cardinality() - bestShared);
            if (sample.digit() != 3) rival = Math.max(rival, likeness);
            else if (likeness > best) {
                second = best;
                best = likeness;
            } else second = Math.max(second, likeness);
        }
        return best >= .75 && second >= .72 && rival > 0 && (best + second) / 2 - rival >= .10;
    }

    static RuledFingerInk ruledFingerInk(byte[] ink, int width, BitSet excluded,
            int l, int t, int r, int b) {
        var visible = new BitSet(640);
        var pixels = new BitSet(640);
        for (int dy = 0; dy < 32; dy++) for (int dx = 0; dx < 20; dx++) {
            int x = l + Math.min(r - l, (2 * dx + 1) * (r - l + 1) / 40);
            int y = t + Math.min(b - t, (2 * dy + 1) * (b - t + 1) / 64);
            int at = y * width + x;
            int index = dy * 20 + dx;
            if (excluded.get(at)) continue;
            visible.set(index);
            if ((ink[at] & 255) <= 165) pixels.set(index);
        }
        return new RuledFingerInk(visible, pixels);
    }
}
