# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
import tempfile
import unittest
from pathlib import Path
from xml.etree import ElementTree as ET

from sheet_music_recognition.musicxml import DIVISIONS, write_musicxml


class ParallelBassRestTest(unittest.TestCase):
    def test_retained_rest_splits_bass_voices_and_keeps_upper_tie(self):
        for retain in (False, True):
            with self.subTest(retain=retain):
                bar = self._write(retain)
                notes = bar.findall('note')
                rests = [n for n in notes if n.find('rest') is not None]
                self.assertEqual(len(rests), int(retain))
                if retain:
                    rest, = rests
                    self.assertEqual(rest.findtext('duration'), str(2 * DIVISIONS))
                    self.assertEqual(rest.findtext('type'), 'half')
                    self.assertEqual(rest.findtext('voice'), '2')
                self.assertEqual({n.findtext('voice') for n in notes}, {'1', '2'} if retain else {'1'})
                self.assertEqual([t.get('type') for t in bar.findall('note/tie')], ['start', 'stop'])

    @staticmethod
    def _write(retain):
        rows = ((.15, 9, .63, 1, 1, 0, 59, False), (.44, 8, .66, 1, 0, 1, 57, False),
                (.73, -1, .86, 2, 0, 2, 41, False), (.73, 6, .70, 2, 1, 2, 53, False),
                (.73, 8, .66, 2, 1, 2, 57, True))
        notes, events = [], []
        for i, (x, step, y, duration, stem, start, midi, tied) in enumerate(rows):
            base = dict(measureIndex=0, staffIndex=1, staffCount=2, tiedFromPrevious=tied)
            notes.append(dict(base, positionInMeasure=x, staffStep=step, pageY=y,
                              unbeamedDurationBeats=duration, stemDirection=stem))
            events.append(dict(base, sourceNoteIndex=i, midi=midi, startBeat=start, durationBeats=duration))
        rest = dict(measureIndex=0, staffIndex=1, staffCount=2, positionInMeasure=.17, pageY=.81,
                    pageHeight=.024, durationBeats=2)
        page = dict(events=events, measureBeats=[4], score=dict(notes=notes, rests=[rest] if retain else []))
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / 'score.musicxml'
            write_musicxml(dict(pages=[page]), path)
            return ET.parse(path).find("part[@id='P2']/measure")
