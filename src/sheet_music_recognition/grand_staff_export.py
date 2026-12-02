# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
"""Preserve a physically braced pair in the exported written score."""

import xml.etree.ElementTree as ET


def _has_pair(page):
    pair = page.get('printedGrandStaff')
    fields = {'upperStaffIndex': 0, 'lowerStaffIndex': 1, 'staffCount': 2}
    if not isinstance(pair, dict) or pair.keys() != fields.keys():
        return False
    if any(type(pair[key]) is not int or pair[key] != value for key, value in fields.items()):
        return False
    score = page.get('score', {})
    native = [*score.get('notes', ()), *score.get('rests', ())]
    return (all(isinstance(row, dict) and type(row.get('staffIndex')) is int
                and type(row.get('staffCount')) is int and row['staffCount'] == 2 for row in native)
            and {row.get('staffIndex') for row in native} == {0, 1})


def _insert(node, tag, value, following=()):
    marker = ET.Element(tag)
    marker.text = str(value)
    after = next((i for i, child in enumerate(node) if child.tag in following), len(node))
    node.insert(after, marker)


def _staff_element(node, staff):
    if node.tag == 'note':
        _insert(node, 'staff', staff, ('beam', 'notations', 'lyric', 'play', 'listen'))
    elif node.tag == 'direction':
        _insert(node, 'staff', staff, ('sound', 'listening'))
    elif node.tag == 'forward':
        _insert(node, 'staff', staff)
    elif node.tag == 'attributes':
        for field in (*node.findall('clef'), *node.findall('measure-style')):
            field.set('number', str(staff))


def _voice_ids(part):
    return {int(voice.text) for voice in part.findall('measure/*/voice')}


def join(root, pages, bars, divisions):
    """Join complete proven pairs while retaining each lane's independently rendered clock."""
    if not pages or not all(_has_pair(page) for page in pages):
        return
    parts = root.findall('part')
    if [part.get('id') for part in parts] != ['P1', 'P2']:
        return
    upper, lower = parts
    upper_bars, lower_bars = upper.findall('measure'), lower.findall('measure')
    if len(upper_bars) != len(bars) or len(lower_bars) != len(bars):
        raise ValueError('Printed grand staff has mismatched written measure timelines')
    first_lower_voice = max(_voice_ids(upper), default=0) + 1
    voices = {voice: index for index, voice in enumerate(sorted(_voice_ids(lower)), first_lower_voice)}
    for index, (a, b, bar) in enumerate(zip(upper_bars, lower_bars, bars)):
        top_attributes, bottom_attributes = a[0], b[0]
        if (a.get('number') != b.get('number') or top_attributes.tag != 'attributes'
                or bottom_attributes.tag != 'attributes'
                or any(attrs.findtext('divisions') != str(divisions)
                       for attrs in (top_attributes, bottom_attributes))):
            raise ValueError('Printed grand staff has incompatible written measures')
        repeated_tempos = {ET.tostring(node) for node in a.findall('direction')
                           if node.find('direction-type/metronome') is not None}
        for node in a:
            _staff_element(node, 1)
        _staff_element(bottom_attributes, 2)
        if index == 0:
            _insert(top_attributes, 'staves', 2, ('clef', 'measure-style'))
            _insert(top_attributes, 'part-symbol', 'brace', ('clef', 'measure-style'))
        for clef in bottom_attributes.findall('clef'):
            position = next((i for i, node in enumerate(top_attributes) if node.tag == 'measure-style'),
                            len(top_attributes))
            top_attributes.insert(position, clef)
        top_attributes.extend(bottom_attributes.findall('measure-style'))
        barline = a.find('barline[@location="right"]')
        if barline is not None:
            a.remove(barline)
        ET.SubElement(ET.SubElement(a, 'backup'), 'duration').text = str(bar['length'])
        for node in list(b)[1:]:
            if node.tag == 'barline' or (node.tag == 'direction' and ET.tostring(node) in repeated_tempos):
                continue
            _staff_element(node, 2)
            voice = node.find('voice')
            if voice is not None:
                voice.text = str(voices[int(voice.text)])
            a.append(node)
        if barline is not None:
            a.append(barline)
    part_list = root.find('part-list')
    part_list.remove(part_list.find('score-part[@id="P2"]'))
    part_list.find('score-part[@id="P1"]/part-name').text = 'Grand staff'
    root.remove(lower)
