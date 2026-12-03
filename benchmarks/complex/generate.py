# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
"""Generate two original, multi-system piano benchmark pages."""
import argparse
import hashlib
import io
import json
from pathlib import Path
import sys
import xml.etree.ElementTree as xml

from PIL import Image
import resvg_py
import verovio

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "heldout"))
from generate import add, reference

CHORDS = (
    ("C5+E5+G5:4 B4+D5+G5:4 C5+E5+G5:4 D5+F#5+A5:4", "C3+G3:8 D3+A3:8"),
    ("E5+G5+C6:4 D5+F5+B5:4 C5+E5+G5:4 B4+D5+F5:4", "E3+B3:8 G2+D3:8"),
    ("A4+C5+E5:2 B4+D5+F5:2 C5+E5+G5:4 D5+F5+A5:4 E5+G5+B5:4", "F3+C4:8 A2+E3:8"),
    ("F5+Ab5+C6:4 E5+G5+B5:4 D5+F#5+An5:4 C5+E5+G5:4", "F2+C3:8 C3+E3+G3:8"),
    ("D5+F5+A5:4 C5+E5+G5:4 Bb4+D5+F5:4 A4+C5+E5:4", "D3+A3:8 Bb2+F3:8"),
    ("B4+D5+G5:2 C5+E5+A5:2 D5+F5+B5:4 C5+E5+G5:8", "G2+D3:8 C3+G3:8"),
)
COUNTERPOINT = (
    ("G5:2 A5:2 G5:2 E5:2 F#5:4 G5:4", "C3:4 E3:4 G3:2 A3:2 G3:4", "C5:8 D5:8"),
    ("A5:4 Bb5:2 A5:2 G5:2 F5:2 E5:4", "F3:2 G3:2 A3:4 C4:4 A3:4", "F5:8 C5:8"),
    ("D5:2 E5:2 F5:2 G5:2 A5:2 B5:2 C6:4", "D3:4 F3:4 A3:4 G3:4", "A4:8 E5:8"),
    ("B5:4 A5:2 G5:2 F#5:2 G5:2 E5:4", "G2:4 B2:2 C3:2 D3:4 G3:4", "D5:8 C5:8"),
    ("F5:2 G5:2 Ab5:4 G5:2 F5:2 E5:4", "F3:4 Ab3:2 G3:2 F3:4 C3:4", "C5:8 Bb4:8"),
    ("D5:4 F5:4 E5:2 D5:2 C5:4", "G2:2 A2:2 B2:2 D3:2 C3:8", "B4:8 E4:8"),
)
PAGES = {
    "piano-chord-study": (CHORDS, (0, 1, 2, 3, 4, 1, 5, 0, 2, 4, 3, 5)),
    "piano-counterpoint": (COUNTERPOINT, (0, 2, 1, 3, 4, 0, 3, 1, 2, 4, 0, 5)),
}


def compose(name, bank, order):
    upper, lower, *inner = zip(*(bank[index] for index in order))
    score = xml.fromstring(reference(name, (upper, lower)))
    for number, measure in enumerate(score.findall("./part/measure")):
        if number in (4, 8):
            measure.insert(0, xml.Element("print", {"new-system": "yes"}))
        if inner:
            for note in measure.findall("note"):
                staff = note.find("staff")
                note.remove(staff)
                add(note, "stem", "up" if staff.text == "1" else "down")
                note.append(staff)
            add(add(measure, "backup"), "duration", 16)
            for event in inner[0][number].split():
                spelling, duration = event.split(":")
                note = add(measure, "note")
                pitch = add(note, "pitch")
                add(pitch, "step", spelling[0])
                if spelling[1:-1] == "b":
                    add(pitch, "alter", -1)
                add(pitch, "octave", spelling[-1])
                add(note, "duration", duration)
                add(note, "voice", 3)
                add(note, "type", "half")
                if spelling[1:-1] == "b":
                    add(note, "accidental", "flat")
                add(note, "stem", "down")
                add(note, "staff", 1)
    xml.indent(score)
    return xml.tostring(score, encoding="utf-8", xml_declaration=True) + b"\n"


def render(source, output):
    renderer = verovio.toolkit()
    renderer.setOptions({
        "font": "Bravura", "pageWidth": 2100, "pageHeight": 2970, "scale": 100,
        "adjustPageHeight": False, "header": "none", "footer": "none", "breaks": "encoded",
    })
    if not renderer.loadData(source.decode()) or renderer.getPageCount() != 1:
        raise RuntimeError(f"Expected one engraved page for {output.stem}")
    svg = renderer.renderToSVG(1)
    if svg.count('class="system"') != 3:
        raise RuntimeError(f"Expected three systems for {output.stem}")
    with Image.open(io.BytesIO(resvg_py.svg_to_bytes(svg_string=svg))) as rgba:
        page = Image.new("RGB", rgba.size, "white")
        page.paste(rgba, mask=rgba.getchannel("A"))
        page.save(output)


def entry(path):
    return {"file": path.name, "sha256": hashlib.sha256(path.read_bytes()).hexdigest()}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    output = parser.parse_args().output
    output.mkdir(parents=True, exist_ok=False)
    cases = []
    for name, (bank, order) in PAGES.items():
        truth = output / f"{name}.musicxml"
        truth.write_bytes(compose(name, bank, order))
        image = output / f"{name}.png"
        render(truth.read_bytes(), image)
        cases.append({
            "id": name, "cohort": "synthetic-multi-system-piano", "condition": "engraved",
            "work": name, "image": entry(image), "reference": entry(truth),
        })
    (output / "manifest.json").write_bytes(
        (json.dumps({"schema": 1, "cases": cases}, indent=2) + "\n").encode()
    )


if __name__ == "__main__":
    main()
