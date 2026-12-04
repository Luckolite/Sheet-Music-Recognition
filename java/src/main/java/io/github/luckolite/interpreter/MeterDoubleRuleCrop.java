// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.MeterSignatureGeometry.TrimMode;

import java.util.List;

/** Detaches verified boundary ink from an otherwise unread meter crop. */
final class MeterDoubleRuleCrop {
    private MeterDoubleRuleCrop() {}

    /** Recover a numeral slot from the local rails when skew hid its original crop. */
    static List<MeterChangeDetector.Crop> supplement(
            List<MeterChangeDetector.Crop> existing, byte[] labels, byte[] gray, int width, int height,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes) {
        return supplement(existing, labels, gray, width, height, measures, notes, null);
    }

    static List<MeterChangeDetector.Crop> supplement(
            List<MeterChangeDetector.Crop> existing, byte[] labels, byte[] gray, int width, int height,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes,
            List<RawStaffLineDetector.StaffLines> rawStaffs) {
        return MeterSignatureGeometry.supplement(existing, labels, gray, width, height, measures, notes,
                rawStaffs, TrimMode.CONNECTED_PAIR);
    }

    static MeterChangeDetector.Crop trim(
            MeterChangeDetector.Crop crop, byte[] gray, int width, int height, float ownerLeft) {
        return MeterSignatureGeometry.trim(crop, gray, width, height, ownerLeft, TrimMode.CONNECTED_RULE);
    }

    static MeterChangeDetector.Crop trimPair(
            MeterChangeDetector.Crop crop, byte[] gray, int width, int height, float ownerLeft) {
        return MeterSignatureGeometry.trim(crop, gray, width, height, ownerLeft, TrimMode.CONNECTED_PAIR);
    }

}
