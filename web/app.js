const LANGUAGES = [
  { code: "en", name: "English", native: "English", bcp47: "en-US" },
  { code: "hi", name: "Hindi", native: "हिन्दी", bcp47: "hi-IN" },
  { code: "bn", name: "Bengali", native: "বাংলা", bcp47: "bn-IN" },
  { code: "es", name: "Spanish", native: "Español", bcp47: "es-ES" },
  { code: "fr", name: "French", native: "Français", bcp47: "fr-FR" },
  { code: "pt", name: "Portuguese", native: "Português", bcp47: "pt-BR" },
  { code: "ar", name: "Arabic", native: "العربية", bcp47: "ar-SA" },
  { code: "sw", name: "Swahili", native: "Kiswahili", bcp47: "sw-KE" },
  { code: "ta", name: "Tamil", native: "தமிழ்", bcp47: "ta-IN" },
  { code: "te", name: "Telugu", native: "తెలుగు", bcp47: "te-IN" },
  { code: "mr", name: "Marathi", native: "मराठी", bcp47: "mr-IN" }
];

const VALIDATION_PROMPT =
  "Classify this image into one of: NOT_PLANT, UNCLEAR, PLANT. First state what you see in one sentence, then write Classification: <CATEGORY>.";

function buildDiagnosisPrompt(lang) {
  return `You are a cautious agricultural plant-health assistant. Analyze ONLY what is visibly present in this plant image.
Rules:
1. Never invent or guess a disease, symptom, or treatment if none are clearly visible.
2. If the plant looks healthy or has no obvious disease symptoms, state that no obvious disease symptoms were identified.
3. Clearly frame any disease name as a visual suspicion, not a confirmed lab diagnosis.
4. Respond in ${lang.name} (${lang.code}) for the values, but keep the exact uppercase field labels on the left.

Respond using these exact field labels:
PLANT: <plant or crop name, or Unknown plant>
HEALTH_STATUS: <HEALTHY_NO_SYMPTOMS or SUSPECTED_DISEASE or UNCLEAR>
SUSPECTED_DISEASE: <suspected disease name, or None observed>
VISIBLE_SYMPTOMS: <list of visible symptoms, or No obvious disease symptoms observed>
EXPLANATION: <brief explanation of what is visible in the image>
NEXT_STEPS: <practical, safe next steps for the grower>`;
}

const el = (id) => document.getElementById(id);

let currentDataUri = null;
let cameraStream = null;
let lastSpokenSummary = "";

function initLanguages() {
  const select = el("languageSelect");
  const browserLang = (navigator.language || "en").split("-")[0].toLowerCase();
  let matched = "en";
  for (const l of LANGUAGES) {
    const opt = document.createElement("option");
    opt.value = l.code;
    opt.textContent = `${l.native} (${l.name})`;
    select.appendChild(opt);
    if (l.code === browserLang) matched = l.code;
  }
  select.value = matched;
}

function getSelectedLanguage() {
  const code = el("languageSelect").value || "en";
  return LANGUAGES.find((l) => l.code === code) || LANGUAGES[0];
}

async function checkServerHealth() {
  const badge = el("serverStatusBadge");
  try {
    const res = await fetch("/health", { cache: "no-store" });
    if (res.ok) {
      const data = await res.json();
      if (data.status === "ok") {
        badge.textContent = "Local Server Online";
        badge.className = "badge badge-ok";
        return true;
      }
    }
    badge.textContent = "Model Loading…";
    badge.className = "badge badge-loading";
    return false;
  } catch {
    badge.textContent = "Local Server Offline";
    badge.className = "badge badge-err";
    return false;
  }
}

function showError(msg) {
  const b = el("errorBanner");
  b.textContent = msg;
  b.classList.remove("hidden");
}

function clearError() {
  el("errorBanner").classList.add("hidden");
}

function showVoiceStatus(msg) {
  const b = el("voiceStatus");
  b.textContent = msg;
  b.classList.remove("hidden");
}

function downscaleToDataUri(imgElement, maxDim = 1024) {
  const w = imgElement.naturalWidth || imgElement.videoWidth;
  const h = imgElement.naturalHeight || imgElement.videoHeight;
  if (!w || !h) throw new Error("Image dimensions are invalid or corrupted.");
  const scale = Math.max(w, h) > maxDim ? maxDim / Math.max(w, h) : 1;
  const canvas = document.createElement("canvas");
  canvas.width = Math.max(1, Math.round(w * scale));
  canvas.height = Math.max(1, Math.round(h * scale));
  const ctx = canvas.getContext("2d");
  ctx.drawImage(imgElement, 0, 0, canvas.width, canvas.height);
  return {
    dataUri: canvas.toDataURL("image/jpeg", 0.88),
    width: canvas.width,
    height: canvas.height
  };
}

el("fileInput").addEventListener("change", (ev) => {
  clearError();
  const file = ev.target.files && ev.target.files[0];
  if (!file) return;

  const validTypes = ["image/jpeg", "image/jpg", "image/png", "image/webp", "image/bmp"];
  const extOk = /\.(jpg|jpeg|png|webp|bmp)$/i.test(file.name);
  if (!validTypes.includes(file.type) && !extOk) {
    showError("Unsupported image format. Please choose a JPG, JPEG, PNG, WEBP, or BMP file.");
    return;
  }

  const reader = new FileReader();
  reader.onload = () => {
    const img = new Image();
    img.onload = () => {
      try {
        const prepared = downscaleToDataUri(img);
        currentDataUri = prepared.dataUri;
        el("previewImg").src = currentDataUri;
        el("imageMetaText").textContent = `${file.name} (${prepared.width}×${prepared.height})`;
        el("previewBox").classList.remove("hidden");
      } catch (e) {
        showError("Could not process this image: " + e.message);
      }
    };
    img.onerror = () => {
      showError("Corrupted or unreadable image file. Please select another image.");
    };
    img.src = reader.result;
  };
  reader.onerror = () => showError("Failed to read the selected file.");
  reader.readAsDataURL(file);
});

el("cameraBtn").addEventListener("click", async () => {
  clearError();
  if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
    showError("Camera capture is not supported in this browser. Please upload an image instead.");
    return;
  }
  try {
    cameraStream = await navigator.mediaDevices.getUserMedia({
      video: { facingMode: "environment" },
      audio: false
    });
    el("cameraVideo").srcObject = cameraStream;
    el("cameraBox").classList.remove("hidden");
  } catch (err) {
    showError("Camera permission denied or no camera available: " + err.message);
  }
});

function stopCamera() {
  if (cameraStream) {
    cameraStream.getTracks().forEach((t) => t.stop());
    cameraStream = null;
  }
  el("cameraBox").classList.add("hidden");
}

el("closeCameraBtn").addEventListener("click", stopCamera);

el("captureBtn").addEventListener("click", () => {
  clearError();
  try {
    const video = el("cameraVideo");
    const prepared = downscaleToDataUri(video);
    currentDataUri = prepared.dataUri;
    el("previewImg").src = currentDataUri;
    el("imageMetaText").textContent = `Camera capture (${prepared.width}×${prepared.height})`;
    el("previewBox").classList.remove("hidden");
    stopCamera();
  } catch (e) {
    showError("Failed to capture image from camera: " + e.message);
  }
});

async function callVlm(dataUri, promptText, maxTokens = 260) {
  const res = await fetch("/v1/chat/completions", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      model: "smolvlm",
      temperature: 0.1,
      max_tokens: maxTokens,
      messages: [
        {
          role: "user",
          content: [
            { type: "image_url", image_url: { url: dataUri } },
            { type: "text", text: promptText }
          ]
        }
      ]
    })
  });
  if (!res.ok) {
    const txt = await res.text();
    throw new Error(`Inference server error (${res.status}): ${txt}`);
  }
  const data = await res.json();
  return data.choices[0].message.content || "";
}

function parseValidation(raw) {
  const upper = raw.toUpperCase();
  let classification = "UNCLEAR";
  const m = upper.match(/CLASSIFICATION\s*:\s*(NOT_PLANT|PLANT|UNCLEAR)/);
  if (m) classification = m[1];
  else if (upper.includes("NOT_PLANT") || upper.includes("NOT A PLANT")) classification = "NOT_PLANT";
  else if (upper.includes("UNCLEAR")) classification = "UNCLEAR";
  else if (upper.includes("PLANT")) classification = "PLANT";

  const obsMatch = raw.match(/OBSERVATION\s*:\s*(.+)/i);
  return {
    classification,
    observation: obsMatch ? obsMatch[1].trim() : raw.trim()
  };
}

function parseDiagnosis(raw) {
  const extract = (label, fallback = "") => {
    const re = new RegExp(`(?:^|\\n)\\s*${label}\\s*:\\s*(.+?)(?=\\n\\s*[A-Z_]+\\s*:|$)`, "is");
    const m = raw.match(re);
    return m ? m[1].trim() : fallback;
  };
  const plant = extract("PLANT", "Unknown plant");
  const healthRaw = extract("HEALTH_STATUS", "").toUpperCase();
  let disease = extract("SUSPECTED_DISEASE", "None observed");
  const symptoms = extract("VISIBLE_SYMPTOMS", "No obvious disease symptoms observed");
  const explanation = extract("EXPLANATION", raw.trim());
  const nextSteps = extract(
    "NEXT_STEPS",
    "Monitor the plant and consult a local agricultural specialist if symptoms spread."
  );

  let statusLabel = "Suspected Issue (AI Visual Suspicion)";
  if (
    healthRaw.includes("HEALTHY") ||
    healthRaw.includes("NO_SYMPTOMS") ||
    ["none", "none observed", "healthy", "n/a", "no disease"].includes(disease.toLowerCase())
  ) {
    statusLabel = "No Obvious Disease Symptoms Identified";
    disease = "None — no obvious disease symptoms identified";
  } else if (healthRaw.includes("UNCLEAR")) {
    statusLabel = "Unclear — clearer photo recommended";
  }

  return { plant, statusLabel, disease, symptoms, explanation, nextSteps };
}

async function runAnalysis() {
  clearError();
  if (!currentDataUri) {
    showError("Please upload or capture a plant image first.");
    return;
  }

  el("emptyState").classList.add("hidden");
  el("validationRejected").classList.add("hidden");
  el("diagnosisPanel").classList.add("hidden");
  el("loadingBox").classList.remove("hidden");
  el("loadingTitle").textContent = "Step 1/2: Validating plant image…";
  el("loadingDetail").textContent = "Checking that the image clearly shows a plant.";
  el("analyzeBtn").disabled = true;
  el("speakBtn").disabled = true;

  const t0 = performance.now();
  try {
    const valRaw = await callVlm(currentDataUri, VALIDATION_PROMPT, 120);
    const val = parseValidation(valRaw);

    if (val.classification !== "PLANT") {
      el("loadingBox").classList.add("hidden");
      el("validationRejected").classList.remove("hidden");
      if (val.classification === "NOT_PLANT") {
        el("rejectedTitle").textContent = "Non-plant image rejected";
        el("rejectedMessage").textContent =
          "This image does not appear to contain a plant. Please scan or upload a plant image.";
      } else {
        el("rejectedTitle").textContent = "Unclear image";
        el("rejectedMessage").textContent =
          "The image is too unclear or low-quality for reliable analysis. Please capture or upload a clearer, well-lit photograph of the plant.";
      }
      el("rejectedObservation").textContent = "Model observation: " + val.observation;
      lastSpokenSummary = el("rejectedMessage").textContent;
      el("speakBtn").disabled = !("speechSynthesis" in window);
      return;
    }

    el("loadingTitle").textContent = "Step 2/2: Analyzing plant health…";
    el("loadingDetail").textContent = `Generating diagnosis in ${getSelectedLanguage().name}…`;

    const lang = getSelectedLanguage();
    const diagRaw = await callVlm(currentDataUri, buildDiagnosisPrompt(lang), 320);
    const diag = parseDiagnosis(diagRaw);
    const elapsed = ((performance.now() - t0) / 1000).toFixed(1);

    el("resPlant").textContent = diag.plant;
    el("resStatus").textContent = diag.statusLabel;
    el("resDisease").textContent = diag.disease;
    el("resSymptoms").textContent = diag.symptoms;
    el("resExplanation").textContent = diag.explanation;
    el("resNextSteps").textContent = diag.nextSteps;
    el("resDisclaimer").textContent =
      "Note: This result is an AI-generated visual suspicion from an offline model, not a confirmed laboratory or agronomic diagnosis.";
    el("resTiming").textContent = `Local offline inference completed in ${elapsed}s`;

    el("loadingBox").classList.add("hidden");
    el("diagnosisPanel").classList.remove("hidden");

    lastSpokenSummary = `${diag.plant}. Status: ${diag.statusLabel}. Suspected disease: ${diag.disease}. Visible symptoms: ${diag.symptoms}. ${diag.explanation}. Next steps: ${diag.nextSteps}`;
    el("speakBtn").disabled = !("speechSynthesis" in window);
  } catch (err) {
    el("loadingBox").classList.add("hidden");
    showError(err.message);
  } finally {
    el("analyzeBtn").disabled = false;
  }
}

el("analyzeBtn").addEventListener("click", runAnalysis);

el("speakBtn").addEventListener("click", () => {
  if (!("speechSynthesis" in window) || !lastSpokenSummary) return;
  window.speechSynthesis.cancel();
  const utter = new SpeechSynthesisUtterance(lastSpokenSummary);
  const lang = getSelectedLanguage();
  utter.lang = lang.bcp47;
  const voices = window.speechSynthesis.getVoices();
  const match = voices.find((v) => v.lang.toLowerCase().startsWith(lang.code));
  if (match) {
    utter.voice = match;
  } else if (lang.code !== "en") {
    showVoiceStatus(`No local OS voice installed for ${lang.name}; using default system voice.`);
  }
  utter.onstart = () => { el("stopSpeakBtn").disabled = false; };
  utter.onend = () => { el("stopSpeakBtn").disabled = true; };
  window.speechSynthesis.speak(utter);
});

el("stopSpeakBtn").addEventListener("click", () => {
  if ("speechSynthesis" in window) window.speechSynthesis.cancel();
  el("stopSpeakBtn").disabled = true;
});

el("voiceCmdBtn").addEventListener("click", () => {
  const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
  if (!SR) {
    showVoiceStatus("Voice recognition is not supported by this browser.");
    return;
  }
  const rec = new SR();
  rec.lang = getSelectedLanguage().bcp47;
  rec.interimResults = false;
  rec.maxAlternatives = 1;
  showVoiceStatus("Listening… say 'analyze', 'read result', or 'open camera'.");

  rec.onresult = (event) => {
    const transcript = event.results[0][0].transcript.toLowerCase();
    showVoiceStatus(`Heard: "${transcript}"`);
    if (transcript.includes("analyze") || transcript.includes("scan") || transcript.includes("diagnose")) {
      runAnalysis();
    } else if (transcript.includes("read") || transcript.includes("speak")) {
      el("speakBtn").click();
    } else if (transcript.includes("camera")) {
      el("cameraBtn").click();
    }
  };
  rec.onerror = (event) => {
    if (event.error === "network" || event.error === "service-not-allowed") {
      showVoiceStatus(
        "Browser speech recognition requires an internet connection in this browser and is unavailable offline."
      );
    } else {
      showVoiceStatus("Voice recognition error: " + event.error);
    }
  };
  rec.start();
});

initLanguages();
checkServerHealth();
setInterval(checkServerHealth, 10000);
