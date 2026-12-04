# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
"""Guide camera geometry and sequential written-span records."""

import struct

CAMERA_FRAME_VERSION = 313
CAMERA_CURVATURE_VERSION = 314
WRITTEN_SPAN_VERSION = 315

CAMERA_CORNERS = ("tlX", "tlY", "trX", "trY", "brX", "brY", "blX", "blY")
CAMERA_CURVATURE_COEFFICIENTS = (
    "topQuadratic", "topSlope", "topCenter", "bottomQuadratic", "bottomSlope", "bottomCenter",
)
_CAMERA_X_MIN, _CAMERA_X_MAX = struct.unpack(">ff", struct.pack(">ff", -.02, 1.02))

def _write_camera_frame(output, frame, version):
    if frame is None:
        if version >= CAMERA_FRAME_VERSION:
            output.write(b"\x00")
        return
    if version < CAMERA_FRAME_VERSION:
        raise ValueError("Camera projection requires guide313")
    output.write(b"\x01" + camera_frame_bytes(frame))


def camera_frame_bytes(frame):
    """Validate and encode the eight camera corners in guide precision."""
    if not isinstance(frame, dict) or frame.keys() != set(CAMERA_CORNERS):
        raise ValueError("Invalid camera guide frame fields")
    values = tuple(frame[key] for key in CAMERA_CORNERS)
    if any(type(value) not in (float, int) or not -1 <= value <= 2 for value in values):
        raise ValueError("Invalid camera guide frame coordinate")
    encoded = struct.pack(">8f", *values)
    tlx, tly, trx, try_, brx, bry, blx, bly = struct.unpack(">8f", encoded)
    if not (tlx < trx and blx < brx and tly < bly and try_ < bry):
        raise ValueError("Unordered camera frame corners")
    points = ((tlx, tly), (trx, try_), (brx, bry), (blx, bly))
    for i, (x, y) in enumerate(points):
        next_x, next_y = points[(i + 1) % 4]
        opposite_x, opposite_y = points[(i + 2) % 4]
        if not (_CAMERA_X_MIN <= x <= _CAMERA_X_MAX and 0 <= y <= 1
                and (next_x - x) * (opposite_y - next_y) - (next_y - y) * (opposite_x - next_x) > .00001):
            raise ValueError("Invalid camera frame geometry")
    return encoded


def camera_curvature_bytes(frame):
    """Validate and encode the bowed page limits in guide precision."""
    if not isinstance(frame, dict) or frame.keys() != set(CAMERA_CURVATURE_COEFFICIENTS):
        raise ValueError("Invalid bowed camera guide frame fields")
    values = tuple(frame[name] for name in CAMERA_CURVATURE_COEFFICIENTS)
    if any(type(value) not in (float, int) or not -2 <= value <= 2 for value in values):
        raise ValueError("Invalid bowed camera guide frame coefficient")
    encoded = struct.pack(">6f", *values)
    ta, tb, tc, ba, bb, bc = struct.unpack(">6f", encoded)
    height = bc - tc
    if not (0 < ta <= 2 and -2 <= ba < 0 and abs(tb) <= 1 and abs(bb) <= 1
            and 0 <= tc and bc <= 1 and height >= .5):
        raise ValueError("Invalid bowed camera frame limits")
    if height + (ba - ta) * .25 - abs(bb - tb) * .5 < .549999 * height:
        raise ValueError("Bowed camera frame crosses or compresses rows")
    return encoded


def _write_camera_curvature(output, frame, version):
    if frame is None:
        if version >= CAMERA_CURVATURE_VERSION:
            output.write(b"\x00")
        return
    if version < CAMERA_CURVATURE_VERSION:
        raise ValueError("Bowed camera projection requires guide314")
    output.write(b"\x01" + camera_curvature_bytes(frame))

def _write_written_spans(output, spans, version, measures, pack):
    if not isinstance(spans, dict) or len(spans) > measures:
        raise ValueError("Invalid written span count")
    if version < WRITTEN_SPAN_VERSION:
        if spans:
            raise ValueError("Sequential written spans require guide315")
        return
    records = []
    for index, beats in spans.items():
        if not isinstance(index, str) or not index.isascii() or not index.isdecimal() or len(index) > 5:
            raise ValueError("Invalid written span index")
        measure = int(index)
        if str(measure) != index or not 0 <= measure < measures or type(beats) is not int or beats not in (2, 3):
            raise ValueError("Invalid sequential written span")
        records.append((measure, beats))
    pack(output, "i", len(records))
    for record in sorted(records):
        pack(output, "iB", *record)

def write_layout(output, score, guide_version, measure_count, pack):
    camera = score.get("cameraGuideFrame")
    curvature = score.get("cameraCurvatureGuideFrame")
    if camera is not None and curvature is not None:
        raise ValueError("A guide may have only one camera projection")
    _write_camera_frame(output, camera, guide_version)
    _write_camera_curvature(output, curvature, guide_version)
    _write_written_spans(output, score.get("sourceWrittenSpans", {}), guide_version, measure_count, pack)
