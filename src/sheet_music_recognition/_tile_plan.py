# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
"""Tile order, overlap ownership, and exact prediction reuse planning."""

from collections import Counter
from functools import lru_cache
import zlib

import numpy as np


def tile_starts(size):
    """Tail tiles retain the app's exact 320/192 ownership order."""
    if size < 1:
        raise ValueError("Image dimensions must be positive")
    last = max(0, size - 320)
    return [*range(0, last, 192), last]


@lru_cache(maxsize=1)
def tile_edges():
    axis = np.arange(320, dtype=np.int16)
    distance = np.minimum(axis, 319 - axis) + 1
    edges = np.minimum.outer(distance, distance).astype(np.uint8)
    edges.setflags(write=False)
    return edges


def _axis_confidence(size, starts, axis):
    length = min(size, len(axis))
    best = np.zeros(size, dtype=np.uint8)
    for start in starts:
        span = best[start:start + length]
        np.maximum(span, axis[:length], out=span)
    return best


def tile_windows(height, width, weights, rows, columns):
    ch, cw = min(320, height), min(320, width)
    edge = weights[:ch, :cw]
    if weights is tile_edges():
        if len(rows) == len(columns) == 1:
            yield (rows[0], columns[0]), True
            return
        # For a rectangular grid the best edge distance is the minimum
        # of the best horizontal and vertical distances at each pixel.
        axis = weights.max(axis=0)
        vertical = _axis_confidence(height, (row.start for row in rows), axis)
        horizontal = _axis_confidence(width, (col.start for col in columns), axis)
        previous = None
        for row in rows:
            row_weights = vertical[row]
            row_key = row_weights.tobytes()
            if row_key != previous:
                masks = {}
                previous = row_key
            for column in columns:
                column_weights = horizontal[column]
                key = column_weights.tobytes()
                mask = masks.get(key)
                if mask is None:
                    mask = edge >= np.minimum.outer(row_weights, column_weights)
                    masks[key] = mask
                # All tied winners write in the original traversal order.
                yield (row, column), mask
        return

    confidence = np.zeros((height, width), dtype=np.uint8)
    wins = np.empty((ch, cw), dtype=bool)
    for row in rows:
        for column in columns:
            local = confidence[row, column]
            np.greater_equal(edge, local, out=wins)
            np.copyto(local, edge, where=wins, casting="unsafe")
            yield (row, column), wins


def repeated_tile_plan(gray, rows, columns):
    # Identical tiles must match on the sample grid. Check every pixel of candidate pairs
    # before reuse, including thin staff rules and marks between sample points.
    samples = [hash(gray[row, column][::16, ::16].tobytes())
               for row in rows for column in columns]
    frequency = Counter(samples)
    positions = ((row, column) for row in rows for column in columns)
    keys = [zlib.crc32(np.ascontiguousarray(gray[row, column])) if frequency[sample] > 1 else None
            for sample, (row, column) in zip(samples, positions)]
    return tile_cache_plan(keys)


def affected_interval(ink):
    occupied = np.flatnonzero(ink)
    if not occupied.size:
        return None
    # The reviewed model's three pooling levels align outputs in groups of eight.
    # For a group starting at x, the input range is [x - 78, x + 85], inclusive,
    # including the dilated convolutions at the deepest level.
    first = max(0, (int(occupied[0]) - 85 + 7) // 8)
    last = min(39, (int(occupied[-1]) + 78) // 8)
    return slice(first * 8, (last + 1) * 8)


def sparse_pairs(gray, regions, decisions):
    """Pair single-use tiles whose nonwhite pixels affect disjoint output rectangles."""
    frequencies = Counter(key for key, _ in decisions if key is not None)
    pairs = {}
    white = set()
    # A group of 32 leaves at most 16 later predictions (1.56 MiB) in flight.
    for start in range(0, len(regions), 32):
        available = []
        for index in range(start, min(start + 32, len(regions))):
            key, _ = decisions[index]
            tile = gray[regions[index]]
            if key is not None and frequencies[key] > 1:
                if tile[0, 0] == 255 and tile.min() == 255:
                    white.add(index)
                continue
            ink = tile != 255
            rows = affected_interval(ink.any(axis=1))
            if rows is None:
                white.add(index)
                continue
            columns = affected_interval(ink.any(axis=0))
            if rows == columns == slice(0, 320):
                continue
            bounds = rows, columns
            for slot, (earlier, other) in enumerate(available):
                y, x = other
                if (y.stop <= rows.start or rows.stop <= y.start or
                        x.stop <= columns.start or columns.stop <= x.start):
                    pairs[earlier] = index, other, bounds
                    available.pop(slot)
                    break
            else:
                available.append((index, bounds))
    # A white reference costs one invocation unless the page already requires it.
    if len(pairs) < (1 if white else 2):
        return {}, set()
    return pairs, white


def tile_cache_plan(keys, capacity=64):
    """Retain as many successive exact-tile reuse opportunities as fit in memory."""
    keep = bytearray(len(keys))
    # Find the next request for each key before choosing which predictions to hold.
    following = {}
    next_use = [None] * len(keys)
    for index in range(len(keys) - 1, -1, -1):
        key = keys[index]
        if key is not None:
            next_use[index] = following.get(key)
            following[key] = index
    active = {}
    for index, (key, end) in enumerate(zip(keys, next_use)):
        active.pop(key, None)
        if end is None:
            continue
        keep[index] = 1
        active[key] = (end, index)
        if len(active) > capacity:
            # Dropping the interval that ends last leaves room for the most later hits.
            victim = max(active, key=active.get)
            _, start = active.pop(victim)
            keep[start] = 0
    return zip(keys, keep)
