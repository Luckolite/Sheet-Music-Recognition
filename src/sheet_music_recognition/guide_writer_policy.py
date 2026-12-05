# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
"""Wire versions and compatibility rules for this guide distribution."""

printed_expression_wire = None

RECOGNITION_REVISION = 198
GUIDE_VERSION = 302
SUPPORTED_GUIDE_VERSIONS = tuple(range(260, 309))
LIMITED_CADENCE_VERSIONS = (303,)
HAS_OCTUPLETS = False
EXPLICIT_NORMAL_DIVISORS = (2, 4)
DEFAULT_NORMAL_COUNTS = {3: 2, 5: 4, 6: 4, 7: 4}
TUPLET_DIVISORS = (1, 2, 3, 4, 5, 6, 7)
LOWER_LEGACY_TEMPO = True
VALIDATE_LEGACY_EXTENSIONS = False
NATURAL_PREFIX_SIGNS = (-1, 1)
NATURAL_PREFIX_ERROR = "Natural prefix requires a printed flat or sharp"
HAS_LAYOUT_TAIL = False
