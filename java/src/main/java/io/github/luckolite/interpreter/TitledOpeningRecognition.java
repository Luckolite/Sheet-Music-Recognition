// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Recognizes a titled opening and recovers the first printed measure number. */
final class TitledOpeningRecognition {
    private TitledOpeningRecognition() {}

    static boolean hasTitledOpening(java.util.List<PlayingTechniqueDetector.Word> words,
            byte[] gray, int width, int height, java.util.List<MeasureRegion> measures) {
        if (TitledOpeningSourcePolicy.ACCEPTS_SLOPING_OPENING) {
            if (words == null || words.size() > 10000 || width < 3 || height < 3
                    || gray == null || gray.length != (long) width * height
                    || measures.size() < 2) return false;
            var opening = measures.get(0);
            var highest = measures.get(OpeningPartTempo.firstMeasure(measures));
            // A sloping opening staff can put a later bar slightly higher on the page.
            float overlap = Math.min(opening.bottom(), highest.bottom()) - Math.max(opening.top(), highest.top());
            float shorter = Math.min(opening.bottom() - opening.top(), highest.bottom() - highest.top());
            if (shorter <= 0 || overlap < shorter * .8f || highest.left() < opening.left()) return false;
        } else {
            if (words == null || words.size() > 10000 || width < 3 || height < 3
                    || gray == null || gray.length != (long) width * height
                    || measures.size() < 2 || OpeningPartTempo.firstMeasure(measures) != 0) return false;
        }
        float top = measures.get(0).top();
        if (top < .09f || top > .37f) return false;
        var captions = words.stream().filter(word -> OpeningPartTempo.valid(word)
                && word.bottom() < top + .006f && (partCaption(word.text()) || arrangementCredit(word.text()))
                && OpeningPartTempo.printedWord(word, gray, width, height)).toList();
        if (captions.isEmpty() || captions.size() > 48) return false;
        float left = measures.get(0).left(), right = measures.get(0).right();
        for (var measure : measures)
            if (Math.abs(measure.top() - top) < .008f) right = Math.max(right, measure.right());
        float center = (left + right) * .5f, span = right - left;
        for (var title : words) {
            if (!OpeningPartTempo.valid(title) || title.bottom() + .035f > top
                    || title.bottom() - title.top() < .015f
                    || title.right() - title.left() < span * .16f
                    || Math.abs((title.left() + title.right()) * .5f - center) > span * .17f
                    || partCaption(title.text()) || !title.text().strip().matches(
                            TitledOpeningSourcePolicy.TITLE_PATTERN)
                    || title.text().strip().chars().noneMatch(Character::isWhitespace)
                    || !OpeningPartTempo.printedWord(title, gray, width, height)) continue;
            var related = captions.stream().filter(caption ->
                    (caption.top() > title.top() - .025f
                            && (caption.bottom() <= title.top() || caption.top() >= title.bottom() - .004f))
                    || (partCaption(caption.text()) && caption.bottom() <= title.top()
                            && title.top() - caption.bottom() <= .026f
                            && Math.abs(caption.left() + caption.right() - title.left() - title.right())
                                    <= span * .24f)).toList();
            if (related.stream().anyMatch(caption -> partCaption(caption.text()))) return true;
            var credits = related.stream().filter(caption -> arrangementCredit(caption.text())).toList();
            for (var first : credits)
                for (var second : credits)
                    if (first.bottom() <= second.top() + .002f
                            && second.top() - first.top() >= .008f
                            && Math.min(first.right(), second.right())
                                    > Math.max(first.left(), second.left()) + .08f) return true;
        }
        return false;
    }

    private static boolean partCaption(String text) {
        if (TitledOpeningSourcePolicy.RECOGNIZES_LEADING_SOLO) {
            String caption = text.strip();
            return OpeningPartTempo.part(caption.replaceFirst("(?iu)^solo\\h+", "")) || caption.matches(
                    "(?iu)(?:piano|violin|viola|cello|flute|guitar)\\h+(?:solo\\h+)?accompaniment");
        }
        return OpeningPartTempo.part(text) || text.strip().matches(
                "(?iu)(?:piano|violin|viola|cello|flute|guitar)\\h+(?:solo\\h+)?accompaniment");
    }

    private static boolean arrangementCredit(String text) {
        return text.strip().matches(
                "(?iu)(?:[\\p{L}]+\\h+)?(?:arr\\.|arranged(?:\\h+by)?)\\h+\\p{L}.{5,100}");
    }
}
