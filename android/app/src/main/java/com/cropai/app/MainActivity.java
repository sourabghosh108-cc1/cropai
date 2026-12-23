package com.cropai.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final int REQ_CAMERA_PERM = 101;
    private static final int REQ_AUDIO_PERM = 102;
    private static final int REQ_CAMERA_SCAN = 201;
    private static final int REQ_PICK_IMAGE = 202;

    private LocalLlamaRuntime runtime;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private TextView txtRuntimeStatus;
    private TextView txtBanner;
    private TextView txtLoading;
    private TextView txtResultTitle;
    private TextView txtPlant;
    private TextView txtDisease;
    private TextView txtSymptoms;
    private TextView txtExplanation;
    private TextView txtNextSteps;
    private TextView txtDisclaimer;
    private ImageView imgPreview;
    private LinearLayout layoutLoading;
    private LinearLayout layoutResult;
    private Spinner spinnerLanguage;
    private Button btnSpeak;

    private TextToSpeech tts;
    private boolean ttsReady = false;
    private SpeechRecognizer speechRecognizer;
    private String lastSpokenSummary = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        txtRuntimeStatus = findViewById(R.id.txtRuntimeStatus);
        txtBanner = findViewById(R.id.txtBanner);
        txtLoading = findViewById(R.id.txtLoading);
        txtResultTitle = findViewById(R.id.txtResultTitle);
        txtPlant = findViewById(R.id.txtPlant);
        txtDisease = findViewById(R.id.txtDisease);
        txtSymptoms = findViewById(R.id.txtSymptoms);
        txtExplanation = findViewById(R.id.txtExplanation);
        txtNextSteps = findViewById(R.id.txtNextSteps);
        txtDisclaimer = findViewById(R.id.txtDisclaimer);
        imgPreview = findViewById(R.id.imgPreview);
        layoutLoading = findViewById(R.id.layoutLoading);
        layoutResult = findViewById(R.id.layoutResult);
        spinnerLanguage = findViewById(R.id.spinnerLanguage);
        btnSpeak = findViewById(R.id.btnSpeak);

        Button btnScanPlant = findViewById(R.id.btnScanPlant);
        Button btnUploadImage = findViewById(R.id.btnUploadImage);
        Button btnVoiceInput = findViewById(R.id.btnVoiceInput);

        ArrayAdapter<DiagnosisSpec.LanguageOption> langAdapter = new ArrayAdapter<>(
                this,
                android.R.layout.simple_spinner_item,
                DiagnosisSpec.SUPPORTED_LANGUAGES
        );
        langAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerLanguage.setAdapter(langAdapter);
        spinnerLanguage.setSelection(DiagnosisSpec.findDefaultLanguageIndex());

        btnScanPlant.setOnClickListener(v -> onScanPlantClicked());
        btnUploadImage.setOnClickListener(v -> openImagePicker());
        btnVoiceInput.setOnClickListener(v -> onVoiceCommandClicked());
        btnSpeak.setOnClickListener(v -> speakLastResult());

        initTts();
        runtime = new LocalLlamaRuntime(this);
        warmUpRuntime();
    }

    private void warmUpRuntime() {
        executor.execute(() -> {
            try {
                runtime.startIfNeeded(msg -> runOnUiThread(() -> txtRuntimeStatus.setText(msg)));
            } catch (Exception e) {
                runOnUiThread(() -> {
                    txtRuntimeStatus.setText("Offline engine error");
                    showBanner("Failed to initialize on-device model: " + e.getMessage());
                });
            }
        });
    }

    private void initTts() {
        tts = new TextToSpeech(this, status -> {
            ttsReady = (status == TextToSpeech.SUCCESS);
        });
    }

    private void onScanPlantClicked() {
        hideBanner();
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA_PERM);
            return;
        }
        startActivityForResult(new Intent(this, CameraScanActivity.class), REQ_CAMERA_SCAN);
    }

    private void openImagePicker() {
        hideBanner();
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        startActivityForResult(intent, REQ_PICK_IMAGE);
    }

    private void onVoiceCommandClicked() {
        hideBanner();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO_PERM);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showBanner("No speech recognition service is available on this device.");
            return;
        }
        if (speechRecognizer == null) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
        }
        DiagnosisSpec.LanguageOption lang = getSelectedLanguage();
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang.code);
        intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);

        speechRecognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) {
                showBanner("Listening offline… say 'scan', 'upload', or 'read'.");
            }
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rmsdB) {}
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() {}
            @Override public void onError(int error) {
                showBanner("Offline voice recognition unavailable or failed (code " + error
                        + "). Ensure an offline speech pack is installed on this phone.");
            }
            @Override public void onResults(Bundle results) {
                ArrayList<String> matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (matches != null && !matches.isEmpty()) {
                    String cmd = matches.get(0).toLowerCase(Locale.ROOT);
                    showBanner("Heard: \"" + cmd + "\"");
                    if (cmd.contains("scan") || cmd.contains("camera")) {
                        onScanPlantClicked();
                    } else if (cmd.contains("upload") || cmd.contains("pick")) {
                        openImagePicker();
                    } else if (cmd.contains("read") || cmd.contains("speak")) {
                        speakLastResult();
                    }
                }
            }
            @Override public void onPartialResults(Bundle partialResults) {}
            @Override public void onEvent(int eventType, Bundle params) {}
        });
        speechRecognizer.startListening(intent);
    }

    private void speakLastResult() {
        if (!ttsReady || lastSpokenSummary.isEmpty()) {
            showBanner("Text-to-speech is not ready or there is no diagnosis to read.");
            return;
        }
        DiagnosisSpec.LanguageOption lang = getSelectedLanguage();
        Locale locale = Locale.forLanguageTag(lang.code);
        int avail = tts.isLanguageAvailable(locale);
        if (avail == TextToSpeech.LANG_MISSING_DATA || avail == TextToSpeech.LANG_NOT_SUPPORTED) {
            showBanner("Offline TTS voice data for " + lang.name + " is not installed on this phone; using default voice.");
        } else {
            tts.setLanguage(locale);
        }
        tts.speak(lastSpokenSummary, TextToSpeech.QUEUE_FLUSH, null, "crop_diag");
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CAMERA_PERM) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                onScanPlantClicked();
            } else {
                showBanner("Camera permission was denied. You can still use 'Upload Image' to analyze a plant photo.");
            }
        } else if (requestCode == REQ_AUDIO_PERM) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                onVoiceCommandClicked();
            } else {
                showBanner("Microphone permission was denied.");
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;

        if (requestCode == REQ_CAMERA_SCAN) {
            String path = data.getStringExtra(CameraScanActivity.EXTRA_IMAGE_PATH);
            if (path != null) {
                analyzeImageFile(new File(path));
            }
        } else if (requestCode == REQ_PICK_IMAGE) {
            Uri uri = data.getData();
            if (uri != null) {
                analyzeImageUri(uri);
            }
        }
    }

    private void analyzeImageFile(File file) {
        runAnalysisTask(() -> ImagePreprocessor.fromFile(file));
    }

    private void analyzeImageUri(Uri uri) {
        runAnalysisTask(() -> ImagePreprocessor.fromUri(getContentResolver(), uri));
    }

    private interface ImageLoader {
        ImagePreprocessor.PreparedImage load() throws Exception;
    }

    private void runAnalysisTask(ImageLoader loader) {
        hideBanner();
        layoutResult.setVisibility(View.GONE);
        layoutLoading.setVisibility(View.VISIBLE);
        txtLoading.setText("Preparing image and checking on-device model…");
        DiagnosisSpec.LanguageOption lang = getSelectedLanguage();

        executor.execute(() -> {
            try {
                ImagePreprocessor.PreparedImage img = loader.load();
                runOnUiThread(() -> {
                    imgPreview.setImageBitmap(img.previewBitmap);
                    imgPreview.setVisibility(View.VISIBLE);
                    txtLoading.setText("Step 1/2: Validating plant image on device…");
                });

                runtime.startIfNeeded(msg -> runOnUiThread(() -> txtRuntimeStatus.setText(msg)));

                String valRaw = runtime.chatWithImage(img.dataUri, DiagnosisSpec.VALIDATION_PROMPT, 120);
                DiagnosisSpec.ValidationResult val = DiagnosisSpec.parseValidation(valRaw);

                if (!"PLANT".equals(val.classification)) {
                    String msg = "NOT_PLANT".equals(val.classification)
                            ? DiagnosisSpec.MSG_NON_PLANT
                            : DiagnosisSpec.MSG_UNCLEAR;
                    runOnUiThread(() -> {
                        layoutLoading.setVisibility(View.GONE);
                        layoutResult.setVisibility(View.VISIBLE);
                        txtResultTitle.setText("NOT_PLANT".equals(val.classification)
                                ? "Non-plant image rejected"
                                : "Unclear image");
                        txtPlant.setText(msg);
                        txtDisease.setText("");
                        txtSymptoms.setText("Model observation: " + val.observation);
                        txtExplanation.setText("");
                        txtNextSteps.setText("");
                        txtDisclaimer.setText(DiagnosisSpec.MSG_DISCLAIMER);
                        lastSpokenSummary = msg;
                    });
                    return;
                }

                runOnUiThread(() -> txtLoading.setText("Step 2/2: Analyzing plant health in " + lang.name + "…"));
                String diagRaw = runtime.chatWithImage(
                        img.dataUri,
                        DiagnosisSpec.buildDiagnosisPrompt(lang),
                        320
                );
                DiagnosisSpec.DiagnosisResult diag = DiagnosisSpec.parseDiagnosis(diagRaw);

                runOnUiThread(() -> {
                    layoutLoading.setVisibility(View.GONE);
                    layoutResult.setVisibility(View.VISIBLE);
                    txtResultTitle.setText("Diagnosis Result");
                    txtPlant.setText("Plant: " + diag.plant + "\nStatus: " + diag.statusLabel);
                    txtDisease.setText("Suspected Disease (AI Suspicion): " + diag.suspectedDisease);
                    txtSymptoms.setText("Visible Symptoms: " + diag.visibleSymptoms);
                    txtExplanation.setText("Explanation: " + diag.explanation);
                    txtNextSteps.setText("Next Steps: " + diag.nextSteps);
                    txtDisclaimer.setText(DiagnosisSpec.MSG_DISCLAIMER);
                    lastSpokenSummary = diag.plant + ". " + diag.statusLabel + ". "
                            + diag.suspectedDisease + ". " + diag.visibleSymptoms + ". "
                            + diag.explanation + ". " + diag.nextSteps;
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    layoutLoading.setVisibility(View.GONE);
                    showBanner("Analysis error: " + e.getMessage());
                });
            }
        });
    }

    private DiagnosisSpec.LanguageOption getSelectedLanguage() {
        int idx = spinnerLanguage.getSelectedItemPosition();
        if (idx >= 0 && idx < DiagnosisSpec.SUPPORTED_LANGUAGES.size()) {
            return DiagnosisSpec.SUPPORTED_LANGUAGES.get(idx);
        }
        return DiagnosisSpec.SUPPORTED_LANGUAGES.get(0);
    }

    private void showBanner(String msg) {
        txtBanner.setText(msg);
        txtBanner.setVisibility(View.VISIBLE);
    }

    private void hideBanner() {
        txtBanner.setVisibility(View.GONE);
    }

    @Override
    protected void onDestroy() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        if (speechRecognizer != null) {
            speechRecognizer.destroy();
        }
        if (runtime != null) {
            runtime.shutdown();
        }
        executor.shutdownNow();
        super.onDestroy();
    }
}
