// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * Stateless, platform-independent decoder for six-class masks and their source grayscale pixels.
 */
public final class SheetInterpreter {
    private SheetInterpreter() {}

    public record NumberToken(
            int value, float left, float top, float right, float bottom, float annotationLeft) {
        public NumberToken {
            checkBox(left, top, right, bottom);
            if (!Float.isFinite(annotationLeft) || annotationLeft < 0 || annotationLeft > 1)
                throw new IllegalArgumentException(
                        "annotationLeft must be a normalized coordinate");
        }

        MeasureNumberReconciler.NumberToken internal() {
            return new MeasureNumberReconciler.NumberToken(
                    value, left, top, right, bottom, annotationLeft);
        }
    }

    public enum WordAdmission {
        UNCLASSIFIED,
        CONTEXT_QUALIFIED
    }

    public record Word(
            String text,
            float left,
            float top,
            float right,
            float bottom,
            WordAdmission admission) {
        public Word(String text, float left, float top, float right, float bottom) {
            this(text, left, top, right, bottom, WordAdmission.UNCLASSIFIED);
        }

        public Word {
            Objects.requireNonNull(text);
            Objects.requireNonNull(admission);
            checkBox(left, top, right, bottom);
        }

        PlayingTechniqueDetector.Word internal() {
            return new PlayingTechniqueDetector.Word(
                    text,
                    left,
                    top,
                    right,
                    bottom,
                    admission == WordAdmission.CONTEXT_QUALIFIED
                            ? PlayingTechniqueDetector.WordAdmission.CONTEXT_QUALIFIED
                            : PlayingTechniqueDetector.WordAdmission.UNCLASSIFIED);
        }
    }

    /**
     * Optional output from the caller's OCR engine, with normalized 0..1 page boxes. Meter changes
     * are explicit, validated readings at zero-based logical measure indices.
     */
    public record Annotations(
            List<NumberToken> measureNumbers,
            List<NumberToken> tempoNumbers,
            List<NumberToken> restCounts,
            List<Word> words,
            List<ScoreMeterChange> meters,
            List<Word> tabWords) {
        public static final Annotations EMPTY =
                new Annotations(List.of(), List.of(), List.of(), List.of(), List.of(), List.of());

        public Annotations(
                List<NumberToken> measureNumbers,
                List<NumberToken> tempoNumbers,
                List<NumberToken> restCounts,
                List<Word> words,
                List<ScoreMeterChange> meters) {
            this(measureNumbers, tempoNumbers, restCounts, words, meters, List.of());
        }

        public Annotations {
            measureNumbers = List.copyOf(measureNumbers);
            tempoNumbers = List.copyOf(tempoNumbers);
            restCounts = List.copyOf(restCounts);
            words = List.copyOf(words);
            meters = List.copyOf(meters);
            tabWords = List.copyOf(tabWords);
        }
    }

    private static void checkBox(float left, float top, float right, float bottom) {
        if (!Float.isFinite(left)
                || !Float.isFinite(top)
                || !Float.isFinite(right)
                || !Float.isFinite(bottom)
                || left < 0
                || top < 0
                || right > 1
                || bottom > 1
                || left >= right
                || top >= bottom)
            throw new IllegalArgumentException(
                    "OCR boxes must be ordered normalized page coordinates");
    }

    public static ScorePageInterpretation analyze(
            byte[] labels, byte[] gray, int width, int height) {
        return analyze(labels, gray, width, height, Annotations.EMPTY);
    }

    public static ScorePageInterpretation analyze(
            byte[] labels, byte[] gray, int width, int height, Annotations annotations) {
        try {
            return analyze(labels, gray, width, height, annotations, null);
        } catch (RuntimeException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("Unexpected optional OCR failure", failure);
        }
    }

    /**
     * Optional caller-owned OCR inference; the default overload has no ONNX or model dependency.
     */
    public static ScorePageInterpretation analyze(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            Annotations annotations,
            MusicalOcr ocr)
            throws Exception {
        return analyze(labels, gray, width, height, annotations, ocr, -1);
    }

    /** Explicit physical page for retained printed arcs; legacy calls do not assume page zero. */
    public static ScorePageInterpretation analyze(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            Annotations annotations,
            MusicalOcr ocr,
            int physicalPage)
            throws Exception {
        return analyze(labels, gray, width, height, annotations, ocr, physicalPage, null);
    }

    /** Original pixels retain source authority; optional decoder pixels only feed geometry. */
    public static ScorePageInterpretation analyze(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            Annotations annotations,
            MusicalOcr ocr,
            int physicalPage,
            byte[] decoderGray)
            throws Exception {
        return analyze(labels, gray, width, height, annotations, ocr, physicalPage, decoderGray, null);
    }

    static ScorePageInterpretation analyze(
            byte[] labels, byte[] gray, int width, int height, Annotations annotations,
            MusicalOcr ocr, int physicalPage, byte[] decoderGray,
            TablaturePlatform.Prepared preparedTabs)
            throws Exception {
        return analyzeWithPrintedSources(labels, gray, width, height, annotations, ocr,
                physicalPage, decoderGray, preparedTabs).score();
    }

    record AnalyzedPage(
            ScorePageInterpretation score,
            List<ScoreNoteEvent> originalNotes,
            SourceLocalAccidental accidentalSource,
            List<MeasureRegion> accidentalMeasures,
            List<ScoreNoteEvent> provedSharpOwners,
            List<ScoreNoteEvent> provedDoubleSharpOwners,
            List<SourceLocalAccidental.ProvedMark> provedDyadAccidentals,
            List<List<ScoreNoteEvent>> harmonicTails,
            List<OctaveMarkDetector.StaffSpan> printedOctaveSpans,
            List<ArtificialHarmonics.BeamedTouch> beamedTouches,
            List<ScoreNoteEvent> printedFingeringThreeOwners,
            List<PlayingTechniqueDetector.Staff> physicalStaffs) {}

    static AnalyzedPage analyzeWithPrintedSources(
            byte[] labels, byte[] gray, int width, int height, Annotations annotations,
            MusicalOcr ocr, int physicalPage, byte[] decoderGray,
            TablaturePlatform.Prepared preparedTabs)
            throws Exception {
        return analyzeWithPrintedSources(
                labels,
                gray,
                width,
                height,
                annotations,
                ocr,
                physicalPage,
                decoderGray,
                preparedTabs,
                null);
    }

    static AnalyzedPage analyzeWithPrintedSources(
            byte[] labels, byte[] gray, int width, int height, Annotations annotations,
            MusicalOcr ocr, int physicalPage, byte[] decoderGray,
            TablaturePlatform.Prepared preparedTabs, ScoreMeterChange inheritedMeter)
            throws Exception {
        return analyzeWithPrintedSources(labels, gray, width, height, annotations, ocr,
                physicalPage, decoderGray, preparedTabs, inheritedMeter, null, false);
    }

    static AnalyzedPage analyzeWithPrintedSources(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            Annotations annotations,
            MusicalOcr ocr,
            int physicalPage,
            byte[] decoderGray,
            TablaturePlatform.Prepared preparedTabs,
            ScoreMeterChange inheritedMeter,
            Integer initialKeyFifths,
            boolean standardViolin)
            throws Exception {
        try (var tupletRetries = TupletNumeralInk.memoizeRetries();
                var restIsolation = SixteenthRestDetector.memoizeRestIsolation();
                var beamConnections = BeamInkConnectivity.memoizeConnections();
                var staffTracks = RegionalStaffSeeds.memoizePage()) {
            return analyzePage(labels, gray, width, height, annotations, ocr, physicalPage,
                    decoderGray, preparedTabs, inheritedMeter, initialKeyFifths, standardViolin);
        }
    }

    private static AnalyzedPage analyzePage(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            Annotations annotations,
            MusicalOcr ocr,
            int physicalPage,
            byte[] decoderGray,
            TablaturePlatform.Prepared preparedTabs,
            ScoreMeterChange inheritedMeter,
            Integer initialKeyFifths,
            boolean standardViolin)
            throws Exception {
        if (decoderGray != null && (gray == null || decoderGray.length != gray.length))
            throw new IllegalArgumentException("Decoder grayscale dimensions must match source");
        if (physicalPage < -1) throw new IllegalArgumentException("Invalid physical source page");
        long pixels = (long) width * height;
        if (width <= 0
                || height <= 0
                || pixels > 20_000_000
                || labels == null
                || gray == null
                || labels.length != pixels
                || gray.length != pixels)
            throw new IllegalArgumentException(
                    "Expected equally sized masks and grayscale, at most 20 million pixels");
        for (byte label : labels)
            if (label < 0 || label > 5)
                throw new IllegalArgumentException("Labels must be in 0..5");
        Objects.requireNonNull(annotations);
        var prefetched = DocumentPageDecoder.matchingGeometry(labels, gray, decoderGray, width, height);
        if (prefetched != null) {
            labels = prefetched.labels();
            gray = prefetched.gray();
            decoderGray = prefetched.corrected();
        }
        byte[] tabSourceGray = gray;
        var sourceNumbers = annotations.measureNumbers.stream().map(NumberToken::internal).toList();
        var sourceAnnotations =
                ScorePageAnnotationSource.fromRawReader(
                        gray,
                        width,
                        height,
                        annotations.words.stream()
                                .map(
                                        w ->
                                                new ScorePageAnnotationSource.ReaderWord(
                                                        w.text(),
                                                        w.left(),
                                                        w.top(),
                                                        w.right(),
                                                        w.bottom()))
                                .toList(),
                        sourceNumbers);
        var prepared = preparedTabs == null
                ? TablaturePlatform.prepare(gray, width, height, annotations.words, annotations.tabWords, ocr)
                : preparedTabs;
        var tabWords = prepared.words();
        var tabs = prepared.withRhythm();
        labels = TablatureDecoder.withoutTabs(labels, width, height, tabs, false);
        gray = TablatureDecoder.withoutTabs(gray, width, height, tabs, true);
        byte[] annotationGray = gray;
        if (decoderGray != null)
            gray = TablatureDecoder.withoutTabs(decoderGray, width, height, tabs, true);
        // Tab exclusion can replace either plane. Its geometry needs a fresh proof.
        boolean reuseGeometry = prefetched != null
                && prefetched.labels() == labels && prefetched.geometryGray() == gray;
        var selectedOrigins = reuseGeometry ? prefetched.origins() : new SelectedMeasureOrigins();
        RegionalStaffSeeds.bindPreparedRasters(labels, gray, width, height);
        BeamInkConnectivity.bindPreparedRaster(gray);
        var geometry = reuseGeometry ? prefetched.geometry()
                : NativeDecoderStages.geometry(labels, gray, annotationGray, width, height, selectedOrigins, null);
        var measures = geometry.measures();
        labels = geometry.labels();
        RegionalStaffSeeds.bindPreparedRasters(labels, gray, width, height);
        measures = TablatureDecoder.reconcileMeasures(measures, tabs, width, height);
        var numberReads = ocr == null ? null : ocr.systemNumberReads(labels, annotationGray, width, height);
        var numbers = new java.util.ArrayList<>(MeasureNumberReconciler.withoutClefOverlaps(
                sourceNumbers, labels, width, height));
        if (MeasureNumberReconciler.firstMeasureNumber(measures, numbers) == 0 && numberReads != null)
            numbers.addAll(MeasureNumberReconciler.withoutClefOverlaps(
                    numberReads.supplement(measures, annotations.measureNumbers)
                            .stream().map(NumberToken::internal).toList(),
                    labels, width, height));
        var recognizedRests = new RecognizedMultiRestOrigins(selectedOrigins);
        var rests =
                MultiMeasureRestDetector.detect(
                        labels,
                        gray,
                        width,
                        height,
                        measures,
                        annotations.restCounts.stream().map(NumberToken::internal).toList(),
                        recognizedRests);
        var rawMeasures = measures;
        // Unnumbered systems still need the same bounded geometry repair as the native reader.
        measures =
                MeasureNumberReconciler.reconcile(measures, numbers, rests, labels, gray, annotationGray, width, height);
        recognizedRests.expanded(rawMeasures, measures);
        var rejectedAnchorTops = new HashSet<Float>();
        var words = annotations.words.stream().map(Word::internal).toList();
        measures =
                PrintedMeasureRhythmGuard.reconcile(
                        rawMeasures, measures, labels, gray, width, height, rejectedAnchorTops, words);
        var recoveredCadence =
                OverlappingQuarterCadence.recover(
                        rawMeasures, measures, labels, gray, width, height);
        measures = recoveredCadence.measures();
        labels = recoveredCadence.labels();
        RegionalStaffSeeds.bindPreparedRasters(labels, gray, width, height);
        measures =
                InlineSixteenthQuarterCadence.recover(
                        measures, labels, gray, annotationGray, width, height);
        measures =
                VerifiedOpeningMeterSlot.recover(
                        measures, labels, gray, annotationGray, width, height);
        measures = ClosedSixteenthPairBeforeHalf.recover(
                measures, labels, gray, annotationGray, width, height);
        measures =
                HalfDyadBeforeSixteenthBar.preserveInlineTriple(
                        rawMeasures, measures, labels, gray, annotationGray, width, height);
        measures =
                BeamedFlatBarline.joinLedgerOctaveFragments(
                        measures, labels, gray, annotationGray, width, height);
        measures =
                BeamedFlatBarline.joinPairedFlatTails(
                        measures, labels, gray, annotationGray, width, height);
        var sharpTails = BeamedFlatBarline.joinDottedSharpTails(measures, labels, gray, annotationGray, width, height);
        measures = sharpTails.measures();
        measures = ClosingDyadBarlines.join(measures, labels, gray, annotationGray, width, height);
        measures = FingeringGuideBarlines.recover(measures, gray, annotationGray, width, height);
        var beforeHarmonicJoin = measures;
        var harmonicJoinedMeasures =
                HarmonicBeamBarline.join(measures, labels, gray, annotationGray, width, height);
        measures = TerminalHollowHarmonicBarline.join(
                harmonicJoinedMeasures, labels, gray, annotationGray, width, height);
        measures = ClosedLedgerThirdRow.recoverBoundaries(
                measures, labels, annotationGray, gray, width, height);
        var tripleRuns =
                MidstaffSixteenthTripleBars.recover(
                        measures, labels, gray, annotationGray, width, height);
        measures = tripleRuns.measures();
        measures =
                HalfDyadBeforeSixteenthBar.recoverDotted(
                        measures, labels, gray, annotationGray, width, height, words);
        var fittedWithOverlaps = measures;
        measures = PrintedMeasureRhythmGuard.rejectUpperLedgerRows(measures, gray, width, height);
        final var retainedRegions = measures;
        var rejectedLedgerRows = retainedRegions == fittedWithOverlaps ? List.<MeasureRegion>of()
                : fittedWithOverlaps.stream().filter(region -> !retainedRegions.contains(region)).toList();
        measures = PrintedMeasureRhythmGuard.rejectFingeringGuideRows(
                measures, gray, annotationGray, width, height);
        measures = InlineSixteenthQuarterCadence.restoreIsolated(
                rawMeasures, measures, labels, gray, annotationGray, width, height);
        measures = InterruptedStaffHeader.discard(
                measures, labels, gray, annotationGray, width, height);
        measures = InterruptedClosingDyadBoundary.recover(measures, labels, gray, annotationGray, width, height);
        measures = BracketedGraceBarlines.recover(measures, labels, gray, annotationGray, width, height);
        measures = PrintedRepeatGlyphs.restoreClippedOpening(measures, labels, gray, annotationGray, width, height);
        measures = ParenthesizedSecondPass.join(measures, words, gray, annotationGray, width, height);
        recognizedRests.reindexed(measures);
        var numberingAnchors =
                rejectedAnchorTops.isEmpty()
                        ? numbers
                        : numbers.stream()
                                .filter(n -> !rejectedAnchorTops.contains(n.top()))
                                .toList();
        int firstMeasureNumber =
                MeasureNumberReconciler.firstMeasureNumber(measures, numberingAnchors);
        if (firstMeasureNumber == 0 && numberReads != null)
            firstMeasureNumber =
                    numberReads.firstMeasureNumber(measures);
        var clockPartSource =
                ScorePartProducerSource.capture(
                        sourceAnnotations, tabSourceGray, width, height, measures);
        var staffMeasures = List.copyOf(measures);
        var pageAnalysis = OmrScoreInterpreter.analyzePage(
                labels, gray, width, height, measures, annotationGray, rejectedLedgerRows);
        var score = pageAnalysis.score();
        var clockAnalysis = score;
        score =
                RecognizedMultiRestProjection.apply(
                        score, measures, labels, gray, width, height, recognizedRests);
        var openingMeter = MeterChangeDetector.captureOpeningMeterAlias(
                labels, gray, annotationGray, width, height, measures, score.notes(), score.rests());
        var wholeMeterAlias = MeterNumeralWholeNoteAlias.capture(
                openingMeter.notes(), measures, labels, gray, annotationGray, width, height,
                ocr == null ? null : ocr::readBoundaryMeterWithOcr);
        var noteOwners = InlineTripleMeterNoteAlias.remove(
                wholeMeterAlias.notes(), measures, labels, gray, annotationGray, width, height);
        noteOwners = tripleRuns.retain(noteOwners, labels, gray, annotationGray, width, height);
        var physicalStaffs = pageAnalysis.physicalStaffs();
        var contactedPedals = GlyphResources.pedals().reconcileStaffContact(
                noteOwners, measures, physicalStaffs, gray, annotationGray, width, height);
        var ownedSilence = CenteredWholeMeasureRest.reconcilePitchAliases(
                contactedPedals.notes(), score.rests(), measures, physicalStaffs, gray, annotationGray, width, height);
        var writtenRests = SixteenthRestDetector.recoverLedgerLowerHalfRests(
                ownedSilence.rests(), ownedSilence.notes(), measures, physicalStaffs,
                labels, gray, annotationGray, width, height);
        var rhythm =
                TripletRhythmDetector.withRests(
                        ownedSilence.notes(), writtenRests, measures, gray, annotationGray, width, height);
        var notes = rhythm.notes();
        var staffs = ScoreDynamicsDetector.alignStaffs(physicalStaffs, notes, height);
        // Thin octave dashes can fade in the paper-corrected note raster.
        var printedOctaveSpans = new java.util.ArrayList<OctaveMarkDetector.StaffSpan>();
        notes = OctaveMarkDetector.apply(
                words, staffs, measures, notes, annotationGray, width, height, printedOctaveSpans,
                clockAnalysis.clockProducerSource().accidentalCarries(), gray);
        notes =
                FingeringAnnotationFilter.removeWholeFingeringAliases(
                        words, staffs, measures, notes, gray, annotationGray, width, height);
        notes = FingeringAnnotationFilter.removeDetachedParentheticalAliases(
                words, staffs, measures, notes, gray, annotationGray, width, height);
        notes = FingeringAnnotationFilter.removeStandaloneSegueBeamAliases(
                words, staffs, measures, notes, gray, annotationGray, width, height);
        notes = FingeringAnnotationFilter.removeMergedSegueAliases(
                words, staffs, measures, notes, gray, annotationGray, width, height);
        notes = FingeringAnnotationFilter.removePairedFingeringAliases(
                words, staffs, measures, notes, gray, annotationGray, width, height);
        notes =
                FingeringAnnotationFilter.apply(
                        words, staffs, measures, notes, gray, annotationGray, width, height);
        if (!notes.isEmpty() && !staffs.isEmpty()) {
            var ornamentWords = new java.util.ArrayList<PlayingTechniqueDetector.Word>();
            for (var word : words) {
                String token = MusicalOcrEvidence.ornamentToken(word.text());
                if (!token.isEmpty())
                    ornamentWords.add(
                            new PlayingTechniqueDetector.Word(
                                    token, word.left(), word.top(), word.right(), word.bottom()));
            }
            if (ocr != null)
                ornamentWords.addAll(ocr.ornamentWords(annotationGray, width, height, staffs));
            if (ocr != null)
                ornamentWords.addAll(
                        ocr.crossRowPortWords(
                                annotationGray, width, height, staffs, measures, notes));
            // Note filtering can change staff ownership. Realign the surviving notes.
            notes =
                    PortableNoteOrnaments.applyWithAlignedStaffs(
                            GlyphResources.ornaments(),
                            labels,
                            gray,
                            width,
                            height,
                            measures,
                            notes,
                            ornamentWords,
                            ScoreDynamicsDetector.alignStaffs(physicalStaffs, notes, height));
        }
        notes = SixteenthBeamRailAlias.remove(notes, measures, gray, annotationGray, width, height);
        var beamedTouches = new java.util.ArrayList<ArtificialHarmonics.BeamedTouch>();
        notes = ArtificialHarmonics.apply(
                labels, gray, annotationGray, width, height, measures, notes, staffs,
                clockAnalysis.clockProducerSource().accidentalCarries(), beamedTouches);
        notes =
                ArtificialHarmonics.removeWholeTouchAliases(
                        notes, measures, labels, gray, annotationGray, width, height);
        notes = ScoreTiePitchGuard.apply(notes, score.keyChanges());
        notes = DottedCadenceShortBeams.apply(notes, measures, staffs, gray, width, height);
        List<PlayingTechniqueDetector.Word> dynamicEvidence = words;
        DirectionWordProvenance.Acquisition dynamicAcquisition = null;
        MusicalOcr.SuddenDynamicAcquisition suddenAcquisition = null;
        if (ocr != null) {
            dynamicEvidence = new java.util.ArrayList<>(words);
            suddenAcquisition =
                    ocr.acquiredDynamicsWithSuddenSource(
                            annotationGray, width, height, staffs, words);
            dynamicAcquisition = suddenAcquisition.expressionAcquisition();
            for (var word : dynamicAcquisition.words())
                if (!dynamicEvidence.contains(word)) dynamicEvidence.add(word);
        }
        var dynamicWords =
                staffs.isEmpty()
                        ? words
                        : GlyphResources.dynamics()
                                .recognize(gray, width, height, staffs, dynamicEvidence);
        if (ocr != null)
            dynamicWords =
                    ocr.supplementDynamics(
                            annotationGray, width, height, staffs, measures, notes, dynamicWords);
        if (suddenAcquisition != null)
            dynamicWords = suddenAcquisition.normalize(dynamicWords, gray, width, height);
        List<PlayingTechniqueDetector.Word> techniqueWords = words;
        if (ocr != null) {
            techniqueWords = new java.util.ArrayList<>(words);
            techniqueWords.addAll(
                    ocr.contextualDirections(
                            annotationGray,
                            width,
                            height,
                            staffs,
                            measures,
                            notes,
                            dynamicWords,
                            words));
            techniqueWords.addAll(
                    ocr.techniques(annotationGray, width, height, staffs, measures, notes));
        }
        var articulationWords = new java.util.ArrayList<>(techniqueWords);
        ExpressiveDirectionText.appendStaffStripWords(articulationWords, dynamicWords);
        notes =
                PrintedWordArticulations.apply(
                        articulationWords, staffs, measures, notes, labels, gray, width, height);
        var meters = new java.util.ArrayList<>(openingMeter.supplement(annotations.meters));
        for (var meter : wholeMeterAlias.inlineMeters()) {
            if (meters.stream().noneMatch(current -> current.measureIndex() == meter.measureIndex()))
                meters.add(meter);
        }
        var meterEvidence =
                ocr == null
                        ? new MeterEvidence(List.of(), List.of())
                        : ocr.meterEvidence(labels, annotationGray, width, height, measures, notes, rhythm.rests());
        var inferredMeters = ocr != null
                ? meterEvidence.changes()
                : MeterFontMatcher.standaloneReadings(labels, gray, width, height, measures, notes);
        if (tripleRuns.first() >= 0
                && meters.stream().noneMatch(m -> m.measureIndex() == tripleRuns.first()))
            meters.add(new ScoreMeterChange(tripleRuns.first(), 3, 4));
        if (!inferredMeters.isEmpty()) {
            var occupiedMeasures = new HashSet<Integer>();
            for (var meter : meters) occupiedMeasures.add(meter.measureIndex());
            for (var meter : inferredMeters)
                if (occupiedMeasures.add(meter.measureIndex())) meters.add(meter);
        }
        if (firstMeasureNumber == 0 && meters.stream().noneMatch(m -> m.measureIndex() == 0)) {
            var titled = OpeningPartTempo.titledMeter(
                    words, annotationGray, width, height, measures, physicalStaffs, notes);
            if (titled != null) {
                meters.add(titled.change());
                notes = titled.withoutMeterHeads(notes, measures.get(0));
            }
        }
        if (firstMeasureNumber == 0 && meters.stream().noneMatch(m -> m.measureIndex() == 0)) {
            var detached = MeterChangeDetector.pairedOpeningDetachedDuple(
                    labels, gray, annotationGray, width, height, measures, notes);
            if (detached != null) {
                meters.add(detached);
            }
        }
        if (meters.stream().noneMatch(m -> m.measureIndex() == 0)) {
            var paired = selectedOrigins.openingMeterFor(measures);
            if (paired != null) {
                meters.add(paired);
            }
        }
        meters.sort(java.util.Comparator.comparingInt(ScoreMeterChange::measureIndex));
        notes =
                SixteenthBeamRailAlias.removeClosedOctaveAliases(
                        notes,
                        measures,
                        meters,
                        inheritedMeter,
                        gray,
                        annotationGray,
                        width,
                        height);
        notes = SixteenthBeamRailAlias.removeClosingThirdAliases(
                notes, measures, meters, inheritedMeter, gray, annotationGray, width, height);
        notes = ClosedMonophonicSixteenths.restoreClosingRail(
                notes, measures, meters, inheritedMeter, gray, annotationGray, width, height);
        notes = SixteenthBeamRailAlias.removeBeforeHalfAliases(
                notes, measures, meters, inheritedMeter, gray, annotationGray, width, height);
        if (ocr != null) {
            var withContinuations = new java.util.ArrayList<>(dynamicWords);
            PrintedCrescendoDashes.supplementLinked(withContinuations,
                    gray, annotationGray, width, height, staffs, measures,
                    (crop, scale) -> ocr.contextualCrop(annotationGray, width, height,
                            crop.left(), crop.top(), crop.right(), crop.bottom(), scale));
            dynamicWords = withContinuations;
        }
        var dynamicDetection =
                ScoreDynamicsDetector.detectWithEvidence(
                        dynamicWords, staffs, measures, notes, gray, width, height, annotationGray);
        List<PlayingTechniqueDetector.Word> tempoWords = words;
        if (ocr != null) {
            tempoWords = new java.util.ArrayList<>(words);
            tempoWords.addAll(ocr.tempoWords(annotationGray, width, height));
        }
        var beatGlyphs = new java.util.ArrayList<TempoChangeDetector.BeatGlyph>();
        var tempoChanges = TempoChangeDetector.detectWithWords(
                        TempoChangeDetector.withIsolatedDigits(
                                annotations.tempoNumbers.stream()
                                        .map(NumberToken::internal)
                                        .toList(),
                                tempoWords,
                                gray,
                                width,
                                height),
                        tempoWords,
                        gray,
                        width,
                        height,
                        measures, beatGlyphs);
        notes = TempoEquationInk.withoutBeatGlyphs(notes, measures, beatGlyphs, width, height);
        firstMeasureNumber = TitledOpeningSourcePolicy.firstMeasureAfterTitledOpening(
                firstMeasureNumber, words, annotationGray, width, height, measures, meters);
        notes = PrintedTapRhythm.recover(
                notes, words, staffs, measures, meters,
                annotationGray, width, height);
        rhythm = CrossStaffSextuplets.read(notes, rhythm.rests(), measures, meters,
                physicalStaffs, gray, width, height);
        notes = rhythm.notes();
        var decoded =
                TablatureDecoder.apply(
                        new ScorePageInterpretation(
                                        measures,
                                        notes,
                                        firstMeasureNumber,
                                        score.keyChanges(),
                                        tempoChanges,
                                        meters,
                                        rhythm.rests(),
                                        PlayingTechniqueDetector.detectWithBows(
                                                techniqueWords,
                                                staffs,
                                                measures,
                                                notes,
                                                labels,
                                                gray,
                                                width,
                                                height, annotationGray),
                                        dynamicDetection.changes())
                                .withMultiRestGroups(
                                        PrintedMultiRestGroups.capture(
                                                score,
                                                measures,
                                                labels,
                                                gray,
                                                width,
                                                height,
                                                recognizedRests))
                                .withTremoloSource(
                                        score.tremoloSource()
                                                .retainFinalHeads(score.notes(), notes)
                                                .onPage(Math.max(0, physicalPage))),
                        tabs,
                        width,
                        height);
        for (var meter : annotations.meters)
            if (meter.measureIndex() >= decoded.measures().size())
                throw new IllegalArgumentException(
                        "Meter change is outside the detected measure range");
        var finalScore =
                PrintedPageEvidence.rejectStafflessPage(
                        TabMeter.apply(decoded, tabs, tabWords, width, height),
                        gray,
                        annotationGray,
                        width,
                        height,
                        !tabs.isEmpty());
        finalScore =
                WholeRestMeterContext.apply(
                        finalScore,
                        gray,
                        width,
                        height,
                        staffs,
                        meterEvidence.changes(),
                        meterEvidence.headers());
        // Resolve compound ratios only after the final meter and measure remapping are known.
        finalScore =
                finalScore.withNotes(
                        TripletRhythmDetector.compoundDuplets(
                                finalScore.notes(),
                                finalScore.measures(),
                                finalScore.meterChanges(),
                                gray,
                                width,
                                height),
                        java.util.stream.IntStream.range(0, finalScore.notes().size())
                                .boxed()
                                .toList());
        finalScore =
                finalScore.withNotes(
                        TripletOnsetOwnership.neutralPrintedPairs(
                                finalScore.notes(),
                                finalScore.measures(),
                                finalScore.meterChanges(),
                                annotationGray,
                                width,
                                height,
                                finalScore.openingPickup()),
                        java.util.stream.IntStream.range(0, finalScore.notes().size())
                                .boxed()
                                .toList());
        finalScore = finalScore.withNotes(
                TripletRhythmDetector.ordinarySixteenthDyadBars(finalScore.notes(), finalScore.rests(),
                        finalScore.measures(), finalScore.meterChanges(), gray, width, height),
                java.util.stream.IntStream.range(0, finalScore.notes().size()).boxed().toList());
        var repairedDyadBars = new java.util.ArrayList<Integer>();
        var provedDyadClock = TripletRhythmDetector.closeClippedDyadQuartets(
                finalScore.notes(), finalScore.rests(), finalScore.measures(), finalScore.meterChanges(),
                inheritedMeter, gray, annotationGray, width, height, repairedDyadBars);
        finalScore = finalScore.withNotes(provedDyadClock,
                java.util.stream.IntStream.range(0, finalScore.notes().size()).boxed().toList());
        var openingRest = WrappedEighthTriplets.closeOpeningSixFourNumeralRest(
                finalScore, labels, gray, annotationGray, width, height);
        finalScore = openingRest.score();
        var numeralAliasTriplets = WrappedEighthTriplets.closeNumeralAliasBars(
                finalScore, words, gray, annotationGray, width, height);
        finalScore = numeralAliasTriplets.score();
        var reversedUpstem = WrappedEighthTriplets.closeReversedUpstemTripletBars(
                finalScore, inheritedMeter, gray, annotationGray, width, height);
        finalScore = reversedUpstem.score();
        var neighborRecoveredTripletBars = new java.util.ArrayList<Integer>();
        var closedTriplets =
                WrappedEighthTriplets.closeQuarterBeatBars(
                        finalScore.notes(),
                        finalScore.rests(),
                        finalScore.measures(),
                        finalScore.meterChanges(),
                        gray,
                        width,
                        height,
                        labels,
                        annotationGray,
                        neighborRecoveredTripletBars);
        var retainedRailOwners = ClosedOctaveTripletBars.retainedRailOwners(
                closedTriplets, finalScore.measures(), gray, annotationGray, width, height);
        if (!retainedRailOwners.isEmpty()) {
            var retained = new java.util.ArrayList<ScoreNoteEvent>(retainedRailOwners.size());
            for (int owner : retainedRailOwners) retained.add(closedTriplets.get(owner));
            closedTriplets = List.copyOf(retained);
            finalScore = finalScore.withNotes(closedTriplets, retainedRailOwners);
        }
        var closedOctaves =
                ClosedOctaveTripletBars.capture(
                        closedTriplets,
                        finalScore.rests(),
                        finalScore.measures(),
                        finalScore.meterChanges(),
                        gray,
                        width,
                        height,
                        annotationGray,
                        inheritedMeter,
                        techniqueWords,
                        staffs);
        closedTriplets = closedOctaves.notes();
        if (closedTriplets != finalScore.notes())
            finalScore = finalScore.withNotes(closedTriplets,
                    java.util.stream.IntStream.range(0, closedTriplets.size()).boxed().toList());
        var upperLedgerTriplets =
                HighLedgerTripletBars.capture(finalScore, inheritedMeter, labels, gray, annotationGray, width, height);
        finalScore = upperLedgerTriplets.score();
        var mixedBeamTransition =
                EighthTripletsBeforeSixteenths.capture(
                        finalScore, annotationGray, gray, width, height, inheritedMeter);
        finalScore = mixedBeamTransition.score();
        finalScore =
                OpeningBeamPickup.apply(
                        finalScore,
                        labels,
                        gray,
                        width,
                        height,
                        staffs,
                        meterEvidence.changes(),
                        meterEvidence.headers(),
                        clockAnalysis);
        var expressionWords =
                ocr == null
                        ? articulationWords
                        : ocr.expressionWords(
                                articulationWords, dynamicAcquisition, annotationGray, width, height);
        expressionWords = SegueAccidentalOverlap.correct(
                expressionWords, finalScore, annotationGray, gray, width, height);
        if (ocr != null)
            expressionWords = ocr.forzandoWords(expressionWords, finalScore, staffs,
                    gray, annotationGray, width, height);
        else
            expressionWords = PrintedForzando.recover(expressionWords, finalScore, staffs,
                    gray, annotationGray, width, height, null);
        expressionWords = RepeatedSforzandoPiano.recover(
                expressionWords, finalScore, staffs, gray, annotationGray, width, height);
        var withExpressions =
                ScoreExpressionDetector.apply(
                        ScoreFermataDetector.withFermatasFromSource(
                                finalScore
                                        .withExpressiveEvents(
                                                finalScore.measures().isEmpty()
                                                        ? List.of()
                                                        : dynamicDetection.events())
                                        .withPlaybackDirections(
                                                ScoreNavigationDetector.detect(
                                                        ScoreNavigationDetector.withPdfDestinations(words, tabWords),
                                                        NavigationSignGlyphs.detect(
                                                                gray, width, height, staffs),
                                                        staffs,
                                                        finalScore.measures(),
                                                        width,
                                                        height)),
                                labels,
                                gray,
                                annotationGray,
                                width,
                                height,
                                staffs,
                                openingRest::ownsFermataInk),
                        expressionWords,
                        staffs,
                        gray,
                        width,
                        height,
                        GlyphResources.expressions());
        var finalInterpretation =
                TabBoundaryTies.apply(
                        ScorePedalDetector.apply(withExpressions, gray, width, height, staffs),
                        tabs,
                        tabSourceGray,
                        width,
                        height);
        finalInterpretation =
                PrintedRepeatNavigation.apply(
                        finalInterpretation, words, staffs, gray, annotationGray, null, width, height,
                        physicalPage, ocr == null ? null : ocr.countedOpeningOcr(annotationGray, width, height), null);
        finalInterpretation =
                finalInterpretation.withOpeningPickup(
                        (firstMeasureNumber <= 1
                                && MeasureNumberReconciler.provesOpeningPickup(
                                        finalInterpretation.measures(), numbers)
                                && OpeningPickupContent.keepsNumberedPickup(
                                        finalInterpretation.notes(),
                                        finalInterpretation.rests(),
                                        finalInterpretation.meterChanges()))
                            || OpeningPickupContent.provesPairedRestPickup(
                                    finalInterpretation, openingMeter.meter(), physicalPage));
        finalInterpretation =
                VerifiedCourtesyKeyTail.apply(
                        VerifiedCourtesyBoundary.apply(
                                finalInterpretation, labels, gray, width, height),
                        labels,
                        gray,
                        width,
                        height);
        final var pedalScore = finalInterpretation;
        final var pedalGray = gray;
        finalInterpretation =
                ScorePedalDetector.withGlyphs(
                        finalInterpretation,
                        PrintedPedalGlyphs.retainStaffContact(
                                        GlyphResources.pedals().detect(
                                                finalInterpretation.measures(), staffs, gray, width, height),
                                        contactedPedals.marks())
                                .stream()
                                .map(
                                        mark ->
                                                PrintedPedalColumns.locate(
                                                        mark, pedalScore, pedalGray, width, height))
                                .toList(),
                        width,
                        Math.max(0, physicalPage));
        finalInterpretation =
                ScoreArpeggioDetector.apply(
                        finalInterpretation,
                        gray,
                        width,
                        height,
                        staffs,
                        Math.max(0, physicalPage), annotationGray);
        finalInterpretation =
                PrintedCueSize.apply(
                        finalInterpretation, expressionWords, staffs, gray, width, height);
        PrintedPhraseEndpoints.Pending phrasePending = null;
        if (physicalPage >= 0)
            try {
                var captured =
                        PrintedSlurRecognition.captureObserved(
                                finalInterpretation,
                                physicalPage,
                                gray,
                                labels,
                                width,
                                height,
                                staffs, annotationGray);
                if (captured.isPresent()) {
                    finalInterpretation = captured.get().score();
                    phrasePending = captured.get().pending();
                }
            } catch (RuntimeException unavailable) {
                Diagnostics.log("Printed phrase capture unavailable: " + unavailable.getMessage());
            }
        if (physicalPage >= 0)
            finalInterpretation =
                    PrintedNaturalHarmonicDetector.apply(
                            finalInterpretation,
                            labels,
                            gray,
                            width,
                            height,
                            staffs,
                            techniqueWords,
                            physicalPage,
                            Float.NaN);
        if (physicalPage >= 0)
            finalInterpretation =
                    PrintedFallOffDetector.apply(
                            finalInterpretation,
                            gray,
                            width,
                            height,
                            staffs,
                            techniqueWords,
                            physicalPage);
        if (physicalPage >= 0)
            finalInterpretation =
                    PrintedParenthesisDetector.apply(
                            finalInterpretation,
                            gray,
                            width,
                            height,
                            staffs,
                            techniqueWords,
                            physicalPage);
        finalInterpretation = InSystemClosingDyad.apply(
                finalInterpretation, annotationGray, width, height);
        finalInterpretation = OwnedTertiaryBeamlets.applyMonophonic(
                finalInterpretation, gray, width, height);
        finalInterpretation =
                ClosedDottedSixteenths.applyClosedMonophonicHooks(
                        finalInterpretation, inheritedMeter, gray, annotationGray, width, height);
        finalInterpretation =
                ClosedDottedSixteenths.applyClosedTailDyadHooks(
                        finalInterpretation, inheritedMeter, gray, width, height);
        var harmonicTriplets =
                ClosedHarmonicTriplets.capture(
                        finalInterpretation.notes(), finalInterpretation.rests(),
                        finalInterpretation.measures(), finalInterpretation.meterChanges(),
                        inheritedMeter, annotationGray, gray, width, height);
        if (harmonicTriplets.notes() != finalInterpretation.notes())
            finalInterpretation = finalInterpretation.withNotes(
                    harmonicTriplets.notes(),
                    java.util.stream.IntStream.range(0, harmonicTriplets.notes().size()).boxed().toList());
        var beforeBeamCapture = finalInterpretation;
        if (physicalPage >= 0)
            finalInterpretation =
                    PrintedBeamSource.apply(
                            finalInterpretation,
                            labels,
                            gray,
                            width,
                            height,
                            staffs,
                            physicalPage,
                            phrasePending);
        boolean recoverDenseBeams = physicalPage >= 0 && finalInterpretation == beforeBeamCapture
                && PrintedBeamSource.denseUnclaimedPage(finalInterpretation);
        finalInterpretation = TripletRhythmDetector.projectClippedDyadQuartets(
                finalInterpretation, provedDyadClock, repairedDyadBars, physicalPage, width, height);
        finalInterpretation = WrappedEighthTriplets.completeRestoredTripletBeams(
                finalInterpretation, numeralAliasTriplets.repairedBars(), gray, annotationGray, width, height);
        finalInterpretation = WrappedEighthTriplets.projectNeighborBoundedTripletBeams(
                finalInterpretation, gray, annotationGray, width, height, words, neighborRecoveredTripletBars);
        finalInterpretation = WrappedEighthTriplets.projectOpenedQuarterTripletBeams(
                finalInterpretation, labels, gray, annotationGray, width, height, words);
        finalInterpretation =
                WrappedEighthTriplets.restoreStaffOverlaidSixFourTriplets(
                        finalInterpretation,
                        gray,
                        annotationGray,
                        width,
                        height,
                        words,
                        physicalPage);
        finalInterpretation = WrappedEighthTriplets.projectClosedSixFourTripletBeams(
                finalInterpretation, gray, annotationGray, width, height, words, physicalPage, labels);
        finalInterpretation = upperLedgerTriplets.markUnnumbered(finalInterpretation);
        finalInterpretation = WrappedEighthTriplets.projectReversedUpstemTripletBeams(
                finalInterpretation, gray, annotationGray, width, height, words, reversedUpstem.measures());
        finalInterpretation = harmonicTriplets.projectBeams(finalInterpretation, physicalPage);
        finalInterpretation = closedOctaves.projectBeams(finalInterpretation, physicalPage);
        finalInterpretation = closedOctaves.projectSlurs(
                finalInterpretation, physicalPage, annotationGray, gray, labels, width, height);
        finalInterpretation = PrintedTripletTransitionSlurs.apply(
                finalInterpretation, physicalPage, annotationGray, gray, labels, width, height);
        finalInterpretation = mixedBeamTransition.projectBeams(finalInterpretation, physicalPage);
        finalInterpretation = MixedUpperLedgerBeamSource.apply(
                finalInterpretation, annotationGray, gray, width, height);
        var accidentalTriplets =
                WrappedEighthTriplets.closeAccidentalMarkedTripletBars(
                        finalInterpretation, labels, gray, width, height);
        finalInterpretation = accidentalTriplets.score();
        finalInterpretation = WrappedEighthTriplets.closeDottedCommonTimeWithFlat(
                finalInterpretation, inheritedMeter, labels, gray, annotationGray, width, height);
        finalInterpretation =
                PrintedPassOmission.applyCommon(
                        finalInterpretation, words, staffs, gray, width, height, physicalPage);
        finalInterpretation =
                PrintedDottedTripletBar.apply(
                        finalInterpretation, null, gray, annotationGray, width, height, labels);
        finalInterpretation =
                TerminalDottedCadenceHooks.apply(finalInterpretation, null, gray, width, height);
        var provedDyadAccidentals = new java.util.ArrayList<SourceLocalAccidental.ProvedMark>();
        upperLedgerTriplets.captureSharps(finalInterpretation, gray, annotationGray, width, height,
                provedDyadAccidentals::add);
        finalInterpretation =
                ClosedSixteenthDyads.apply(
                        finalInterpretation,
                        inheritedMeter,
                        gray,
                        annotationGray,
                        width,
                        height,
                        physicalPage,
                        provedDyadAccidentals::add);
        finalInterpretation = ClosedOctaveRailRun.recover(
                finalInterpretation, inheritedMeter, labels, gray, annotationGray, width, height, physicalPage);
        finalInterpretation = ClosedDottedSixteenths.apply(finalInterpretation, gray, width, height);
        finalInterpretation = ClosedDottedHookCadence.apply(
                finalInterpretation, gray, annotationGray, width, height, physicalPage);
        finalInterpretation = ClosedDottedSixteenths.applyOpeningWideDyadHooks(
                finalInterpretation, gray, annotationGray, width, height, physicalPage);
        finalInterpretation = ClosedDottedThirds.removeDenseInsertedMarks(
                finalInterpretation, inheritedMeter, gray, annotationGray, width, height, physicalPage);
        finalInterpretation =
                ClosedDottedThirds.apply(
                        finalInterpretation, inheritedMeter, labels, gray, width, height);
        finalInterpretation = ClosedDottedSixteenths.repairClosedThirdsClock(
                finalInterpretation, gray, annotationGray, width, height);
        finalInterpretation =
                ClosedDottedSixteenths.applyClosedOctaveFragments(
                        finalInterpretation, inheritedMeter, gray, width, height, physicalPage);
        finalInterpretation =
                ClosedSixteenthPairBeforeHalf.captureBareHalf(
                        finalInterpretation, gray, annotationGray, width, height);
        finalInterpretation = ClosedDyadsBeforeHalf.apply(
                finalInterpretation, inheritedMeter, gray, annotationGray, width, height);
        finalInterpretation =
                ClosedDottedSixteenths.applyReversedOctaveHook(
                        finalInterpretation, inheritedMeter, labels, gray, width, height);
        finalInterpretation = ClosedDottedSixteenths.applyStaffSideTerminalHooks(
                finalInterpretation, inheritedMeter, gray, annotationGray, width, height, physicalPage);
        finalInterpretation = ClosedDoubleHarmonicQuarters.removeOwnedTouchHalves(
                finalInterpretation, gray, annotationGray, width, height);
        finalInterpretation =
                ClosedDoubleHarmonicQuarters.apply(
                        finalInterpretation, gray, annotationGray, width, height);
        finalInterpretation =
                DottedDyadMeasureSeparator.restorePrintedHooks(
                        finalInterpretation, gray, width, height, physicalPage);
        finalInterpretation =
                DottedOpeningBeamHooks.apply(
                        finalInterpretation, gray, annotationGray, width, height);
        finalInterpretation = ClosedDottedSixteenths.restoreDottedSixthLedgerOpening(
                finalInterpretation, inheritedMeter, labels, gray, annotationGray, width, height);
        finalInterpretation = ClosedDottedSixteenths.restoreGrandStaffDottedDyadPair(
                finalInterpretation, gray, annotationGray, width, height);
        finalInterpretation = ClosedDottedSixteenths.restoreOpposedStemDottedSixteenth(
                finalInterpretation, gray, annotationGray, width, height);
        finalInterpretation = ClosedDottedSixteenths.restoreClosedDottedSixthHooks(
                finalInterpretation, inheritedMeter, gray, annotationGray, width, height, physicalPage);
        finalInterpretation = ClosedDottedSixteenths.restoreStaffRuleHookOctaves(
                finalInterpretation, inheritedMeter, gray, annotationGray, width, height, physicalPage);
        finalInterpretation = ClosedDottedSixteenths.restoreDottedOctaveClock(
                finalInterpretation, inheritedMeter, gray, annotationGray, width, height, physicalPage);
        finalInterpretation =
                ClosedDottedSixteenths.restoreUnclaimedOctaveBeamGroups(
                        finalInterpretation, inheritedMeter, gray, annotationGray, width, height,
                        physicalPage);
        finalInterpretation = RepeatedTripleRailBass.capture(
                finalInterpretation, gray, annotationGray, width, height, physicalPage);
        finalInterpretation = OpposedDottedEighthVoices.capture(
                finalInterpretation, gray, annotationGray, width, height, physicalPage);
        finalInterpretation = OpposedOpeningChordVoices.capture(
                finalInterpretation, gray, annotationGray, width, height, physicalPage);
        finalInterpretation = RestLedMixedBeamRun.capture(
                finalInterpretation, gray, annotationGray, width, height, physicalPage);
        finalInterpretation = RestLedEighthChords.capture(
                finalInterpretation, gray, annotationGray, width, height, physicalPage);
        finalInterpretation = DottedOpeningLedgerRun.capture(
                finalInterpretation, gray, annotationGray, width, height, physicalPage);
        finalInterpretation = PenultimateHarmonicQuarterAlias.capture(
                finalInterpretation, labels, annotationGray, gray, width, height);
        var harmonicTail =
                HarmonicBeamBarline.recoverTail(
                        finalInterpretation,
                        beforeHarmonicJoin,
                        harmonicJoinedMeasures,
                        gray,
                        annotationGray,
                        width,
                        height);
        finalInterpretation = HalfDyadBeforeSixteenthBar.restoreCompactTripleQuarter(
                harmonicTail.score(), gray, annotationGray, width, height);
        finalInterpretation = InlineStraightOctaveTriples.removeFingeringRest(
                finalInterpretation, words, gray, annotationGray, width, height);
        finalInterpretation = ClosedSingleHarmonicQuarter.capture(
                finalInterpretation, labels, gray, annotationGray, width, height, initialKeyFifths);
        finalInterpretation = ClosedDoubleHarmonicQuarters.closeTerminalPair(
                finalInterpretation, gray, annotationGray, width, height);
        finalInterpretation = TerminalCompoundHarmonicQuarter.close(
                finalInterpretation, gray, annotationGray, width, height, words, initialKeyFifths, standardViolin);
        if (standardViolin)
            finalInterpretation = TerminalMixedHarmonicCadence.captureCompound(
                    finalInterpretation, annotationGray, gray, width, height);
        finalInterpretation = TerminalSharedArtificialHarmonics.close(
                finalInterpretation, gray, annotationGray, width, height, initialKeyFifths);
        finalInterpretation = StaffClosingLedgerQuarter.reassign(
                finalInterpretation, gray, annotationGray, width, height);
        finalInterpretation = ArtificialHarmonics.recoverClosedQuarterTouches(
                finalInterpretation, labels, gray, annotationGray, width, height,
                standardViolin ? initialKeyFifths : null);
        if (standardViolin && initialKeyFifths != null)
            finalInterpretation = ClosedDownstemCompoundQuarters.recover(
                    finalInterpretation, gray, annotationGray, width, height, initialKeyFifths);
        if (standardViolin && initialKeyFifths != null)
            finalInterpretation = ClosedUpstemHarmonicChange.recover(
                    finalInterpretation, gray, annotationGray, width, height, initialKeyFifths);
        if (standardViolin && initialKeyFifths != null)
            finalInterpretation = ClosedDoubleHarmonicQuarters.recoverHeaderedStack(
                    finalInterpretation, labels, gray, annotationGray, width, height, initialKeyFifths);
        if (standardViolin && initialKeyFifths != null)
            finalInterpretation = ClosedDoubleHarmonicQuarters.recoverMixedStemStack(
                    finalInterpretation, labels, gray, annotationGray, width, height, initialKeyFifths);
        finalInterpretation = ClosingTripletRhythm.restoreBeforeSixFour(
                finalInterpretation, inheritedMeter, labels, gray, annotationGray, width, height, physicalPage);
        finalInterpretation = OpeningOctaveTriplets.close(
                finalInterpretation, labels, gray, annotationGray, width, height, physicalPage);
        finalInterpretation =
                ClosedNinthBeamBar.restore(
                        finalInterpretation, gray, annotationGray, width, height, physicalPage);
        finalInterpretation = BeamedArtificialFourths.removeCompactTripletTouchAlias(
                finalInterpretation, inheritedMeter, labels, annotationGray, gray, width, height);
        finalInterpretation = ClosedMonophonicSixteenths.removeBorrowedRailEighth(
                finalInterpretation, inheritedMeter, gray, annotationGray, width, height);
        finalInterpretation = ClosedMonophonicSixteenths.restorePrintedGroups(
                finalInterpretation, inheritedMeter, gray, annotationGray, width, height);
        finalInterpretation = ClosedMonophonicSixteenths.restoreWrittenClock(
                finalInterpretation, inheritedMeter, words, gray, annotationGray, width, height);
        finalInterpretation = ClosedArpeggioTriplets.restore(
                finalInterpretation, inheritedMeter, gray, annotationGray, width, height);
        finalInterpretation = RepeatedBeamedTriplets.restoreClosedBassTriplets(
                finalInterpretation, inheritedMeter, labels, gray, annotationGray, width, height);
        finalInterpretation = ClosedMixedBeamClock.restore(
                finalInterpretation, inheritedMeter, words, gray, annotationGray, width, height);
        finalInterpretation = InlineStraightOctaveTriples.restoreChromaticClock(
                finalInterpretation, inheritedMeter, gray, annotationGray, width, height);
        finalInterpretation = ClosingOctaveSixteenths.restore(
                finalInterpretation, inheritedMeter, labels, gray, annotationGray, width, height);
        finalInterpretation = WrappedEighthTriplets.restoreClosedLedgerTriplets(
                finalInterpretation, labels, gray, annotationGray, width, height, words, physicalPage);
        var doubleSharpBeams = ClosedDoubleSharpBeams.restore(
                finalInterpretation, inheritedMeter, gray, annotationGray, width, height, physicalPage);
        finalInterpretation = doubleSharpBeams.score();
        finalInterpretation = ClosedDoubleHarmonicQuarters.recoverMergedThirdTouch(
                finalInterpretation, labels, gray, annotationGray, width, height, initialKeyFifths);
        finalInterpretation = ClosedSixteenthDyads.restoreStackedSharpCancellation(
                finalInterpretation, gray, annotationGray, width, height, provedDyadAccidentals::add);
        finalInterpretation = OpeningTripletNumeral.projectCurvedLowerMarks(
                finalInterpretation, labels, annotationGray, gray, width, height);
        if (recoverDenseBeams)
            finalInterpretation = PrintedBeamSource.recoverDensePage(
                    finalInterpretation, labels, gray, width, height, staffs, physicalPage);
        finalInterpretation = ClosedOctaveRailRun.completePrintedBeamQuartets(
                finalInterpretation, gray, annotationGray, width, height, staffs, physicalPage);
        finalInterpretation = ClosedMonophonicSixteenths.restoreOwnedSecondaryRails(
                finalInterpretation, gray, annotationGray, width, height);
        finalInterpretation = PrintedMeasureRepeatGlyphs.apply(
                finalInterpretation, annotationGray, width, height, physicalPage);
        finalInterpretation = ArtificialHarmonics.applyStemlessWholeFourths(
                finalInterpretation, gray, annotationGray, width, height);
        finalInterpretation =
                finalInterpretation.withClockContextSource(
                        ScoreClockContextCapture.capture(
                                labels,
                                gray,
                                width,
                                height,
                                finalInterpretation,
                                clockAnalysis,
                                clockPartSource,
                                meterEvidence.provenance(),
                                tabSourceGray));
        var pitched = ArtificialHarmonics.applyThirdPitches(
                labels, gray, width, height, finalInterpretation);
        var touches = OpenStringHarmonics.capture(
                labels, annotationGray, gray, width, height, pitched, words);
        var cadences = ocr == null && rejectedLedgerRows.isEmpty() && staffMeasures.equals(touches.measures())
                ? PrintedCadenceDurations.captureWithStaffs(
                        touches, labels, gray, width, height, physicalStaffs, annotationGray)
                : PrintedCadenceDurations.captureWithRejectedLedgerRows(
                        touches, labels, gray, width, height, rejectedLedgerRows, annotationGray);
        cadences = ClosedLedgerHalfDyad.capture(cadences, annotationGray, width, height);
        var provedSharpOwners = new java.util.ArrayList<>(accidentalTriplets.sharpOwners());
        provedSharpOwners.addAll(mixedBeamTransition.printedSharpOwners());
        provedSharpOwners.addAll(sharpTails.printedSharpOwners(clockAnalysis.notes(), measures, width, height));
        var terminalCadence = TerminalMixedHarmonicCadence.capture(
                cadences, labels, annotationGray, gray, width, height);
        // Late corrections can establish the harmonic pitches or the following quarter cadence.
        // Recheck only when the early harmonic proof saw different note or measure data.
        if (!terminalCadence.notes().equals(harmonicTriplets.notes()) || !terminalCadence.measures().equals(measures)) {
            var restored = ClosedHarmonicTriplets.capture(
                    terminalCadence.notes(), terminalCadence.rests(), terminalCadence.measures(),
                    terminalCadence.meterChanges(), inheritedMeter, annotationGray, gray, width, height);
            if (restored.notes() != terminalCadence.notes()) {
                terminalCadence = terminalCadence.withNotes(restored.notes(),
                        java.util.stream.IntStream.range(0, restored.notes().size()).boxed().toList());
                terminalCadence = restored.projectBeams(terminalCadence, physicalPage);
                terminalCadence = terminalCadence.withClockContextSource(
                        ScoreClockContextCapture.capture(labels, gray, width, height, terminalCadence,
                                clockAnalysis, clockPartSource, meterEvidence.provenance(), tabSourceGray));
            }
        }
        var printedDoubleSharps = new java.util.ArrayList<>(doubleSharpBeams.doubleSharps());
        var cleanedDottedOctaves = ClosedDottedSixteenths.restoreSideInkDottedOctaves(
                terminalCadence, inheritedMeter, labels, gray, annotationGray, width, height, physicalPage,
                provedDyadAccidentals::add);
        var recoveredClosingOctave = ClosingOctaveSixteenths.restoreThreeBeat(
                cleanedDottedOctaves, inheritedMeter, labels, gray, annotationGray, width, height);
        var opening = ClosedSixteenthDyads.restoreStraightOpeningDyadQuartets(
                recoveredClosingOctave, inheritedMeter, gray, annotationGray, width, height, physicalPage);
        var straight = ClosedSixteenthDyads.restoreStraightDottedQuartets(
                opening, inheritedMeter, gray, annotationGray, width, height, printedDoubleSharps::add);
        straight = ClosedSixteenthDyads.retainPhaseVerifiedSixths(
                straight, gray, annotationGray, width, height, physicalPage, provedDyadAccidentals::add);
        if (straight != terminalCadence)
            terminalCadence = straight.withClockContextSource(
                    ScoreClockContextCapture.capture(labels, gray, width, height, straight,
                            clockAnalysis, clockPartSource, meterEvidence.provenance(), tabSourceGray));
        terminalCadence = ClosedSixteenthDyads.retainCrossCutOpeningOctaves(
                terminalCadence, gray, annotationGray, labels, width, height, physicalPage);
        terminalCadence = ClosedSixteenthDyads.retainAttachedOctaveQuartets(
                terminalCadence, gray, annotationGray, width, height, physicalPage);
        var ledgerThirds = ClosedLedgerThirdRow.repair(terminalCadence, inheritedMeter, labels,
                annotationGray, gray, width, height, physicalPage, provedDyadAccidentals::add);
        if (ledgerThirds != terminalCadence)
            terminalCadence = ledgerThirds.withClockContextSource(ScoreClockContextCapture.capture(
                    labels, gray, width, height, ledgerThirds, clockAnalysis,
                    clockPartSource, meterEvidence.provenance(), tabSourceGray));
        terminalCadence = PrintedAccidentalSpineRecovery.reconcileLedgerSigns(
                terminalCadence, annotationGray, gray, width, height, provedDyadAccidentals::add);
        terminalCadence = PrintedAccidentalSpineRecovery.rejectPriorFingeringFlats(
                terminalCadence, labels, annotationGray, gray, width, height);
        terminalCadence = PrintedAccidentalSpineRecovery.reconcileBeamedFlats(
                terminalCadence, labels, annotationGray, gray, width, height, provedDyadAccidentals::add);
        terminalCadence = PrintedAccidentalSpineRecovery.reconcileRepeatedMonophonicSigns(
                terminalCadence, labels, annotationGray, gray, width, height, provedDyadAccidentals::add);
        terminalCadence = PrintedAccidentalSpineRecovery.reconcileDyadSigns(
                terminalCadence, labels, annotationGray, gray, width, height, provedDyadAccidentals::add);
        terminalCadence = PrintedAccidentalSpineRecovery.reconcileDyadFlats(
                terminalCadence, labels, annotationGray, gray, width, height, provedDyadAccidentals::add);
        terminalCadence = PrintedAccidentalSpineRecovery.reconcileLedgerNaturals(
                terminalCadence, labels, annotationGray, gray, width, height, provedDyadAccidentals::add);
        terminalCadence = PrintedAccidentalSpineRecovery.reconcileSpacedThirds(
                terminalCadence, labels, annotationGray, gray, width, height, provedDyadAccidentals::add);
        terminalCadence = BeamedDoubleFlatCarry.reconcile(
                terminalCadence, gray, annotationGray, width, height, provedDyadAccidentals::add)
                .withClockContextSource(terminalCadence.clockContextSource());
        terminalCadence = BeamedCancellationAccidental.recover(
                terminalCadence, annotationGray, gray, width, height, provedDyadAccidentals::add);
        terminalCadence = CompactDyadOctaveSpan.repair(
                terminalCadence, staffs, annotationGray, gray, width, height, printedOctaveSpans,
                provedDyadAccidentals::add).withClockContextSource(terminalCadence.clockContextSource());
        terminalCadence = PairedOctaveAccidentalCarry.repair(
                terminalCadence, staffs, annotationGray, gray, width, height, printedOctaveSpans,
                provedDyadAccidentals::add).withClockContextSource(terminalCadence.clockContextSource());
        terminalCadence = ClosedLedgerHalfDyad.captureTerminalSpaceSixth(
                terminalCadence, annotationGray, gray, width, height);
        terminalCadence = ClosedLedgerHalfDyad.captureTerminalStaffLine(
                terminalCadence, annotationGray, gray, width, height);
        if (annotationGray != gray)
            terminalCadence = TripletRhythmDetector.recoverSourceTriplets(terminalCadence, gray, annotationGray, width, height);
        terminalCadence = WrappedEighthTriplets.restoreStaffOverlappedTriplets(
                terminalCadence, gray, annotationGray, width, height);
        terminalCadence = WrappedEighthTriplets.restoreBorrowedTripletRail(
                terminalCadence, gray, annotationGray, width, height);
        terminalCadence = WrappedEighthTriplets.removeStemlessQuartetAliases(
                terminalCadence, gray, annotationGray, width, height);
        terminalCadence = WrappedEighthTriplets.restoreDottedLineRailOwnership(
                terminalCadence, gray, annotationGray, width, height);
        terminalCadence = WrappedEighthTriplets.restoreClosingUpstemHook(
                terminalCadence, gray, annotationGray, width, height);
        terminalCadence = ClosedMonophonicSixteenths.restoreMisreadQuartets(
                terminalCadence, gray, annotationGray, width, height);
        terminalCadence = PrintedTripletTransitionSlurs.recoverLongPhrases(
                terminalCadence, annotationGray, gray, width, height);
        terminalCadence = ParenthesizedSecondPass.capture(terminalCadence, words, gray,
                annotationGray, width, height, physicalPage);
        terminalCadence = PrintedQuarterTriplets.recover(terminalCadence, words, gray, annotationGray, width, height);
        var phrasing = PrintedStaccatoSlurs.apply(
                terminalCadence, physicalPage, labels, gray, annotationGray, width, height);
        var finalPage = OpeningPortatoSixteenths.restore(phrasing, gray, annotationGray, width, height);
        finalPage = ShortSixteenthMeasure.restoreMixedDupleRails(finalPage, gray, annotationGray, width, height, physicalPage);
        finalPage = ShortSixteenthMeasure.restoreUpwardBassQuartets(finalPage, gray, annotationGray, width, height);
        var continued = RepeatedBeamedTriplets.apply(finalPage, labels, annotationGray, width, height, inheritedMeter);
        continued = RepeatedBeamedTriplets.carryAcrossStaffs(
                continued, labels, gray, annotationGray, width, height, inheritedMeter);
        continued = TerminalQuintuplet.apply(continued, labels, gray, annotationGray, width, height, physicalPage);
        continued = PrintedTabCapo.capture(continued, tabs, tabWords, width, height, physicalPage);
        continued = CenteredWholeMeasureRest.recover(continued, labels, gray, annotationGray, width, height);
        var complete = PrintedCadenceDurations.restoreCompoundAfterCadenza(
                TerminalCutTime.apply(continued, gray, width, height), words);
        complete = OverlappingTripletChordClock.restore(
                complete, inheritedMeter, gray, annotationGray, width, height);
        complete = PrintedBeamCompletion.apply(complete, gray, annotationGray, width, height, staffs);
        return new AnalyzedPage(
                complete,
                clockAnalysis.notes(),
                clockAnalysis.clockProducerSource().localAccidentals(),
                measures,
                List.copyOf(provedSharpOwners),
                List.copyOf(printedDoubleSharps),
                List.copyOf(provedDyadAccidentals),
                harmonicTail.tails(),
                List.copyOf(printedOctaveSpans), List.copyOf(beamedTouches),
                mixedBeamTransition.printedFingeringThreeOwners(), staffs);
    }
}
