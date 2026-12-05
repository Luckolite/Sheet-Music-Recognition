// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import javax.imageio.ImageIO;
import java.util.*;
import java.util.function.Supplier;

import io.github.luckolite.interpreter.DynamicGlyphEvidence.Match;

/** Desktop equivalent of the app's asset-backed dynamic glyph comparison. */
final class NativeDynamicGlyphs {
    private static final int W = DynamicGlyphEvidence.MASK_WIDTH;
    private static final int H = DynamicGlyphEvidence.MASK_HEIGHT;

    record Template(String text, float aspect, float[] mask) {}

    private static final boolean TRACE = "1".equals(System.getenv("NATIVE_MUSICAL_OCR_TRACE"));

    @FunctionalInterface
    interface TemplateImages {
        BufferedImage read(String name) throws IOException;
    }

    private final Supplier<List<Template>> levels;
    private final Supplier<List<Template>> compounds;

    NativeDynamicGlyphs(Supplier<List<Template>> levels, Supplier<List<Template>> compounds) {
        this.levels = levels;
        this.compounds = compounds;
    }

    NativeDynamicGlyphs(File assets) throws IOException {
        TemplateImages files = name -> {
            File path = new File(assets, name + ".png");
            BufferedImage image = ImageIO.read(path);
            if (image == null) throw new IOException("Invalid dynamic template: " + path);
            return image;
        };
        var loadedLevels = loadLevels(files);
        var loadedCompounds = loadCompounds(files);
        levels = () -> loadedLevels;
        compounds = () -> loadedCompounds;
    }

    static List<Template> loadLevels(TemplateImages images) throws IOException {
        var templates = new ArrayList<Template>(DynamicGlyphEvidence.LEVELS.size());
        for (String mark : DynamicGlyphEvidence.LEVELS) templates.add(load(images, mark, mark));
        return List.copyOf(templates);
    }

    static List<Template> loadCompounds(TemplateImages images) throws IOException {
        return List.of(load(images, "fp", "fp_0"), load(images, "fp", "fp_16"),
                load(images, "fp", "fp_24"), load(images, "fp", "fp_32"));
    }

    private static Template load(TemplateImages images, String mark, String name) throws IOException {
        BufferedImage image = images.read(name);
        return new Template(mark, image.getWidth() / (float) image.getHeight(), mask(image));
    }

    List<PlayingTechniqueDetector.Word> recognize(
            byte[] gray,
            int width,
            int height,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<PlayingTechniqueDetector.Word> ocrWords) {
        var cleanedWords =
                new ArrayList<>(DynamicOcrBounds.clean(ocrWords, gray, width, height, staffs));
        DynamicOcrBounds.recoverIsolatedGlyphs(ocrWords, cleanedWords, gray, width, height, staffs,
                (word, candidate) -> {
                    var match = match(candidate.gray(), candidate.width(), 0, 0,
                            candidate.width(), candidate.height());
                    return DynamicOcrBounds.acceptsIsolatedGlyph(word, match.accepted(),
                            match.text(), match.score(), match.margin());
                });
        cleanedWords =
                new ArrayList<>(
                        DynamicOcrBounds.refineComponents(
                                cleanedWords,
                                gray,
                                width,
                                height,
                                staffs,
                                candidate -> {
                                    int left = Math.round(candidate.left() * width);
                                    int top = Math.round(candidate.top() * height);
                                    int right = Math.round(candidate.right() * width);
                                    int bottom = Math.round(candidate.bottom() * height);
                                    if (CompoundDynamicEvidence.literal(candidate)) {
                                        float aspect = (right - left) / (float) (bottom - top);
                                        float[] crop = mask(gray, width, left, top, right, bottom);
                                        var fp = match(aspect, compounds.get(), () -> crop);
                                        if (fp.score() < .55f) return false;
                                        var proof = match(aspect, levels.get(), () -> crop);
                                        return fp.score() - proof.score() >= .08f;
                                    }
                                    var proof = match(gray, width, left, top, right, bottom);
                                    return proof.accepted()
                                            && proof.text()
                                                    .equals(
                                                            ScoreDynamicsDetector.glyphLevelText(
                                                                    candidate.text()));
                                }));
        var qualifiedFp = cleanedWords.stream().filter(CompoundDynamicEvidence::qualified).toList();
        var compounds = new CompoundDynamicEvidence(cleanedWords);
        var result = new ArrayList<PlayingTechniqueDetector.Word>(cleanedWords);
        var boxes = DynamicOcrBounds.glyphBoxes(cleanedWords, gray, width, height, staffs);
        if (TRACE) System.err.println("dynamic glyph boxes=" + boxes.size());
        for (var box : boxes) {
            int left = Math.max(0, Math.round(box.left() * width));
            int top = Math.max(0, Math.round(box.top() * height));
            int right = Math.min(width, Math.round(box.right() * width));
            int bottom = Math.min(height, Math.round(box.bottom() * height));
            if (right <= left || bottom <= top) continue;
            if (qualifiedFp.stream().anyMatch(word -> CompoundDynamicEvidence.overlaps(word, box)))
                continue;
            Match match = match(gray, width, left, top, right, bottom);
            if (TRACE && match.score() >= .25f)
                System.err.println("dynamic glyph=" + box + " match=" + match);
            boolean accepted = match.accepted();
            boolean corroborated =
                    !accepted && cleanedWords.stream()
                            .anyMatch(
                                    word ->
                                            word.left() <= box.left()
                                                    && word.right() >= box.right()
                                                    && word.top() <= box.top()
                                                    && word.bottom() >= box.bottom()
                                                    && word.bottom() - word.top()
                                                            < 1.8f * (box.bottom() - box.top())
                                                    && word.right() - word.left()
                                                            < 1.8f * (box.right() - box.left())
                                                    && DynamicGlyphEvidence.corroborated(
                                                            match.text(),
                                                            match.score(),
                                                            match.margin(),
                                                            ScoreDynamicsDetector.glyphLevelText(
                                                                    word.text())));
            if (!accepted && !corroborated) {
                var isolated = DynamicGlyphEvidence.separatedMezzoForte(
                        gray, width, height, left, top, right, bottom, (expected, part, w, h) -> {
                            var piece = match(part, w, 0, 0, w, h);
                            return DynamicGlyphEvidence.mezzoPart(
                                    expected, piece.text(), piece.score(), piece.margin());
                        });
                if (isolated != null) DynamicGlyphEvidence.retainSeparatedMezzoForte(isolated, result);
                continue;
            }
            boolean clipped =
                    cleanedWords.stream()
                            .anyMatch(
                                    word ->
                                            word.top() < box.bottom()
                                                    && word.bottom() > box.top()
                                                    && DynamicGlyphEvidence.clippedCompound(
                                                            match.text(),
                                                            ScoreDynamicsDetector.glyphLevelText(
                                                                    word.text()),
                                                            box.left(),
                                                            box.right(),
                                                            word.left(),
                                                            word.right()));
            if (clipped) continue;
            var recognized = ScoreDynamicsDetector.recognizedWord(match.text(), box, result);
            if (accepted) compounds.accepted(match.text(), box, recognized);
            result.removeIf(
                    word ->
                            word.left() < box.right()
                                    && word.right() > box.left()
                                    && word.top() < box.bottom()
                                    && word.bottom() > box.top());
            result.add(recognized);
        }
        compounds.finish(result);
        return result;
    }

    /** A fresh literal template match, independent of OCR spelling and scalar dynamics. */
    record Literal(PlayingTechniqueDetector.Word word, float score, float margin) {}

    List<Literal> verifiedLiterals(
            byte[] gray,
            int width,
            int height,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<PlayingTechniqueDetector.Word> candidates) {
        if (gray == null || width <= 0 || height <= 0 || gray.length != (long) width * height)
            return List.of();
        var result = new ArrayList<Literal>();
        for (var word : DynamicOcrBounds.clean(candidates, gray, width, height, staffs)) {
            if (word == null || !MARK_LITERAL.matcher(word.text().trim()).matches()) continue;
            int left = Math.max(0, Math.round(word.left() * width)),
                    top = Math.max(0, Math.round(word.top() * height));
            int right = Math.min(width, Math.round(word.right() * width)),
                    bottom = Math.min(height, Math.round(word.bottom() * height));
            if (right <= left || bottom <= top) continue;
            var proof = match(gray, width, left, top, right, bottom);
            if (!proof.accepted() || !proof.text().equals(word.text().trim())) continue;
            result.add(new Literal(word, proof.score(), proof.margin()));
        }
        return List.copyOf(result);
    }

    private static final java.util.regex.Pattern MARK_LITERAL =
            java.util.regex.Pattern.compile("ppp|pp|p|mp|mf|f|ff|fff");

    private Match match(byte[] gray, int width, int left, int top, int right, int bottom) {
        return match(gray, width, left, top, right, bottom, levels.get());
    }

    private Match match(
            byte[] gray, int width, int left, int top, int right, int bottom,
            List<Template> choices) {
        float aspect = (right - left) / (float) (bottom - top);
        return match(aspect, choices, () -> mask(gray, width, left, top, right, bottom));
    }

    private static Match match(float aspect, List<Template> choices, Supplier<float[]> crop) {
        float[] candidate = null;
        String text = "";
        float best = 0, second = 0;
        for (var template : choices) {
            double ratio = Math.abs(Math.log(aspect / template.aspect()));
            if (ratio > DynamicGlyphEvidence.MAX_LOG_ASPECT_DISTANCE) continue;
            if (candidate == null) candidate = crop.get();
            float[] exemplar = template.mask();
            float intersection = 0, total = 0;
            for (int i = 0; i < candidate.length; i++) {
                intersection += Math.min(candidate[i], exemplar[i]);
                total += Math.max(candidate[i], exemplar[i]);
            }
            float score = intersection / Math.max(.001f, total) - (float) ratio * DynamicGlyphEvidence.LOG_ASPECT_PENALTY;
            if (score > best) {
                second = best;
                best = score;
                text = template.text();
            } else second = Math.max(second, score);
        }
        return new Match(text, best, best - second);
    }

    private static float[] mask(BufferedImage image) {
        int w = image.getWidth(), h = image.getHeight();
        int[] row = new int[w];
        byte[] gray = new byte[w * h];
        for (int y = 0, dest = 0; y < h; y++, dest += w) {
            image.getRGB(0, y, w, 1, row, 0, w);
            for (int x = 0; x < w; x++) gray[dest + x] = (byte) (row[x] >>> 16);
        }
        return mask(gray, w, 0, 0, w, h);
    }

    private static float[] mask(byte[] gray, int width, int left, int top, int right, int bottom) {
        float[] result = new float[W * H];
        int[] histogram = new int[256];
        int[] columns = new int[W];
        int[] nextColumns = new int[W];
        float[] fractions = new float[W];
        float sourceWidth = right - left, sourceHeight = bottom - top;
        for (int x = 0; x < W; x++) {
            float sx = left + (x + .5f) * sourceWidth / W - .5f;
            int x0 = Math.max(left, Math.min(right - 1, (int) Math.floor(sx)));
            columns[x] = x0;
            nextColumns[x] = Math.min(right - 1, x0 + 1);
            fractions[x] = Math.max(0, Math.min(1, sx - x0));
        }
        for (int y = 0; y < H; y++) {
            float sy = top + (y + .5f) * sourceHeight / H - .5f;
            int y0 = Math.max(top, Math.min(bottom - 1, (int) Math.floor(sy)));
            int y1 = Math.min(bottom - 1, y0 + 1);
            float fy = Math.max(0, Math.min(1, sy - y0));
            float upperWeight = 1 - fy;
            int upper = y0 * width, lower = y1 * width, dest = y * W;
            for (int x = 0; x < W; x++) {
                int x0 = columns[x], x1 = nextColumns[x];
                float fx = fractions[x];
                float leftWeight = 1 - fx;
                float value =
                        (gray[upper + x0] & 255) * leftWeight * upperWeight
                                + (gray[upper + x1] & 255) * fx * upperWeight
                                + (gray[lower + x0] & 255) * leftWeight * fy
                                + (gray[lower + x1] & 255) * fx * fy;
                result[dest + x] = value;
                histogram[Math.max(0, Math.min(255, Math.round(value)))]++;
            }
        }
        GlyphInkContrast.maskInPlace(result, histogram);
        return result;
    }
}
