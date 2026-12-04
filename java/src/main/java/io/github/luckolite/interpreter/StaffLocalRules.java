// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Selects the attempts for local printed staff rules. */
final class StaffLocalRules {
    private StaffLocalRules() {}

    static float[] localRules(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            float x,
            int headLeft,
            int headRight,
            float referenceBottom,
            float gap) {
        return localRules(
                labels, gray, width, height, x, headLeft, headRight, referenceBottom, gap, false);
    }

    static float[] localRules(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            float x,
            int headLeft,
            int headRight,
            float referenceBottom,
            float gap,
            boolean curved) {
        // Curled paper can turn sharply after the final reliable wide sample.
        // Compare complete rules in a sloped window instead of extrapolating
        // the last wide-strip slope past the printed note.
        // Require page-level curvature evidence before trying inclined rules:
        // beams on a flat staff can otherwise form a competing tilted pattern.
        if (StaffRasterSourcePolicy.REUSE_LOCAL_PROJECTION) {
            if (!curved) {
                return StaffPitchTrack.localRulesWithSlope(labels, gray, width, height, x, headLeft, headRight,
                        referenceBottom, gap, 0);
            }
            return StaffPitchTrack.retryLocalRules(labels, gray, width, height, x, headLeft, headRight,
                    referenceBottom, gap, false, false, 205);
        } else {
            for (float slope :
                    curved
                            ? new float[] {0, .04f, -.04f, .08f, -.08f, .12f, -.12f, .16f, -.16f}
                            : new float[] {0}) {
                float[] found =
                        StaffPitchTrack.localRulesWithSlope(
                                labels,
                                gray,
                                width,
                                height,
                                x,
                                headLeft,
                                headRight,
                                referenceBottom,
                                gap,
                                slope);
                if (found != null) return found;
            }
            return null;
        }
    }

    /** White paper can curl beyond the last broad sample. Require all five rules
     * on both sides of the head before replacing that broad pitch reference. */
    static float[] localPrintedRules(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            float x,
            int headLeft,
            int headRight,
            float referenceBottom,
            float gap) {
        if (StaffRasterSourcePolicy.REUSE_LOCAL_PROJECTION) {
            return StaffPitchTrack.retryLocalRules(labels, gray, width, height, x, headLeft, headRight,
                    referenceBottom, gap, true, false, 205);
        } else {
            for (float slope : new float[] {0, .04f, -.04f, .08f, -.08f, .12f, -.12f, .16f, -.16f}) {
                float[] found =
                        StaffPitchTrack.localRulesWithSlope(
                                labels,
                                gray,
                                width,
                                height,
                                x,
                                headLeft,
                                headRight,
                                referenceBottom,
                                gap,
                                slope,
                                true);
                if (found != null) return found;
            }
            return null;
        }
    }

    /** A pale local group still needs all five contrasted rules on both sides
     * and the same semantic staff support as the ordinary printed-rule path. */
    static float[] localFadedRules(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            float x,
            int headLeft,
            int headRight,
            float referenceBottom,
            float gap) {
        if (StaffRasterSourcePolicy.REUSE_LOCAL_PROJECTION) {
            return StaffPitchTrack.retryLocalRules(labels, gray, width, height, x, headLeft, headRight,
                    referenceBottom, gap, true, false, 225);
        } else {
            for (float slope : new float[] {0, .04f, -.04f, .08f, -.08f, .12f, -.12f, .16f, -.16f}) {
                float[] found =
                        StaffPitchTrack.localRulesWithSlope(
                                labels,
                                gray,
                                width,
                                height,
                                x,
                                headLeft,
                                headRight,
                                referenceBottom,
                                gap,
                                slope,
                                true,
                                false,
                                225);
                if (found != null) return found;
            }
            return null;
        }
    }

    /** A beam may cover one rule beside a head near the printed staff edge.
     * Keep nine independently contrasted side/rule observations and require
     * thick ink plus a staff label at the single covered observation. */
    static float[] localOccludedRules(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            float x,
            int headLeft,
            int headRight,
            float referenceBottom,
            float gap) {
        if (StaffRasterSourcePolicy.REUSE_LOCAL_PROJECTION) {
            return StaffPitchTrack.retryLocalRules(labels, gray, width, height, x, headLeft, headRight,
                    referenceBottom, gap, true, true, 205);
        } else {
            for (float slope : new float[] {0, .04f, -.04f, .08f, -.08f, .12f, -.12f, .16f, -.16f}) {
                float[] found =
                        StaffPitchTrack.localRulesWithSlope(
                                labels,
                                gray,
                                width,
                                height,
                                x,
                                headLeft,
                                headRight,
                                referenceBottom,
                                gap,
                                slope,
                                true,
                                true);
                if (found != null) return found;
            }
            return null;
        }
    }
}
