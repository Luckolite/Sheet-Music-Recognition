// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** Recovers repeat printings of a locally read sforzando piano. */
final class RepeatedSforzandoPiano {
    private static final int SAMPLES = 32;

    private RepeatedSforzandoPiano() {}

    private record Box(int left, int top, int right, int bottom) {
        int width() { return right - left; }
        int height() { return bottom - top; }
        float center() { return (left + right) * .5f; }
    }

    private record Mark(Box bounds, boolean[] pixels) {}

    static List<PlayingTechniqueDetector.Word> recover(List<PlayingTechniqueDetector.Word> words,
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Staff> staffs,
            byte[] gray, byte[] original, int width, int height) {
        if (gray == null || original == null || gray == original || gray.length != original.length
                || gray.length != (long) width * height)
            return words;
        var components = new PrintedInkComponents();
        var result = new ArrayList<>(words);
        for (int i = 0; i < words.size(); i++) {
            var seed = words.get(i);
            if (!"sfp".equals(seed.text())) continue;
            var box = new Box(Math.max(0, Math.round(seed.left() * width)),
                    Math.max(0, Math.round(seed.top() * height)),
                    Math.min(width, Math.round(seed.right() * width)),
                    Math.min(height, Math.round(seed.bottom() * height)));
            var staff = PrintedDirectionStaff.at(staffs, score.measures(), score.notes(), gray,
                    width, height, box.center(), box.top(), box.bottom());
            if (staff == null || staff.count() != 1 || staff.gap() < 9 || staff.gap() > 24
                    || box.top() < staff.bottom() - staff.gap() * .2f
                    || box.width() > staff.gap() * 4.5f || box.height() > staff.gap() * 3.8f) continue;
            float gap = staff.gap(), middle = (staff.top() + staff.bottom()) * .5f / height;
            var normalSeed = mark(components, gray, width, box, gap);
            var rawSeed = mark(components, original, width, box, gap);
            if (normalSeed == null || rawSeed == null) continue;
            var seedBounds = normalSeed.bounds();
            if (box.width() > gap * 3.5f && seedBounds.width() <= gap * 3.5f
                    && sameBounds(seedBounds, rawSeed.bounds(), gap * .16f) && similar(normalSeed, rawSeed, .74f)
                    && paddedGraceEntry(score, staff, box, seedBounds, width, height))
                result.set(i, new PlayingTechniqueDetector.Word(seed.text(), seedBounds.left() / (float) width,
                        seedBounds.top() / (float) height, seedBounds.right() / (float) width,
                        seedBounds.bottom() / (float) height, seed.admission()));
            int accepted = -1;
            for (var note : score.notes()) {
                if (note.measureIndex() == accepted || note.measureIndex() < 0
                        || note.measureIndex() >= score.measures().size()
                        || note.staffCount() != 1 || note.staffIndex() != staff.index()
                        || note.kind() != ScoreNoteEvent.Kind.PITCHED || note.beamCount() == 0
                        || (note.articulations() & NoteOrnament.GRACE) != 0) continue;
                var bar = score.measures().get(note.measureIndex());
                if (middle < bar.top() || middle > bar.bottom()) continue;
                float x = (bar.left() + (bar.right() - bar.left()) * note.positionInMeasure()) * width;
                if (x <= box.right() + gap * 2) continue;
                var local = PrintedDirectionStaff.local(staff, score.measures(), score.notes(), gray,
                        width, height, x);
                if (local == null || Math.abs(local.bottom() - staff.bottom()) > gap * 1.15f
                        || Math.abs(local.gap() - gap) > gap * .12f) continue;
                var window = new Box(Math.max(0, Math.round(x - gap * 2.15f)),
                        Math.max(0, Math.round(local.bottom() + gap * .55f)),
                        Math.min(width, Math.round(x + gap * 2.15f)),
                        Math.min(height, Math.round(local.bottom() + gap * 4.3f)));
                var found = mark(components, gray, width, window, gap);
                if (found == null || Math.abs(found.bounds().center() - x) > gap * .32f
                        || !similar(normalSeed, found, .63f) || covered(result, found.bounds(), width, height))
                    continue;
                var raw = mark(components, original, width, window, gap);
                if (raw == null || Math.abs(raw.bounds().center() - found.bounds().center()) > gap * .14f
                        || Math.abs(raw.bounds().top() - found.bounds().top()) > gap * .14f
                        || !similar(rawSeed, raw, .72f)) continue;
                var bounds = found.bounds();
                result.add(new PlayingTechniqueDetector.Word("sfp",
                        bounds.left() / (float) width, bounds.top() / (float) height,
                        bounds.right() / (float) width, bounds.bottom() / (float) height));
                accepted = note.measureIndex();
            }
        }
        recoverDetachedEntries(result, score, staffs, gray, original, width, height, components);
        return result.equals(words) ? words : List.copyOf(result);
    }

    /** Left padding can cover the last grace while the printed sfp belongs to the principal. */
    private static boolean paddedGraceEntry(ScorePageInterpretation score, PlayingTechniqueDetector.Staff staff,
            Box ocr, Box ink, int width, int height) {
        var notes = score.notes();
        float row = (staff.top() + staff.bottom()) * .5f / height;
        float gap = staff.gap();
        for (int i = 2; i < notes.size(); i++) {
            var principal = notes.get(i);
            var lastGrace = notes.get(i - 1);
            if (principal.measureIndex() < 0 || principal.measureIndex() >= score.measures().size()
                    || !graceEntry(principal, lastGrace, notes.get(i - 2), staff)) continue;
            var bar = score.measures().get(principal.measureIndex());
            if (row < bar.top() || row > bar.bottom()) continue;
            float principalX = (bar.left() + principal.positionInMeasure() * (bar.right() - bar.left())) * width;
            float graceX = (bar.left() + lastGrace.positionInMeasure() * (bar.right() - bar.left())) * width;
            if (Math.abs(principalX - ink.center()) <= gap * .32f && graceX < ink.left()
                    && Math.abs(graceX - ocr.left()) <= gap * .72f) return true;
        }
        return false;
    }

    private record Entry(int measure, Mark prepared, Mark original) {}

    /** An OCR-free fallback for matching detached s-f-p letters under repeated grace-note entries. */
    private static void recoverDetachedEntries(ArrayList<PlayingTechniqueDetector.Word> words,
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Staff> staffs,
            byte[] gray, byte[] original, int width, int height, PrintedInkComponents components) {
        var notes = score.notes();
        for (var staff : staffs) {
            float gap = staff.gap();
            if (staff.count() != 1 || gap < 9 || gap > 24) continue;
            float middle = (staff.top() + staff.bottom()) * .5f / height;
            var entries = new ArrayList<Entry>();
            int remaining = 24;
            for (int i = 2; i < notes.size(); i++) {
                var note = notes.get(i);
                if (!graceEntry(note, notes.get(i - 1), notes.get(i - 2), staff)) continue;
                var bar = score.measures().get(note.measureIndex());
                if (middle < bar.top() || middle > bar.bottom()) continue;
                if (remaining-- == 0) break;
                float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
                var preparedStaff = PrintedDirectionStaff.local(staff, score.measures(), notes, gray, width, height, x);
                if (preparedStaff == null) continue;
                var ready = detachedMark(components, gray, width, height, x, preparedStaff);
                if (ready == null) continue;
                var rawStaff = PrintedDirectionStaff.local(staff, score.measures(), notes, original, width, height, x);
                if (rawStaff == null
                        || Math.abs(preparedStaff.bottom() - rawStaff.bottom()) > gap * .16f
                        || Math.abs(preparedStaff.gap() - rawStaff.gap()) > gap * .08f) continue;
                var raw = detachedMark(components, original, width, height, x, rawStaff);
                if (raw == null || !sameBounds(ready.bounds(), raw.bounds(), gap * .16f)
                        || !similar(ready, raw, .74f)) continue;
                entries.add(new Entry(note.measureIndex(), ready, raw));
            }
            for (var entry : entries) {
                var bounds = entry.prepared().bounds();
                if (covered(words, bounds, width, height)) continue;
                boolean repeated = entries.stream().anyMatch(other ->
                        entry.measure() != other.measure() && Math.abs(entry.measure() - other.measure()) <= 2
                                && similar(entry.prepared(), other.prepared(), .72f)
                                && similar(entry.original(), other.original(), .70f));
                if (repeated) words.add(new PlayingTechniqueDetector.Word("sfp",
                        bounds.left() / (float) width, bounds.top() / (float) height,
                        bounds.right() / (float) width, bounds.bottom() / (float) height));
            }
        }
    }

    private static boolean graceEntry(ScoreNoteEvent note, ScoreNoteEvent lastGrace,
            ScoreNoteEvent priorGrace, PlayingTechniqueDetector.Staff staff) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && note.stemDirection() == -1 && note.beamCount() > 0 && !note.crossStaffBeam()
                && !note.tiedFromPrevious() && (note.articulations() & NoteOrnament.GRACE) == 0
                && note.staffIndex() == staff.index() && note.staffCount() == staff.count()
                && graceBefore(lastGrace, note) && graceBefore(priorGrace, note);
    }

    private static boolean graceBefore(ScoreNoteEvent grace, ScoreNoteEvent note) {
        return (grace.articulations() & NoteOrnament.GRACE) != 0 && grace.beamCount() > 0
                && grace.measureIndex() == note.measureIndex() && grace.staffIndex() == note.staffIndex()
                && grace.staffCount() == note.staffCount()
                && grace.positionInMeasure() < note.positionInMeasure();
    }

    private static boolean sameBounds(Box a, Box b, float tolerance) {
        return Math.abs(a.left() - b.left()) <= tolerance && Math.abs(a.top() - b.top()) <= tolerance
                && Math.abs(a.right() - b.right()) <= tolerance && Math.abs(a.bottom() - b.bottom()) <= tolerance;
    }

    private static Mark detachedMark(PrintedInkComponents components, byte[] ink, int width, int height,
            float x, PlayingTechniqueDetector.Staff staff) {
        float gap = staff.gap();
        var window = new Box(Math.max(0, Math.round(x - gap * 2.2f)),
                Math.max(0, Math.round(staff.bottom() + gap * .52f)),
                Math.min(width, Math.round(x + gap * 2.2f)),
                Math.min(height, Math.round(staff.bottom() + gap * 5.3f)));
        var bodies = new ArrayList<Box>(3);
        boolean complete = components.scan(ink, width, window.left(), window.top(), window.right(), window.bottom(),
                144, (l, t, r, b, count) -> {
                    if (count < gap * gap * .30f) return true;
                    // The cropped beam can touch the upper border above all three letters.
                    if (t <= window.top() + 1 && r - l > gap * 2.5f && b - t < gap * 1.2f) return true;
                    if (l <= window.left() || r >= window.right() || t <= window.top()
                            || b >= window.bottom() || bodies.size() == 3) return false;
                    bodies.add(new Box(l, t, r, b));
                    return true;
                });
        if (!complete || bodies.size() != 3) return null;
        bodies.sort(java.util.Comparator.comparingInt(Box::left));
        var s = bodies.get(0);
        var f = bodies.get(1);
        var p = bodies.get(2);
        if (s.width() < gap * .63f || s.width() > gap * 1.1f
                || s.height() < gap * .88f || s.height() > gap * 1.36f
                || f.width() < gap * 1.65f || f.width() > gap * 2.25f
                || f.height() < gap * 2.10f || f.height() > gap * 3
                || p.width() < gap * 1.45f || p.width() > gap * 1.9f
                || p.height() < f.height() * .62f || p.height() > f.height() * .82f
                || f.left() - s.left() < gap * .30f || f.left() - s.left() > gap * .65f
                || p.left() - f.left() < gap * 1.1f || p.left() - f.left() > gap * 1.55f
                || Math.abs(p.top() - s.top()) > gap * .20f
                || s.top() - f.top() < gap * .45f || s.top() - f.top() > gap * .83f
                || Math.abs(f.bottom() - p.bottom()) > gap * .23f
                || p.bottom() - s.bottom() < gap * .53f
                || p.right() - f.right() < gap * .82f || p.right() - f.right() > gap * 1.18f)
            return null;
        // A closed bowl in the right letter distinguishes piano from the shorter forzando tail.
        int bowlLeft = f.right(), bowlBottom = p.top() + (p.height() * 3 + 3) / 4;
        if (OctaveClefDigit.holes(ink, width, bowlLeft, p.top(),
                p.right() - bowlLeft, bowlBottom - p.top()) != 1) return null;
        var bounds = new Box(s.left(), f.top(), p.right(), Math.max(f.bottom(), p.bottom()));
        if (Math.abs(bounds.center() - x) > gap * .3f) return null;
        return sample(ink, width, bounds);
    }



    private static boolean covered(List<PlayingTechniqueDetector.Word> words, Box b, int width, int height) {
        for (var word : words)
            if (word.left() * width < b.right() && word.right() * width > b.left()
                    && word.top() * height < b.bottom() && word.bottom() * height > b.top()
                    && (Float.isFinite(ScoreDynamicsDetector.level(word.text()))
                            || !ExpressiveDirectionText.parse(word.text()).isEmpty())) return true;
        return false;
    }

    private static Mark mark(PrintedInkComponents components, byte[] gray, int width, Box window, float gap) {
        var bodies = new ArrayList<Box>(2);
        int minimum = Math.round(gap * gap * .38f);
        boolean all = components.scan(gray, width, window.left(), window.top(), window.right(), window.bottom(),
                144, (l, t, r, b, count) -> {
                    if (count < minimum) return true;
                    if (l <= window.left() || r >= window.right()
                            || t <= window.top() || b >= window.bottom() || bodies.size() == 2) return false;
                    bodies.add(new Box(l, t, r, b));
                    return true;
                });
        if (!all || bodies.size() != 2) return null;
        Box a = bodies.get(0), b = bodies.get(1);
        Box sf = a.left() < b.left() ? a : b;
        Box p = sf == a ? b : a;
        if (sf.width() < gap * 1.65f || sf.width() > gap * 2.75f
                || sf.height() < gap * 1.9f || sf.height() > gap * 2.85f
                || p.width() < gap * 1.1f || p.width() > gap * 1.9f
                || p.height() < sf.height() * .62f || p.height() > sf.height() * .83f
                || p.left() < sf.right() - gap * .85f || p.left() > sf.right() - gap * .10f
                || p.right() - sf.right() < gap * .55f || Math.abs(p.bottom() - sf.bottom()) > gap * .20f
                || p.top() - sf.top() < gap * .38f || p.top() - sf.top() > gap * .86f) return null;
        var bounds = new Box(sf.left(), sf.top(), p.right(), Math.max(sf.bottom(), p.bottom()));
        return sample(gray, width, bounds);
    }

    private static Mark sample(byte[] gray, int width, Box bounds) {
        var out = new boolean[SAMPLES * SAMPLES];
        for (int y = 0; y < SAMPLES; y++) {
            int yy = bounds.top() + Math.min(bounds.height() - 1,
                    (int) ((y + .5f) * bounds.height() / SAMPLES));
            for (int x = 0; x < SAMPLES; x++) {
                int xx = bounds.left() + Math.min(bounds.width() - 1,
                        (int) ((x + .5f) * bounds.width() / SAMPLES));
                out[y * SAMPLES + x] = (gray[yy * width + xx] & 255) < 145;
            }
        }
        return new Mark(bounds, out);
    }

    private static boolean similar(Mark a, Mark b, float minimum) {
        float aspect = a.bounds().width() * b.bounds().height()
                / (float) (a.bounds().height() * b.bounds().width());
        if (aspect < .87f || aspect > 1.15f
                || b.bounds().height() < a.bounds().height() * .82f
                || b.bounds().height() > a.bounds().height() * 1.18f) return false;
        for (int dy = -1; dy <= 1; dy++)
            for (int dx = -1; dx <= 1; dx++) {
                int same = 0, present = 0;
                for (int y = 1; y < SAMPLES - 1; y++)
                    for (int x = 1; x < SAMPLES - 1; x++) {
                        boolean first = a.pixels()[y * SAMPLES + x];
                        boolean second = b.pixels()[(y + dy) * SAMPLES + x + dx];
                        if (first || second) present++;
                        if (first && second) same++;
                    }
                if (present > 0 && same >= present * minimum) return true;
            }
        return false;
    }
}
