# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
import copy
import tempfile
import unittest
from pathlib import Path
import xml.etree.ElementTree as ET
from sheet_music_recognition.boundary_ties import resolve_boundary_ties
from sheet_music_recognition.midi import write_midi
from sheet_music_recognition.musicxml import write_musicxml
from test_navigation_midi import note_intervals


def document():
    pages = []
    for page, flags in ((1, 8), (2, 2)):
        event = dict(midi=60, boundaryPitch=28, boundaryAccidental=2,
                     boundaryTies=flags, sourceNoteIndex=0, staffIndex=0, staffCount=1,
                     startBeat=0, durationBeats=4, tiedFromPrevious=False)
        pages.append(dict(sourcePage=page, events=[event], totalBeats=4, measureBeats=[4],
                          score=dict(tempoChanges=[], notes=[dict(tiedFromPrevious=False, writtenAccidental=2)])))
    return dict(pages=pages)


class BoundaryTieTests(unittest.TestCase):
    def test_both_shoulders_resolve_without_mutating_input(self):
        original = document()
        snapshot = copy.deepcopy(original)
        result = resolve_boundary_ties(original)
        self.assertTrue(result['pages'][1]['events'][0]['tiedFromPrevious'])
        self.assertTrue(result['pages'][1]['score']['notes'][0]['tiedFromPrevious'])
        self.assertEqual(original, snapshot)

    def test_required_evidence_cannot_be_replaced_by_equal_pitch(self):
        for field, value in [('boundaryTies', 0), ('boundaryTies', 1),
                             ('boundaryPitch', 29), ('staffIndex', 1), ('staffCount', 2),
                             ('startBeat', .5)]:
            with self.subTest(field=field, value=value):
                doc = document()
                doc['pages'][1]['events'][0][field] = value
                self.assertFalse(resolve_boundary_ties(doc)['pages'][1]['events'][0]['tiedFromPrevious'])

    def test_gap_after_outgoing_note_prevents_tie(self):
        doc = document()
        doc['pages'][0]['events'][0]['durationBeats'] = 3
        self.assertFalse(resolve_boundary_ties(doc)['pages'][1]['events'][0]['tiedFromPrevious'])

    def test_skipped_source_page_prevents_tie(self):
        doc = document()
        doc['pages'][1]['sourcePage'] = 3
        self.assertFalse(resolve_boundary_ties(doc)['pages'][1]['events'][0]['tiedFromPrevious'])

    def test_explicit_pitch_contradiction_prevents_tie(self):
        doc = document()
        doc['pages'][1]['events'][0].update(midi=61, boundaryAccidental=1)
        self.assertFalse(resolve_boundary_ties(doc)['pages'][1]['events'][0]['tiedFromPrevious'])

    def test_unmarked_note_keeps_tied_pitch_across_key_change(self):
        doc = document()
        doc['pages'][0]['events'][0]['midi'] = 61
        result = resolve_boundary_ties(doc)
        self.assertEqual(61, result['pages'][1]['events'][0]['midi'])
        self.assertEqual(1, result['pages'][1]['score']['notes'][0]['writtenAccidental'])
        self.assertEqual(result, resolve_boundary_ties(result))


    def test_harmonic_tie_carries_the_written_accidental_instead_of_the_partial(self):
        doc = document()
        before, after = [p['events'][0] for p in doc['pages']]
        before.update(midi=85, writtenMidi=61, boundaryAccidental=1)
        after.update(midi=84, writtenMidi=60)
        for page in doc['pages']:
            page['score']['notes'][0]['harmonicSemitones'] = 24
        result = resolve_boundary_ties(doc)
        current = result['pages'][1]
        self.assertEqual(85, current['events'][0]['midi'])
        self.assertEqual(61, current['events'][0]['writtenMidi'])
        self.assertEqual(1, current['score']['notes'][0]['writtenAccidental'])
        self.assertEqual(24, current['score']['notes'][0]['harmonicSemitones'])
        self.assertEqual(result, resolve_boundary_ties(result))

    def test_harmonic_and_ordinary_notes_cannot_share_the_boundary_tie(self):
        doc = document()
        after = doc['pages'][1]['events'][0]
        after.update(midi=84, writtenMidi=60)
        self.assertEqual(doc, resolve_boundary_ties(doc))

    def test_midi_and_musicxml_exports_use_resolved_ties(self):
        with tempfile.TemporaryDirectory() as folder:
            midi, xml = Path(folder)/'test.mid', Path(folder)/'test.musicxml'
            write_midi(document(), midi)
            write_musicxml(document(), xml)
            self.assertEqual(1, midi.read_bytes().count(bytes((0x90, 60))))
            self.assertEqual(['start', 'stop'], [n.attrib['type'] for n in ET.parse(xml).findall('.//tie')])

    def test_discontinuous_pages_export_two_attacks_and_no_tie(self):
        for physical, printed in ((2, 1), (3, 3)):
            with self.subTest(physical=physical, printed=printed):
                doc = document()
                doc['pages'][0]['score']['firstMeasureNumber'] = 1
                doc['pages'][1]['sourcePage'] = physical
                doc['pages'][1]['score']['firstMeasureNumber'] = printed
                with tempfile.TemporaryDirectory() as folder:
                    midi, xml = Path(folder)/'test.mid', Path(folder)/'test.musicxml'
                    write_midi(doc, midi)
                    write_musicxml(doc, xml)
                    self.assertEqual([(60, 0, 1920), (60, 1920, 3840)], note_intervals(midi.read_bytes()))
                    self.assertEqual([], ET.parse(xml).findall('.//tie'))

    def test_numbered_continuation_retains_tie(self):
        doc = document()
        for start, page in enumerate(doc['pages'], 1):
            page['score']['firstMeasureNumber'] = start
        self.assertTrue(resolve_boundary_ties(doc)['pages'][1]['events'][0]['tiedFromPrevious'])

    def test_following_printed_number_can_identify_an_unnumbered_restart(self):
        doc = document()
        doc['pages'][0]['score']['firstMeasureNumber'] = 12
        doc['pages'].append(dict(sourcePage=3, events=[], measureBeats=[4], totalBeats=4,
                                 score=dict(firstMeasureNumber=3)))
        self.assertFalse(resolve_boundary_ties(doc)['pages'][1]['events'][0]['tiedFromPrevious'])

    def test_ambiguous_predecessors_preserve_the_incoming_pitch_in_either_order(self):
        doc = document()
        outgoing = doc['pages'][0]['events']
        outgoing.append(dict(outgoing[0], midi=61))
        for _ in range(2):
            result = resolve_boundary_ties(doc)['pages'][1]['events'][0]
            self.assertEqual(60, result['midi'])
            self.assertFalse(result['tiedFromPrevious'])
            outgoing.reverse()

    def test_one_predecessor_cannot_join_two_incoming_notes(self):
        doc = document()
        incoming = doc['pages'][1]['events']
        incoming.append(dict(incoming[0], sourceNoteIndex=1))
        events = resolve_boundary_ties(doc)['pages'][1]['events']
        self.assertEqual([False, False], [event['tiedFromPrevious'] for event in events])
