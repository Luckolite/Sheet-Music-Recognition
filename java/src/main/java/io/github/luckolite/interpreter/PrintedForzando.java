// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** Proves isolated printed attacks in both the original and prepared rasters. */
final class PrintedForzando {
    private static final int MAX_CROPS = 8;

    private PrintedForzando() {}

    @FunctionalInterface
    interface Reader {
        OcrText read(PaperDynamicWord.Crop crop, int scale) throws Exception;
    }

    private record Box(int left, int top, int right, int bottom) {
        int width() { return right - left; }
        int height() { return bottom - top; }
        float center() { return (left + right) * .5f; }

        Box pad(int amount, int width, int height) {
            return new Box(Math.max(0, left - amount), Math.max(0, top - amount),
                    Math.min(width, right + amount), Math.min(height, bottom + amount));
        }
    }

    private record Pair(Box forte, Box tail) {}

    static List<PlayingTechniqueDetector.Word> recover(List<PlayingTechniqueDetector.Word> words,
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Staff> staffs,
            byte[] prepared, byte[] original, int width, int height, Reader reader) {
        if (prepared == null || original == null || prepared == original
                || prepared.length != (long) width * height || original.length != prepared.length
                || score.notes().isEmpty() || staffs.isEmpty()) return words;
        var components = new PrintedInkComponents();
        var result = new ArrayList<>(words);
        int remaining = MAX_CROPS;
        for (var candidate : ScoreDynamicsDetector.symbolBoxes(prepared, staffs, width, height)) {
            var box = new Box(Math.round(candidate.left() * width), Math.round(candidate.top() * height),
                    Math.round(candidate.right() * width), Math.round(candidate.bottom() * height));
            var seed = candidateStaff(staffs, score, box, width, height);
            if (seed == null) continue;
            boolean sf = SfProfile.agreesInBothPlanes(components, prepared, original, width, height, box, seed.gap());
            boolean fz = !sf && reader != null && box.width() <= seed.gap() * 2.15f
                    && matchingLetters(components, prepared, original, width, height, box, seed.gap());
            if (!sf && !fz) continue;
            var staff = PrintedDirectionStaff.at(List.of(seed), score.measures(), score.notes(), prepared,
                    width, height, box.center(), box.top(), box.bottom());
            if (staff == null || box.top() < staff.bottom() + staff.gap() * .35f) continue;
            float gap = staff.gap();
            if (sf) {
                if (box.top() <= staff.bottom() + gap * 3.65f && !coveredAttack(result, candidate))
                    result.add(new PlayingTechniqueDetector.Word("sf", candidate.left(), candidate.top(),
                            candidate.right(), candidate.bottom()));
                continue;
            }
            if (box.top() > staff.bottom() + gap * 3) continue;
            if (result.stream().anyMatch(w -> "fz".equalsIgnoreCase(w.text().trim())
                    && w.left() < candidate.right() && w.right() > candidate.left()
                    && w.top() < candidate.bottom() && w.bottom() > candidate.top())) continue;
            if (remaining == 0) continue;
            remaining--;
            try {
                // These two scales deliberately admit slightly different amounts of surrounding paper.
                if (!readsWholeMark(reader, box, box.pad(Math.round(gap), width, height), 2)
                        || !readsWholeMark(reader, box, box.pad(Math.round(gap * .82f), width, height), 3)) continue;
            } catch (Exception notRead) {
                continue;
            }
            result.add(new PlayingTechniqueDetector.Word("fz", candidate.left(), candidate.top(),
                    candidate.right(), candidate.bottom()));
        }
        return result.size() == words.size() ? words : List.copyOf(result);
    }

    private static boolean coveredAttack(List<PlayingTechniqueDetector.Word> words,
            PlayingTechniqueDetector.Word candidate) {
        for (var word : words) {
            if (word.left() >= candidate.right() || word.right() <= candidate.left()
                    || word.top() >= candidate.bottom() || word.bottom() <= candidate.top()) continue;
            for (var direction : ExpressiveDirectionText.parse(word.text()))
                if (switch (direction.kind()) {
                    case SFORZANDO, SFORZANDO_PIANO, SFORZATO -> true;
                    default -> false;
                }) return true;
        }
        return false;
    }

    private static PlayingTechniqueDetector.Staff candidateStaff(List<PlayingTechniqueDetector.Staff> staffs,
            ScorePageInterpretation score, Box box, int width, int height) {
        for (var staff : staffs) {
            float gap = staff.gap();
            float underStaff = box.top() - staff.bottom();
            if (staff.count() == 1 && gap >= 10 && gap <= 27
                    && underStaff >= 0 && underStaff <= gap * 4
                    && box.width() >= gap * 1.25f && box.width() <= Math.ceil(gap * 2.25f)
                    && box.height() >= gap * 1.8f && box.height() <= gap * 3
                    && attackUnderMark(score, staff, box, width, height)) return staff;
        }
        return null;
    }

    private static boolean attackUnderMark(ScorePageInterpretation score, PlayingTechniqueDetector.Staff staff,
            Box box, int width, int height) {
        for (var note : score.notes()) {
            if (note.measureIndex() < 0 || note.measureIndex() >= score.measures().size()
                    || note.staffCount() != staff.count() || note.staffIndex() != staff.index()
                    || note.kind() != ScoreNoteEvent.Kind.PITCHED || (note.articulations() & NoteOrnament.GRACE) != 0)
                continue;
            var measure = score.measures().get(note.measureIndex());
            if (staff.top() > measure.bottom() * height || staff.bottom() < measure.top() * height) continue;
            float x = (measure.left() + (measure.right() - measure.left()) * note.positionInMeasure()) * width;
            if (Math.abs(x - box.center()) <= staff.gap() * .7f) return true;
        }
        return false;
    }

    private static boolean matchingLetters(PrintedInkComponents scanner, byte[] prepared, byte[] original,
            int width, int height, Box box, float gap) {
        var window = box.pad(2, width, height);
        var a = letters(scanner, prepared, width, window, gap);
        var b = letters(scanner, original, width, window, gap);
        return a != null && b != null && agrees(a.forte(), b.forte(), gap) && agrees(a.tail(), b.tail(), gap);
    }

    private static Pair letters(PrintedInkComponents scanner, byte[] gray, int width, Box window, float gap) {
        var bodies = new ArrayList<Box>(2);
        boolean all = scanner.scan(gray, width, window.left(), window.top(), window.right(), window.bottom(),
                144, (l, t, r, b, count) -> {
                    if (count < gap * gap * .24f) return true;
                    if (l <= window.left() || t <= window.top() || r >= window.right() || b >= window.bottom()
                            || bodies.size() == 2) return false;
                    bodies.add(new Box(l, t, r, b));
                    return true;
                });
        if (!all || bodies.size() != 2) return null;
        var f = bodies.get(0).left() < bodies.get(1).left() ? bodies.get(0) : bodies.get(1);
        var z = f == bodies.get(0) ? bodies.get(1) : bodies.get(0);
        if (f.height() < gap * 1.8f || f.height() > gap * 3 || f.width() < gap * .95f || f.width() > gap * 1.55f
                || z.height() < f.height() * .32f || z.height() > f.height() * .56f
                || z.width() < gap * .55f || z.width() > gap * .92f
                || z.left() - f.left() < gap * .7f || z.left() - f.left() > gap * 1.2f
                || z.right() - f.right() < gap * .25f || z.right() - f.right() > gap * .65f
                || z.top() - f.top() < f.height() * .20f || z.top() - f.top() > f.height() * .38f
                || f.bottom() - z.bottom() < f.height() * .19f || f.bottom() - z.bottom() > f.height() * .43f)
            return null;
        return new Pair(f, z);
    }

    private static boolean agrees(Box first, Box second, float gap) {
        float tolerance = gap * .16f;
        return Math.abs(first.left() - second.left()) <= tolerance
                && Math.abs(first.top() - second.top()) <= tolerance
                && Math.abs(first.right() - second.right()) <= tolerance
                && Math.abs(first.bottom() - second.bottom()) <= tolerance;
    }

    private static boolean readsWholeMark(Reader reader, Box mark, Box crop, int scale)
            throws Exception {
        var reading = reader.read(new PaperDynamicWord.Crop(crop.left(), crop.top(), crop.right(), crop.bottom()), scale);
        if (reading == null || !"fz".equalsIgnoreCase(reading.text().trim()) || reading.blocks().size() != 1) return false;
        var block = reading.blocks().get(0);
        if (block.lines().size() != 1 || block.lines().get(0).elements().size() != 1) return false;
        var word = block.lines().get(0).elements().get(0);
        var ink = word.box();
        if (!"fz".equalsIgnoreCase(word.text().trim()) || ink == null || ink.left < 0 || ink.top < 0
                || ink.right > crop.width() * scale || ink.bottom > crop.height() * scale) return false;
        float left = crop.left() + ink.left / (float) scale, right = crop.left() + ink.right / (float) scale;
        float top = crop.top() + ink.top / (float) scale, bottom = crop.top() + ink.bottom / (float) scale;
        return right - left <= mark.width() * 1.7f && bottom - top <= mark.height() * 1.45f
                && Math.min(mark.right(), right) - Math.max(mark.left(), left) >= mark.width() * .8f
                && Math.min(mark.bottom(), bottom) - Math.max(mark.top(), top) >= mark.height() * .8f;
    }

    /** Bundled Bravura (SIL OFL) sf, rf, sfp, sfz and f, normalized to 24 by 32 ink bounds. */
    private static final class SfProfile {
        private static final int WIDTH = 24, HEIGHT = 32;
        private static final int DARK = 144;

        private static final int[] SF = {
            0x3c0000, 0xce0000, 0xe70000, 0xf78000, 0xf38000, 0xf3c000, 0x23c000, 0x03c000,
            0x01e000, 0x0ffcf0, 0x1fff98, 0x01e18c, 0x01e1cc, 0x01f1dc, 0x01f09c, 0x00f03c,
            0x00f078, 0x00f8f0, 0x0078e2, 0x0078e7, 0x0078c7, 0x0078e7, 0x003c63, 0x003c3e,
            0x001c00, 0x001c60, 0x001e70, 0x000ef0, 0x000ef0, 0x000670, 0x000330, 0x0001e0,
        };
        private static final int[] RF = {
            0x780000, 0xce0000, 0xe70000, 0xe70000, 0xe78000, 0xe38000, 0x438000, 0x03c000,
            0x03c000, 0x03c310, 0x1fffbc, 0x03e6f4, 0x01e772, 0x01e772, 0x01e239, 0x01e039,
            0x00e038, 0x00f01c, 0x00f01c, 0x00f01c, 0x00701c, 0x00780e, 0x00780e, 0x00780e,
            0x003800, 0x003880, 0x001dc0, 0x001de0, 0x001de0, 0x000ee0, 0x000640, 0x000380,
        };
        private static final int[] SFP = {
            0x00e000, 0x00b000, 0x01d800, 0x01d800, 0x01dc00, 0x00dc00, 0x008c00, 0x000e00,
            0x000e00, 0x733f98, 0x7bbfec, 0xef8e24, 0xe74e36, 0xe74f26, 0xe7072e, 0xe7271c,
            0xe3871c, 0xe38718, 0x73873a, 0x738733, 0x7383b3, 0x3bc393, 0x3bc399, 0x1fc38e,
            0x01c180, 0x00e198, 0x00e1d8, 0x00e0d8, 0x00e0d8, 0x00e0d8, 0x01f868, 0x000038,
        };
        private static final int[] SFZ = {
            0x038000, 0x04c000, 0x06e000, 0x0e6000, 0x067000, 0x067000, 0x047800, 0x003800,
            0x003800, 0x81ff38, 0xffff6c, 0x7e3c6c, 0x7e3c64, 0x223c6e, 0x321c4c, 0x181c1c,
            0x081e3c, 0x241e38, 0x641e72, 0x620e73, 0x6f0e67, 0x4f0e33, 0x3f8f33, 0x3c871e,
            0x000700, 0x000710, 0x000338, 0x0003b8, 0x0001b8, 0x0001b8, 0x0000d8, 0x000070,
        };
        private static final int[] F = {
            0x3e0000, 0x678000, 0xf3c000, 0xf3c000, 0xf1e000, 0x71e000, 0x21f000, 0x00f800,
            0x00f800, 0x00f800, 0x0fff80, 0x00fc00, 0x007c00, 0x007c00, 0x007c00, 0x007c00,
            0x003e00, 0x003e00, 0x003e00, 0x001e00, 0x001f00, 0x001f00, 0x000f00, 0x000f00,
            0x000780, 0x000784, 0x00038e, 0x00039f, 0x0001cf, 0x0001ef, 0x0000e6, 0x00003c,
        };

        private static final int[][] RIVALS = {RF, SFP, SFZ, F};

        private static boolean agreesInBothPlanes(PrintedInkComponents scanner, byte[] prepared,
                byte[] original, int width, int height, Box bounds, float gap) {
            if (bounds.width() < gap * 1.55f || bounds.height() < gap * 1.85f
                    || bounds.width() < bounds.height() * .77f || bounds.width() > bounds.height() * 1.15f)
                return false;
            var padded = bounds.pad(2, width, height);
            var a = inkBounds(prepared, width, padded);
            var b = inkBounds(original, width, padded);
            return a != null && b != null && agrees(a, b, gap)
                    && matches(prepared, width, a) && matches(original, width, b)
                    && !hasTrailingLetter(scanner, prepared, width, height, a, gap)
                    && !hasTrailingLetter(scanner, original, width, height, b, gap);
        }

        private static Box inkBounds(byte[] gray, int width, Box window) {
            int left = window.right(), top = window.bottom(), right = window.left(), bottom = window.top();
            for (int y = window.top(); y < window.bottom(); y++)
                for (int x = window.left(); x < window.right(); x++)
                    if ((gray[y * width + x] & 255) <= DARK) {
                        left = Math.min(left, x);
                        top = Math.min(top, y);
                        right = Math.max(right, x + 1);
                        bottom = Math.max(bottom, y + 1);
                    }
            return left <= window.left() || top <= window.top() || right >= window.right()
                    || bottom >= window.bottom() || left >= right || top >= bottom
                    ? null : new Box(left, top, right, bottom);
        }

        private static boolean matches(byte[] gray, int width, Box box) {
            int[] rows = new int[HEIGHT];
            for (int y = 0; y < HEIGHT; y++) {
                int row = (box.top() + (2 * y + 1) * box.height() / (2 * HEIGHT)) * width + box.left();
                for (int x = 0; x < WIDTH; x++)
                    if ((gray[row + (2 * x + 1) * box.width() / (2 * WIDTH)] & 255) <= DARK)
                        rows[y] |= 1 << x;
            }
            float sf = similarity(rows, SF);
            if (sf < .60f) return false;
            for (var rival : RIVALS)
                if (sf - similarity(rows, rival) < .10f) return false;
            return true;
        }

        private static float similarity(int[] rows, int[] template) {
            int overlap = 0, union = 0;
            for (int y = 0; y < HEIGHT; y++) {
                overlap += Integer.bitCount(rows[y] & template[y]);
                union += Integer.bitCount(rows[y] | template[y]);
            }
            return overlap / (float) union;
        }

        /** A third symbol letter may be disconnected by paper or raster thresholding. */
        private static boolean hasTrailingLetter(PrintedInkComponents scanner, byte[] gray, int width,
                int height, Box box, float gap) {
            int left = box.right() + 1;
            int top = box.top() + Math.round(box.height() * .25f);
            int right = Math.min(width, left + Math.round(gap * 1.18f));
            int bottom = Math.min(height, box.bottom() + Math.round(gap * .12f));
            return !scanner.scan(gray, width, left, top, right, bottom, DARK,
                    (l, t, r, b, count) -> b - t < gap * .37f || count < gap * gap * .13f);
        }
    }
}
