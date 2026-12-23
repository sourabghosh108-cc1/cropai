"""Local llama-server HTTP client for Crop Disease AI."""

from __future__ import annotations

import json
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any

from src.diagnosis.parser import (
    DiagnosisResult,
    ValidationResult,
    load_spec,
    parse_diagnosis_response,
    parse_validation_response,
)
from src.preprocessing.image_prep import validate_and_encode_image


class LocalLlamaClient:
    def __init__(self, base_url: str = "http://127.0.0.1:5001") -> None:
        self.base_url = base_url.rstrip("/")
        self.spec = load_spec()

    def health(self, timeout: float = 5.0) -> dict[str, Any]:
        req = urllib.request.Request(f"{self.base_url}/health")
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return json.loads(resp.read().decode("utf-8"))

    def _chat_with_image(self, data_uri: str, prompt: str, max_tokens: int = 260) -> str:
        payload = {
            "model": "smolvlm",
            "temperature": 0.1,
            "max_tokens": max_tokens,
            "messages": [
                {
                    "role": "user",
                    "content": [
                        {"type": "image_url", "image_url": {"url": data_uri}},
                        {"type": "text", "text": prompt},
                    ],
                }
            ],
        }
        req = urllib.request.Request(
            f"{self.base_url}/v1/chat/completions",
            data=json.dumps(payload).encode("utf-8"),
            headers={"Content-Type": "application/json"},
        )
        with urllib.request.urlopen(req, timeout=120) as resp:
            data = json.loads(resp.read().decode("utf-8"))
        return data["choices"][0]["message"]["content"]

    def validate_plant_image(self, image_path: str | Path) -> ValidationResult:
        data_uri = validate_and_encode_image(image_path)
        raw = self._chat_with_image(data_uri, self.spec["prompts"]["validation"], max_tokens=120)
        return parse_validation_response(raw)

    def diagnose_image(
        self,
        image_path: str | Path,
        language_code: str = "en",
        language_name: str = "English",
    ) -> tuple[ValidationResult, DiagnosisResult | None]:
        data_uri = validate_and_encode_image(image_path)
        val_raw = self._chat_with_image(data_uri, self.spec["prompts"]["validation"], max_tokens=120)
        val = parse_validation_response(val_raw)
        if val.classification != "PLANT":
            return val, None

        diag_prompt = self.spec["prompts"]["diagnosis"].format(
            language_name=language_name,
            language_code=language_code,
        )
        diag_raw = self._chat_with_image(data_uri, diag_prompt, max_tokens=320)
        diag = parse_diagnosis_response(diag_raw, language_code=language_code)
        return val, diag
