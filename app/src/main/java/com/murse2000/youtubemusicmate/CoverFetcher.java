package com.murse2000.youtubemusicmate;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * 누락된 앨범아트를 iTunes Search API에서 찾아 640px JPEG로 준비한다.
 */
final class CoverFetcher {
    private CoverFetcher() { }

    static byte[] prepare(Context context, Uri uri) {
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16 * 1024];
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (out.size() + count > 10 * 1024 * 1024) return null;
                out.write(buffer, 0, count);
            }
            return prepareBytes(out.toByteArray());
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static byte[] prepareBytes(byte[] original) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(original, 0, original.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            int sample = 1;
            while (bounds.outWidth / (sample * 2) >= 1280 && bounds.outHeight / (sample * 2) >= 1280) sample *= 2;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            Bitmap decoded = BitmapFactory.decodeByteArray(original, 0, original.length, options);
            if (decoded == null) return null;
            int size = Math.min(decoded.getWidth(), decoded.getHeight());
            int left = (decoded.getWidth() - size) / 2;
            int top = (decoded.getHeight() - size) / 2;
            Bitmap square = Bitmap.createBitmap(decoded, left, top, size, size);
            Bitmap scaled = Bitmap.createScaledBitmap(square, 640, 640, true);
            if (scaled != square) square.recycle();
            if (decoded != scaled && decoded != square) decoded.recycle();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            scaled.compress(Bitmap.CompressFormat.JPEG, 88, out);
            scaled.recycle();
            return out.toByteArray();
        } catch (RuntimeException e) {
            return null;
        }
    }

    static byte[] fetch(String title, String artist, String album) {
        String[] terms = {
                ((artist == null ? "" : artist) + " " + (title == null ? "" : title)).trim(),
                ((artist == null ? "" : artist) + " " + (album == null ? "" : album)).trim()
        };
        for (String term : terms) {
            if (term.isEmpty()) continue;
            try {
                byte[] image = fetchForTerm(term);
                if (image != null) return image;
            } catch (Exception ignored) { }
        }
        return null;
    }

    private static byte[] fetchForTerm(String term) throws Exception {
        String query = URLEncoder.encode(term, StandardCharsets.UTF_8.name());
        HttpURLConnection connection = (HttpURLConnection) new URL(
                "https://itunes.apple.com/search?entity=song&limit=1&term=" + query).openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(10000);
        connection.setRequestProperty("Accept", "application/json");
        try {
            if (connection.getResponseCode() != 200) return null;
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            try (InputStream in = connection.getInputStream()) {
                byte[] chunk = new byte[8192];
                int read;
                while ((read = in.read(chunk)) != -1) {
                    buffer.write(chunk, 0, read);
                    if (buffer.size() > 1024 * 1024) return null;
                }
            }
            JSONObject root = new JSONObject(buffer.toString(StandardCharsets.UTF_8.name()));
            JSONArray results = root.optJSONArray("results");
            if (results == null || results.length() == 0) return null;
            String art = results.optJSONObject(0) == null ? "" : results.optJSONObject(0).optString("artworkUrl100", "");
            if (art.isEmpty()) return null;
            String large = art.replace("100x100bb", "600x600bb").replace("100x100", "600x600");
            HttpURLConnection image = (HttpURLConnection) new URL(large).openConnection();
            image.setConnectTimeout(8000);
            image.setReadTimeout(12000);
            try {
                if (image.getResponseCode() != 200) return null;
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                try (InputStream in = image.getInputStream()) {
                    byte[] chunk = new byte[16 * 1024];
                    int read;
                    while ((read = in.read(chunk)) != -1) {
                        out.write(chunk, 0, read);
                        if (out.size() > 8 * 1024 * 1024) return null;
                    }
                }
                return prepareBytes(out.toByteArray());
            } finally {
                image.disconnect();
            }
        } finally {
            connection.disconnect();
        }
    }
}
