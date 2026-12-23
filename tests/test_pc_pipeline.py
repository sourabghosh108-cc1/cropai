"""End-to-end tests for the Crop Disease AI PC localhost server and shared diagnosis logic."""

from __future__ import annotations

import os
import struct
import sys
import tempfile
import unittest
import urllib.request
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT))

from src.diagnosis.parser import parse_diagnosis_response, parse_validation_response
from src.inference.llama_client import LocalLlamaClient
from src.preprocessing.image_prep import validate_and_encode_image


def make_png(path: Path, width: int, height: int, pixel_fn) -> None:
    rows = []
    for y in range(height):
        row = bytearray([0])
        for x in range(width):
            r, g, b = pixel_fn(x, y, width, height)
            row.extend((r, g, b))
        rows.append(bytes(row))
    raw = b"".join(rows)

    def chunk(tag: bytes, data: bytes) -> bytes:
        return (
            struct.pack(">I", len(data))
            + tag
            + data
            + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)
        )

    png = (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress(raw))
        + chunk(b"IEND", b"")
    )
    path.write_bytes(png)


class TestPcPipeline(unittest.TestCase):
    BASE_URL = "http://127.0.0.1:5001"

    def test_web_ui_and_health_served(self) -> None:
        with urllib.request.urlopen(f"{self.BASE_URL}/", timeout=5) as r:
            self.assertEqual(r.status, 200)
            html = r.read().decode("utf-8")
            self.assertIn("Crop Disease AI", html)

        with urllib.request.urlopen(f"{self.BASE_URL}/app.js", timeout=5) as r:
            self.assertEqual(r.status, 200)
            self.assertIn("VALIDATION_PROMPT", r.read().decode("utf-8"))

        client = LocalLlamaClient(self.BASE_URL)
        self.assertEqual(client.health().get("status"), "ok")

    def test_invalid_image_rejected(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            bad = Path(tmp) / "corrupt.jpg"
            bad.write_bytes(b"not-a-jpeg")
            with self.assertRaises(ValueError):
                validate_and_encode_image(bad)

            unsupported = Path(tmp) / "notes.txt"
            unsupported.write_text("hello", encoding="utf-8")
            with self.assertRaises(ValueError):
                validate_and_encode_image(unsupported)

    def test_parser_logic(self) -> None:
        val = parse_validation_response("OBSERVATION: A blue square.\nCLASSIFICATION: NOT_PLANT")
        self.assertEqual(val.classification, "NOT_PLANT")

        diag = parse_diagnosis_response(
            "PLANT: Tomato\n"
            "HEALTH_STATUS: SUSPECTED_DISEASE\n"
            "SUSPECTED_DISEASE: Early blight\n"
            "VISIBLE_SYMPTOMS: Concentric brown spots on lower leaves\n"
            "EXPLANATION: Dark circular lesions with yellow halos.\n"
            "NEXT_STEPS: Remove affected leaves and monitor."
        )
        self.assertEqual(diag.plant, "Tomato")
        self.assertEqual(diag.status, "SUSPECTED_DISEASE")
        self.assertEqual(diag.suspected_disease, "Early blight")

        healthy = parse_diagnosis_response(
            "PLANT: Basil\n"
            "HEALTH_STATUS: HEALTHY_NO_SYMPTOMS\n"
            "SUSPECTED_DISEASE: None observed\n"
            "VISIBLE_SYMPTOMS: No obvious disease symptoms observed\n"
            "EXPLANATION: Leaves look uniform green.\n"
            "NEXT_STEPS: Continue normal care."
        )
        self.assertEqual(healthy.status, "HEALTHY_NO_SYMPTOMS")

    def test_non_plant_inference_rejected(self) -> None:
        client = LocalLlamaClient(self.BASE_URL)
        with tempfile.TemporaryDirectory() as tmp:
            blue_img = Path(tmp) / "blue.png"
            make_png(blue_img, 128, 128, lambda x, y, w, h: (30, 60, 200))
            val, diag = client.diagnose_image(blue_img)
            self.assertNotEqual(val.classification, "PLANT")
            self.assertIsNone(diag)


if __name__ == "__main__":
    unittest.main(verbosity=2)
