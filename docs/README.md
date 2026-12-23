# Crop Disease AI — PC & Native Android (Offline)

## 1. Architecture Overview

- **Existing Models (unchanged):**
  - `models/vlm/SmolVLM-500M-Instruct-Q8_0.gguf`
  - `models/projector/mmproj-SmolVLM-500M-Instruct-Q8_0.gguf`
- **Shared Diagnosis Specification (`src/diagnosis/diagnosis_spec.json`):**
  - Two-stage pipeline:
    1. **Plant & quality validation** (`NOT_PLANT`, `UNCLEAR`, `PLANT`) — rejects non-plant photos with `"This image does not appear to contain a plant. Please scan or upload a plant image."`
    2. **Plant & disease analysis** — returns Plant, Health Status (`HEALTHY_NO_SYMPTOMS` or `SUSPECTED_DISEASE`), Visible Symptoms, Explanation, and Next Steps, clearly distinguishing observed signs from AI-generated suspicion.
  - Image preprocessing: max dimension `1024px`, JPEG quality `88`, RGB.
- **PC Application (`web/` + `start_pc.ps1`):**
  - Served directly by Windows `llama-server` on `http://127.0.0.1:5001` via `--path ".\web"`.
  - Uses `/health` and `/v1/chat/completions` on `127.0.0.1:5001`.
- **Native Android Application (`android/`):**
  - **100% Java** (no Kotlin, no custom C/C++ JNI layer, no WebView wrapper).
  - Bundles `SmolVLM-500M-Instruct-Q8_0.gguf` and `mmproj-SmolVLM-500M-Instruct-Q8_0.gguf` in APK `assets/` (referenced from `../../models` without duplicating files on disk).
  - Bundles the prebuilt ARM64 `llama-server` binary (packaged as `libllama_server.so`) and its required shared libraries from `runtime/android/llama-b13665/` in `jniLibs/arm64-v8a/` with `android:extractNativeLibs="true"`.
  - `LocalLlamaRuntime.java` extracts the models to internal app storage on first launch, starts `libllama_server.so` via `ProcessBuilder` bound to `127.0.0.1:<free_port>` with `LD_LIBRARY_PATH=nativeLibraryDir`, and queries it over loopback `HttpURLConnection`.

## 2. PC Startup Instructions

From `C:\Users\ACER\Desktop\CropAI`:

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

Then open `http://127.0.0.1:5001` in your browser.

## 3. Android Build & Installation

### Deliverables
- **Installable APK:** `dist/CropAI-android-debug.apk`
- **Source ZIP:** `dist/CropAI-android-source.zip`

### Install APK on an ARM64 Android device
```powershell
adb install -r .\dist\CropAI-android-debug.apk
```

### Rebuild from Source ZIP
1. Extract `CropAI-android-source.zip` into the project root (or ensure `../../models` and `../../runtime/android/llama-b13665` are present).
2. Copy the required `.so` files and `llama-server` (renamed to `libllama_server.so`) into `android/app/src/main/jniLibs/arm64-v8a/`.
3. Run:
   ```powershell
   cd android
   gradle assembleDebug --no-daemon
   ```

## 4. Offline Capability Limitations

- **PC Browser Voice Input:** Chromium/Edge's Web Speech `SpeechRecognition` API typically relies on cloud speech servers and will report an offline/unavailable message when there is no internet connection. `speechSynthesis` works offline using locally installed OS voices.
- **Android Voice & TTS:** Offline speech recognition (`EXTRA_PREFER_OFFLINE`) and `TextToSpeech` depend on offline language packs installed on the Android device. If missing, the app reports the limitation clearly.
- **Multilingual Output:** `SmolVLM-500M-Instruct-Q8_0.gguf` is a compact 500M model primarily trained on English; non-English outputs (Hindi, Bengali, etc.) are requested directly from the model without online translation and may have lower fluency than English.
- **Confidence Scores:** `llama-server` chat completions do not provide calibrated disease classification probabilities; therefore confidence scores are not fabricated.

## 5. Testing Summary

- **PC Tests (`tests/test_pc_pipeline.py`):**
  - Verified `http://127.0.0.1:5001/` serves `web/index.html` and `app.js` (HTTP 200) and `/health` returns `{"status":"ok"}`.
  - Verified corrupted/unsupported image rejection.
  - Verified multimodal `SmolVLM-500M` non-plant image rejection (`NOT_PLANT`).
  - Verified diagnosis parser for `SUSPECTED_DISEASE` and `HEALTHY_NO_SYMPTOMS`.
- **Android Build:**
  - Verified `gradle assembleDebug` succeeds cleanly and packages `assets/vlm/SmolVLM-500M-Instruct-Q8_0.gguf`, `assets/projector/mmproj-SmolVLM-500M-Instruct-Q8_0.gguf`, and all 14 ARM64 `.so` libraries in `lib/arm64-v8a/`.
  - Note: No physical ARM64 Android device was attached to `adb` during this session; on-device phone testing (`Scan Plant`, first-launch model extraction, and local ARM64 inference) should be run on the target Android phone after `adb install`.
