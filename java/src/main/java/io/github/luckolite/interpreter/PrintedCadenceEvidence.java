// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** Shared evidence for printed cadence lengths and source rhythm groups. */
abstract class PrintedCadenceEvidence {
    /** Literal beam groups and the closing cadence corroborate a return from brief cadenza time. */
    static ScorePageInterpretation restoreCompoundAfterCadenza(
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Word> words) {
        int index = score.measures().size() - 2;
        if (index < 1 || score.meterChanges().isEmpty()) return score;
        var temporary = score.meterChanges().get(score.meterChanges().size() - 1);
        if (temporary.measureIndex() != index - 1
                || temporary.numerator() != 2 || temporary.denominator() != 4) return score;
        var bar = score.measures().get(index);
        if (words.stream().noneMatch(w -> w.text().strip().equalsIgnoreCase("a tempo")
                && w.left() <= bar.left() + (bar.right() - bar.left()) * .08f
                && w.right() >= bar.left() && w.bottom() <= bar.top()
                && bar.top() - w.bottom() <= (bar.bottom() - bar.top()) * .4f))
            return score;
        if (score.rests().stream().anyMatch(r -> r.measureIndex() >= index)) return score;
        var preceding = score.notes().stream().filter(n -> n.measureIndex() == index - 1).toList();
        if (preceding.size() < 12 || preceding.stream().anyMatch(
                n -> n.staffIndex() != 0 || n.staffCount() != 2 || n.beamCount() < 3
                        || n.tupletDivisor() != 1)) return score;
        if (!compoundBeamBar(score, index) || !compoundFinalCadence(score, index + 1)) return score;
        var meters = new ArrayList<>(score.meterChanges());
        meters.add(new ScoreMeterChange(index, 12, 8));
        return score.withMeterChanges(meters);
    }

    private static boolean compoundBeamBar(ScorePageInterpretation score, int index) {
        var notes = score.notes();
        int[] groups = new int[2];
        var covered = new java.util.BitSet(notes.size());
        for (var group : score.beamSource().resolve().groups()) {
            var source = group.source();
            if (source.tupletMark() != null || !source.bridges().equals(List.of(1, 1))
                    || !source.hooks().isEmpty() || group.columns().stream().anyMatch(c -> !c.usable()))
                continue;
            int staff = notes.get(group.columns().get(0).owners().get(0)).staffIndex();
            if (staff < 0 || staff >= groups.length) continue;
            var owners = group.columns().stream().flatMap(c -> c.owners().stream()).toList();
            if (owners.stream().anyMatch(i -> {
                var note = notes.get(i);
                return note.measureIndex() != index || note.staffIndex() != staff
                        || note.staffCount() != 2 || note.kind() != ScoreNoteEvent.Kind.PITCHED
                        || note.beamCount() != 1 || note.unbeamedDurationBeats() != 0
                        || note.augmentationDots() != 0 || note.tupletDivisor() != 1;
            })) continue;
            groups[staff]++;
            for (int i : owners) covered.set(i);
        }
        if (groups[0] != 4 || groups[1] != 4) return false;
        for (int i = 0; i < notes.size(); i++)
            if (notes.get(i).measureIndex() == index && !covered.get(i)) return false;
        return true;
    }

    private static boolean compoundFinalCadence(ScorePageInterpretation score, int index) {
        for (int staff = 0; staff < 2; staff++) {
            final int owner = staff;
            var notes = score.notes().stream()
                    .filter(n -> n.measureIndex() == index && n.staffIndex() == owner)
                    .sorted(java.util.Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure))
                    .toList();
            int column = -1;
            float position = -.2f;
            for (var note : notes) {
                if (note.positionInMeasure() - position > .015f) {
                    position = note.positionInMeasure();
                    column++;
                }
                if (column < 0 || column >= 3 || note.staffCount() != 2
                        || note.kind() != ScoreNoteEvent.Kind.PITCHED
                        || note.beamCount() != 0 || note.augmentationDots() != 1
                        || note.tupletDivisor() != 1
                        || note.unbeamedDurationBeats() != (column == 2 ? 2f : 1f))
                    return false;
            }
            if (column != 2) return false;
        }
        return true;
    }

    static boolean fullSixteenthNeighbor(List<ScoreNoteEvent> notes) {
        // One missed head in an independent neighboring 4/4 bar does not authorize
        // changing that bar's clock.
        return (notes.size() == 15 || notes.size() == 16)
                && notes.stream().allMatch(note -> closedBeamMember(note, 2));
    }

    static boolean closedBeamMember(ScoreNoteEvent note, int rails) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED
                && note.staffCount() == 1 && note.staffIndex() == 0
                && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && note.stemDirection() == -1 && note.beamCount() == rails
                && note.unbeamedDurationBeats() == 0 && note.augmentationDots() == 0
                && note.tupletDivisor() == 1 && note.tupletNormalNotes() == 1
                && !note.crossStaffBeam() && !note.tiedFromPrevious() && note.boundaryTies() == 0
                && note.leadingRestBeats() == 0 && note.followingRestBeats() == 0
                && (note.articulations() & NoteOrnament.GRACE) == 0;
    }

    static boolean closedThreeBeatRun(byte[] gray, int width, int height,
            MeasureRegion previous, MeasureRegion bar, MeasureRegion next,
            List<ScoreNoteEvent> notes, List<PlayingTechniqueDetector.Staff> staffs) {
        if (notes.size() != 11 || bar.cadenceQuarterBeats() != 0
                || previous.cadenceQuarterBeats() != 0 || next.cadenceQuarterBeats() != 0
                || next.top() <= bar.bottom() || next.left() >= previous.left()) return false;
        float left = bar.left() * width, right = bar.right() * width;
        var ordered = notes.stream().sorted(
                java.util.Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure)).toList();
        for (int i = 0; i < ordered.size(); i++)
            if (!closedBeamMember(ordered.get(i), i == 10 ? 1 : 2)) return false;
        for (var fitted : staffs) {
            float gap = fitted.gap();
            if (fitted.count() != 1 || fitted.index() != 0 || gap < 10 || gap > 26
                    || fitted.top() < bar.top() * height || fitted.bottom() > bar.bottom() * height
                    || Math.abs(previous.top() - bar.top()) * height > gap * .35f
                    || Math.abs(previous.bottom() - bar.bottom()) * height > gap * .35f
                    || left < previous.right() * width || left - previous.right() * width > gap * 1.5f
                    || right - left < gap * 23 || right - left > gap * 35) continue;
            var rules = PrintedDirectionStaff.printedRules(
                    gray, width, height, (left + right) * .5f, fitted.bottom(), gap);
            if (rules == null) continue;
            gap = rules[1];
            float top = rules[0] - gap * 4;
            if (top < 0 || rules[0] >= height) continue;
            var staff = new PlayingTechniqueDetector.Staff(top, rules[0], gap, 0, 1);
            int opening = boundaryColumn(gray, width, staff,
                    (previous.right() * width + left) * .5f, true, false);
            int closing = boundaryColumn(gray, width, staff, right + gap * .3f, true, false);
            if (opening < 0 || closing <= opening) continue;
            if (threeBeatBeamRun(gray, width, height, staff, ordered, left, right, opening, closing))
                return true;
        }
        return false;
    }

    private static boolean threeBeatBeamRun(byte[] gray, int width, int height,
            PlayingTechniqueDetector.Staff staff, List<ScoreNoteEvent> notes,
            float left, float right, int opening, int closing) {
        float gap = staff.gap(), previousX = opening;
        var budget = new PrintedBeamShafts.Budget(160_000);
        PrintedBeamShafts.Shaft previous = null;
        for (int i = 0; i < notes.size(); i++) {
            var note = notes.get(i);
            float x = left + note.positionInMeasure() * (right - left);
            if (x - previousX < gap * 1.55f || x - previousX > gap * 3.45f) return false;
            var axes = PrintedBeamShafts.at(gray, width, height, x, note.pageY() * height, gap, budget);
            if (axes.size() != 1 || axes.get(0).direction() != 1) return false;
            var current = axes.get(0);
            if (previous == null) {
                if (!quietStaffPocket(gray, width, staff, opening + gap * .55f,
                        current.left() - gap * .30f)) return false;
            } else {
                int rails = i == 4 || i == 8 ? 0 : i == 10 ? 1 : 2;
                if (!WrappedEighthTriplets.matchesBeamRails(
                        gray, width, height, previous, current, gap, rails)) return false;
                if (rails == 0 && !quietStaffPocket(gray, width, staff, previousX + gap * .35f,
                        current.left() - gap * .30f)) return false;
            }
            previous = current;
            previousX = x;
        }
        return closing - previousX >= gap * 1.65f && closing - previousX <= gap * 3.45f
                && quietStaffPocket(gray, width, staff, previousX + gap * .8f, closing - gap * .55f);
    }

    private static boolean quietStaffPocket(byte[] gray, int width,
            PlayingTechniqueDetector.Staff staff, float left, float right) {
        int first = Math.round(left), last = Math.round(right);
        float gap = staff.gap();
        if (first < 0 || last >= width || last - first < gap * .5f) return false;
        for (int x = first; x <= last; x++) {
            int dark = 0;
            for (int y = Math.round(staff.top()); y <= Math.round(staff.bottom()); y++) {
                float phase = (y - staff.top()) / gap;
                if (Math.abs(phase - Math.round(phase)) > .21f
                        && (gray[y * width + x] & 255) < 155 && ++dark == 2) return false;
            }
        }
        return true;
    }

    static boolean hasBeamOwner(ScorePageInterpretation score, ScoreNoteEvent note) {
        var beam = score.beamSource();
        int slot = score.notes().indexOf(note);
        if (slot < 0 || slot >= beam.noteOrigins().size()) return false;
        var source = beam.noteOrigins().get(slot);
        return source.isPresent() && beam.groups().stream()
                .flatMap(g -> g.columns().stream())
                .anyMatch(column -> column.members().contains(source.get()));
    }

    static boolean hollowPocket(byte[] gray,int width,int height,float x,float y,float gap) {
        int left=Math.round(x-gap), right=Math.round(x+gap*.63f);
        int top=Math.round(y-gap*.73f), bottom=Math.round(y+gap*.73f);
        return left>=0 && right<width && top>=0 && bottom<height
                && WholeHeadPocketEvidence.hasEnclosedOpening(
                        gray,width,height,left,top,right,bottom,x-gap*.12f,y,gap,
                        Math.max(12, Math.round(gap * gap * .065f)), 3);
    }

    static boolean sharedDownshaftWithoutFlag(
            byte[] labels, byte[] gray, int width, int height, PlayingTechniqueDetector.Staff staff,
            float ax, float ay, float bx, float by) {
        if (labels == null || labels.length != gray.length) return false;
        float gap = staff.gap();
        float first = Math.min(ax, bx);
        float upper = Math.min(ay, by), lower = Math.max(ay, by);
        int begin = Math.round(upper + gap * .28f);
        int stop = Math.round(lower + gap * 3.6f);
        if (lower - upper < gap * .8f || lower - upper > gap * 1.25f
                || upper - gap * .24f < 0 || begin < 0 || stop >= height) return false;
        for (int shaft = Math.round(first - gap * .75f);
                shaft <= Math.round(first - gap * .35f); shaft++) {
            if (shaft < 0 || shaft + gap >= width
                    || !joinsRightHead(labels, gray, width, shaft, ay, gap)
                    || !joinsRightHead(labels, gray, width, shaft, by, gap)) continue;
            int y = begin, stemLabels = 0;
            while (y <= stop && (gray[y * width + shaft] & 255) < 155) {
                if (labels[y * width + shaft] == OmrMeasurePostProcessor.STEM_OR_REST) stemLabels++;
                y++;
            }
            int tip = y - 1;
            if (y > stop || tip - lower < gap * 2.5f || stemLabels < (y - begin) * .68f)
                continue;
            if (ArtificialHarmonics.unflaggedQuarterTip(
                    gray, width, height, shaft, upper, lower, tip, -1, staff)) return true;
        }
        return false;
    }

    private static boolean joinsRightHead(
            byte[] labels, byte[] gray, int width, int shaft, float y, float gap) {
        int radius = Math.round(gap * .23f);
        int reach = Math.round(gap * .56f);
        for (int row = Math.round(y) - radius; row <= Math.round(y) + radius; row++) {
            for (int dx = 0; dx <= reach; dx++) {
                int at = row * width + shaft + dx;
                if ((gray[at] & 255) >= 155) break;
                if (dx >= reach / 2 && labels[at] == OmrMeasurePostProcessor.NOTEHEAD)
                    return true;
            }
        }
        return false;
    }

    static boolean exactCadenceNote(ScoreNoteEvent note, float duration) {
        return exactCadenceRhythm(note, duration, 0);
    }

    static boolean exactCadenceRhythm(ScoreNoteEvent note, float duration, int beams) {
        return note.staffIndex() == 0 && note.staffCount() == 1
                && exactCadenceValue(note, duration, beams);
    }

    static boolean exactCadenceValue(ScoreNoteEvent note, float duration, int beams) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED
                && note.unbeamedDurationBeats() == duration
                && note.beamCount() == beams && note.augmentationDots() == 0
                && note.tupletDivisor() == 1 && !note.crossStaffBeam()
                && !note.tiedFromPrevious() && note.boundaryTies() == 0
                && note.leadingRestBeats() == 0 && note.followingRestBeats() == 0
                && (note.articulations() & NoteOrnament.GRACE) == 0;
    }

    static boolean ordinaryWideQuarter(ScoreNoteEvent note) {
        return note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && note.writtenAccidental() == ScoreNoteEvent.ACCIDENTAL_FROM_KEY
                && note.harmonicSemitones() == 0
                && note.openStringTouch() == null
                && note.octaveShift() == 0
                && !note.compactOpening();
    }

    static boolean fullSixteenthDyadRun(List<ScoreNoteEvent> heads) {
        return heads.size() == 32 && heads.stream().allMatch(n ->
                exactCadenceRhythm(n, 0, 2));
    }

    static boolean betweenRules(int y, PlayingTechniqueDetector.Staff staff) {
        float row = (y - staff.top()) / staff.gap();
        return Math.abs(row - Math.round(row)) > .17f;
    }

    static int boundaryColumn(
            byte[] gray, int width, PlayingTechniqueDetector.Staff staff,
            float boundary, boolean nextHasMeter, boolean terminal) {
        return boundaryColumn(gray, width, staff, boundary, nextHasMeter, terminal, 95);
    }

    static int boundaryColumn(
            byte[] gray, int width, PlayingTechniqueDetector.Staff staff,
            float boundary, boolean nextHasMeter, boolean terminal, int strokeDarkness) {
        float gap = staff.gap();
        int left = Math.max(0, Math.round(boundary - gap));
        int right = Math.min(width - 1, Math.round(boundary + gap));
        var darkness = new float[right - left + 1];
        var strokes = new boolean[darkness.length];
        var interrupted = new boolean[darkness.length];
        for (int x = left; x <= right; x++) {
            int samples = 0, sum = 0;
            int spaces = 0;
            for (int space = 0; space < 4; space++) {
                int local = 0, dark = 0;
                for (int y = Math.round(staff.top() + (space + .2f) * gap);
                        y <= Math.round(staff.top() + (space + .8f) * gap); y++) {
                    int value = gray[y * width + x] & 255;
                    sum += value;
                    local++;
                    if (value < 155) dark++;
                }
                samples += local;
                if (dark >= local * .7f) spaces |= 1 << space;
            }
            boolean crossesStaff = spaces == 0b1111;
            darkness[x - left] = sum / (float) samples;
            if (nextHasMeter && crossesStaff && Math.abs(x - boundary) <= gap * .65f) return x;
            strokes[x - left] = crossesStaff && darkness[x - left] < strokeDarkness;
            interrupted[x - left] = terminal && (spaces == 0b1101 || spaces == 0b1011)
                    && darkness[x - left] < 95;
        }
        // Two thin rules can touch at the staff lines. Compare the raw space profile
        // for a lighter valley separating both full-height strokes.
        for (int a = 0; a < darkness.length; a++) {
            if (!strokes[a] && !interrupted[a]) continue;
            for (int b = a + Math.max(3, Math.round(gap * .24f));
                    b < darkness.length && b - a <= gap * .85f; b++) {
                if (!(strokes[a] && (strokes[b] || interrupted[b]) || interrupted[a] && strokes[b])
                        || Math.abs(left + (a + b) * .5f - boundary) > gap * .65f) continue;
                for (int x = a + 1; x < b; x++)
                    if (darkness[x] - Math.max(darkness[a], darkness[b]) >= 24) return left + a;
            }
        }
        return -1;
    }

    static boolean terminalSingleRule(
            byte[] gray, int width, int height, int x, PlayingTechniqueDetector.Staff staff) {
        float gap = staff.gap();
        int top = Math.round(staff.top()), bottom = Math.round(staff.bottom());
        if (ClosedHeadBarlineGuard.attached(gray, width, height, x, top, bottom, gap)
                || DottedDyadMeasureSeparator.continuesBeyondStaff(
                        gray, width, height, x, top, bottom, gap)) return false;
        int from = x + Math.round(gap * .55f), to = x + Math.round(gap * 1.2f);
        if (to >= width) return false;
        for (int line = 0; line < 5; line++) {
            int y = Math.round(staff.top() + line * gap);
            for (int col = from; col <= to; col++)
                if ((gray[y * width + col] & 255) < 185) return false;
        }
        return true;
    }

    static boolean quarterShaft(
            byte[] gray, int width, int height, float left, float span, float gap, int direction,
            List<ScoreNoteEvent> chord) {
        float xLow = 0, xHigh = width - 1;
        float yLow = height, yHigh = 0;
        for (var note : chord) {
            float x = left + span * note.positionInMeasure();
            xLow = Math.max(xLow, x + (direction > 0 ? .28f : -.86f) * gap);
            xHigh = Math.min(xHigh, x + (direction > 0 ? .86f : -.28f) * gap);
            float y = note.pageY() * height;
            yLow = Math.min(yLow, y);
            yHigh = Math.max(yHigh, y);
        }
        int start = Math.round(yLow - (direction > 0 ? 1.15f : -.15f) * gap);
        int end = Math.round(yHigh + (direction < 0 ? 1.15f : -.15f) * gap);
        if (start < 0 || end >= height || xLow < 1 || xHigh >= width - 1) return false;
        for (int x = (int) Math.ceil(xLow); x <= (int) Math.floor(xHigh); x++) {
            int dark = 0;
            for (int y = start; y <= end; y++) {
                int i = y * width + x;
                if ((gray[i] & 255) < 155) dark++;
            }
            if (dark >= (end - start + 1) * .86f) return true;
        }
        return false;
    }

    /** A wide same-row half dyad needs independent opening and closing rules. */
    static boolean closedInlineHalf(byte[] gray, int width, int height,
            MeasureRegion before, MeasureRegion measure, MeasureRegion next, List<ScoreNoteEvent> chord) {
        if (gray == null || gray.length != (long) width * height || chord.size() != 2
                || measure.cadenceQuarterBeats() != 0) return false;
        var a = chord.get(0);
        var b = chord.get(1);
        if (a.staffStep() == b.staffStep() || a.stemDirection() == 0
                || a.stemDirection() != b.stemDirection()
                || a.writtenAccidental() != ScoreNoteEvent.ACCIDENTAL_FROM_KEY
                || b.writtenAccidental() != ScoreNoteEvent.ACCIDENTAL_FROM_KEY) return false;
        float left = measure.left() * width, right = measure.right() * width;
        float gap = (measure.bottom() - measure.top()) * height / 8.2f, span = right - left;
        if (gap < 9 || gap > 30 || span <= 8 * gap || span > 9 * gap
                || Math.abs(before.top() - measure.top()) * height > gap * .5f
                || Math.abs(next.top() - measure.top()) * height > gap * .5f
                || (left - before.right() * width) < gap * .6f
                || (left - before.right() * width) > gap * 1.7f
                || (next.left() * width - right) < gap * .6f
                || (next.left() * width - right) > gap * 1.7f) return false;
        float first = Math.min(a.positionInMeasure(), b.positionInMeasure());
        float last = Math.max(a.positionInMeasure(), b.positionInMeasure());
        if (first < .27f || last > .54f || (last - first) * span > gap * .30f) return false;
        var rails = PrintedDirectionStaff.printedRules(gray, width, height, left + gap * 1.85f,
                measure.bottom() * height - 2.1f * gap, gap);
        if (rails == null) return false;
        int top = Math.round(rails[0] - 4 * rails[1]), bottom = Math.round(rails[0]);
        gap = rails[1];
        var staff = new PlayingTechniqueDetector.Staff(top, bottom, gap, 0, 1);
        int opening = boundaryColumn(gray, width, staff, (before.right() * width + left) / 2, true, false);
        int closing = boundaryColumn(gray, width, staff, (right + next.left() * width) / 2, false, false);
        return opening >= 0 && closing >= 0
                && !ClosedHeadBarlineGuard.attached(gray, width, height, opening, top, bottom, gap)
                && !DottedDyadMeasureSeparator.continuesBeyondStaff(gray, width, height, opening, top, bottom, gap)
                && !DottedDyadMeasureSeparator.continuesBeyondStaff(gray, width, height, closing, top, bottom, gap)
                && PrintedCadenceDurations.emptyOutsideChord(gray, width, staff, left, right,
                        left + first * span, left + last * span, false);
    }

    static boolean closedAfterFit(byte[] gray, int width, int height, MeasureRegion bar,
            List<ScoreNoteEvent> chord, float expansion) {
        if (gray == null || gray.length != (long) width * height) return false;
        float left = bar.left() * width, right = bar.right() * width;
        float span = right - left, hint = (bar.bottom() - bar.top()) * height / 8.2f;
        if (hint < 8 || hint > 28 || span < hint * 3.5f || span > hint * 8f) return false;
        var rules = PrintedDirectionStaff.printedRules(
                gray, width, height, right - 2.6f * hint, bar.bottom() * height - 2.1f * hint, hint);
        if (rules == null) return false;
        float gap = rules[1], top = rules[0] - 4 * gap;
        if (top < 0 || rules[0] >= height) return false;
        var staff = new PlayingTechniqueDetector.Staff(top, rules[0], gap, 0, 1);
        double first = chord.stream().mapToDouble(ScoreNoteEvent::positionInMeasure).min().orElseThrow();
        double last = chord.stream().mapToDouble(ScoreNoteEvent::positionInMeasure).max().orElseThrow();
        if (first < .15 || last > .8 || (last - first) * span > gap * .4) return false;
        int opening = boundaryColumn(gray, width, staff, left - gap * .53f, true, false);
        if (opening < 0 || ClosedHeadBarlineGuard.attached(
                gray, width, height, opening, Math.round(top), Math.round(rules[0]), gap)
                || DottedDyadMeasureSeparator.continuesBeyondStaff(
                gray, width, height, opening, Math.round(top), Math.round(rules[0]), gap))
            return false;
        boolean accidental = chord.stream().anyMatch(
                note -> note.writtenAccidental() != ScoreNoteEvent.ACCIDENTAL_FROM_KEY);
        float outer = right + gap * expansion;
        return completeCadence(gray, width, staff, left, outer, left + first * span,
                left + last * span, outer, false, true, accidental);
    }

    static boolean completeCadence(
            byte[] gray, int width, PlayingTechniqueDetector.Staff staff,
            float left, float right, double first, double last,
            float boundary, boolean nextHasMeter, boolean terminal, boolean hasAccidental) {
        int stroke = boundaryColumn(gray, width, staff, boundary, nextHasMeter, terminal);
        // A thick terminal bar may be bounded by its right edge in the measure geometry.
        // Start the exclusion at the first proved stroke, before counting any interior ink.
        return stroke >= 0 && PrintedCadenceDurations.emptyOutsideChord(gray, width, staff, left,
                Math.min(right, stroke + staff.gap() * .45f), first, last, hasAccidental);
    }

    static boolean leftClosedHalfDyad(
            byte[] gray, int width, int height, MeasureRegion before, MeasureRegion bar,
            MeasureRegion next, List<ScoreNoteEvent> chord) {
        if (gray == null || gray.length != (long) width * height || chord.size() != 2
                || bar.cadenceQuarterBeats() != 0 || next.top() <= bar.bottom()) return false;
        var lower = chord.get(0);
        var upper = chord.get(1);
        if (lower.pageY() < upper.pageY()) {
            var swap = lower;
            lower = upper;
            upper = swap;
        }
        if (!exactCadenceNote(lower, 2) || !exactCadenceNote(upper, 1)
                || !ordinaryWideQuarter(lower) || !ordinaryWideQuarter(upper)
                || lower.stemDirection() != 1 || upper.stemDirection() != 1) return false;
        float gap = (bar.bottom() - bar.top()) * height / 8.2f;
        float left = bar.left() * width, right = bar.right() * width, span = right - left;
        if (gap < 8 || gap > 25 || span < gap * 4 || span > gap * 7
                || Math.abs(before.top() - bar.top()) * height > gap * .35f
                || (bar.left() - before.right()) * width < gap * .55f
                || (bar.left() - before.right()) * width > gap * 1.55f) return false;
        float ax = left + span * lower.positionInMeasure(), bx = left + span * upper.positionInMeasure();
        float first = Math.min(ax, bx), last = Math.max(ax, bx);
        float floor = bar.bottom() * height - 2.1f * gap;
        if (last - first > gap * .34f || first - left < gap * 1.4f
                || right - last < gap * 2.4f) return false;
        var rails = PrintedDirectionStaff.printedRules(gray, width, height, right - gap * 2.5f, floor, gap);
        if (rails == null) return false;
        gap = rails[1];
        var staff = new PlayingTechniqueDetector.Staff(rails[0] - 4 * gap, rails[0], gap, 0, 1);
        int top = Math.round(staff.top()), bottom = Math.round(staff.bottom());
        if (top < 0 || bottom >= height) return false;
        int opening = boundaryColumn(gray, width, staff, (left + before.right()*width)*.5f, true, false);
        int ending = boundaryColumn(gray, width, staff, right, false, true);
        if (opening < 0 || ending < 0
                || ClosedHeadBarlineGuard.attached(gray, width, height, opening, top, bottom, gap)
                || DottedDyadMeasureSeparator.continuesBeyondStaff(gray, width, height, opening, top, bottom, gap)
                || !PrintedCadenceDurations.emptyOutsideChord(gray, width, staff, left, ending + gap *.4f, first, last, false))
            return false;
        float ay=lower.pageY()*height, by=upper.pageY()*height;
        if (ay-by < gap*1.25f || ay-by > gap*2.8f
                || !hollowPocket(gray,width,height,ax,ay,gap)
                || !hollowPocket(gray,width,height,bx,by,gap)) return false;
        int start = Math.round(by-gap*1.4f), end = Math.round(ay-gap*.23f);
        if (start < 0 || end >= height) return false;
        for (int shaft = Math.round(last + gap*.16f); shaft <= Math.round(first + gap*.75f); shaft++) {
            if (shaft < 0 || shaft >= width) continue;
            int missing=0;
            for (int y=start;y<=end;y++)
                if ((gray[y*width+shaft]&255)>=155) missing++;
            if (missing<=Math.round(gap*.11f)) return true;
        }
        return false;
    }

    static ScoreNoteEvent closedNote(
            ScoreNoteEvent note, float duration, float position) {
        return closedNote(note, duration, position, note.augmentationDots());
    }

    static ScoreNoteEvent closedNote(
            ScoreNoteEvent note, float duration, float position, int dots) {
        return new ScoreNoteEvent(note.measureIndex(), position, note.staffStep(),
                note.staffIndex(), note.staffCount(), note.pageY(), note.tiedFromPrevious(),
                dots, 0, note.writtenAccidental(), duration, note.tupletDivisor(),
                note.followingRestBeats(), note.articulations(), note.clefBottomDiatonic(),
                note.crossStaffBeam(), note.leadingRestBeats(), note.compactOpening(),
                note.octaveShift(), note.boundaryTies(), note.tupletNormalNotes(),
                note.stemDirection(), note.kind(), note.visualSize(), note.harmonicSemitones(),
                note.openStringTouch());
    }
}
