"""Shared diagnosis prompt builder and response parser."""

from __future__ import annotations

import json
import re
from dataclasses import dataclass, asdict
from pathlib import Path
from typing import Any

SPEC_PATH = Path(__file__).resolve().parent / "diagnosis_spec.json"


def load_spec() -> dict[str, Any]:
    with SPEC_PATH.open("r", encoding="utf-8") as f:
        return json.load(f)


@dataclass
class ValidationResult:
    classification: str  # PLANT | NOT_PLANT | UNCLEAR
    observation: str
    raw_text: str


@dataclass
class DiagnosisResult:
    is_plant: bool
    status: str  # HEALTHY_NO_SYMPTOMS | SUSPECTED_DISEASE | UNCLEAR | NOT_PLANT
    plant: str
    suspected_disease: str
    visible_symptoms: str
    explanation: str
    next_steps: str
    disclaimer: str
    language_code: str
    raw_text: str

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


def parse_validation_response(text: str) -> ValidationResult:
    raw = (text or "").strip()
    upper = raw.upper()

    classification = "UNCLEAR"
    m = re.search(r"CLASSIFICATION\s*:\s*(NOT_PLANT|PLANT|UNCLEAR)", upper)
    if m:
        classification = m.group(1)
    elif "NOT_PLANT" in upper or "NOT A PLANT" in upper or "NOT PLANT" in upper:
        classification = "NOT_PLANT"
    elif "UNCLEAR" in upper or "BLURRY" in upper:
        classification = "UNCLEAR"
    elif "PLANT" in upper:
        classification = "PLANT"

    obs_match = re.search(r"OBSERVATION\s*:\s*(.+)", raw, re.IGNORECASE)
    observation = obs_match.group(1).strip() if obs_match else raw
    return ValidationResult(classification=classification, observation=observation, raw_text=raw)


def parse_diagnosis_response(text: str, language_code: str = "en") -> DiagnosisResult:
    spec = load_spec()
    raw = (text or "").strip()

    def extract_field(label: str, default: str = "") -> str:
        pattern = rf"(?:^|\n)\s*{label}\s*:\s*(.+?)(?=\n\s*[A-Z_]+\s*:|$)"
        match = re.search(pattern, raw, re.IGNORECASE | re.DOTALL)
        return match.group(1).strip() if match else default

    plant = extract_field("PLANT", "Unknown plant")
    health_raw = extract_field("HEALTH_STATUS", "").upper()
    suspected_disease = extract_field("SUSPECTED_DISEASE", "None observed")
    visible_symptoms = extract_field("VISIBLE_SYMPTOMS", "No obvious disease symptoms observed")
    explanation = extract_field("EXPLANATION", raw if raw else spec["messages"]["healthy_no_symptoms"])
    next_steps = extract_field(
        "NEXT_STEPS",
        "Monitor the plant closely and consult a local agricultural specialist if symptoms worsen.",
    )

    if "HEALTHY" in health_raw or "NO_SYMPTOMS" in health_raw:
        status = "HEALTHY_NO_SYMPTOMS"
        suspected_disease = "None — no obvious disease symptoms identified"
    elif "UNCLEAR" in health_raw:
        status = "UNCLEAR"
    elif suspected_disease.lower() in {"none", "none observed", "healthy", "n/a", "no disease"}:
        status = "HEALTHY_NO_SYMPTOMS"
    else:
        status = "SUSPECTED_DISEASE"

    return DiagnosisResult(
        is_plant=True,
        status=status,
        plant=plant,
        suspected_disease=suspected_disease,
        visible_symptoms=visible_symptoms,
        explanation=explanation,
        next_steps=next_steps,
        disclaimer=spec["messages"]["disclaimer"],
        language_code=language_code,
        raw_text=raw,
    )
