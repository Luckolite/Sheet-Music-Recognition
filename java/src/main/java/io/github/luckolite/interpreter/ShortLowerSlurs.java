// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** Resolves short below-staff slurs where a single full-staff fit loses the local slope. */
final class ShortLowerSlurs {
    private ShortLowerSlurs() {}

    static ScoreSlurSource append(ScoreSlurSource source, int page, ScorePageInterpretation score,
            List<PrintedSlurOwners.Head> heads, byte[] original, byte[] prepared, byte[] labels,
            int width, int height) {
        if (original == null || original == prepared || original.length != (long) width * height
                || prepared.length != original.length || labels == null) return source;
        var spans = new ArrayList<>(source.spans());
        var pending = new ArrayList<>(source.candidates());
        var notes = score.notes();
        int remaining = 40;
        for (int i = 1; i < heads.size(); i++) {
            var first = heads.get(i - 1);
            var last = heads.get(i);
            boolean lowerStaff = first.staffCount() == 2 && first.staffIndex() == 1
                    && last.staffCount() == 2 && last.staffIndex() == 1 && first.voice() == last.voice();
            if (last.owner() != first.owner() + 1
                    || !lowerStaff && (first.staffCount() != 1 || last.staffCount() != 1)
                    || first.grace() || last.grace() || first.attack() >= last.attack()
                    || first.soundingPitch() < 0 || last.soundingPitch() < 0
                    || first.soundingPitch() == last.soundingPitch()) continue;
            var a = notes.get(first.owner());
            var b = notes.get(last.owner());
            if (a.measureIndex() != b.measureIndex() || a.stemDirection() != 1 || b.stemDirection() != 1
                    || a.staffStep() < -1 || a.staffStep() > 4 || b.staffStep() < -1 || b.staffStep() > 4
                    || a.crossStaffBeam() || b.crossStaffBeam() || b.tiedFromPrevious()) continue;
            var bar = score.measures().get(a.measureIndex());
            // A compact lower-staff measure box can estimate a smaller gap than its five printed rules.
            boolean closingRest = !lowerStaff && first.voice() == last.voice()
                    && a.augmentationDots() == 1 && a.beamCount() == 0 && a.unbeamedDurationBeats() == 1
                    && b.augmentationDots() == 0 && b.beamCount() == 1
                    && a.staffStep() - b.staffStep() == 1 && a.followingRestBeats() == 0
                    && b.followingRestBeats() >= .5f
                    && (i + 1 == heads.size() || notes.get(heads.get(i + 1).owner()).measureIndex()
                            != a.measureIndex());
            float gap = (bar.bottom() - bar.top()) * height / (closingRest ? 8.35f : lowerStaff ? 9 : 10);
            float span = last.x() - first.x();
            float firstFloor = first.y() + a.staffStep() * gap * .5f;
            float lastFloor = last.y() + b.staffStep() * gap * .5f;
            float slope = Math.abs(lastFloor - firstFloor) / span;
            if (gap < 7 || gap > 16 || span < gap * (closingRest ? 3.35f : lowerStaff ? 3.85f : 4.55f)
                    || span > gap * (closingRest ? 4.05f : lowerStaff ? 4.45f : 6.3f)
                    || !closingRest && slope < (lowerStaff ? .015f : .025f) || slope > .18f
                    || spans.stream().anyMatch(s -> connects(s, page, first.owner(), last.owner())))
                continue;
            if (remaining-- == 0) break;
            var lane = heads.subList(Math.max(0, i - 2), Math.min(heads.size(), i + 2));
            boolean beamed = a.beamCount() == 1 && b.beamCount() == 1 && first.voice() == last.voice();
            var rawStaff = localTrack(original, width, height, first.x(), last.x(),
                    firstFloor, lastFloor, gap, beamed && !lowerStaff);
            if (rawStaff == null) continue;
            var rawTrack = rawStaff.track();
            if (lowerStaff && !ownedLowerStaff(rawTrack, first, last, a, b, gap)) continue;
            var raw = rawStaff.sparse() || closingRest ? null
                    : read(original, labels, width, height, rawTrack, lane, first, last, gap, page);
            boolean crossing = raw == null;
            if (crossing && !rawStaff.sparse())
                raw = readRuleCrossing(original, labels, width, height, rawTrack, lane,
                        first, last, gap, page, false, lowerStaff, closingRest);
            boolean beamedRule = raw == null && beamed;
            if (beamedRule)
                raw = readRuleCrossing(original, labels, width, height, rawTrack, lane,
                        first, last, gap, page, true, lowerStaff, false);
            if (raw == null) continue;
            var readyStaff = localTrack(prepared, width, height, first.x(), last.x(),
                    firstFloor, lastFloor, gap, beamedRule && !lowerStaff);
            if (readyStaff == null || !agree(rawTrack, readyStaff.track(), first.x(), last.x(), gap)) continue;
            var readyTrack = readyStaff.track();
            if (lowerStaff && !ownedLowerStaff(readyTrack, first, last, a, b, gap)) continue;
            var ready = crossing
                    ? readRuleCrossing(prepared, labels, width, height, readyTrack, lane,
                            first, last, gap, page, beamedRule, lowerStaff, closingRest)
                    : read(prepared, labels, width, height, readyTrack, lane, first, last, gap, page);
            if (!sameContour(raw.bow(), ready == null ? null : ready.bow(), gap)
                    && (crossing || !corroborateDetached(raw.bow(), prepared, width, readyTrack))) continue;
            spans.add(raw.span());
            pending.removeIf(s -> connects(s, page, first.owner(), last.owner()));
        }
        return spans.size() == source.spans().size() ? source
                : ScoreSlurSource.capture(spans, pending,
                        List.of(new ScoreSlurPages.Page(page, notes.size())));
    }

    private static boolean connects(ScoreSlurPages.Span arc, int page, int first, int last) {
        return arc.start().pageIndex() == page && arc.end().pageIndex() == page
                && arc.start().noteIndex() == first && arc.end().noteIndex() == last;
    }

    private record LocalStaff(StaffPitchTrack track, boolean sparse) {}

    private static LocalStaff localTrack(byte[] ink, int width, int height, float first, float last,
            float firstFloor, float lastFloor, float gap, boolean beamed) {
        var samples = new ArrayList<float[]>();
        for (int i = 0; i <= 6; i++) {
            float fraction = i / 6f;
            float x = first + fraction * (last - first);
            float floor = firstFloor + fraction * (lastFloor - firstFloor);
            var rules = PrintedDirectionStaff.printedRules(ink, width, height, x, floor, gap);
            if (rules != null && Math.abs(rules[0] - floor) <= gap * .28f
                    && Math.abs(rules[1] - gap) <= gap * .12f)
                samples.add(new float[] {x, rules[0], rules[1]});
        }
        if (samples.size() < (beamed ? 4 : 6) || samples.get(0)[0] != first
                || Math.abs(samples.get(samples.size() - 1)[0] - last) > .01f) return null;
        if (samples.size() < 6) {
            // The tangent can hide the center of the rule. Both arms must retain the same five-rule frame.
            if (samples.get(1)[0] > first + (last - first) / 3
                    || samples.get(samples.size() - 2)[0] < last - (last - first) / 3) return null;
            float floor = samples.get(0)[1], rise = samples.get(samples.size() - 1)[1] - floor;
            for (var sample : samples) {
                float fraction = (sample[0] - first) / (last - first);
                if (Math.abs(sample[1] - (floor + fraction * rise)) > gap * .14f
                        || Math.abs(sample[2] - samples.get(0)[2]) > gap * .07f) return null;
            }
        }
        return new LocalStaff(StaffPitchTrack.fromVerifiedSamples(samples), samples.size() < 6);
    }

    private static boolean ownedLowerStaff(StaffPitchTrack track, PrintedSlurOwners.Head first,
            PrintedSlurOwners.Head last, ScoreNoteEvent a, ScoreNoteEvent b, float gap) {
        var left = track.at(first.x());
        var right = track.at(last.x());
        float slope = Math.abs(left[0] - right[0]) / (last.x() - first.x());
        return Math.abs(left[0] - (first.y() + a.staffStep() * left[1] * .5f)) <= gap * .22f
                && Math.abs(right[0] - (last.y() + b.staffStep() * right[1] * .5f)) <= gap * .22f
                && slope >= .025f && slope <= .1f;
    }

    private static boolean agree(StaffPitchTrack raw, StaffPitchTrack prepared,
            float first, float last, float gap) {
        for (int i = 0; i <= 6; i++) {
            float x = first + (last - first) * (i / 6f);
            var a = raw.at(x);
            var b = prepared.at(x);
            if (Math.abs(a[0] - b[0]) > gap * .2f || Math.abs(a[1] - b[1]) > gap * .08f)
                return false;
        }
        return true;
    }

    private record Proof(PrintedSlurContours.Bow bow, ScoreSlurPages.Span span) {}

    /** Trace a short returning stroke through or along the bottom staff rule. */
    private static Proof readRuleCrossing(byte[] ink, byte[] labels, int width, int height,
            StaffPitchTrack track, List<PrintedSlurOwners.Head> lane, PrintedSlurOwners.Head first,
            PrintedSlurOwners.Head last, float gap, int page, boolean beamed, boolean lowerStaff, boolean closingRest) {
        int left = Math.round(first.x()), right = Math.round(last.x());
        float span = right - left;
        if (left < 1 || right >= width - 1 || span < 1) return null;
        int reference = beamed ? referenceStripe(ink, width, height, track, left, right, gap) : -1;
        if (beamed && (reference < 0 || reference > 205)) return null;
        var observations = new ArrayList<PrintedSlurContours.Point>();
        int ridgeCount = 0;
        int detachedLeft = 0, detachedRight = 0;
        for (int x = left; x <= right; x++) {
            float floor = track.at(x)[0];
            int top = Math.round(floor - gap * .79f), bottom = Math.round(floor + gap * 1.65f);
            if (top < 1 || bottom >= height - 1) return null;
            int start = -1, end = -1, ridge = -1, ridgeTone = reference - 30;
            for (int y = top; y <= bottom; y++) {
                int at = y * width + x;
                if (labels[at] != OmrMeasurePostProcessor.SYMBOL) continue;
                int shade = ink[at] & 255;
                if (Math.abs(y - floor) <= gap * .32f) {
                    if (beamed && shade < ridgeTone) {
                        ridge = y;
                        ridgeTone = shade;
                    }
                    continue;
                }
                if (shade > (beamed ? 165 : 150)) continue;
                if (start < 0) start = y;
                else if (y != end + 1) return null;
                end = y;
            }
            if (start >= 0) {
                if (end - start > gap * (closingRest ? .48f : lowerStaff ? .44f : .35f)) return null;
                observations.add(new PrintedSlurContours.Point(x, (start + end) * .5f));
                if (beamed && x - left < span * .24f) detachedLeft++;
                if (beamed && right - x < span * .24f) detachedRight++;
            } else if (ridge >= 0) {
                observations.add(new PrintedSlurContours.Point(x, ridge));
                ridgeCount++;
            }
        }
        if (observations.size() < span * .76f || beamed && (detachedLeft < 5 || detachedRight < 5)) return null;
        var fit = crossingFit(observations, left, span);
        if (fit == null) return null;
        double bend = -fit[2] * .25 / gap;
        if (bend < .60 || bend > .95 || fit[1] < gap * 1.35 || fit[1] + 2 * fit[2] > -gap * 2)
            return null;
        double squared = 0;
        for (var point : observations) {
            float t = (point.x() - left) / span;
            double error = point.y() - crossingY(fit, t);
            if (Math.abs(error) > gap * .18
                    // One shoulder pixel can still be blended with the fitted staff rule.
                    && (Math.abs(point.y() - track.at(point.x())[0]) > gap * .50f
                            || Math.abs(error) > gap * .24)) return null;
            squared += error * error;
        }
        float rms = (float) Math.sqrt(squared / observations.size()) / gap;
        if (rms > .085f) return null;
        var points = new ArrayList<PrintedSlurContours.Point>();
        int seen = 0, overlap = 0, missing = 0;
        for (int x = left; x <= right; x++) {
            float y = (float) crossingY(fit, (x - left) / span);
            float clearance = y - track.at(x)[0];
            boolean observed = seen < observations.size() && observations.get(seen).x() == x;
            if (observed) {
                y = observations.get(seen++).y();
                missing = 0;
            } else if (Math.abs(clearance) <= gap * .35f) {
                // The fitted path must run through printed ink at the ruled crossing.
                int row = Math.round(y);
                if (row < 1 || row >= height - 1) return null;
                int center = row * width + x;
                int shade = Math.min(ink[center] & 255,
                        Math.min(ink[center - width] & 255, ink[center + width] & 255));
                // A closing cap can taper on clear paper just outside the ruled stroke.
                boolean paleClosingTip = closingRest && right - x <= gap * .22f && clearance > 0;
                if (shade > (beamed ? 174 : paleClosingTip ? 165 : 150)) return null;
                overlap++;
            } else {
                // A pale tapered tip or one weak isolated column may fall below the mask threshold.
                boolean tip = beamed && Math.min(x - left, right - x) <= gap * .24f;
                if (++missing > (tip ? 3 : 1)) return null;
            }
            points.add(new PrintedSlurContours.Point(x, y));
        }
        float firstOffset = points.get(0).y() - track.at(left)[0];
        float middleOffset = points.get(points.size() / 2).y() - track.at((left + right) / 2f)[0];
        float lastOffset = points.get(points.size() - 1).y() - track.at(right)[0];
        boolean crossing = overlap + ridgeCount >= 2 && overlap + ridgeCount <= gap * (beamed ? 1.15f : 1.05f)
                && firstOffset >= gap * (beamed ? -.10f : .30f)
                && middleOffset >= gap * .45f && lastOffset <= -gap * .28f;
        if (closingRest)
            crossing = overlap >= 2 && overlap <= gap * 1.5f && firstOffset <= -gap * .28f
                    && middleOffset >= gap * .50f && lastOffset >= gap * .12f;
        boolean tangent = beamed && ridgeCount >= span * .25f && firstOffset <= -gap * .30f
                && lastOffset <= -gap * .30f && Math.abs(middleOffset) <= gap * .28f;
        if (!crossing && !tangent) return null;
        var bow = new PrintedSlurContours.Bow(points, false, (float) bend, rms);
        if (!nearTip(bow.start(), first, gap) || !nearTip(bow.end(), last, gap)) return null;
        var bound = PrintedSlurOwners.bind("printed-page-" + page + "-local-below-" + first.owner(),
                page, bow, lane, ink, width, height, track).span().orElse(null);
        return bound != null && bound.start().noteIndex() == first.owner() && bound.end().noteIndex() == last.owner()
                ? new Proof(bow, bound) : null;
    }

    private static int referenceStripe(byte[] ink, int width, int height, StaffPitchTrack track,
            int left, int right, float gap) {
        int reference = 255;
        for (int side = -1; side <= 1; side += 2) {
            int anchor = side < 0 ? left : right;
            int sum = 0;
            for (int i = 0; i < 3; i++) {
                int x = anchor + side * Math.round(gap * (.8f + i * .24f));
                if (x < 0 || x >= width) return -1;
                int y = Math.round(track.at(x)[0]);
                if (y < 1 || y >= height - 1) return -1;
                int at = y * width + x;
                sum += Math.min(ink[at] & 255, Math.min(ink[at - width] & 255, ink[at + width] & 255));
            }
            reference = Math.min(reference, sum / 3);
        }
        return reference;
    }

    private static double[] crossingFit(List<PrintedSlurContours.Point> points, int left, float span) {
        double x1 = 0, x2 = 0, x3 = 0, x4 = 0, y = 0, xy = 0, xxy = 0;
        double origin = points.get(0).y();
        for (var point : points) {
            double x = (point.x() - left) / span, yy = point.y() - origin;
            double square = x * x;
            x1 += x;
            x2 += square;
            x3 += square * x;
            x4 += square * square;
            y += yy;
            xy += x * yy;
            xxy += square * yy;
        }
        double n = points.size();
        double xx = x2 - x1 * x1 / n, xxx = x3 - x1 * x2 / n, xxxx = x4 - x2 * x2 / n;
        double rhsX = xy - x1 * y / n, rhsXX = xxy - x2 * y / n;
        double determinant = xx * xxxx - xxx * xxx;
        if (Math.abs(determinant) < 1e-8) return null;
        double linear = (rhsX * xxxx - rhsXX * xxx) / determinant;
        double quadratic = (rhsXX * xx - rhsX * xxx) / determinant;
        return new double[] {origin + (y - linear * x1 - quadratic * x2) / n, linear, quadratic};
    }

    private static double crossingY(double[] coefficients, float x) {
        return coefficients[0] + x * (coefficients[1] + x * coefficients[2]);
    }




    private static Proof read(byte[] ink, byte[] labels, int width, int height, StaffPitchTrack track,
            List<PrintedSlurOwners.Head> lane, PrintedSlurOwners.Head first,
            PrintedSlurOwners.Head last, float gap, int page) {
        int left = Math.round(first.x() - gap * .7f), right = Math.round(last.x() + gap * .7f);
        int top = Math.round(Math.min(first.y(), last.y()) + gap * .55f);
        int bottom = Math.round(Math.max(first.y(), last.y()) + gap * 2.8f);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return null;
        var hints = PrintedSlurOwners.headEvidence(lane, ink, width, height, track);
        var scan = PrintedSlurContours.find(ink, labels, width, height, left, top, right, bottom,
                track, null, hints);
        if (scan.limitReached()) return null;
        Proof result = null;
        for (var bow : scan.bows()) {
            if (bow.above() || bow.asymmetric() || bow.bendInGaps() < .58f || bow.bendInGaps() > 1.10f
                    || bow.rmsInGaps() > .115f || !nearTip(bow.start(), first, gap)
                    || !nearTip(bow.end(), last, gap)) continue;
            var binding = PrintedSlurOwners.bind("printed-page-" + page + "-local-below-" + first.owner(),
                    page, bow, lane, ink, width, height, track);
            var span = binding.span().orElse(null);
            if (span == null || span.start().noteIndex() != first.owner()
                    || span.end().noteIndex() != last.owner()) continue;
            if (result != null) return null;
            result = new Proof(bow, span);
        }
        return result;
    }

    private static boolean nearTip(PrintedSlurContours.Point tip, PrintedSlurOwners.Head head, float gap) {
        return Math.abs(tip.x() - head.x()) <= gap * .34f
                && tip.y() - head.y() >= gap * .58f && tip.y() - head.y() <= gap * 1.55f;
    }

    private static boolean sameContour(PrintedSlurContours.Bow raw, PrintedSlurContours.Bow prepared,
            float gap) {
        return prepared != null && Math.abs(raw.start().x() - prepared.start().x()) <= 1
                && Math.abs(raw.end().x() - prepared.end().x()) <= 1
                && Math.abs(raw.start().y() - prepared.start().y()) <= 1.5f
                && Math.abs(raw.end().y() - prepared.end().y()) <= 1.5f
                && Math.abs(raw.bendInGaps() - prepared.bendInGaps()) <= 1.5f / gap;
    }

    /** Once clear of the bottom rule, the corroborating plane must carry the entire returning stroke. */
    private static boolean corroborateDetached(PrintedSlurContours.Bow raw, byte[] ink, int width,
            StaffPitchTrack track) {
        int count = 0, missed = 0, previous = raw.start().x() - 1;
        for (var point : raw.points()) {
            int x = point.x(), y = Math.round(point.y());
            var field = track.at(x);
            if (x != previous + 1 || y - field[0] < field[1] * .4f) return false;
            boolean supported = false;
            for (int yy = y - 1; yy <= y + 1; yy++)
                if ((ink[yy * width + x] & 255) <= 150) supported = true;
            if (!supported && (++missed > 2 || count == 0 || x == raw.end().x())) return false;
            count++;
            previous = x;
        }
        return count >= 30;
    }
}
