package com.cropai.app;

import android.content.Context;
import android.content.res.AssetManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class LocalLlamaRuntime {

    private static final String ASSET_VLM = "vlm/SmolVLM-500M-Instruct-Q8_0.gguf";
    private static final String ASSET_MMPROJ = "projector/mmproj-SmolVLM-500M-Instruct-Q8_0.gguf";

    private final Context appContext;
    private Process serverProcess;
    private int port = -1;
    private volatile boolean ready = false;

    public interface StatusListener {
        void onStatus(String message);
    }

    public LocalLlamaRuntime(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public boolean isReady() {
        return ready && serverProcess != null && serverProcess.isAlive();
    }

    public synchronized void startIfNeeded(StatusListener listener) throws IOException {
        if (isReady()) return;

        File modelsDir = new File(appContext.getFilesDir(), "models");
        File vlmFile = new File(modelsDir, "SmolVLM-500M-Instruct-Q8_0.gguf");
        File mmprojFile = new File(modelsDir, "mmproj-SmolVLM-500M-Instruct-Q8_0.gguf");

        if (!modelsDir.exists() && !modelsDir.mkdirs()) {
            throw new IOException("Failed to create internal models directory.");
        }

        if (!vlmFile.exists() || vlmFile.length() < 100_000_000L) {
            if (listener != null) listener.onStatus("Extracting offline vision model (first launch only)…");
            copyAsset(ASSET_VLM, vlmFile);
        }
        if (!mmprojFile.exists() || mmprojFile.length() < 50_000_000L) {
            if (listener != null) listener.onStatus("Extracting multimodal projector (first launch only)…");
            copyAsset(ASSET_MMPROJ, mmprojFile);
        }

        String nativeLibDir = appContext.getApplicationInfo().nativeLibraryDir;
        File serverBin = new File(nativeLibDir, "libllama_server.so");
        if (!serverBin.exists()) {
            throw new IOException("Bundled ARM64 runtime binary missing: " + serverBin.getAbsolutePath());
        }

        port = findFreePort();
        if (listener != null) listener.onStatus("Starting on-device inference engine…");

        int threads = Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors()));
        ProcessBuilder pb = new ProcessBuilder(Arrays.asList(
                serverBin.getAbsolutePath(),
                "--model", vlmFile.getAbsolutePath(),
                "--mmproj", mmprojFile.getAbsolutePath(),
                "--no-mmproj-offload",
                "--host", "127.0.0.1",
                "--port", String.valueOf(port),
                "--threads", String.valueOf(threads),
                "--ctx-size", "4096",
                "--no-webui"
        ));
        pb.environment().put("LD_LIBRARY_PATH", nativeLibDir);
        pb.redirectErrorStream(true);
        serverProcess = pb.start();

        // Drain stdout/stderr so the process buffer never blocks
        Thread drainThread = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(serverProcess.getInputStream(), StandardCharsets.UTF_8))) {
                while (br.readLine() != null) {
                    // discard or log internally
                }
            } catch (IOException ignored) {
            }
        }, "llama-log-drain");
        drainThread.setDaemon(true);
        drainThread.start();

        waitForHealth(45_000L);
        ready = true;
        if (listener != null) listener.onStatus("Offline on-device model ready");
    }

    public String chatWithImage(String dataUri, String prompt, int maxTokens) throws Exception {
        if (!isReady()) {
            throw new IllegalStateException("On-device inference engine is not ready.");
        }
        JSONObject imageUrl = new JSONObject().put("url", dataUri);
        JSONArray content = new JSONArray()
                .put(new JSONObject().put("type", "image_url").put("image_url", imageUrl))
                .put(new JSONObject().put("type", "text").put("text", prompt));
        JSONArray messages = new JSONArray()
                .put(new JSONObject().put("role", "user").put("content", content));
        JSONObject payload = new JSONObject()
                .put("model", "smolvlm")
                .put("temperature", 0.1)
                .put("max_tokens", maxTokens)
                .put("messages", messages);

        URL url = new URL("http://127.0.0.1:" + port + "/v1/chat/completions");
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(10_000);
        conn.setReadTimeout(120_000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");

        byte[] bytes = payload.toString().getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(bytes);
        }

        int code = conn.getResponseCode();
        InputStream stream = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
        String responseBody = readAll(stream);
        conn.disconnect();

        if (code < 200 || code >= 300) {
            throw new IOException("Local inference failed (" + code + "): " + responseBody);
        }

        JSONObject root = new JSONObject(responseBody);
        return root.getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content");
    }

    public synchronized void shutdown() {
        ready = false;
        if (serverProcess != null) {
            serverProcess.destroy();
            serverProcess = null;
        }
    }

    private void waitForHealth(long timeoutMs) throws IOException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (serverProcess != null && !serverProcess.isAlive()) {
                throw new IOException("On-device llama-server exited unexpectedly (code "
                        + serverProcess.exitValue() + ").");
            }
            try {
                URL url = new URL("http://127.0.0.1:" + port + "/health");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(1500);
                conn.setReadTimeout(1500);
                int code = conn.getResponseCode();
                String body = readAll(code == 200 ? conn.getInputStream() : conn.getErrorStream());
                conn.disconnect();
                if (code == 200 && body.contains("ok")) {
                    return;
                }
            } catch (IOException ignored) {
            }
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while waiting for local model.");
            }
        }
        throw new IOException("Timed out waiting for on-device inference engine to load.");
    }

    private void copyAsset(String assetPath, File destFile) throws IOException {
        AssetManager am = appContext.getAssets();
        File tmp = new File(destFile.getAbsolutePath() + ".tmp");
        try (InputStream in = am.open(assetPath);
             OutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[1024 * 1024];
            int len;
            while ((len = in.read(buf)) > 0) {
                out.write(buf, 0, len);
            }
        }
        if (destFile.exists() && !destFile.delete()) {
            throw new IOException("Could not replace existing model file: " + destFile);
        }
        if (!tmp.renameTo(destFile)) {
            throw new IOException("Failed to finalize model file: " + destFile);
        }
    }

    private static int findFreePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static String readAll(InputStream is) throws IOException {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
        }
        return sb.toString();
    }
}
