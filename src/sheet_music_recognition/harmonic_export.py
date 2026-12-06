# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
"""Reconstruct and emit source-backed harmonic notation for MusicXML."""

from collections import defaultdict
from itertools import accumulate
import math
import xml.etree.ElementTree as ET

from .musicxml_notation import DIVISIONS, element, ticks
from .typed_events import event_kind


def pitch_element(note, spelling):
    step, alter, octave = spelling
    pitch = element(note, 'pitch')
    element(pitch, 'step', step)
    if alter:
        element(pitch, 'alter', alter)
    element(pitch, 'octave', octave)


def harmonic_role(note, kind, role):
    notation = note.find('notations')
    if notation is None:
        notation = element(note, 'notations')
    technical = notation.find('technical')
    if technical is None:
        technical = element(notation, 'technical')
    harmonic = element(technical, 'harmonic', **{'print-object': 'no'})
    element(harmonic, kind)
    element(harmonic, role)
    return technical


def written_open_harmonics(page, measure_starts, continuations, bars):
    rows = page.get('printedOpenHarmonicChords', [])
    if not rows:
        return {}
    if not isinstance(rows, list) or len(rows) > 3:
        raise ValueError('Invalid printed open harmonic chords')
    score = page['score']
    regions, raw_notes = score['measures'], score['notes']
    events = page['events']
    width, height = page['width'], page['height']
    result = defaultdict(list)
    owners = set()
    for row in rows:
        index, offset, heads = (row.get(k) for k in ('measureIndex', 'quarterBeatOffset', 'heads'))
        if (type(index) is not int or not 0 <= index < len(bars)
                or index in continuations or index + 1 in continuations
                or type(offset) is not int or offset != len(result[index])
                or not isinstance(heads, list) or len(heads) != 2):
            raise ValueError('Invalid printed open harmonic chord position')
        region = regions[index]
        chord = []
        for head in heads:
            step, midi, x, y = (head.get(k) for k in ('staffStep', 'writtenMidi', 'x', 'y'))
            if (type(step) is not int or not 0 <= step <= 8 or type(midi) is not int
                    or not 0 <= midi <= 127
                    or type(x) not in (float, int) or type(y) not in (float, int)
                    or not region['left'] < x / width < region['right']
                    or not region['top'] < y / height < region['bottom']):
                raise ValueError('Invalid printed open harmonic head')
            octave, letter = divmod(30 + step, 7)
            natural = (octave + 1) * 12 + (0, 2, 4, 5, 7, 9, 11)[letter]
            alter = midi - natural
            key = bars[index]['key']
            key_order = (3, 0, 4, 1, 5, 2, 6) if key >= 0 else (6, 2, 5, 1, 4, 0, 3)
            if alter != ((1 if key > 0 else -1) if letter in key_order[:abs(key)] else 0):
                raise ValueError('Printed open harmonic head has inconsistent written spelling')
            sound, owner = head.get('soundingMidi'), head.get('sourceNoteIndex')
            if owner is not None:
                if (type(owner) is not int or not 0 <= owner < min(len(raw_notes), len(events))
                        or owner in owners or type(sound) is not int or not 0 <= sound <= 127):
                    raise ValueError('Invalid open harmonic sounding owner')
                event, native = events[owner], raw_notes[owner]
                expected = dict(measureIndex=index, staffIndex=0, staffCount=1)
                if (any(event.get(k) != v or native.get(k) != v for k, v in expected.items())
                        or native.get('clefBottomDiatonic') != 30 or native.get('staffStep') != step
                        or event.get('sourceNoteIndex') != owner or event.get('midi') != sound
                        or event.get('writtenMidi') != midi or event.get('harmonicTouchMidi') != midi
                        or (event.get('x'), event.get('y')) != (x, y)
                        or ticks(event['startBeat']) != ticks(measure_starts[index] + offset)
                        or ticks(event['durationBeats']) != DIVISIONS):
                    raise ValueError('Open harmonic sounding owner does not match the written head')
                owners.add(owner)
            elif sound is not None:
                raise ValueError('A neutral written harmonic cannot claim a sounding pitch')
            chord.append((('CDEFGAB'[letter], alter, octave), sound))
        if (heads[0]['x'] != heads[1]['x'] or heads[0]['y'] <= heads[1]['y']
                or heads[0]['staffStep'] >= heads[1]['staffStep']):
            raise ValueError('A printed open harmonic chord requires two ordered heads on one shaft')
        result[index].append(chord)
    for index, chords in result.items():
        if (bars[index]['length'] != len(chords) * DIVISIONS
                or any(row.get('measureIndex') == index for row in score.get('rests', ()))
                or any(event.get('measureIndex') == index and owner not in owners
                       for owner, event in enumerate(events))):
            raise ValueError('Written open harmonic chords must fill one unoccupied bar')
    if len(owners) not in (0, len(rows) * 2):
        raise ValueError('Mixed neutral and sounding harmonic owners')
    return result


def write_open_harmonics(measure, chords):
    original = measure.findall('note')
    sounding = chords[0][0][1] is not None
    if sounding:
        expected = [sound for chord in chords for _, sound in chord]
        pitches = {'C': 0, 'D': 2, 'E': 4, 'F': 5, 'G': 7, 'A': 9, 'B': 11}
        actual = [(int(n.findtext('pitch/octave')) + 1) * 12
                  + pitches[n.findtext('pitch/step')] + int(n.findtext('pitch/alter', '0'))
                  for n in original if n.find('pitch') is not None]
        if (len(original) != len(expected) or actual != expected
                or any(n.findtext('duration') != str(DIVISIONS) or n.findtext('voice') != '1'
                       or (n.find('chord') is not None) != bool(i % 2)
                       or n.find('tie') is not None or n.find('grace') is not None
                       for i, n in enumerate(original))):
            raise ValueError('Cannot identify the exact open harmonic playback carriers')
    elif (len(original) != 1 or original[0].find('rest') is None
          or original[0].findtext('duration') != str(DIVISIONS * len(chords))
          or original[0].find('notations') is not None):
        raise ValueError('Cannot replace a nonempty bar with neutral written harmonics')
    if measure.find('backup') is not None or measure.find('forward') is not None:
        raise ValueError('Open harmonic chords require an unambiguous bar clock')
    at = list(measure).index(original[0])
    for node in original:
        measure.remove(node)
    for i, chord in enumerate(chords):
        if sounding:
            for carrier in original[2*i:2*i+2]:
                carrier.set('print-object', 'no')
                harmonic_role(carrier, 'natural', 'sounding-pitch')
                measure.insert(at, carrier)
                at += 1
        for k, (spelling, _) in enumerate(chord):
            note = ET.Element('note')
            element(note, 'cue')
            if sounding or k:
                element(note, 'chord')
            pitch_element(note, spelling)
            element(note, 'duration', DIVISIONS)
            element(note, 'voice', 1)
            element(note, 'type', 'quarter', size='full')
            element(note, 'stem', 'up')
            element(note, 'notehead', 'diamond', filled='no')
            technical = harmonic_role(note, 'natural', 'touching-pitch')
            element(technical, 'fingering', '0', placement='above' if k else 'below')
            measure.insert(at, note)
            at += 1


def _harmonic_spelling(diatonic, midi):
    octave, letter = divmod(diatonic, 7)
    alter = midi - ((octave + 1) * 12 + (0, 2, 4, 5, 7, 9, 11)[letter])
    if not 0 <= octave <= 9 or not -2 <= alter <= 2:
        raise ValueError('Harmonic has invalid written spelling')
    return 'CDEFGAB'[letter], alter, octave


def closed_artificial_spelling(event, source, third):
    base, touch, sound = (event.get(k) for k in ('writtenMidi', 'harmonicTouchMidi', 'midi'))
    fifth = event.get('artificialHarmonicFifth') is True
    interval, steps, transposition, sounding_steps = (
        (7, 4, 19, 11) if fifth else (4, 2, 28, 16) if third else (5, 3, 24, 14))
    if (any(type(x) is not int or not 0 <= x <= 127 for x in (base, touch, sound))
            or touch - base != interval or sound - base != transposition
            or event_kind(event) != 'PITCHED' or event.get('octaveShift', 0)
            or event.get('clefInferred', False) or source is None
            or event_kind(source) != 'PITCHED' or source.get('harmonicSemitones') != transposition
            or any(event.get(k) != source.get(k) for k in ('measureIndex', 'staffIndex', 'staffCount'))):
        raise ValueError('Artificial harmonic requires one retained stopped head and matching pitches')
    diatonic = source['clefBottomDiatonic'] + source['staffStep']
    return (_harmonic_spelling(diatonic, base), _harmonic_spelling(diatonic + steps, touch),
            _harmonic_spelling(diatonic + sounding_steps, sound))


def beamed_fourth_triplet(event):
    return (event.get('durationBeats') == 1 / 3
            and event.get('tupletActualNotes') == 3 and event.get('tupletNormalNotes') == 2)


def dotted_beamed_fourth(event):
    return event.get('durationBeats') == .375 and event.get('tupletActualNotes', 1) == 1


def third_hook_fourth(event):
    return event.get('durationBeats') == .125 and event.get('tupletActualNotes', 1) == 1


def beamed_fourth_spelling(event, source, engraved):
    triplet = beamed_fourth_triplet(event)
    dotted = dotted_beamed_fourth(event)
    written_clock = (source.get('beamCount') == 1 and source.get('tupletDivisor', 1) == 3
                     and source.get('tupletNormalNotes', 1) == 2
                     and source.get('augmentationDots', 0) == 0) if triplet else (
                         (((dotted or event.get('durationBeats') == .25) and source.get('beamCount') == 2)
                          or (third_hook_fourth(event) and source.get('beamCount') == 3))
                         and source.get('augmentationDots', 0) == int(dotted)
                         and source.get('tupletDivisor', 1) == 1)
    if (event.get('artificialHarmonicFourth') is not True
            or event.get('artificialHarmonicThird') is True
            or not written_clock
            or event.get('durationFallback') or event.get('tiedFromPrevious')
            or source.get('staffIndex') != 0 or source.get('staffCount') != 1
            or source.get('clefBottomDiatonic') != 30
            or type(source.get('stemDirection')) is not int or source['stemDirection'] not in (-1, 1)
            or source.get('visualSize', 'FULL') != 'FULL'
            or source.get('articulations', 0) not in (0, 4, 8, 12)  # Retain staccato and tenuto on the stopped head.
            or any(source.get(k) for k in ('octaveShift', 'unbeamedDurationBeats',
                                          'leadingRestBeats', 'followingRestBeats', 'crossStaffBeam',
                                          'tiedFromPrevious', 'boundaryTies'))):
        raise ValueError('Beamed artificial fourth requires a complete written sixteenth or eighth triplet')
    if 'printedHarmonicTouchAccidental' not in event:
        return None
    mark = event['printedHarmonicTouchAccidental']
    if type(mark) is not int or mark not in (-1, 0, 1) or mark != engraved[1][1]:
        raise ValueError('Printed touching accidental disagrees with the written fourth')
    return {-1: 'flat', 0: 'natural', 1: 'sharp'}[mark]


def ordinary_compound_quarter(note, stem=1):
    return (event_kind(note) == 'PITCHED' and note.get('clefBottomDiatonic') == 30
            and note.get('visualSize', 'FULL') == 'FULL' and note.get('beamCount') == 0
            and note.get('unbeamedDurationBeats') == 1 and note.get('augmentationDots', 0) == 0
            and note.get('tupletDivisor', 1) == 1 and note.get('stemDirection') == stem
            and not any(note.get(k) for k in ('octaveShift', 'crossStaffBeam', 'articulations',
                                              'boundaryTies', 'tiedFromPrevious')))


def upstem_compound_harmonic_bars(page):
    events = page['events']
    flagged = defaultdict(list)
    for index, event in enumerate(events):
        if event.get('compoundUpstemHarmonicBar') is True:
            flagged[event['measureIndex']].append(index)
    accepted = set()
    spans = page['measureBeats']
    starts = list(accumulate(spans, initial=0))
    for bar, owners in flagged.items():
        if (type(bar) is not int or not 0 <= bar < len(spans) or spans[bar] != 2
                or bar in page.get('printedMeasureContinuations', ())
                or bar + 1 in page.get('printedMeasureContinuations', ())
                or len(owners) != 4
                or any(rest['measureIndex'] == bar for rest in page['score'].get('rests', ()))
                or any(e['measureIndex'] == bar and i not in owners for i, e in enumerate(events))):
            raise ValueError('Compound upstem harmonics require a complete two-quarter bar')
        for offset in (0, 1):
            chord = [events[i] for i in owners if events[i]['startBeat'] == starts[bar] + offset]
            natural = [e for e in chord if type(e.get('openStringMidi')) is int]
            artificial = [e for e in chord if _compound_upstem_interval(e, offset)]
            if len(chord) != 2 or len(natural) != 1 or len(artificial) != 1 or natural[0] is artificial[0]:
                raise ValueError('Compound upstem harmonics require two opposite open and stopped pairs')
        accepted.update(owners)
    return accepted


def _compound_upstem_interval(event, offset):
    if event.get('artificialHarmonicThird') is True:
        return False
    fifth = event.get('artificialHarmonicFifth') is True
    fourth = event.get('artificialHarmonicFourth') is True and event.get('compoundHarmonicFourth') is True
    return fifth and not fourth if offset == 0 else fourth and not fifth


def compound_harmonic_fingering(event, natural, placement):
    item = event.get('compoundHarmonicFingering')
    if not isinstance(item, dict):
        raise ValueError('Compound harmonic is missing its printed fingering')
    base, touch, side = (item.get(k) for k in ('base', 'touch', 'placement'))
    if (side != placement or type(base) is not int or type(touch) is not int
            or (base != 0 if natural else base < 1) or not base < touch <= 4):
        raise ValueError('Compound harmonic has an invalid printed fingering')
    return base, touch, side


def compound_open_harmonics(page, source_notes, shared_terminal=(), upstem_bars=(), opening_fingers=None):
    """Bind the recovered open-string attack to the printed shared shaft."""
    events = page['events']
    result = {}
    fourth_partners = {}
    fourth_touches = {}
    for i, base in enumerate(events):
        if i in shared_terminal:
            continue
        third = base.get('artificialHarmonicThird') is True
        fourth = base.get('compoundHarmonicFourth') is True
        mixed = base.get('mixedHarmonicQuarter') is True
        fifth = base.get('artificialHarmonicFifth') is True
        if not (third or fourth or fifth):
            continue
        upstem = i in upstem_bars
        if (i >= len(source_notes) or base.get('sourceNoteIndex') != i
                or sum((third, fourth, fifth)) != 1 or fifth and not upstem
                or (base.get('artificialHarmonicFourth') is True) != fourth
                or fifth and mixed):
            raise ValueError('Invalid stopped compound harmonic owner')
        stopped = source_notes[i]
        touch = stopped.get('openStringTouch')
        stem = stopped.get('stemDirection') if fourth or fifth else -1 if mixed else 1
        if stem not in (-1, 1):
            raise ValueError('Compound harmonic has no printed shaft direction')
        matches = [
            (j, event) for j, event in enumerate(events)
            if j != i and type(event.get('openStringMidi')) is int
            and type(event.get('x')) in (int, float) and type(base.get('x')) in (int, float)
            and abs(event['x'] - base['x']) <= page['width'] * .002
            and all(event.get(k) == base.get(k) for k in
                    ('measureIndex', 'staffIndex', 'staffCount', 'startBeat', 'durationBeats'))
        ]
        if (not isinstance(touch, dict) or not ordinary_compound_quarter(stopped, stem)
                or len(matches) != 1 or base.get('durationBeats') != 1 or base.get('tiedFromPrevious')
                or base.get('durationFallback')):
            raise ValueError('Compound harmonic requires one retained open-string quarter')
        j, event = matches[0]
        if (j >= len(source_notes) or event.get('sourceNoteIndex') != j
                or event.get('tiedFromPrevious') or event.get('durationFallback')
                or event.get('clefInferred') or event_kind(event) != 'PITCHED' or j in result
                or event.get('octaveShift', 0) or event.get('boundaryTies', 0)
                or (base.get('mixedHarmonicQuarter') is True) != (event.get('mixedHarmonicQuarter') is True)):
            raise ValueError('Invalid compound open-string harmonic owner')
        note = source_notes[j]
        steps = note.get('staffStep')
        written, sound, open_string = (event.get(k) for k in ('writtenMidi', 'midi', 'openStringMidi'))
        if (not ordinary_compound_quarter(note, stem) or type(steps) is not int
                or steps != touch.get('staffStep') or note.get('pageY') != touch.get('pageY')
                or note.get('positionInMeasure') != stopped.get('positionInMeasure')
                or type(event.get('y')) not in (int, float) or type(note.get('pageY')) not in (int, float)
                or not abs(event['y'] - note['pageY'] * page['height']) <= .01
                or note.get('writtenAccidental') != touch.get('writtenAccidental')
                or note.get('clefBottomDiatonic') != stopped.get('clefBottomDiatonic')
                or any(event.get(k) != note.get(k) for k in ('measureIndex', 'staffIndex', 'staffCount'))
                or any(type(n) is not int or not 0 <= n <= 127 for n in (written, sound))
                or written != event.get('harmonicTouchMidi')
                or open_string not in (55, 62, 69, 76)
                or sound - open_string != {4: 28, 5: 24, 7: 19, 9: 28}.get(written - open_string)):
            raise ValueError('Compound open string has invalid printed or sounding pitch')
        diatonic = note['clefBottomDiatonic'] + steps
        sound_step = diatonic + {4: 14, 5: 11, 7: 7, 9: 11}[written - open_string]
        if fourth or fifth:
            separation = steps - stopped['staffStep']
            opening_lower = base.get('openingLowerOpenFourth') is True
            if opening_lower and (stem != 1 or separation != -2 or written - open_string != 4
                    or not _accepted_lower_opening_fourth(page, i, j, shared_terminal)):
                raise ValueError('Opening lower natural harmonic requires two complete upstem quarters')
            lower = (fifth if upstem
                     else (opening_lower or _terminal_lower_open_fourth(page, base, stopped, written, separation, stem)
                           or _closed_lower_open_fourth(page, base, stopped, written, separation, stem)))
            if ((upstem and (stem != 1 or j not in upstem_bars
                            or (lower and (separation != -2 or written >= base['writtenMidi']))
                            or (not lower and separation != 5)))
                    or (not lower and (separation not in (5, 6) or written <= base['harmonicTouchMidi']))
                    or mixed and (stem != -1 or separation != 6)
                    or sound == base['midi']):
                raise ValueError('Stopped harmonic does not share its printed shaft with the open string')
            stem_name = 'up' if stem > 0 else 'down'
            fourth_partners[i] = stem_name
            fourth_touches[j] = stem_name, lower
            if opening_lower and opening_fingers is not None:
                # The source lower touching head has no printed open-string zero.
                opening_fingers[j] = None
                if 'compoundHarmonicFingering' in base:
                    opening_fingers[i] = compound_harmonic_fingering(base, False, 'above')
        result[j] = _harmonic_spelling(diatonic, written), _harmonic_spelling(sound_step, sound)
    return result, fourth_partners, fourth_touches


def _accepted_lower_opening_fourth(page, stopped, natural, shared_quarters):
    events = page['events']
    onset = events[stopped]['startBeat']
    bar = events[stopped]['measureIndex']
    spans = page['measureBeats']
    regions = page['score'].get('measures', ())
    if (type(bar) is not int or not 0 < bar < len(spans) - 1 or len(regions) != len(spans)
            or spans[bar] != 2 or regions[bar].get('cadenceQuarterBeats', 0)
            or onset != sum(spans[:bar])
            or bar in page.get('printedMeasureContinuations', ())
            or bar + 1 in page.get('printedMeasureContinuations', ())
            or any(rest['measureIndex'] == bar for rest in page['score'].get('rests', ()))):
        return False
    others = [i for i, event in enumerate(events) if event['measureIndex'] == bar and i not in (stopped, natural)]
    return (len(others) == 2 and all(i in shared_quarters and events[i].get('sharedUpstemHarmonicQuarter') is True
            and events[i]['startBeat'] == onset + 1 and events[i]['durationBeats'] == 1 for i in others)
            and sum(events[i].get('artificialHarmonicThird') is True for i in others) == 1
            and sum(events[i].get('artificialHarmonicFourth') is True for i in others) == 1)


def _closed_lower_open_fourth(page, event, stopped, written, separation, stem):
    """The two downstem quarters each have an independently retained lower open touch."""
    bar = stopped.get('measureIndex')
    spans = page['measureBeats']
    regions = page['score'].get('measures', ())
    if (event.get('closedDownstemCompoundBar') is not True or stem != -1 or separation != -2
            or type(event.get('writtenMidi')) is not int or written >= event['writtenMidi']
            or type(bar) is not int or not 0 < bar < len(spans) - 1 or len(regions) != len(spans)
            or spans[bar] != 2 or regions[bar].get('cadenceQuarterBeats', 0)
            or bar in page.get('printedMeasureContinuations', ())
            or bar + 1 in page.get('printedMeasureContinuations', ())
            or any(rest['measureIndex'] == bar for rest in page['score'].get('rests', ()))):
        return False
    attack = sum(spans[:bar])
    owners = [member for member in page['events'] if member.get('measureIndex') == bar]
    bases = [member for member in owners if member.get('closedDownstemCompoundBar') is True]
    opens = [member for member in owners if type(member.get('openStringMidi')) is int]
    if len(owners) == 4 and len(bases) == len(opens) == 1:
        opening = [member for member in owners if member['startBeat'] == attack]
        return (bar == len(spans) - 2 and spans[-1] == 1 and regions[-1].get('cadenceQuarterBeats') == 1
                and bases == [event] and event['startBeat'] == opens[0]['startBeat'] == attack + 1
                and len(opening) == 2 and all(member.get('sharedDownstemHarmonicQuarter') is True
                    and member.get('openStringMidi') is None and member.get('durationBeats') == 1
                    and member.get('staffIndex') == 0 and member.get('staffCount') == 1
                    for member in opening)
                and sum(member.get('artificialHarmonicThird') is True
                        and member.get('artificialHarmonicFourth') is not True for member in opening) == 1
                and sum(member.get('artificialHarmonicFourth') is True
                        and member.get('artificialHarmonicThird') is not True for member in opening) == 1)
    if len(owners) != 4 or len(bases) != 2 or len(opens) != 2:
        return False
    clocks = {attack, attack + 1}
    return (all(member.get('staffIndex') == 0 and member.get('staffCount') == 1
                and member.get('durationBeats') == 1 for member in owners)
            and {member.get('startBeat') for member in bases} == clocks
            and {member.get('startBeat') for member in opens} == clocks
            and all(member.get('compoundHarmonicFourth') is True
                    and member.get('artificialHarmonicFourth') is True
                    and member.get('openStringMidi') is None for member in bases))


def _terminal_lower_open_fourth(page, event, stopped, written, separation, stem):
    """The lower touch of a closed final quarter carries its open fingering below."""
    spans = page['measureBeats']
    regions = page['score'].get('measures', ())
    bar = stopped.get('measureIndex')
    return (stem == -1 and separation == -2 and type(event.get('writtenMidi')) is int
            and written < event['writtenMidi']
            and type(bar) is int and bar >= 1 and bar + 1 == len(spans) == len(regions)
            and spans[bar] == 1 and regions[bar].get('cadenceQuarterBeats') == 1
            and event['startBeat'] == sum(spans[:bar])
            and bar not in page.get('printedMeasureContinuations', ()))


def terminal_shared_artificial_harmonics(page, source_notes):
    """Two stopped harmonic attacks can share the closed final quarter's upstem."""
    spans = page['measureBeats']
    regions = page['score'].get('measures', ())
    bar = len(spans) - 1
    if (bar < 1 or spans[bar] != 1 or len(regions) != len(spans)
            or regions[bar].get('cadenceQuarterBeats') != 1
            or bar in page.get('printedMeasureContinuations', ())
            or any(rest['measureIndex'] == bar for rest in page['score'].get('rests', ()))):
        return {}
    events = [(i, event) for i, event in enumerate(page['events']) if event.get('measureIndex') == bar]
    if len(events) != 2 or not any(event.get('artificialHarmonicThird') is True for _, event in events):
        return {}
    onset = sum(spans[:bar])
    width, height = page['width'], page['height']
    members = []
    for i, event in events:
        third = event.get('artificialHarmonicThird') is True
        if (event.get('sourceNoteIndex') != i or i >= len(source_notes)
                or (event.get('artificialHarmonicFourth') is True) == third
                or event.get('compoundHarmonicFourth') or event.get('mixedHarmonicQuarter')
                or event.get('openStringMidi') is not None or event.get('staffIndex') != 0
                or event.get('staffCount') != 1 or event.get('startBeat') != onset
                or event.get('durationBeats') != 1 or event.get('durationFallback')
                or event.get('tiedFromPrevious') or event.get('boundaryTies')
                or not all(type(event.get(k)) in (int, float) and math.isfinite(event[k])
                           for k in ('x', 'y'))):
            return {}
        note = source_notes[i]
        if (not ordinary_compound_quarter(note, 1) or note.get('openStringTouch') is not None
                or type(note.get('staffStep')) is not int
                or type(note.get('pageY')) not in (int, float)
                or not abs(event['y'] - note['pageY'] * height) <= .01):
            return {}
        closed_artificial_spelling(event, note, third)
        members.append((event, note, third))
    (upper, hi, hi_third), (lower, lo, lo_third) = sorted(members, key=lambda row: row[0]['y'])
    if (hi_third or not lo_third or hi['staffStep'] - lo['staffStep'] != 4
            or hi.get('writtenAccidental', 2) != 2 or lo.get('writtenAccidental') != -1
            or abs(upper['x'] - lower['x']) > width * .00065):
        return {}
    return {i: 'up' for i, _ in events}


def shared_artificial_fourths(page, source_notes, opposed_offsets=None):
    """The stopped members share a proved written quarter shaft."""
    events = page['events']
    upstems = {i for i, event in enumerate(events) if event.get('sharedUpstemHarmonicQuarter') is True}
    downstems = {i for i, event in enumerate(events) if event.get('sharedDownstemHarmonicQuarter') is True}
    opposed = {i for i, event in enumerate(events) if event.get('oppositeShaftHarmonicQuarter') is True}
    if not opposed <= upstems:
        raise ValueError('Opposite harmonic heads require a proved upstem')
    if upstems & downstems:
        raise ValueError('Conflicting shared harmonic shaft directions')
    if not upstems and not downstems and not any(event.get('artificialHarmonicFourth') is True for event in events):
        return {}, {}
    spans = page['measureBeats']
    starts = list(accumulate(spans, initial=0))
    attacks = defaultdict(list)
    source_bars = page.get('score', {}).get('measures', ())
    terminal_quarter = (len(source_bars) == len(spans) and bool(spans) and spans[-1] == 1
                        and source_bars[-1].get('cadenceQuarterBeats') == 1)
    for i, event in enumerate(events):
        bar, staff, onset = (event.get(k) for k in ('measureIndex', 'staffIndex', 'startBeat'))
        if (type(bar) is int and 0 <= bar < len(spans)
                and (spans[bar] == 2 or (terminal_quarter and bar == len(spans) - 1))
                and type(staff) is int and staff == 0
                and type(onset) in (int, float) and math.isfinite(onset)):
            attacks[bar, onset].append((i, event))
    width, height = page.get('width'), page.get('height')
    if (type(width) not in (int, float) or not math.isfinite(width) or width <= 0
            or type(height) not in (int, float) or not math.isfinite(height) or height <= 0):
        return {}, {}
    stems = {}
    fingers = {}
    head_offsets = {}
    for (bar, onset), owners in attacks.items():
        if (len(owners) != 2 or onset not in (starts[bar], starts[bar] + 1)
                or onset + 1 > starts[bar + 1]
                or bar in page.get('printedMeasureContinuations', ())
                or bar + 1 in page.get('printedMeasureContinuations', ())):
            continue
        members = []
        stem = 1 if all(i in upstems for i, _ in owners) else -1
        owned_downstem = all(i in downstems for i, _ in owners)
        for i, event in owners:
            third = event.get('artificialHarmonicThird') is True
            if (i >= len(source_notes) or event.get('sourceNoteIndex') != i
                    or (event.get('artificialHarmonicFourth') is True) == third
                    or (third and stem == -1 and not owned_downstem) or event.get('compoundHarmonicFourth')
                    or event.get('mixedHarmonicQuarter') or event.get('openStringMidi') is not None
                    or event.get('staffCount') != 1 or event.get('durationBeats') != 1
                    or event.get('durationFallback') or event.get('tiedFromPrevious')
                    or not all(type(event.get(k)) in (int, float) and math.isfinite(event[k])
                               for k in ('x', 'y'))):
                break
            note = source_notes[i]
            if (not ordinary_compound_quarter(note, stem)
                    or note.get('harmonicSemitones') != (28 if third else 24)
                    or note.get('openStringTouch') is not None
                    or any(event.get(k) != note.get(k) for k in ('measureIndex', 'staffIndex', 'staffCount'))
                    or type(note.get('staffStep')) is not int
                    or type(note.get('pageY')) not in (int, float)
                    or not abs(event['y'] - note['pageY'] * height) <= .01
                    or type(event.get('writtenMidi')) is not int):
                break
            members.append((i, event, note))
        if len(members) != 2:
            continue
        (upper_index, upper, hi), (lower_index, lower, lo) = sorted(members, key=lambda x: x[1]['y'])
        shifted = upper_index in opposed and lower_index in opposed
        if (upper_index in opposed) != (lower_index in opposed):
            continue
        if shifted:
            if (bar >= len(source_bars) or onset != starts[bar] or hi['staffStep'] - lo['staffStep'] != 4
                    or lower.get('artificialHarmonicThird') is True):
                continue
            region = source_bars[bar]
            gap = (region['bottom'] - region['top']) * height / 8.2
            dx = upper['x'] - lower['x']
            if not (10 <= gap <= 25 and 1.06 * gap <= dx <= 1.52 * gap):
                continue
        else:
            tolerance = width * .00065
            if owned_downstem and bar < len(source_bars):
                region = source_bars[bar]
                gap = (region['bottom'] - region['top']) * height / 8.2
                if 10 <= gap <= 25:
                    # A proved shared downstem can retain the upper head's ledger-biased anchor.
                    tolerance = max(tolerance, .28 * gap)
            if abs(upper['x'] - lower['x']) > tolerance:
                continue
        if (hi['staffStep'] - lo['staffStep'] not in (4, 5)
                or upper['writtenMidi'] - lower['writtenMidi'] not in (7, 8, 9)
                or upper.get('artificialHarmonicThird') is True):
            continue
        stems.update((i, 'up' if stem == 1 else 'down') for i, _, _ in members)
        if shifted:
            head_offsets[lower_index] = 0
            head_offsets[upper_index] = round(10 * dx / gap, 5)
        if stem == 1 or owned_downstem:
            for index, event, placement in ((upper_index, upper, 'above'), (lower_index, lower, 'below')):
                if 'compoundHarmonicFingering' in event:
                    fingers[index] = compound_harmonic_fingering(event, False, placement)
    if any(stems.get(i) != 'up' for i in upstems) or any(stems.get(i) != 'down' for i in downstems):
        raise ValueError('Shared harmonics require both owners of the same complete quarter')
    if opposed != head_offsets.keys():
        raise ValueError('Opposite harmonic heads require both members of the written chord')
    if opposed_offsets is not None:
        opposed_offsets.update(head_offsets)
    return stems, fingers


def _mixed_stopped_pair(page, notes, events, first, second, reversed_order=False):
    if any(i >= len(notes) or events[i].get('sourceNoteIndex') != i
           or any(type(events[i].get(k)) not in (int, float) or not math.isfinite(events[i][k])
                  for k in ('x', 'y')) for i in first + second):
        raise ValueError('Mixed harmonics require complete retained note owners')
    first = sorted(first, key=lambda i: events[i]['y'], reverse=True)
    second = sorted(second, key=lambda i: events[i]['y'], reverse=True)
    lower, upper = (events[i] for i in second)
    if (lower.get('artificialHarmonicThird') is not True
            or upper.get('artificialHarmonicFourth') is not True
            or any(e.get('compoundHarmonicFourth') or e.get('openStringMidi') is not None
                   for e in (lower, upper))
            or abs(lower['x'] - upper['x']) > page['width'] * .00065):
        raise ValueError('Mixed harmonics require one stopped third and one stopped fourth on the same stem')
    lo, hi = (notes[i] for i in second)
    if hi['staffStep'] - lo['staffStep'] != 4:
        raise ValueError('Invalid written interval for the stopped harmonic pair')
    open_lo, open_hi = (notes[i] for i in first)
    lower_matches = (events[first[0]].get('harmonicTouchMidi') == lower.get('harmonicTouchMidi')
                     and open_lo['staffStep'] == lo['staffStep'] + 2)
    repeated_touches = (lower_matches and lo.get('writtenAccidental') == 0
                        and hi.get('writtenAccidental', 2) == 2
                        and events[first[1]].get('harmonicTouchMidi') == upper.get('harmonicTouchMidi')
                        and open_hi['staffStep'] == hi['staffStep'] + 3)
    open_fourth = (lower_matches
                   and all(n.get('writtenAccidental', 2) == 2 for n in (open_lo, open_hi, lo, hi))
                   and open_hi['staffStep'] == hi['staffStep'] + 1
                   and open_hi['staffStep'] - open_lo['staffStep'] == 3
                   and type(lower.get('harmonicTouchMidi')) is int
                   and events[first[1]].get('harmonicTouchMidi') == events[first[0]].get('harmonicTouchMidi') + 5)
    independent_second = (reversed_order and all(n.get('writtenAccidental', 2) == 2
                          for n in (open_lo, open_hi, lo, hi))
                          and events[first[0]]['x'] > max(lower['x'], upper['x']))
    if not (repeated_touches or open_fourth or independent_second):
        raise ValueError('Incompatible open and stopped harmonic pitches')
    for i in second:
        event, note = events[i], notes[i]
        if (not ordinary_compound_quarter(note, -1) or note.get('openStringTouch') is not None
                or event.get('durationBeats') != 1 or event.get('durationFallback')
                or event.get('tiedFromPrevious') or event.get('boundaryTies')
                or not abs(event['y'] - note['pageY'] * page['height']) <= .01):
            raise ValueError('The stopped harmonic pair requires complete downstem quarters')
        base, touch, _ = closed_artificial_spelling(event, note, i == second[0])
        if repeated_touches and (base[1] if i == second[0] else touch[1] - 1) != 0:
            raise ValueError('Mixed harmonics disagree with the printed natural and sharp')
    hands = {}
    for indices, natural in ((first, True), (second, False)):
        for i, expected in zip(indices, ('below', 'above'), strict=True):
            item = events[i].get('mixedHarmonicFingering')
            if not isinstance(item, dict):
                raise ValueError('Missing printed harmonic fingering')
            base, touch, side = (item.get(k) for k in ('base', 'touch', 'placement'))
            if (side != expected or type(base) is not int or type(touch) is not int
                    or (base != 0 if natural else base < 1) or not base < touch <= 4):
                raise ValueError('Invalid printed harmonic fingering')
            hands[i] = base, touch, side
    return hands


def opening_open_harmonics(page, notes, compound, fourth_partners):
    events = page['events']
    groups = defaultdict(list)
    for i, event in enumerate(events):
        if event.get('openingOpenHarmonicPair') is True:
            groups[event['measureIndex']].append(i)
    accepted, fingers, stops = {}, {}, {}
    starts = list(accumulate(page['measureBeats'], initial=0))
    meter_changes = {(row['measureIndex'], row['numerator'], row['denominator'])
                     for row in page['score'].get('meterChanges', ())}
    for bar, owners in groups.items():
        if (type(bar) is not int or not 0 <= bar < len(starts) - 1
                or (bar, 2, 4) not in meter_changes or starts[bar + 1] - starts[bar] != 2
                or bar in page.get('printedMeasureContinuations', ())
                or bar + 1 in page.get('printedMeasureContinuations', ())
                or any(rest['measureIndex'] == bar for rest in page['score'].get('rests', ()))):
            raise ValueError('Opening harmonics require a literal closed 2/4 bar')
        local = [i for i, row in enumerate(events) if row.get('measureIndex') == bar]
        closing = sorted(set(local) - set(owners))
        if len(owners) != 2 or len(local) != 4 or len(closing) != 2:
            raise ValueError('Opening harmonics require two complete quarter-note attacks')
        partners = [i for i in closing if i in compound]
        carriers = [i for i in closing if fourth_partners.get(i) == 'up'
                    and events[i].get('compoundHarmonicFourth') is True]
        if (len(partners) != 1 or len(carriers) != 1 or set(partners) | set(carriers) != set(closing)
                or any(events[i].get('startBeat') != starts[bar] + 1 for i in closing)):
            raise ValueError('Opening harmonics require a stopped and open pair on the second beat')
        if any(i >= len(notes) or events[i].get('sourceNoteIndex') != i
                or type(events[i].get('y')) not in (int, float) for i in owners):
            raise ValueError('Opening harmonics require retained pitch owners')
        lower, upper = sorted(owners, key=lambda i: events[i]['y'], reverse=True)
        if (events[lower].get('x') != events[upper].get('x')
                or events[lower].get('openStringMidi') == events[upper].get('openStringMidi')
                or notes[upper]['staffStep'] != notes[partners[0]]['staffStep']
                or events[upper].get('midi') != events[partners[0]].get('midi')
                or events[lower].get('writtenMidi') != events[carriers[0]].get('harmonicTouchMidi')):
            raise ValueError('Opening touch heads do not agree with their printed partners')
        for i, placement in zip((lower, upper), ('below', 'above'), strict=True):
            event, note = events[i], notes[i]
            written, string, sound = (event.get(k) for k in ('writtenMidi', 'openStringMidi', 'midi'))
            if (not ordinary_compound_quarter(note, 1)
                    or event.get('startBeat') != starts[bar] or event.get('durationBeats') != 1
                    or event.get('staffIndex') != 0 or event.get('staffCount') != 1
                    or any(event.get(k) for k in ('clefInferred', 'tiedFromPrevious', 'durationFallback', 'octaveShift'))
                    or type(written) is not int or string not in (55, 62, 69, 76)
                    or event.get('harmonicTouchMidi') != written
                    or sound != string + {4: 28, 5: 24, 7: 19, 9: 28}.get(written - string, -128)):
                raise ValueError('Invalid opening harmonic quarter')
            diatonic = note['clefBottomDiatonic'] + note['staffStep']
            sound_step = diatonic + {4: 14, 5: 11, 7: 7, 9: 11}[written - string]
            accepted[i] = _harmonic_spelling(diatonic, written), _harmonic_spelling(sound_step, sound)
            if 'openingPairFingering' in event:
                fingers[i] = compound_harmonic_fingering(
                    dict(compoundHarmonicFingering=event['openingPairFingering']), True, placement)
        stop = carriers[0]
        stops[stop] = compound_harmonic_fingering(
            dict(compoundHarmonicFingering=events[stop].get('openingHarmonicStoppedFingering')), False, 'below')
    return accepted, fingers, stops


def independent_open_harmonic_quarters(page, notes, compound):
    """Validate both complete attacks of a closed mixed harmonic bar before engraving either."""
    events = page['events']
    groups = defaultdict(list)
    for index, event in enumerate(events):
        if event.get('mixedHarmonicQuarter') is True:
            groups[event['measureIndex']].append(index)
    result = {}
    below = set()
    stopped = {i for i, event in enumerate(events) if event.get('sharedStoppedHarmonicPair') is True}
    validated = set()
    reversed_stopped = set()
    hands = {}
    for bar, owners in groups.items():
        spans = page['measureBeats']
        if (type(bar) is not int or not 0 <= bar < len(spans) or spans[bar] != 2
                or bar in page.get('printedMeasureContinuations', ())
                or bar + 1 in page.get('printedMeasureContinuations', ())
                or len(owners) != 4
                or any(rest['measureIndex'] == bar for rest in page['score'].get('rests', ()))
                or any(event['measureIndex'] == bar and index not in owners
                       for index, event in enumerate(events))):
            raise ValueError('Mixed harmonics require a complete closed two-quarter bar')
        onset = ticks(sum(spans[:bar]))
        first = [i for i in owners if ticks(events[i]['startBeat']) == onset]
        second = [i for i in owners if ticks(events[i]['startBeat']) == onset + DIVISIONS]
        if len(first) != 2 or len(second) != 2:
            raise ValueError('Mixed harmonics require two proved attacks on consecutive quarter beats')
        reversed_order = set(first) <= stopped
        if reversed_order:
            first, second = second, first
        if any(i in compound or events[i].get('artificialHarmonicThird') is True for i in first):
            raise ValueError('A pair of open-string owners is required')
        if any(i in stopped for i in owners):
            if not set(second) <= stopped or any(i in stopped for i in first):
                raise ValueError('A stopped harmonic pair requires two complete owners')
            hands.update(_mixed_stopped_pair(page, notes, events, first, second, reversed_order))
            validated.update(second)
            if reversed_order:
                reversed_stopped.update(second)
        elif (sum(events[i].get('artificialHarmonicThird') is True
                  or events[i].get('compoundHarmonicFourth') is True for i in second) != 1
              or sum(i in compound for i in second) != 1):
            raise ValueError('Mixed harmonics require a stopped and open quarter at the second onset')
        if (events[first[0]].get('openStringMidi') == events[first[1]].get('openStringMidi')
                or events[first[0]].get('x') != events[first[1]].get('x')
                or {events[i]['staffIndex'] for i in owners} != {0}
                or {events[i]['staffCount'] for i in owners} != {1}):
            raise ValueError('Mixed harmonic attacks require separate strings on a single staff')
        below.add(max(first, key=lambda i: events[i]['y']))
        for i in first:
            if i >= len(notes):
                raise ValueError('Open harmonic has no written source')
            event, note = events[i], notes[i]
            written, sounding, string = (event.get(k) for k in ('writtenMidi', 'midi', 'openStringMidi'))
            if (not ordinary_compound_quarter(note, 1 if reversed_order else -1) or event.get('sourceNoteIndex') != i
                    or any(event.get(k) != note.get(k) for k in ('measureIndex', 'staffIndex', 'staffCount'))
                    or event.get('clefInferred') or event.get('durationFallback') or event.get('tiedFromPrevious')
                    or event.get('boundaryTies', 0) or event.get('octaveShift', 0)
                    or event.get('durationBeats') != 1
                    or any(type(midi) is not int or not 0 <= midi <= 127 for midi in (written, sounding))
                    or written != event.get('harmonicTouchMidi') or string not in (55, 62, 69, 76)
                    or sounding - string != {4: 28, 5: 24, 7: 19, 9: 28}.get(written - string)):
                raise ValueError('Invalid independent written open-string quarter')
            diatonic = note['clefBottomDiatonic'] + note['staffStep']
            sound_step = diatonic + {4: 14, 5: 11, 7: 7, 9: 11}[written - string]
            result[i] = _harmonic_spelling(diatonic, written), _harmonic_spelling(sound_step, sounding)
    if validated != stopped:
        raise ValueError('Stopped harmonics outside a closed mixed bar')
    return result, below, hands, reversed_stopped


def beamed_open_string_spelling(event, owner, source, key):
    written, sounding, string = (event.get(k) for k in ('writtenMidi', 'midi', 'openStringMidi'))
    placement = event.get('writtenPlacement') or {}
    duration = event.get('durationBeats')
    beam_depth = {.25: 2, .5: 1}.get(duration)
    if (source is None or event.get('sourceNoteIndex') != owner
            or type(written) is not int or type(sounding) is not int or type(string) is not int
            or written != event.get('harmonicTouchMidi') or string not in (55, 62, 69, 76)
            or source.get('clefBottomDiatonic') != 30 or type(source.get('staffStep')) is not int
            or any(source.get(k) != event.get(k) for k in ('measureIndex', 'staffIndex', 'staffCount'))
            or source.get('staffIndex') != 0 or source.get('staffCount') != 1
            or source.get('stemDirection') not in (-1, 1) or beam_depth is None
            or source.get('beamCount') != beam_depth
            or source.get('unbeamedDurationBeats') != 0 or source.get('augmentationDots') != 0
            or source.get('tupletDivisor') != 1 or source.get('writtenAccidental') != 2
            or source.get('octaveShift', 0) or source.get('harmonicSemitones', 0)
            or source.get('openStringTouch') is not None or source.get('crossStaffBeam')
            or source.get('tiedFromPrevious') or source.get('boundaryTies', 0)
            or event.get('tiedFromPrevious') or event.get('durationFallback')
            or event.get('tupletActualNotes') or event.get('octaveShift', 0)
            or placement.get('durationBeats') != duration
            or placement.get('principalIndex') != -1 or type(key) is not int or not -7 <= key <= 7):
        raise ValueError('Short open-string harmonic requires an owned printed beam')
    interval = written - string
    if sounding - string != {4: 28, 5: 24, 7: 19, 9: 28}.get(interval):
        raise ValueError('Open-string harmonic tuning disagrees with the touching pitch')
    step = source['clefBottomDiatonic'] + source['staffStep']
    letter, alteration, octave = _harmonic_spelling(step, written)
    accidental = 1 if key > 0 and letter in 'FCGDAEB'[:key] else (
        -1 if key < 0 and letter in 'BEADGCF'[:-key] else 0)
    if alteration != accidental:
        raise ValueError('Open-string harmonic touch disagrees with its written key')
    sound_step = step + {4: 14, 5: 11, 7: 7, 9: 11}[interval]
    return (letter, alteration, octave), _harmonic_spelling(sound_step, sounding)
