# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
"""Recognize oversized staff systems in the normal analysis raster."""

import numpy as np


def has_oversized_staff_system(gray):
    """Require continuous local five-line geometry before reducing a short crop."""
    height, width = gray.shape
    if width != 2048 or height > 1120:
        return False
    previous = None
    run = 0
    for left in range(64, width - 95, 128):
        coverage = np.count_nonzero(gray[:, left:left + 96] < 190, axis=1)
        dark_rows = np.flatnonzero(coverage >= 62)
        bands = np.split(dark_rows, np.flatnonzero(np.diff(dark_rows) > 1) + 1)
        lines = np.array([(band[0] + band[-1]) // 2 for band in bands if 1 <= len(band) <= 8])
        if len(lines) not in (5, 10):
            previous, run = None, 0
            continue
        gaps = np.diff(lines.reshape(-1, 5), axis=1)
        if gaps.min() < 34 or gaps.max() > 44 or np.ptp(gaps, axis=1).max() > 3:
            previous, run = None, 0
            continue
        if previous is not None and len(previous) == len(lines) and np.max(np.abs(lines - previous)) <= 12:
            run += 1
        else:
            run = 1
        if run >= 7:
            return True
        previous = lines
    return False
