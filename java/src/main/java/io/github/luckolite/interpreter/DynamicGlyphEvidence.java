// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Independent literal OCR can corroborate, but never replace, a bounded glyph comparison. */
final class DynamicGlyphEvidence {
    static final int MASK_WIDTH = 32;
    static final int MASK_HEIGHT = 48;
    static final double MAX_LOG_ASPECT_DISTANCE = .4;
    static final float LOG_ASPECT_PENALTY = .25f;
    static final java.util.List<String> LEVELS =
            java.util.List.of("p", "pp", "ppp", "m", "mp", "mf", "f", "ff", "fff");

    private static final class LiteralPattern {
        private static final java.util.regex.Pattern COMPOUND =
                java.util.regex.Pattern.compile("(?:m[fp]|f{2,3}|p{2,3})");
    }

    private DynamicGlyphEvidence() {}

    /** Joined mezzo glyphs need stronger evidence to disambiguate a truncated m. */
    record Match(String text, float score, float margin) {
        boolean accepted() {
            return score >= .50f && margin >= .07f
                    || (text.equals("mf") || text.equals("mp"))
                            && (score >= .40f && margin >= .14f || score >= .55f && margin >= .06f);
        }
    }

    static boolean corroborated(String glyph, float score, float margin, String literal) {
        return (glyph.equals("mf") || glyph.equals("mp"))
                && glyph.equals(literal)
                && score >= .40f
                && margin >= .08f;
    }

    @FunctionalInterface
    interface PartMatcher {
        boolean matches(String expected, byte[] pixels, int width, int height);
    }

    private record Body(int left, int top, int right, int bottom, int seed) {
        int width() { return right - left; }
        int height() { return bottom - top; }
    }

    /**
     * Two independently printed italic bodies can overlap their x bounds even
     * when the white channel between them remains visible.
     */
    static PlayingTechniqueDetector.Word separatedMezzoForte(byte[] gray, int width, int height,
            int left, int top, int right, int bottom, PartMatcher matcher) {
        int w = right - left, h = bottom - top;
        if (left < 0 || right > width || top < 0 || bottom > height
                || h < 12 || h > 96 || w < h * .7f || w > h * 2.05f) return null;
        var marks = new int[w * h];
        var queue = new int[marks.length];
        Body a = null, b = null;
        int minimum = Math.max(6, Math.round(h * h * .009f));
        for (int seed = 0; seed < marks.length; seed++) {
            int x = seed % w, y = seed / w;
            if (marks[seed] != 0 || (gray[(top + y) * width + left + x] & 255) > 144) continue;
            int key = seed + 1;
            marks[seed] = key;
            queue[0] = seed;
            int size = 1, l = x, r = x + 1, t = y, d = y + 1;
            for (int i = 0; i < size; i++) {
                x = queue[i] % w;
                y = queue[i] / w;
                l = Math.min(l, x);
                r = Math.max(r, x + 1);
                t = Math.min(t, y);
                d = Math.max(d, y + 1);
                for (int yy = Math.max(0, y - 1); yy <= Math.min(h - 1, y + 1); yy++)
                    for (int xx = Math.max(0, x - 1); xx <= Math.min(w - 1, x + 1); xx++) {
                        int index = yy * w + xx;
                        if (marks[index] == 0 && (gray[(top + yy) * width + left + xx] & 255) <= 144) {
                            marks[index] = key;
                            queue[size++] = index;
                        }
                    }
            }
            if (size < minimum) continue;
            var body = new Body(l, t, r, d, key);
            if (a == null) a = body;
            else if (b == null) b = body;
            else return null;
        }
        if (a == null || b == null) return null;
        Body m = a.left() < b.left() ? a : b;
        Body f = m == a ? b : a;
        int stem = f.height(), lead = m.height();
        if (stem < h * .85f || lead < stem * .30f || lead > stem * .57f
                || f.left() - m.left() < stem * .24f || f.left() - m.right() > stem * .10f
                || f.right() - m.right() < stem * .25f
                || Math.abs(m.top() + m.bottom() - f.top() - f.bottom()) > stem * .36f
                || !matchesBody(matcher, "m", m, marks, w, gray, width, left, top)
                || !matchesBody(matcher, "f", f, marks, w, gray, width, left, top)) return null;
        return new PlayingTechniqueDetector.Word("mf", (left + m.left()) / (float) width,
                (top + f.top()) / (float) height, (left + f.right()) / (float) width,
                (top + f.bottom()) / (float) height);
    }

    private static boolean matchesBody(PartMatcher matcher, String expected, Body body,
            int[] marks, int w, byte[] gray, int width, int left, int top) {
        var pixels = new byte[body.width() * body.height()];
        for (int y = body.top(); y < body.bottom(); y++)
            for (int x = body.left(); x < body.right(); x++)
                pixels[(y - body.top()) * body.width() + x - body.left()] =
                        marks[y * w + x] == body.seed()
                                ? gray[(top + y) * width + left + x] : (byte) 255;
        return matcher.matches(expected, pixels, body.width(), body.height());
    }

    static boolean mezzoPart(String expected, String text, float score, float margin) {
        return expected.equals(text) && score >= .56f && margin >= .13f;
    }

    static void retainSeparatedMezzoForte(PlayingTechniqueDetector.Word box,
            java.util.List<PlayingTechniqueDetector.Word> words) {
        var recognized = ScoreDynamicsDetector.recognizedWord(box.text(), box, words);
        words.removeIf(word -> CompoundDynamicEvidence.overlaps(word, box));
        words.add(recognized);
    }


    /** A detached f/p component must not erase the independently read compound mark. */
    static boolean clippedCompound(
            String glyph,
            String literal,
            float glyphLeft,
            float glyphRight,
            float wordLeft,
            float wordRight) {
        if (glyph.isEmpty()
                || literal == null
                || !LiteralPattern.COMPOUND.matcher(literal).matches()
                || literal.length() <= glyph.length()) return false;
        float width = glyphRight - glyphLeft;
        return width > 0
                && wordRight - wordLeft > 1.25f * width
                && (literal.endsWith(glyph)
                                && glyphLeft - wordLeft > .25f * width
                                && Math.abs(wordRight - glyphRight) < .5f * width
                        || literal.startsWith(glyph)
                                && wordRight - glyphRight > .25f * width
                                && Math.abs(wordLeft - glyphLeft) < .5f * width);
    }

    /**
     * One process-local immutable bank. Configuration is an owned immutable snapshot;
     * resource and font tokens use identity because equal replacements may render differently.
     */
    static final class TemplateKey {
        final Object assets;
        final Object configuration;
        final Object italic;
        final Object boldItalic;

        TemplateKey(Object assets, Object configuration, Object italic, Object boldItalic) {
            this.assets = java.util.Objects.requireNonNull(assets);
            this.configuration = java.util.Objects.requireNonNull(configuration);
            this.italic = java.util.Objects.requireNonNull(italic);
            this.boldItalic = java.util.Objects.requireNonNull(boldItalic);
        }

        boolean matches(TemplateKey other) {
            return assets == other.assets
                    && configuration.equals(other.configuration)
                    && italic == other.italic
                    && boldItalic == other.boldItalic;
        }
    }

    /** An incomplete or unstable build still supplies its original uncached fallback bank. */
    record TemplateLoad<T>(T bank, boolean reusable) {}

    static final class TemplateBankCache<T> {
        private TemplateKey key;
        private T bank;

        synchronized T resolve(
                TemplateKey requested, java.util.function.Supplier<TemplateLoad<T>> loader) {
            if (bank != null && key.matches(requested)) return bank;
            TemplateLoad<T> loaded = loader.get();
            T result = java.util.Objects.requireNonNull(loaded.bank());
            // Publish last. A partial result or thrown Exception/Error cannot poison reuse.
            if (loaded.reusable()) {
                key = requested;
                bank = result;
            }
            return result;
        }
    }
}
