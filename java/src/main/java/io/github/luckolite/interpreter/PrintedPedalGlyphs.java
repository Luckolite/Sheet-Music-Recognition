// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** Bounded optical candidates; callers must independently prove staff and musical anchors. */
final class PrintedPedalGlyphs {
    record Mark(int kind, int left, int top, int right, int bottom, float score) {}

    private record Part(int l, int t, int r, int b, int ink) {}

    private final PortableOrnamentGlyphs templates = new PortableOrnamentGlyphs();

    PrintedPedalGlyphs(byte[] down, int dw, int dh, byte[] up, int uw, int uh) {
        templates.add(down, dw, dh, 1, false);
        templates.add(up, uw, uh, 2, false);
    }

    static PrintedPedalGlyphs load(java.io.InputStream stream) throws java.io.IOException {
        var input = new java.io.DataInputStream(Objects.requireNonNull(stream));
        if (input.readInt() != 0x50444731 || input.readInt() != 2)
            throw new java.io.IOException("Invalid pedal template header");
        byte[][] pixels = new byte[2][];
        int[] widths = new int[2], heights = new int[2];
        for (int i = 0; i < 2; i++) {
            int kind = input.readInt(), width = input.readInt(), height = input.readInt();
            if (kind != i + 1 || width < 8 || width > 512 || height < 8 || height > 256)
                throw new java.io.IOException("Invalid pedal template dimensions or kind");
            widths[i] = width;
            heights[i] = height;
            pixels[i] = new byte[width * height];
            input.readFully(pixels[i]);
        }
        if (input.read() != -1) throw new java.io.IOException("Trailing pedal template bytes");
        return new PrintedPedalGlyphs(
                pixels[0], widths[0], heights[0], pixels[1], widths[1], heights[1]);
    }

    record OwnedMark(Mark mark, PlayingTechniqueDetector.Staff staff) {}

    record HeadReconciliation(List<ScoreNoteEvent> notes, List<OwnedMark> marks) {}

    static List<OwnedMark> retainStaffContact(List<OwnedMark> regular, List<OwnedMark> contact) {
        if (contact.isEmpty()) return regular;
        var result = new ArrayList<>(regular);
        for (var owned : contact) {
            var mark = owned.mark();
            if (result.stream().noneMatch(prior -> prior.staff().index() == owned.staff().index()
                    && prior.staff().count() == owned.staff().count()
                    && prior.mark().kind() == mark.kind()
                    && prior.mark().left() < mark.right() && prior.mark().right() > mark.left()
                    && prior.mark().top() < mark.bottom() && prior.mark().bottom() > mark.top()))
                result.add(owned);
        }
        return List.copyOf(result);
    }

    HeadReconciliation reconcileStaffContact(
            List<ScoreNoteEvent> notes, List<MeasureRegion> measures,
            List<PlayingTechniqueDetector.Staff> staffs, byte[] gray, byte[] original,
            int width, int height) {
        if (original == null || gray == null || gray.length != (long) width * height
                || original.length != gray.length) return new HeadReconciliation(notes, List.of());
        List<ScoreNoteEvent> kept = null;
        List<OwnedMark> marks = new ArrayList<>();
        for (int i = 0; i < notes.size(); i++) {
            var note = notes.get(i);
            OwnedMark owner = null;
            if (note.kind() == ScoreNoteEvent.Kind.PITCHED && note.staffCount() > 1
                    && note.staffIndex() == note.staffCount() - 1 && note.stemDirection() == 0
                    && note.beamCount() == 0 && note.unbeamedDurationBeats() == ScoreNoteEvent.DURATION_WHOLE
                    && note.augmentationDots() == 0 && note.measureIndex() < measures.size()) {
                var measure = measures.get(note.measureIndex());
                float x = width * (measure.left() + (measure.right() - measure.left()) * note.positionInMeasure());
                float y = note.pageY() * height;
                for (var staff : staffs) {
                    float center = (staff.top() + staff.bottom()) * .5f / height;
                    if (staff.index() != note.staffIndex() || staff.count() != note.staffCount()
                            || center < measure.top() || center > measure.bottom()
                            || y < staff.bottom() + .25f * staff.gap()) continue;
                    boolean touching = y <= staff.bottom() + 1.15f * staff.gap();
                    Mark source;
                    Mark decoder;
                    if (touching) {
                        source = staffContactMark(original, width, height, x, y, staff);
                        decoder = original == gray ? source : source == null ? null
                                : staffContactMark(gray, width, height, x, y, staff);
                    } else {
                        if (original == gray || y > staff.bottom() + 7.2f * staff.gap()) continue;
                        source = pedalReleaseHead(original, width, height, x, y, staff, staffs);
                        if (source != null) {
                            decoder = pedalReleaseHead(gray, width, height, x, y, staff, staffs);
                        } else {
                            if (y < staff.bottom() + 2.8f * staff.gap()) continue;
                            source = repeatedPedalStart(original, width, height, x, y, staff, staffs, measures);
                            decoder = source == null ? null
                                    : repeatedPedalStart(gray, width, height, x, y, staff, staffs, measures);
                        }
                    }
                    if (source != null && decoder != null && source.kind() == decoder.kind()
                            && Math.abs(source.left() - decoder.left()) <= 2
                            && Math.abs(source.right() - decoder.right()) <= 2
                            && Math.abs(source.top() - decoder.top()) <= 2
                            && (source.kind() != 2 || Math.abs(source.bottom() - decoder.bottom()) <= 2)) {
                        if (owner != null) {
                            owner = null;
                            break;
                        }
                        owner = new OwnedMark(source, staff);
                    }
                }
            }
            if (owner != null) {
                if (kept == null) kept = new ArrayList<>(notes.subList(0, i));
                if (!marks.contains(owner)) marks.add(owner);
            } else if (kept != null) {
                kept.add(note);
            }
        }
        return new HeadReconciliation(kept == null ? notes : List.copyOf(kept), List.copyOf(marks));
    }

    /** A whole-head candidate can sit in the lower petals of a detached pedal release. */
    private Mark pedalReleaseHead(byte[] ink, int width, int height, float x, float y,
            PlayingTechniqueDetector.Staff staff, List<PlayingTechniqueDetector.Staff> staffs) {
        float gap = staff.gap();
        if (gap < 8 || gap > 30 || y < staff.bottom() + 1.2f * gap) return null;
        int left = Math.max(0, Math.round(x - 1.55f * gap));
        int right = Math.min(width, Math.round(x + 1.55f * gap));
        int top = Math.max(Math.round(staff.bottom() + .45f * gap), Math.round(y - 1.8f * gap));
        int bottom = Math.min(height, Math.round(y + 1.4f * gap));
        for (var other : staffs)
            if (other.top() > staff.bottom())
                bottom = Math.min(bottom, Math.round(other.top() - .6f * gap));
        if (left >= right || top >= bottom) return null;

        int scanBottom = bottom;
        var owner = new Mark[1];
        boolean complete = new PrintedInkComponents().scan(
                ink, width, left, top, right, scanBottom, 175, (l, t, r, b, count) -> {
                    if (l <= left || r >= right || t <= top || b >= scanBottom
                            || x < l + .24f * (r - l) || x > l + .76f * (r - l)
                            || y < t + .14f * (b - t) || y > t + .88f * (b - t)) return true;
                    var mark = pedalReleaseRosette(ink, width, gap, l, t, r, b);
                    if (mark == null) return true;
                    if (owner[0] != null) return false;
                    owner[0] = mark;
                    return true;
                });
        return complete ? owner[0] : null;
    }

    private Mark pedalReleaseRosette(byte[] ink, int width, float gap, int l, int t, int r, int b) {
        int h = b - t, w = r - l;
        if (h < gap * 1.55f || h > gap * 2.55f || w < h * .78f || w > h * 1.18f
                || !isPedalRosette(ink, width, l, t, r, b)) return null;
        var match = templates.templateMatch(ink, width, new PortableNoteOrnaments.Bounds(l, t, r, b));
        return match.kind() == 2 && match.score() >= .44f && match.margin() >= .27f
                ? new Mark(2, l, t, r, b, match.score()) : null;
    }

    /** An ornate repeated script below the bass staff can have its first curl labelled a whole note. */
    private Mark repeatedPedalStart(byte[] ink, int width, int height, float x, float y,
            PlayingTechniqueDetector.Staff staff, List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures) {
        float gap = staff.gap();
        if (gap < 12 || gap > 28) return null;
        int top = Math.max(0, Math.round(y - 1.45f * gap));
        int bottom = Math.min(height, Math.round(y + 2.4f * gap));
        for (var other : staffs) {
            if (other.top() > staff.bottom())
                bottom = Math.min(bottom, Math.round(other.top() - .6f * gap));
        }
        if (bottom <= top || y >= bottom) return null;
        var components = new PrintedInkComponents();
        var targetParts = pedalScriptParts(ink, width, Math.max(0, Math.round(x - 1.65f * gap)), top,
                Math.min(width, Math.round(x + 3.7f * gap)), bottom, gap, components);
        Part target = null;
        for (var part : targetParts) {
            int w = part.r - part.l, h = part.b - part.t;
            if (x < part.l + .18f * w || x > part.l + .36f * w
                    || y < part.t + .12f * h || y > part.t + .45f * h) continue;
            if (target != null) return null;
            target = part;
        }
        if (target == null) return null;
        var match = templates.templateMatch(ink, width,
                new PortableNoteOrnaments.Bounds(target.l, target.t, target.r, target.b));
        if (match.kind() != 1 || match.score() < .40f || match.margin() < .13f) return null;
        float center = (staff.top() + staff.bottom()) * .5f / height;
        int left = width, right = 0;
        for (var measure : measures) {
            if (center < measure.top() || center > measure.bottom()) continue;
            left = Math.min(left, Math.round(measure.left() * width - gap));
            right = Math.max(right, Math.round(measure.right() * width + gap));
        }
        if (right <= left) return null;
        for (var prior : pedalScriptParts(ink, width, Math.max(0, left), top,
                Math.min(width, right), bottom, gap, components)) {
            if (Math.abs(prior.l - target.l) < 5 * gap
                    || Math.abs(prior.t - target.t) > 1.2f * gap
                    || !hasOrnatePedalCurls(ink, width, prior, components)
                    || !repeatedPedalInk(ink, width, prior, target)) continue;
            return new Mark(1, target.l, target.t, target.r, target.b, match.score());
        }
        return null;
    }

    private static List<Part> pedalScriptParts(byte[] ink, int width, int left, int top,
            int right, int bottom, float gap, PrintedInkComponents components) {
        var parts = new ArrayList<Part>();
        boolean complete = components.scan(ink, width, left, top, right, bottom, 175, (l, t, r, b, pixels) -> {
            int w = r - l, h = b - t;
            if (l > left && r < right && t > top && b < bottom
                    && h >= 1.6f * gap && h <= 2.65f * gap && w >= 1.27f * h && w <= 1.7f * h
                    && pixels >= .35f * w * h && pixels <= .62f * w * h)
                parts.add(new Part(l, t, r, b, pixels));
            return parts.size() <= 24;
        });
        return complete ? parts : List.of();
    }

    private static boolean repeatedPedalInk(byte[] ink, int width, Part prior, Part target) {
        int total = 0, common = 0;
        for (int y = 0; y < 18; y++) {
            int rowA = (prior.t + (2 * y + 1) * (prior.b - prior.t) / 36) * width + prior.l;
            int rowB = (target.t + (2 * y + 1) * (target.b - target.t) / 36) * width + target.l;
            for (int x = 0; x < 24; x++) {
                boolean a = (ink[rowA + (2 * x + 1) * (prior.r - prior.l) / 48] & 255) < 175;
                boolean b = (ink[rowB + (2 * x + 1) * (target.r - target.l) / 48] & 255) < 175;
                if (a) total++;
                if (b) total++;
                if (a && b) common++;
            }
        }
        return 2 * common >= .88f * total;
    }

    private Mark staffContactMark(byte[] raster, int width, int height,
            float x, float y, PlayingTechniqueDetector.Staff staff) {
        float gap = staff.gap();
        if (gap < 8 || gap > 30) return null;
        var rules = PrintedDirectionStaff.printedRules(raster, width, height, x, staff.bottom(), gap);
        if (rules == null)
            rules = PrintedDirectionStaff.printedRules(raster, width, height, x - 2 * gap, staff.bottom(), gap);
        if (rules == null) return null;
        float floor = rules[0];
        gap = rules[1];
        if (y < floor + .28f * gap || y > floor + 1.05f * gap) return null;
        int left = Math.max(0, Math.round(x - 1.5f * gap));
        int right = Math.min(width, Math.round(x + 3.4f * gap));
        int bottom = Math.min(height, Math.round(floor + 2.75f * gap));
        var components = new PrintedInkComponents();
        for (int top = Math.round(floor + .15f * gap); top <= Math.round(floor + .27f * gap); top++) {
            for (var mark : detect(raster, width, height, left, top, right, bottom, gap, components, .56f)) {
                float position = (x - mark.left()) / (mark.right() - mark.left());
                if (mark.kind() == 1 && position >= .17f && position <= .50f
                        && y >= mark.top() && y <= mark.top() + .80f * gap
                        && mark.top() <= floor + .34f * gap
                        && hasPedalPeriod(raster, width, mark, gap, components)) return mark;
            }
        }
        return null;
    }

    private static boolean hasPedalPeriod(
            byte[] gray, int width, Mark mark, float gap, PrintedInkComponents components) {
        boolean[] found = {false};
        return components.scan(gray, width, mark.left(), mark.top(), mark.right(), mark.bottom(), 175,
                (l, t, r, b, ink) -> {
                    if (r >= mark.right() - gap * .2f && t >= mark.bottom() - gap * .55f
                            && r - l <= gap * .44f && b - t <= gap * .44f
                            && ink >= gap * gap * .02f) found[0] = true;
                    return true;
                }) && found[0];
    }

    List<OwnedMark> detect(
            List<MeasureRegion> measures,
            List<PlayingTechniqueDetector.Staff> staffs,
            byte[] gray,
            int width,
            int height) {
        if (gray == null
                || width < 1
                || height < 1
                || gray.length != (long) width * height
                || staffs.size() > 512) return List.of();
        var result = new ArrayList<OwnedMark>();
        var components = new PrintedInkComponents();
        for (var staff : staffs) {
            float gap = staff.gap();
            if (!Float.isFinite(gap)
                    || gap < 6
                    || gap > Math.min(width, height) / 8f
                    || !Float.isFinite(staff.top() + staff.bottom())
                    || staff.top() >= staff.bottom()
                    || staff.index() < 0
                    || staff.count() <= staff.index()) continue;
            if (StaffPitchTrack.forPrintedSlurs(
                            gray, width, height, staff.top(), staff.bottom(), gap)
                    == null) continue;
            float center = (staff.top() + staff.bottom()) * .5f / height, left = 1, right = 0;
            for (var measure : measures)
                if (center >= measure.top() && center <= measure.bottom()) {
                    left = Math.min(left, measure.left());
                    right = Math.max(right, measure.right());
                }
            if (right <= left) continue;
            int top = Math.max(0, (int) (staff.bottom() + gap * .6f)),
                    bottom = Math.min(height, (int) Math.ceil(staff.bottom() + gap * 8));
            for (var other : staffs)
                if (other.top() > staff.bottom())
                    bottom = Math.min(bottom, (int) (other.top() - gap * .6f));
            int x0 = Math.max(0, (int) (left * width - gap * 2)),
                    x1 = Math.min(width, (int) Math.ceil(right * width + gap * 2));
            for (var mark : detect(gray, width, height, x0, top, x1, bottom, gap, components))
                result.add(new OwnedMark(mark, staff));
        }
        return List.copyOf(result);
    }

    List<Mark> detect(
            byte[] gray,
            int width,
            int height,
            int left,
            int top,
            int right,
            int bottom,
            float gap) {
        return detect(gray, width, height, left, top, right, bottom, gap, new PrintedInkComponents());
    }

    private List<Mark> detect(byte[] gray, int width, int height, int left, int top, int right,
            int bottom, float gap, PrintedInkComponents components) {
        return detect(gray, width, height, left, top, right, bottom, gap, components, .60f);
    }

    private List<Mark> detect(byte[] gray, int width, int height, int left, int top, int right,
            int bottom, float gap, PrintedInkComponents components, float minimumScore) {
        if (gray == null
                || gray.length != (long) width * height
                || width < 1
                || height < 1
                || !Float.isFinite(gap)
                || gap < 6
                || left < 0
                || top < 0
                || right > width
                || bottom > height
                || left >= right
                || top >= bottom) return List.of();
        int w = right - left, h = bottom - top;
        if ((long) w * h > 2000000) return List.of();
        var parts = new ArrayList<Part>();
        boolean complete = components.scan(gray, width, left, top, right, bottom, 175,
                (l, t, r, b, count) -> {
                    if (count >= 2 && r - l - 1 < gap * 5 && b - t - 1 < gap * 3)
                        parts.add(new Part(l, t, r, b, count));
                    return parts.size() <= 4096;
                });
        if (!complete) return List.of();
        var marks = new ArrayList<Mark>();
        if (parts.isEmpty()) return List.of();
        float reachX = gap * .65f, reachY = gap * .45f;
        int maxWidth = 0;
        for (var part : parts) maxWidth = Math.max(maxWidth, part.r - part.l);
        // Neighboring left edges can differ by at most one component width plus the gap.
        // The second bound limits the index to one bucket per part on sparse pages.
        int bucketWidth = Math.max((int) Math.ceil(maxWidth + (double) reachX),
                (w + parts.size() - 1) / parts.size());
        int[] first = new int[(w - 1) / bucketWidth + 1], next = new int[parts.size()];
        Arrays.fill(first, -1);
        for (int i = 0; i < parts.size(); i++) {
            int bucket = (parts.get(i).l - left) / bucketWidth;
            next[i] = first[bucket];
            first[bucket] = i;
        }
        int[] group = new int[parts.size()];
        boolean[] grouped = new boolean[parts.size()];
        for (int i = 0; i < parts.size(); i++) {
            if (grouped[i]) continue;
            int size = 1;
            group[0] = i;
            grouped[i] = true;
            int l = width, r = 0, t = height, b = 0;
            for (int p = 0; p < size; p++) {
                var a = parts.get(group[p]);
                l = Math.min(l, a.l);
                r = Math.max(r, a.r);
                t = Math.min(t, a.t);
                b = Math.max(b, a.b);
                int home = (a.l - left) / bucketWidth;
                for (int bin = Math.max(0, home - 1); bin <= Math.min(first.length - 1, home + 1); bin++) {
                    for (int j = first[bin]; j >= 0; j = next[j]) {
                        if (grouped[j]) continue;
                        var other = parts.get(j);
                        if (a.l - other.r > reachX || other.l - a.r > reachX
                                || a.t - other.b > reachY || other.t - a.b > reachY) continue;
                        grouped[j] = true;
                        group[size++] = j;
                    }
                }
            }
            if (b - t < gap * .8f || b - t > gap * 3 || r - l < gap * .7f || r - l > gap * 5)
                continue;
            var match =
                    templates.templateMatch(
                            gray, width, new PortableNoteOrnaments.Bounds(l, t, r, b));
            // Compensate only the antialiased component rim, never relocate the symbol.
            if (match.score() >= .45f) {
                int inset = Math.min(3, Math.max(1, Math.round(gap * .18f)));
                for (int dl = 0; dl <= inset; dl++)
                    for (int dt = 0; dt <= inset; dt++)
                        for (int dr = 0; dr <= inset; dr++)
                            for (int db = 0; db <= inset; db++) {
                                if (r - l - dl - dr < gap * .7f || b - t - dt - db < gap * .8f)
                                    continue;
                                var aligned =
                                        templates.templateMatch(
                                                gray,
                                                width,
                                                new PortableNoteOrnaments.Bounds(
                                                        l + dl, t + dt, r - dr, b - db));
                                if (aligned.kind() == match.kind()
                                        && aligned.score() > match.score()) match = aligned;
                            }
            }
            if (match.kind() > 0 && match.score() >= .45f && match.score() < .60f) {
                var recovered = contrastMatch(gray, width, l, t, r, b);
                if (recovered.kind() == match.kind()
                        && recovered.score() >= .65f
                        && recovered.margin() >= .10f) match = recovered;
            }
            if (match.kind() > 0 && match.score() >= minimumScore)
                marks.add(new Mark(match.kind(), l, t, r, b, match.score()));
        }
        if (minimumScore >= .60f) recoverSeparatedPedalGlyphs(gray, width, gap, parts, marks, components);
        return List.copyOf(marks);
    }

    /** Ornate pedal starts have two upper curls and a separately printed terminal period. */
    private void recoverSeparatedPedalGlyphs(byte[] gray, int width, float gap,
            List<Part> parts, List<Mark> marks, PrintedInkComponents components) {
        int remaining = 64;
        for (var body : parts) {
            int h = body.b - body.t, w = body.r - body.l;
            var release = pedalReleaseRosette(gray, width, gap, body.l, body.t, body.r, body.b);
            if (release != null) {
                retainSeparatedGlyph(marks, release);
                continue;
            }
            if (h < gap * 1.65f || h > gap * 2.45f || w < h * 1.42f || w > h * 1.88f
                    || body.ink < w * h * .31f || body.ink > w * h * .64f) continue;
            if (--remaining < 0) return;
            Part period = null;
            for (var part : parts) {
                int pw = part.r - part.l, ph = part.b - part.t;
                if (part.l < body.r || part.l - body.r > gap * .22f
                        || Math.abs(part.b - body.b) > h * .12f
                        || pw < gap * .21f || ph < gap * .21f || pw > gap * .47f || ph > gap * .47f
                        || Math.abs(pw - ph) > gap * .16f || part.ink < pw * ph * .52f) continue;
                if (period != null) {
                    period = null;
                    break;
                }
                period = part;
            }
            if (period == null || !hasOrnatePedalCurls(gray, width, body, components)) continue;
            var match = templates.templateMatch(gray, width,
                    new PortableNoteOrnaments.Bounds(body.l, body.t, period.r, Math.max(body.b, period.b)));
            if (match.kind() != 1 || match.score() < .36f || match.margin() < .24f) continue;
            retainSeparatedGlyph(marks, new Mark(1, body.l, body.t, period.r,
                    Math.max(body.b, period.b), match.score()));
        }
    }

    private static void retainSeparatedGlyph(List<Mark> marks, Mark candidate) {
        if (marks.stream().noneMatch(mark -> mark.kind() == candidate.kind()
                && mark.left() < candidate.right() && mark.right() > candidate.left()
                && mark.top() < candidate.bottom() && mark.bottom() > candidate.top()))
            marks.add(candidate);
    }

    /** The release flower has eight separated petals around a compact center. */
    static boolean isPedalRosette(byte[] gray, int width, int left, int top, int right, int bottom) {
        float size = Math.min(right - left, bottom - top);
        if (size < 12 || Math.abs((right - left) - (bottom - top)) > size * .19f) return false;
        float cx = (left + right - 1) * .5f, cy = (top + bottom - 1) * .5f;
        boolean[] dark = new boolean[RosetteRays.COUNT];
        int coverage = 0;
        for (int i = 0; i < dark.length; i++) {
            int hits = 0;
            for (int offset = -1; offset <= 1; offset++) {
                float radius = size * (.32f + offset * .02f);
                int x = Math.round(cx + RosetteRays.X[i] * radius);
                int y = Math.round(cy + RosetteRays.Y[i] * radius);
                if ((gray[y * width + x] & 255) < 151) hits++;
            }
            if (hits >= 2) {
                dark[i] = true;
                coverage++;
            }
        }
        int petals = 0, first = -1, prior = -1;
        for (int i = 0; i < dark.length; i++) {
            if (!dark[i] || dark[(i + dark.length - 1) % dark.length]) continue;
            if (first < 0) first = i;
            if (prior >= 0 && (i - prior < 8 || i - prior > 16)) return false;
            prior = i;
            petals++;
        }
        return petals == 8 && first + dark.length - prior >= 8 && first + dark.length - prior <= 16
                && coverage >= 37 && coverage <= 78;
    }

    private static final class RosetteRays {
        static final int COUNT = 96;
        static final float[] X = new float[COUNT], Y = new float[COUNT];

        static {
            for (int i = 0; i < COUNT; i++) {
                double angle = 2 * Math.PI * i / COUNT;
                X[i] = (float) Math.cos(angle);
                Y[i] = (float) Math.sin(angle);
            }
        }
    }

    private static boolean hasOrnatePedalCurls(byte[] gray, int width, Part body,
            PrintedInkComponents components) {
        int w = (int) ((body.r - body.l) * .43f);
        int h = (int) ((body.b - body.t) * .39f);
        byte[] paper = new byte[w * h];
        for (int threshold : new int[] {165, 145, 125}) {
            for (int y = 0; y < h; y++)
                for (int x = 0; x < w; x++)
                    paper[y * w + x] = (byte) ((gray[(body.t + y) * width + body.l + x] & 255) >= threshold
                            ? 0 : 255);
            var curl = new int[2];
            boolean complete = components.scan(paper, w, 0, 0, w, h, 145, (l, t, r, b, ink) -> {
                if (l == 0 || r == w || t == 0 || b == h || ink < 7 || ink > h * w * .22f) return true;
                float center = (l + r) * .5f / w;
                if (center >= .20f && center <= .43f) curl[0]++;
                if (center >= .50f && center <= .80f) curl[1]++;
                return true;
            });
            if (complete && curl[0] == 1 && curl[1] == 1) return true;
        }
        return false;
    }

    /** A bounded, already shape-supported faded symbol may recover local paper/ink contrast. */
    private PortableOrnamentGlyphs.Match contrastMatch(
            byte[] gray, int width, int left, int top, int right, int bottom) {
        int w = right - left, h = bottom - top, count = w * h;
        int[] tones = new int[256];
        for (int y = top; y < bottom; y++)
            for (int x = left; x < right; x++) tones[gray[y * width + x] & 255]++;
        int low = 255, high = 255, total = 0;
        for (int v = 0; v < 256; v++) {
            total += tones[v];
            if (total >= Math.max(4, count * .05)) {
                low = v;
                break;
            }
        }
        total = 0;
        for (int v = 0; v < 256; v++) {
            total += tones[v];
            if (total >= count * .9) {
                high = v;
                break;
            }
        }
        if (low > 175 || high < 200 || high - low < 80)
            return new PortableOrnamentGlyphs.Match(0, 0, 0);
        byte[] normalized = new byte[count];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                normalized[y * w + x] =
                        (byte)
                                Math.max(
                                        0,
                                        Math.min(
                                                255,
                                                Math.round(
                                                        ((gray[(top + y) * width + left + x] & 255)
                                                                        - low)
                                                                * 255f
                                                                / (high - low))));
        return templates.templateMatch(normalized, w, new PortableNoteOrnaments.Bounds(0, 0, w, h));
    }
}
