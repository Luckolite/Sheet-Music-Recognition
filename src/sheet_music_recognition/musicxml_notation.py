# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
"""MusicXML element construction and exact written duration notation."""

from fractions import Fraction
from functools import lru_cache
from math import gcd
import math
import xml.etree.ElementTree as ET

DIVISIONS = 10080  # Exact common binary values and triplet/quintuplet/septuplet subdivisions.


def element(parent, tag, value=None, **attributes):
    node = ET.SubElement(parent, tag, {key: str(value) for key, value in attributes.items()})
    if value is not None:
        node.text = str(value)
    return node


def ticks(value):
    if not isinstance(value, (int, float)) or not math.isfinite(value) or value < 0:
        raise ValueError("MusicXML needs finite, nonnegative event times")
    return round(value * DIVISIONS)


def note_type(node, duration, event=None):
    pulse = event.get('boundedBeamPulse') if event else None
    if pulse:
        count, actual, normal = (pulse[k] for k in ('beamCount', 'actual', 'normal'))
        value = DIVISIONS // (1 << count)
        if duration * actual != value * normal:
            return
        element(node, 'type', '64th' if count == 4 else '16th')
        modification = element(node, 'time-modification')
        element(modification, 'actual-notes', actual)
        element(modification, 'normal-notes', normal)
        return
    actual = event.get('tupletActualNotes', 1) if event else 1
    normal = event.get('tupletNormalNotes', 1) if event else 1
    if (type(actual) is not int or type(normal) is not int or actual not in (1,2,3,4,5,6,7,9)
            or not 1 <= normal <= 16 or actual == 1 and normal != 1
            or actual == 9 and normal != 4):
        raise ValueError('Unsupported explicit tuplet ratio')
    if actual != 1:
        for denominator, name in ((1,'whole'), (2,'half'), (4,'quarter'), (8,'eighth'),
                                  (16,'16th'), (32,'32nd'), (64,'64th')):
            base = DIVISIONS * 4 // denominator
            for dots, scale in ((0,1), (1,1.5), (2,1.75)):
                if abs(duration - base*scale*normal/actual) <= 1:
                    element(node, 'type', name)
                    for _ in range(dots):
                        element(node, 'dot')
                    modification = element(node, 'time-modification')
                    element(modification, 'actual-notes', actual)
                    element(modification, 'normal-notes', normal)
                    return
        return  # An explicit ratio must not silently become ordinary or a different tuplet.
    for denominator, name in ((1, 'whole'), (2, 'half'), (4, 'quarter'), (8, 'eighth'),
                              (16, '16th'), (32, '32nd'), (64, '64th')):
        base = DIVISIONS * 4 // denominator
        for dots, scale in ((0, 1), (1, 1.5), (2, 1.75)):
            if abs(duration - base * scale) <= 1:
                element(node, 'type', name)
                for _ in range(dots):
                    element(node, 'dot')
                return
        for actual, normal in ((3, 2), (5, 4), (7, 4)):
            if abs(duration - base * normal / actual) <= 1:
                element(node, 'type', name)
                modification = element(node, 'time-modification')
                element(modification, 'actual-notes', actual)
                element(modification, 'normal-notes', normal)
                return


@lru_cache(maxsize=256)
def exact_written_parts(duration, values):
    """Fewest exact glyphs from a proved duration vocabulary; no clock rounding."""
    if not values or duration <= 0:
        return None
    quantum = 0
    for value in values:
        quantum = gcd(quantum, value)
    if duration % quantum:
        return None
    target = duration // quantum
    units = tuple(value // quantum for value in values)
    unreachable = target + 1
    count, choice = [unreachable] * (target + 1), [0] * (target + 1)
    count[0] = 0
    for amount in range(1, target + 1):
        for unit in units:
            if unit <= amount and count[amount-unit] + 1 < count[amount]:
                count[amount], choice[amount] = count[amount-unit] + 1, unit
    if not choice[target]:
        return None
    parts = []
    while target:
        parts.append(choice[target] * quantum)
        target -= choice[target]
    return tuple(sorted(parts, reverse=True))


def duration_parts(duration, events=()):
    """Split exact composite spans while retaining each head's explicit ratio."""
    heads = tuple(events) or (None,)
    probes = []
    for event in heads:
        probe = ET.Element('note')
        note_type(probe, duration, event)
        probes.append(probe)
    if all(probe.find('type') is not None for probe in probes):
        return (duration,)
    written_values = {Fraction(DIVISIONS * 4, denominator) * Fraction(numerator, 4)
                      for denominator in (1, 2, 4, 8, 16, 32, 64)
                      for numerator in (4, 6, 7)}
    if any(event and event.get('tupletActualNotes', 1) != 1 for event in heads):
        common = None
        for event in heads:
            actual = event.get('tupletActualNotes', 1) if event else 1
            normal = event.get('tupletNormalNotes', 1) if event else 1
            values = {int(value * normal / actual) for value in written_values
                      if (value * normal / actual).denominator == 1}
            common = values if common is None else common & values
        parts = exact_written_parts(duration, tuple(sorted(common, reverse=True)))
        return parts if parts is not None else (duration,)
    # Keep the existing inferred-clock boundary: only ordinary 64th-grid spans split.
    if duration % (DIVISIONS // 16):
        return (duration,)
    values = sorted((int(value) for value in written_values if value.denominator == 1), reverse=True)
    parts, remaining = [], duration
    while remaining:
        value = next(v for v in values if v <= remaining)
        parts.append(value)
        remaining -= value
    return tuple(parts)
