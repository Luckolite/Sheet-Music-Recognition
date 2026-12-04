# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
import tempfile
import unittest
from pathlib import Path
import xml.etree.ElementTree as ET
from sheet_music_recognition.musicxml import write_musicxml, DIVISIONS


def note(pitch, start, duration, staff=0, tied=False):
    return dict(midi=pitch, startBeat=start, durationBeats=duration, staffIndex=staff, tiedFromPrevious=tied)


class MusicXmlTests(unittest.TestCase):
    def export(self, events, beats=(4, 4), *, pair=None, **score):
        doc = dict(inputName='A & B <score>', pages=[dict(events=events, measureBeats=beats, score=score)])
        if pair is not None:
            doc['pages'][0]['printedGrandStaff'] = pair
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder)/'score.musicxml'
            write_musicxml(doc, path)
            return ET.parse(path).getroot()

    def test_chords_overlap_and_silence_preserve_the_clock(self):
        root = self.export([note(60,0,2), note(64,0,2), note(67,1,1)])
        bar = root.find('part/measure')
        self.assertEqual(1, len(bar.findall('note/chord')))
        self.assertEqual(str(4*DIVISIONS), bar.findtext('backup/duration'))
        self.assertEqual({'1','2'}, {n.findtext('voice') for n in bar.findall('note')})
        self.assertEqual('A & B <score>', root.findtext('work/work-title'))
        cursor = 0
        for n in bar:
            if n.tag == 'backup': cursor -= int(n.findtext('duration'))
            if n.tag == 'note' and n.find('chord') is None: cursor += int(n.findtext('duration'))
        self.assertEqual(4*DIVISIONS,cursor)

    def test_cross_bar_sustain_is_split_and_tied(self):
        root = self.export([note(60,3,2)])
        self.assertEqual(['start','stop'], [n.attrib['type'] for n in root.findall('.//tie')])
        self.assertEqual(['start','stop'], [n.attrib['type'] for n in root.findall('.//tied')])

    def test_explicit_tie_and_distinct_staff_parts(self):
        root = self.export([note(60,0,1),note(60,1,1,tied=True),note(43,0,4,staff=1)])
        self.assertEqual(2,len(root.findall('part')))
        self.assertEqual('F',root.findall('part')[1].findtext('measure/attributes/clef/sign'))
        self.assertEqual(2,len(root.findall('.//tie')))

    def test_printed_grand_staff_shares_part_but_preserves_each_staff_clock(self):
        events = [dict(note(60,0,4), staffCount=2), dict(note(48,0,2,staff=1), staffCount=2),
                  dict(note(43,2,2,staff=1), staffCount=2)]
        notes = [dict(staffCount=2, staffIndex=n['staffIndex']) for n in events]
        pair = dict(upperStaffIndex=0, lowerStaffIndex=1, staffCount=2)
        root = self.export(events, beats=(4,), pair=pair, notes=notes)
        self.assertEqual(1, len(root.findall('part')))
        bar = root.find('part/measure')
        self.assertEqual('2', bar.findtext('attributes/staves'))
        self.assertEqual('brace', bar.findtext('attributes/part-symbol'))
        self.assertEqual(['G', 'F'], [bar.findtext(f'attributes/clef[@number="{n}"]/sign') for n in (1, 2)])
        self.assertEqual(['1', '2', '2'], [n.findtext('staff') for n in bar.findall('note')])
        self.assertEqual(['1', '2', '2'], [n.findtext('voice') for n in bar.findall('note')])
        self.assertEqual(str(4*DIVISIONS), bar.findtext('backup/duration'))
        self.assertEqual(1, len(bar.findall('direction/direction-type/metronome')))
        invalid_pair = dict(pair, upperStaffIndex=False)
        self.assertEqual(2, len(self.export(events, beats=(4,), pair=invalid_pair, notes=notes).findall('part')))

    def test_nested_triplet_retains_rest_and_sextuplet_membership(self):
        events = [dict(note(60, 0, 3), measureIndex=0, sourceNoteIndex=0)]
        events += [dict(note(62+i, (30+i)/9, 1/9), measureIndex=0, sourceNoteIndex=i+1,
                        tupletActualNotes=9, tupletNormalNotes=4) for i in range(6)]
        notes = [dict(measureIndex=0, staffIndex=0, staffCount=1, positionInMeasure=.15,
                      tupletDivisor=1, tupletNormalNotes=1)]
        notes += [dict(measureIndex=0, staffIndex=0, staffCount=1, positionInMeasure=.52+.075*i,
                       tupletDivisor=9, tupletNormalNotes=4) for i in range(6)]
        rest = dict(measureIndex=0, staffIndex=0, staffCount=1,
                    positionInMeasure=.4, durationBeats=1/3)
        root = self.export(events, beats=(4,), notes=notes, rests=[rest])
        row = root.findall('./part/measure/note')
        self.assertEqual([3*DIVISIONS, DIVISIONS//3] + [DIVISIONS//9]*6,
                         [int(n.findtext('duration')) for n in row])
        self.assertIsNotNone(row[1].find('rest'))
        self.assertEqual('eighth', row[1].findtext('type'))
        self.assertEqual('3', row[1].findtext('notations/tuplet/tuplet-actual/tuplet-number'))
        self.assertEqual('6', row[2].findtext('notations/tuplet/tuplet-actual/tuplet-number'))
        self.assertEqual(['2', '1'], [t.get('number') for t in row[-1].findall('notations/tuplet')])
        control = self.export(events, beats=(4,), notes=notes)
        self.assertIsNone(control.find('.//tuplet[@number="2"]'))

    def test_key_meter_tempo_and_triplet(self):
        root=self.export([note(61,0,1/3)],beats=(4,3),keyChanges=[dict(measureIndex=0,fifths=-2)],meterChanges=[dict(measureIndex=1,numerator=3,denominator=4)],tempoChanges=[dict(measureIndex=1,positionInMeasure=.5,bpm=90)])
        self.assertEqual('D',root.findtext('part/measure/note/pitch/step'))
        self.assertEqual('-1',root.findtext('part/measure/note/pitch/alter'))
        self.assertEqual('3',root.findtext('.//time-modification/actual-notes'))
        second=root.findall('part/measure')[1]
        self.assertEqual('3',second.findtext('attributes/time/beats'))
        self.assertEqual(str(round(1.5*DIVISIONS)),second.findtext('direction/offset'))

    def test_invalid_event_does_not_get_silently_truncated(self):
        for n in (note(60,7,2),note(130,0,1),note(60,float('nan'),1)):
            with self.assertRaises(ValueError): self.export([n])

    def test_source_owned_terminal_overrun_preserves_notation(self):
        lead = dict(note(60, 2.5, .5), measureIndex=0, sourceNoteIndex=0)
        tail = dict(note(62, 3, .25), measureIndex=0, sourceNoteIndex=1)
        root = self.export([lead, tail], beats=(3,), notes=[{'measureIndex': 0}] * 2)
        bar = root.find('part/measure')
        self.assertEqual('yes', bar.get('implicit'))
        written = [n for n in bar.findall('note') if n.find('pitch') is not None]
        self.assertEqual(['C', 'D'], [n.findtext('pitch/step') for n in written])
        self.assertEqual(DIVISIONS // 4, int(written[-1].findtext('duration')))
        with self.assertRaisesRegex(ValueError, 'outside the page timeline'):
            self.export([lead, tail], beats=(3,), notes=[{'measureIndex': 0}, {'measureIndex': 1}])

    def test_empty_bar_contains_rest(self):
        root=self.export([],beats=(4,))
        self.assertIsNotNone(root.find('part/measure/note/rest'))
        self.assertEqual(str(4*DIVISIONS),root.findtext('part/measure/note/duration'))
