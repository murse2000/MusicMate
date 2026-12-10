package com.murse2000.youtubemusicmate;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

final class TrackDetails {
    private static final int MAX_TAG = 4 * 1024 * 1024;
    private final Context context;
    private final LruCache<String, byte[]> artwork = new LruCache<String, byte[]>(4 * 1024 * 1024) {
        @Override protected int sizeOf(String key, byte[] bytes) { return Math.max(bytes.length, 64); }
    };

    TrackDetails(Context context) { this.context = context; }

    byte[] artwork(AudioLibrary.Song song) {
        byte[] cached = artwork.get(song.id());
        if (cached != null) return cached;
        byte[] result = loadArtwork(song.uri());
        artwork.put(song.id(), result);
        return result;
    }

    // 배경 테마 팔레트: {위쪽 색, 아래쪽 색, 강조색}
    private static final java.util.Map<String, int[]> THEMES = themePalette();

    private static java.util.Map<String, int[]> themePalette() {
        java.util.Map<String, int[]> map = new java.util.HashMap<>();
        map.put("auto", new int[] { 0xFF56646E, 0xFF23282C, 0xFFFFB84D });
        map.put("black", new int[] { 0xFF33333A, 0xFF101013, 0xFFEDEDF2 });
        map.put("warm", new int[] { 0xFF8A6F52, 0xFF2E2119, 0xFFFFC98A });
        map.put("green", new int[] { 0xFF4A6D61, 0xFF1D2F28, 0xFFA8E6C5 });
        map.put("blue", new int[] { 0xFF3560A8, 0xFF14263F, 0xFF9CC4FF });
        map.put("red", new int[] { 0xFFA83A44, 0xFF38131A, 0xFFFFB3AB });
        map.put("lavender", new int[] { 0xFF7D68B8, 0xFF2C2347, 0xFFD6C9FF });
        map.put("mustard", new int[] { 0xFFB28C28, 0xFF45360E, 0xFFFFE08A });
        map.put("christmas", new int[] { 0xFF1D4A38, 0xFF0C241B, 0xFFFFD43B });
        return map;
    }

    private String aaTheme() {
        SharedPreferences prefs = context.getSharedPreferences("music", Context.MODE_PRIVATE);
        String theme = prefs.getString("aaTheme", "auto");
        return theme != null && THEMES.containsKey(theme) ? theme : "auto";
    }

    byte[] squareArtwork(AudioLibrary.Song song) {
        String theme = aaTheme();
        String key = "square:" + theme + ":" + song.id();
        byte[] cached = artwork.get(key);
        if (cached != null) return cached;
        byte[] result = brandedArtwork(song, theme);
        artwork.put(key, result);
        return result;
    }

    private byte[] brandedArtwork(AudioLibrary.Song song, String theme) {
        int[] palette = THEMES.get(theme);
        int size = 640;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        byte[] original = artwork(song);
        Bitmap source = original.length == 0 ? null : BitmapFactory.decodeByteArray(original, 0, original.length);
        try {
            if (source != null) {
                int crop = Math.min(source.getWidth(), source.getHeight());
                int left = (source.getWidth() - crop) / 2;
                int top = (source.getHeight() - crop) / 2;
                canvas.drawBitmap(source, new Rect(left, top, left + crop, top + crop),
                        new Rect(0, 0, size, size), new Paint(Paint.FILTER_BITMAP_FLAG));
                if (!theme.equals("auto")) {
                    Paint wash = new Paint();
                    wash.setShader(new LinearGradient(0, 0, 0, size,
                            withAlpha(palette[0], 110), withAlpha(palette[1], 70), Shader.TileMode.CLAMP));
                    canvas.drawRect(0, 0, size, size, wash);
                }
            } else {
                drawPosterBackground(canvas, palette, theme);
            }
            if (theme.equals("christmas")) drawChristmas(canvas, song);
            drawBottomGradient(canvas, size);
            if (!theme.equals("christmas")) {
                TextPaint brand = new TextPaint(Paint.ANTI_ALIAS_FLAG);
                brand.setColor(withAlpha(Color.WHITE, 215));
                brand.setTextSize(20f);
                brand.setLetterSpacing(0.3f);
                brand.setTypeface(Typeface.DEFAULT_BOLD);
                canvas.drawText("YOUTUBEMUSICMATE", 36, 58, brand);
            }
            drawTrackText(canvas, song, palette[2], size);
            try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                out.compress(Bitmap.CompressFormat.JPEG, 88, output);
                return output.toByteArray();
            } catch (IOException e) {
                return original;
            }
        } finally {
            out.recycle();
            if (source != null) source.recycle();
        }
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    private void drawPosterBackground(Canvas canvas, int[] palette, String theme) {
        int size = canvas.getWidth();
        Paint background = new Paint();
        background.setShader(new LinearGradient(0, 0, 0, size, palette[0], palette[1], Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, size, size, background);
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(5f);
        ring.setColor(withAlpha(Color.WHITE, 36));
        float centerX = size / 2f;
        float centerY = size * 0.42f;
        for (float radius : new float[] { 255f, 205f, 155f, 108f }) {
            canvas.drawCircle(centerX, centerY, radius, ring);
        }
        Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
        label.setColor(palette[2]);
        canvas.drawCircle(centerX, centerY, 84f, label);
        Paint hole = new Paint(Paint.ANTI_ALIAS_FLAG);
        hole.setColor(0xFF171310);
        canvas.drawCircle(centerX, centerY, 11f, hole);
    }

    private void drawChristmas(Canvas canvas, AudioLibrary.Song song) {
        int size = canvas.getWidth();
        java.util.Random random = new java.util.Random(song.id().hashCode());
        Paint snow = new Paint(Paint.ANTI_ALIAS_FLAG);
        snow.setColor(withAlpha(Color.WHITE, 225));
        for (int i = 0; i < 46; i++) {
            canvas.drawCircle(random.nextInt(size), random.nextInt(size), 2f + random.nextInt(4), snow);
        }
        int[] bulbColors = { 0xFFFF5A5A, 0xFFFFD43B, 0xFF7EE08A, 0xFF6DB9FF };
        Paint bulb = new Paint(Paint.ANTI_ALIAS_FLAG);
        bulb.setShadowLayer(12f, 0, 0, 0xFFFFE9A8);
        for (int swag = 0; swag < 2; swag++) {
            for (int i = 0; i <= 13; i++) {
                float x = swag * (size / 2f) + 18 + i * ((size / 2f - 36) / 13f);
                float y = 16 + (float) Math.sin(Math.PI * i / 13.0) * 30f;
                bulb.setColor(bulbColors[(i + swag) % bulbColors.length]);
                canvas.drawCircle(x, y + 8, 7f, bulb);
            }
        }
        bulb.setShadowLayer(0, 0, 0, 0);
    }

    private void drawBottomGradient(Canvas canvas, int size) {
        Paint gradient = new Paint();
        gradient.setShader(new LinearGradient(0, size * 0.55f, 0, size,
                withAlpha(Color.BLACK, 0), withAlpha(Color.BLACK, 205), Shader.TileMode.CLAMP));
        canvas.drawRect(0, size * 0.55f, size, size, gradient);
    }

    private void drawTrackText(Canvas canvas, AudioLibrary.Song song, int accent, int size) {
        TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        titlePaint.setColor(Color.WHITE);
        titlePaint.setTextSize(46f);
        titlePaint.setTypeface(Typeface.DEFAULT_BOLD);
        StaticLayout titleLayout = StaticLayout.Builder.obtain(song.title(), 0, song.title().length(),
                titlePaint, size - 72)
                .setMaxLines(2)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build();
        TextPaint artistPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        artistPaint.setColor(accent);
        artistPaint.setTextSize(31f);
        int artistBottom = size - 34;
        float titleBottom = artistBottom - artistPaint.getFontMetrics().bottom - 10;
        canvas.save();
        canvas.translate(36, titleBottom - titleLayout.getHeight());
        titleLayout.draw(canvas);
        canvas.restore();
        if (!song.artist().isEmpty()) {
            canvas.drawText(song.artist(), 36, artistBottom, artistPaint);
        }
    }

    private byte[] loadArtwork(Uri uri) {
        try (MediaMetadataRetriever tags = new MediaMetadataRetriever()) {
            tags.setDataSource(context, uri);
            byte[] image = tags.getEmbeddedPicture();
            if (image == null || image.length > MAX_TAG) return new byte[0];
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(image, 0, image.length, options);
            options.inSampleSize = 1;
            while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 1440) options.inSampleSize *= 2;
            options.inJustDecodeBounds = false;
            Bitmap bitmap = BitmapFactory.decodeByteArray(image, 0, image.length, options);
            if (bitmap == null) return new byte[0];
            try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 86, output);
                return output.toByteArray();
            } finally {
                bitmap.recycle();
            }
        } catch (IOException | RuntimeException e) {
            return new byte[0];
        }
    }

    String lyrics(Uri uri) {
        try (InputStream source = context.getContentResolver().openInputStream(uri)) {
            if (source == null) return "";
            DataInputStream input = new DataInputStream(source);
            byte[] header = new byte[10];
            input.readFully(header);
            int version = header[3] & 255;
            if (header[0] != 'I' || header[1] != 'D' || header[2] != '3' || version < 3 || version > 4) return "";
            int length = number(header, 6, true);
            if (length <= 0 || length > MAX_TAG) return "";
            byte[] tag = new byte[length];
            input.readFully(tag);
            boolean unsynchronized = (header[5] & 128) != 0;
            if (version == 3 && unsynchronized) tag = restore(tag, 0, tag.length);
            int start = 0;
            if ((header[5] & 64) != 0) {
                if (tag.length < 4) return "";
                int extendedSize = number(tag, 0, version == 4);
                if (extendedSize < 0 || extendedSize > tag.length) return "";
                start = extendedSize + (version == 3 ? 4 : 0);
            }
            for (int frame = start; frame <= tag.length - 10 && tag[frame] != 0;) {
                int size = number(tag, frame + 4, version == 4);
                int payload = frame + 10;
                if (size <= 0 || size > tag.length - payload) break;
                if (tag[frame] == 'U' && tag[frame + 1] == 'S' && tag[frame + 2] == 'L' && tag[frame + 3] == 'T') {
                    int format = tag[frame + 9] & 255;
                    if ((version == 3 && (format & 224) != 0) || (version == 4 && (format & 12) != 0)) {
                        frame = payload + size;
                        continue;
                    }
                    byte[] value = version == 4 && (unsynchronized || (format & 2) != 0)
                            ? restore(tag, payload, size) : Arrays.copyOfRange(tag, payload, payload + size);
                    int extra = version == 4 ? ((format & 64) != 0 ? 1 : 0) + ((format & 1) != 0 ? 4 : 0) : 0;
                    String text = decode(value, extra);
                    if (!text.isEmpty()) return text;
                }
                frame = payload + size;
            }
        } catch (IOException | RuntimeException ignored) { }
        return "";
    }

    private static String decode(byte[] frame, int start) {
        int description = start + 4;
        if (description >= frame.length) return "";
        int encoding = frame[start] & 255;
        Charset charset = switch (encoding) {
            case 0 -> StandardCharsets.ISO_8859_1;
            case 1 -> StandardCharsets.UTF_16;
            case 2 -> StandardCharsets.UTF_16BE;
            case 3 -> StandardCharsets.UTF_8;
            default -> null;
        };
        if (charset == null) return "";
        int width = encoding == 1 || encoding == 2 ? 2 : 1;
        int cursor = description;
        while (cursor <= frame.length - width) {
            if (frame[cursor] == 0 && (width == 1 || frame[cursor + 1] == 0)) break;
            cursor += width;
        }
        int text = cursor + width;
        if (text >= frame.length) return "";
        if (encoding == 1 && !hasBom(frame, text)
                && description + 1 < frame.length && frame[description] == (byte) 255 && frame[description + 1] == (byte) 254) {
            charset = StandardCharsets.UTF_16LE;
        }
        return new String(frame, text, frame.length - text, charset).replace("\0", "").trim();
    }

    private static boolean hasBom(byte[] bytes, int offset) {
        return offset + 1 < bytes.length && ((bytes[offset] == (byte) 254 && bytes[offset + 1] == (byte) 255)
                || (bytes[offset] == (byte) 255 && bytes[offset + 1] == (byte) 254));
    }

    private static int number(byte[] bytes, int index, boolean syncSafe) {
        int size = 0;
        for (int i = index; i < index + 4; i++) {
            int digit = bytes[i] & 255;
            if (syncSafe && digit >= 128) return -1;
            size = (size << (syncSafe ? 7 : 8)) | digit;
        }
        return size;
    }

    private static byte[] restore(byte[] bytes, int offset, int length) {
        byte[] result = new byte[length];
        int end = offset + length;
        int count = 0;
        for (int index = offset; index < end; index++) {
            result[count++] = bytes[index];
            if (bytes[index] == (byte) 255 && index + 1 < end && bytes[index + 1] == 0) index++;
        }
        return Arrays.copyOf(result, count);
    }
}
