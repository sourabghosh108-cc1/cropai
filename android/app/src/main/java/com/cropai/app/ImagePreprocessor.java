package com.cropai.app;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

public final class ImagePreprocessor {

    private static final int MAX_DIM = 1024;
    private static final int JPEG_QUALITY = 88;

    public static final class PreparedImage {
        public final Bitmap previewBitmap;
        public final String dataUri;

        public PreparedImage(Bitmap previewBitmap, String dataUri) {
            this.previewBitmap = previewBitmap;
            this.dataUri = dataUri;
        }
    }

    public static PreparedImage fromUri(ContentResolver resolver, Uri uri) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream is = resolver.openInputStream(uri)) {
            if (is == null) throw new IOException("Could not open selected image.");
            BitmapFactory.decodeStream(is, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("Unsupported or corrupted image file.");
        }

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, MAX_DIM);
        Bitmap decoded;
        try (InputStream is = resolver.openInputStream(uri)) {
            if (is == null) throw new IOException("Could not read selected image.");
            decoded = BitmapFactory.decodeStream(is, null, opts);
        }
        if (decoded == null) {
            throw new IOException("Unsupported or corrupted image file.");
        }
        return encodeBitmap(decoded);
    }

    public static PreparedImage fromFile(File file) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream is = new FileInputStream(file)) {
            BitmapFactory.decodeStream(is, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("Captured image is corrupted or empty.");
        }

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, MAX_DIM);
        Bitmap decoded;
        try (InputStream is = new FileInputStream(file)) {
            decoded = BitmapFactory.decodeStream(is, null, opts);
        }
        if (decoded == null) {
            throw new IOException("Could not decode captured image.");
        }
        return encodeBitmap(decoded);
    }

    private static PreparedImage encodeBitmap(Bitmap src) {
        int w = src.getWidth();
        int h = src.getHeight();
        Bitmap scaled = src;
        if (Math.max(w, h) > MAX_DIM) {
            float scale = (float) MAX_DIM / (float) Math.max(w, h);
            int nw = Math.max(1, Math.round(w * scale));
            int nh = Math.max(1, Math.round(h * scale));
            scaled = Bitmap.createScaledBitmap(src, nw, nh, true);
        }
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, baos);
        String b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
        return new PreparedImage(scaled, "data:image/jpeg;base64," + b64);
    }

    private static int calculateInSampleSize(int width, int height, int maxDim) {
        int inSampleSize = 1;
        while ((width / inSampleSize) > maxDim * 2 || (height / inSampleSize) > maxDim * 2) {
            inSampleSize *= 2;
        }
        return inSampleSize;
    }

    private ImagePreprocessor() {}
}
