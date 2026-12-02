# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
"""Shared image and PDF document recognition for the Python API and CLI."""
import hashlib
import io
import locale
import struct
import subprocess
import tempfile
from contextlib import contextmanager, suppress
from functools import partial
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from PIL import Image

from .boundary_ties import resolve_boundary_ties
from .clock_context import bind_document


class _DecoderPipeError(RuntimeError):
    pass


@contextmanager
def _document_page_decoder(engine):
    from .reader import Interpreter
    from .runtime import java_executable

    decode = engine._decode_page
    if (getattr(engine, "_decoder_scope", None) is not None
            or getattr(decode, "__func__", None) is not Interpreter._decode_page):
        yield decode
        return

    with _decoder_pipe([java_executable(), "-Xmx1g"], engine.jar) as (_, run_page):
        yield partial(decode, run_decoder=run_page)


@contextmanager
def _decoder_pipe(java, jar):
    command = [*java, "-cp", str(jar), "io.github.luckolite.interpreter.DocumentPageDecoder"]
    # A file keeps JVM diagnostics available even if an error exceeds pipe capacity.
    with tempfile.TemporaryFile() as errors, subprocess.Popen(
            command, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=errors) as process:
        def send(arguments):
            packet = bytearray([len(arguments)])
            for argument in arguments:
                encoded = argument.encode("utf-8")
                packet.extend(struct.pack(">I", len(encoded)))
                packet.extend(encoded)
            process.stdin.write(packet)
            process.stdin.flush()

        def run_page(arguments):
            try:
                send(arguments)
                ack = process.stdout.read(1)
            except OSError:
                # Windows can report EINVAL when an exited child closes its pipe.
                with suppress(OSError):
                    process.stdin.close()
                ack = b""
            if ack == b"\x01":
                return
            if ack:
                raise _DecoderPipeError("Unexpected document decoder response")
            process.wait()
            errors.seek(0)
            message = errors.read().decode(locale.getpreferredencoding(False), errors="replace")
            raise _DecoderPipeError("Decoder failed: " + (message.strip() or f"exit {process.returncode}"))

        try:
            yield send, run_page
        finally:
            with suppress(OSError):
                process.stdin.close()


def interpret_document(engine, source, *, pages=None, meter=(4, 4), bpm=120,
                       key_fifths=0, width=None, annotations=None, progress=None, instrument=None,
                       _release_after_prediction=False):
    """Recognize a file. Call progress(completed, total, source_page) after each page."""
    source = Path(source)
    if not 15 <= bpm <= 400:
        raise ValueError("BPM must be 15..400")
    meter = tuple(meter)
    if len(meter) != 2 or any(type(value) is not int for value in meter):
        raise ValueError("meter must be a numerator/denominator integer pair")
    if type(key_fifths) is not int:
        raise ValueError("key_fifths must be -7..7")
    source_bytes = source.read_bytes()
    source_sha = hashlib.sha256(source_bytes).hexdigest()
    initial_meter = list(meter)
    key = key_fifths
    results = []

    def check_annotations(count):
        if annotations is not None and len(annotations) != count:
            raise ValueError("Annotation count must match the number of selected pages")

    def accept(page, page_number, source_count, selected_count):
        nonlocal key, meter
        score = page["score"]
        score["clockContextSource"] = bind_document(
            score.get("clockContextSource"), len(score["notes"]), len(score["measures"]),
            len(score.get("rests", [])), source_sha, page_number - 1, source_count,
        )
        page["sourcePage"] = page_number
        results.append(page)
        if score["keyChanges"]:
            key = score["keyChanges"][-1]["fifths"]
        if score["meterChanges"]:
            last = max(score["meterChanges"], key=lambda change: change["measureIndex"])
            meter = (last["numerator"], last["denominator"])
        if progress is not None:
            progress(len(results), selected_count, page_number)

    if width is None:
        from .reader import Interpreter

        prepare_page = getattr(engine, "_prepare_page", None)
        if (getattr(engine.interpret, "__func__", None) is not Interpreter.interpret
                or getattr(prepare_page, "__func__", None) is not Interpreter._prepare_page):
            width = 2048
    context = {} if instrument is None else {"instrument": instrument}

    release = {"_release_after_prediction": True} if _release_after_prediction else {}

    def recognize(image, number, page_annotations, last):
        return engine.interpret(image, meter=meter, key_fifths=key, width=width,
                                page_index=number - 1, annotations=page_annotations,
                                **context, **(release if last else {}))

    if source.suffix.lower() == ".pdf":
        try:
            import pypdfium2 as pdfium
        except ImportError as error:
            raise ValueError("PDF input needs the pdf extra: pip install 'score-reader[pdf]'") from error
        from .pdf_annotations import tab_words, tuning_header

        pdf = pdfium.PdfDocument(source_bytes)
        try:
            source_count = len(pdf)
            selected = range(1, source_count + 1) if pages is None else list(pages)
            if not selected or (pages is not None and any(
                    type(n) is not int or not 1 <= n <= source_count for n in selected)):
                raise ValueError("PDF page number out of range")
            if pages is not None and any(selected[i - 1] >= n for i, n in enumerate(selected) if i):
                raise ValueError("Choose unique PDF pages in increasing reading order")
            selected_count = len(selected)
            check_annotations(selected_count)
            # When only page one is selected, read tuning alongside its native words.
            header = None
            if annotations is None and (selected[0] != 1 or selected_count > 1):
                first = pdf[0]
                try:
                    header = tuning_header(first)
                finally:
                    first.close()

            def render(number, index, consume):
                page = pdf[number - 1]
                try:
                    bitmap = page.render(scale=2400 / page.get_width())
                    try:
                        with bitmap.to_pil() as image:
                            if annotations is None:
                                native_words = tab_words(page, header)
                                supplied = {"tabWords": native_words} if native_words else None
                            else:
                                supplied = annotations[index]
                            return consume(image, supplied)
                    finally:
                        bitmap.close()
                finally:
                    page.close()

            from .reader import Interpreter
            if selected_count > 1 and getattr(engine.interpret, "__func__", None) is Interpreter.interpret:
                engine._validate_decode_context(meter, key, selected[0] - 1, instrument)

                def prepare(number, index):
                    options = release if index == selected_count - 1 else {}
                    if (index < selected_count - 1
                            and getattr(engine._prepare_page, "__func__", None) is Interpreter._prepare_page):
                        options = {"_document_has_later_pages": True}
                    return render(number, index,
                                  lambda image, supplied: engine._prepare_page(image, width, supplied, **options))

                prepared = prepare(selected[0], 0)
                with _document_page_decoder(engine) as decode, ThreadPoolExecutor(
                        max_workers=1, thread_name_prefix="score-decoder") as worker:
                    for index, number in enumerate(selected):
                        engine._validate_decode_context(meter, key, number - 1, instrument)
                        pending = worker.submit(
                            decode, prepared, meter, key, number - 1, instrument)
                        try:
                            if index + 1 < selected_count:
                                prepared = prepare(selected[index + 1], index + 1)
                        except Exception:
                            # Surface the current page's outcome before the next page's failure.
                            accept(pending.result(), number, source_count, selected_count)
                            raise
                        accept(pending.result(), number, source_count, selected_count)
            else:
                for index, number in enumerate(selected):
                    page = render(number, index, lambda image, supplied: recognize(
                        image, number, supplied, index == selected_count - 1))
                    accept(page, number, source_count, selected_count)
        finally:
            pdf.close()
    else:
        if pages is not None:
            raise ValueError("--pages is for PDF input")
        check_annotations(1)
        with Image.open(io.BytesIO(source_bytes)) as image:
            page = recognize(image, 1, annotations[0] if annotations is not None else None, True)
            accept(page, 1, 1, 1)

    return resolve_boundary_ties({
        "schemaVersion": 1,
        "inputName": source.name,
        "initialBpm": bpm,
        "initialMeter": initial_meter,
        "initialKeyFifths": key_fifths,
        "pages": results,
    })
