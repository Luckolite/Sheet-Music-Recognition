// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.ArticulationBowInk.BowCapProof;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

/** Conservative isolated-ink recognition. Unknown marks never shorten a note. */
final class NoteArticulationDetector {
    record Anchor(
            float x,
            float y,
            float gap,
            int staff,
            StaffPitchTrack track,
            float staffTop,
            float staffBottom,
            int staffIndex,
            int staffCount,
            LedgerRows ownedLedgers) {
        Anchor(float x, float y, float gap, int staff, StaffPitchTrack track,
                float staffTop, float staffBottom, int staffIndex, int staffCount) {
            this(x, y, gap, staff, track, staffTop, staffBottom, staffIndex, staffCount, null);
        }

        Anchor(float x, float y, float gap, int staff, StaffPitchTrack track) {
            this(x, y, gap, staff, track, Float.NaN, Float.NaN, -1, 0);
        }

        Anchor(float x, float y, float gap, int staff) {
            this(x, y, gap, staff, null);
        }
    }

    /** Registered ledger strokes, ordered from the head toward the staff. */
    record LedgerRows(float outer, float inner, float third, float fourth) {
        LedgerRows(float outer, float inner) {
            this(outer, inner, Float.NaN, Float.NaN);
        }

        private boolean contains(float y, float gap) {
            float tolerance = gap * .17f;
            return Math.abs(y - outer) <= tolerance || Math.abs(y - inner) <= tolerance
                    || Math.abs(y - third) <= tolerance || Math.abs(y - fourth) <= tolerance;
        }
    }

    private static boolean ownedLedgerDash(Anchor note, Glyph glyph) {
        if (note.ownedLedgers == null || Math.abs(note.x - glyph.x()) > note.gap * .52f
                || !note.ownedLedgers.contains(glyph.y(), note.gap)) return false;
        // Semantic fringes can thicken a broad, optically registered ledger.
        float maximumThickness = glyph.right - glyph.left + 1 >= note.gap * 1.2f ? .39f : .32f;
        return glyph.bottom - glyph.top + 1 <= note.gap * maximumThickness;
    }

    record Glyph(int left, int top, int right, int bottom, int count, int[] pixels) {
        float x() {
            return (left + right) * .5f;
        }

        float y() {
            return (top + bottom) * .5f;
        }
    }

    private static final class ReflectedGlyphs {
        private final List<Glyph> source;
        private List<Glyph> reflected;

        ReflectedGlyphs(List<Glyph> source) {
            this.source = source;
        }

        List<Glyph> get() {
            if (reflected == null) {
                reflected = new ArrayList<>(source.size());
                for (var glyph : source) {
                    reflected.add(new Glyph(-glyph.right, glyph.top, -glyph.left, glyph.bottom,
                            glyph.count, glyph.pixels));
                }
            }
            return reflected;
        }
    }

    private static List<Anchor> physicalAccentFrames(List<Anchor> notes) {
        java.util.LinkedHashMap<Integer, Anchor> frames = new java.util.LinkedHashMap<>();
        for (Anchor n : notes) {
            if (!Float.isFinite(n.staffTop + n.staffBottom + n.gap)
                    || n.gap <= 0
                    || n.staffTop >= n.staffBottom) return List.of();
            Anchor prior = frames.putIfAbsent(n.staff, n);
            if (prior != null
                    && (prior.staffTop != n.staffTop
                            || prior.staffBottom != n.staffBottom
                            || prior.gap != n.gap
                            || prior.staffIndex != n.staffIndex
                            || prior.staffCount != n.staffCount)) return List.of();
        }
        var ordered = new ArrayList<>(frames.values());
        ordered.sort(java.util.Comparator.comparingDouble(n -> n.staffTop));
        for (int i = 1; i < ordered.size(); i++)
            if (ordered.get(i - 1).staffBottom >= ordered.get(i).staffTop) return List.of();
        return ordered;
    }

    /** Physical staff proximity is independent of a remote ledger head's height.
     * Missing, overlapping or contradictory frames retain legacy attribution. */
    private static int physicalStaffAccentOwner(
            Glyph glyph, List<Anchor> notes, List<Anchor> ordered, byte[] gray, int width, int height) {
        Anchor selected = null;
        for (int i = 0; i + 1 < ordered.size(); i++) {
            Anchor upper = ordered.get(i), lower = ordered.get(i + 1);
            if (glyph.top <= upper.staffBottom || glyph.bottom >= lower.staffTop) continue;
            float[] u =
                    PrintedDirectionStaff.printedRules(
                            gray, width, height, glyph.x(), upper.staffBottom, upper.gap);
            float[] l =
                    PrintedDirectionStaff.printedRules(
                            gray, width, height, glyph.x(), lower.staffBottom, lower.gap);
            if (!samePhysicalFrame(u, upper) || !samePhysicalFrame(l, lower)) return -1;
            float upperBottom = u[0], lowerTop = l[0] - 4 * l[1];
            if (glyph.top <= upperBottom || glyph.bottom >= lowerTop) return -1;
            float middle = (upperBottom + lowerTop) * .5f;
            Anchor owner = glyph.bottom < middle ? upper : glyph.top > middle ? lower : null;
            if (owner == null || selected != null) return -1;
            selected = owner;
        }
        if (selected == null) return -1;
        int best = -1;
        double distance = Double.POSITIVE_INFINITY;
        float x = glyph.x(), y = glyph.y();
        for (int i = 0; i < notes.size(); i++) {
            Anchor n = notes.get(i);
            if (n.staff != selected.staff) continue;
            float dx = Math.abs(x - n.x) / n.gap;
            float dy = Math.abs(y - n.y) / n.gap;
            if (dx > .7f || dy < .7f || dy > 8f) continue;
            double score = dx * 3 + dy;
            if (score < distance) {
                distance = score;
                best = i;
            }
        }
        if (best < 0) return -1;
        Anchor attack = notes.get(best);
        float[] atHead =
                PrintedDirectionStaff.printedRules(
                        gray, width, height, attack.x, attack.staffBottom, attack.gap);
        return samePhysicalFrame(atHead, attack) ? best : -1;
    }

    private static boolean samePhysicalFrame(float[] rules, Anchor n) {
        // Existing PrintedDirectionStaff owner/frame agreement policy, unchanged.
        return rules != null
                && rules.length >= 2
                && Float.isFinite(rules[0] + rules[1])
                && Math.abs(rules[0] - n.staffBottom) <= n.gap * 1.5f
                && Math.abs(rules[1] - n.gap) <= n.gap * .15f;
    }

    private NoteArticulationDetector() {}

    record FermataMark(int noteIndex, float x, float y, boolean inverted) {}

    record BowMark(int owner, int technique, ScoreTechniqueChange.BowPlacement placement) {}

    /** Complete finite raw bow bodies, with unique attack ownership. Never articulation bits. */
    static List<BowMark> bowMarks(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<Anchor> notes,
            List<ScoreNoteEvent> events,
            List<PlayingTechniqueDetector.Staff> staffs) {
        return bowMarks(labels,gray,width,height,notes,events,staffs,List.of());
    }

    static List<BowMark> bowMarks(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<Anchor> notes,
            List<ScoreNoteEvent> events,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<PlayingTechniqueDetector.Word> words) {
        return bowMarks(labels, gray, width, height, notes, events, staffs, words, gray);
    }

    static List<BowMark> bowMarks(byte[] labels, byte[] gray, int width, int height,
            List<Anchor> notes, List<ScoreNoteEvent> events, List<PlayingTechniqueDetector.Staff> staffs,
            List<PlayingTechniqueDetector.Word> words, byte[] original) {
        long area = (long) width * height;
        if (width <= 0
                || height <= 0
                || area > 20_000_000
                || gray == null
                || labels == null
                || gray.length != area
                || labels.length != area
                || notes == null
                || events == null
                || staffs == null
                || notes.isEmpty()
                || notes.size() != events.size()
                || notes.size() > 4096) return List.of();
        // Same raw component threshold as ordinary articulation recognition. One bounded page
        // traversal, at most4096 complete components and no crop manufacture/whitening.
        long work = area * 20;
        if (work > 256_000_000L) return List.of();
        var seen = new BitSet(gray.length);
        int[] queue = new int[Math.min(1024, gray.length)];
        List<Glyph> glyphs = new ArrayList<>();
        int componentCount = 0;
        for (int seed = 0; seed < gray.length; seed++) {
            if ((gray[seed] & 255) >= 155 || seen.get(seed)) continue;
            int size = 1, take = 0, l = width, r = 0, t = height, b = 0;
            queue[0] = seed;
            seen.set(seed);
            while (take < size) {
                int at = queue[take++], y = at / width, x = at - y * width;
                l = Math.min(l, x);
                r = Math.max(r, x);
                t = Math.min(t, y);
                b = Math.max(b, y);
                int firstX = Math.max(0, x - 1), lastX = Math.min(width - 1, x + 1);
                int lastY = Math.min(height - 1, y + 1);
                for (int yy = Math.max(0, y - 1); yy <= lastY; yy++) {
                    int row = yy * width;
                    for (int next = row + firstX, end = row + lastX; next <= end; next++) {
                        if ((gray[next] & 255) < 155 && !seen.get(next)) {
                            seen.set(next);
                            if (size == queue.length)
                                queue = Arrays.copyOf(queue, Math.min(gray.length, size * 2));
                            queue[size++] = next;
                        }
                    }
                }
            }
            if (++componentCount > 4096) return List.of();
            // Count rejected components against the original limit without retaining their pixels.
            if (size >= 5 && l > 0 && t > 0 && r < width - 1 && b < height - 1)
                glyphs.add(new Glyph(l, t, r, b, size, Arrays.copyOf(queue, size)));
        }
        // One extra geometry-index store per component/peer, plus reusable storage.
        work += (long) componentCount * notes.size() * 9 + notes.size() + 32;
        if (work > 256_000_000L) return List.of();
        int[] geometryPeers = new int[notes.size()];
        var lowerAnchors = new ArrayList<Integer>();
        for (int i = 0; i < notes.size(); i++) {
            var note = notes.get(i);
            var event = events.get(i);
            if (note.staff >= 0 && note.staff < staffs.size() && note.gap >= 10 && note.gap <= 24
                    && note.y - staffs.get(note.staff).bottom() >= 1.20f * note.gap
                    && event.kind() == ScoreNoteEvent.Kind.PITCHED
                    && event.visualSize() == ScoreNoteEvent.VisualSize.FULL && event.staffCount() == 1)
                lowerAnchors.add(i);
        }
        var lowerDyads = lowerBowDyads(notes, events, staffs);
        boolean verifyOriginal = original != gray
                && PrintedPageArtworkPolicy.hasDistributedImageTexture(original, width, height);
        var prose = words.stream().filter(NoteArticulationDetector::isProseLine).toList();
        List<BowMark> result = new ArrayList<>();
        for (Glyph g : glyphs) {
            if (insideProse(g,prose,width,height)) continue;
            int owner = -1, geometryCount = 0;
            boolean ambiguous = false;
            boolean strokeMeasured = false;
            int strokeSpanTwice = -1;
            BowCapProof capProof = null;
            boolean capMeasured = false;
            // Existing UP shape tip-band law, measured on this complete component.
            work += g.count + 16L;
            if (work > 256_000_000L) return List.of();
            float glyphWidth = g.right - g.left + 1, glyphHeight = g.bottom - g.top + 1;
            float aspect = glyphHeight / glyphWidth;
            if (aspect < .65f || aspect > 2.45f) continue;
            double tipEdge = g.bottom - (g.bottom - g.top) * .15;
            double tip = 0;
            int tips = 0;
            for (int pixel : g.pixels)
                if (pixel / width >= tipEdge) {
                    tip += pixel % width;
                    tips++;
                }
            double tipX = tips == 0 ? Double.NaN : tip / tips;
            for (int i = 0; i < notes.size(); i++) {
                Anchor n = notes.get(i);
                float gap = n.gap;
                if (n.staff < 0
                        || !Float.isFinite(gap)
                        || gap < 6
                        || !Float.isFinite(n.x)
                        || !Float.isFinite(n.y)) continue;
                if (n.staff >= staffs.size()) continue;
                var frame = staffs.get(n.staff);
                float above = (frame.top() - g.bottom) / gap;
                if (above < -.6f
                        || glyphWidth < gap * .65f
                        || glyphHeight < gap * .8f
                        // Staff gap and raw positions are pixel-center coordinates.
                        || g.bottom - g.top > gap * 3.5f
                        || n.y - g.bottom < gap * .7f) continue;
                if (above > 4.2f) {
                    if (above > 6.5f || frame.top() - n.y < gap * 2.5f
                            || Math.abs(g.x() - n.x) > gap * .45f
                            || n.y - g.bottom < gap || n.y - g.bottom > gap * 2.9f
                            || glyphWidth > gap * 1.9f || glyphHeight > gap * 1.9f) continue;
                    // A high ledger attack has its own nearby open-bottom bow cap.
                    work += 12L * g.count + 64;
                    if (work > 256_000_000L) return List.of();
                    if (!openDownBowBody(g, width) || !ArticulationBowInk.completeDownBowShape(g, width)) continue;
                }
                if (glyphWidth > gap * 3) {
                    // A peer outside both existing anchor tolerances cannot own this mark.
                    if (Math.abs(g.x() - n.x) > gap * .7f && Math.abs(tipX - n.x) > gap * .7f)
                        continue;
                    if (!strokeMeasured) {
                        if (!capMeasured) {
                            work += ArticulationBowInk.completeUpBowCapWork(g);
                            if (work > 256_000_000L) return List.of();
                            capProof = ArticulationBowInk.completeUpBowCapProof(g, width);
                            capMeasured = true;
                        }
                        // Complete finite component profile and shape proof, before allocation.
                        work +=
                                20L * (g.right - g.left + 1) * (g.bottom - g.top + 1)
                                        + 64L * g.count
                                        + 160L * (g.bottom - g.top + 1)
                                        + 384;
                        if (work > 256_000_000L) return List.of();
                        strokeSpanTwice = completeBowStrokeSpanTwice(g, width, capProof);
                        strokeMeasured = true;
                    }
                    if (strokeSpanTwice < 0 || strokeSpanTwice > 6d * gap) continue;
                }
                geometryPeers[geometryCount++] = i;
                if (Math.abs(g.x() - n.x) > gap * .7f) continue;
                if (owner >= 0) {
                    var a = events.get(owner);
                    var b = events.get(i);
                    if (!sameBowAttack(a, b, notes.get(owner), notes.get(i), gray, width, height))
                        ambiguous = true;
                } else owner = i;
            }
            // Qualify the new anchor only when it can add a peer to the legacy domain.
            // DOWN and ambiguous shapes never acquire or compete through a V tip.
            work += 16L * geometryCount + 32;
            if (work > 256_000_000L) return List.of();
            boolean tipPotential = false, tipQualified = false;
            for (int slot = 0; slot < geometryCount; slot++) {
                Anchor peer = notes.get(geometryPeers[slot]);
                if (Math.abs(g.x() - peer.x) > peer.gap * .7f
                        && Math.abs(tipX - peer.x) <= peer.gap * .7f) tipPotential = true;
            }
            if (tipPotential) {
                long w = g.right - g.left + 1L, h = g.bottom - g.top + 1L;
                // Includes full component classification, measured-DOWN rectangle,
                // and the UP row certificate before any new arrays or scans.
                work += 32L * g.count + 64L * h + 4L * w * h + 512;
                if (work > 256_000_000L) return List.of();
                boolean downShape = openDownBowBody(g, width)
                        && (ArticulationBowInk.completeDownBowShape(g, width) || ArticulationBowInk.measuredDownBowShape(g, width));
                if (!downShape && !capMeasured) {
                    work += ArticulationBowInk.completeUpBowCapWork(g);
                    if (work > 256_000_000L) return List.of();
                    capProof = ArticulationBowInk.completeUpBowCapProof(g, width);
                    capMeasured = true;
                }
                // Every fully certified UP shape uses the same centroid-or-tip union.
                // Existing tolerances and all distinct-attack rivals remain unchanged.
                boolean upShape = upBowShape(g, width, capProof);
                tipQualified = upShape && !downShape && completeUpBowRows(g, width, capProof);
                if (tipQualified)
                    for (int slot = 0; slot < geometryCount; slot++) {
                        int i = geometryPeers[slot];
                        Anchor peer = notes.get(i);
                        if (Math.abs(g.x() - peer.x) <= peer.gap * .7f
                                || Math.abs(tipX - peer.x) > peer.gap * .7f) continue;
                        if (owner >= 0) {
                            var a = events.get(owner);
                            var b = events.get(i);
                            if (!sameBowAttack(a, b, notes.get(owner), notes.get(i), gray, width, height))
                                ambiguous = true;
                        } else owner = i;
                    }
            }
            if (owner < 0 && !ambiguous && !lowerDyads.isEmpty()
                    && glyphWidth >= 9 && glyphWidth <= 38 && glyphHeight >= 13 && glyphHeight <= 52) {
                work += 20L * lowerDyads.size() + 8L * glyphs.size() + 48L * g.count
                        + 128L * glyphHeight + 6L * (long) glyphWidth * (long) glyphHeight + 8192;
                if (work > 256_000_000L) return List.of();
                var lower = provedLowerDyadBow(g, glyphs, width, height, gray, notes, staffs, lowerDyads);
                if (lower != null) {
                    result.add(lower);
                    continue;
                }
            }
            if (owner < 0 && !ambiguous && aspect <= 1.5f && !lowerAnchors.isEmpty()
                    && glyphWidth >= 9 && glyphWidth <= 35 && glyphHeight >= 10 && glyphHeight <= 40) {
                work += 12L * lowerAnchors.size() + 24L * g.count + 64L * glyphHeight + 128;
                if (work > 256_000_000L) return List.of();
                int below = invertedLowerBowOwner(g, width, notes, events, lowerAnchors);
                if (below >= 0)
                    result.add(new BowMark(below, ScoreTechniqueChange.DOWN_BOW,
                            ScoreTechniqueChange.BowPlacement.BELOW));
            }
            if (owner < 0 || ambiguous) continue;
            Anchor n = notes.get(owner);
            // This includes every glyph the existing directionText grammar can use:
            // its letters reach36g left, bounded3g width, and dashes12g right.
            List<Glyph> context = new ArrayList<>();
            long contextPixels = 0;
            float contextLeft = g.left - 40 * n.gap, contextRight = g.right + 14 * n.gap;
            float contextTop = g.y() - 3 * n.gap, contextBottom = g.y() + 3 * n.gap;
            boolean contextOverflow = false;
            for (var other : glyphs) {
                // The first raster seed of each component is on its top row.
                if (other.top > contextBottom) break;
                if (other.right >= contextLeft && other.left <= contextRight
                        && other.bottom >= contextTop && other.top <= contextBottom) {
                    if (context.size() == 256) {
                        contextOverflow = true;
                        break;
                    }
                    context.add(other);
                    contextPixels += other.count;
                }
            }
            if (contextOverflow) continue;
            int padding = Math.max(3, Math.max(g.right - g.left + 1, g.bottom - g.top + 1) / 2);
            long background =
                    (long)
                                    (Math.min(width - 1, g.right + padding)
                                            - Math.max(0, g.left - padding)
                                            + 1)
                            * (Math.min(height - 1, g.bottom + padding)
                                    - Math.max(0, g.top - padding)
                                    + 1);
            long c = context.size();
            work +=
                    background * (verifyOriginal ? 8 : 4)
                            + (long) g.count * 20
                            + notes.size() * 8L
                            + c * c * c
                            + contextPixels * 2;
            if (work > 256_000_000L) return List.of();
            if (nearHead(g, notes)
                    || !printedBodyContrast(g, gray, width, height)
                    || verifyOriginal && !printedBodyContrast(g, original, width, height)
                    || directionText(g, context, n.gap, labels)) continue;
            boolean down =
                    aspect <= 2.2f && !tipQualified && openDownBowBody(g, width)
                            && (ArticulationBowInk.completeDownBowShape(g, width) || ArticulationBowInk.measuredDownBowShape(g, width));
            if (!down && !capMeasured) {
                work += ArticulationBowInk.completeUpBowCapWork(g);
                if (work > 256_000_000L) return List.of();
                capProof = ArticulationBowInk.completeUpBowCapProof(g, width);
                capMeasured = true;
            }
            boolean up =
                    tipQualified || upBowShape(g, width, capProof);
            if (up == down) continue;
            if (up && !tipQualified) {
                // New component-only row certificate: all loops and row storage
                // prepaid before construction; the existing page cap is unchanged.
                work += 12L * g.count + 64L * (g.bottom - g.top + 1) + 128;
                if (work > 256_000_000L) return List.of();
                if (!completeUpBowRows(g, width, capProof)) continue;
            }
            result.add(
                    new BowMark(
                            owner,
                            up ? ScoreTechniqueChange.UP_BOW : ScoreTechniqueChange.DOWN_BOW,
                            ScoreTechniqueChange.BowPlacement.ABOVE));
        }
        // Conflicting directions abstain. Index exact attacks once; no quadratic
        // rescan of every output component against all other components.
        var unique = new java.util.LinkedHashMap<ScoreTechniqueChange.Attack, BowMark>();
        var conflicts = new java.util.HashSet<ScoreTechniqueChange.Attack>();
        for (var mark : result) {
            var key = ScoreTechniqueChange.attackOf(events.get(mark.owner));
            var prior = unique.putIfAbsent(key, mark);
            if (prior == null) continue;
            if (prior.technique() != mark.technique()) conflicts.add(key);
            else if (prior.placement() != mark.placement())
                unique.put(key, new BowMark(prior.owner(), prior.technique(), null));
        }
        conflicts.forEach(unique::remove);
        return List.copyOf(unique.values());
    }

    private static boolean sameBowAttack(ScoreNoteEvent a, ScoreNoteEvent b, Anchor first, Anchor second,
            byte[] gray, int width, int height) {
        if (a.measureIndex() != b.measureIndex() || a.staffIndex() != b.staffIndex()
                || a.staffCount() != b.staffCount() || first.staff != second.staff) return false;
        if (a.positionInMeasure() == b.positionInMeasure()) return true;
        int direction = a.stemDirection();
        float gap = first.gap;
        if (gap > 24 || direction == 0 || direction != b.stemDirection()
                || Math.abs(first.x - second.x) > .19f * gap
                || Math.abs(first.y - second.y) > 3.5f * gap
                || a.kind() != ScoreNoteEvent.Kind.PITCHED || b.kind() != ScoreNoteEvent.Kind.PITCHED
                || a.visualSize() != ScoreNoteEvent.VisualSize.FULL
                || b.visualSize() != ScoreNoteEvent.VisualSize.FULL) return false;
        var one = PairedTremoloInk.stem(gray, width, height, first.x, first.y, gap, direction);
        var two = PairedTremoloInk.stem(gray, width, height, second.x, second.y, gap, direction);
        return one != null && two != null && Math.abs(one.x() - two.x()) <= 2
                && Math.abs(one.endY() - two.endY()) <= 2;
    }


    // A fingering zero closes the bottom of its counter. A down-bow has two open legs.
    private static boolean openDownBowBody(Glyph glyph, int width) {
        int span = glyph.right - glyph.left;
        float left = glyph.left + .34f * span, right = glyph.right - .34f * span;
        float bottomBand = glyph.top + .76f * (glyph.bottom - glyph.top);
        for (int pixel : glyph.pixels) {
            int x = pixel % width;
            if (pixel / width >= bottomBand && x >= left && x <= right) return false;
        }
        return true;
    }

    private record LowerBowDyad(int owner, int partner) {}

    private static List<LowerBowDyad> lowerBowDyads(List<Anchor> notes, List<ScoreNoteEvent> events,
            List<PlayingTechniqueDetector.Staff> staffs) {
        var found = new ArrayList<LowerBowDyad>();
        for (int i = 1; i < notes.size(); i++) {
            boolean secondIsLower = notes.get(i).y >= notes.get(i - 1).y;
            int lower = secondIsLower ? i : i - 1;
            int upper = secondIsLower ? i - 1 : i;
            var a = notes.get(lower);
            var b = notes.get(upper);
            var low = events.get(lower);
            var high = events.get(upper);
            if (a.staff < 0 || a.staff >= staffs.size() || b.staff != a.staff
                    || a.gap < 10 || a.gap > 24 || low.staffCount() != 1 || high.staffCount() != 1
                    || low.measureIndex() != high.measureIndex() || low.staffIndex() != high.staffIndex()
                    || low.stemDirection() != 1 || high.stemDirection() != 1
                    || low.kind() != ScoreNoteEvent.Kind.PITCHED || high.kind() != ScoreNoteEvent.Kind.PITCHED
                    || low.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || high.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || low.clefBottomDiatonic() != high.clefBottomDiatonic()
                    || high.staffStep() - low.staffStep() != 5
                    || Math.abs(a.x - b.x) > .19f * a.gap
                    || Math.abs(a.y - b.y - 2.5f * a.gap) > .25f * a.gap) continue;
            float depth = a.y - staffs.get(a.staff).bottom();
            if (depth >= -.20f * a.gap && depth <= 1.15f * a.gap) found.add(new LowerBowDyad(lower, upper));
        }
        return found;
    }

    /** A conventional bow below an upstem sixth owns its lower head and the separate dot between them. */
    private static BowMark provedLowerDyadBow(Glyph glyph, List<Glyph> glyphs, int width, int height,
            byte[] gray, List<Anchor> notes, List<PlayingTechniqueDetector.Staff> staffs,
            List<LowerBowDyad> dyads) {
        LowerBowDyad selected = null;
        int w = glyph.right - glyph.left + 1, h = glyph.bottom - glyph.top + 1;
        for (var dyad : dyads) {
            var note = notes.get(dyad.owner());
            float gap = note.gap;
            if (Math.abs(glyph.x() - note.x) > .32f * gap
                    || glyph.top - note.y < 1.48f * gap || glyph.top - note.y > 2.30f * gap
                    || glyph.top - staffs.get(note.staff).bottom() < 1.55f * gap
                    || w < .70f * gap || w > 1.58f * gap || h < 1.05f * gap || h > 2.18f * gap)
                continue;
            if (selected != null) return null;
            selected = dyad;
        }
        if (selected == null || !printedBodyContrast(glyph, gray, width, height)) return null;
        boolean down = openDownBowBody(glyph, width)
                && (ArticulationBowInk.completeDownBowShape(glyph, width) || ArticulationBowInk.measuredDownBowShape(glyph, width));
        boolean up = upBowShape(glyph, width) && ArticulationBowInk.completeUpBowRowsStrict(glyph, width);
        if (up == down) return null;

        var note = notes.get(selected.owner());
        var peer = notes.get(selected.partner());
        var lower = PairedTremoloInk.stem(gray, width, height, note.x, note.y, note.gap, 1);
        var upper = PairedTremoloInk.stem(gray, width, height, peer.x, peer.y, note.gap, 1);
        if (lower == null || upper == null || Math.abs(lower.x() - upper.x()) > 2
                || Math.abs(lower.endY() - upper.endY()) > 2
                || !separateLowerBowDot(glyph, glyphs, note)) return null;
        return new BowMark(selected.owner(), up ? ScoreTechniqueChange.UP_BOW : ScoreTechniqueChange.DOWN_BOW,
                ScoreTechniqueChange.BowPlacement.BELOW);
    }

    private static boolean separateLowerBowDot(Glyph bow, List<Glyph> glyphs, Anchor note) {
        float gap = note.gap;
        boolean found = false;
        for (var dot : glyphs) {
            // Raw flood components arrive in top-row order. Neither the head nor bow can own this dot.
            if (dot.top >= bow.top) break;
            if (dot.top - note.y < .55f * gap || bow.top - dot.bottom < .20f * gap
                    || dot.y() - note.y < .80f * gap || dot.y() - note.y > 1.28f * gap
                    || Math.abs(dot.x() - note.x) > .17f * gap
                    || !compactFilledDot(dot, gap)) continue;
            if (found) return false;
            found = true;
        }
        return found;
    }

    private static boolean compactFilledDot(Glyph dot, float gap) {
        int w = dot.right - dot.left + 1, h = dot.bottom - dot.top + 1;
        return w >= .18f * gap && h >= .18f * gap && w <= .52f * gap && h <= .52f * gap
                && w * 2 >= h && h * 2 >= w && dot.count >= .52f * w * h;
    }

    /** An inverted square bow beneath an isolated low attack opens away from the staff. */
    private static boolean isProseLine(PlayingTechniqueDetector.Word word) {
        if (word.text() == null || word.text().length() < 13) return false;
        var pieces = PROSE_WORD.matcher(word.text());
        int words = 0, longWords = 0;
        while (pieces.find()) {
            words++;
            if (pieces.group().length() >= 3) longWords++;
        }
        return words >= 3 && longWords >= 3;
    }

    private static boolean insideProse(Glyph glyph,List<PlayingTechniqueDetector.Word> prose,int width,int height) {
        for (var word : prose) {
            float top = word.top()*height, bottom = word.bottom()*height;
            float lineHeight = bottom-top;
            if (lineHeight < 8 || lineHeight > 90 || glyph.bottom-glyph.top > lineHeight*.91f) continue;
            if (glyph.left >= word.left()*width+1 && glyph.right <= word.right()*width-1
                    && glyph.top >= top+1 && glyph.bottom <= bottom-1) return true;
        }
        return false;
    }

    private static final java.util.regex.Pattern PROSE_WORD =
            java.util.regex.Pattern.compile("[\\p{L}][\\p{L}'â€™]+");

    private static int invertedLowerBowOwner(Glyph glyph, int width, List<Anchor> notes,
            List<ScoreNoteEvent> events, List<Integer> lowerAnchors) {
        int found = -1;
        for (int i : lowerAnchors) {
            Anchor note = notes.get(i);
            float gap = note.gap;
            float offset = glyph.top - note.y;
            if (offset < .55f * gap || offset > .92f * gap
                    || Math.abs(glyph.x() - note.x) > .38f * gap
                    || glyph.right - glyph.left + 1 < .9f * gap
                    || glyph.right - glyph.left + 1 > 1.45f * gap
                    || glyph.bottom - glyph.top + 1 < 1.05f * gap
                    || glyph.bottom - glyph.top + 1 > 1.65f * gap) continue;
            if (found >= 0 && !ScoreTechniqueChange.attackOf(events.get(found))
                    .equals(ScoreTechniqueChange.attackOf(events.get(i)))) return -1;
            found = i;
        }
        if (found < 0) return -1;
        int[] pixels = new int[glyph.count];
        for (int i = 0; i < pixels.length; i++) {
            int p = glyph.pixels[i], row = p / width, col = p % width;
            pixels[i] = (glyph.top + glyph.bottom - row) * width + col;
        }
        var reflected = new Glyph(glyph.left, glyph.top, glyph.right, glyph.bottom, glyph.count, pixels);
        return ArticulationBowInk.completeDownBowShape(reflected, width) || ArticulationBowInk.measuredDownBowShape(reflected, width) ? found : -1;
    }

    /** The same independently proved roof that shelters a dot also preserves its hold symbol. */
    static List<FermataMark> fermataMarks(
            byte[] labels, byte[] gray, int width, int height, List<Anchor> notes) {
        return fermataMarks(labels, gray, width, height, notes, width * .025f, height * .018f);
    }

    /** Prove an inverted fermata locally, without scanning the remaining staves. */
    static FermataMark invertedAtShaft(byte[] labels, byte[] gray, int width, int height,
            float x, float y, float gap, int tip) {
        int left = Math.round(x - gap * 2.65f), right = Math.round(x + gap * 2.65f);
        int top = Math.round(y - gap * .25f), bottom = Math.round(tip + gap * 1.1f);
        if (left < 0 || right >= width || top < 0 || bottom >= height || top >= bottom) return null;
        int cols = right - left + 1, rows = bottom - top + 1;
        byte[] dotLabels = new byte[cols * rows], dotInk = new byte[cols * rows];
        for (int row = 0; row < rows; row++) {
            System.arraycopy(labels, (top + row) * width + left, dotLabels, row * cols, cols);
            System.arraycopy(gray, (top + row) * width + left, dotInk, row * cols, cols);
        }
        for (var mark : fermataMarks(dotLabels, dotInk, cols, rows,
                List.of(new Anchor(x - left, y - top, gap, 0)), gap * .65f, gap * .65f)) {
            if (!mark.inverted() || Math.abs(mark.x() + left - x) > gap * .23f
                    || mark.y() + top - y < gap * 1.45f
                    || tip - mark.y() - top < gap * .85f || tip - mark.y() - top > gap * 1.65f)
                continue;
            return new FermataMark(0, mark.x() + left, mark.y() + top, true);
        }
        return null;
    }

    private static List<FermataMark> fermataMarks(byte[] labels, byte[] gray, int width, int height,
            List<Anchor> notes, float maxDotWidth, float maxDotHeight) {
        if (notes.isEmpty()
                || labels == null
                || gray == null
                || labels.length != (long) width * height
                || gray.length != labels.length) return List.of();
        long[] remaining = ArticulationGlyphFlood.articulationInk(gray, true);
        var scratch = new GlyphFloodScratch(gray.length);
        int[] queue = scratch.queue;
        List<FermataMark> result = new ArrayList<>();
        for (int seed = 0; seed < gray.length; seed++) {
            int word = seed >>> 6;
            long candidates = remaining[word];
            if (candidates == 0) {
                seed = Math.min(gray.length - 1, seed | 63);
                continue;
            }
            seed = (seed & ~63) + Long.numberOfTrailingZeros(candidates);
            remaining[word] &= candidates - 1;
            int read = 0, size = 1;
            queue[0] = seed;
            int left = width, right = 0, top = height, bottom = 0;
            while (read < size) {
                if ((read & 63) == 0 && (right - left > maxDotWidth || bottom - top > maxDotHeight)) {
                    ArticulationGlyphFlood.discardComponent(remaining, width, height, scratch, read, size);
                    queue = scratch.queue;
                    break;
                }
                int at = queue[read++], x = at % width, y = at / width;
                left = Math.min(left, x);
                right = Math.max(right, x);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y);
                size = ArticulationGlyphFlood.appendGlyphNeighbors(remaining, width, height, x, y, scratch, size);
                queue = scratch.queue;
            }
            if (size < 3 || right - left > maxDotWidth || bottom - top > maxDotHeight) continue;
            Glyph dot =
                    new Glyph(left, top, right, bottom, size, java.util.Arrays.copyOf(queue, size));
            if (nearHead(dot, notes)) continue;
            int owner = -1;
            double best = Double.POSITIVE_INFINITY;
            boolean inverted = false;
            for (int i = 0; i < notes.size(); i++) {
                var note = notes.get(i);
                if (note.staff < 0 || note.gap <= 0 || Math.abs(dot.x() - note.x) > note.gap * .9f)
                    continue;
                double distance = Math.abs(dot.y() - note.y) / note.gap;
                if (distance < .55 || distance > 8) continue;
                Glyph provedDot = dot;
                if (!FermataRasterEvidence.fermataDot(
                        dot.right - dot.left + 1, dot.bottom - dot.top + 1, dot.count, note.gap)) {
                    provedDot = softFermataDot(dot, gray, width, height, note.gap);
                    if (provedDot == null || nearHead(provedDot, notes)) continue;
                }
                int direction = provedDot.y() < note.y ? -1 : 1;
                if (!connectedFermataRoof(
                        provedDot, labels, gray, width, height, note.gap, direction)) continue;
                double score = Math.abs(dot.x() - note.x) / note.gap * 3 + distance;
                if (score < best) {
                    best = score;
                    owner = i;
                    inverted = direction > 0;
                }
            }
            if (owner >= 0) result.add(new FermataMark(owner, dot.x(), dot.y(), inverted));
        }
        return List.copyOf(result);
    }

    /** Recover a blurred dot only around an existing dark core; roof proof stays independent. */
    private static Glyph softFermataDot(Glyph core, byte[] gray, int width, int height, float gap) {
        if (core.count < 3
                || core.right - core.left + 1 > Math.ceil(gap * .62f)
                || core.bottom - core.top + 1 > Math.ceil(gap * .62f)) return null;
        int radius = Math.max(3, Math.round(gap * .8f));
        int l = Math.max(0, Math.round(core.x()) - radius),
                r = Math.min(width - 1, Math.round(core.x()) + radius);
        int t = Math.max(0, Math.round(core.y()) - radius),
                b = Math.min(height - 1, Math.round(core.y()) + radius);
        int w = r - l + 1, h = b - t + 1;
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[w * h];
        int first = core.pixels[0], sx = first % width, sy = first / width;
        if (sx < l || sx > r || sy < t || sy > b) return null;
        queue[0] = first;
        seen[(sy - t) * w + sx - l] = true;
        int count = 1, read = 0, minX = sx, maxX = sx, minY = sy, maxY = sy;
        while (read < count) {
            int at = queue[read++], x = at % width, y = at / width;
            if (x == l || x == r || y == t || y == b) return null;
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
            for (int dy = -1; dy <= 1; dy++)
                for (int dx = -1; dx <= 1; dx++) {
                    int nx = x + dx, ny = y + dy;
                    if (nx < l || nx > r || ny < t || ny > b) continue;
                    int i = (ny - t) * w + nx - l;
                    if (!seen[i] && (gray[ny * width + nx] & 255) < 205) {
                        seen[i] = true;
                        queue[count++] = ny * width + nx;
                    }
                }
        }
        if (!FermataRasterEvidence.fermataDot(maxX - minX + 1, maxY - minY + 1, count, gap)) return null;
        return new Glyph(minX, minY, maxX, maxY, count, Arrays.copyOf(queue, count));
    }

    /** Recover an angular mark whose mask was mistaken for a small notehead.
     * Staff rules may cross its tip or feet; exclude only proven horizontal rules. */
    static boolean marcatoAtHead(
            byte[] gray,
            int width,
            int height,
            int left,
            int top,
            int right,
            int bottom,
            float gap,
            boolean above) {
        if (gray == null || gray.length != width * height) return false;
        int padding = Math.max(3, Math.round(gap * 1.1f));
        int x0 = Math.max(0, left - padding), x1 = Math.min(width - 1, right + padding);
        int y0 = Math.max(0, top - padding), y1 = Math.min(height - 1, bottom + padding);
        int w = x1 - x0 + 1, h = y1 - y0 + 1;
        boolean[] rules = new boolean[h], seen = new boolean[w * h];
        for (int y = y0; y <= y1; y++)
            rules[y - y0] = recoveryStaffRule(gray, width, height, (left + right) / 2, y, gap);
        int[] queue = new int[w * h];
        int[] pixels = null;
        int pixelCount = 0;
        int gx0 = width, gx1 = 0, gy0 = height, gy1 = 0;
        for (int origin = 0; origin < seen.length; origin++) {
            int ox = origin % w, oy = origin / w;
            if (seen[origin] || rules[oy] || (gray[(y0 + oy) * width + x0 + ox] & 255) >= 155)
                continue;
            int size = 1, take = 0;
            queue[0] = origin;
            seen[origin] = true;
            boolean clipped = false;
            while (take < size) {
                int at = queue[take++], x = at % w, y = at / w;
                if (x == 0 || x == w - 1 || y == 0 || y == h - 1) clipped = true;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, ny = y + dy;
                        if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue;
                        int next = ny * w + nx;
                        if (!seen[next]
                                && !rules[ny]
                                && (gray[(y0 + ny) * width + x0 + nx] & 255) < 155) {
                            seen[next] = true;
                            queue[size++] = next;
                        }
                    }
            }
            if (clipped || size < 3) continue;
            int partLeft = w, partRight = 0, partTop = h, partBottom = 0;
            for (int i = 0; i < size; i++) {
                int x = queue[i] % w, y = queue[i] / w;
                partLeft = Math.min(partLeft, x);
                partRight = Math.max(partRight, x);
                partTop = Math.min(partTop, y);
                partBottom = Math.max(partBottom, y);
            }
            if (partRight - partLeft + 1 < gap * .2f && partBottom - partTop + 1 > gap * .45f)
                continue;
            for (int i = 0; i < size; i++) {
                int x = x0 + queue[i] % w, y = y0 + queue[i] / w;
                gx0 = Math.min(gx0, x);
                gx1 = Math.max(gx1, x);
                gy0 = Math.min(gy0, y);
                gy1 = Math.max(gy1, y);
                int pixel = y * width + x;
                if (pixels == null) pixels = new int[Math.min(10, queue.length)];
                else if (pixelCount == pixels.length) {
                    int capacity =
                            (int)
                                    Math.min(
                                            queue.length,
                                            Math.max(
                                                    (long) pixelCount + 1,
                                                    (long) pixels.length + (pixels.length >> 1)));
                    pixels = java.util.Arrays.copyOf(pixels, capacity);
                }
                pixels[pixelCount++] = pixel;
            }
        }
        if (pixelCount == 0 || right < gx0 || left > gx1 || bottom < gy0 || top > gy1) return false;
        Glyph glyph =
                new Glyph(
                        gx0,
                        gy0,
                        gx1,
                        gy1,
                        pixelCount,
                        java.util.Arrays.copyOf(pixels, pixelCount));
        if (interiorCrossbar(glyph, width, .45f)) return false;
        if (classify(glyph, width, gap, above) == NoteArticulation.MARCATO) return true;
        // Removing staff stripes can trim both the peak and feet of a small caret.
        // Only relax its aspect ratio when both edges were actually cut by rules.
        float gw = gx1 - gx0 + 1, gh = gy1 - gy0 + 1;
        boolean trimmed = gy0 > y0 && gy1 < y1 && rules[gy0 - y0 - 1] && rules[gy1 - y0 + 1];
        return trimmed
                && gw >= gap * .5f
                && gw <= gap * 1.3f
                && gh >= gap * .6f
                && gh <= gap * 1.7f
                && gh / gw >= .6f
                && chevronVertical(glyph, width, above);
    }

    /** A handwritten up-bow can leave its rounded tip in the notehead mask. */
    static boolean upBowAtHead(
            byte[] gray,
            int width,
            int height,
            int left,
            int top,
            int right,
            int bottom,
            float gap) {
        if (gray == null || gray.length != width * height || gap <= 0) return false;
        int pad = Math.max(3, Math.round(gap * 2.5f));
        int x0 = Math.max(0, left - pad), x1 = Math.min(width - 1, right + pad);
        int y0 = Math.max(0, top - pad),
                y1 = Math.min(height - 1, bottom + Math.max(2, Math.round(gap * .3f)));
        int w = x1 - x0 + 1, h = y1 - y0 + 1;
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[w * h];
        for (int sy = Math.max(y0, top); sy <= Math.min(y1, bottom); sy++)
            for (int sx = Math.max(x0, left); sx <= Math.min(x1, right); sx++) {
                int origin = (sy - y0) * w + sx - x0;
                if (seen[origin] || (gray[sy * width + sx] & 255) >= 155) continue;
                int size = 1, take = 0;
                queue[0] = origin;
                seen[origin] = true;
                boolean clipped = false;
                int gx0 = width, gx1 = 0, gy0 = height, gy1 = 0;
                while (take < size) {
                    int at = queue[take++], x = at % w, y = at / w;
                    if (x == 0 || x == w - 1 || y == 0 || y == h - 1) clipped = true;
                    gx0 = Math.min(gx0, x + x0);
                    gx1 = Math.max(gx1, x + x0);
                    gy0 = Math.min(gy0, y + y0);
                    gy1 = Math.max(gy1, y + y0);
                    for (int dy = -1; dy <= 1; dy++)
                        for (int dx = -1; dx <= 1; dx++) {
                            int nx = x + dx, ny = y + dy;
                            if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue;
                            int next = ny * w + nx;
                            if (!seen[next] && (gray[(y0 + ny) * width + x0 + nx] & 255) < 155) {
                                seen[next] = true;
                                queue[size++] = next;
                            }
                        }
                }
                float gw = gx1 - gx0 + 1, gh = gy1 - gy0 + 1;
                if (clipped
                        || gw < gap * .65f
                        || gw > gap * 3f
                        || gh < gap * .8f
                        || gh > gap * 3.5f
                        || gh / gw < .65f
                        || gh / gw > 2.2f) continue;
                // The mistaken head must be the bottom tip, not a note attached to an arm.
                if ((top + bottom) * .5f < gy0 + gh * .55f) continue;
                int[] pixels = new int[size];
                for (int i = 0; i < size; i++)
                    pixels[i] = (y0 + queue[i] / w) * width + x0 + queue[i] % w;
                if (upBowShape(new Glyph(gx0, gy0, gx1, gy1, size, pixels), width)) return true;
            }
        return false;
    }

    private static boolean upBowShape(Glyph g, int width) {
        return upBowShape(g, width, null);
    }

    /** Cap-only pixels can count as fit hits without filling arm-coverage bins. */
    private static boolean upBowShape(Glyph g, int width, BowCapProof proof) {
        int widthSpan = Math.max(1, g.right - g.left);
        double tipRow = g.bottom - (g.bottom - g.top) * .15;
        double tip = 0;
        int tips = 0, leftTop = g.bottom, rightTop = g.bottom;
        for (int p : g.pixels) {
            int row = p / width, column = p - row * width;
            if (row >= tipRow) {
                tip += column;
                tips++;
            }
            double x = (column - g.left) / (double) widthSpan;
            if (x < .25) leftTop = Math.min(leftTop, row);
            if (x > .75) rightTop = Math.min(rightTop, row);
        }
        if (tips == 0) return false;
        double apex = (tip / tips - g.left) / widthSpan;
        if (apex < .2 || apex > .85) return false;
        double leftY = (leftTop - g.top) / (double) Math.max(1, g.bottom - g.top);
        double rightY = (rightTop - g.top) / (double) Math.max(1, g.bottom - g.top);
        if (leftY > .45 || rightY > .45) return false;
        int binCount = Math.min(12, g.right - g.left + 1);
        int bins = 0, misses = 0;
        int maxMisses = g.pixels.length - (int) Math.ceil(g.count * .85);
        for (int p : g.pixels) {
            int row = p / width, column = p - row * width;
            int localX = column - g.left, localY = row - g.top;
            double x = localX / (double) widthSpan;
            double y = localY / (double) Math.max(1, g.bottom - g.top);
            double expected =
                    x < apex
                            ? leftY + (1 - leftY) * x / apex
                            : rightY + (1 - rightY) * (1 - x) / (1 - apex);
            double slope = x < apex ? (1 - leftY) / apex : (1 - rightY) / (1 - apex);
            double distance = Math.abs(y - expected) / Math.sqrt(1 + slope * slope);
            // Independently rounded stroke edges need a full raster pixel of
            // tolerance. Precision and complete coverage still prove both arms.
            boolean armFit =
                    distance < .14 + 1.0 / Math.max(1, Math.min(g.right - g.left, g.bottom - g.top));
            if (armFit) bins |= 1 << Math.min(binCount - 1, (int) (x * binCount));
            if (!armFit && (proof == null || !proof.contains(localX, localY))
                    && ++misses > maxMisses) return false;
        }
        int covered = Integer.bitCount(bins);
        return misses <= maxMisses && covered >= Math.ceil(binCount * 10d / 12);
    }

    private static boolean completeUpBowRows(Glyph g, int width) {
        return ArticulationBowInk.completeUpBowRowsStrict(g, width) || ArticulationBowInk.completeUpBowCapProof(g, width) != null;
    }

    private static boolean completeUpBowRows(Glyph g, int width, BowCapProof proof) {
        return ArticulationBowInk.completeUpBowRowsStrict(g, width) || proof != null;
    }

    /** Whole-component bow-only nominal width from every literal row-run center.
     * No pen-width estimate, favorable run selection or new raster samples. */
    private static int completeBowStrokeSpanTwice(Glyph g, int width) {
        return completeBowStrokeSpanTwice(g, width, ArticulationBowInk.completeUpBowCapProof(g, width));
    }

    private static int completeBowStrokeSpanTwice(Glyph g, int width, BowCapProof proof) {
        boolean up = upBowShape(g, width, proof);
        boolean down = ArticulationBowInk.completeDownBowShape(g, width) || ArticulationBowInk.measuredDownBowShape(g, width);
        if (up == down || up && !completeUpBowRows(g, width, proof)) return -1;
        int w = g.right - g.left + 1, h = g.bottom - g.top + 1;
        boolean[] ink = new boolean[w * h];
        for (int p : g.pixels) ink[(p / width - g.top) * w + p % width - g.left] = true;
        if (down && !BowRasterConnectivity.completeWideDownBowRows(ink, w, h)) return -1;
        int minimum = Integer.MAX_VALUE, maximum = Integer.MIN_VALUE;
        boolean separated = false;
        for (int y = 0; y < h; y++) {
            int runs = 0;
            for (int x = 0; x < w; ) {
                if (!ink[y * w + x]) {
                    x++;
                    continue;
                }
                int left = x;
                while (x + 1 < w && ink[y * w + x + 1]) x++;
                int centerTwice = left + x;
                minimum = Math.min(minimum, centerTwice);
                maximum = Math.max(maximum, centerTwice);
                runs++;
                x++;
            }
            if (runs >= 2) separated = true;
        }
        return separated && minimum <= maximum ? maximum - minimum : -1;
    }

    /** A contrasted component owns only its own bow pixels, never another mark on the note. */
    private static boolean completeBowOwns(
            Glyph fragment, byte[] gray, int width, int height, float gap) {
        int pad = Math.max(3, Math.round(gap * 3));
        int left = Math.max(0, fragment.left - pad),
                right = Math.min(width - 1, fragment.right + pad);
        int top = Math.max(0, fragment.top - pad),
                bottom = Math.min(height - 1, fragment.bottom + pad);
        int w = right - left + 1, h = bottom - top + 1;
        int threshold =
                Math.min(
                        235,
                        BeamInkThreshold.at(
                                        gray,
                                        width,
                                        height,
                                        Math.round(fragment.x()),
                                        top,
                                        bottom,
                                        gap)
                                + 15);
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[w * h];
        for (int origin : fragment.pixels) {
            int x = origin % width, y = origin / width;
            if (x < left || x > right || y < top || y > bottom || (gray[origin] & 255) >= threshold)
                continue;
            int seed = (y - top) * w + x - left;
            if (seen[seed]) continue;
            int take = 0, size = 1;
            queue[0] = seed;
            seen[seed] = true;
            int l = width, r = 0, t = height, b = 0;
            boolean clipped = false;
            while (take < size) {
                int at = queue[take++], xx = at % w, yy = at / w;
                clipped |= xx == 0 || xx == w - 1 || yy == 0 || yy == h - 1;
                l = Math.min(l, left + xx);
                r = Math.max(r, left + xx);
                t = Math.min(t, top + yy);
                b = Math.max(b, top + yy);
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = xx + dx, ny = yy + dy;
                        if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue;
                        int next = ny * w + nx;
                        if (!seen[next]
                                && (gray[(top + ny) * width + left + nx] & 255) < threshold) {
                            seen[next] = true;
                            queue[size++] = next;
                        }
                    }
            }
            float gw = r - l + 1, gh = b - t + 1;
            if (clipped
                    || size < 5
                    || gw < gap * .65f
                    || gw > gap * 3
                    || gh < gap * .8f
                    || gh > gap * 3.5f
                    || gh / gw < .65f
                    || gh / gw > 2.2f) continue;
            int[] pixels = new int[size];
            for (int i = 0; i < size; i++)
                pixels[i] = (top + queue[i] / w) * width + left + queue[i] % w;
            Glyph complete = new Glyph(l, t, r, b, size, pixels);
            if (upBowShape(complete, width) || ArticulationBowInk.completeDownBowShape(complete, width)) return true;
        }
        return false;
    }

    private static boolean ruleJoinedAccent(
            Anchor note,
            List<Anchor> notes,
            List<Glyph> context,
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            GlyphFloodScratch scratch) {
        float gap = note.gap;
        if (!Float.isFinite(gap) || gap < 6 || gap > 64) return false;
        int left = Math.max(0, Math.round(note.x - gap * 1.6f)),
                right = Math.min(width - 1, Math.round(note.x + gap * 1.6f));
        int top = Math.max(0, Math.round(note.y - gap * 5.8f)),
                bottom = Math.min(height - 1, Math.round(note.y + gap * 5.8f));
        int w = right - left + 1, h = bottom - top + 1;
        if (w <= 0 || h <= 0) return false;
        boolean[] rules = new boolean[h];
        int cropSize = w * h;
        boolean hasRule = false;
        for (int y = top; y <= bottom; y++) {
            rules[y - top] = recoveryStaffRule(gray, width, height, Math.round(note.x), y, gap);
            hasRule |= rules[y - top];
        }
        if (!hasRule) return false;
        boolean[] seen = scratch.clearSeen(cropSize);
        int[] queue = scratch.reserve(cropSize);
        // Every eligible component contains a dark pixel adjacent to ink on a rule row.
        for (int sy = 0; sy < h; sy++) {
            boolean above = sy > 0 && rules[sy - 1], below = sy + 1 < h && rules[sy + 1];
            if (rules[sy] || (!above && !below)) continue;
            int rawRow = (top + sy) * width + left;
            for (int sx = 0; sx < w; sx++) {
                int seed = sy * w + sx;
                if (seen[seed] || (gray[rawRow + sx] & 255) >= 155) continue;
                int x0 = rawRow + Math.max(0, sx - 1), x1 = rawRow + Math.min(w - 1, sx + 1);
                if (!(above && ArticulationStaffRules.hasAccentInk(gray, x0 - width, x1 - width))
                        && !(below && ArticulationStaffRules.hasAccentInk(gray, x0 + width, x1 + width))) continue;
                int take = 0, size = 1, minX = sx, maxX = sx, minY = sy, maxY = sy;
                queue[0] = seed;
                seen[seed] = true;
                while (take < size) {
                    int at = queue[take++], y = at / w, x = at - y * w;
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                    int first = Math.max(0, x - 1), last = Math.min(w - 1, x + 1);
                    for (int yy = Math.max(0, y - 1); yy <= Math.min(h - 1, y + 1); yy++) {
                        if (rules[yy]) continue;
                        int offset = (top + yy) * width + left - yy * w;
                        for (int p = yy * w + first, end = yy * w + last; p <= end; p++)
                            if (!seen[p] && (gray[offset + p] & 255) < 155) {
                                seen[p] = true;
                                queue[size++] = p;
                            }
                    }
                }
                float gw = maxX - minX + 1,
                        gh = maxY - minY + 1,
                        gx = left + (minX + maxX) * .5f,
                        gy = top + (minY + maxY) * .5f;
                if (minX == 0 || maxX == w - 1 || minY == 0 || maxY == h - 1
                        || gw < gap * .75f
                        || gw > gap * 2.1f + 1
                        || gh < gap * .35f
                        || gh > gap * 1.25f
                        || Math.abs(gx - note.x) > gap * .7f
                        || Math.abs(gy - note.y) < gap * .7f
                        || Math.abs(gy - note.y) > gap * 5.5f) continue;
                int[] pixels = new int[size];
                int notation = 0;
                for (int i = 0; i < size; i++) {
                    int p = (top + queue[i] / w) * width + left + queue[i] % w;
                    pixels[i] = p;
                    byte label = labels[p];
                    if (label == OmrMeasurePostProcessor.NOTEHEAD
                            || label == OmrMeasurePostProcessor.STEM_OR_REST
                            || label == OmrMeasurePostProcessor.CLEF_OR_KEY) notation++;
                }
                if (notation > size * .25f
                        || !OpenChevron.matches(
                                pixels, width, left + minX, top + minY, left + maxX, top + maxY))
                    continue;
                Glyph g = new Glyph(left + minX, top + minY, left + maxX, top + maxY, size, pixels);
                if (nearHead(g, notes)
                        || detachedThreeOwns(g, context, width, gap)
                        || completeBowOwns(g, gray, width, height, gap)) continue;
                return true;
            }
        }
        return false;
    }

    private static boolean recoveryStaffRule(
            byte[] gray, int width, int height, int x, int y, float gap) {
        if (ArticulationStaffRules.horizontalRuleInk(gray, width, height, x, y, gap, 155, .85f)) return true;
        // A cue staff may start less than four spaces before its first mark.
        // Shorter horizontal support is sufficient only with two parallel rules.
        if (!ArticulationStaffRules.shortRuleInk(gray, width, height, x, y, gap)) return false;
        int neighbors = 0;
        for (int offset = -2; offset <= 2; offset++) {
            if (offset != 0 && ArticulationStaffRules.shortRuleInk(gray, width, height, x, Math.round(y + offset * gap), gap)
                    && ++neighbors == 2) return true;
        }
        return false;
    }

    static int[] detect(byte[] labels, byte[] gray, int width, int height, List<Anchor> notes) {
        return detect(labels, gray, width, height, notes, gray);
    }

    static int[] detect(
            byte[] labels, byte[] gray, int width, int height, List<Anchor> notes,
            byte[] annotationGray) {
        return detectWithWordBodies(
                labels, gray, width, height, notes, List.of(), Long.MAX_VALUE,
                Long.MAX_VALUE, Long.MAX_VALUE, null, null, annotationGray);
    }

    static int[] detectWithWordBodies(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<Anchor> notes,
            List<ExpressiveWordBodyInk.Body> wordBodies) {
        return detectWithWordBodies(
                labels,
                gray,
                width,
                height,
                notes,
                wordBodies,
                Long.MAX_VALUE,
                Long.MAX_VALUE,
                Long.MAX_VALUE);
    }

    static int[] detectWithWordBodies(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<Anchor> notes,
            List<ExpressiveWordBodyInk.Body> wordBodies,
            long producerLimit,
            long admissionLimit,
            long storageLimit) {
        return detectWithWordBodies(
                labels,
                gray,
                width,
                height,
                notes,
                wordBodies,
                producerLimit,
                admissionLimit,
                storageLimit,
                null,
                null,
                gray);
    }

    static int[] detectOwnedCarets(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<Anchor> notes,
            int[] current,
            PrintedBeamSource.CaretEvidence evidence,
            long producerLimit,
            long admissionLimit,
            long storageLimit) {
        if (!evidence.inputs(labels, gray, width, height, notes)) {
            evidence.discard();
            return new int[notes.size()];
        }
        return detectWithWordBodies(
                labels,
                gray,
                width,
                height,
                notes,
                List.of(),
                producerLimit,
                admissionLimit,
                storageLimit,
                evidence,
                current,
                gray);
    }

    static final class GlyphFloodScratch {
        private final int limit;
        int[] queue;

        GlyphFloodScratch(int limit) {
            this.limit = limit;
            queue = new int[Math.min(256, limit)];
        }

        private boolean[] seen;

        boolean[] clearSeen(int size) {
            if (seen == null || seen.length < size) seen = new boolean[size];
            else Arrays.fill(seen, 0, size, false);
            return seen;
        }

        int[] grow(int size) {
            queue = Arrays.copyOf(queue, size + Math.min(size, limit - size));
            return queue;
        }

        int[] reserve(int size) {
            if (queue.length < size) queue = new int[size];
            return queue;
        }
    }

    private static int[] detectWithWordBodies(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<Anchor> notes,
            List<ExpressiveWordBodyInk.Body> wordBodies,
            long producerLimit,
            long admissionLimit,
            long storageLimit,
            PrintedBeamSource.CaretEvidence evidence,
            int[] current,
            byte[] annotationGray) {
        int[] result = new int[notes.size()];
        if (notes.isEmpty() || labels == null || labels.length != width * height) return result;
        // Raw components retain symbols that the semantic model omitted. Never erase staff
        // lines: doing so would manufacture dashes/dots from beams, stems and noteheads.
        boolean raw = gray != null && gray.length == labels.length;
        byte[] sourceGray = annotationGray != null && annotationGray.length == labels.length
                ? annotationGray : gray;
        java.util.BitSet octaveDashInk = null;
        GlyphFloodScratch scratch = new GlyphFloodScratch(labels.length);
        int[] queue = scratch.queue;
        List<Glyph> glyphs = new ArrayList<>();
        java.util.IdentityHashMap<Glyph, Integer> joinedOwners = new java.util.IdentityHashMap<>();
        java.util.Set<Glyph> provedJoinedAccents =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        SlurEndpointAccents.Work accentWork = new SlurEndpointAccents.Work();
        List<Anchor> accentFrames = null;
        int sizeEligibleDarkPixels = 0;
        long[] remaining = ArticulationGlyphFlood.articulationInk(raw ? gray : labels, raw);
        for (int p = 0; p < labels.length; p++) {
            int word = p >>> 6;
            long candidates = remaining[word];
            if (candidates == 0) {
                p = Math.min(labels.length - 1, p | 63);
                continue;
            }
            p = (p & ~63) + Long.numberOfTrailingZeros(candidates);
            remaining[word] &= candidates - 1;
            int start = 0, end = 1;
            queue[0] = p;
            int left = p % width, right = left, top = p / width, bottom = top;
            while (start < end) {
                if ((start & 63) == 0 && (!raw || end > SlurEndpointDots.MAX_PIXELS)
                        && (right - left > width * .025f || bottom - top > height * .018f)) {
                    ArticulationGlyphFlood.discardComponent(remaining, width, height, scratch, start, end);
                    queue = scratch.queue;
                    break;
                }
                int point = queue[start++], y = point / width, x = point - y * width;
                left = Math.min(left, x);
                right = Math.max(right, x);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y);
                end = ArticulationGlyphFlood.appendGlyphNeighbors(remaining, width, height, x, y, scratch, end);
                queue = scratch.queue;
            }
            boolean oversized = right - left > width * .025f || bottom - top > height * .018f;
            if (!oversized) sizeEligibleDarkPixels += end;
            if (end < 3) continue;
            if (oversized) {
                if (raw && end <= SlurEndpointDots.MAX_PIXELS) {
                    int[] component = Arrays.copyOf(queue, end);
                    if (accentWork.use(end))
                        for (var mark :
                                SlurEndpointAccents.partitionFlooded(
                                        width, component, notes, accentWork, left, right, top, bottom)) {
                            Glyph body =
                                    new Glyph(
                                            mark.left(),
                                            mark.top(),
                                            mark.right(),
                                            mark.bottom(),
                                            mark.pixels().length,
                                            mark.pixels());
                            glyphs.add(body);
                            joinedOwners.put(body, mark.owner());
                            provedJoinedAccents.add(body);
                        }
                    SlurEndpointDots.Result split =
                            SlurEndpointDots.partitionFlooded(width, height, component, notes,
                                    left, right, top, bottom);
                    for (SlurEndpointDots.Dot dot : split.dots()) {
                        Glyph body =
                                new Glyph(
                                        dot.left(),
                                        dot.top(),
                                        dot.right(),
                                        dot.bottom(),
                                        dot.pixels().length,
                                        dot.pixels());
                        glyphs.add(body);
                        joinedOwners.put(body, dot.owner());
                    }
                }
                continue;
            }
            glyphs.add(
                    new Glyph(left, top, right, bottom, end, java.util.Arrays.copyOf(queue, end)));
        }
        // Every accepted faint accent contains at least three dark pixels. Lightening
        // the threshold can join components or enlarge them, but cannot shrink them.
        List<Glyph> faintAccents = raw && sizeEligibleDarkPixels >= 3
                ? rawFaintAccents(gray, width, height, scratch, glyphs, joinedOwners)
                : new ArrayList<>();
        float paperGap = raw ? medianArticulationGap(notes) : Float.NaN;
        RestPaperTone.Estimate paperEstimate =
                RestPaperTone.estimate(raw ? gray : null, width, height, paperGap);
        RestPaperTone.PaperPlanes planes = paperEstimate == null ? null : paperEstimate.articulationPlanes();
        byte[] strongPaper = planes == null ? gray : planes.strong();
        SoftMarks softMarks =
                planes == null
                        ? new SoftMarks(List.of(), List.of())
                        : softShadedDirectionBodies(gray, planes.soft(), strongPaper,
                                width, height, paperGap, scratch);
        if (strongPaper != gray)
            faintAccents.addAll(shadedAccentGlyphs(gray, strongPaper, width, height, scratch));
        List<Glyph> softFaintAccents = softMarks.accents;
        faintAccents.addAll(softFaintAccents);
        List<Glyph> originalGlyphs = List.copyOf(glyphs);
        List<Glyph> paperCandidates =
                strongPaper == gray
                        ? new ArrayList<>()
                        : paperGlyphs(gray, strongPaper, width, height, scratch);
        paperCandidates.addAll(softMarks.peaks);
        var paperMembership = java.util.Set.copyOf(paperCandidates);
        glyphs.addAll(paperCandidates);
        List<Glyph> candidates = new ArrayList<>(faintAccents), claimedAccents = new ArrayList<>();
        candidates.addAll(glyphs);
        int fringeStart = candidates.size();
        if (raw)
            candidates.addAll(
                    closedDotFringes(originalGlyphs, joinedOwners, notes, gray, width, height));
        if (raw && annotationGray != null && annotationGray != gray)
            for (int index = 0; index < notes.size(); index++) {
                Glyph dot = dotAboveInternalRule(notes.get(index), labels, gray, annotationGray, width, height);
                if (dot != null) {
                    candidates.add(dot);
                    joinedOwners.put(dot, index);
                }
            }
        if (raw)
            for (int index = 0; index < notes.size(); index++) {
                Glyph dot = dotAboveJoinedBottomRule(notes.get(index), notes, gray, width, height);
                if (dot != null) {
                    candidates.add(dot);
                    joinedOwners.put(dot, index);
                }
            }
        List<Glyph> printedClaims = new ArrayList<>();
        CompoundClaims compoundClaims = new CompoundClaims(notes.size());
        // A peak-shaped first letter needs word context on its right as well.
        // Build mirrored context only when an angular shape needs it.
        var reflectedGlyphs = new ReflectedGlyphs(glyphs);
        var originalReflected = paperCandidates.isEmpty()
                ? reflectedGlyphs : new ReflectedGlyphs(originalGlyphs);
        int[] legacyResult = null;
        DetachedCaretBodies.Page caretPage =
                raw
                        ? new DetachedCaretBodies.Page(
                                gray,
                                labels,
                                width,
                                height,
                                notes,
                                producerLimit,
                                admissionLimit,
                                storageLimit)
                        : null;
        CaretAccepted acceptedCaretBodies = CaretAccepted.create(caretPage);
        CaretPass caret = null;
        try {
            for (int pass = 0; pass < 2; pass++) {
                if (pass == 1) {
                    legacyResult = result;
                    if (!raw) break;

                    caret =
                            caretPass(
                                    caretPage,
                                    originalGlyphs,
                                    joinedOwners,
                                    notes,
                                    legacyResult,
                                    labels,
                                    width,
                                    height,
                                    evidence,
                                    current);
                    candidates = caret.glyphs;
                    if (candidates.isEmpty()) break;
                    if (acceptedCaretBodies == null) caretPage.refuse();
                    List<Glyph> legacyCaretPriority = acceptedCaretBodies.snapshot();
                    caretPage.a(64L + 16L * notes.size(), 16L * notes.size() + 2048);
                    caretPage.a(
                            16L * (claimedAccents.size() + legacyCaretPriority.size()) + 64,
                            16L * (claimedAccents.size() + legacyCaretPriority.size()) + 256);
                    result = new int[notes.size()];
                    compoundClaims = new CompoundClaims(notes.size());
                    claimedAccents = new ArrayList<>(claimedAccents);
                    printedClaims = new ArrayList<>(legacyCaretPriority);
                }
                for (int glyphIndex = 0; glyphIndex < candidates.size(); glyphIndex++) {
                    boolean closedDotFringe = pass == 0 && glyphIndex >= fringeStart;
                    Glyph glyph = candidates.get(glyphIndex);
                    boolean paperCandidate = pass == 0 && paperMembership.contains(glyph);
                    if (pass == 1) {
                        caretPage.a(64, 128);
                        DetachedCaretCosts.admissionGlyph(
                                caretPage,
                                caretCostInk(glyph),
                                caret.context,
                                caret.notes,
                                width,
                                height,
                                evidence != null && caret.far.containsKey(glyph));
                    }
                    List<Glyph> context =
                            paperCandidate
                                    ? glyphs
                                    : originalGlyphs;
                    ReflectedGlyphs reflectedContext =
                            paperCandidate
                                    ? reflectedGlyphs
                                    : originalReflected;
                    // A clearer subset cannot add a second meaning to an already accepted printed
                    // body.
                    if (pass == 1) prepayCaretOverlap(caretPage, glyph, printedClaims);
                    if ((pass == 1 || paperCandidate)
                            && overlapsPrintedClaim(glyph, printedClaims)) continue;
                    // A dark arm belongs to the recovered complete mark, not a separate dash.
                    boolean fragment = false;
                    for (Glyph accent : claimedAccents) {
                        if (accent == glyph
                                || glyph.left < accent.left
                                || glyph.right > accent.right
                                || glyph.top < accent.top
                                || glyph.bottom > accent.bottom) continue;
                        for (int pixel : accent.pixels)
                            if (pixel == glyph.pixels[0]) {
                                fragment = true;
                                break;
                            }
                        if (fragment) break;
                    }
                    if (fragment) continue;
                    // Semantic notation normally vetoes an articulation. A raw isolated
                    // dot may have been mislabeled as a head and rejected by the pitch
                    // reader; it can still be staccato if it is not an accepted head.
                    boolean semanticNotation = mostlyNotation(glyph, labels);
                    Glyph printedCore = null;
                    boolean coreMeasured = !raw;
                    float glyphX = glyph.x(), glyphY = glyph.y();
                    float glyphWidth = glyph.right - glyph.left + 1;
                    float glyphHeight = glyph.bottom - glyph.top + 1;
                    boolean faint = pass == 0 && faintAccents.contains(glyph);
                    boolean softFaint = faint && softFaintAccents.contains(glyph);
                    // Contrast belongs to the glyph, not the candidate note.
                    int bodyContrast = -1;
                    int best = -1, mark = 0;
                    int physicalAccentOwner = Integer.MIN_VALUE;
                    double distance = Double.MAX_VALUE;
                    Integer joinedOwner = joinedOwners.get(glyph);
                    boolean completeRawBody =
                            pass == 0
                                    && raw
                                    && joinedOwner == null
                                    && glyphIndex >= faintAccents.size()
                                    && glyphIndex < faintAccents.size() + originalGlyphs.size();
                    int firstNote = joinedOwner == null ? 0 : joinedOwner;
                    int lastNote = joinedOwner == null ? notes.size() - 1 : joinedOwner;
                    for (int n = firstNote; n >= 0 && n < notes.size() && n <= lastNote; n++) {
                        Anchor note = notes.get(n);
                        float dx = Math.abs(glyphX - note.x) / note.gap,
                                dy = Math.abs(glyphY - note.y) / note.gap;
                        if (dx > .7f || dy < .7f || dy > 8f) continue;
                        if (closedDotFringe && dy > 3f) continue;
                        if (faint
                                && (glyphWidth < note.gap * .75f
                                        || glyphWidth > note.gap * (softFaint ? 2.6f : 2.1f) + 1
                                        || glyphHeight < note.gap * .35f
                                        || glyphHeight > note.gap * (softFaint ? 1.65f : 1.25f)))
                            continue;
                        int candidate =
                                (faint || provedJoinedAccents.contains(glyph))
                                        ? NoteArticulation.ACCENT
                                        : classify(glyph, width, note.gap, glyph.y() < note.y);
                        if (candidate == 0)
                            candidate = roundedAngular(glyph, width, note.gap, glyph.y() < note.y);
                        if (candidate == NoteArticulation.MARCATO
                                && interiorCrossbar(glyph, width, .45f)) continue;
                        // A faint rounded dash needs nearby note ownership, not a lyric
                        // extender several spaces beyond the staff.
                        if (candidate == 0 && dy <= 3f && roundedTenuto(glyph, width, note.gap))
                            candidate = NoteArticulation.TENUTO;
                        // Apply the existing compact raster law to the complete raw body before
                        // dark-core extraction can discard its literal antialiased boundary cells.
                        // These upper bounds only skip bodies that cannot be staccato under that
                        // law.
                        if (candidate == 0
                                && completeRawBody
                                && glyphWidth <= note.gap * .62f
                                && glyphHeight <= note.gap * .62f
                                && (rasterCoreMark(glyph, width, note.gap) == NoteArticulation.STACCATO
                                        || dx <= .20f && dy <= 3f && annotationGray != gray
                                                && roundedStaccatoBody(glyph, note.gap,
                                                        annotationGray, width, height)))
                            candidate = NoteArticulation.STACCATO;
                        if (candidate == 0 && completeRawBody && dx <= .18f && dy <= 1.65f
                                && gray != annotationGray
                                && pairedNarrowStaccato(glyph, note, labels, gray, annotationGray, width, height))
                            candidate = NoteArticulation.STACCATO;
                        boolean compactLedgerDot = (candidate == 0 || candidate == NoteArticulation.STACCATO)
                                && completeRawBody && dy <= 1.55f && dx <= .42f
                                && pairedCompactLedgerDot(glyph, note, labels, gray, annotationGray, width, height);
                        if (compactLedgerDot || closedDotFringe) candidate = NoteArticulation.STACCATO;
                        // A blurred detached body must prove its existing shape again on dark ink.
                        // Keep all ownership, semantic notation, word, staff and dot guards below.
                        boolean recoveredCore = false;
                        if (candidate == 0 && !coreMeasured) {
                            printedCore = printedCore(glyph, gray, width, height);
                            coreMeasured = true;
                        }
                        if (candidate == 0 && printedCore != null) {
                            candidate = classify(printedCore, width, note.gap, glyph.y() < note.y);
                            if (candidate == 0)
                                candidate =
                                        roundedAngular(
                                                printedCore, width, note.gap, glyph.y() < note.y);
                            if (candidate == 0) {
                                int raster = rasterCoreMark(printedCore, width, note.gap);
                                // Horizontal recovery still needs close note ownership, not a lyric
                                // extender.
                                if (raster != NoteArticulation.TENUTO || dy <= 3f)
                                    candidate = raster;
                            }
                            if (candidate == NoteArticulation.MARCATO
                                    && (interiorCrossbar(printedCore, width, .45f)
                                            || interiorCrossbar(glyph, width, .45f))) candidate = 0;
                            recoveredCore = candidate != 0;
                        }
                        if (candidate == 0 && completeRawBody && dx <= .20f && dy <= 1.25f
                                && compactDotUnderAccent(glyph, note, originalGlyphs, claimedAccents,
                                        gray, sourceGray, width))
                            candidate = NoteArticulation.STACCATO;
                        if (raw && dy > 2.5f && sourceGray != gray
                                && (candidate == NoteArticulation.STACCATO
                                        || candidate == NoteArticulation.STACCATISSIMO
                                        || candidate == NoteArticulation.TENUTO)
                                && !sourceInkMatchesNearbyNotation(glyph, note, sourceGray, width, height))
                            continue;
                        if (pass == 1
                                && (candidate != NoteArticulation.MARCATO || glyph.y() >= note.y))
                            continue;
                        if (raw
                                && candidate != 0
                                && detachedThreeOwns(glyph, originalGlyphs, width, note.gap))
                            continue;
                        if (raw
                                && candidate != 0
                                && glyph.y() < note.y
                                && completeBowOwns(glyph, gray, width, height, note.gap)) continue;
                        if (raw && !faint && candidate != 0) {
                            if (bodyContrast < 0)
                                bodyContrast =
                                        printedBodyContrast(glyph, gray, width, height) ? 1 : 0;
                            if (bodyContrast == 0) continue;
                        }
                        if (raw
                                && candidate == NoteArticulation.TENUTO
                                && (recoveredCore || paperCandidate)
                                && continuedPrintedCurve(
                                        recoveredCore ? printedCore : glyph,
                                        gray,
                                        labels,
                                        width,
                                        height,
                                        note.gap)) continue;
                        if (raw
                                && candidate == NoteArticulation.STACCATISSIMO
                                && descenderWord(glyph, context, labels, note.gap)) continue;
                        if (recoveredCore
                                && candidate == NoteArticulation.STACCATISSIMO
                                && embeddedFragmentWord(glyph, context, labels, note.gap)) continue;
                        if (raw && candidate == NoteArticulation.ACCENT) {
                            if (physicalAccentOwner == Integer.MIN_VALUE) {
                                if (accentFrames == null) accentFrames = physicalAccentFrames(notes);
                                physicalAccentOwner =
                                        physicalStaffAccentOwner(glyph, notes, accentFrames, gray, width, height);
                            }
                            if (physicalAccentOwner >= 0
                                    && note.staff != notes.get(physicalAccentOwner).staff) continue;
                        }
                        boolean staffOwnedAccent =
                                candidate == NoteArticulation.ACCENT
                                        && physicalAccentOwner >= 0
                                        && note.staff == notes.get(physicalAccentOwner).staff;
                        boolean stemOwnedDot =
                                raw
                                        && candidate == NoteArticulation.STACCATO
                                        && dy > 5.5f
                                        && longStemDot(glyph, note, gray, width, height);
                        boolean stemOwnedMarcato =
                                raw
                                        && candidate == NoteArticulation.MARCATO
                                        && dy > 6f
                                        && (pass == 1
                                                        && evidence != null
                                                        && caret.far.containsKey(glyph)
                                                ? evidence.proves(
                                                        n,
                                                        note,
                                                        glyph.left,
                                                        glyph.top,
                                                        glyph.right,
                                                        glyph.bottom)
                                                : beamOwnedMarcato(
                                                        glyph, note, gray, width, height));
                        if (candidate == 0
                                || dy > 6f
                                        && !stemOwnedDot
                                        && !stemOwnedMarcato
                                        && !staffOwnedAccent
                                || dy > 5.5f
                                        && candidate != NoteArticulation.MARCATO
                                        && !stemOwnedDot
                                        && !staffOwnedAccent) continue;
                        if (raw
                                && (candidate == NoteArticulation.TENUTO
                                        || candidate == NoteArticulation.STACCATO
                                        || candidate == NoteArticulation.STACCATISSIMO)
                                && directionText(glyph, context, note.gap, labels)) continue;
                        if (raw
                                && (candidate == NoteArticulation.MARCATO
                                        || candidate == NoteArticulation.STACCATISSIMO)
                                && (embeddedDirectionWord(glyph, context, note.gap, labels, width)
                                        || directionText(glyph, context, note.gap, labels)
                                        || directionText(
                                                new Glyph(
                                                        -glyph.right,
                                                        glyph.top,
                                                        -glyph.left,
                                                        glyph.bottom,
                                                        glyph.count,
                                                        glyph.pixels),
                                                reflectedContext.get(),
                                                note.gap,
                                                labels))) continue;
                        if (raw
                                && candidate == NoteArticulation.STACCATO
                                && (embeddedTextDot(glyph, context, note.gap, labels)
                                    || pairedItalicTextDot(glyph, context, note.gap, labels,
                                            gray, annotationGray, width, height))) continue;
                        if (raw && candidate == NoteArticulation.STACCATO
                                && PrintedFingeringDigits.ownsTwoTerminal(
                                        gray, width, height, note.x, note.y, note.gap,
                                        glyph.left, glyph.top, glyph.right, glyph.bottom)) continue;
                        if (raw
                                && paperCandidate
                                && candidate == NoteArticulation.STACCATO
                                && ShadedItalicFCap.proved(
                                        gray,
                                        labels,
                                        width,
                                        height,
                                        note.gap,
                                        glyph.left,
                                        glyph.top,
                                        glyph.right,
                                        glyph.bottom)) continue;
                        if (raw
                                && candidate == NoteArticulation.STACCATO
                                && initialsPunctuation(glyph, context, note.gap, labels)) continue;
                        if (raw
                                && candidate == NoteArticulation.TENUTO
                                && continuedDashRow(glyph, context, notes, note)) continue;
                        if (raw
                                && candidate == NoteArticulation.STACCATO
                                && endingNumberDot(
                                        glyph, context, note.gap, gray, labels, width, height))
                            continue;
                        if (semanticNotation
                                && (!raw
                                        || (candidate != NoteArticulation.STACCATO
                                                && (candidate != NoteArticulation.STACCATISSIMO
                                                        || !filledTaper(
                                                                glyph, width, glyph.y() < note.y)))
                                        || nearHead(glyph, notes))) continue;
                        if (raw
                                && semanticNotation
                                && candidate == NoteArticulation.STACCATISSIMO
                                && attachedMarkStem(glyph, note, gray, width, height)) continue;
                        if (raw
                                && semanticNotation
                                && candidate == NoteArticulation.STACCATO
                                && OmrScoreInterpreter.flagStemOwnsDot(
                                        labels,
                                        gray,
                                        width,
                                        height,
                                        note.x,
                                        note.y,
                                        note.gap,
                                        glyph.pixels)) continue;
                        if (raw && candidate == NoteArticulation.STACCATO
                                && (octaveDottedRun(annotationGray != null && annotationGray.length == gray.length
                                        ? annotationGray : gray, width, height, glyph, note.gap)
                                    || note.staffCount == 2 && note.staffIndex == 1
                                        && note.y - glyph.y() > note.gap * 1.8f
                                        && annotationGray != null && annotationGray.length == gray.length
                                        && inclinedOctaveDottedRun(gray, width, height, glyph, note.gap)
                                        && inclinedOctaveDottedRun(annotationGray, width, height, glyph, note.gap)))
                            continue;
                        if (raw && candidate == NoteArticulation.TENUTO) {
                            if (pairedEquationStroke(glyph, note, gray, width, height)) continue;
                            if (octaveDashInk == null) {
                                var frames =
                                        new java.util.LinkedHashMap<
                                                Integer, PlayingTechniqueDetector.Staff>();
                                boolean completeFrames = true;
                                for (Anchor a : notes) {
                                    if (!Float.isFinite(a.staffTop + a.staffBottom + a.gap)
                                            || a.gap <= 0
                                            || a.staffTop >= a.staffBottom
                                            || a.staffIndex < 0
                                            || a.staffCount <= a.staffIndex) {
                                        completeFrames = false;
                                        break;
                                    }
                                    var frame =
                                            new PlayingTechniqueDetector.Staff(
                                                    a.staffTop,
                                                    a.staffBottom,
                                                    a.gap,
                                                    a.staffIndex,
                                                    a.staffCount);
                                    var prior = frames.putIfAbsent(a.staff, frame);
                                    if (prior != null && !prior.equals(frame)) {
                                        completeFrames = false;
                                        break;
                                    }
                                }
                                octaveDashInk =
                                        completeFrames
                                                ? OctaveMarkDetector.printedDashInk(
                                                        annotationGray != null
                                                                        && annotationGray.length
                                                                                == gray.length
                                                                ? annotationGray
                                                                : gray,
                                                        width,
                                                        height,
                                                        new ArrayList<>(frames.values()))
                                                : new java.util.BitSet();
                            }
                            // Correction can darken a few edge pixels outside the original dash.
                            int fringe = annotationGray == gray ? 0 : glyph.count / 16;
                            for (int pixel : glyph.pixels)
                                if (!octaveDashInk.get(pixel) && --fringe < 0) break;
                            if (glyph.count > 0 && fringe >= 0) continue;
                        }
                        if (candidate == NoteArticulation.TENUTO && nearHead(glyph, notes))
                            continue;
                        if (raw
                                && candidate == NoteArticulation.TENUTO
                                && ShadedLedgerMarkOwnership.provedWhite(
                                        gray,
                                        width,
                                        height,
                                        note.x,
                                        note.y,
                                        note.gap,
                                        glyph.left,
                                        glyph.top,
                                        glyph.right,
                                        glyph.bottom)) continue;
                        if (raw
                                && paperCandidate
                                && candidate == NoteArticulation.TENUTO
                                && ShadedLedgerMarkOwnership.proved(
                                        gray,
                                        width,
                                        height,
                                        note.x,
                                        note.y,
                                        note.gap,
                                        glyph.left,
                                        glyph.top,
                                        glyph.right,
                                        glyph.bottom)) continue;
                        if (raw
                                && paperCandidate
                                && candidate == NoteArticulation.TENUTO
                                && TrackedLedgerMarkOwnership.proved(
                                        gray,
                                        width,
                                        height,
                                        note.x,
                                        note.y,
                                        note.gap,
                                        glyph.left,
                                        glyph.top,
                                        glyph.right,
                                        glyph.bottom,
                                        note.track)) continue;
                        if (candidate == NoteArticulation.TENUTO && ownedLedgerDash(note, glyph)) continue;
                        if (raw && candidate == NoteArticulation.TENUTO
                                && TrackedLedgerMarkOwnership.ownsInnerLedgerBelowStaff(gray, annotationGray, width, height,
                                        note.x, note.y, note.gap, glyph.left, glyph.top, glyph.right, glyph.bottom,
                                        note.track)) continue;
                        if (raw
                                && candidate == NoteArticulation.TENUTO
                                && (ledgerStackDash(glyph, note, gray, width, height)
                                        || compactLedgerStaff(glyph, note, gray, width, height)))
                            continue;
                        if (raw
                                && candidate == NoteArticulation.TENUTO
                                && completeRasterLedger(glyph, note, notes, gray, width, height))
                            continue;
                        if (raw
                                && candidate == NoteArticulation.TENUTO
                                && glyph.bottom - glyph.top + 1
                                        <= Math.max(2, Math.round(note.gap * .23f))
                                && ArticulationStaffRules.horizontalRuleInk(
                                        gray,
                                        width,
                                        height,
                                        Math.round(glyph.x()),
                                        Math.round(glyph.y()),
                                        note.gap,
                                        235,
                                        .50f)
                                && ArticulationStaffRules.contrastedHorizontalRule(
                                        gray,
                                        width,
                                        height,
                                        Math.round(glyph.x()),
                                        Math.round(glyph.y()),
                                        note.gap)
                                && !paperSeparatedTenuto(glyph, note, notes, gray, width, height))
                            continue;
                        if (candidate == NoteArticulation.STACCATO
                                && (durationDot(glyph, notes)
                                        || raw && augmentationDotAboveDifferentHead(
                                                glyph, note, labels, gray, annotationGray, width, height)
                                        || (raw
                                                && shelteredDot(
                                                        recoveredCore ? printedCore : glyph,
                                                        labels,
                                                        gray,
                                                        width,
                                                        height,
                                                        note.gap,
                                                        dy,
                                                        stemOwnedDot
                                                                || pairedTenuto(
                                                                        glyph, context, note,
                                                                        width),
                                                        closedDotFringe, compactLedgerDot)))) continue;
                        // A small off-axis dot beside a head is a duration dot, not staccato.
                        if (candidate == NoteArticulation.STACCATO
                                && (dx > .35f && !compactLedgerDot
                                        || raw && separatedOuterLedgerDot(
                                                glyph, note, gray, annotationGray, width, height)))
                            continue;
                        if (raw && !joinedOwners.containsKey(glyph))
                            compoundClaims.eligible(glyph, n, candidate, note, gray, width, height);
                        double score = dx * 3 + dy;
                        if (score < distance) {
                            distance = score;
                            best = n;
                            mark = candidate;
                        }
                    }
                    if (best < 0) continue;
                    if (pass == 1 && caret.blocked[best]) continue;
                    boolean ownedFar =
                            pass == 1 && evidence != null && caret.far.containsKey(glyph);
                    if (ownedFar
                            && (!evidence.sameAttack(best, caret.far.get(glyph))
                                    || !evidence.proves(
                                            best,
                                            notes.get(best),
                                            glyph.left,
                                            glyph.top,
                                            glyph.right,
                                            glyph.bottom))) continue;
                    if ((mark == NoteArticulation.STACCATO
                                    || mark == NoteArticulation.STACCATISSIMO
                                    || mark == NoteArticulation.TENUTO)
                            && ExpressiveWordBodyInk.owns(
                                    wordBodies, glyph.pixels, glyph.count, width)) continue;
                    if (ownedFar) evidence.claim(best);
                    if (faint) claimedAccents.add(glyph);
                    if (!paperCandidate) printedClaims.add(glyph);
                    if (pass == 0 && acceptedCaretBodies != null) acceptedCaretBodies.add(glyph);
                    compoundClaims.claim(glyph, best, mark);
                    Anchor owner = notes.get(best);
                    for (int n = 0; n < notes.size(); n++) {
                        Anchor note = notes.get(n);
                        if (note.staff == owner.staff
                                && Math.abs(note.x - owner.x) < owner.gap * .45f
                                && (mark != NoteArticulation.TENUTO || !ownedLedgerDash(note, glyph))
                                && (mark != NoteArticulation.STACCATO
                                        || !outwardDotOnIndependentVoice(owner, note, glyph.y(),
                                                annotationGray == null ? gray : annotationGray, width, height))) {
                            result[n] |= mark;
                            compoundClaims.assignment(n, mark);
                        }
                    }
                }
                if (pass == 0) {
                    if (raw) compoundClaims.resolve(result, notes, gray, width, height);
                    if (raw)
                        for (int i = 0; i < notes.size(); i++) {
                            Anchor note = notes.get(i);
                            if ((result[i] & NoteArticulation.ACCENT) == 0
                                    && ruleJoinedAccent(
                                            note,
                                            notes,
                                            originalGlyphs,
                                            labels,
                                            gray,
                                            width,
                                            height, scratch))
                                for (int j = 0; j < notes.size(); j++)
                                    if (notes.get(j).staff == note.staff
                                            && Math.abs(notes.get(j).x - note.x) < note.gap * .45f)
                                        result[j] |= NoteArticulation.ACCENT;
                            if ((result[i] & NoteArticulation.MARCATO) == 0
                                    && ruleJoinedMarcato(note, labels, gray, annotationGray, width, height, scratch))
                                for (int j = 0; j < notes.size(); j++)
                                    if (notes.get(j).staff == note.staff
                                            && Math.abs(notes.get(j).x - note.x) < note.gap * .45f)
                                        result[j] |= NoteArticulation.MARCATO;
                            if ((result[i] & NoteArticulation.STACCATISSIMO) == 0
                                    && ruleJoinedWedge(
                                            note,
                                            notes,
                                            originalGlyphs,
                                            gray,
                                            labels,
                                            width,
                                            height, scratch))
                                for (int j = 0; j < notes.size(); j++)
                                    if (notes.get(j).staff == note.staff
                                            && Math.abs(notes.get(j).x - note.x) < note.gap * .45f)
                                        result[j] |= NoteArticulation.STACCATISSIMO;
                            if ((result[i] & NoteArticulation.STACCATO) == 0
                                    && textJoinedDot(
                                            note, originalGlyphs, labels, gray, width, height))
                                for (int j = 0; j < notes.size(); j++)
                                    if (notes.get(j).staff == note.staff
                                            && Math.abs(notes.get(j).x - note.x) < note.gap * .45f)
                                        result[j] |= NoteArticulation.STACCATO;
                        }
                } else {
                    compoundClaims.resolve(result, notes, gray, width, height);
                    if (!caretPage.finish(gray, labels, width, height, notes)) {
                        if (evidence != null) evidence.discard();
                        return legacyResult;
                    }
                    for (int i = 0; i < result.length; i++)
                        if (!caret.blocked[i]) legacyResult[i] |= result[i];
                    result = legacyResult;
                }
            }
        } catch (DetachedCaretBodies.Refusal refusal) {
            if (evidence != null) evidence.discard();
            if (legacyResult == null) throw refusal;
            return legacyResult;
        }
        return result;
    }

    /** An outside dot belongs to its own stem when the other head has an opposing shaft. */
    private static boolean outwardDotOnIndependentVoice(
            Anchor owner, Anchor neighbor, float dotY, byte[] gray, int width, int height) {
        float separation = neighbor.y - owner.y;
        if (Math.abs(separation) < owner.gap * .65f || (dotY - owner.y) * separation >= 0)
            return false;
        int awayFromNeighbor = separation > 0 ? 1 : -1;
        return PrintedStemDirection.detect(gray, width, height, owner.x, owner.y, owner.gap) == awayFromNeighbor
                && PrintedStemDirection.detect(gray, width, height, neighbor.x, neighbor.y, neighbor.gap)
                        == -awayFromNeighbor;
    }

    /** Optional bookkeeping records actual accepted bodies without changing any legacy claims. */
    private static final class CaretAccepted {
        final DetachedCaretBodies.Page page;
        Glyph[] bodies = new Glyph[0];
        int count;

        private CaretAccepted(DetachedCaretBodies.Page page) {
            this.page = page;
        }

        static CaretAccepted create(DetachedCaretBodies.Page page) {
            if (page == null || page.failed) return null;
            try {
                page.p(64, 128);
                return new CaretAccepted(page);
            } catch (DetachedCaretBodies.Refusal refusal) {
                return null;
            }
        }

        void add(Glyph glyph) {
            if (page.failed) return;
            try {
                page.p(8, 0);
                if (count == bodies.length) {
                    long next = Math.max((long) count + 1, Math.max(8L, 2L * bodies.length));
                    if (next > Integer.MAX_VALUE) page.refuse();
                    page.p(2 * next + 2L * count + 64, 8 * next + 64);
                    bodies = Arrays.copyOf(bodies, (int) next);
                }
                bodies[count++] = glyph;
            } catch (DetachedCaretBodies.Refusal refusal) {
                bodies = null;
                count = 0;
            }
        }

        List<Glyph> snapshot() {
            page.p(2L * count + 64, 8L * count + 256);
            return java.util.Collections.unmodifiableList(
                    Arrays.asList(Arrays.copyOf(bodies, count)));
        }
    }

    private static void prepayCaretOverlap(
            DetachedCaretBodies.Page page, Glyph candidate, List<Glyph> claimed) {
        page.a(32L * claimed.size() + 64, 0);
        for (Glyph body : claimed) {
            if (candidate.right < body.left
                    || candidate.left > body.right
                    || candidate.bottom < body.top
                    || candidate.top > body.bottom) continue;
            page.a(
                    DetachedCaretCosts.sum(
                            64,
                            32L * candidate.count,
                            DetachedCaretCosts.mul(
                                    4, DetachedCaretCosts.mul(candidate.count, body.count))),
                    0);
        }
    }

    private record CaretPass(
            DetachedCaretBodies.Page page,
            List<Glyph> glyphs,
            boolean[] blocked,
            java.util.IdentityHashMap<Glyph, Integer> far,
            DetachedCaretCosts.Ink[] context,
            DetachedCaretCosts.Note[] notes) {}

    private static DetachedCaretCosts.Ink caretCostInk(Glyph g) {
        return new DetachedCaretCosts.Ink(g.left, g.top, g.right, g.bottom, g.count);
    }

    /** Optional eligibility, never a replacement for common classification or role guards. */
    private static int caretRawKind(
            Glyph g,
            int width,
            float gap,
            DetachedCaretBodies.Page page,
            boolean complete,
            int height) {
        page.p(64, 128);
        var cost = caretCostInk(g);
        DetachedCaretCosts.producer(page, DetachedCaretCosts.classify(cost));
        int kind = classify(g, width, gap, true);
        if (kind == 0) {
            page.p(64, 128);
            DetachedCaretCosts.producer(page, DetachedCaretCosts.rounded(cost));
            kind = roundedAngular(g, width, gap, true);
        }
        if (!complete) return kind; // Any old raw kind abstains; no unused contrast is evaluated.
        if (kind == NoteArticulation.MARCATO) {
            page.p(64, 128);
            DetachedCaretCosts.producer(page, DetachedCaretCosts.crossbar(cost));
            if (interiorCrossbar(g, width, .45f)) return 0;
        }
        if (kind != 0) {
            page.p(64, 128);
            DetachedCaretCosts.producer(page, DetachedCaretCosts.contrast(cost, width, height));
            if (!printedBodyContrast(g, page.raw, width, height)) return 0;
        }
        return kind;
    }

    private static int caretRoot(int[] roots, int n) {
        while (roots[n] != n) n = roots[n];
        return n;
    }

    private static CaretPass caretPass(
            DetachedCaretBodies.Page page,
            List<Glyph> originals,
            java.util.IdentityHashMap<Glyph, Integer> joined,
            List<Anchor> notes,
            int[] legacy,
            byte[] labels,
            int width,
            int height,
            PrintedBeamSource.CaretEvidence evidence,
            int[] current) {
        int N = notes.size(), G = originals.size();
        page.p(32L * (N + G) + 256, 128L * (N + G) + 2048);
        int[] roots = new int[N];
        boolean[] blocked = new boolean[N], marked = new boolean[N];
        Integer[] sorted = new Integer[N];
        float maxGap = 0;
        var noteCosts = new DetachedCaretCosts.Note[N];
        for (int i = 0; i < N; i++) {
            page.p(16, 0);
            Anchor n = notes.get(i);
            if (!Float.isFinite(n.x)
                    || !Float.isFinite(n.y)
                    || !Float.isFinite(n.gap)
                    || n.x < 0
                    || n.x >= width
                    || n.y < 0
                    || n.y >= height
                    || n.gap < 3
                    || n.gap > 64) page.refuse();
            roots[i] = i;
            sorted[i] = i;
            maxGap = Math.max(maxGap, n.gap);
            noteCosts[i] = new DetachedCaretCosts.Note(n.x, n.y, n.gap, n.staff);
        }
        // Transitive attack exclusion is conservative; every anchor remains an admission rival.
        for (int i = 0; i < N; i++)
            for (int j = i + 1; j < N; j++) {
                page.p(8, 0);
                Anchor a = notes.get(i), b = notes.get(j);
                if (a.staff == b.staff && Math.abs(a.x - b.x) < Math.max(a.gap, b.gap) * .45f) {
                    page.p(4L * N + 8, 0);
                    int x = caretRoot(roots, i), y = caretRoot(roots, j);
                    roots[y] = x;
                }
            }
        page.p(4L * N * N + 16L * N, 0);
        for (int i = 0; i < N; i++)
            if ((legacy[i] | (current == null ? 0 : current[i])) != 0)
                marked[caretRoot(roots, i)] = true;
        for (int i = 0; i < N; i++) blocked[i] = marked[caretRoot(roots, i)];
        java.util.Arrays.sort(
                sorted,
                (a, b) -> {
                    page.p(4, 0);
                    return Float.compare(notes.get(a).x, notes.get(b).x);
                });
        var context = new DetachedCaretCosts.Ink[G];
        for (int i = 0; i < G; i++) {
            page.p(8, 0);
            context[i] = caretCostInk(originals.get(i));
        }
        float[] gaps = new float[N];
        boolean[] empty = new boolean[N];
        int[] kinds = new int[N];
        List<Glyph> out = new ArrayList<>();
        var farBodies = new java.util.IdentityHashMap<Glyph, Integer>();
        for (Glyph seed : originals) {
            page.p(16, 0);
            if (joined.containsKey(seed) || seed.count < 3) continue;
            int notation = 0;
            boolean allRaw = true;
            for (int p : seed.pixels) {
                page.p(8, 0);
                if (p < 0 || p >= page.raw.length) page.refuse();
                if ((page.raw[p] & 255) >= 155) allRaw = false;
                byte label = labels[p];
                if (label == OmrMeasurePostProcessor.NOTEHEAD
                        || label == OmrMeasurePostProcessor.STEM_OR_REST
                        || label == OmrMeasurePostProcessor.CLEF_OR_KEY
                        || label == OmrMeasurePostProcessor.STAFF) notation++;
            }
            if (!allRaw || notation > seed.count * .25f) continue;
            float sx = seed.x(), sy = seed.y();
            int low = 0, hi = N;
            while (low < hi) {
                page.p(8, 0);
                int mid = (low + hi) >>> 1;
                if (notes.get(sorted[mid]).x < sx - .7f * maxGap) low = mid + 1;
                else hi = mid;
            }
            int groups = 0;
            for (int k = low; k < N; k++) {
                page.p(16, 0);
                int index = sorted[k];
                Anchor n = notes.get(index);
                if (n.x > sx + .7f * maxGap) break;
                float dy = (n.y - sy) / n.gap;
                if (dy < .7f
                        || dy > 8
                        || Math.abs(sx - n.x) > .7f * n.gap
                        || seed.right - seed.left + 1 > 2.1f * n.gap + 1
                        || seed.bottom - seed.top + 1 > 1.7f * n.gap) continue;
                int group = 0;
                while (group < groups) {
                    page.p(4, 0);
                    if (Float.floatToIntBits(gaps[group]) == Float.floatToIntBits(n.gap)) break;
                    group++;
                }
                if (group == groups) {
                    gaps[group] = n.gap;
                    empty[group] = false;
                    kinds[group] = caretRawKind(seed, width, n.gap, page, false, height);
                    groups++;
                }
                if (!blocked[index]) empty[group] = true;
            }
            for (int group = 0; group < groups; group++) {
                page.p(8, 0);
                boolean originalMarcato =
                        evidence != null && kinds[group] == NoteArticulation.MARCATO;
                if (!empty[group] || kinds[group] != 0 && !originalMarcato) continue;
                var body = page.grow(seed.pixels[0], gaps[group]);
                if (body == null
                        || body.pixels().length < seed.count
                        || body.pixels().length == seed.count && !originalMarcato) continue;
                float x = (body.left() + body.right()) * .5f,
                        y = (body.top() + body.bottom()) * .5f;
                boolean far = false;
                for (Anchor rival : notes) {
                    page.p(8, 0);
                    float dy = (rival.y - y) / rival.gap;
                    if (Math.abs(x - rival.x) <= rival.gap * .7f && dy > 6 && dy <= 8) far = true;
                }
                if (far && evidence == null) continue; // Old whole-body refusal remains unchanged.
                if (originalMarcato && !far) continue;
                page.p(8L * body.pixels().length + 64, 128);
                int semantic = 0;
                for (int p : body.pixels()) {
                    byte label = labels[p];
                    if (label == OmrMeasurePostProcessor.NOTEHEAD
                            || label == OmrMeasurePostProcessor.STEM_OR_REST
                            || label == OmrMeasurePostProcessor.CLEF_OR_KEY
                            || label == OmrMeasurePostProcessor.STAFF) semantic++;
                }
                if (semantic > body.pixels().length * .25f) continue;
                Glyph glyph =
                        new Glyph(
                                body.left(),
                                body.top(),
                                body.right(),
                                body.bottom(),
                                body.pixels().length,
                                body.pixels());
                if (caretRawKind(glyph, width, gaps[group], page, true, height)
                        != NoteArticulation.MARCATO) continue;
                int farOwner = -1;
                if (far) {
                    if (!evidence.take(16L * notes.size() + 64, 0)) continue;
                    boolean valid = true;
                    int firstOwner = -1;
                    for (int i = 0; i < notes.size(); i++) {
                        var rival = notes.get(i);
                        float dy = (rival.y - y) / rival.gap;
                        if (Math.abs(x - rival.x) > rival.gap * .7f || dy <= 6 || dy > 8) continue;
                        if (!evidence.proves(
                                        i, rival, glyph.left, glyph.top, glyph.right, glyph.bottom)
                                || firstOwner >= 0 && !evidence.sameAttack(firstOwner, i))
                            valid = false;
                        if (firstOwner < 0) firstOwner = i;
                    }
                    if (!valid) continue;
                    farOwner = firstOwner;
                }
                page.p(
                        DetachedCaretCosts.sum(
                                64,
                                DetachedCaretCosts.mul(
                                        4, DetachedCaretCosts.mul(glyph.count, glyph.count))),
                        4L * glyph.count + 64);
                Arrays.sort(glyph.pixels);
                boolean duplicate = false;
                for (Glyph other : out) {
                    page.p(8L + 4L * glyph.count, 0);
                    if (other.left == glyph.left
                            && other.top == glyph.top
                            && other.right == glyph.right
                            && other.bottom == glyph.bottom
                            && Arrays.equals(other.pixels, glyph.pixels)) {
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate) {
                    page.p(64, 128);
                    out.add(glyph);
                    if (far) {
                        page.p(64, 128);
                        farBodies.put(glyph, farOwner);
                    }
                }
            }
        }
        page.p(64, 128);
        return new CaretPass(page, out, blocked, farBodies, context, noteCosts);
    }

    /** A contrast subset cannot turn ink from a complete printed three into an accent. */
    private static boolean detachedThreeOwns(
            Glyph glyph, List<Glyph> originals, int width, float gap) {
        if (TupletNumeralBeamBand.detachedThree(
                glyph.pixels, width, glyph.left, glyph.top, glyph.right, glyph.bottom, gap))
            return true;
        for (Glyph parent : originals) {
            int pw = parent.right - parent.left + 1, ph = parent.bottom - parent.top + 1;
            if (pw < gap * .35f
                    || pw > gap * 1.6f
                    || ph < gap * .7f
                    || ph > gap * 2.2f
                    || parent.left - gap * .5f > glyph.left
                    || parent.right < glyph.right
                    || parent.top - 1 > glyph.top
                    || parent.bottom + 1 < glyph.bottom) continue;
            // Engraved threes may print their two left terminals as separate islands.
            // Only small islands inside the body's vertical extent may join that body.
            List<Glyph> parts = new ArrayList<>();
            parts.add(parent);
            int left = parent.left, top = parent.top, bottom = parent.bottom, count = parent.count;
            for (Glyph part : originals) {
                if (part == parent
                        || part.left < parent.left - gap * .5f
                        || part.right > parent.right
                        || part.right > parent.left + pw * .55f
                        || part.top < parent.top - 1
                        || part.bottom > parent.bottom + 1
                        || part.right - part.left + 1 > gap * .6f
                        || part.bottom - part.top + 1 > ph * .5f) continue;
                parts.add(part);
                left = Math.min(left, part.left);
                top = Math.min(top, part.top);
                bottom = Math.max(bottom, part.bottom);
                count += part.count;
            }
            int[] owned = new int[count];
            int used = 0;
            for (Glyph part : parts) {
                System.arraycopy(part.pixels, 0, owned, used, part.count);
                used += part.count;
            }
            if (!TupletNumeralBeamBand.detachedThree(
                    owned, width, left, top, parent.right, bottom, gap)) continue;
            Arrays.sort(owned);
            boolean subset = true;
            for (int pixel : glyph.pixels)
                if (Arrays.binarySearch(owned, pixel) < 0) {
                    subset = false;
                    break;
                }
            if (subset) return true;
        }
        return false;
    }

    /** A filled wedge can meet a staff rule at its pointed end. */
    private static boolean ruleJoinedWedge(
            Anchor note,
            List<Anchor> notes,
            List<Glyph> glyphs,
            byte[] gray,
            byte[] labels,
            int width,
            int height,
            GlyphFloodScratch scratch) {
        float gap = note.gap;
        if (!Float.isFinite(gap)
                || gap < 6
                || gap > Math.min(width, height)
                || !Float.isFinite(note.x)
                || !Float.isFinite(note.y)
                || note.x < 0
                || note.x >= width
                || note.y < 0
                || note.y >= height) return false;
        int left = Math.max(0, Math.round(note.x - gap * 1.2f));
        int right = Math.min(width - 1, Math.round(note.x + gap * 1.2f));
        for (int direction : new int[] {-1, 1}) {
            int top = Math.max(0, Math.round(note.y + (direction < 0 ? -5.5f : .7f) * gap));
            int bottom =
                    Math.min(height - 1, Math.round(note.y + (direction < 0 ? -.7f : 5.5f) * gap));
            int w = right - left + 1, h = bottom - top + 1;
            if (w < 3 || h < 3) continue;
            boolean[] rules = new boolean[h];
            int firstRule = h, lastRule = -1;
            for (int y = top; y <= bottom; y++) {
                rules[y - top] =
                        ArticulationStaffRules.thinIndependentRule(gray, width, height, Math.round(note.x), y, gap);
                if (rules[y - top]) {
                    firstRule = Math.min(firstRule, y - top);
                    lastRule = y - top;
                }
            }
            if (lastRule < 0) continue;
            // A component on the far side of the last eligible rule cannot touch a rule at its tip.
            int firstRow = direction < 0 ? 0 : firstRule + 1;
            int endRow = direction < 0 ? lastRule : h;
            if (endRow <= firstRow) continue;
            int cropSize = w * h;
            boolean[] seen = scratch.clearSeen(cropSize);
            int[] queue = scratch.reserve(cropSize);
            for (int origin = firstRow * w; origin < endRow * w; origin++) {
                int oy = origin / w;
                int tipRow = oy - direction;
                if (tipRow < 0 || tipRow >= h || !rules[tipRow]) {
                    origin = (oy + 1) * w - 1;
                    continue;
                }
                int ox = origin - oy * w;
                if (seen[origin]
                        || rules[oy]
                        || (gray[(top + oy) * width + left + ox] & 255) >= 155) continue;
                int size = 1, take = 0;
                queue[0] = origin;
                seen[origin] = true;
                int gx0 = width, gx1 = 0, gy0 = height, gy1 = 0;
                boolean clipped = false;
                while (take < size) {
                    int at = queue[take++], x = at % w, y = at / w;
                    clipped |= x == 0 || x == w - 1 || y == 0 || y == h - 1;
                    gx0 = Math.min(gx0, left + x);
                    gx1 = Math.max(gx1, left + x);
                    gy0 = Math.min(gy0, top + y);
                    gy1 = Math.max(gy1, top + y);
                    for (int dy = -1; dy <= 1; dy++)
                        for (int dx = -1; dx <= 1; dx++) {
                            int nx = x + dx, ny = y + dy;
                            if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue;
                            int next = ny * w + nx;
                            if (!seen[next]
                                    && !rules[ny]
                                    && (gray[(top + ny) * width + left + nx] & 255) < 155) {
                                seen[next] = true;
                                queue[size++] = next;
                            }
                        }
                }
                // Only the tip may be trimmed. A beam or a sliced oval must not
                // acquire a wedge simply because it intersects a horizontal line.
                int tip = direction < 0 ? gy1 + 1 : gy0 - 1;
                if (clipped || size < 3 || tip < top || tip > bottom || !rules[tip - top]) continue;
                // A curved eighth-note flag can leave a triangular fragment
                // after its staff stripe is removed. A wedge ends at the rule;
                // it has no ink continuing through that rule toward the head.
                int beyond = tip;
                while (beyond >= top && beyond <= bottom && rules[beyond - top])
                    beyond -= direction;
                boolean continues = beyond < top || beyond > bottom;
                if (!continues)
                    for (int x = Math.max(0, gx0 - 1); !continues && x <= Math.min(width - 1, gx1 + 1); x++)
                        continues = (gray[beyond * width + x] & 255) < 155;
                if (continues) continue;
                // A flag can be sliced at both ends by two independent rules.
                // The broad face of a real wedge may overlap the second rule,
                // but it must end there: retain the same paper test on that side.
                int opposite = direction < 0 ? gy0 - 1 : gy1 + 1;
                if (opposite >= top && opposite <= bottom && rules[opposite - top]) {
                    while (opposite >= top && opposite <= bottom && rules[opposite - top])
                        opposite += direction;
                    boolean broadContinues = opposite < top || opposite > bottom;
                    if (!broadContinues)
                        for (int x = Math.max(0, gx0 - 1); !broadContinues && x <= Math.min(width - 1, gx1 + 1); x++)
                            broadContinues = (gray[opposite * width + x] & 255) < 155;
                    if (broadContinues) continue;
                }
                if (Math.abs((gx0 + gx1) * .5f - note.x) > gap * .7f) continue;
                int[] pixels = new int[size];
                for (int i = 0; i < size; i++)
                    pixels[i] = (top + queue[i] / w) * width + left + queue[i] % w;
                Glyph glyph = new Glyph(gx0, gy0, gx1, gy1, size, pixels);
                if (nearHead(glyph, notes)
                        || classify(glyph, width, gap, direction < 0)
                                != NoteArticulation.STACCATISSIMO
                        || !filledTaper(glyph, width, direction < 0)
                        || directionText(glyph, glyphs, gap, labels)) continue;
                return true;
            }
        }
        return false;
    }

    /** Recover an upward angular mark joined to independently long, thin staff rules. */
    private static boolean ruleJoinedMarcato(
            Anchor note, byte[] labels, byte[] gray, byte[] annotationGray, int width, int height,
            GlyphFloodScratch scratch) {
        float gap = note.gap;
        if (!Float.isFinite(gap)
                || !Float.isFinite(note.x)
                || !Float.isFinite(note.y)
                || gap < 6
                || gap > Math.min(width, height)
                || note.x < 0
                || note.x >= width
                || note.y < 0
                || note.y >= height) return false;
        int left = Math.max(0, Math.round(note.x - gap * 4)),
                right = Math.min(width - 1, Math.round(note.x + gap * 4));
        int top = Math.max(0, Math.round(note.y - gap * 8)),
                bottom = Math.min(height - 1, Math.round(note.y - gap * .7f));
        int w = right - left + 1, h = bottom - top + 1;
        if (w < 3 || h < 3) return false;
        boolean[] rules = new boolean[h];
        byte[][] thinSides = new byte[2][h];
        boolean any = false;
        int centerX = Math.round(note.x);
        for (int y = top; y <= bottom; y++) {
            rules[y - top] = ArticulationStaffRules.thinIndependentRule(gray, width, height, centerX, y, gap, thinSides, top);
            if (!rules[y - top])
                rules[y - top] = ArticulationStaffRules.occludedStaffRule(gray, width, height, centerX, y, gap);
            any |= rules[y - top];
        }
        if (!any) return false;
        int cropSize = w * h;
        boolean[] seen = null;
        int[] queue = null;
        byte[][] bridgeInk = null;
        List<Glyph> fragments = new ArrayList<>(), marks = new ArrayList<>();
        int maxBridgeDistance = (int) Math.ceil(gap * .25f) + 1;
        int[] bridgeAbove = new int[h], bridgeBelow = new int[h];
        boolean[] besideRule = new boolean[h];
        int[] rasterRows = new int[h];
        for (int y = 0, offset = top * width + left; y < h; y++, offset += width)
            rasterRows[y] = offset;
        for (int row = 0; row < h; ) {
            if (!rules[row]) {
                row++;
                continue;
            }
            int start = row++;
            while (row < h && rules[row]) row++;
            if (start > 0) besideRule[start - 1] = true;
            if (row < h) besideRule[row] = true;
            int distance = row - start + 1;
            if (start > 0 && row < h && distance <= maxBridgeDistance) {
                bridgeBelow[start - 1] = distance;
                bridgeAbove[row] = distance;
            }
        }
        for (int origin = 0, oy = 0, ox = 0, rasterRow = top * width + left;
                origin < cropSize; origin++, ox++) {
            if (ox == w) {
                ox = 0;
                oy++;
                rasterRow += width;
            }
            if (rules[oy]) {
                origin += w - 1;
                ox = w - 1;
                continue;
            }
            if ((gray[rasterRow + ox] & 255) >= 155 || (seen != null && seen[origin])) continue;
            if (seen == null) {
                seen = scratch.clearSeen(cropSize);
                queue = scratch.queue;
            }
            seen[origin] = true;
            int size = 1, take = 0;
            queue[0] = origin;
            boolean clipped = false, joined = false;
            int gx0 = left + ox, gx1 = gx0, gy1 = top + oy, notation = 0;
            while (take < size) {
                int at = queue[take++], y = at / w, x = at - y * w;
                if (!clipped) {
                    clipped = x == 0 || x == w - 1 || y == 0 || y == h - 1;
                    if (!clipped) {
                        gx0 = Math.min(gx0, left + x);
                        gx1 = Math.max(gx1, left + x);
                        gy1 = Math.max(gy1, top + y);
                        byte label = labels[rasterRows[y] + x];
                        if (label == OmrMeasurePostProcessor.NOTEHEAD
                                || label == OmrMeasurePostProcessor.STEM_OR_REST
                                || label == OmrMeasurePostProcessor.CLEF_OR_KEY) notation++;
                    }
                }
                int firstX = Math.max(0, x - 1), lastX = Math.min(w - 1, x + 1);
                int lastY = Math.min(h - 1, y + 1);
                for (int ny = Math.max(0, y - 1); ny <= lastY; ny++) {
                    if (rules[ny]) continue;
                    int next = ny * w + firstX;
                    int raster = rasterRows[ny] + firstX;
                    for (int nx = firstX; nx <= lastX; nx++, next++, raster++) {
                        if (seen[next]) continue;
                        seen[next] = true;
                        if ((gray[raster] & 255) >= 155) continue;
                        if (size == queue.length) queue = scratch.grow(size);
                        queue[size++] = next;
                    }
                }
                if (!besideRule[y]) continue;
                for (int direction = -1; direction <= 1; direction += 2) {
                    int ny = y + direction;
                    // A caret foot can end on a rule, without continuing through it.
                    if (!clipped && !joined
                            && ny >= 0
                            && ny < h
                            && rules[ny]
                            && (gray[rasterRows[ny] + x] & 255) < 155) joined = true;
                    int distance = direction < 0 ? bridgeAbove[y] : bridgeBelow[y];
                    if (distance == 0) continue;
                    ny = y + direction * distance;
                    if (bridgeInk == null) bridgeInk = new byte[h][];
                    byte[] inkRow = bridgeInk[ny];
                    if (inkRow == null) bridgeInk[ny] = inkRow = new byte[w];
                    int bridgeEnd = Math.min(w - 1, x + distance);
                    int firstBridgeX = Math.max(0, x - distance);
                    int next = ny * w + firstBridgeX;
                    int raster = rasterRows[ny] + firstBridgeX;
                    for (int nx = firstBridgeX; nx <= bridgeEnd; nx++, next++, raster++) {
                        byte ink = inkRow[nx];
                        if (ink == 0) {
                            // Keep a beam on the far side of a staff stripe out of the caret.
                            boolean eligible = (gray[raster] & 255) < 155
                                    && !ArticulationStaffRules.longHorizontalBody(gray, width, height, left + nx, top + ny, gap);
                            ink = eligible ? (byte) 1 : (byte) -1;
                            inkRow[nx] = ink;
                        }
                        if (ink < 0) continue;
                        joined = true;
                        if (!seen[next]) {
                            seen[next] = true;
                            if (size == queue.length) queue = scratch.grow(size);
                            queue[size++] = next;
                        }
                    }
                }
            }
            if (clipped) continue;
            float gw = gx1 - gx0 + 1, gh = gy1 - (top + oy) + 1;
            if (notation > size * .25f || gw > gap * 3f || gh > gap * 2.2f) continue;
            int[] pixels = new int[size];
            for (int i = 0; i < size; i++) {
                int local = queue[i], row = local / w;
                pixels[i] = rasterRows[row] + local - row * w;
            }
            Glyph glyph = new Glyph(gx0, top + oy, gx1, gy1, size, pixels);
            fragments.add(glyph);
            if (joined
                    && Math.abs(glyph.x() - note.x) <= gap * .7f
                    && gw >= gap * .5f
                    && gw <= gap * 2.1f + 1
                    && gh >= gap * .6f
                    && gh <= gap * 1.7f
                    && gh / gw >= .45f) marks.add(glyph);
        }
        if (marks.isEmpty()) return false;
        // Reflect only geometry for the existing text-run veto. Pixel references still
        // address the original labels; no source ink or shape classifier is modified.
        List<Glyph> reflected = new ArrayList<>();
        for (Glyph glyph : fragments)
            reflected.add(
                    new Glyph(
                            -glyph.right,
                            glyph.top,
                            -glyph.left,
                            glyph.bottom,
                            glyph.count,
                            glyph.pixels));
        for (Glyph glyph : marks) {
            if (directionText(glyph, fragments, gap, labels)
                    || directionText(
                            new Glyph(
                                    -glyph.right,
                                    glyph.top,
                                    -glyph.left,
                                    glyph.bottom,
                                    glyph.count,
                                    glyph.pixels),
                            reflected,
                            gap,
                            labels)) continue;
            int[] mirrored = new int[glyph.count];
            for (int i = 0; i < mirrored.length; i++) {
                int pixel = glyph.pixels[i];
                mirrored[i] = (glyph.top + glyph.bottom - pixel / width) * width + pixel % width;
            }
            if (upBowShape(
                            new Glyph(
                                    glyph.left,
                                    glyph.top,
                                    glyph.right,
                                    glyph.bottom,
                                    glyph.count,
                                    mirrored),
                            width)
                    && RoundedAngularArticulation.matchesRuleJoinedOpen(
                            glyph.pixels,
                            width,
                            glyph.left,
                            glyph.top,
                            glyph.right,
                            glyph.bottom,
                            rules,
                            top)
                    && !ruledCaretCrossbar(glyph, width, gray)
                    && !raisedDiamondCap(glyph, note, gray, annotationGray, width, height)
                    && (Math.abs(glyph.y() - note.y) <= gap * 3f
                            || beamOwnedMarcato(glyph, note, gray, width, height, true)
                            || terminatedStemMarcato(glyph, note, gray, width, height)))
                return true;
        }
        return false;
    }

    /** A staff rule can hide the bottom of a touching diamond from the caret search. */
    private static boolean raisedDiamondCap(Glyph glyph, Anchor note, byte[] gray,
            byte[] annotationGray, int width, int height) {
        float gap = note.gap;
        float touchY = note.y - 1.5f * gap;
        if (Math.abs(glyph.x() - note.x) > .3f * gap
                || glyph.top < touchY - .9f * gap || glyph.top > touchY - .4f * gap
                || glyph.bottom < touchY - .4f * gap || glyph.bottom > touchY + .1f * gap)
            return false;
        byte[] source = annotationGray != null && annotationGray.length == gray.length
                ? annotationGray : gray;
        return ArtificialHarmonics.beamedShaftCrossedFourth(
                source, gray, width, height, note.x, note.y, touchY, gap, -1);
    }

    /** Recover a round dot fused into an upright letter above a crowded chord. */
    private static boolean textJoinedDot(
            Anchor note, List<Glyph> glyphs, byte[] labels, byte[] gray, int width, int height) {
        float gap = note.gap;
        if (gap < 10) return false;
        // Independent neighboring letters establish text, not a beam or accidental.
        int letters = 0;
        for (Glyph g : glyphs) {
            if (g.right >= note.x - gap * .55f
                    || g.right < note.x - gap * 6f
                    || Math.abs(g.bottom - (note.y - gap * .5f)) > gap * .45f
                    || g.bottom - g.top < gap * .8f
                    || g.bottom - g.top > gap * 2.8f) continue;
            int notation = 0;
            for (int p : g.pixels)
                if (labels[p] == OmrMeasurePostProcessor.NOTEHEAD
                        || labels[p] == OmrMeasurePostProcessor.STEM_OR_REST
                        || labels[p] == OmrMeasurePostProcessor.CLEF_OR_KEY
                        || labels[p] == OmrMeasurePostProcessor.STAFF) notation++;
            if (notation < g.count * .25f) letters++;
        }
        if (letters < 2) return false;
        int clear = Math.max(2, Math.round(gap * .1f));
        for (int top = Math.max(clear, Math.round(note.y - gap * 1.8f));
                top <= note.y - gap * .8f;
                top++)
            for (int h = Math.max(5, Math.round(gap * .3f)); h <= gap * .6f; h++) {
                if (top + h + clear >= height) continue;
                for (int left = Math.max(1, Math.round(note.x - gap * .3f));
                        left <= note.x + gap * .3f;
                        left++)
                    for (int w = Math.max(4, Math.round(gap * .2f)); w <= gap * .4f; w++) {
                        int right = left + w - 1;
                        if (right + 1 >= width) continue;
                        if (Math.abs((left + right) * .5f - note.x) > gap * .25f) continue;
                        boolean blank = true;
                        for (int y = top - clear; y < top + h + clear && blank; y++)
                            if (y < top || y >= top + h)
                                for (int x = left; x <= right; x++)
                                    if ((gray[y * width + x] & 255) < 155) {
                                        blank = false;
                                        break;
                                    }
                        if (!blank) continue;
                        int[] rows = new int[h];
                        int count = 0;
                        for (int y = 0; y < h; y++)
                            for (int x = left; x <= right; x++)
                                if ((gray[(top + y) * width + x] & 255) < 155) {
                                    rows[y]++;
                                    count++;
                                }
                        if (rows[0] == 0
                                || rows[h - 1] == 0
                                || rows[0] > w * .65f
                                || rows[h - 1] > w * .65f
                                || rows[h / 2] < w * .9f
                                || rows[(h - 1) / 2] < w * .9f
                                || count < w * h * .65f) continue;
                        boolean rounded = true;
                        for (int y = 1; y <= h / 2; y++) if (rows[y] < rows[y - 1]) rounded = false;
                        for (int y = (h + 1) / 2; y < h; y++)
                            if (rows[y] > rows[y - 1]) rounded = false;
                        if (!rounded) continue;
                        // The intrusion must meet a continuous text upright on one side.
                        for (int side : new int[] {-1, 1}) {
                            int x = side < 0 ? left - 1 : right + 1, hits = 0;
                            for (int y = top - clear; y < top + h + clear; y++)
                                if ((gray[y * width + x] & 255) < 155) hits++;
                            if (hits >= h + clear * 2) return true;
                        }
                    }
            }
        return false;
    }

    /** A detached round serif inside the height and spacing of a word is text. */
    private static boolean embeddedTextDot(
            Glyph target, List<Glyph> glyphs, float gap, byte[] labels) {
        List<Glyph> bodies = new ArrayList<>();
        for (Glyph g : glyphs) {
            float h = g.bottom - g.top + 1, w = g.right - g.left + 1;
            if (g == target
                    || Math.abs(g.x() - target.x()) > gap * 8
                    || h < gap * .5f
                    || h > gap * 2.2f
                    || w < gap * .25f
                    || w > gap * 2.2f
                    || target.y() < g.top - gap * .1f
                    || target.y() > g.bottom + gap * .1f) continue;
            int notation = 0;
            for (int pixel : g.pixels)
                if (labels[pixel] == OmrMeasurePostProcessor.NOTEHEAD
                        || labels[pixel] == OmrMeasurePostProcessor.STEM_OR_REST
                        || labels[pixel] == OmrMeasurePostProcessor.CLEF_OR_KEY
                        || labels[pixel] == OmrMeasurePostProcessor.STAFF) notation++;
            if (notation <= g.count * .25f) bodies.add(g);
        }
        bodies.sort(java.util.Comparator.comparingInt(Glyph::left));
        for (int i = 0; i < bodies.size(); i++) {
            Glyph first = bodies.get(i), last = first;
            int count = 0;
            boolean left = false, right = false;
            for (int j = i; j < bodies.size(); j++) {
                Glyph next = bodies.get(j);
                if (Math.abs(next.bottom - first.bottom) > gap * .35f) continue;
                if (next.left - last.right > gap * .65f) break;
                count++;
                left |= next.right < target.left;
                right |= next.left > target.right;
                last = next;
            }
            if (count >= 4 && left && right) return true;
        }
        return false;
    }

    /** Two dotted italic letters and their connecting word body can resemble a staccato pair. */
    private static boolean pairedItalicTextDot(Glyph target, List<Glyph> glyphs, float gap,
            byte[] labels, byte[] prepared, byte[] original, int width, int height) {
        if (original == null || original == prepared || original.length != prepared.length
                || gap < 12 || gap > 28 || !smallLetterDot(target, gap, labels)) return false;
        for (var peer : glyphs) {
            float between = Math.abs(target.x() - peer.x());
            if (between < 1.85f * gap || between > 2.85f * gap
                    || Math.abs(target.y() - peer.y()) > .13f * gap
                    || !smallLetterDot(peer, gap, labels)
                    || !pairedLetterDotCore(target, prepared, original) || !pairedLetterDotCore(peer, prepared, original))
                continue;
            var left = target.x() < peer.x() ? target : peer;
            var right = left == target ? peer : target;
            int from = Math.round(left.x() - .65f * gap), to = (int) (right.x() + .13f * gap);
            int top = Math.max(left.bottom, right.bottom) + Math.round(gap * .10f);
            int bottom = top + Math.round(gap * 1.22f);
            if (from >= 0 && to < width && top >= 0 && bottom < height
                    && dottedLetterBodies(prepared, labels, width, from, to, top, bottom, left.x(), right.x(), gap)
                    && dottedLetterBodies(original, labels, width, from, to, top, bottom, left.x(), right.x(), gap))
                return true;
        }
        return false;
    }

    private static boolean smallLetterDot(Glyph dot, float gap, byte[] labels) {
        int width = dot.right - dot.left + 1, height = dot.bottom - dot.top + 1;
        if (width < .20f * gap || width > .45f * gap || height < .20f * gap || height > .45f * gap
                || dot.count < width * height * .55f) return false;
        int notation = 0;
        for (int pixel : dot.pixels)
            if (italicWordNotation(labels[pixel])) notation++;
        return notation <= dot.count * .25f;
    }

    private static boolean italicWordNotation(int tag) {
        return tag == OmrMeasurePostProcessor.STAFF || tag == OmrMeasurePostProcessor.NOTEHEAD
                || tag == OmrMeasurePostProcessor.STEM_OR_REST || tag == OmrMeasurePostProcessor.CLEF_OR_KEY;
    }

    private static boolean pairedLetterDotCore(Glyph dot, byte[] prepared, byte[] original) {
        int shared = 0;
        for (int pixel : dot.pixels)
            if ((prepared[pixel] & 255) < 154 && (original[pixel] & 255) < 154) shared++;
        return shared >= dot.count * .62f;
    }

    private static boolean dottedLetterBodies(byte[] ink, byte[] labels, int width, int from, int to,
            int top, int bottom, float leftDot, float rightDot, float gap) {
        int[] starts = new int[3], ends = new int[3];
        int runs = 0, start = -1;
        for (int x = from; x <= to + 1; x++) {
            int dark = 0;
            if (x <= to)
                for (int y = top; y <= bottom; y++)
                    if ((ink[y * width + x] & 255) < 154) dark++;
            if (dark >= gap * .30f) {
                if (start < 0) start = x;
            } else if (start >= 0) {
                if (runs == starts.length) return false;
                starts[runs] = start;
                ends[runs++] = x - 1;
                start = -1;
            }
        }
        if (runs != 3 || ends[1] - starts[1] + 1 < 1.04f * gap
                || ends[1] - starts[1] + 1 > 1.65f * gap
                || starts[1] - ends[0] > .38f * gap || starts[2] - ends[1] > .38f * gap)
            return false;
        return italicLetterBelowDot(ink, labels, width, starts[0], ends[0], top, bottom, leftDot, gap)
                && italicLetterBelowDot(ink, labels, width, starts[2], ends[2], top, bottom, rightDot, gap);
    }

    private static boolean italicLetterBelowDot(byte[] ink, byte[] labels, int width, int left,
            int right, int top, int bottom, float dot, float gap) {
        float shift = dot - (left + right) * .5f;
        if (right - left + 1 < gap * .32f || right - left + 1 > gap * .64f
                || shift < .12f * gap || shift > .40f * gap) return false;
        int upper = 0, lower = 0, upperX = 0, lowerX = 0, notation = 0;
        int band = Math.round(gap * .43f);
        for (int y = top; y <= bottom; y++)
            for (int x = left; x <= right; x++) {
                int at = y * width + x;
                if ((ink[at] & 255) >= 154) continue;
                if (italicWordNotation(labels[at])) notation++;
                if (y < top + band) { upper++; upperX += x - left; }
                if (y > bottom - band) { lower++; lowerX += x - left; }
            }
        if (upper < gap * .8f || lower < gap * .8f || notation > gap * .28f) return false;
        float lean = upperX / (float) upper - lowerX / (float) lower;
        return lean >= .085f * gap && lean <= .38f * gap;
    }

    /** An angular fragment inside a continuous word is still a letter. */
    private static boolean embeddedDirectionWord(
            Glyph target, List<Glyph> glyphs, float gap, byte[] labels, int width) {
        List<Glyph> letters = new ArrayList<>();
        letters.add(target);
        for (Glyph g : glyphs) {
            float h = g.bottom - g.top + 1, w = g.right - g.left + 1;
            if (g == target
                    || Math.abs(g.x() - target.x()) > gap * 12
                    || Math.abs(g.bottom - target.bottom) > gap * .45f
                    || h < gap * .5f
                    || h > gap * 2.2f
                    || w < gap * .25f
                    || w > gap * 3f
                    || classify(g, width, gap, true) == NoteArticulation.MARCATO
                    || roundedAngular(g, width, gap, true) == NoteArticulation.MARCATO) continue;
            int notation = 0;
            for (int pixel : g.pixels)
                if (labels[pixel] == OmrMeasurePostProcessor.NOTEHEAD
                        || labels[pixel] == OmrMeasurePostProcessor.STEM_OR_REST
                        || labels[pixel] == OmrMeasurePostProcessor.CLEF_OR_KEY
                        || labels[pixel] == OmrMeasurePostProcessor.STAFF) notation++;
            if (notation <= g.count * .25f) letters.add(g);
        }
        letters.sort(java.util.Comparator.comparingInt(Glyph::left));
        for (int i = 0; i < letters.size(); i++) {
            int count = 0;
            boolean left = false, right = false, includes = false;
            Glyph last = letters.get(i);
            for (int j = i; j < letters.size(); j++) {
                Glyph next = letters.get(j);
                if (next.left - last.right > gap * .65f) break;
                count++;
                includes |= next == target;
                left |= next.right < target.left;
                right |= next.left > target.right;
                last = next;
            }
            if (includes && count >= 4 && left && right) return true;
        }
        return false;
    }

    private static boolean mostlyNotation(Glyph glyph, byte[] labels) {
        int notation = 0;
        float threshold = glyph.count * .25f;
        for (int pixel : glyph.pixels) {
            byte label = labels[pixel];
            if ((label == OmrMeasurePostProcessor.NOTEHEAD
                            || label == OmrMeasurePostProcessor.STEM_OR_REST
                            || label == OmrMeasurePostProcessor.CLEF_OR_KEY
                            || label == OmrMeasurePostProcessor.STAFF)
                    && ++notation > threshold) return true;
        }
        return false;
    }

    /** A text word and its spaced extension dashes are not note articulations. */
    private static boolean directionText(
            Glyph target, List<Glyph> glyphs, float gap, byte[] labels) {
        List<Glyph> letters = new ArrayList<>();
        // These are necessary, target-only conditions. The original per-run
        // conditions below still decide each period and dash, in original order.
        List<Glyph> periods = new ArrayList<>(), possibleDashes = new ArrayList<>();
        for (Glyph g : glyphs) {
            float h = g.bottom - g.top + 1, w = g.right - g.left + 1;
            if (g.right < target.left && w <= gap * .4f && h <= gap * .4f) periods.add(g);
            if (g.left <= target.right + gap * 12
                    && Math.abs(g.y() - target.y()) <= gap * .15f
                    && h <= gap * .25f
                    && w >= gap * .55f
                    && w <= gap * 1.8f) possibleDashes.add(g);
            if (g == target
                    || g.right > target.left + gap * .2f
                    || target.left - g.right > gap * 36
                    || h < gap * .5f
                    || h > gap * 2.2f
                    || w < gap * .25f
                    || w > gap * 3f
                    || g.top > target.y() + gap * .15f
                    || g.bottom + 1 < target.y() - gap * .15f) continue;
            if (!mostlyNotation(g, labels)) letters.add(g);
        }
        if (letters.size() < 3) return false;
        letters.sort(java.util.Comparator.comparingInt(Glyph::left));
        boolean sortedDashes = false;
        for (int i = 0; i + 2 < letters.size(); i++) {
            Glyph first = letters.get(i), last = first;
            int count = 1;
            for (int j = i + 1; j < letters.size(); j++) {
                Glyph next = letters.get(j);
                if (next.left - last.right > gap * .65f
                        || Math.abs(next.bottom - first.bottom) > gap * .45f) break;
                last = next;
                count++;
            }
            if (count < 3) continue;
            if (target.left - last.right < gap * .65f) return true;
            // Abbreviated directions can end with a period and just one extender.
            // Require that punctuation rather than treating every dash near text as text.
            if (target.left - last.right < gap * 2.2f)
                for (Glyph period : periods) {
                    if (period.left > last.right
                            && period.right < target.left
                            && period.left - last.right < gap * .45f
                            && Math.abs(period.bottom - last.bottom) < gap * .3f
                            && period.right - period.left + 1 <= gap * .4f
                            && period.bottom - period.top + 1 <= gap * .4f) return true;
                }
            // Require a continuous run of thin dashes back to the word. Three
            // isolated tenutos elsewhere on the page do not constitute text.
            if (possibleDashes.size() < 3) continue;
            if (!sortedDashes) {
                possibleDashes.sort(java.util.Comparator.comparingInt(Glyph::left));
                sortedDashes = true;
            }
            float edge = last.right;
            int matched = 0;
            for (Glyph dash : possibleDashes) {
                if (dash.left < last.right) continue;
                if (dash.left - edge > gap * 4.5f) break;
                edge = dash.right;
                matched++;
            }
            if (matched >= 3 && edge >= target.right - gap * .2f) return true;
        }
        return false;
    }

    /** Two initials with two aligned periods prove punctuation, rather than note dots. */
    private static boolean initialsPunctuation(
            Glyph target, List<Glyph> glyphs, float gap, byte[] labels) {
        List<Glyph> letters = new ArrayList<>(), periods = new ArrayList<>();
        for (Glyph glyph : glyphs) {
            if (Math.abs(glyph.x() - target.x()) > gap * 7f
                    || Math.abs(glyph.bottom - target.bottom) > gap * .45f) continue;
            float w = glyph.right - glyph.left + 1, h = glyph.bottom - glyph.top + 1;
            if (w <= gap * .62f && h <= gap * .62f && w / h > .65f && w / h < 1.55f) {
                periods.add(glyph);
                continue;
            }
            if (h < gap * .65f || h > gap * 2.2f || w < gap * .25f || w > gap * 3f) continue;
            int notation = 0;
            for (int pixel : glyph.pixels)
                if (labels[pixel] == OmrMeasurePostProcessor.NOTEHEAD
                        || labels[pixel] == OmrMeasurePostProcessor.STEM_OR_REST
                        || labels[pixel] == OmrMeasurePostProcessor.CLEF_OR_KEY
                        || labels[pixel] == OmrMeasurePostProcessor.STAFF) notation++;
            if (notation <= glyph.count * .25f) letters.add(glyph);
        }
        for (Glyph first : letters)
            for (Glyph second : letters) {
                if (second.left <= first.right || second.left - first.right > gap * 1.3f) continue;
                for (Glyph firstPeriod : periods) {
                    if (!periodAfterInitial(firstPeriod, first, gap)
                            || firstPeriod.right >= second.left
                            || firstPeriod.left - first.right > gap * .65f) continue;
                    for (Glyph secondPeriod : periods)
                        if (periodAfterInitial(secondPeriod, second, gap)
                                && secondPeriod.left - second.right <= gap * .65f
                                && (target == firstPeriod || target == secondPeriod)) return true;
                }
            }
        return false;
    }

    /** Italic capitals can overhang a detached baseline period horizontally. */
    private static boolean periodAfterInitial(Glyph period, Glyph letter, float gap) {
        return period.x() > letter.x()
                && period.left >= letter.right - gap * .25f
                && period.left - letter.right <= gap * .65f;
    }

    /** A continued text or pedal line has regular spacing independent of note onsets. */
    private static boolean continuedDashRow(
            Glyph target, List<Glyph> glyphs, List<Anchor> notes, Anchor owner) {
        float gap = owner.gap;
        List<Glyph> row = new ArrayList<>();
        for (Glyph g : glyphs)
            if (Math.abs(g.y() - target.y()) <= gap * .15f
                    && Math.abs(g.x() - target.x()) <= gap * 45f
                    && g.bottom - g.top + 1 <= gap * .25f
                    && g.right - g.left + 1 >= gap * .55f
                    && g.right - g.left + 1 <= gap * 1.8f
                    && Math.abs((g.right - g.left) - (target.right - target.left)) <= gap * .3f)
                row.add(g);
        row.sort(java.util.Comparator.comparingInt(Glyph::left));
        for (int start = 0; start + 4 < row.size(); start++) {
            float step = row.get(start + 1).x() - row.get(start).x();
            if (step < gap * 1.15f || step > gap * 4.5f) continue;
            int end = start + 1;
            while (end + 1 < row.size()
                    && Math.abs(row.get(end + 1).x() - row.get(end).x() - step) <= gap * .2f) end++;
            if (end - start < 4 || row.get(end).x() - row.get(start).x() < gap * 8f) continue;
            boolean contains = false;
            int unowned = 0;
            for (int i = start; i <= end; i++) {
                Glyph dash = row.get(i);
                contains |= dash == target;
                boolean owned = false;
                for (Anchor n : notes)
                    if (n.staff == owner.staff
                            && Math.abs(n.x - dash.x()) <= gap * .7f
                            && Math.abs(n.y - dash.y()) <= gap * 5.5f) {
                        owned = true;
                        break;
                    }
                if (!owned) unowned++;
            }
            // Repeated tenutos follow the notes. An extender must have several
            // independently spaced dashes with no possible note owner.
            if (contains && unowned >= 3 && unowned * 2 >= end - start + 1) return true;
        }
        return false;
    }

    /** Number punctuation under an ending bracket is not a performance dot. */
    private static boolean endingNumberDot(
            Glyph dot,
            List<Glyph> glyphs,
            float gap,
            byte[] gray,
            byte[] labels,
            int width,
            int height) {
        for (Glyph digit : glyphs) {
            float h = digit.bottom - digit.top + 1, w = digit.right - digit.left + 1;
            if (digit.right >= dot.left
                    || dot.left - digit.right > gap * .7f
                    || Math.abs(digit.bottom - dot.bottom) > gap * .25f
                    || h < gap * .9f
                    || h > gap * 2.5f
                    || w < gap * .3f
                    || w > gap * 1.5f) continue;
            int notation = 0;
            for (int p : digit.pixels)
                if (labels[p] == OmrMeasurePostProcessor.NOTEHEAD
                        || labels[p] == OmrMeasurePostProcessor.STEM_OR_REST
                        || labels[p] == OmrMeasurePostProcessor.STAFF) notation++;
            if (notation > digit.count * .25f) continue;
            for (int top = Math.max(0, Math.round(digit.top - gap)); top < digit.top; top++) {
                for (int left = Math.max(0, Math.round(digit.left - gap));
                        left < digit.left;
                        left++) {
                    int right = Math.min(width - 1, Math.round(dot.right + gap * 3)),
                            bottom = Math.min(height - 1, Math.round(top + gap));
                    int horizontal = 0, vertical = 0;
                    for (int x = left; x <= right; x++)
                        if ((gray[top * width + x] & 255) < 155) horizontal++;
                    if (horizontal < (right - left + 1) * .95f) continue;
                    for (int y = top; y <= bottom; y++)
                        if ((gray[y * width + left] & 255) < 155) vertical++;
                    if (vertical >= (bottom - top + 1) * .95f) return true;
                }
            }
        }
        return false;
    }

    /** Recover a compact staccato body whose lower edge touches the printed bottom rule. */
    private static Glyph dotAboveJoinedBottomRule(
            Anchor owner, List<Anchor> notes, byte[] gray, int width, int height) {
        float gap = owner.gap;
        if (!Float.isFinite(owner.x + owner.y + owner.staffBottom + gap)
                || gap < 10
                || gap > 24
                || owner.staffIndex < 0) return null;
        float bottom = owner.track == null ? owner.staffBottom : owner.track.at(owner.x)[0];
        float advance = (bottom - owner.y) / gap;
        if (!Float.isFinite(advance) || advance < 1.30f || advance > 1.68f) return null;

        int x = Math.round(owner.x);
        int l = Math.round(owner.x - gap * .57f), r = Math.round(owner.x + gap * .57f);
        int t = Math.round(owner.y + gap * .68f);
        int start = Math.round(bottom - gap * .24f), limit = Math.round(bottom + gap * .23f);
        if (l < 0 || r >= width || t < 0 || start <= t || limit >= height) return null;
        int firstRule = start;
        while (firstRule < limit && !ArticulationStaffRules.occludedStaffRule(gray, width, height, x, firstRule, gap))
            firstRule++;
        if (firstRule == limit || firstRule <= t) return null;
        boolean thinCore = false;
        for (int y = firstRule; y <= limit && y <= firstRule + 3; y++)
            thinCore |= ArticulationStaffRules.thinIndependentRule(gray, width, height, x, y, gap);
        if (!thinCore) return null;

        var field =
                RawNumeralComponents.capture(
                        gray, width, height, l, t, r, firstRule - 1, 155, () -> {}, () -> {});
        Glyph found = null;
        for (var part : field.components()) {
            float centerX = (part.left + part.right) * .5f,
                    centerY = (part.top + part.bottom) * .5f;
            if (Math.abs(centerX - owner.x) > gap * .16f
                    || centerY - owner.y < gap * .92f
                    || centerY - owner.y > gap * 1.25f
                    || part.left <= l
                    || part.right >= r
                    || part.top <= t
                    || part.bottom != firstRule - 1) continue;
            if (found != null) return null;
            int[] pixels = new int[part.size()];
            boolean touchesRule = false;
            for (int k = 0; k < pixels.length; k++) {
                int ink = part.pixel(k);
                pixels[k] = ink;
                touchesRule |= ink / width == firstRule - 1 && (gray[ink + width] & 255) < 155;
            }
            if (!touchesRule) continue;
            Glyph probe =
                    new Glyph(part.left, part.top, part.right, part.bottom, part.size(), pixels);
            if (rasterCoreMark(probe, width, gap) == NoteArticulation.STACCATO) found = probe;
        }
        if (found == null) return null;
        for (Anchor n : notes)
            if (n != owner
                    && n.staff == owner.staff
                    && Math.abs(found.x() - n.x) < gap * .35f
                    && Math.abs(found.y() - n.y) >= gap * .72f
                    && Math.abs(found.y() - n.y) <= gap * 1.65f) return null;
        return found;
    }

    /** Read a dark in-staff dot whose faint fringe joins the rule below it. */
    private static Glyph dotAboveInternalRule(
            Anchor note, byte[] labels, byte[] gray, byte[] original, int width, int height) {
        float gap = note.gap;
        if (original == null || original == gray || original.length != gray.length
                || !(gap >= 10 && gap <= 20)
                || !(note.y - note.staffTop >= gap * 1.3f)
                || !(note.staffBottom - note.y >= gap * .65f)) return null;
        int x = Math.round(note.x), reach = Math.round(gap * .42f);
        int left = x - reach, right = x + reach;
        int top = Math.round(note.y - gap * 1.33f), bottom = Math.round(note.y - gap * .70f);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return null;
        boolean seed = false;
        for (int y = top + 1; y < bottom && !seed; y++)
            for (int xx = x - 2; xx <= x + 2; xx++) {
                int p = y * width + xx;
                if (labels[p] == OmrMeasurePostProcessor.SYMBOL
                        && (gray[p] & 255) < 125 && (original[p] & 255) < 125) {
                    seed = true;
                    break;
                }
            }
        if (!seed) return null;
        Glyph prepared = internalDotCore(gray, labels, width, height, note, left, top, right, bottom);
        if (prepared == null) return null;
        Glyph source = internalDotCore(original, labels, width, height, note, left, top, right, bottom);
        if (source == null || Math.abs(prepared.x() - source.x()) > 1
                || Math.abs(prepared.y() - source.y()) > 1
                || !internalDotRule(gray, width, height, prepared, gap)
                || !internalDotRule(original, width, height, source, gap)
                || PrintedStemDirection.detect(gray, width, height, note.x, note.y, gap) != -1
                || PrintedStemDirection.detect(original, width, height, note.x, note.y, gap) != -1)
            return null;
        return prepared;
    }

    private static Glyph internalDotCore(
            byte[] raster, byte[] labels, int width, int height, Anchor note,
            int left, int top, int right, int bottom) {
        var ink = RawNumeralComponents.capture(
                raster, width, height, left, top, right, bottom, 125, () -> {}, () -> {});
        Glyph found = null;
        for (var part : ink.components()) {
            if (part.left == left || part.right == right || part.top == top || part.bottom == bottom)
                continue;
            float x = (part.left + part.right) * .5f, y = (part.top + part.bottom) * .5f;
            int w = part.right - part.left + 1, h = part.bottom - part.top + 1;
            float gap = note.gap;
            if (Math.abs(x - note.x) > gap * .18f || note.y - y < gap * .85f
                    || note.y - y > gap * 1.16f || Math.min(w, h) < gap * .22f
                    || Math.max(w, h) > gap * .48f || Math.max(w, h) > Math.min(w, h) * 1.6f
                    || part.size() < w * h * .65f) continue;
            int modeled = 0;
            int[] pixels = new int[part.size()];
            for (int i = 0; i < pixels.length; i++) {
                pixels[i] = part.pixel(i);
                if (labels[pixels[i]] == OmrMeasurePostProcessor.SYMBOL) modeled++;
            }
            if (modeled < part.size() * .70f) continue;
            if (found != null) return null;
            found = new Glyph(part.left, part.top, part.right, part.bottom, pixels.length, pixels);
        }
        return found;
    }

    private static boolean internalDotRule(byte[] plane, int width, int height, Glyph dot, float gap) {
        int x = Math.round(dot.x()), center = Math.round(dot.y());
        int near = Math.round(gap * .65f), far = Math.round(gap * 1.55f);
        int begin = Math.round(gap * .25f), end = Math.round(gap * .66f);
        if (x - far < 0 || x + far >= width || center - end < 1 || center + end >= height - 1)
            return false;
        int upper = -1;
        for (int y = center - begin; y >= center - end; y--)
            if (bilateralRuleInk(plane, width, height, x, y, near, far, 155, .90f)) {
                upper = y;
                break;
            }
        if (upper < 0) return false;
        for (int y = center + begin; y <= center + end; y++) {
            if (y - upper < gap * .75f || y - upper > gap * 1.17f
                    || !bilateralRuleInk(plane, width, height, x, y, near, far, 155, .90f)) continue;
            for (int xx = dot.left; xx <= dot.right; xx++) {
                int bridge = dot.bottom + 1;
                while (bridge <= y && (plane[bridge * width + xx] & 255) < 155) bridge++;
                if (bridge > y) return true;
            }
        }
        return false;
    }

    /** Optional local acquisition; existing candidates and all later role guards retain priority. */
    private static List<Glyph> closedDotFringes(
            List<Glyph> originals,
            java.util.Map<Glyph, Integer> joined,
            List<Anchor> notes,
            byte[] gray,
            int width,
            int height) {
        return closedDotFringes(originals, joined, notes, gray, width, height, 262144, 1000000);
    }

    private static List<Glyph> closedDotFringes(
            List<Glyph> originals,
            java.util.Map<Glyph, Integer> joined,
            List<Anchor> notes,
            byte[] gray,
            int width,
            int height,
            long cellsLeft,
            long pairsLeft) {
        List<Glyph> added = new ArrayList<>();
        // One invocation funds at most 262144 local cells (including histogram setup)
        // and 1000000 owner comparisons. Every ROI allocation/scan is prepaid.
        float maximumGap = 0;
        for (Anchor n : notes)
            if (Float.isFinite(n.gap) && n.gap > 0 && n.gap <= 64)
                maximumGap = Math.max(maximumGap, n.gap);
        for (Glyph core : originals) {
            int cw = core.right - core.left + 1, ch = core.bottom - core.top + 1;
            if (joined.containsKey(core) || core.count < 3 || Math.max(cw, ch) > maximumGap * .62f)
                continue;
            if (pairsLeft < notes.size()) return List.of();
            pairsLeft -= notes.size();
            Anchor owner = null;
            for (Anchor n : notes) {
                if (!Float.isFinite(n.gap) || n.gap <= 0 || n.gap > 64) continue;
                float dx = Math.abs(core.x() - n.x) / n.gap, dy = Math.abs(core.y() - n.y) / n.gap;
                if (dx <= .7f && dy >= .7f && dy <= 3f) {
                    if (owner != null) {
                        owner = null;
                        break;
                    }
                    owner = n;
                }
            }
            if (owner == null || Math.max(cw, ch) > owner.gap * .62f) continue;
            float gap = owner.gap;
            int pad = (int) Math.ceil(gap);
            int l = core.left - pad,
                    r = core.right + pad,
                    t = core.top - pad,
                    b = core.bottom + pad;
            if (l <= 0 || t <= 0 || r >= width - 1 || b >= height - 1) continue;
            int w = r - l + 1, h = b - t + 1, area = w * h;
            if (cellsLeft < area + 256L) return List.of();
            cellsLeft -= area + 256L;
            // A local cell is read at most for histogram, flood, row/column proof and
            // radial proof; each proof has <=8 neighbor visits. Peak scratch <=32*area
            // bytes plus histogram, and retained literal pixels <=4*funded cells.
            if (classify(core, width, gap, core.y() < owner.y) != 0
                    || roundedAngular(core, width, gap, core.y() < owner.y) != 0
                    || roundedTenuto(core, width, gap)
                    || rasterCoreMark(core, width, gap) != 0) continue;
            Glyph existingCore = printedCore(core, gray, width, height);
            if (existingCore != null
                    && (classify(existingCore, width, gap, core.y() < owner.y) != 0
                            || roundedAngular(existingCore, width, gap, core.y() < owner.y) != 0
                            || rasterCoreMark(existingCore, width, gap) != 0)) continue;
            int[] histogram = new int[256], queue = new int[area];
            byte[] state = new byte[area];
            for (int y = t; y <= b; y++)
                for (int x = l; x <= r; x++) histogram[gray[y * width + x] & 255]++;
            int target = (area * 3 + 3) / 4, seen = 0, paper = 0;
            while (paper < 255 && (seen += histogram[paper]) < target) paper++;
            int boundary = paper - Math.max(8, Math.round(paper * .05f));
            int minimum = 255, maximum = 0;
            for (int p : core.pixels) {
                int q = (p / width - t) * w + p % width - l;
                state[q] = 1;
                minimum = Math.min(minimum, gray[p] & 255);
                maximum = Math.max(maximum, gray[p] & 255);
            }
            if (minimum > paper * .5f || maximum >= boundary) continue;
            int size = 1, at = 0;
            queue[0] = (core.pixels[0] / width - t) * w + core.pixels[0] % width - l;
            state[queue[0]] |= 2;
            boolean refused = false;
            int left = w, right = 0, top = h, bottom = 0;
            while (at < size && !refused) {
                int q = queue[at++], x = q % w, y = q / w, p = (y + t) * width + x + l;
                if (x == 0
                        || y == 0
                        || x == w - 1
                        || y == h - 1
                        || (gray[p] & 255) < 155 && (state[q] & 1) == 0) {
                    refused = true;
                    break;
                }
                left = Math.min(left, x);
                right = Math.max(right, x);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y);
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, ny = y + dy;
                        if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                        int next = ny * w + nx;
                        if ((state[next] & 2) == 0
                                && (gray[(ny + t) * width + nx + l] & 255) < boundary) {
                            state[next] |= 2;
                            queue[size++] = next;
                        }
                    }
            }
            if (refused) continue;
            int bw = right - left + 1, bh = bottom - top + 1;
            if (bw < gap * .26f
                    || bh < gap * .26f
                    || bw > gap * .62f
                    || bh > gap * .62f
                    || size + 1 < gap * gap * .065f
                    || size < bw * bh * .75f
                    || bw / (float) bh <= .65f
                    || bw / (float) bh >= 1.55f) continue;
            for (int y = top; y <= bottom && !refused; y++) {
                int first = -1, last = -1, count = 0;
                for (int x = left; x <= right; x++)
                    if ((state[y * w + x] & 2) != 0) {
                        if (first < 0) first = x;
                        last = x;
                        count++;
                    }
                if (count > 0 && last - first + 1 != count) refused = true;
            }
            for (int x = left; x <= right && !refused; x++) {
                int first = -1, last = -1, count = 0;
                for (int y = top; y <= bottom; y++)
                    if ((state[y * w + x] & 2) != 0) {
                        if (first < 0) first = y;
                        last = y;
                        count++;
                    }
                if (count > 0 && last - first + 1 != count) refused = true;
            }
            if (refused) continue;
            float cx = core.x() - l, cy = core.y() - t;
            at = 0;
            int reached = 0;
            for (int p : core.pixels) {
                int q = (p / width - t) * w + p % width - l;
                state[q] |= 4;
                queue[reached++] = q;
            }
            while (at < reached) {
                int q = queue[at++], x = q % w, y = q / w;
                float radius = (x - cx) * (x - cx) + (y - cy) * (y - cy);
                int tone = gray[(y + t) * width + x + l] & 255;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, ny = y + dy;
                        if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                        int next = ny * w + nx;
                        float nextRadius = (nx - cx) * (nx - cx) + (ny - cy) * (ny - cy);
                        if ((state[next] & 2) != 0
                                && (state[next] & 4) == 0
                                && nextRadius >= radius
                                && (gray[(ny + t) * width + nx + l] & 255) >= tone) {
                            state[next] |= 4;
                            queue[reached++] = next;
                        }
                    }
            }
            if (reached != size) continue;
            int[] pixels = new int[size];
            for (int i = 0; i < size; i++)
                pixels[i] = (queue[i] / w + t) * width + queue[i] % w + l;
            Glyph body = new Glyph(left + l, top + t, right + l, bottom + t, size, pixels);
            if (rasterCoreMark(body, width, gap) != NoteArticulation.STACCATO) continue;
            // The recovered centroid must retain the same unique geometric owner.
            if (pairsLeft < notes.size()) return List.of();
            pairsLeft -= notes.size();
            Anchor bodyOwner = null;
            for (Anchor n : notes) {
                if (!Float.isFinite(n.gap) || n.gap <= 0) continue;
                float dx = Math.abs(body.x() - n.x) / n.gap, dy = Math.abs(body.y() - n.y) / n.gap;
                if (dx <= .7f && dy >= .7f && dy <= 3f) {
                    if (bodyOwner != null) {
                        bodyOwner = null;
                        break;
                    }
                    bodyOwner = n;
                }
            }
            if (bodyOwner == owner) added.add(body);
        }
        return added;
    }

    /** Paper shade must not supply the body of an otherwise plausible mark.
     * Dark printed cores and uniformly faint printed ink retain their evidence. */
    private static boolean printedBodyContrast(Glyph glyph, byte[] gray, int width, int height) {
        int padding =
                Math.max(
                        3,
                        Math.max(glyph.right - glyph.left + 1, glyph.bottom - glyph.top + 1) / 2);
        int top = Math.max(0, glyph.top - padding), bottom = Math.min(height - 1, glyph.bottom + padding);
        int left = Math.max(0, glyph.left - padding), right = Math.min(width - 1, glyph.right + padding);
        int samples = (bottom - top + 1) * (right - left + 1);
        int rank = samples - samples / 4;
        int minimum = 255;
        for (int i = 0; i < glyph.count; i++) {
            minimum = Math.min(minimum, gray[glyph.pixels[i]] & 255);
            if (minimum == 0) return true;
        }
        if (minimum <= 127
                && paperAtLeast(gray, width, left, right, top, bottom, minimum * 2, samples, rank))
            return true;
        int[] background = new int[256];
        for (int y = top, row = top * width; y <= bottom; y++, row += width)
            for (int at = row + left, end = row + right; at <= end; at++)
                background[gray[at] & 255]++;
        int paper = 0, cumulative = background[0];
        while (cumulative < rank) cumulative += background[++paper];


        int maximumMedian = Math.min(paper - 25, minimum + Math.max(8, Math.round(paper * .05f)));
        int needed = glyph.count / 2 + 1;
        for (int i = 0; needed > 0 && needed <= glyph.count - i; i++)
            if ((gray[glyph.pixels[i]] & 255) <= maximumMedian) needed--;
        return needed == 0;
    }

    private static boolean paperAtLeast(byte[] gray, int width, int left, int right,
            int top, int bottom, int tone, int samples, int rank) {
        int needed = samples - rank + 1;
        int remaining = samples;
        for (int y = top, row = top * width; y <= bottom; y++, row += width) {
            for (int at = row + left, end = row + right; at <= end; at++) {
                remaining--;
                if ((gray[at] & 255) >= tone && --needed == 0) return true;
                if (needed > remaining) return false;
            }
        }
        return false;
    }

    /** Antialiased letters can split into peak-shaped arms on one word baseline.
     * A recovered wedge inside a close word needs both flanks and a multi-letter span. */
    private static boolean embeddedFragmentWord(
            Glyph target, List<Glyph> glyphs, byte[] labels, float gap) {
        List<Glyph> letters = new ArrayList<>();
        letters.add(target);
        for (Glyph g : glyphs) {
            int w = g.right - g.left + 1, h = g.bottom - g.top + 1;
            if (g == target
                    || Math.abs(g.x() - target.x()) > gap * 6
                    || Math.abs(g.bottom - target.bottom) > gap * .45f
                    || h < gap * .5f
                    || h > gap * 2.2f
                    || w < gap * .25f
                    || w > gap * 3f) continue;
            int notation = 0;
            for (int p : g.pixels)
                if (labels[p] == OmrMeasurePostProcessor.NOTEHEAD
                        || labels[p] == OmrMeasurePostProcessor.STEM_OR_REST
                        || labels[p] == OmrMeasurePostProcessor.STAFF
                        || labels[p] == OmrMeasurePostProcessor.CLEF_OR_KEY) notation++;
            if (notation <= g.count * .25f) letters.add(g);
        }
        letters.sort(java.util.Comparator.comparingInt(Glyph::left));
        for (int i = 0; i < letters.size(); i++) {
            Glyph first = letters.get(i), last = first;
            int count = 0;
            boolean includes = false, left = false, right = false;
            for (int j = i; j < letters.size(); j++) {
                Glyph next = letters.get(j);
                if (next.left - last.right > gap * .65f) break;
                count++;
                includes |= next == target;
                left |= next.right < target.left;
                right |= next.left > target.right;
                if (includes && left && right && count >= 4 && next.right - first.left >= gap * 3)
                    return true;
                last = next;
            }
        }
        return false;
    }

    /** A lower serif/shaft beneath three adjacent letter bodies remains text.
     * Descenders share the word's baseline even when their detached stroke sits below it. */
    private static boolean descenderWord(
            Glyph target, List<Glyph> glyphs, byte[] labels, float gap) {
        if (target.right - target.left + 1 > gap * .85f
                || target.bottom - target.top + 1 < gap * .6f) return false;
        List<Glyph> letters = new ArrayList<>();
        for (Glyph g : glyphs) {
            float w = g.right - g.left + 1, h = g.bottom - g.top + 1;
            if (g == target
                    || Math.abs(g.x() - target.x()) > gap * 6
                    || w < gap * .25f
                    || w > gap * 3
                    || h < gap * .5f
                    || h > gap * 2.2f
                    || target.bottom - g.bottom < gap * .2f
                    || target.bottom - g.bottom > gap * .9f
                    || g.top > target.top + gap * .25f
                    || Math.min(g.bottom, target.bottom) - Math.max(g.top, target.top) + 1
                            < gap * .2f) continue;
            int notation = 0;
            for (int p : g.pixels)
                if (labels[p] == OmrMeasurePostProcessor.NOTEHEAD
                        || labels[p] == OmrMeasurePostProcessor.STEM_OR_REST
                        || labels[p] == OmrMeasurePostProcessor.STAFF
                        || labels[p] == OmrMeasurePostProcessor.CLEF_OR_KEY) notation++;
            if (notation <= g.count * .25f) letters.add(g);
        }
        letters.add(target);
        letters.sort(java.util.Comparator.comparingInt(Glyph::left));
        for (int i = 0; i < letters.size(); i++) {
            Glyph last = letters.get(i);
            int bodies = 0, minBottom = Integer.MAX_VALUE, maxBottom = 0;
            boolean includes = false;
            for (int j = i; j < letters.size(); j++) {
                Glyph next = letters.get(j);
                if (next.left - last.right > gap * .65f) break;
                includes |= next == target;
                if (next != target) {
                    bodies++;
                    minBottom = Math.min(minBottom, next.bottom);
                    maxBottom = Math.max(maxBottom, next.bottom);
                }
                if (includes && bodies >= 3 && maxBottom - minBottom <= gap * .4f) return true;
                last = next;
            }
        }
        return false;
    }

    /** A dark slur island is still part of one pale curve on both sides.
     * Follow connected, locally contrasted ink rather than manufacturing a detached dash. */
    private static boolean continuedPrintedCurve(
            Glyph core, byte[] gray, byte[] labels, int width, int height, float gap) {
        int pad = Math.max(3, Math.round(gap * 2));
        int l = Math.max(0, core.left - pad), r = Math.min(width - 1, core.right + pad);
        int t = Math.max(0, core.top - Math.round(gap * .8f));
        int b = Math.min(height - 1, core.bottom + Math.round(gap * .8f));
        int w = r - l + 1, h = b - t + 1;
        int[] histogram = new int[256];
        int samples = 0, cumulative = 0, paper = 255;
        for (int y = t; y <= b; y++)
            for (int x = l; x <= r; x++) {
                histogram[gray[y * width + x] & 255]++;
                samples++;
            }
        for (int tone = 0; tone < 256; tone++) {
            cumulative += histogram[tone];
            if (cumulative >= Math.ceil(samples * .75)) {
                paper = tone;
                break;
            }
        }
        int cutoff = paper - Math.max(25, Math.round(paper * .2f));
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[w * h];
        int take = 0, size = 0;
        for (int p : core.pixels) {
            int at = (p / width - t) * w + p % width - l;
            if (!seen[at] && (gray[p] & 255) < cutoff) {
                seen[at] = true;
                queue[size++] = at;
            }
        }
        boolean left = false, right = false;
        while (take < size) {
            int at = queue[take++], x = at % w, y = at / w;
            left |= x + l <= core.left - gap;
            right |= x + l >= core.right + gap;
            if (left && right) return true;
            for (int dy = -1; dy <= 1; dy++)
                for (int dx = -1; dx <= 1; dx++) {
                    int nx = x + dx, ny = y + dy;
                    if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                    int next = ny * w + nx, p = (ny + t) * width + nx + l;
                    if (!seen[next]
                            && (gray[p] & 255) < cutoff
                            && labels[p] != OmrMeasurePostProcessor.NOTEHEAD) {
                        seen[next] = true;
                        queue[size++] = next;
                    }
                }
        }
        return false;
    }

    /** Illustration cleanup can darken and isolate distant marks from the artwork. */
    private static boolean sourceInkMatchesNearbyNotation(
            Glyph glyph, Anchor note, byte[] source, int width, int height) {
        int x = Math.round(note.x), y = Math.round(note.y);
        int radius = Math.max(1, Math.round(note.gap * .12f));
        if (x - radius < 0 || x + radius >= width || y - radius < 0 || y + radius >= height)
            return true;
        int headInk = 255;
        for (int row = y - radius; row <= y + radius; row++)
            for (int col = x - radius; col <= x + radius; col++)
                headInk = Math.min(headInk, source[row * width + col] & 255);
        // Calibrate to the printed head so uniformly faint scans retain their marks.
        return headInk > 170 || solidCoreAt(glyph, source, Math.max(120, headInk + 55));
    }

    private static boolean solidCoreAt(Glyph glyph, byte[] gray, int level) {
        int core = 0;
        for (int pixel : glyph.pixels)
            if ((gray[pixel] & 255) <= level) core++;
        return core >= Math.max(3, (glyph.count + 2) / 3);
    }

    /** A small dot can belong to the same attack as a complete, aligned accent above it. */
    private static boolean compactDotUnderAccent(Glyph dot, Anchor note, List<Glyph> candidates,
            List<Glyph> accepted, byte[] gray, byte[] source, int width) {
        float gap = note.gap, w = dot.right - dot.left + 1, h = dot.bottom - dot.top + 1;
        if (dot.y() >= note.y || w < gap * .20f || h < gap * .20f || w > gap * .44f
                || h > gap * .44f || w / h < .67f || w / h > 1.5f
                || dot.count < Math.max(gap * gap * .042f, .65f * w * h)
                || !solidCoreAt(dot, gray, 110) || !solidCoreAt(dot, source, 123))
            return false;
        for (Glyph accent : accepted)
            if (accentAboveDot(accent, dot, note) && solidCoreAt(accent, source, 123)) return true;
        for (Glyph accent : candidates) {
            if (!accentAboveDot(accent, dot, note)) continue;
            if ((classify(accent, width, gap, true) == NoteArticulation.ACCENT
                    || roundedAngular(accent, width, gap, true) == NoteArticulation.ACCENT)
                    && solidCoreAt(accent, source, 123)) return true;
        }
        return false;
    }

    /** Nearly axial dots on small upper ledger notes can have only a two-pixel source core. */
    private static boolean pairedCompactLedgerDot(
            Glyph glyph, Anchor note, byte[] labels, byte[] prepared, byte[] original,
            int width, int height) {
        float gap = note.gap;
        int w = glyph.right - glyph.left + 1, h = glyph.bottom - glyph.top + 1;
        if (gap < 8 || gap > 18 || original == null || original == prepared
                || original.length != labels.length || !(note.staffTop - note.y >= gap * .8f)
                || note.y - glyph.y() < gap * .85f || glyph.x() > note.x
                || w < 2 || h < 2 || w > gap * .53f || h > gap * .53f
                || w > h + 2 || h > w + 2 || glyph.count < 4 || glyph.count * 7 < w * h * 4)
            return false;
        int modeled = 0, darkest = 255;
        for (int pixel : glyph.pixels) {
            if (labels[pixel] != OmrMeasurePostProcessor.SYMBOL) continue;
            modeled++;
            darkest = Math.min(darkest, original[pixel] & 255);
        }
        if (modeled < 3 || modeled < glyph.count * .55f) return false;
        int left = glyph.left - 2, right = glyph.right + 2;
        int top = glyph.top - 2, bottom = glyph.bottom + 2;
        if (left < 0 || right >= width || top < 0 || bottom >= height) return false;
        int[] paper = new int[2 * (right - left + bottom - top)];
        int count = 0;
        for (int x = left; x <= right; x++) {
            paper[count++] = original[top * width + x] & 255;
            paper[count++] = original[bottom * width + x] & 255;
        }
        for (int y = top + 1; y < bottom; y++) {
            paper[count++] = original[y * width + left] & 255;
            paper[count++] = original[y * width + right] & 255;
        }
        Arrays.sort(paper);
        if (paper[paper.length / 2] - darkest < 26) return false;
        int cutoff = Math.min(darkest + 18, paper[paper.length / 2] - 14);
        var ink = RawNumeralComponents.capture(
                original, width, height, left, top, right, bottom, cutoff, () -> {}, () -> {});
        int tolerance = Math.max(1, Math.round(gap * .125f));
        for (var body : ink.components()) {
            if (body.left == left || body.right == right || body.top == top || body.bottom == bottom
                    || Math.abs(body.left - glyph.left) > tolerance || Math.abs(body.right - glyph.right) > tolerance
                    || Math.abs(body.top - glyph.top) > tolerance || Math.abs(body.bottom - glyph.bottom) > tolerance
                    || body.bottom == body.top) continue;
            int shared = 0;
            for (int i = 0; i < body.size(); i++) {
                int pixel = body.pixel(i);
                if (labels[pixel] == OmrMeasurePostProcessor.SYMBOL && (prepared[pixel] & 255) < 155)
                    shared++;
            }
            if (shared >= 2 && shared >= body.size() * .45f
                    && PrintedStemDirection.detect(prepared, width, height, note.x, note.y, gap) == -1
                    && PrintedStemDirection.detect(original, width, height, note.x, note.y, gap) == -1)
                return true;
        }
        return false;
    }

    private static boolean accentAboveDot(Glyph accent, Glyph dot, Anchor note) {
        float separation = dot.top - accent.bottom;
        return Math.abs(accent.x() - note.x) <= note.gap * .35f
                && separation >= note.gap * .20f && separation <= note.gap * .75f;
    }

    /** Confirm a compact dot whose dark prepared core is one pixel under the width floor. */
    private static boolean pairedNarrowStaccato(
            Glyph core, Anchor note, byte[] labels, byte[] prepared, byte[] original,
            int width, int height) {
        float gap = note.gap;
        int w = core.right - core.left + 1, h = core.bottom - core.top + 1;
        if (original == null || original.length != labels.length || gap < 10 || gap > 25
                || h < gap * .26f || h > gap * .55f || w < h * .64f
                || core.count < gap * gap * .05f) return false;
        boolean standard = w == (int) (gap * .26f) && w < gap * .26f
                && core.count >= gap * gap * .055f && core.count >= w * h * .76f;
        boolean ledgerCore = !standard && w >= gap * .20f && w <= gap * .34f
                && w <= h && core.count >= w * h * .70f && core.y() < note.y
                && Float.isFinite(note.staffTop) && note.staffTop - note.y >= gap * 2.25f;
        if (!standard && !ledgerCore) return false;
        int symbols = 0;
        for (int pixel : core.pixels)
            if (labels[pixel] == OmrMeasurePostProcessor.SYMBOL) symbols++;
        if (symbols < core.count * .67f) return false;
        int left = core.left - 2, right = core.right + 2, top = core.top - 2, bottom = core.bottom + 2;
        if (left < 0 || right >= width || top < 0 || bottom >= height) return false;
        int[] paper = new int[2 * (right - left + bottom - top)];
        int count = 0;
        for (int x = left; x <= right; x++) {
            paper[count++] = original[top * width + x] & 255;
            paper[count++] = original[bottom * width + x] & 255;
        }
        for (int y = top + 1; y < bottom; y++) {
            paper[count++] = original[y * width + left] & 255;
            paper[count++] = original[y * width + right] & 255;
        }
        Arrays.sort(paper);
        int cutoff = Math.min(180, paper[paper.length / 2] - 25);
        if (cutoff < 60) return false;
        if (ledgerCore && (!ledgerDotShaft(note, prepared, width, height, 145)
                || !ledgerDotShaft(note, original, width, height, Math.min(130, cutoff))))
            return false;
        var originalInk = RawNumeralComponents.capture(
                original, width, height, left, top, right, bottom, cutoff, () -> {}, () -> {});
        for (var body : originalInk.components()) {
            if (body.left == left || body.right == right || body.top == top || body.bottom == bottom
                    || body.left > core.left + 1 || body.right < core.right - 1
                    || body.top > core.top + 1 || body.bottom < core.bottom - 1) continue;
            int bw = body.right - body.left + 1, bh = body.bottom - body.top + 1;
            if (bw >= gap * .26f && bh >= gap * .26f && bw <= gap * .62f && bh <= gap * .62f
                    && bw >= bh * .62f && bh >= bw * .62f && body.size() >= bw * bh * .62f)
                return true;
        }
        return false;
    }

    /** Underfilled dot cores are trusted only above a high note with intact ledger wings. */
    private static boolean ledgerDotShaft(Anchor note, byte[] gray, int width, int height,
            int cutoff) {
        int first = Math.round(note.y + note.gap * .38f);
        int last = Math.round(note.y + note.gap * 1.93f);
        int left = Math.round(note.x - note.gap * .74f);
        int right = Math.round(note.x - note.gap * .42f);
        if (left < 0 || right >= width || first < 0 || last >= height) return false;
        boolean shaft = false;
        for (int x = left; x <= right; x++) {
            int hits = 0;
            for (int y = first; y <= last; y++)
                if ((gray[y * width + x] & 255) < cutoff) hits++;
            if (hits >= (last - first + 1) * .88f) {
                shaft = true;
                break;
            }
        }
        if (!shaft) return false;
        int x = Math.round(note.x), near = Math.round(note.gap * .48f);
        int far = Math.round(note.gap * .66f), wiggle = Math.max(1, Math.round(note.gap * .15f));
        for (int rail = 0; rail < 3; rail++) {
            int row = Math.round(note.y + rail * note.gap);
            if (row - wiggle < 1 || row + wiggle >= height - 1) return false;
            boolean bilateral = false;
            for (int y = row - wiggle; y <= row + wiggle; y++)
                if (bilateralRuleInk(gray, width, height, x, y, near, far, cutoff, .75f)) {
                    bilateral = true;
                    break;
                }
            if (!bilateral) return false;
        }
        return true;
    }

    /** A fractional staff gap can put an otherwise complete dot below the size floor. */
    private static boolean roundedStaccatoBody(
            Glyph glyph, float gap, byte[] original, int width, int height) {
        int wholeGap = (int) gap;
        if (original == null || original.length != (long) width * height || gap == wholeGap
                || rasterCoreMark(glyph, width, wholeGap) != NoteArticulation.STACCATO) return false;
        int left = glyph.left - 2, right = glyph.right + 2, top = glyph.top - 2, bottom = glyph.bottom + 2;
        if (left < 0 || right >= width || top < 0 || bottom >= height) return false;
        var ink = RawNumeralComponents.capture(
                original, width, height, left, top, right, bottom, 145, () -> {}, () -> {});
        for (var part : ink.components()) {
            if (part.left == left || part.right == right || part.top == top || part.bottom == bottom
                    || Math.abs(part.left - glyph.left) > 1 || Math.abs(part.right - glyph.right) > 1
                    || Math.abs(part.top - glyph.top) > 1 || Math.abs(part.bottom - glyph.bottom) > 1)
                continue;
            int[] pixels = new int[part.size()];
            for (int j = 0; j < pixels.length; j++) pixels[j] = part.pixel(j);
            Glyph source = new Glyph(part.left, part.top, part.right, part.bottom, pixels.length, pixels);
            if (rasterCoreMark(source, width, wholeGap) == NoteArticulation.STACCATO) return true;
        }
        return false;
    }

    /** A detached printed core may lose one boundary pixel to antialiasing.
     * Keep the existing scaled dot bounds and require a compact filled body. */
    private static int rasterCoreMark(Glyph g, int width, float gap) {
        int w = g.right - g.left + 1, h = g.bottom - g.top + 1;
        float density = g.count / (float) (w * h);
        if (w >= gap * .26f
                && w <= gap * .62f
                && h >= gap * .26f
                && h <= gap * .62f
                && g.count + 1 >= gap * gap * .065f
                && w / (float) h > .65f
                && w / (float) h < 1.55f
                && density >= .75f) return NoteArticulation.STACCATO;
        // The fitted column thickness below proves a dash even when tilt expands its box.
        if (w < gap * .65f || w > gap * 1.65f + 1 || h > gap * .4f + 1 || density < .45f) return 0;
        int[] low = new int[w], high = new int[w], count = new int[w];
        java.util.Arrays.fill(low, h);
        for (int p : g.pixels) {
            int x = p % width - g.left, y = p / width - g.top;
            low[x] = Math.min(low[x], y);
            high[x] = Math.max(high[x], y);
            count[x]++;
        }
        double sx = 0, sy = 0, sxx = 0, sxy = 0;
        int columns = 0, thick = 0;
        for (int x = 1; x < w - 1; x++) {
            if (count[x] == 0 || high[x] - low[x] + 1 != count[x] || w / (float) count[x] < 3.5f)
                return 0;
            double y = (low[x] + high[x]) * .5;
            sx += x;
            sy += y;
            sxx += x * x;
            sxy += x * y;
            columns++;
            if (count[x] >= 2) thick++;
        }
        if (columns < 3 || thick < columns * .8) return 0;
        double denominator = columns * sxx - sx * sx;
        double slope = denominator == 0 ? 0 : (columns * sxy - sx * sy) / denominator;
        if (Math.abs(slope) * (w - 1) > gap * .25f) return 0;
        double intercept = (sy - slope * sx) / columns;
        for (int x = 1; x < w - 1; x++) {
            if (Math.abs((low[x] + high[x]) * .5 - (intercept + slope * x)) > .65
                    || high[x] - low[x] + 1 > Math.max(3, Math.ceil(gap * .25f))) return 0;
        }
        return NoteArticulation.TENUTO;
    }

    /** A separated, matching stroke above the staff belongs to an equals sign. */
    /** A compact glyph within a tightly spaced dotted octave extension is line ink. */
    private static boolean inclinedOctaveDottedRun(byte[] gray, int width, int height, Glyph glyph, float gap) {
        int span = Math.round(gap * 3.8f), rise = Math.round(gap * .85f);
        int x = Math.round(glyph.x()), y = Math.round(glyph.y());
        if (x - span < 0 || x + span >= width || y - rise < 0 || y + rise >= height) return false;
        var field = RawNumeralComponents.capture(gray, width, height,
                x - span, y - rise, x + span, y + rise, 164, () -> {}, () -> {});
        var dots = OctaveDottedRibbonInk.dottedComponents(field, gap, .52f);
        for (var seed : dots) {
            float cx = OctaveDottedRibbonInk.dotX(seed), cy = OctaveDottedRibbonInk.dotY(seed);
            if (Math.abs(cx - x) > gap * .16f || Math.abs(cy - y) > gap * .14f) continue;
            for (var next : dots) {
                float dx = OctaveDottedRibbonInk.dotX(next) - cx;
                float dy = OctaveDottedRibbonInk.dotY(next) - cy;
                if (Math.abs(dx) < gap * .39f || Math.abs(dx) > gap * .68f
                        || Math.abs(dy) < Math.abs(dx) * .06f || Math.abs(dy) > Math.abs(dx) * .23f) continue;
                int following = 0;
                for (int step = 2; step <= 5; step++) {
                    float targetX = cx + step * dx, targetY = cy + step * dy;
                    boolean found = dots.stream().anyMatch(dot ->
                            Math.abs(OctaveDottedRibbonInk.dotX(dot) - targetX) <= gap * .15f
                                    && Math.abs(OctaveDottedRibbonInk.dotY(dot) - targetY) <= gap * .12f);
                    if (found) following++;
                }
                if (following == 4) return true;
            }
        }
        return false;
    }

    private static boolean octaveDottedRun(byte[] gray, int width, int height, Glyph glyph, float gap) {
        int center = (glyph.left + glyph.right) / 2;
        int left = Math.max(0, Math.round(center - 3f * gap));
        int right = Math.min(width - 1, Math.round(center + 3f * gap));
        int coreLeft = Math.max(0, glyph.left - 1), coreRight = Math.min(width - 1, glyph.right + 1);
        for (int y = Math.max(0, glyph.top); y <= Math.min(height - 1, glyph.bottom); y++) {
            int previous = -1, first = -1, count = 0, compact = 0;
            int row = y * width;
            float firstStep = 0;
            boolean owns = false;
            for (int x = left; x <= right; x++) {
                if ((gray[row + x] & 255) >= 145) continue;
                int start = x;
                while (x < right && (gray[row + x + 1] & 255) < 145) x++;
                int span = x - start + 1;
                int middle = (x + start) / 2;
                if (span < gap * .14f || span > gap * .48f) {
                    previous = -1;
                    continue;
                }
                int step = middle - previous;
                if (previous < 0 || step < gap * .30f || step > gap * .70f
                        || (count >= 2 && Math.abs(step - firstStep) > gap * .17f)) {
                    count = 0;
                    compact = 0;
                    owns = false;
                    first = middle;
                } else if (count == 1) {
                    firstStep = step;
                }
                owns |= middle >= coreLeft && middle <= coreRight;
                count++;
                previous = middle;
                if (ArticulationStaffRules.compactDottedStroke(gray, width, height, start, x, y, gap)) compact++;
                // Allow a neighboring stroke to touch the extension, but require compact bodies
                // across the run so coincident letter uprights cannot claim the actual dot.
                if (owns && count >= 8 && compact >= 7 && middle - first >= gap * 2.7f)
                    return true;
            }
        }
        return false;
    }

    private static boolean pairedEquationStroke(
            Glyph glyph, Anchor note, byte[] gray, int width, int height) {
        int span = glyph.right - glyph.left + 1;
        int flank = Math.max(2, Math.round(note.gap * .12f));
        if (!Float.isFinite(note.staffTop) || glyph.bottom > note.staffTop - note.gap * .55f
                || span < note.gap * .7f || glyph.bottom - glyph.top + 1 > note.gap * .28f
                || glyph.left < flank || glyph.right + flank >= width) return false;
        int distanceLimit = Math.max(3, Math.round(note.gap * .55f));
        for (int direction : new int[] {-1, 1}) {
            int edge = direction < 0 ? glyph.top : glyph.bottom;
            boolean separated = false;
            for (int distance = 1; distance <= distanceLimit; distance++) {
                int y = edge + direction * distance;
                if (y < 0 || y >= height || y >= note.staffTop - note.gap * .4f) break;
                int row = y * width, dark = 0;
                for (int x = glyph.left; x <= glyph.right; x++)
                    if ((gray[row + x] & 255) <= 180) dark++;
                if (dark < span * .15f) separated = true;
                if (separated && distance >= 2 && dark >= span * .85f
                        && (gray[row + glyph.left - flank] & 255) > 180
                        && (gray[row + glyph.right + flank] & 255) > 180) return true;
            }
        }
        return false;
    }

    /** Recover one complete dark body inside a detached blurred component. */
    private static Glyph printedCore(Glyph glyph, byte[] gray, int width, int height) {
        int padding =
                Math.max(
                        3,
                        Math.max(glyph.right - glyph.left + 1, glyph.bottom - glyph.top + 1) / 2);
        int[] histogram = new int[256];
        int samples = 0, minimum = 255;
        for (int y = Math.max(0, glyph.top - padding);
                y <= Math.min(height - 1, glyph.bottom + padding);
                y++)
            for (int x = Math.max(0, glyph.left - padding);
                    x <= Math.min(width - 1, glyph.right + padding);
                    x++) {
                histogram[gray[y * width + x] & 255]++;
                samples++;
            }
        int paper = 255, cumulative = 0;
        for (int tone = 0; tone < 256; tone++) {
            cumulative += histogram[tone];
            if (cumulative >= Math.ceil(samples * .75)) {
                paper = tone;
                break;
            }
        }
        for (int pixel : glyph.pixels) minimum = Math.min(minimum, gray[pixel] & 255);
        if (paper - minimum < 60 || minimum > paper * .5f) return null;
        int cutoff = Math.min(154, minimum + Math.round((paper - minimum) * .50f));
        int w = glyph.right - glyph.left + 1, h = glyph.bottom - glyph.top + 1;
        boolean[] ink = new boolean[w * h], seen = new boolean[w * h];
        int total = 0;
        for (int pixel : glyph.pixels)
            if ((gray[pixel] & 255) < cutoff) {
                ink[(pixel / width - glyph.top) * w + pixel % width - glyph.left] = true;
                total++;
            }
        if (total < 3) return null;
        int[] queue = new int[w * h], best = null;
        int bestSize = 0;
        for (int seed = 0; seed < ink.length; seed++) {
            if (!ink[seed] || seen[seed]) continue;
            int read = 0, size = 1;
            queue[0] = seed;
            seen[seed] = true;
            while (read < size) {
                int at = queue[read++], x = at % w, y = at / w;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, ny = y + dy;
                        if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                        int next = ny * w + nx;
                        if (ink[next] && !seen[next]) {
                            seen[next] = true;
                            queue[size++] = next;
                        }
                    }
            }
            if (size > bestSize) {
                bestSize = size;
                best = java.util.Arrays.copyOf(queue, size);
            }
        }
        if (bestSize < 3 || bestSize < total * .85f) return null;
        int left = width, right = 0, top = height, bottom = 0;
        for (int i = 0; i < best.length; i++) {
            int x = glyph.left + best[i] % w, y = glyph.top + best[i] / w;
            left = Math.min(left, x);
            right = Math.max(right, x);
            top = Math.min(top, y);
            bottom = Math.max(bottom, y);
            best[i] = y * width + x;
        }
        return new Glyph(left, top, right, bottom, bestSize, best);
    }

    /** Recover detached dark bodies when photographed paper joined the raw component.
     * Original components and all later shape, notation and ownership proofs remain in force. */
    /** Retains ordered glyph pixels only while their bounds can still fit a printed mark. */
    private static final class BoundedPaperComponents {
        private final long[] ink;
        private final int width, height;
        private final GlyphFloodScratch scratch;
        private int word, left, right, top, bottom;

        BoundedPaperComponents(byte[] paper, int width, int height, int cutoff, GlyphFloodScratch scratch) {
            this.width = width;
            this.height = height;
            this.scratch = scratch;
            ink = PackedGrayInk.classify(paper, 0, paper.length, cutoff);
        }

        int next(int minimum) {
            while (word < ink.length) {
                if (ink[word] == 0) {
                    word++;
                    continue;
                }
                int seed = (word << 6) + Long.numberOfTrailingZeros(ink[word]);
                ink[word] &= ink[word] - 1;
                scratch.queue[0] = seed;
                left = right = seed % width;
                top = bottom = seed / width;
                int read = 0, size = 1;
                while (read < size) {
                    int at = scratch.queue[read++], y = at / width, x = at - y * width;
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                    top = Math.min(top, y);
                    bottom = Math.max(bottom, y);
                    size = ArticulationGlyphFlood.appendGlyphNeighbors(ink, width, height, x, y, scratch, size);
                    if (right - left > width * .025f || bottom - top > height * .018f) {
                        ArticulationGlyphFlood.discardComponent(ink, width, height, scratch, read, size);
                        size = 0;
                        break;
                    }
                }
                if (size >= minimum) return size;
            }
            return 0;
        }
    }

    private static List<Glyph> paperGlyphs(
            byte[] gray, byte[] normalized, int width, int height,
            GlyphFloodScratch scratch) {
        var components = new BoundedPaperComponents(normalized, width, height, 200, scratch);
        List<Glyph> result = new ArrayList<>();
        int size;
        while ((size = components.next(3)) != 0) {
            int[] queue = scratch.queue;
            int left = components.left, right = components.right, top = components.top, bottom = components.bottom;
            // Only originally dark ink can establish the additional shaded-paper proposal.
            int dark = 0;
            for (int i = 0; i < size && dark < 3; i++)
                if ((gray[queue[i]] & 255) < 155) dark++;
            if (dark < 3) continue;
            int padding = Math.max(3, Math.max(right - left + 1, bottom - top + 1) / 2);
            if (!ArticulationGlyphFlood.accentPaperTone(gray, width, height, left, top, right, bottom, padding, 185)) continue;
            Glyph glyph = new Glyph(left, top, right, bottom, size, Arrays.copyOf(queue, size));
            result.add(glyph);
        }
        return result;
    }

    private static boolean overlapsPrintedClaim(Glyph candidate, List<Glyph> claimed) {
        for (Glyph body : claimed) {
            if (candidate.right < body.left
                    || candidate.left > body.right
                    || candidate.bottom < body.top
                    || candidate.top > body.bottom) continue;
            for (int pixel : candidate.pixels)
                for (int accepted : body.pixels) if (pixel == accepted) return true;
        }
        return false;
    }

    /** Joint attribution only after both complete raw members pass ALL original
     * per-note gates. No new glyph classification, contrast or frame preference.
     */
    private static final class CompoundClaims {
        private long work = 2_000_000, bytes = 8_000_000;
        private boolean disabled;
        private final int size;
        private final int[] accents, tenutos;
        private final java.util.IdentityHashMap<Glyph, java.util.BitSet[]> eligible =
                new java.util.IdentityHashMap<>();
        private final List<CompoundClaim> claims = new ArrayList<>();
        // Per detect invocation, exact Glyph identity and one unchanged raw plane.
        private Glyph[] contrastGlyphs = new Glyph[0];
        private byte[] contrastValues = new byte[0];
        private int contrastCount, contrastWidth, contrastHeight;
        private byte[] contrastPlane;
        private final java.util.IdentityHashMap<Glyph, Boolean> unresolved =
                new java.util.IdentityHashMap<>();

        private record CompoundClaim(Glyph glyph, int owner, int mark) {}

        private record Proposal(CompoundClaim accent, CompoundClaim tenuto, int owner) {}

        CompoundClaims(int n) {
            size = n;
            if (!take(2L * n, 8L * n + 256)) {
                accents = tenutos = null;
                return;
            }
            accents = new int[n];
            tenutos = new int[n];
        }

        private boolean take(long w, long b) {
            if (disabled || w < 0 || b < 0 || w > work || b > bytes) {
                disabled = true;
                return false;
            }
            work -= w;
            bytes -= b;
            return true;
        }

        void eligible(Glyph g, int n, int mark, Anchor note, byte[] gray, int width, int height) {
            if (disabled || (mark != NoteArticulation.ACCENT && mark != NoteArticulation.TENUTO))
                return;
            if (!compoundContrast(g, gray, width, height)) return;
            // Trust only the positive mark already returned by the existing
            // caller after ALL its gates; do not replace its faint/rounded
            // classifier with a different one. Add raw contrast and whole-CC
            // reproof before any joint attribution.
            // compoundContrast is exactly printedBodyContrast's 8-bit order
            // statistics, cached only for this existing Glyph/raw invocation.
            var bits = eligible.get(g);
            if (bits == null) {
                if (!take(1, 16L * ((size + 63) / 64) + 160)) return;
                bits =
                        new java.util.BitSet[] {
                            new java.util.BitSet(size), new java.util.BitSet(size)
                        };
                eligible.put(g, bits);
            }
            bits[mark == NoteArticulation.ACCENT ? 0 : 1].set(n);
        }

        /** Same paper75th/minimum/upper-median and final inequalities as the
         * unchanged printedBodyContrast; histogram order statistics avoid sort.
         * The caller never writes gray, and this private cache cannot escape
         * one detect invocation. Different raw identity/dimensions abstain.
         */
        private boolean compoundContrast(Glyph g, byte[] gray, int width, int height) {
            if (contrastPlane != null
                    && (contrastPlane != gray
                            || contrastWidth != width
                            || contrastHeight != height)) {
                disabled = true;
                return false;
            }
            if (!take(contrastCount + 1L, 0)) return false;
            for (int i = 0; i < contrastCount; i++)
                if (contrastGlyphs[i] == g) return contrastValues[i] == 1;
            int padding = Math.max(3, Math.max(g.right - g.left + 1, g.bottom - g.top + 1) / 2);
            int x0 = Math.max(0, g.left - padding), x1 = Math.min(width - 1, g.right + padding);
            int y0 = Math.max(0, g.top - padding), y1 = Math.min(height - 1, g.bottom + padding);
            long scope = (long) (x1 - x0 + 1) * (y1 - y0 + 1);
            // Four debits per visited window/body pixel plus fixed histogram
            // initialization/scans. Two 256-bin int arrays and headers prepaid.
            if (!take(4 * scope + 4L * g.count + 2048, 2112)) return false;
            if (contrastCount == contrastGlyphs.length) {
                long capacity = Math.max((long) contrastCount + 1, 2L * contrastGlyphs.length + 8);
                if (capacity > Integer.MAX_VALUE
                        || !take(2 * capacity + 2L * contrastCount, 9 * capacity + 48)) {
                    disabled = true;
                    return false;
                }
                contrastGlyphs = java.util.Arrays.copyOf(contrastGlyphs, (int) capacity);
                contrastValues = java.util.Arrays.copyOf(contrastValues, (int) capacity);
            }
            int[] background = new int[256], tones = new int[256];
            int samples = 0;
            for (int y = y0; y <= y1; y++)
                for (int x = x0; x <= x1; x++) {
                    background[gray[y * width + x] & 255]++;
                    samples++;
                }
            int paper = 255, cumulative = 0;
            for (int tone = 0; tone < 256; tone++) {
                cumulative += background[tone];
                if (cumulative >= Math.ceil(samples * .75)) {
                    paper = tone;
                    break;
                }
            }
            for (int i = 0; i < g.count; i++) tones[gray[g.pixels[i]] & 255]++;
            int minimum = 0;
            while (tones[minimum] == 0) minimum++;
            int median = 255;
            cumulative = 0;
            for (int tone = 0; tone < 256; tone++) {
                cumulative += tones[tone];
                if (cumulative > g.count / 2) {
                    median = tone;
                    break;
                }
            }
            boolean proved =
                    minimum <= paper * .5f
                            || (median - minimum <= Math.max(8, Math.round(paper * .05f))
                                    && paper - median >= 25);
            contrastPlane = gray;
            contrastWidth = width;
            contrastHeight = height;
            contrastGlyphs[contrastCount] = g;
            contrastValues[contrastCount++] = (byte) (proved ? 1 : 2);
            return proved;
        }

        void claim(Glyph g, int owner, int mark) {
            if (disabled || (mark != NoteArticulation.ACCENT && mark != NoteArticulation.TENUTO))
                return;
            if (take(1, 96)) claims.add(new CompoundClaim(g, owner, mark));
        }

        void assignment(int n, int mark) {
            if (!take(1, 0)) return;
            if ((mark & NoteArticulation.ACCENT) != 0) accents[n]++;
            if ((mark & NoteArticulation.TENUTO) != 0) tenutos[n]++;
        }

        void resolve(int[] result, List<Anchor> notes, byte[] gray, int width, int height) {
            if (disabled) return;
            var proposals = new ArrayList<Proposal>();
            var degree = new java.util.IdentityHashMap<Glyph, Integer>();
            for (var a : claims) {
                if (!take(1, 0)) return;
                if (a.mark != NoteArticulation.ACCENT) continue;
                for (var t : claims) {
                    if (!take(1, 0)) return;
                    if (t.mark != NoteArticulation.TENUTO) continue;
                    Proposal p = proposal(a, t, notes, gray, width, height);
                    if (disabled) return;
                    if (p != null) {
                        if (!take(2, 192)) return;
                        proposals.add(p);
                        degree.merge(a.glyph, 1, Integer::sum);
                        degree.merge(t.glyph, 1, Integer::sum);
                    }
                }
            }
            if (!take(2L * size, 8L * size + 64)) return;
            int[] ac = accents.clone(), tc = tenutos.clone();
            for (var p : proposals) {
                if (!take(1, 0)) return;
                if (unresolved.containsKey(p.accent.glyph)
                        || unresolved.containsKey(p.tenuto.glyph)
                        || degree.get(p.accent.glyph) != 1
                        || degree.get(p.tenuto.glyph) != 1) continue;
                if (!take(4L * size, 0)) return;
                adjust(ac, notes, p.accent.owner, -1);
                adjust(tc, notes, p.tenuto.owner, -1);
                adjust(ac, notes, p.owner, 1);
                adjust(tc, notes, p.owner, 1);
            }
            if (!take(size, 0)) return;
            // Commit only after all work succeeds; exhausted/ambiguous metadata
            // never changes the preexisting recognition result.
            for (int n = 0; n < size; n++)
                result[n] =
                        (result[n] & ~(NoteArticulation.ACCENT | NoteArticulation.TENUTO))
                                | (ac[n] > 0 ? NoteArticulation.ACCENT : 0)
                                | (tc[n] > 0 ? NoteArticulation.TENUTO : 0);
        }

        private Proposal unresolved(CompoundClaim a, CompoundClaim t) {
            if (take(2, 128)) {
                unresolved.put(a.glyph, Boolean.TRUE);
                unresolved.put(t.glyph, Boolean.TRUE);
            }
            return null;
        }

        /** Equality of the exact existing chord-assignment sets, not proximity
         * or a selected representative. The caller prepays both full scans.
         */
        private boolean sameAssignment(List<Anchor> notes, int first, int second) {
            if (first == second) return true;
            Anchor a = notes.get(first), b = notes.get(second);
            if (a.staff != b.staff) return false;
            for (Anchor n : notes) {
                boolean before = n.staff == a.staff && Math.abs(n.x - a.x) < a.gap * .45f;
                boolean after = n.staff == b.staff && Math.abs(n.x - b.x) < b.gap * .45f;
                if (before != after) return false;
            }
            return true;
        }

        private void adjust(int[] counts, List<Anchor> notes, int owner, int delta) {
            Anchor a = notes.get(owner);
            for (int n = 0; n < size; n++)
                if (notes.get(n).staff == a.staff && Math.abs(notes.get(n).x - a.x) < a.gap * .45f)
                    counts[n] += delta;
        }

        private Proposal proposal(
                CompoundClaim a,
                CompoundClaim t,
                List<Anchor> notes,
                byte[] gray,
                int width,
                int height) {
            Glyph ga = a.glyph, gt = t.glyph;
            if (ga == gt || Math.abs(ga.left - gt.left) > 1 || Math.abs(ga.right - gt.right) > 1)
                return null;
            int direction = gt.y() > ga.y() ? 1 : -1;
            if (direction > 0 ? ga.bottom >= gt.top : gt.bottom >= ga.top) return null;
            var aa = eligible.get(ga);
            var tt = eligible.get(gt);
            if (aa == null || tt == null) return null;
            if (!take(size, 0)) return null;
            int owner = -1;
            for (int n = aa[0].nextSetBit(0); n >= 0; n = aa[0].nextSetBit(n + 1))
                if (tt[1].get(n)) {
                    Anchor note = notes.get(n);
                    if (direction > 0 ? note.y <= gt.bottom : note.y >= gt.top) continue;
                    float separation = Math.abs(gt.y() - ga.y());
                    // Existing pairedTenuto proposal constants, unchanged.
                    if (Math.abs(gt.x() - ga.x()) > note.gap * .2f
                            || separation < note.gap * .35f
                            || separation > note.gap * 1.2f) continue;
                    if (owner >= 0
                            && (note.staff != notes.get(owner).staff
                                    || Math.abs(note.x - notes.get(owner).x) >= note.gap * .45f))
                        return unresolved(a, t);
                    owner = n;
                }
            if (owner < 0) return null;
            if (!take(4L * size + 2, 0)) return null;
            if (sameAssignment(notes, a.owner, owner) && sameAssignment(notes, t.owner, owner)) {
                // No new attribution is needed. Do NOT claim this unproved
                // potential pair false or remove a degree edge optimistically:
                // both members become unresolved and cannot be borrowed by
                // any competing new assignment. Their legacy bits stay intact.
                return unresolved(a, t);
            }
            int l = Math.min(ga.left, gt.left),
                    r = Math.max(ga.right, gt.right),
                    top = Math.min(ga.top, gt.top),
                    bottom = Math.max(ga.bottom, gt.bottom);
            if (l < 0 || r >= width || top < 0 || bottom >= height) return unresolved(a, t);
            int pad = (int) Math.ceil(notes.get(owner).gap);
            int sl = Math.max(0, l - pad),
                    sr = Math.min(width - 1, r + pad),
                    st = Math.max(0, top - pad),
                    sb = Math.min(height - 1, bottom + pad);
            long scope = (long) (sr - sl + 1) * (sb - st + 1);
            if (!take(80 * scope + 8L * (ga.count + gt.count), 32 * scope + 2048)) return null;
            // This is the EXISTING raw185 faint-chevron connectivity domain,
            // not a change to raw155 ink(), classifier limits or paper tone.
            // Recollect COMPLETE parents; boundary contact always abstains.
            Glyph pa = completeRaw185(ga, gray, width, height, sl, st, sr, sb);
            Glyph pt = completeRaw185(gt, gray, width, height, sl, st, sr, sb);
            // Incomplete parent observation is UNKNOWN for every attribution
            // involving either member; another partner cannot certify it false.
            if (pa == null || pt == null) return unresolved(a, t);
            if (!OpenChevron.matches(
                            pa.pixels, width, pa.left, pa.top, pa.right, pa.bottom, pa.count)
                    || classify(pt, width, notes.get(owner).gap, pt.y() < notes.get(owner).y)
                            != NoteArticulation.TENUTO) return null;
            if (Math.abs(pa.left - pt.left) > 1 || Math.abs(pa.right - pt.right) > 1) return null;
            l = Math.min(pa.left, pt.left);
            r = Math.max(pa.right, pt.right);
            top = Math.min(pa.top, pt.top);
            bottom = Math.max(pa.bottom, pt.bottom);
            long area = (long) (r - l + 1) * (bottom - top + 1);
            java.util.BitSet members = new java.util.BitSet((int) area);
            for (Glyph g : List.of(pa, pt))
                for (int at : g.pixels) {
                    int x = at % width, y = at / width;
                    if (x < l || x > r || y < top || y > bottom || (gray[at] & 255) >= 185)
                        return null;
                    int local = (y - top) * (r - l + 1) + x - l;
                    if (members.get(local)) return null;
                    members.set(local);
                }
            // Every raw pixel in the complete two-part rectangle must belong to
            // these exact components. No unknown flag/beam/text ink is cropped.
            for (int y = top; y <= bottom; y++)
                for (int x = l; x <= r; x++)
                    if ((gray[y * width + x] & 255) < 185
                            && !members.get((y - top) * (r - l + 1) + x - l)) return null;
            return new Proposal(a, t, owner);
        }

        private Glyph completeRaw185(
                Glyph original, byte[] gray, int width, int height, int l, int t, int r, int b) {
            int sw = r - l + 1, area = sw * (b - t + 1);
            boolean[] seen = new boolean[area];
            int[] queue = new int[area];
            int seed = original.pixels[0];
            if ((gray[seed] & 255) >= 185) return null;
            int count = 1, read = 0;
            queue[0] = seed;
            seen[(seed / width - t) * sw + seed % width - l] = true;
            int left = width, right = -1, top = height, bottom = -1;
            while (read < count) {
                int at = queue[read++], x = at % width, y = at / width;
                left = Math.min(left, x);
                right = Math.max(right, x);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y);
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = x + dx, yy = y + dy;
                        if (xx < 0
                                || xx >= width
                                || yy < 0
                                || yy >= height
                                || (gray[yy * width + xx] & 255) >= 185) continue;
                        if (xx < l || xx > r || yy < t || yy > b) return null;
                        int local = (yy - t) * sw + xx - l;
                        if (!seen[local]) {
                            seen[local] = true;
                            queue[count++] = yy * width + xx;
                        }
                    }
            }
            for (int at : original.pixels) {
                int x = at % width, y = at / width;
                if (x < l || x > r || y < t || y > b || !seen[(y - t) * sw + x - l]) return null;
            }
            return new Glyph(
                    left, top, right, bottom, count, java.util.Arrays.copyOf(queue, count));
        }
    }


    /** A dot beside a separately printed upper note cannot shorten a distant lower note. */
    private static boolean augmentationDotAboveDifferentHead(
            Glyph dot, Anchor note, byte[] labels, byte[] prepared, byte[] original,
            int width, int height) {
        float gap = note.gap;
        if (original == null || original == prepared || original.length != labels.length
                || note.y - dot.y() < gap * 4.1f || gap < 10 || gap > 26)
            return false;
        int left = Math.round(dot.x() - gap * 2.20f), right = Math.round(dot.x() - gap * .50f);
        int top = Math.round(dot.y() - gap * .44f), bottom = Math.round(dot.y() + gap * 1.35f);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return false;
        int firstX = right, lastX = left, firstY = bottom, lastY = top;
        int support = 0, darkness = 0, sumX = 0, sumY = 0;
        for (int y = top; y <= bottom; y++) {
            for (int x = left; x <= right; x++) {
                int at = y * width + x;
                if (labels[at] != OmrMeasurePostProcessor.NOTEHEAD) continue;
                firstX = Math.min(firstX, x);
                lastX = Math.max(lastX, x);
                firstY = Math.min(firstY, y);
                lastY = Math.max(lastY, y);
                support++;
                sumX += x;
                sumY += y;
                if ((prepared[at] & 255) < 145 && (original[at] & 255) < 145) darkness++;
            }
        }
        if (support == 0 || darkness < support * .85f || firstX == left || lastX == right
                || firstY == top || lastY == bottom) return false;
        int w = lastX - firstX + 1, h = lastY - firstY + 1;
        float x = (float) sumX / support, y = (float) sumY / support;
        if (w < gap * .88f || w > gap * 1.56f || h < gap * .67f || h > gap * 1.45f
                || support < w * h * .64f || dot.left - lastX < gap * .29f
                || dot.left - lastX > gap * .72f || y - dot.y() < 0 || y - dot.y() > gap * .70f
                || !augmentationHeadUpShaft(prepared, original, width, x, y, gap)) return false;
        // Keep the dot detached from the head and any ledger fringe crossing the space.
        int middle = Math.round(dot.y()), reach = Math.max(1, Math.round(gap * .10f));
        for (int xx = lastX + 1; xx < dot.left; xx++) {
            int ink = 0;
            for (int yy = middle - reach; yy <= middle + reach; yy++)
                if ((prepared[yy * width + xx] & 255) < 145 || (original[yy * width + xx] & 255) < 145)
                    ink++;
            if (ink == 0) return true;
        }
        return false;
    }

    /** Prove the upper shaft without hiding it when a second voice shares the head. */
    private static boolean augmentationHeadUpShaft(
            byte[] prepared, byte[] original, int width, float x, float y, float gap) {
        int top = Math.round(y - gap * 1.86f), bottom = Math.round(y - gap * .43f);
        int left = Math.round(x + gap * .30f), right = Math.round(x + gap * .70f);
        if (top < 0 || left < 1 || right >= width - 1) return false;
        for (int xx = left; xx <= right; xx++) {
            int hits = 0;
            for (int yy = top; yy <= bottom; yy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int at = yy * width + xx + dx;
                    if ((prepared[at] & 255) < 155 && (original[at] & 255) < 165) {
                        hits++;
                        break;
                    }
                }
            }
            if (hits >= (bottom - top + 1) * .91f) return true;
        }
        return false;
    }

    private static boolean durationDot(Glyph glyph, List<Anchor> notes) {
        for (Anchor note : notes) {
            float dx = (glyph.x() - note.x) / note.gap,
                    dy = Math.abs(glyph.y() - note.y) / note.gap;
            if (dx > .4f && dx < 1.8f && dy < .6f) return true;
        }
        return false;
    }

    private static boolean nearHead(Glyph glyph, List<Anchor> notes) {
        for (Anchor note : notes)
            if (Math.abs(glyph.x() - note.x) < note.gap * 1.2f
                    && Math.abs(glyph.y() - note.y) < note.gap * .7f) return true;
        return false;
    }

    /** A positively proved short crossing owns its complete observed thin vertical envelope. */
    private static boolean finiteShaftCrossing(
            byte[] gray,
            int width,
            int height,
            Anchor note,
            Glyph mark,
            int shaftX,
            int row,
            int start,
            int maximumThickness) {
        int limit = Math.max(1, Math.round(note.gap * 1.5f));
        int minX = Math.round(note.x) - limit, maxX = Math.round(note.x) + limit;
        int left = shaftX, right = shaftX;
        while (left > 0 && left >= minX && (gray[row * width + left - 1] & 255) < 225) left--;
        while (right + 1 < width && right <= maxX && (gray[row * width + right + 1] & 255) < 225)
            right++;
        if (left < 1 || right >= width - 1 || left < minX || right > maxX) return false;
        for (int centre = Math.max(maximumThickness, row - maximumThickness);
                centre <= Math.min(height - 1 - maximumThickness, row + maximumThickness);
                centre++) {
            if ((gray[centre * width + Math.round(note.x)] & 255) >= 155
                    || !ArticulationStaffRules.shortLedgerStroke(
                            gray,
                            width,
                            height,
                            note.x,
                            centre,
                            note.gap,
                            mark.bottom + 1,
                            start,
                            note.gap)) continue;
            int shafts = 0;
            boolean complete = true;
            for (int xx = left; xx <= right && complete; xx++) {
                for (int yy = Math.min(row, centre); yy <= Math.max(row, centre); yy++)
                    if ((gray[yy * width + xx] & 255) >= 225) {
                        complete = false;
                        break;
                    }
                int top = row, bottom = row;
                while (top > 0
                        && row - top <= maximumThickness
                        && (gray[(top - 1) * width + xx] & 255) < 225) top--;
                while (bottom + 1 < height
                        && bottom - row <= maximumThickness
                        && (gray[(bottom + 1) * width + xx] & 255) < 225) bottom++;
                if (bottom - top + 1 > maximumThickness) {
                    if (Math.abs(xx - shaftX) >= maximumThickness || ++shafts > maximumThickness)
                        complete = false;
                } else if (top == 0 || bottom == height - 1) complete = false;
            }
            if (complete) return true;
        }
        return false;
    }

    /** An unbeamed quarter can own a distant ruled caret through its complete thin shaft. */
    private static boolean terminatedStemMarcato(
            Glyph mark, Anchor note, byte[] gray, int width, int height) {
        float gap = note.gap;
        if (mark.bottom >= note.y
                || note.y - mark.y() > gap * 6f
                || PrintedStemDirection.detect(gray, width, height, note.x, note.y, gap) != 1)
            return false;
        int headRow = Math.round(note.y), headX = Math.round(note.x);
        int start = Math.round(note.y - gap * .3f);
        int maxWidth = Math.max(1, (int) Math.ceil(gap * .25f));
        for (int offset = Math.round(gap * .3f); offset <= Math.round(gap * .85f); offset++) {
            int x = headX + offset;
            if (x < 1 || x >= width - 1 || start < 0 || headRow >= height) continue;
            boolean connected = true;
            for (int xx = headX; xx <= x; xx++)
                if ((gray[headRow * width + xx] & 255) >= 155) connected = false;
            if (!connected) continue;
            int y = start;
            boolean thin = true;
            while (y > mark.bottom && (gray[y * width + x] & 255) < 155) {
                if (y < note.y - gap * .7f
                        && !ArticulationStaffRules.thinIndependentRule(gray, width, height, x, y, gap)
                        && !finiteShaftCrossing(
                                gray, width, height, note, mark, x, y, start, maxWidth)) {
                    int left = x, right = x;
                    while (left > 0
                            && x - left <= maxWidth
                            && (gray[y * width + left - 1] & 255) < 155) left--;
                    while (right + 1 < width
                            && right - x <= maxWidth
                            && (gray[y * width + right + 1] & 255) < 155) right++;
                    if (right - left + 1 > maxWidth) {
                        thin = false;
                        break;
                    }
                }
                y--;
            }
            int end = y + 1;
            if (!thin
                    || y < 2
                    || y <= mark.bottom
                    || start - end + 1 < gap * 2.5f
                    || end - mark.bottom > gap * 2.5f) continue;
            boolean cap = true;
            for (int yy = y - 2; yy <= y; yy++)
                for (int xx = x - 1; xx <= x + 1; xx++)
                    if ((gray[yy * width + xx] & 255) < 225) cap = false;
            if (cap) return true;
        }
        return false;
    }

    /** A crossbar closes an already observed open interior; a thick peak does not. */
    private static boolean ruledCaretCrossbar(Glyph mark, int width, byte[] gray) {
        int h = mark.bottom - mark.top + 1, w = mark.right - mark.left + 1;
        boolean opened = false;
        int bridges = 0;
        for (int y = mark.top + (int) Math.ceil(h * .2f);
                y <= mark.top + (int) Math.floor(h * .8f);
                y++) {
            int left = Integer.MAX_VALUE, right = -1;
            for (int p : mark.pixels)
                if (p / width == y) {
                    left = Math.min(left, p % width);
                    right = Math.max(right, p % width);
                }
            // Independently removed rule rows supply no glyph evidence.
            if (right < left) continue;
            boolean paper = false, bridge = true;
            for (int x = left; x <= right; x++) {
                int ink = gray[y * width + x] & 255;
                if (x > left && x < right && ink >= 225) paper = true;
                if (ink >= 225) bridge = false;
            }
            if (paper) {
                opened = true;
                bridges = 0;
            } else if (opened && bridge && right - left + 1 >= w * .45f) {
                if (++bridges >= 2) return true;
            } else bridges = 0;
        }
        return false;
    }

    /** A distant marcato needs its head's shaft terminating at a thick attached beam. */
    private static boolean beamOwnedMarcato(
            Glyph mark, Anchor note, byte[] gray, int width, int height) {
        return beamOwnedMarcato(mark, note, gray, width, height, false);
    }

    private static boolean beamOwnedMarcato(
            Glyph mark, Anchor note, byte[] gray, int width, int height, boolean ruleJoined) {
        if (interiorCrossbar(mark, width)) return false;
        int direction = mark.y() < note.y ? -1 : 1;
        int edge = direction < 0 ? mark.bottom : mark.top;
        int head = Math.round(note.y + direction * note.gap * .3f);
        if (head < 0 || head >= height) return false;
        int thickness = Math.max(3, (int) Math.ceil(note.gap * .25f));
        int reach = Math.max(4, Math.round(note.gap * 1.5f));
        int beamSamples = reach + 1;
        int maxBeamMisses = beamSamples - (int) Math.ceil(beamSamples * .95f);
        int centerX = Math.round(note.x);
        for (int side : new int[] {-1, 1})
            for (int offset = Math.round(note.gap * .3f);
                    offset <= Math.round(note.gap * .85f);
                    offset++) {
                int x = centerX + side * offset;
                if (x < 1 || x >= width - 1) continue;
                int hits = 0, previousEndpoint = -1;
                for (int separation =
                                ruleJoined
                                        ? -Math.round(note.gap * .25f)
                                        : Math.max(1, Math.round(note.gap * .25f));
                        separation <= Math.round(note.gap * 2.5f);
                        separation++) {
                    int endpoint = edge - direction * separation;
                    if (endpoint < 0
                            || endpoint + thickness >= height
                            || direction * (endpoint - head) < note.gap * (ruleJoined ? 2.5f : 3f))
                        continue;
                    int total = Math.abs(endpoint - head) + 1;
                    if (previousEndpoint < 0) {
                        for (int y = Math.min(head, endpoint); y <= Math.max(head, endpoint); y++)
                            if ((gray[y * width + x] & 255) < 155) hits++;
                    } else {
                        // Each successive endpoint shortens the same shaft.
                        for (int y = previousEndpoint; y != endpoint; y -= direction)
                            if ((gray[y * width + x] & 255) < 155) hits--;
                    }
                    previousEndpoint = endpoint;
                    if (hits < total * .95f) continue;
                    boolean joined = true;
                    for (int d = 0; d < 3; d++) {
                        int row = direction < 0 ? endpoint + thickness + d : endpoint - 1 - d;
                        if (row < 0 || row >= height || (gray[row * width + x] & 255) >= 155)
                            joined = false;
                    }
                    if (!joined) continue;
                    // The beam must meet the glyph-facing shaft endpoint, not merely
                    // cross a longer shaft or staff rule on the way toward the mark.
                    int firstBeyond = direction < 0 ? 1 : thickness;
                    int look =
                            ruleJoined && separation <= Math.round(note.gap * .25f)
                                    ? Math.max(3, Math.round(note.gap * .6f))
                                    : Math.min(
                                            Math.max(3, Math.round(note.gap * .6f)),
                                            separation - firstBeyond);
                    if (look < 3) continue;
                    int beyondInk = 0;
                    for (int d = firstBeyond; d < firstBeyond + look; d++) {
                        int row = endpoint + direction * d;
                        if (row < 0 || row >= height) {
                            beyondInk = look;
                            break;
                        }
                        if ((gray[row * width + x] & 255) < 155
                                && !ArticulationStaffRules.thinIndependentRule(gray, width, height, x, row, note.gap))
                            if (++beyondInk > look * .25f) break;
                    }
                    if (beyondInk > look * .25f) continue;
                    for (int beamSide = -1; beamSide <= 1; beamSide += 2) {
                        int end = x + beamSide * reach;
                        if (end < 0 || end >= width) continue;
                        boolean thick = true;
                        for (int dy = 0; dy < thickness && thick; dy++) {
                            int pixel = (endpoint + dy) * width + x;
                            int misses = 0;
                            for (int d = 0; d < beamSamples; d++, pixel += beamSide) {
                                if ((gray[pixel] & 255) >= 155 && ++misses > maxBeamMisses) {
                                    thick = false;
                                    break;
                                }
                            }
                        }
                        if (thick) return true;
                    }
                }
            }
        return false;
    }

    /** Original beyond-ink/independent-rule law, with optional work paid before use. */
    static boolean ownedCaretBeyond(
            byte[] gray,
            int width,
            int height,
            Anchor note,
            int left,
            int right,
            int endpoint,
            int thickness,
            int separation,
            PrintedBeamSource.CaretEvidence evidence) {
        int look = Math.min(Math.max(3, Math.round(note.gap * .6f)), separation - 1);
        if (look < 3) return false;
        for (int x = left; x <= right; x++) {
            if (!evidence.take(8L * look + 32, 0)) return false;
            int beyond = 0;
            for (int d = 1; d < 1 + look; d++) {
                int y = endpoint - d;
                if (y < 0 || y >= height) {
                    beyond = look;
                    break;
                }
                if ((gray[y * width + x] & 255) < 155) {
                    // Covers horizontalRuleInk, both sides and all parallel-rule probes.
                    long g = (long) Math.ceil(note.gap);
                    if (!evidence.take(1024L * g * g + 8192, 512)) return false;
                    if (!ArticulationStaffRules.thinIndependentRule(gray, width, height, x, y, note.gap)) beyond++;
                }
            }
            if (beyond <= look * .25f) return true;
        }
        return false;
    }

    /** The paper above an independent guide rule belongs outside the high ledger attack. */
    private static boolean separatedOuterLedgerDot(
            Glyph glyph, Anchor note, byte[] gray, byte[] original, int width, int height) {
        float gap = note.gap;
        if (!Float.isFinite(gap)
                || gap < 6
                || !(note.staffTop - note.y >= gap * 4.25f)
                || note.y - glyph.bottom < gap * 2.5f
                || original == null
                || original.length != gray.length) return false;
        int x = Math.round(glyph.x()), reach = Math.round(gap * 5f);
        int first = Math.max(1, Math.round(glyph.bottom + gap * .65f));
        int last = Math.min(height - 2, Math.round(note.y - gap * .85f));
        if (x - reach < 0 || x + reach >= width) return false;
        int maxThickness = Math.max(2, (int) Math.ceil(gap * .25f));
        int maxBreak = Math.max(1, Math.round(gap * .12f));
        for (int y = first; y <= last; y++) {
            if ((gray[y * width + x] & 255) < 155
                    && thinGuideRule(gray, width, height, x, y, reach, maxThickness, maxBreak)
                    && (original == gray
                            || thinGuideRule(
                                    original, width, height, x, y, reach, maxThickness, maxBreak)))
                return true;
        }
        return false;
    }

    private static boolean thinGuideRule(
            byte[] gray, int width, int height, int x, int y, int reach,
            int maxThickness, int maxBreak) {
        for (int side = -1; side <= 1; side += 2) {
            int thin = 0, missing = 0;
            for (int distance = 0; distance <= reach; distance++) {
                int xx = x + side * distance;
                boolean ink = false;
                for (int row = y - 1; row <= y + 1; row++) {
                    int pixel = row * width + xx;
                    if ((gray[pixel] & 255) < 155
                            && ArticulationStaffRules.thinRuleColumn(gray, width, height, pixel, row, maxThickness)) {
                        ink = true;
                        break;
                    }
                }
                if (ink) {
                    thin++;
                    missing = 0;
                } else if (++missing > maxBreak) return false;
                if (thin + reach - distance < (reach + 1) * .95f) return false;
            }
        }
        return true;
    }

    /** A letter's interior crossbar is not the two open arms of a distant caret. */
    private static boolean interiorCrossbar(Glyph mark, int width) {
        return interiorCrossbar(mark, width, .65f);
    }

    private static boolean interiorCrossbar(Glyph mark, int width, float minimumSpan) {
        int w = mark.right - mark.left + 1, h = mark.bottom - mark.top + 1, consecutive = 0;
        // Rasterized arms can meet for several rows near a small caret's
        // peak. A crossbar must cross the open lower half of its interior.
        for (int y = mark.top + (int) Math.ceil(h * .5f);
                y <= mark.top + (int) Math.floor(h * .8f);
                y++) {
            int left = Integer.MAX_VALUE, right = -1, count = 0;
            for (int pixel : mark.pixels)
                if (pixel / width == y) {
                    left = Math.min(left, pixel % width);
                    right = Math.max(right, pixel % width);
                    count++;
                }
            int span = right < 0 ? 0 : right - left + 1;
            if (span >= w * minimumSpan && count >= span * .9f) {
                if (++consecutive >= 2) return true;
            } else consecutive = 0;
        }
        return false;
    }

    /** A long printed stem and attached beam can own a dot beyond the usual head radius. */
    private static boolean longStemDot(Glyph dot, Anchor note, byte[] gray, int width, int height) {
        int direction = dot.y() < note.y ? -1 : 1;
        int from = Math.round(note.y + direction * note.gap * .3f),
                to = Math.round(dot.y() - direction * note.gap * .65f);
        if (from < 0 || to < 0 || from >= height || to >= height) return false;
        for (int side : new int[] {-1, 1})
            for (int offset = Math.round(note.gap * .3f);
                    offset <= Math.round(note.gap * .85f);
                    offset++) {
                int x = Math.round(note.x) + side * offset;
                if (x < 1 || x >= width - 1) continue;
                int hits = 0, total = Math.abs(to - from) + 1;
                for (int y = Math.min(from, to); y <= Math.max(from, to); y++)
                    if ((gray[y * width + x] & 255) < 155) hits++;
                if (hits < total * .95f) continue;
                for (int y = Math.max(0, to - Math.round(note.gap * .3f));
                        y <= Math.min(height - 1, to + Math.round(note.gap * .3f));
                        y++)
                    for (int beamSide : new int[] {-1, 1}) {
                        int reach = Math.round(note.gap * 1.7f), end = x + beamSide * reach;
                        if (end < 0 || end >= width) continue;
                        int ink = 0;
                        for (int d = 0; d <= reach; d++)
                            if ((gray[y * width + x + beamSide * d] & 255) < 155) ink++;
                        if (ink >= (reach + 1) * .95f) return true;
                    }
            }
        return false;
    }

    /** A detached dash beyond a dot supplies independent portato evidence. */
    private static boolean pairedTenuto(Glyph dot, List<Glyph> glyphs, Anchor note, int width) {
        int direction = dot.y() < note.y ? -1 : 1;
        for (Glyph glyph : glyphs)
            if (glyph != dot
                    && Math.abs(glyph.x() - dot.x()) <= note.gap * .2f
                    && direction * (glyph.y() - dot.y()) >= note.gap * .35f
                    && direction * (glyph.y() - dot.y()) <= note.gap * 1.2f
                    && classify(glyph, width, note.gap, glyph.y() < note.y)
                            == NoteArticulation.TENUTO) return true;
        return false;
    }

    /** The dot under a fermata arch is not a staccato instruction. */
    private static boolean shelteredDot(
            Glyph glyph,
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            float gap,
            float distance,
            boolean independentlyOwned) {
        return shelteredDot(
                glyph, labels, gray, width, height, gap, distance, independentlyOwned, false, false);
    }

    private static boolean shelteredDot(
            Glyph glyph,
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            float gap,
            float distance,
            boolean independentlyOwned,
            boolean certifiedClosedFringe,
            boolean compactLedgerDot) {
        int start = Math.max(1, Math.round(gap * .35f)), end = Math.round(gap * 1.45f);
        int centerY = Math.round(glyph.y());
        for (int direction = -1; direction <= 1; direction += 2) {
            boolean occupied = true;
            for (int bin = -2; bin <= 2; bin++) {
                int x = Math.round(glyph.x() + bin * gap * .3f);
                boolean found = false;
                for (int d = start; x >= 0 && x < width && d <= end; d++) {
                    int y = centerY + direction * d;
                    if (y < 0 || y >= height) continue;
                    int p = y * width + x;
                    // Nearby notation does not shelter a fermata dot.
                    if (labels[p] == OmrMeasurePostProcessor.NOTEHEAD
                            || labels[p] == OmrMeasurePostProcessor.STAFF
                            || labels[p] == OmrMeasurePostProcessor.STEM_OR_REST) continue;
                    if ((gray[p] & 255) < 155 && !ArticulationStaffRules.horizontalStaffInk(gray, width, height, x, y, gap)) {
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    occupied = false;
                    break;
                }
            }
            if (occupied) {
                if (distance > 2.5f
                        && !independentlyOwned
                        && !longStraightShelter(glyph, gray, width, height, gap, direction))
                    return true;
                int dark = 0, core = 0;
                for (int pixel : glyph.pixels) {
                    int tone = gray[pixel] & 255;
                    if (tone <= 130) dark++;
                    if (tone < 155) core++;
                }
                // Only certified closed fringe may use the median of the original dark core.
                int medianIndex = (certifiedClosedFringe && core >= 3 ? core : glyph.pixels.length) / 2;
                if (!compactLedgerDot && dark <= medianIndex
                        || connectedFermataRoof(glyph, labels, gray, width, height, gap, direction))
                    return true;
            }
        }
        return false;
    }

    /** A fermata roof is one compact centered curve, not unrelated scan specks or a long slur. */
    private static boolean connectedFermataRoof(
            Glyph dot,
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            float gap,
            int direction) {
        int l = Math.max(0, Math.round(dot.x() - gap * 1.8f)),
                r = Math.min(width - 1, Math.round(dot.x() + gap * 1.8f));
        int a = Math.round(dot.y() + direction * gap * .30f),
                b = Math.round(dot.y() + direction * gap * 1.7f);
        int t = Math.max(0, Math.min(a, b)), bottom = Math.min(height - 1, Math.max(a, b));
        int w = r - l + 1, h = bottom - t + 1;
        if (w < 3 || h < 3) return false;
        boolean[] valid = new boolean[w * h];
        int[] queue = new int[w * h];
        for (int y = t; y <= bottom; y++)
            for (int x = l; x <= r; x++) {
                int p = y * width + x;
                byte label = labels[p];
                valid[(y - t) * w + x - l] =
                        (gray[p] & 255) < 155
                                && label != OmrMeasurePostProcessor.NOTEHEAD
                                && label != OmrMeasurePostProcessor.STAFF
                                && label != OmrMeasurePostProcessor.STEM_OR_REST
                                && !ArticulationStaffRules.horizontalStaffInk(gray, width, height, x, y, gap);
            }
        for (int seed = 0; seed < valid.length; seed++) {
            if (!valid[seed]) continue;
            int read = 0, count = 1, minX = w, maxX = 0, minY = h, maxY = 0;
            boolean clipped = false;
            queue[0] = seed;
            valid[seed] = false;
            while (read < count) {
                int at = queue[read++], x = at % w, y = at / w;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                if (x == 0 || x == w - 1 || (direction < 0 ? y == 0 : y == h - 1)) clipped = true;
                // A one-pixel antialias gap must not split a genuine roof.
                int firstX = Math.max(0, x - 2), lastX = Math.min(w - 1, x + 2);
                int lastY = Math.min(h - 1, y + 2);
                for (int ny = Math.max(0, y - 2); ny <= lastY; ny++) {
                    int row = ny * w;
                    for (int next = row + firstX; next <= row + lastX; next++) {
                        if (valid[next]) {
                            valid[next] = false;
                            queue[count++] = next;
                        }
                    }
                }
            }
            if (!clipped
                    && count >= gap
                    && maxX - minX >= gap
                    && maxY - minY >= gap * .20f
                    && count < (maxX - minX + 1) * (maxY - minY + 1) * .55f
                    && Math.abs(l + (minX + maxX) * .5f - dot.x()) <= gap * .35f
                    && l + minX <= dot.x() - gap * .45f
                    && l + maxX >= dot.x() + gap * .45f
                    && FermataRasterEvidence.curvedRoof(queue, count, w, minX, maxX, gap, direction)) {
                var roof = new Glyph(minX, minY, maxX, maxY, count, Arrays.copyOf(queue, count));
                if (!angularFermataRoof(roof, w, gap, direction < 0)
                        && !(direction < 0 && ArticulationBowInk.completeDownBowShape(roof, w))) return true;
            }
        }
        return false;
    }

    /** A rounded roof widens near its crown; a narrow two-arm caret does not. */
    private static boolean angularFermataRoof(Glyph g, int width, float gap, boolean above) {
        if (classify(g, width, gap, above) != NoteArticulation.MARCATO) return false;
        int h = g.bottom - g.top + 1, w = g.right - g.left + 1;
        int[] left = new int[h], right = new int[h];
        Arrays.fill(left, Integer.MAX_VALUE);
        Arrays.fill(right, -1);
        for (int p : g.pixels) {
            int y = p / width - g.top, x = p % width;
            left[y] = Math.min(left[y], x);
            right[y] = Math.max(right[y], x);
        }
        int rows = 0;
        double span = 0;
        for (int y = 0; y < h; y++) {
            float depth = (above ? y : h - 1 - y) / (float) Math.max(1, h - 1);
            if (depth >= .4f && depth <= .6f && right[y] >= left[y]) {
                span += right[y] - left[y] + 1;
                rows++;
            }
        }
        return rows >= 2 && span / rows <= w * .62f;
    }

    /** A long shallow beam/slur is not the compact arch belonging to a fermata dot. */
    private static boolean longStraightShelter(
            Glyph dot, byte[] gray, int width, int height, float gap, int direction) {
        int reach = Math.round(gap * 2), center = Math.round(dot.x());
        if (center - reach < 0 || center + reach >= width) return false;
        for (int d = Math.max(1, Math.round(gap * .35f)); d <= Math.round(gap * 1.45f); d++) {
            int middle = Math.round(dot.y()) + direction * d;
            for (int rise = -4; rise <= 4; rise++) {
                int hits = 0, total = 0;
                for (int x = center - reach; x <= center + reach; x++) {
                    int y = middle + Math.round((x - center) * rise * .05f);
                    if (y < 1 || y >= height - 1) continue;
                    total++;
                    if ((gray[y * width + x] & 255) < 155
                            || (gray[(y - 1) * width + x] & 255) < 155
                            || (gray[(y + 1) * width + x] & 255) < 155) hits++;
                }
                if (total >= reach * 2 && hits >= total * .95f) return true;
            }
        }
        return false;
    }

    /** A tapered dark part of an attached shaft does not supply a detached wedge. */
    private static boolean attachedMarkStem(
            Glyph glyph, Anchor note, byte[] gray, int width, int height) {
        float gap = note.gap;
        if (!Float.isFinite(gap)
                || gap < 6
                || glyph.right - glyph.left + 1 > gap * .45f
                || glyph.bottom - glyph.top + 1 < gap * .4f) return false;
        int direction = glyph.y() < note.y ? -1 : 1;
        int head = Math.round(note.y), end = direction < 0 ? glyph.top : glyph.bottom;
        if (Math.abs(end - head) < gap * .9f
                || Math.abs(glyph.x() - note.x) < gap * .3f
                || Math.abs(glyph.x() - note.x) > gap * .85f) return false;
        int first = Math.min(head, end), last = Math.max(head, end);
        if (first < 0 || last >= height) return false;
        int threshold =
                BeamInkThreshold.at(gray, width, height, Math.round(glyph.x()), first, last, gap)
                        + 5;
        for (int x = Math.max(1, glyph.left - 1); x <= Math.min(width - 2, glyph.right + 1); x++) {
            int hit = 0, longestGap = 0, missing = 0;
            for (int y = first; y <= last; y++) {
                boolean ink = false;
                for (int dx = -1; dx <= 1; dx++)
                    if ((gray[y * width + x + dx] & 255) < threshold) ink = true;
                if (ink) {
                    hit++;
                    missing = 0;
                } else longestGap = Math.max(longestGap, ++missing);
            }
            if (hit >= (last - first + 1) * .95f && longestGap <= 1) return true;
        }
        return false;
    }

    /** A short dark dash can be only the surviving core of a faded ledger line. */
    private static boolean ledgerStackDash(
            Glyph glyph, Anchor note, byte[] gray, int width, int height) {
        float gap = note.gap;
        if (!Float.isFinite(gap)
                || gap < 6
                || glyph.bottom - glyph.top + 1 > gap * .25f
                || Math.abs(glyph.x() - note.x) > gap * .5f) return false;
        float distance = (glyph.y() - note.y) / gap;
        if (Math.abs(distance) < .7f
                || Math.abs(distance) > 3.2f
                || Math.abs(distance * 2 - Math.round(distance * 2)) > .25f) return false;
        int direction = distance < 0 ? -1 : 1;
        int stemTop = Math.round(Math.min(glyph.y(), glyph.y() + direction * 2 * gap) - gap * .5f);
        int stemBottom =
                Math.round(Math.max(glyph.y(), glyph.y() + direction * 2 * gap) + gap * .5f);
        for (int line = 0; line < 3; line++)
            if (!ArticulationStaffRules.shortLedgerStroke(
                    gray,
                    width,
                    height,
                    note.x,
                    glyph.y() + direction * line * gap,
                    gap,
                    stemTop,
                    stemBottom,
                    gap)) return false;
        return true;
    }

    /** Compact outer ledgers must continue into a complete, thin five-rule staff.
     * Isolated short dashes retain their articulation meaning without that evidence. */
    private static boolean compactLedgerStaff(
            Glyph glyph, Anchor note, byte[] gray, int width, int height) {
        float gap = note.gap;
        if (!Float.isFinite(gap)
                || gap < 6
                || glyph.bottom - glyph.top + 1 > gap * .25f
                || glyph.right - glyph.left + 1 < gap * 1.3f
                || Math.abs(glyph.x() - note.x) > gap * .5f) return false;
        float distance = (glyph.y() - note.y) / gap;
        if (Math.abs(distance) < .7f
                || Math.abs(distance) > 3.2f
                || Math.abs(distance * 2 - Math.round(distance * 2)) > .25f) return false;
        int direction = distance < 0 ? -1 : 1;
        float span = Math.min(gap, Math.max(gap * .6f, (glyph.right - glyph.left) * .5f));
        int stemTop = Math.round(Math.min(glyph.y(), glyph.y() + direction * 2 * gap) - gap * .5f);
        int stemBottom =
                Math.round(Math.max(glyph.y(), glyph.y() + direction * 2 * gap) + gap * .5f);
        for (int start = 1; start <= 3; start++) {
            boolean complete = true;
            for (int line = 0; line < start; line++)
                if (!ArticulationStaffRules.shortLedgerStroke(
                        gray,
                        width,
                        height,
                        note.x,
                        glyph.y() + direction * line * gap,
                        gap,
                        stemTop,
                        stemBottom,
                        span)) {
                    complete = false;
                    break;
                }
            if (!complete) continue;
            for (int line = 0; line < 5; line++) {
                int x = Math.round(note.x),
                        y = Math.round(glyph.y() + direction * (start + line) * gap);
                // Raw broad rails need both horizontal continuity and bright vertical flanks.
                if (!ArticulationStaffRules.completeStaffRail(gray, width, height, x, y, gap, stemTop, stemBottom)) {
                    complete = false;
                    break;
                }
            }
            if (complete) return true;
        }
        return false;
    }

    /** Exact emitted glyph and every required ledger in a complete raw five-rule
     * raster frame. Unsupported/faint/partial marks and rival owners keep TENUTO. */
    private static boolean completeRasterLedger(
            Glyph glyph, Anchor note, List<Anchor> notes, byte[] gray, int width, int height) {
        for (Anchor other : notes) {
            if (other == note
                    || Math.abs(other.x - note.x) < .1f * note.gap
                            && Math.abs(other.y - note.y) < .1f * note.gap) continue;
            if (!Float.isFinite(other.x + other.y + other.gap) || other.gap < 6) return false;
            float distance = Math.abs(glyph.y() - other.y) / other.gap;
            if (Math.abs(glyph.x() - other.x) <= other.gap * .7f
                    && distance >= .7f
                    && distance <= 3.2f) return false;
        }
        var proof =
                RasterPhaseLedgerOwnership.prove(
                        gray, width, height, glyph.pixels, note.x, note.y, note.gap);
        return proof != null
                && proof.matches(gray, width, height, glyph.pixels, note.x, note.y, note.gap);
    }

    static boolean bilateralRuleInk(byte[] gray, int width, int height, int x, int y,
            int near, int far, int threshold, float coverage) {
        int samples = far - near + 1;
        if (samples <= 0 || x - far < 0 || x + far >= width) return false;
        int firstRow = Math.max(0, y - 1) * width;
        int lastRow = Math.min(height - 1, y + 1) * width;
        float requiredHits = samples * coverage;
        long bias = SeedToneWords.BYTE_ONES * (threshold - 128L);
        for (int direction = -1; direction <= 1; direction += 2) {
            int hits = 0, d = near;
            if (threshold >= 128 && threshold <= 255) {
                for (; d <= far - 7; d += 8) {
                    int left = direction < 0 ? x - d - 7 : x + d;
                    long paper = SeedToneWords.HIGH_BITS;
                    for (int row = firstRow; row <= lastRow; row += width) {
                        long tone = (long) SeedToneWords.GRAY.get(gray, row + left);
                        paper &= ((tone | SeedToneWords.HIGH_BITS) - bias) & tone;
                    }
                    hits += Long.bitCount(SeedToneWords.HIGH_BITS ^ paper);
                    if (hits >= requiredHits) break;
                    if (hits + (far - d - 7) < requiredHits) return false;
                }
                if (hits >= requiredHits) continue;
            }
            for (; d <= far; d++) {
                int xx = x + direction * d;
                for (int row = firstRow; row <= lastRow; row += width)
                    if ((gray[row + xx] & 255) < threshold) {
                        hits++;
                        break;
                    }
                if (hits >= requiredHits) break;
                if (hits + (far - d) < requiredHits) return false;
            }
        }
        return true;
    }

    /** A complete finite dash cannot borrow disconnected flank ink to become a staff rule.
     * The existing dark-core classifier and all earlier ownership guards have already passed.
     * Account for its entire component at the same threshold used by the rule veto; retain
     * independent parallel staff rules even when a dropout separates the candidate row.
     */
    private static boolean paperSeparatedTenuto(
            Glyph core, Anchor note, List<Anchor> notes, byte[] gray, int width, int height) {
        float gap = note.gap;
        if (gray == null
                || width <= 0
                || height <= 0
                || gray.length != (long) width * height
                || !Float.isFinite(gap)
                || !Float.isFinite(note.x)
                || !Float.isFinite(note.y)
                || gap < 6
                || gap > Math.min(width, height)
                || note.staff < 0
                || core.left < 1
                || core.top < 1
                || core.right >= width - 1
                || core.bottom >= height - 1
                || core.count < 1
                || core.pixels.length != core.count) return false;
        int maxWidth = (int) Math.floor(gap * 1.65f + 1),
                maxHeight = (int) Math.floor(gap * .4f + 1);
        if (core.right - core.left + 1 > maxWidth || core.bottom - core.top + 1 > maxHeight)
            return false;
        int left = (int) Math.max(0L, (long) core.left - maxWidth),
                right = (int) Math.min(width - 1L, (long) core.right + maxWidth),
                top = (int) Math.max(0L, (long) core.top - maxHeight),
                bottom = (int) Math.min(height - 1L, (long) core.bottom + maxHeight);
        int w = right - left + 1, h = bottom - top + 1;
        long cells = (long) w * h;
        if (cells < 1 || cells > Integer.MAX_VALUE) return false;
        int seed = core.pixels[0], sx = seed % width, sy = seed / width;
        if (sx < left || sx > right || sy < top || sy > bottom || (gray[seed] & 255) >= 235)
            return false;
        boolean[] seen = new boolean[(int) cells];
        int[] queue = new int[(int) cells];
        int read = 0, size = 1, minX = sx, maxX = sx, minY = sy, maxY = sy;
        queue[0] = (sy - top) * w + sx - left;
        seen[queue[0]] = true;
        while (read < size) {
            int at = queue[read++], x = left + at % w, y = top + at / w;
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
            if (maxX - minX + 1 > maxWidth || maxY - minY + 1 > maxHeight) return false;
            if (x == 0 || x == width - 1 || y == 0 || y == height - 1) return false;
            for (int dy = -1; dy <= 1; dy++)
                for (int dx = -1; dx <= 1; dx++) {
                    int xx = x + dx, yy = y + dy;
                    if ((gray[yy * width + xx] & 255) >= 235) continue;
                    if (xx < left || xx > right || yy < top || yy > bottom) return false;
                    int next = (yy - top) * w + xx - left;
                    if (!seen[next]) {
                        seen[next] = true;
                        queue[size++] = next;
                    }
                }
        }
        // Every original core pixel and every foreground island in the full body is accounted.
        for (int pixel : core.pixels) {
            int x = pixel % width, y = pixel / width;
            if (x < left || x > right || y < top || y > bottom || !seen[(y - top) * w + x - left])
                return false;
        }
        for (int y = minY; y <= maxY; y++)
            for (int x = minX; x <= maxX; x++)
                if ((gray[y * width + x] & 255) < 235 && !seen[(y - top) * w + x - left])
                    return false;
        // Full paper on every side proves finite bounds rather than a clipped line.
        for (int x = minX - 1; x <= maxX + 1; x++)
            if ((gray[(minY - 1) * width + x] & 255) < 235
                    || (gray[(maxY + 1) * width + x] & 255) < 235) return false;
        for (int y = minY; y <= maxY; y++)
            if ((gray[y * width + minX - 1] & 255) < 235
                    || (gray[y * width + maxX + 1] & 255) < 235) return false;
        float cx = (minX + maxX) * .5f, cy = (minY + maxY) * .5f;
        if (Math.abs(cx - note.x) > gap * .7f
                || Math.abs(cy - note.y) < gap * .7f
                || Math.abs(cy - note.y) > gap * 3f) return false;
        // A bent foreign staff can defeat the old glyph-centered row grid. Its raw
        // independent rails and actual fifth-member support must be accounted first.
        if (FiniteTenutoStaffCounter.inspect(
                        gray, width, height, core.pixels, minX, minY, maxX, maxY, gap, notes)
                != FiniteTenutoStaffCounter.Decision.CLEAR) return false;
        // The current row already passed the original raw/contrasted rule veto. Four other
        // independent parallel raw rules preserve staff ownership despite a short paper dropout.
        for (int first = 0; first < 5; first++) {
            boolean complete = true;
            for (int line = 0; line < 5; line++) {
                if (line == first) continue;
                int y = Math.round(cy + (line - first) * gap);
                int x = Math.round(cx);
                boolean parallel =
                        ArticulationStaffRules.completeStaffRail(gray, width, height, x, y, gap, -1, -1)
                                || (ArticulationStaffRules.horizontalRuleInk(gray, width, height, x, y, gap, 235, .50f)
                                        && ArticulationStaffRules.contrastedHorizontalRule(
                                                gray, width, height, x, y, gap));
                if (!parallel) {
                    complete = false;
                    break;
                }
            }
            if (complete
                    && !ArticulationStaffRules.registeredCounterBorrowsFourRails(
                            gray, width, height, note.track, note.x, cx, minY, maxY, cy, gap, first))
                return false;
        }
        return true;
    }

    /** Antialiased outer pixels need not fill an entire bounding-box row. */
    private static boolean roundedTenuto(Glyph g, int width, float gap) {
        int w = g.right - g.left + 1, h = g.bottom - g.top + 1;
        if (w < gap * .65f || w > gap * 1.65f + 1 || h > gap * .4f + 1 || w / (float) h < 3.5f)
            return false;
        int[] rows = new int[h];
        for (int p : g.pixels) rows[p / width - g.top]++;
        int top = 0, bottom = h - 1;
        if (rows[top] < w * .25f) top++;
        if (bottom > top && rows[bottom] < w * .25f) bottom--;
        int count = 0, wide = 0;
        for (int y = top; y <= bottom; y++) {
            count += rows[y];
            if (rows[y] >= w * .75f) wide++;
        }
        return bottom >= top && wide >= 2 && count > w * (bottom - top + 1) * .7f;
    }

    private static int classify(Glyph g, int width, float gap, boolean above) {
        float w = g.right - g.left + 1, h = g.bottom - g.top + 1;
        float density = g.count / (w * h);
        if (w >= gap * .26f
                && w <= gap * .62f
                && h >= gap * .26f
                && h <= gap * .62f
                && g.count >= gap * gap * .065f
                && w / h > .65f
                && w / h < 1.55f
                && density > .6f) return NoteArticulation.STACCATO;
        if (w >= gap * .65f && w <= gap * 1.65f && h <= gap * .4f && w / h >= 3.5f && density > .7f)
            return NoteArticulation.TENUTO;
        // A fractional staff gap and two rasterized outer edges can make an
        // otherwise complete accent one pixel wider than its scaled bound.
        if (w >= gap * .75f
                && w <= gap * 2.1f + 1
                && h >= gap * .35f
                && h <= gap * 1.25f
                && w / h >= 1.25f
                && fit(g, width, 0)) return NoteArticulation.ACCENT;
        // A V above a note is an up-bow. Only an upward peak above / downward peak below
        // may be marcato; flat-topped down-bow squares fail the two-line fit.
        if (w >= gap * .5f
                && w <= gap * 1.3f
                && h >= gap * .6f
                && h <= gap * 1.7f
                && h / w >= .8f
                && chevronVertical(g, width, above)) return NoteArticulation.MARCATO;
        if (w >= gap * .18f
                && w <= gap * .65f
                && h >= gap * .7f
                && h <= gap * 1.65f
                && (h / w >= 1.8f || (h + 1 >= 1.8f * (w - 1) && filledTaper(g, width, above)))
                && density > .45f
                && density < .82f
                && wedge(g, width, above)) return NoteArticulation.STACCATISSIMO;
        return 0;
    }

    private static boolean chevronVertical(Glyph g, int width, boolean above) {
        return fit(g, width, above ? 1 : 2);
    }

    /** Both precision and coverage matter: a slur, text letter or isolated slash is not a >. */
    /** Rounded-arm recovery is only for detached marks, never the head-demotion path. */
    private static int roundedAngular(Glyph g, int width, float gap, boolean above) {
        float w = g.right - g.left + 1, h = g.bottom - g.top + 1;
        if (w >= gap * .75f
                && w <= gap * 2.1f + 1
                && h >= gap * .35f
                && h <= gap * 1.25f
                && w / h >= 1.25f
                && (RoundedAngularArticulation.matches(
                                g.pixels, width, g.left, g.top, g.right, g.bottom, 0)
                        || TiltedOpenChevron.matches(
                                g.pixels, width, g.left, g.top, g.right, g.bottom)))
            return NoteArticulation.ACCENT;
        if (w >= gap * .5f
                && w <= gap * 1.3f
                && h >= gap * .6f
                && h <= gap * 1.7f
                && h / w >= .8f
                && RoundedAngularArticulation.matches(
                        g.pixels, width, g.left, g.top, g.right, g.bottom, above ? 1 : 2))
            return NoteArticulation.MARCATO;
        // Detached carets can have broad arms. Keep the two-arm ink proof and
        // open interior instead of identifying them by a narrow aspect ratio.
        if (above
                && w >= gap * .5f
                && w <= gap * 2.1f + 1
                && h >= gap * .6f
                && h <= gap * 1.7f
                && h / w >= .45f
                && openPeak(g, width)
                && RoundedAngularArticulation.matchesOpen(
                        g.pixels, width, g.left, g.top, g.right, g.bottom, 1)
                && !interiorCrossbar(g, width, .45f)) return NoteArticulation.MARCATO;
        return 0;
    }

    private static boolean openPeak(Glyph glyph, int width) {
        int[] mirrored = new int[glyph.count];
        for (int i = 0; i < mirrored.length; i++) {
            int pixel = glyph.pixels[i];
            mirrored[i] = (glyph.top + glyph.bottom - pixel / width) * width + pixel % width;
        }
        return upBowShape(
                new Glyph(glyph.left, glyph.top, glyph.right, glyph.bottom, glyph.count, mirrored),
                width);
    }

    private static boolean fit(Glyph g, int width, int kind) {
        int hits = 0;
        int binCount = Math.min(12, kind == 0 ? g.bottom - g.top + 1 : g.right - g.left + 1);
        boolean[] bins = new boolean[binCount];
        for (int p : g.pixels) {
            double x = (p % width - g.left) / (double) Math.max(1, g.right - g.left);
            double y = (p / width - g.top) / (double) Math.max(1, g.bottom - g.top);
            double a, b;
            if (kind == 0) {
                a = x;
                b = y;
            } else {
                a = kind == 1 ? 1 - y : y;
                b = x;
            }
            double expected = 1 - 2 * Math.abs(b - .5);
            // Small printed accents have antialiased, rounded stroke edges. Allow less than
            // one source pixel of edge rounding while retaining two-arm coverage.
            double tolerance =
                    .22 + .75 / Math.max(1, kind == 0 ? g.right - g.left : g.bottom - g.top);
            if (Math.abs(a - expected) < tolerance) {
                hits++;
                bins[Math.min(binCount - 1, (int) (b * binCount))] = true;
            }
        }
        int covered = 0;
        for (boolean bin : bins) if (bin) covered++;
        return hits >= g.count * .78 && covered >= Math.ceil(binCount * 10d / 12);
    }

    /** Complete chevron recovery may retain a pale bridge on darker photographed paper. */
    private static List<Glyph> shadedAccentGlyphs(
            byte[] gray, byte[] paper, int width, int height, GlyphFloodScratch scratch) {
        List<Glyph> result = new ArrayList<>();
        for (Glyph glyph : faintAccentGlyphs(paper, width, height, scratch, 235, 200)) {
            int pad =
                    Math.max(
                            3,
                            Math.max(glyph.right - glyph.left + 1, glyph.bottom - glyph.top + 1)
                                    / 2);
            if (accentPaperTone(gray, width, height, glyph, pad, 185)
                    && printedBodyContrast(glyph, gray, width, height))
                result.add(glyph);
        }
        return result;
    }

    private record SoftMarks(List<Glyph> accents, List<Glyph> peaks) {}

    private static float medianArticulationGap(List<Anchor> notes) {
        float[] gaps = new float[notes.size()];
        int n = 0;
        for (Anchor note : notes)
            if (Float.isFinite(note.gap) && note.gap > 0) gaps[n++] = note.gap;
        if (n == 0) return Float.NaN;
        Arrays.sort(gaps, 0, n);
        return gaps[n / 2];
    }

    /** Soft paper retains complete chevrons and carets without widening their meaning. */
    private static SoftMarks softShadedDirectionBodies(
            byte[] gray, byte[] paper, byte[] seedInk, int width, int height, float gap,
            GlyphFloodScratch scratch) {
        List<Glyph> accents = new ArrayList<>(), peaks = new ArrayList<>();
        var components = new BoundedPaperComponents(paper, width, height, 185, scratch);
        int size;
        while ((size = components.next(8)) != 0) {
            int[] queue = scratch.queue;
            int left = components.left, right = components.right, top = components.top, bottom = components.bottom;
            int dark = 0, softDark = 0;
            int required = Math.max(3, Math.round(size * .18f) - 1);
            for (int i = 0; i < size && (dark < required || softDark < required); i++) {
                int at = queue[i];
                if ((seedInk[at] & 255) < 200) dark++;
                if ((paper[at] & 255) < 155) softDark++;
            }
            if (softDark < required) continue;
            boolean accent = OpenChevron.matches(queue, width, left, top, right, bottom, size);
            if (dark < required
                    && (!accent
                            || !ArticulationGlyphFlood.connectedStrongSeedStroke(
                                    queue, size, width, left, top, right, bottom, seedInk, gap)))
                continue;
            Glyph glyph =
                    new Glyph(left, top, right, bottom, size, java.util.Arrays.copyOf(queue, size));
            boolean peak =
                    !interiorCrossbar(glyph, width, .45f)
                            && (classify(glyph, width, gap, true) == NoteArticulation.MARCATO
                                    || roundedAngular(glyph, width, gap, true)
                                            == NoteArticulation.MARCATO);
            if (!accent && !peak) continue;
            int pad = Math.max(3, Math.max(right - left + 1, bottom - top + 1) / 2);
            if (!accentPaperTone(gray, width, height, glyph, pad, 240)
                    || !printedBodyContrast(glyph, gray, width, height)) continue;
            if (accent) accents.add(glyph);
            if (peak) peaks.add(glyph);
        }
        return new SoftMarks(accents, peaks);
    }

    private static boolean accentPaperTone(
            byte[] gray, int width, int height, Glyph glyph, int pad, int upperTone) {
        return ArticulationGlyphFlood.accentPaperTone(gray, width, height, glyph.left, glyph.top, glyph.right, glyph.bottom, pad, upperTone);
    }

    /** Recover only complete open chevrons; pale ink never becomes a dot or dash. */
    private static List<Glyph> faintAccentGlyphs(
            byte[] gray, int width, int height, GlyphFloodScratch scratch) {
        return faintAccentGlyphs(gray, width, height, scratch, 185, 155);
    }

    private static List<Glyph> faintAccentGlyphs(
            byte[] gray,
            int width,
            int height,
            GlyphFloodScratch scratch,
            int threshold,
            int darkThreshold) {
        var components = new BoundedPaperComponents(gray, width, height, threshold, scratch);
        List<Glyph> result = new ArrayList<>();
        int count;
        while ((count = components.next(8)) != 0) {
            int[] queue = scratch.queue;
            // A proved pair can lose one dark edge pixel to antialiasing.
            int requiredDark = Math.max(3, Math.round(count * .18f) - 1);
            int dark = 0;
            for (int i = 0; i < count && dark < requiredDark; i++) {
                if ((gray[queue[i]] & 255) < darkThreshold) dark++;
            }
            if (dark < requiredDark) continue;
            int left = components.left, top = components.top;
            int right = components.right, bottom = components.bottom;
            if (OpenChevron.matches(queue, width, left, top, right, bottom, count)) {
                result.add(new Glyph(left, top, right, bottom, count, Arrays.copyOf(queue, count)));
            }
        }
        return result;
    }

    private static List<Glyph> rawFaintAccents(
            byte[] gray, int width, int height, GlyphFloodScratch scratch,
            List<Glyph> glyphs, java.util.IdentityHashMap<Glyph, Integer> joinedOwners) {
        if (hasFaintOnlyInk(gray)) return faintAccentGlyphs(gray, width, height, scratch);

        // Both thresholds selected identical pixels. Reuse whole dark components in
        // flood order. Partitioned marks came from a component outside the size cap.
        List<Glyph> accents = new ArrayList<>();
        for (Glyph g : glyphs) {
            if (g.count < 8 || joinedOwners.containsKey(g)) continue;
            if (OpenChevron.matches(g.pixels, width, g.left, g.top, g.right, g.bottom)) {
                accents.add(new Glyph(g.left, g.top, g.right, g.bottom, g.count, g.pixels.clone()));
            }
        }
        return accents;
    }

    private static boolean hasFaintOnlyInk(byte[] gray) {
        long low = SeedToneWords.BYTE_ONES * (155 - 128);
        long high = SeedToneWords.BYTE_ONES * (185 - 128);
        int p = 0;
        for (; p <= gray.length - Long.BYTES; p += Long.BYTES) {
            long word = (long) SeedToneWords.GRAY.get(gray, p);
            // Set each high bit before subtracting so comparisons cannot borrow across bytes.
            long biased = word | SeedToneWords.HIGH_BITS;
            if ((((biased - low) ^ (biased - high)) & word & SeedToneWords.HIGH_BITS) != 0)
                return true;
        }
        for (; p < gray.length; p++) {
            int shade = gray[p] & 255;
            if (shade >= 155 && shade < 185) return true;
        }
        return false;
    }

    private static final class SeedToneWords {
        static final java.lang.invoke.VarHandle GRAY = java.lang.invoke.MethodHandles.byteArrayViewVarHandle(
                long[].class, java.nio.ByteOrder.nativeOrder());
        static final long BYTE_ONES = 0x0101010101010101L;
        static final long HIGH_BITS = 0x8080808080808080L;
    }

    private static boolean wedge(Glyph g, int width, boolean above) {
        int broad = 0, tip = 0;
        for (int p : g.pixels) {
            double y = (p / width - g.top) / (double) Math.max(1, g.bottom - g.top);
            if (!above) y = 1 - y;
            if (y < .33) broad++;
            if (y > .67) tip++;
        }
        return broad >= tip * 1.6 && tip > 0;
    }

    /** A mislabeled wedge must be solid and taper continuously toward its note. */
    private static boolean filledTaper(Glyph glyph, int width, boolean above) {
        int h = glyph.bottom - glyph.top + 1;
        int[] rows = new int[h], spans = new int[h];
        int[] left = new int[h], right = new int[h];
        java.util.Arrays.fill(left, Integer.MAX_VALUE);
        java.util.Arrays.fill(right, -1);
        for (int pixel : glyph.pixels) {
            int row = pixel / width - glyph.top, x = pixel % width;
            if (!above) row = h - 1 - row;
            rows[row]++;
            left[row] = Math.min(left[row], x);
            right[row] = Math.max(right[row], x);
        }
        // A fractional outer edge can leave a partial row above the broad
        // face. Ignore only that single partial row, inside the following face;
        // a neck or a separate scan speck must still fail the continuous taper.
        int first =
                h >= 3
                                && rows[0] > 0
                                && rows[1] >= 4
                                && rows[0] <= rows[1] * .8f
                                && left[0] >= left[1]
                                && right[0] <= right[1]
                        ? 1
                        : 0;
        int decreases = 0;
        for (int row = first; row < h; row++) {
            spans[row] = right[row] - left[row] + 1;
            if (rows[row] == 0 || rows[row] < spans[row] * .9f) return false;
            if (row > first) {
                if (spans[row] > spans[row - 1] + 1) return false;
                if (spans[row] < spans[row - 1]) decreases++;
            }
        }
        return spans[first] >= spans[h - 1] * 2 && decreases >= 2;
    }
}
