// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** Reuses the original page staff scan and normalized measure bounds for one tempo pass. */
final class TempoDirectionGeometry {
    private final byte[] gray;
    private final int width, height;
    private final List<MeasureRegion> original;
    private List<RawStaffLineDetector.StaffLines> staffs;
    private List<MeasureRegion> measures;

    TempoDirectionGeometry(byte[] gray, int width, int height, List<MeasureRegion> original) {
        this.gray = gray;
        this.width = width;
        this.height = height;
        this.original = original;
    }

    List<RawStaffLineDetector.StaffLines> staffs() {
        if (staffs == null) staffs = RawStaffLineDetector.detectPrepared(gray, width, height);
        return staffs;
    }

    List<MeasureRegion> measures() {
        if (measures == null) measures = directionMeasures(original, staffs(), height);
        return measures;
    }
    private static List<MeasureRegion> directionMeasures(
            List<MeasureRegion> measures, List<RawStaffLineDetector.StaffLines> staffs, int height) {
        List<MeasureRegion> result = new ArrayList<>();
        for (var measure : measures) {
            float top = measure.top();
            for (var staff : staffs) {
                float delta = staff.top() - measure.top() * height;
                if (delta >= 0
                        && delta <= staff.gap() * 3
                        && staff.bottom() < measure.bottom() * height) {
                    top = staff.top() / (float) height;
                    break;
                }
            }
            result.add(new MeasureRegion(measure.left(), measure.right(), top, measure.bottom()));
        }
        return result;
    }

}
