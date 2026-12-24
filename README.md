# Crop Disease AI (PC + Native Android)

Offline plant-health and crop-disease analysis powered by **SmolVLM-500M-Instruct** (`Q8_0` GGUF + multimodal projector). Both the Windows localhost browser app and the native Java Android app run **100% offline** with no cloud AI, no external image APIs, and no remote translation.

---

## 1. Repository Structure

```text
cropai/
├── README.md                              # Project overview, download & usage guide
├── start_pc.ps1                           # Windows launcher for http://127.0.0.1:5001
├── .gitattributes                         # Git LFS tracking for models, APK, and native binaries
│
├── web/                                   # Windows localhost browser UI (served by llama-server)
│   ├── index.html                         # Upload, camera capture, preview, diagnosis & voice UI
│   ├── styles.css                         # Offline styling (no external CDNs)
│   └── app.js                             # Two-stage VLM validation + diagnosis + Web Speech
│
├── src/                                   # Shared diagnosis specification & Python helpers
│   ├── diagnosis/
│   │   ├── diagnosis_spec.json            # Shared prompts, validation rules, languages & messages
│   │   └── parser.py                      # Validation & diagnosis response parser
│   ├── inference/
│   │   └── llama_client.py                # Local HTTP client for 127.0.0.1:5001
│   └── preprocessing/
│       └── image_prep.py                  # Image format check, 1024px resize & base64 encoding
│
├── models/                                # Existing VLM & multimodal projector (Git LFS)
│   ├── vlm/SmolVLM-500M-Instruct-Q8_0.gguf
│   └── projector/mmproj-SmolVLM-500M-Instruct-Q8_0.gguf
│
├── runtime/                               # Local inference runtimes (Git LFS)
│   ├── android/
│   │   ├── llama-android-arm64.tar.gz     # Original Android ARM64 archive
│   │   └── llama-b13665/                  # Extracted ARM64 llama.cpp binaries & .so libraries
│   └── koboldcpp/
│       └── koboldcpp-nocuda.exe
│
├── android/                               # Native Java-only Android project (no Kotlin, no JNI)
│   ├── build.gradle / settings.gradle / gradle.properties
│   └── app/
│       ├── build.gradle                   # Bundles ../../models & arm64-v8a libs into APK
│       └── src/main/
│           ├── AndroidManifest.xml
│           ├── java/com/cropai/app/
│           │   ├── MainActivity.java      # Scan Plant, Upload, Voice, TTS, Language, Diagnosis UI
│           │   ├── CameraScanActivity.java# Native Camera2 live preview & JPEG capture
│           │   ├── LocalLlamaRuntime.java # Extracts models & runs libllama_server.so on loopback
│           │   ├── ImagePreprocessor.java # Bitmap decoding, 1024px downscale & JPEG encoding
│           │   └── DiagnosisSpec.java     # Shared prompts, parsers & language list
│           ├── jniLibs/arm64-v8a/         # Bundled ARM64 llama-server & .so dependencies
│           └── res/                       # Layouts, styles, strings & loopback network config
│
├── dist/                                  # Ready-to-use deliverables
│   ├── CropAI-android-debug.apk           # Installable offline ARM64 APK (~605 MB, Git LFS)
│   └── CropAI-android-source.zip          # Android Java source & Gradle build package
│
├── tests/
│   └── test_pc_pipeline.py                # PC server, preprocessing, parser & non-plant tests
│
└── docs/
    └── README.md                          # Architecture & test summary notes
```

---

## 2. How to Download Everything (Git + Git LFS)

Because the repository includes large binaries (`.gguf` models, `.apk`, `.so`, `.exe`, `.tar.gz`, `.jar`) tracked with **Git LFS**, you must have Git LFS installed so you download the actual binary files instead of small pointer files.

### Prerequisites
- [Git](https://git-scm.com/)
- [Git LFS](https://git-lfs.com/)

### Clone & Download All Files

```powershell
git lfs install
git clone https://github.com/sourabghosh108-cc1/cropai.git
cd cropai
git lfs pull
```

> **Note:** If you already cloned the repo without Git LFS, run `git lfs install` and `git lfs pull` inside the `cropai` folder to fetch the `.gguf` models, `CropAI-android-debug.apk`, and ARM64 `.so` libraries.

---

## 3. Using the Windows PC Application

### Prerequisites
- Windows `llama.cpp` installed (`llama-server` available in `PATH` or installed via WinGet `ggml.llamacpp`).

### Start the Localhost Server

From the repository root:

```powershell
.\start_pc.ps1
```

Or run `llama-server` directly:

```powershell
llama-server `
  --model ".\models\vlm\SmolVLM-500M-Instruct-Q8_0.gguf" `
  --mmproj ".\models\projector\mmproj-SmolVLM-500M-Instruct-Q8_0.gguf" `
  --no-mmproj-offload `
  --host 127.0.0.1 `
  --port 5001 `
  --path ".\web"
```

Then open **`http://127.0.0.1:5001`** in your browser.

### PC Features
- **Upload Image / Camera Capture:** Supports JPG, JPEG, PNG, WEBP, and BMP (downscaled client-side to `1024px` max).
- **Plant-Only Validation:** Rejects non-plant images (`NOT_PLANT`) and asks for clearer photos when `UNCLEAR`.
- **Diagnosis Output:** Shows identified plant, health status, suspected disease (framed as AI visual suspicion), visible symptoms, explanation, next steps, and disclaimer.
- **Language & Voice:** Auto-detects browser language; supports Web Speech `speechSynthesis` (uses local OS voices) and `SpeechRecognition` (reports clearly if offline browser speech recognition is unavailable).

### Run PC Tests

With the server running on `http://127.0.0.1:5001`:

```powershell
python tests\test_pc_pipeline.py
```

---

## 4. Using the Native Android Application

### Option A: Install Prebuilt APK Directly
1. Ensure you have an **ARM64 (`arm64-v8a`)** Android device (Android 8.0 / API 26+).
2. Transfer `dist\CropAI-android-debug.apk` to your phone (or install via ADB):
   ```powershell
   adb install -r .\dist\CropAI-android-debug.apk
   ```
3. Open **Crop Disease AI**.
   - On **first launch**, the app extracts the bundled `SmolVLM-500M-Instruct-Q8_0.gguf` and `mmproj-SmolVLM-500M-Instruct-Q8_0.gguf` from APK assets into internal app storage and starts the local ARM64 inference engine on `127.0.0.1`.
   - No PC connection or internet connection is required after installation.
4. Tap **Scan Plant** (camera) or **Upload Image** (gallery/files) to analyze a plant photo.
5. Use **Voice Command** (offline speech recognition where supported by device speech packs) and **Read Aloud** (local Android `TextToSpeech`).

### Option B: Rebuild the APK from Source
1. Ensure `android/local.properties` points to your Android SDK (`sdk.dir=...`).
2. Ensure `models/` and `android/app/src/main/jniLibs/arm64-v8a/` are populated (via `git lfs pull`).
3. Build with Gradle:
   ```powershell
   cd android
   gradle assembleDebug --no-daemon
   ```
   Output APK: `android\app\build\outputs\apk\debug\app-debug.apk`.

---

## 5. Offline Limitations & Notes

- **PC Voice Input:** Chromium/Edge `SpeechRecognition` typically requires an internet connection; the UI catches `network` errors and informs you when offline.
- **Android Voice & TTS:** Offline voice recognition (`EXTRA_PREFER_OFFLINE`) and spoken output depend on offline language packs installed on your Android device.
- **Multilingual Output:** Non-English responses are requested directly from `SmolVLM-500M-Instruct-Q8_0` without online translation; English is the strongest supported language for this 500M model.
- **Confidence Scores:** `llama-server` chat completions do not expose calibrated disease classification probabilities, so confidence percentages are not fabricated.
