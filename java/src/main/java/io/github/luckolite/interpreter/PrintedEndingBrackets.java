// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;
import java.util.regex.Pattern;

/** Volta evidence combines a connected straight roof/downward hook with its printed selectors. */
final class PrintedEndingBrackets {
    record Mark(
            int start,
            int end,
            List<Integer> passes,
            String text,
            float x,
            int staffIndex,
            int staffCount,
            boolean openRight,
            boolean precedingRoof) {
        Mark(
                int start,
                int end,
                List<Integer> passes,
                String text,
                float x,
                int staffIndex,
                int staffCount) {
            this(start, end, passes, text, x, staffIndex, staffCount, false, false);
        }
    }

    private record Continuation(
            int start, int end, int staffIndex, int staffCount, boolean endsSystem,
            float right, float joinAllowance, boolean closingHook) {}

    private record EndingSpan(Mark mark, int left, int right, double roof, boolean needsPair) {}

    private static final Pattern SELECTOR =
            Pattern.compile("\\d{1,3}\\.?\\s*(?:[,&]\\s*\\d{1,3}\\.?\\s*)*");
    private static final Pattern INTEGER = Pattern.compile("\\d+");
    private static final Pattern SELECTOR_CHORD = Pattern.compile(
            "([12])\\.\\s*[A-G](?:[#b\\x{266F}\\x{266D}])?(?:(?:m|maj|min|sus|dim|aug)?[0-9]*)?(?:/[A-G](?:[#b\\x{266F}\\x{266D}])?)?");

    private record Selector(
            PlayingTechniqueDetector.Word word, List<Integer> passes, String text, boolean includesHook) {}

    private PrintedEndingBrackets() {}

    /** The scan frame spans the page well beyond any printed staff or ending hook. */
    private static int scanFrameInset(
            byte[] gray, int width, int height, int edge, int direction) {
        int margin = Math.min(24, width / 90);
        int top = height / 9, bottom = height - top;
        if (margin < 3 || bottom - top < 80) return 0;
        int matched = 0;
        for (; matched < margin; matched++) {
            int column = edge + direction * matched;
            int light = 0;
            int allowance = (bottom - top) / 50;
            for (int y = top, pixel = y * width + column; y < bottom; y++, pixel += width)
                if ((gray[pixel] & 255) >= 170 && ++light > allowance) break;
            if (light > allowance) break;
        }
        return matched >= 2 && matched < margin ? matched : 0;
    }

    static List<Mark> detect(
            byte[] gray,
            int width,
            int height,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures,
            List<PlayingTechniqueDetector.Word> words) {
        return detect(gray, width, height, staffs, measures, words, null);
    }

    static List<Mark> detect(
            byte[] gray, int width, int height, List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures, List<PlayingTechniqueDetector.Word> words,
            List<PrintedRepeatGlyphs.Mark> repeats) {
        if (gray == null
                || width <= 0
                || height <= 0
                || gray.length != (long) width * height
                || staffs == null
                || measures == null
                || words == null) return List.of();
        int firstColumn = scanFrameInset(gray, width, height, 0, 1);
        int lastColumn = width - scanFrameInset(gray, width, height, width - 1, -1);
        var selectors = new ArrayList<Selector>();
        for (var word : words) {
            String text = word.text().trim();
            boolean includesHook = text.startsWith("|");
            if (includesHook) text = text.substring(1).trim();
            var passes = passes(text);
            if (!passes.isEmpty()) selectors.add(new Selector(word, passes, text, includesHook));
        }
        var result = new ArrayList<Mark>();
        var profile = new VoltaStrokeProfile();
        var components = new VoltaComponents(gray, width,
                PackedRasterBytes.PREFER_PACKED_VOLTA_WALK ? i -> allInk(gray, i) : null);
        var continuations = new ArrayList<Continuation>();
        for (var staff : staffs) {
            float gap = staff.gap();
            if (!Float.isFinite(gap) || gap < 5 || gap > Math.min(width, height) / 8f) continue;
            int top = Math.max(0, Math.round(staff.top() - gap * 11));
            int bottom = Math.min(height - 1, Math.round(staff.top() - gap * .3f));
            if (bottom <= top) continue;
            var spans = new ArrayList<EndingSpan>();
            components.reset(top, bottom - top + 1, firstColumn, lastColumn);
            while (components.next()) {
                int left = components.left, right = components.right;
                int first = components.first, last = components.last;
                int w = right - left + 1, h = last - first + 1;
                // A full intermediate system may carry only the roof stroke.
                boolean possibleMiddle = w >= gap * 12 && h <= Math.max(2, Math.ceil(gap * .35f))
                        && staff.top() - (top + first) >= gap * 2.5f
                        && staff.top() - (top + first) <= gap * 8f;
                if (w < gap * 4.4f || !possibleMiddle && h <= gap * .5f
                        || h >= gap * 10 || first == 0) continue;
                components.project(profile, h);
                int[] roof = profile.roof, floor = profile.floor;
                if (!profile.fit(w, h, gap, Math.max(2, (int) Math.ceil(gap * .35f)),
                        Math.max(2, Math.round(gap * .4f)))) continue;
                double slope = profile.slope(), intercept = profile.intercept();
                boolean closingHook = profile.hookCount() == 1 && w >= gap * 12
                        && profile.hookColumn(0) > w - gap * 1.25f;
                if (closingHook || possibleMiddle && profile.hookCount() == 0) {
                    int start = openingBoundary(measures, staff, left, -1, width, height);
                    int end = PrintedRepeatGlyphs.boundary(measures, staff, right, true, width, height);
                    if (start >= 0 && end > start) {
                        boolean lastBar = rowLast(measures, staff, end - 1, height);
                        if (closingHook || lastBar)
                            continuations.add(new Continuation(start, end, staff.index(), staff.count(),
                                    lastBar, right / (float) width, gap * 1.1f / width, closingHook));
                    }
                }
                for (int hookIndex = 0; hookIndex < profile.hookCount(); hookIndex++) {
                    int origin = profile.hookColumn(hookIndex);
                    int limit = hookIndex + 1 < profile.hookCount() ? profile.hookColumn(hookIndex + 1) : w - 1;
                    int segmentLeft = left + origin, segmentRight = left + limit;
                    int hook = profile.hookDepth(hookIndex);
                    boolean shortRoof = limit - origin <= gap * 6;
                    if (shortRoof && (limit - origin < gap * 4.4f || profile.hookCount() != 1
                            || origin > gap * .4f || hook < gap * 1.4f)) continue;
                    PlayingTechniqueDetector.Word matched = null;
                    List<Integer> passes = null;
                    String matchedText = null;
                    boolean ambiguous = false;
                    for (var selector : selectors) {
                        var word = selector.word();
                        float l = word.left() * width,
                                r = word.right() * width,
                                t = word.top() * height,
                                b = word.bottom() * height;
                        if (selector.includesHook()
                                && (l > segmentLeft + gap * .15f || r <= segmentLeft)) continue;
                        double roofY = top + first + slope * (l - left) + intercept;
                        if (l < segmentLeft - gap * .3f
                                || l > segmentLeft + 5 * gap
                                || r >= segmentRight
                                || t < roofY - gap * .3f
                                || b > roofY + Math.min(4 * gap, hook)) {
                            // OCR boxes can include whitespace and the adjacent bracket stroke.
                            // Retry only nearby selectors, using their ink outside this proved
                            // roof.
                            if (l < segmentLeft - gap * 1.3f
                                    || l > segmentLeft + 5 * gap
                                    || r >= segmentRight
                                    || t < roofY - gap
                                    || b > roofY + Math.min(4 * gap, hook) + gap) continue;
                            // A wide OCR box can include the adjacent ending's closing hook.
                            int firstSelectorColumn = Math.max(0, (int) Math.floor(l));
                            if (l < segmentLeft - gap) firstSelectorColumn = segmentLeft;
                            int inkLeft = width,
                                    inkRight = -1,
                                    inkTop = height,
                                    inkBottom = -1,
                                    inkCount = 0;
                            for (int yy = Math.max(0, (int) Math.floor(t));
                                    yy < Math.min(height, (int) Math.ceil(b));
                                    yy++) {
                                for (int xx = firstSelectorColumn;
                                        xx < Math.min(width, (int) Math.ceil(r));
                                        xx++) {
                                    if ((gray[yy * width + xx] & 255) >= 170) continue;
                                    int rx = xx - left, ry = yy - top - first;
                                    if (rx >= 0 && rx < w && ry >= roof[rx] && ry <= floor[rx])
                                        continue;
                                    inkLeft = Math.min(inkLeft, xx);
                                    inkRight = Math.max(inkRight, xx);
                                    inkTop = Math.min(inkTop, yy);
                                    inkBottom = Math.max(inkBottom, yy);
                                    inkCount++;
                                }
                            }
                            if (inkCount < gap
                                    || inkRight - inkLeft < gap * .25f
                                    || inkBottom - inkTop < gap * .5f) continue;
                            l = inkLeft;
                            r = inkRight + 1;
                            t = inkTop;
                            b = inkBottom + 1;
                            roofY = top + first + slope * (l - left) + intercept;
                            if (l < segmentLeft
                                    || l > segmentLeft + 5 * gap
                                    || r >= segmentRight
                                    || t < roofY
                                    || b > roofY + Math.min(4 * gap, hook) + gap * .15f) continue;
                        }
                        if (matched != null) {
                            ambiguous = true;
                            break;
                        }
                        matched = word;
                        passes = selector.passes();
                        matchedText = selector.text();
                    }
                    if (ambiguous) continue;
                    double roofY = top + first + slope * origin + intercept;
                    boolean needsPair = false;
                    if (matched == null) {
                        var optical = isolatedSelector(gray, width, height, segmentLeft, segmentRight,
                                roofY, slope, hook, gap, words,
                                joinedChordSelector(words, width, height, segmentLeft, roofY, gap),
                                hookIndex + 1 < profile.hookCount());
                        if (optical == null) {
                            matched = plainSelector(gray, width, height, segmentLeft, segmentRight,
                                    roofY, slope, hook, gap);
                            needsPair = true;
                        } else {
                            matched = optical.word();
                            needsPair = optical.needsPair();
                        }
                        if (matched == null) continue;
                        matchedText = matched.text();
                        passes = passes(matchedText);
                    }
                    int start =
                            PrintedRepeatGlyphs.boundary(
                                    measures, staff, segmentLeft, false, width, height);
                    if (start < 0)
                        start = openingBoundary(measures, staff, segmentLeft, segmentRight, width, height);
                    int end =
                            PrintedRepeatGlyphs.boundary(
                                    measures, staff, segmentRight, true, width, height);
                    // Some engravers print only a short open roof over the second
                    // ending. The adjacent complete first roof must prove its ownership.
                    if (shortRoof) {
                        if (start < 0 || !passes.equals(List.of(2))) continue;
                        var bar = measures.get(start);
                        if (segmentRight < bar.left() * width + gap * 2
                                || segmentRight >= bar.right() * width - gap * .2f) continue;
                        end = start + 1;
                        needsPair = true;
                    } else if (end < 0 && start > 0 && profile.hookCount() == 1 && !needsPair
                            && passes.equals(List.of(2))) {
                        end = openSecondEndingBoundary(measures, staff, start, segmentRight, width, height, result);
                    }
                    if (start < 0 || end <= start) continue;
                    var mark =
                            new Mark(
                                    start,
                                    end,
                                    passes,
                                    matchedText,
                                    segmentLeft / (float) width,
                                    staff.index(),
                                    staff.count(),
                                    hookIndex + 1 == profile.hookCount(),
                                    origin > gap * 6);
                    spans.add(new EndingSpan(mark, segmentLeft, segmentRight, roofY, needsPair));
                }
            }
            for (var span : spans)
                if ((!span.needsPair || hasPairedSelector(span, spans, gap))
                        && !result.contains(span.mark)) result.add(span.mark);
        }
        for (int i = 0; i < result.size(); i++) {
            var mark = result.get(i);
            if (!mark.openRight || !mark.passes.contains(1)) continue;
            // A roof without a hook can connect systems but cannot close an ending.
            int boundary = mark.end;
            while (boundary < measures.size()) {
                final int start = boundary;
                var matches = continuations.stream().distinct().filter(c -> c.start == start
                        && c.staffIndex == mark.staffIndex && c.staffCount == mark.staffCount
                        && measures.get(c.start).top() > measures.get(start - 1).bottom()
                        && (c.endsSystem || adjacentSecondEnding(c, result))).toList();
                if (matches.size() != 1) break;
                var continuation = matches.get(0);
                boundary = continuation.end;
                if (!continuation.closingHook) continue;
                result.set(i, new Mark(mark.start, boundary, mark.passes, mark.text, mark.x,
                        mark.staffIndex, mark.staffCount, false, mark.precedingRoof));
                break;
            }
            // A chain of complete middle roofs can reach a physical page edge
            // without closing. Retain the open end for document-level proof.
            if (boundary == measures.size() && boundary > mark.end && result.get(i).openRight)
                result.set(i, new Mark(mark.start, boundary, mark.passes, mark.text, mark.x,
                        mark.staffIndex, mark.staffCount, true, mark.precedingRoof));
        }
        addSharedDividerPair(gray, width, height, staffs, measures, selectors, result, repeats);
        result.sort(Comparator.comparingInt(Mark::start).thenComparingInt(Mark::end));
        return List.copyOf(result);
    }

    private static int openSecondEndingBoundary(
            List<MeasureRegion> measures, PlayingTechniqueDetector.Staff staff, int start,
            int roofRight, int width, int height, List<Mark> previous) {
        var opening = measures.get(start);
        if (opening.top() <= measures.get(start - 1).bottom()
                || previous.stream().noneMatch(mark -> mark.end == start
                        && mark.passes.equals(List.of(1))
                        && mark.staffIndex == staff.index() && mark.staffCount == staff.count())) return -1;
        float staffCenter = (staff.top() + staff.bottom()) * .5f / height;
        int found = -1;
        for (int index = start; index < measures.size(); index++) {
            var measure = measures.get(index);
            if (staffCenter < measure.top() - staff.gap() / height
                    || staffCenter > measure.bottom() + staff.gap() / height) break;
            if (roofRight <= measure.left() * width || roofRight >= measure.right() * width) continue;
            if (found >= 0) return -1;
            found = index + 1;
        }
        return found;
    }

    /** A continuous roof can use just the shared repeat-side divider for both endings. */
    private static void addSharedDividerPair(byte[] gray, int width, int height,
            List<PlayingTechniqueDetector.Staff> staffs, List<MeasureRegion> measures,
            List<Selector> selectors, List<Mark> result, List<PrintedRepeatGlyphs.Mark> repeats) {
        var firsts = selectors.stream().filter(s -> !s.includesHook && s.text.equals("1")).toList();
        var seconds = selectors.stream().filter(s -> !s.includesHook && s.text.equals("2")).toList();
        if (firsts.isEmpty() || seconds.isEmpty()) return;
        var rails = repeats == null
                ? PrintedRepeatGlyphs.detect(gray, width, height, staffs, measures) : repeats;
        for (var rail : rails) {
            int boundary = rail.boundary();
            if (!rail.outgoing() || boundary <= 0 || boundary >= measures.size()) continue;
            var overlapping = result.stream().filter(mark -> mark.start < boundary + 1 && mark.end > boundary - 1).toList();
            boolean firstFound = overlapping.stream().anyMatch(mark -> sharedSpan(mark, boundary - 1, 1));
            boolean secondFound = overlapping.stream().anyMatch(mark -> sharedSpan(mark, boundary, 2));
            if (firstFound && secondFound || overlapping.stream().anyMatch(mark ->
                    !sharedSpan(mark, boundary - 1, 1) && !sharedSpan(mark, boundary, 2))) continue;
            var firstBar = measures.get(boundary - 1);
            var secondBar = measures.get(boundary);
            for (var staff : staffs) {
                float gap = staff.gap();
                float center = (staff.top() + staff.bottom()) * .5f / height;
                if (staff.count() != 1 || rail.staffCount() != 1 || staff.index() != rail.staffIndex()
                        || gap < 6 || center < firstBar.top() || center > firstBar.bottom()
                        || center < secondBar.top() || center > secondBar.bottom()) continue;
                var first = scopedPlainSelector(firsts, firstBar, staff, width, height);
                var second = scopedPlainSelector(seconds, secondBar, staff, width, height);
                if (first == null || second == null
                        || Math.abs(first.top() - second.top()) * height > gap * .3f
                        || Math.abs(first.bottom() - second.bottom()) * height > gap * .45f) continue;
                if (!sharedDividerRoof(gray, width, height, firstBar, secondBar, staff, first, second)) continue;
                if (!firstFound)
                    result.add(new Mark(boundary - 1, boundary, List.of(1), "1", firstBar.left(), 0, 1));
                if (!secondFound)
                    result.add(new Mark(boundary, boundary + 1, List.of(2), "2", secondBar.left(), 0, 1, true, false));
                break;
            }
        }
    }

    private static boolean sharedSpan(Mark mark, int start, int pass) {
        return mark.start == start && mark.end == start + 1 && mark.passes.equals(List.of(pass))
                && mark.staffIndex == 0 && mark.staffCount == 1;
    }

    private static PlayingTechniqueDetector.Word scopedPlainSelector(List<Selector> selectors,
            MeasureRegion bar, PlayingTechniqueDetector.Staff staff, int width, int height) {
        PlayingTechniqueDetector.Word result = null;
        float gap = staff.gap();
        for (var selector : selectors) {
            var word = selector.word;
            float offset = (word.left() - bar.left()) * width;
            float inkHeight = (word.bottom() - word.top()) * height;
            float above = staff.top() - word.bottom() * height;
            if (offset < -gap * .35f || offset > gap * 2.2f || word.right() >= bar.right()
                    || (word.right() - word.left()) * width > gap * 2.8f
                    || inkHeight < gap * .7f || inkHeight > gap * 2.4f
                    || above < gap * .35f || above > gap * 2.5f) continue;
            if (result != null && !result.equals(word)) return null;
            result = word;
        }
        return result;
    }

    private static boolean sharedDividerRoof(byte[] gray, int width, int height,
            MeasureRegion firstBar, MeasureRegion secondBar, PlayingTechniqueDetector.Staff staff,
            PlayingTechniqueDetector.Word first, PlayingTechniqueDetector.Word second) {
        float gap = staff.gap();
        int left = Math.max(0, Math.round(firstBar.left() * width + gap));
        int right = Math.min(width - 1, Math.round(secondBar.right() * width - gap));
        int split = Math.round(secondBar.left() * width);
        int low = Math.max(0, Math.round(Math.min(first.top(), second.top()) * height - gap * .7f));
        int high = Math.min(height - 1, Math.round(Math.min(first.top(), second.top()) * height - gap * .12f));
        int floor = Math.min(height - 1, Math.round(staff.top()));
        if (split - left < gap * 6 || right - split < gap * 6 || high >= floor) return false;
        for (int roof = low; roof <= high; roof++) {
            int leftInk = 0, rightInk = 0;
            for (int x = left; x < split; x++) if ((gray[roof * width + x] & 255) < 190) leftInk++;
            for (int x = split; x <= right; x++) if ((gray[roof * width + x] & 255) < 190) rightInk++;
            if (leftInk < (split - left) * .92f || rightInk < (right - split + 1) * .92f) continue;
            for (int x = Math.max(left, split - Math.round(gap * .6f));
                    x <= Math.min(right, split + Math.round(gap)); x++) {
                int ink = 0;
                for (int y = roof; y <= floor; y++) if ((gray[y * width + x] & 255) < 190) ink++;
                if (ink >= (floor - roof + 1) * .9f) return true;
            }
        }
        return false;
    }

    private static boolean adjacentSecondEnding(Continuation continuation, List<Mark> markings) {
        int matches = 0;
        for (var mark : markings) {
            float distance = mark.x - continuation.right;
            if (mark.start == continuation.end && mark.passes.equals(List.of(2))
                    && mark.staffIndex == continuation.staffIndex
                    && mark.staffCount == continuation.staffCount
                    && distance >= 0 && distance <= continuation.joinAllowance) matches++;
        }
        return matches == 1;
    }

    private static int openingBoundary(
            List<MeasureRegion> measures, PlayingTechniqueDetector.Staff staff,
            int x, int roofRight, int width, int height) {
        float center = (staff.top() + staff.bottom()) * .5f / height;
        float tolerance = staff.gap() / height;
        float left = Float.POSITIVE_INFINITY;
        int first = -1;
        for (int i = 0; i < measures.size(); i++) {
            var measure = measures.get(i);
            if (center < measure.top() - tolerance || center > measure.bottom() + tolerance
                    || measure.left() >= left) continue;
            left = measure.left();
            first = i;
        }
        float distance = left * width - x;
        if (first < 0 || distance < 0) return -1;
        if (distance <= staff.gap() * 4.65f) return first;
        // Some roofs begin above the clef, well before the first playable bar.
        // The longer reach is valid only when the same roof covers that whole bar.
        return distance <= staff.gap() * 7
                && roofRight >= measures.get(first).right() * width - staff.gap() * 2.5f
                ? first : -1;
    }

    private static boolean rowLast(
            List<MeasureRegion> measures, PlayingTechniqueDetector.Staff staff, int bar, int height) {
        if (bar + 1 == measures.size()) return true;
        var next = measures.get(bar + 1);
        float y = (staff.top() + staff.bottom()) * .5f / height;
        return y < next.top() - staff.gap() / height;
    }

    private static boolean hasPairedSelector(EndingSpan span, List<EndingSpan> spans, float gap) {
        int matches = 0;
        for (var other : spans) {
            if (other == span || Math.abs(span.roof - other.roof) > gap * .3f) continue;
            var first = span.left < other.left ? span : other;
            var second = first == span ? other : span;
            if (!first.mark.openRight && first.mark.passes.equals(List.of(1))
                    && second.mark.passes.equals(List.of(2)) && first.mark.end == second.mark.start
                    && second.left >= first.right
                    && second.left - first.right <= gap * (second.right - second.left <= gap * 6 ? 1.6f : 1.1f))
                matches++;
        }
        return matches == 1;
    }

    /** Adjacent numbered brackets can use plain digits with no printed period. */
    private static PlayingTechniqueDetector.Word plainSelector(
            byte[] gray, int width, int height, int left, int right,
            double roofY, double slope, int hook, float gap) {
        int x0 = left + Math.max(2, Math.round(.25f * gap));
        int x1 = Math.min(right - 1, left + Math.round(2.8f * gap));
        int y0 = Math.max(0, (int) Math.ceil(roofY + Math.max(0, slope * (x1 - left)) + gap * .28f));
        int y1 = Math.min(height - 1, (int) Math.floor(roofY + Math.min(2.8f * gap, hook + gap * .55f)));
        if (x1 <= x0 || y1 <= y0 || (long) (x1 - x0 + 1) * (y1 - y0 + 1) > 16_384)
            return null;
        var graph = RawNumeralComponents.capture(
                gray, width, height, x0, y0, x1, y1, () -> {}, () -> {});
        RawNumeralComponents.Component digit = null;
        for (var component : graph.components()) {
            if (component.size() < Math.max(3, gap * gap * .022f)) continue;
            if (digit != null || component.left == x0 || component.right == x1
                    || component.top == y0 || component.bottom == y1) return null;
            digit = component;
        }
        if (digit == null || digit.left - left > gap || digit.top - roofY > gap * 1.12f)
            return null;
        int w = digit.right - digit.left + 1, h = digit.bottom - digit.top + 1;
        if (h < .83f * gap || h > 1.75f * gap || w < .23f * gap || w > 1.12f * gap)
            return null;
        var reading = JoinedDigitTemplates.inspect(gray, width, height, new BitSet(),
                digit.left, digit.top, digit.right, digit.bottom, () -> {}, true);
        if (reading == null) return null;
        int value;
        if (w <= .46f * h && reading.scores()[1] >= .52f
                && reading.scores()[1] - reading.runner() >= .12f && slenderOne(digit, width)) {
            value = 1;
        } else if (reading.digit() == 2 && reading.best() >= .62f
                && reading.best() - reading.runner() >= .15f) {
            value = 2;
        } else return null;
        return new PlayingTechniqueDetector.Word(Integer.toString(value),
                digit.left / (float) width, digit.top / (float) height,
                (digit.right + 1) / (float) width, (digit.bottom + 1) / (float) height);
    }

    private static int joinedChordSelector(
            List<PlayingTechniqueDetector.Word> words, int width, int height,
            int left, double roof, float gap) {
        int value = 0;
        for (var word : words) {
            if (word.left() * width < left - gap || word.left() * width > left + gap * 2
                    || word.top() * height < roof - gap || word.top() * height > roof + gap * 2
                    || word.right() * width > left + gap * 7) continue;
            var match = SELECTOR_CHORD.matcher(word.text().strip());
            if (!match.matches()) continue;
            int found = Integer.parseInt(match.group(1));
            if (value != 0 && value != found) return 0;
            value = found;
        }
        return value;
    }

    private record OpticalSelector(PlayingTechniqueDetector.Word word, boolean needsPair) {}

    /** A missing page OCR token can be recovered from a digit and its independent period. */
    private static OpticalSelector isolatedSelector(
            byte[] gray, int width, int height, int left, int right,
            double roofY, double slope, int hook, float gap,
            List<PlayingTechniqueDetector.Word> words, int chordSelector, boolean closedRoof) {
        int cropLeft = left + Math.max(2, Math.round(.16f * gap));
        int cropRight = Math.min(right - 1, left + Math.round(3 * gap));
        int top = Math.max(0, (int) Math.ceil(roofY + Math.max(0, slope * (cropRight - left))) + 1);
        int bottom = Math.min(height - 1, (int) Math.floor(roofY + Math.min(3.15f * gap, hook + .65f * gap)));
        if (cropLeft > cropRight || top > bottom
                || (long) (cropRight - cropLeft + 1) * (bottom - top + 1) > 16_384) return null;
        var graph = RawNumeralComponents.capture(gray, width, height, cropLeft, top, cropRight, bottom,
                () -> {}, () -> {});
        OpticalSelector candidate = null;
        for (var digit : graph.components()) {
            int glyphHeight = digit.bottom - digit.top + 1;
            int glyphWidth = digit.right - digit.left + 1;
            if (digit.left - left > 1.4f * gap || digit.right == cropRight
                    || glyphHeight < .72f * gap || glyphHeight > 2.2f * gap
                    || glyphWidth < .22f * gap || glyphWidth > 1.2f * gap) continue;
            for (var dot : graph.components()) {
                float dotGap = dot.left - digit.right;
                int dotWidth = dot.right - dot.left + 1;
                int dotHeight = dot.bottom - dot.top + 1;
                boolean compactPeriod = dotHeight <= Math.ceil(.35f * gap)
                        || dotHeight <= Math.ceil(.47f * gap)
                                && Math.abs(dotWidth - dotHeight) <= Math.ceil(.12f * gap)
                                && dot.size() >= dotWidth * dotHeight * .55f;
                if (dotGap <= 0 || dotGap > .70f * gap || dot.right == cropRight
                        || dotWidth > Math.ceil(.45f * gap) || !compactPeriod
                        || Math.abs(dot.bottom - digit.bottom) > .24f * gap) continue;
                // A separator in a multi-pass selector must never become a terminal period.
                var followingInk = graph.components().stream().filter(other -> other.left > dot.right
                        && other.left - dot.right <= gap
                        && other.bottom - other.top + 1 >= .72f * gap).toList();
                if (!followingInk.isEmpty() && chordSelector == 0
                        && words.stream().noneMatch(word ->
                                ownsFollowingChord(word, followingInk, dot.right, width, height, gap)))
                    continue;
                var reading = JoinedDigitTemplates.inspect(gray, width, height, new BitSet(),
                        digit.left, digit.top, digit.right, digit.bottom, () -> {}, true);
                if (reading == null) continue;
                boolean provedOne = glyphWidth <= .50f * glyphHeight
                        && reading.scores()[1] >= .50f
                        && reading.scores()[1] - reading.runner() >= .12f
                        && slenderOne(digit, width);
                // A compressed serif 1 can be too narrow for the digit templates.
                provedOne |= reading.digit() < 0 && glyphWidth <= .27f * glyphHeight
                        && glyphHeight >= gap && condensedOne(digit, gray, width);
                boolean reliableDigit = reading.digit() >= 1 && reading.best() >= .65f
                        && reading.best() - reading.runner() >= .12f;
                // A sans-serif 1 can be a compact solid stroke next to its printed period.
                // A separate adjacent second selector must corroborate that weak numeral.
                boolean needsPair = !provedOne && !reliableDigit && closedRoof
                        && (reading.digit() < 0 || reading.digit() == 1)
                        && glyphHeight >= gap && glyphWidth <= .31f * glyphHeight
                        && digit.size() >= glyphWidth * glyphHeight * .7f;
                if (!provedOne && !reliableDigit && !needsPair) continue;
                int value = provedOne || needsPair ? 1 : reading.digit();
                if (!followingInk.isEmpty() && chordSelector != 0 && value != chordSelector) continue;
                if (candidate != null) return null;
                var word = new PlayingTechniqueDetector.Word(value + ".",
                        digit.left / (float) width, digit.top / (float) height,
                        (dot.right + 1) / (float) width, (Math.max(dot.bottom, digit.bottom) + 1) / (float) height);
                candidate = new OpticalSelector(word, needsPair);
            }
        }
        return candidate;
    }

    private static boolean ownsFollowingChord(
            PlayingTechniqueDetector.Word word, List<RawNumeralComponents.Component> ink,
            int dotRight, int width, int height, float gap) {
        if (!SELECTOR_CHORD.matcher("1." + word.text().strip()).matches()) return false;
        float left = word.left() * width, right = word.right() * width;
        float top = word.top() * height, bottom = word.bottom() * height;
        // The OCR box can overlap the period; the detached chord ink must still lie after it.
        if (left < dotRight - gap * .50f || left > dotRight + gap) return false;
        float tolerance = gap * .25f;
        return ink.stream().allMatch(component -> left - tolerance <= component.left
                && component.right < right + tolerance && top - tolerance <= component.top
                && component.bottom < bottom + tolerance);
    }

    private static boolean condensedOne(
            RawNumeralComponents.Component digit, byte[] gray, int width) {
        int height = digit.bottom - digit.top + 1;
        int cap = 0, foot = 0, middle = 0, stem = 0;
        for (int y = digit.top; y <= digit.bottom; y++) {
            int row = y - digit.top;
            if ((gray[y * width + digit.left + 1] & 255) < 150) stem++;
            if ((gray[y * width + digit.left] & 255) >= 150) continue;
            if (row < height * .25f) cap++;
            else if (row >= height * .75f) foot++;
            else middle++;
        }
        return stem >= height * .9f && cap >= 2 && foot >= 2 && middle <= height * .1f;
    }

    private static boolean slenderOne(RawNumeralComponents.Component glyph, int width) {
        int height = glyph.bottom - glyph.top + 1;
        int[] columns = new int[glyph.right - glyph.left + 1];
        for (int i = 0; i < glyph.size(); i++) columns[glyph.pixel(i) % width - glyph.left]++;
        int stemLeft = columns.length, stemRight = -1;
        for (int x = 0; x < columns.length; x++) {
            if (columns[x] < .8f * height) continue;
            stemLeft = Math.min(stemLeft, x);
            stemRight = x;
        }
        if (stemLeft == 0 || stemRight < stemLeft || stemRight == columns.length - 1) return false;
        boolean cap = false, leftFoot = false, rightFoot = false;
        for (int i = 0; i < glyph.size(); i++) {
            int pixel = glyph.pixel(i);
            int x = pixel % width - glyph.left, y = pixel / width - glyph.top;
            cap |= x < stemLeft && y < .3f * height;
            leftFoot |= x < stemLeft && y >= .75f * height;
            rightFoot |= x > stemRight && y >= .75f * height;
        }
        return cap && leftFoot && rightFoot;
    }

    static List<Integer> passes(String text) {
        if (text == null) return List.of();
        text = text.trim();
        if (text.isEmpty() || text.charAt(0) < '0' || text.charAt(0) > '9'
                || !SELECTOR.matcher(text).matches()) return List.of();
        var values = new ArrayList<Integer>();
        var matcher = INTEGER.matcher(text);
        while (matcher.find()) {
            int value = Integer.parseInt(matcher.group());
            if (value < 1 || value > 128 || values.contains(value)) return List.of();
            values.add(value);
        }
        return List.copyOf(values);
    }
    private static final long INK_HIGH_BITS = 0x8080808080808080L;
    private static final long INK_BIAS = 0x0101010101010101L * (170 - 128);

    private static boolean allInk(byte[] gray, int offset) {
        long tones = PackedRasterBytes.readLittleEndian(gray, offset);
        return (((tones | INK_HIGH_BITS) - INK_BIAS) & tones & INK_HIGH_BITS) == 0;
    }
}
