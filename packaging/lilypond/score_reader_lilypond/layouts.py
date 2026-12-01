# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
"""Prepare temporary MusicXML for the requested engraving layout."""
from collections import defaultdict
from fractions import Fraction
from xml.etree import ElementTree as ET
from zipfile import BadZipFile, ZipFile, is_zipfile

LAYOUTS = ('original', 'guitar', 'single-staff')


def prepare(source, destination, layout):
    if layout not in LAYOUTS:
        raise ValueError(f'Unknown sheet layout: {layout}')
    compressed = source.suffix.lower() == '.mxl' or is_zipfile(source)
    try:
        tree = _read_score(source, compressed)
    except (BadZipFile, ET.ParseError, KeyError) as error:
        raise ValueError('Could not read the MusicXML score') from error
    root = tree.getroot()
    if root.tag != 'score-partwise':
        raise ValueError('Sheet PDF export requires score-partwise MusicXML')
    if not root.findall('part/measure'):
        raise ValueError('MusicXML contains no score measures')
    if layout == 'original' and not compressed:
        return source
    if layout == 'guitar':
        _guitar(root)
    elif layout == 'single-staff':
        _single_staff(root)
    tree.write(destination, encoding='utf-8', xml_declaration=True)
    return destination


def _read_score(source, compressed):
    if not compressed:
        return ET.parse(source)
    with ZipFile(source) as archive:
        with archive.open('META-INF/container.xml') as stream:
            container = ET.parse(stream)
        for entry in container.findall('{*}rootfiles/{*}rootfile'):
            if entry.get('media-type', 'application/vnd.recordare.musicxml+xml') == 'application/vnd.recordare.musicxml+xml':
                with archive.open(entry.attrib['full-path']) as stream:
                    return ET.parse(stream)
    raise ValueError('Compressed MusicXML contains no score rootfile')


def _guitar(root):
    for part in root.findall('part'):
        if part.find('.//unpitched') is not None:
            raise ValueError('Guitar layout requires pitched music')
        first = part.find('measure')
        if first is None:
            continue
        attributes = first.find('attributes')
        if attributes is None:
            attributes = ET.Element('attributes')
            first.insert(0, attributes)
        count = int(attributes.findtext('staves', '1'))
        for group in part.findall('measure/attributes'):
            for child in list(group):
                if child.tag in ('clef', 'staff-details'):
                    group.remove(child)
        for technical in part.findall('.//note/notations/technical'):
            for child in list(technical):
                if child.tag in ('string', 'fret'):
                    technical.remove(child)
        for staff in range(1, count + 1):
            number = {'number': str(staff)} if count > 1 else {}
            clef = ET.Element('clef', number)
            ET.SubElement(clef, 'sign').text = 'TAB'
            ET.SubElement(clef, 'line').text = '5'
            boundary = next((i for i, node in enumerate(attributes)
                             if node.tag in ('staff-details', 'transpose', 'measure-style')),
                            len(attributes))
            attributes.insert(boundary, clef)
            details = ET.Element('staff-details', number)
            ET.SubElement(details, 'staff-lines').text = '6'
            for line, (step, octave) in enumerate(zip('EADGBE', (2, 2, 3, 3, 3, 4)), 1):
                tuning = ET.SubElement(details, 'staff-tuning', line=str(line))
                ET.SubElement(tuning, 'tuning-step').text = step
                ET.SubElement(tuning, 'tuning-octave').text = str(octave)
            boundary = next((i for i, node in enumerate(attributes)
                             if node.tag in ('transpose', 'measure-style')), len(attributes))
            attributes.insert(boundary, details)


def _tied_voices(measures):
    """Keep a tied continuation with its attack across a staff change."""
    groups = defaultdict(list)
    divisions = 1
    measure_start = Fraction(0)
    for measure in measures:
        cursor = onset = extent = measure_start
        chord = []
        for node in measure:
            if node.tag == 'attributes':
                divisions = int(node.findtext('divisions', str(divisions)))
            duration = Fraction(int(node.findtext('duration', '0')), divisions)
            if node.tag in ('backup', 'forward'):
                cursor += -duration if node.tag == 'backup' else duration
            if node.tag == 'note':
                if node.find('chord') is None:
                    onset = cursor
                    cursor += duration
                    chord = []
                    groups[onset].append(chord)
                elif not chord:
                    raise ValueError('MusicXML chord has no initial note')
                chord.append((node, duration))
            extent = max(extent, cursor)
        measure_start = extent

    pending = defaultdict(list)
    assigned = {}
    for onset, chords in sorted(groups.items()):
        for chord in chords:
            head = chord[0][0]
            voice = head.findtext('voice', '1')
            staff = int(head.findtext('staff', '1'))
            starts, inherited = [], set()
            for node, duration in chord:
                pitch = node.find('pitch')
                if pitch is None:
                    continue
                identity = (voice, pitch.findtext('step'), pitch.findtext('octave'),
                            Fraction(pitch.findtext('alter', '0')))
                if node.find('tie[@type="stop"]') is not None or node.find('notations/tied[@type="stop"]') is not None:
                    matches = pending[onset, identity]
                    same_staff = [entry for entry in matches if entry[0] == staff]
                    candidates = same_staff or matches
                    if len(candidates) == 1:
                        match = candidates[0]
                        matches.remove(match)
                        inherited.add(match[1])
                if duration and (node.find('tie[@type="start"]') is not None
                                 or node.find('notations/tied[@type="start"]') is not None):
                    starts.append((onset + duration, identity))
            if len(inherited) > 1:
                raise ValueError('Single-staff layout cannot combine chord ties from different voices')
            lane = next(iter(inherited), (staff, voice))
            assigned[head] = lane
            for key in starts:
                pending[key].append((staff, lane))
    return assigned


def _merge_repeat_barlines(primary, secondary):
    for measure in secondary:
        for barline in measure.findall('barline'):
            marks = [child for child in barline if child.tag in ('ending', 'repeat')]
            if not marks:
                continue
            location = barline.get('location', 'right')
            matches = [node for node in primary.findall('barline')
                       if node.get('location', 'right') == location]
            if location == 'middle':
                raise ValueError('Single-staff layout cannot merge a mid-measure repeat from another part')
            target = matches[0] if matches else ET.Element('barline', location=location)
            for mark in marks:
                existing = target.find(mark.tag)
                keys = ('direction', 'times') if mark.tag == 'repeat' else ('type', 'number')
                if existing is not None:
                    if any(existing.get(key, '2') != mark.get(key, '2') if key == 'times'
                           else existing.get(key) != mark.get(key) for key in keys):
                        raise ValueError('Single-staff layout requires compatible repeats and endings')
                else:
                    repeat = target.find('repeat')
                    target.insert(list(target).index(repeat) if repeat is not None else len(target), mark)
            if not matches:
                if location == 'left':
                    index = next((i for i, node in enumerate(primary)
                                  if node.tag not in ('print', 'attributes')), len(primary))
                    primary.insert(index, target)
                else:
                    primary.append(target)


def _single_staff(root):
    parts = root.findall('part')
    if not parts:
        raise ValueError('MusicXML contains no score parts')
    measures = [part.findall('measure') for part in parts]
    numbering = [m.get('number') for m in measures[0]]
    if any([m.get('number') for m in sequence] != numbering for sequence in measures[1:]):
        raise ValueError('Single-staff layout requires matching measure numbers across parts')
    tied_voices = [_tied_voices(sequence) for sequence in measures]
    voices = {}
    shared_state = [{} for _ in parts]
    for group in zip(*measures):
        if len(parts) > 1:
            changes = [_shared_changes(measure, state) for measure, state in zip(group, shared_state)]
            if any(change != changes[0] for change in changes[1:]):
                raise ValueError('Single-staff layout requires matching divisions, key, meter and '
                                 'transposition changes at the same score positions')
        primary = group[0]
        _merge_repeat_barlines(primary, group[1:])
        closing = [node for node in primary.findall('barline') if node.get('location', 'right') == 'right']
        for node in closing:
            primary.remove(node)
        cursor = 0
        for part_index, measure in enumerate(group):
            if cursor:
                backup = ET.SubElement(primary, 'backup')
                ET.SubElement(backup, 'duration').text = str(cursor)
            cursor = 0
            chord_voice = None
            for node in list(measure):
                if node.tag == 'attributes':
                    if part_index == 0:
                        for child in list(node):
                            if child.tag in ('clef', 'staves', 'staff-details', 'part-symbol'):
                                node.remove(child)
                    continue
                if node.tag in ('backup', 'forward') or (
                        node.tag == 'note' and node.find('chord') is None):
                    cursor += int(node.findtext('duration', '0')) * (-1 if node.tag == 'backup' else 1)
                voice = node.find('voice')
                if voice is None and node.tag == 'note':
                    voice = ET.Element('voice')
                    voice.text = '1'
                    after = {'chord', 'grace', 'cue', 'pitch', 'unpitched', 'rest', 'duration',
                             'tie', 'instrument', 'footnote', 'level'}
                    index = next((i for i, child in enumerate(node) if child.tag not in after), len(node))
                    node.insert(index, voice)
                if voice is not None:
                    staff_number = node.findtext('staff', '1')
                    if node.tag == 'note' and node.find('chord') is not None and chord_voice is not None:
                        voice.text = chord_voice
                    else:
                        lane = tied_voices[part_index].get(node, (int(staff_number), voice.text))
                        key = part_index, lane
                        voice.text = voices.setdefault(key, str(len(voices) + 1))
                    if node.tag == 'note':
                        chord_voice = voice.text
                staff = node.find('staff')
                if staff is not None:
                    node.remove(staff)
                if part_index and node.tag not in ('print', 'barline'):
                    primary.append(node)
        primary.extend(closing)
    for part in parts[1:]:
        root.remove(part)
    part_list = root.find('part-list')
    if part_list is not None:
        primary_definition = part_list.find(f"score-part[@id='{parts[0].get('id')}']")
        metadata_order = ('score-instrument', 'player', 'midi-device', 'midi-instrument')
        for item in list(part_list):
            if item is primary_definition:
                continue
            if primary_definition is not None and item.tag == 'score-part':
                for child in item:
                    if child.tag not in metadata_order:
                        continue
                    if child.tag in ('score-instrument', 'player'):
                        later = metadata_order[metadata_order.index(child.tag) + 1:]
                        index = next((index for index, existing in enumerate(primary_definition)
                                      if existing.tag in later), len(primary_definition))
                        primary_definition.insert(index, child)
                    else:
                        primary_definition.append(child)
            part_list.remove(item)


def _shared_changes(measure, state):
    """Track effective changes before the secondary parts are flattened."""
    cursor = Fraction(0)
    divisions = int(state.get(('divisions', None), 1))
    changes = defaultdict(dict)
    for node in measure:
        if node.tag == 'attributes':
            for child in node:
                if child.tag not in ('divisions', 'key', 'time', 'transpose'):
                    continue
                key = child.tag, child.get('number')
                if child.tag == 'divisions':
                    value = int(child.text)
                    if value != divisions and cursor:
                        raise ValueError('Single-staff layout cannot merge mid-measure divisions changes')
                    divisions = value
                else:
                    value = ET.canonicalize(ET.tostring(child), strip_text=True)
                if state.get(key) != value:
                    changes[cursor][key] = state[key] = value
        if node.tag in ('backup', 'forward') or (
                node.tag == 'note' and node.find('chord') is None):
            duration = Fraction(int(node.findtext('duration', '0')), divisions)
            cursor += -duration if node.tag == 'backup' else duration
    return changes
