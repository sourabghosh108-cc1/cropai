package com.cropai.app;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DiagnosisSpec {

    public static final String MSG_NON_PLANT =
            "This image does not appear to contain a plant. Please scan or upload a plant image.";
    public static final String MSG_UNCLEAR =
            "The image is too unclear or low-quality for reliable analysis. Please capture or upload a clearer, well-lit photograph of the plant.";
    public static final String MSG_DISCLAIMER =
            "Note: This result is an AI-generated visual suspicion from an offline on-device model, not a confirmed laboratory or agronomic diagnosis. Confidence score: Not technically supported.";

    public static final String VALIDATION_PROMPT =
            "Classify this image into one of: NOT_PLANT, UNCLEAR, PLANT. First state what you see in one sentence, then write Classification: <CATEGORY>.";

    public static String buildDiagnosisPrompt(LanguageOption lang) {
        return "You are a cautious agricultural plant-health assistant. Analyze ONLY what is visibly present in this plant image.\n"
                + "Rules:\n"
                + "1. Never invent or guess a disease, symptom, or treatment if none are clearly visible.\n"
                + "2. If the plant looks healthy or has no obvious disease symptoms, state that no obvious disease symptoms were identified.\n"
                + "3. Clearly frame any disease name as a visual suspicion, not a confirmed lab diagnosis.\n"
                + "4. Respond in " + lang.name + " (" + lang.code + ") for the values, but keep the exact uppercase field labels on the left.\n\n"
                + "Respond using these exact field labels:\n"
                + "PLANT: <plant or crop name, or Unknown plant>\n"
                + "HEALTH_STATUS: <HEALTHY_NO_SYMPTOMS or SUSPECTED_DISEASE or UNCLEAR>\n"
                + "SUSPECTED_DISEASE: <suspected disease name, or None observed>\n"
                + "VISIBLE_SYMPTOMS: <list of visible symptoms, or No obvious disease symptoms observed>\n"
                + "EXPLANATION: <brief explanation of what is visible in the image>\n"
                + "NEXT_STEPS: <practical, safe next steps for the grower>";
    }

    public static final class LanguageOption {
        public final String code;
        public final String name;
        public final String nativeLabel;

        public LanguageOption(String code, String name, String nativeLabel) {
            this.code = code;
            this.name = name;
            this.nativeLabel = nativeLabel;
        }

        @Override
        public String toString() {
            return nativeLabel + " (" + name + ")";
        }
    }

    public static final List<LanguageOption> SUPPORTED_LANGUAGES = Arrays.asList(
            new LanguageOption("en", "English", "English"),
            new LanguageOption("hi", "Hindi", "हिन्दी"),
            new LanguageOption("bn", "Bengali", "বাংলা"),
            new LanguageOption("es", "Spanish", "Español"),
            new LanguageOption("fr", "French", "Français"),
            new LanguageOption("pt", "Portuguese", "Português"),
            new LanguageOption("ar", "Arabic", "العربية"),
            new LanguageOption("sw", "Swahili", "Kiswahili"),
            new LanguageOption("ta", "Tamil", "தமிழ்"),
            new LanguageOption("te", "Telugu", "తెలుగు"),
            new LanguageOption("mr", "Marathi", "मराठी")
    );

    public static int findDefaultLanguageIndex() {
        String deviceLang = Locale.getDefault().getLanguage().toLowerCase(Locale.ROOT);
        for (int i = 0; i < SUPPORTED_LANGUAGES.size(); i++) {
            if (SUPPORTED_LANGUAGES.get(i).code.equals(deviceLang)) {
                return i;
            }
        }
        return 0;
    }

    public static final class ValidationResult {
        public final String classification; // PLANT | NOT_PLANT | UNCLEAR
        public final String observation;

        public ValidationResult(String classification, String observation) {
            this.classification = classification;
            this.observation = observation;
        }
    }

    public static final class DiagnosisResult {
        public final String plant;
        public final String statusLabel;
        public final String suspectedDisease;
        public final String visibleSymptoms;
        public final String explanation;
        public final String nextSteps;

        public DiagnosisResult(
                String plant,
                String statusLabel,
                String suspectedDisease,
                String visibleSymptoms,
                String explanation,
                String nextSteps) {
            this.plant = plant;
            this.statusLabel = statusLabel;
            this.suspectedDisease = suspectedDisease;
            this.visibleSymptoms = visibleSymptoms;
            this.explanation = explanation;
            this.nextSteps = nextSteps;
        }
    }

    public static ValidationResult parseValidation(String raw) {
        String safe = raw == null ? "" : raw.trim();
        String upper = safe.toUpperCase(Locale.ROOT);
        String classification = "UNCLEAR";
        Matcher m = Pattern.compile("CLASSIFICATION\\s*:\\s*(NOT_PLANT|PLANT|UNCLEAR)").matcher(upper);
        if (m.find()) {
            classification = m.group(1);
        } else if (upper.contains("NOT_PLANT") || upper.contains("NOT A PLANT")) {
            classification = "NOT_PLANT";
        } else if (upper.contains("UNCLEAR")) {
            classification = "UNCLEAR";
        } else if (upper.contains("PLANT")) {
            classification = "PLANT";
        }

        Matcher obs = Pattern.compile("OBSERVATION\\s*:\\s*(.+)", Pattern.CASE_INSENSITIVE).matcher(safe);
        String observation = obs.find() ? obs.group(1).trim() : safe;
        return new ValidationResult(classification, observation);
    }

    public static DiagnosisResult parseDiagnosis(String raw) {
        String safe = raw == null ? "" : raw.trim();
        String plant = extractField(safe, "PLANT", "Unknown plant");
        String healthRaw = extractField(safe, "HEALTH_STATUS", "").toUpperCase(Locale.ROOT);
        String disease = extractField(safe, "SUSPECTED_DISEASE", "None observed");
        String symptoms = extractField(safe, "VISIBLE_SYMPTOMS", "No obvious disease symptoms observed");
        String explanation = extractField(safe, "EXPLANATION", safe);
        String nextSteps = extractField(
                safe,
                "NEXT_STEPS",
                "Monitor the plant closely and consult a local agricultural specialist if symptoms spread."
        );

        String diseaseLower = disease.toLowerCase(Locale.ROOT);
        String statusLabel = "Suspected Issue (AI Visual Suspicion)";
        if (healthRaw.contains("HEALTHY")
                || healthRaw.contains("NO_SYMPTOMS")
                || diseaseLower.equals("none")
                || diseaseLower.equals("none observed")
                || diseaseLower.equals("healthy")
                || diseaseLower.equals("n/a")
                || diseaseLower.equals("no disease")) {
            statusLabel = "No Obvious Disease Symptoms Identified";
            disease = "None — no obvious disease symptoms identified";
        } else if (healthRaw.contains("UNCLEAR")) {
            statusLabel = "Unclear — clearer photo recommended";
        }

        return new DiagnosisResult(plant, statusLabel, disease, symptoms, explanation, nextSteps);
    }

    private static String extractField(String text, String label, String fallback) {
        Pattern p = Pattern.compile(
                "(?:^|\\n)\\s*" + label + "\\s*:\\s*(.+?)(?=\\n\\s*[A-Z_]+\\s*:|$)",
                Pattern.CASE_INSENSITIVE | Pattern.DOTALL
        );
        Matcher m = p.matcher(text);
        return m.find() ? m.group(1).trim() : fallback;
    }

    private DiagnosisSpec() {}
}
