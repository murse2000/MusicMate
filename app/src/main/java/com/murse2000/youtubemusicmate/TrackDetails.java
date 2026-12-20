package com.murse2000.youtubemusicmate;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import androidx.core.graphics.ColorUtils;
import android.graphics.Shader;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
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
    private static final java.util.List<java.lang.ref.WeakReference<TrackDetails>> ALL = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final Context context;
    private final LruCache<String, byte[]> artwork = new LruCache<String, byte[]>(4 * 1024 * 1024) {
        @Override protected int sizeOf(String key, byte[] bytes) { return Math.max(bytes.length, 64); }
    };

    TrackDetails(Context context) {
        this.context = context;
        ALL.add(new java.lang.ref.WeakReference<>(this));
    }

    static void invalidateSong(String id) {
        for (java.lang.ref.WeakReference<TrackDetails> ref : ALL) {
            TrackDetails details = ref.get();
            if (details == null) continue;
            for (String key : new java.util.ArrayList<>(details.artwork.snapshot().keySet())) {
                if (key.equals(id) || key.endsWith(":" + id)) details.artwork.remove(key);
            }
        }
    }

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
        map.put("auto", new int[] { 0xFFCC447E, 0xFF451A67, 0xFFFFB994 });
        map.put("black", new int[] { 0xFF323344, 0xFF07080D, 0xFFBEC1D3 });
        map.put("warm", new int[] { 0xFFCB743E, 0xFF582930, 0xFFFFCC82 });
        map.put("green", new int[] { 0xFF139F83, 0xFF053D44, 0xFF91F3BC });
        map.put("blue", new int[] { 0xFF2378EF, 0xFF10267F, 0xFF72DFFF });
        map.put("red", new int[] { 0xFFEF394F, 0xFF7E0A36, 0xFFFF9C73 });
        map.put("lavender", new int[] { 0xFF9772ED, 0xFF512893, 0xFFFFB1F1 });
        map.put("mustard", new int[] { 0xFFE9A618, 0xFF874311, 0xFFFFEB81 });
        map.put("christmas", new int[] { 0xFF148454, 0xFF063829, 0xFFFFD43B });
        return map;
    }

    private String aaTheme() {
        SharedPreferences prefs = context.getSharedPreferences("music", Context.MODE_PRIVATE);
        String theme = prefs.getString("aaTheme", "auto");
        return theme != null && THEMES.containsKey(theme) ? theme : "auto";
    }

    private String bgEffect() {
        SharedPreferences prefs = context.getSharedPreferences("music", Context.MODE_PRIVATE);
        String effect = prefs.getString("bgEffect", "none");
        return effect != null && EFFECTS.contains(effect) ? effect : "none";
    }

    private static final java.util.Set<String> EFFECTS = new java.util.HashSet<>(
            java.util.Arrays.asList("none", "snow", "rain", "galaxy", "petals", "fireflies",
                    "bubbles", "aurora", "sparkles", "leaves", "confetti"));

    byte[] squareArtwork(AudioLibrary.Song song) {
        return squareArtwork(song, aaTheme(), bgEffect(), 0);
    }

    byte[] squareArtwork(AudioLibrary.Song song, String theme, String effect, int frame) {
        String resolvedTheme = theme != null && THEMES.containsKey(theme) ? theme : aaTheme();
        String resolvedEffect = effect != null && EFFECTS.contains(effect) ? effect : bgEffect();
        String key = "square:" + resolvedTheme + ":" + resolvedEffect + ":" + frame + ":" + song.id();
        byte[] cached = artwork.get(key);
        if (cached != null) return cached;
        byte[] result = brandedArtwork(song, resolvedTheme, resolvedEffect, frame);
        artwork.put(key, result);
        return result;
    }

    // Favor a recurring, chromatic hue over white bars, black margins and isolated bright pixels.
    private static int[] coverPalette(Bitmap source) {
        int[] fallback = THEMES.get("auto");
        if (source == null) return fallback;
        float[] votes = new float[24];
        float[] hsv = new float[3];
        int best = 0;
        for (int row = 0; row < 24; row++) {
            for (int col = 0; col < 24; col++) {
                Color.colorToHSV(source.getPixel((2 * col + 1) * source.getWidth() / 48,
                        (2 * row + 1) * source.getHeight() / 48), hsv);
                if (hsv[1] < .15f || hsv[2] < .18f) continue;
                int bucket = Math.round(hsv[0] / 15) % votes.length;
                votes[bucket] += hsv[1] * hsv[2];
                if (votes[bucket] > votes[best]) best = bucket;
            }
        }
        if (votes[best] < 4) return fallback;
        float hue = best * 15f;
        return new int[] { Color.HSVToColor(new float[]{hue, .74f, .91f}),
                Color.HSVToColor(new float[]{(hue + 24) % 360, .88f, .43f}),
                Color.HSVToColor(new float[]{(hue + 334) % 360, .45f, 1f}) };
    }

    private byte[] brandedArtwork(AudioLibrary.Song song, String theme, String effect, int frame) {
        byte[] original = artwork(song);
        Bitmap source = original.length == 0 ? null : BitmapFactory.decodeByteArray(original, 0, original.length);
        int[] palette = "auto".equals(theme) ? coverPalette(source) : THEMES.get(theme);
        Bitmap out = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            // Android Auto owns the full playback surface. Supply a strong perimeter for hosts
            // that blur the artwork, while keeping the photograph and its typography intact.
            Paint field = new Paint(Paint.DITHER_FLAG);
            field.setShader(new LinearGradient(80, 0, 525, 640, palette[0], palette[1], Shader.TileMode.CLAMP));
            canvas.drawPaint(field);
            field.setShader(new RadialGradient(65, 65, 490, withAlpha(palette[2], 153),
                    withAlpha(palette[0], 0), Shader.TileMode.CLAMP));
            canvas.drawPaint(field);
            field.setShader(new RadialGradient(610, 560, 430, withAlpha(palette[0], 173),
                    withAlpha(palette[0], 0), Shader.TileMode.CLAMP));
            canvas.drawPaint(field);
            drawEffect(canvas, song, effect, frame);
            if (source == null) drawRecord(canvas, palette);
            else drawSleeve(canvas, source);
            if ("christmas".equals(theme)) drawGarland(canvas);
            out.compress(Bitmap.CompressFormat.JPEG, 93, output);
            return output.toByteArray();
        } catch (IOException e) {
            return original;
        } finally {
            out.recycle();
            if (source != null) source.recycle();
        }
    }

    private static int withAlpha(int color, int alpha) {
        return ColorUtils.setAlphaComponent(color, alpha);
    }

    private static void drawSleeve(Canvas canvas, Bitmap cover) {
        float ratio = (float) cover.getWidth() / cover.getHeight();
        float extent = Math.max(ratio, 1 / ratio) > 1.25f ? 288 : 250;
        float x = extent * Math.min(1, ratio);
        float y = extent * Math.min(1, 1 / ratio);
        RectF bounds = new RectF(320 - x, 320 - y, 320 + x, 320 + y);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        paint.setColor(0x44000000);
        paint.setShadowLayer(32, 0, 15, 0x99000000);
        canvas.drawRoundRect(bounds, 27, 27, paint);
        paint.clearShadowLayer();
        paint.setColor(Color.WHITE);
        Path clip = new Path();
        clip.addRoundRect(bounds, 27, 27, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clip);
        canvas.drawBitmap(cover, null, bounds, paint);
        canvas.restore();
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(0x51FFFFFF);
        paint.setStrokeWidth(2);
        canvas.drawPath(clip, paint);
    }

    private static void drawRecord(Canvas canvas, int[] palette) {
        Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
        disc.setShadowLayer(30, 0, 13, 0x99000000);
        canvas.drawCircle(320, 320, 235, disc);
        disc.clearShadowLayer();
        int shine = ColorUtils.blendARGB(0xFF191722, palette[2], .31f);
        int dark = 0xFF12111B;
        disc.setShader(new SweepGradient(320, 320,
                new int[] {dark, shine, dark, dark, shine, dark, dark}, null));
        canvas.drawCircle(320, 320, 235, disc);
        disc.setShader(null);
        disc.setStyle(Paint.Style.STROKE);
        disc.setStrokeWidth(2);
        disc.setColor(0x20FFFFFF);
        for (int r = 96; r < 233; r += 7) canvas.drawCircle(320, 320, r, disc);
        disc.setStyle(Paint.Style.FILL);
        disc.setColor(palette[2]);
        canvas.drawCircle(320, 320, 83, disc);
        disc.setColor(palette[0]);
        canvas.drawCircle(320, 320, 32, disc);
        disc.setColor(dark);
        canvas.drawCircle(320, 320, 12, disc);
    }

    private void drawEffect(Canvas canvas, AudioLibrary.Song song, String effect, int frame) {
        int size = canvas.getWidth();
        java.util.Random random = new java.util.Random(song.id().hashCode() * 31L + effect.hashCode());
        switch (effect) {
            case "snow": {
                Paint snow = new Paint(Paint.ANTI_ALIAS_FLAG);
                snow.setColor(withAlpha(Color.WHITE, 225));
                for (int i = 0; i < 46; i++) {
                    float x = random.nextInt(size);
                    float y = wrap(random.nextInt(size) + frame * (7f + (i % 5) * 2f), size);
                    float sway = (float) Math.sin(frame * 0.4 + i * 1.7) * 6f;
                    canvas.drawCircle(x + sway, y, 2f + random.nextInt(4), snow);
                }
                break;
            }
            case "rain": {
                Paint rain = new Paint(Paint.ANTI_ALIAS_FLAG);
                rain.setStrokeWidth(2f);
                rain.setColor(withAlpha(0xFFCFE8FF, 150));
                for (int i = 0; i < 90; i++) {
                    float x = wrap(random.nextInt(size) - frame * 5f, size);
                    float y = wrap(random.nextInt(size) + frame * 52f, size + 40) - 20f;
                    float length = 12f + random.nextInt(14);
                    canvas.drawLine(x, y, x - 4f, y + length, rain);
                }
                break;
            }
            case "galaxy": {
                canvas.save();
                canvas.translate(size / 2f, size / 2f);
                canvas.rotate(-24f);
                Paint band = new Paint();
                band.setShader(new LinearGradient(-size, 0, size, 0,
                        new int[] { withAlpha(Color.WHITE, 0), withAlpha(Color.WHITE, 70), withAlpha(Color.WHITE, 0) },
                        new float[] { 0f, 0.5f, 1f }, Shader.TileMode.CLAMP));
                canvas.drawRect(-size, -90f, size, 90f, band);
                canvas.restore();
                Paint star = new Paint(Paint.ANTI_ALIAS_FLAG);
                for (int i = 0; i < 130; i++) {
                    float x;
                    float y;
                    if (i < 85) {
                        float t = random.nextFloat();
                        x = t * size;
                        y = size * (0.62f - 0.42f * t) + (float) (random.nextGaussian() * 30);
                    } else {
                        x = random.nextInt(size);
                        y = random.nextInt(size);
                    }
                    int alpha = (int) (165 + (Math.sin(frame * 1.2 + i * 1.7) + 1) / 2 * 90);
                    star.setColor(withAlpha(Color.WHITE, alpha));
                    canvas.drawCircle(x, y, 1.2f + random.nextFloat() * 2.2f, star);
                }
                break;
            }
            case "petals": {
                Paint petal = new Paint(Paint.ANTI_ALIAS_FLAG);
                petal.setColor(withAlpha(0xFFFFC7D6, 215));
                for (int i = 0; i < 26; i++) {
                    float x = random.nextInt(size) + (float) Math.sin(frame * 0.5 + i * 1.3) * 10f;
                    float y = wrap(random.nextInt(size) + frame * 11f, size + 24) - 12f;
                    float w = 10f + random.nextInt(10);
                    float h = w * 0.62f;
                    int rot = random.nextInt(360) + frame * 7;
                    canvas.save();
                    canvas.translate(x, y);
                    canvas.rotate(rot);
                    canvas.drawOval(-w / 2f, -h / 2f, w / 2f, h / 2f, petal);
                    canvas.restore();
                }
                break;
            }
            case "fireflies": {
                Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
                glow.setColor(0xFFE8FF9A);
                glow.setShadowLayer(12f, 0, 0, 0xFFD8FF7A);
                for (int i = 0; i < 22; i++) {
                    float x = random.nextInt(size) + (float) Math.sin(frame * 0.6 + i * 2.0) * 20f;
                    float y = random.nextInt(size) + (float) Math.cos(frame * 0.45 + i * 1.4) * 16f;
                    float pulse = 0.85f + (float) Math.sin(frame * 0.8 + i * 1.1) * 0.3f;
                    glow.setAlpha((int) (140 + (Math.sin(frame * 0.9 + i * 2.3) + 1) / 2 * 115));
                    canvas.drawCircle(x, y, (2.5f + random.nextFloat() * 1.8f) * pulse, glow);
                }
                break;
            }
            case "bubbles": {
                Paint bubble = new Paint(Paint.ANTI_ALIAS_FLAG);
                bubble.setStyle(Paint.Style.STROKE);
                bubble.setStrokeWidth(2f);
                Paint highlight = new Paint(Paint.ANTI_ALIAS_FLAG);
                highlight.setColor(withAlpha(Color.WHITE, 200));
                for (int i = 0; i < 26; i++) {
                    float x = random.nextInt(size);
                    float y = wrap(random.nextInt(size) - frame * 9f, size + 48) - 24f;
                    float r = 6f + random.nextFloat() * 15f;
                    bubble.setColor(withAlpha(Color.WHITE, 120 + random.nextInt(90)));
                    canvas.drawCircle(x, y, r, bubble);
                    canvas.drawCircle(x - r * 0.35f, y - r * 0.35f, r * 0.22f, highlight);
                }
                break;
            }
            case "aurora": {
                float[][] bands = { { 0.30f, 0xFF7CFFB2, 95 }, { 0.48f, 0xFF4DD0E1, 80 }, { 0.64f, 0xFFB388FF, 70 } };
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                paint.setMaskFilter(new BlurMaskFilter(28f, BlurMaskFilter.Blur.NORMAL));
                for (int b = 0; b < bands.length; b++) {
                    float[] band = bands[b];
                    float drift = (float) Math.sin(frame * 0.3 + b * 1.6) * 36f;
                    float glow = 0.75f + (float) Math.sin(frame * 0.4 + b * 1.3) * 0.25f;
                    canvas.save();
                    canvas.translate(size / 2f + drift, size * band[0]);
                    canvas.rotate(-16f);
                    paint.setShader(new LinearGradient(-size, 0, size, 0,
                            new int[] { withAlpha((int) band[1], 0), withAlpha((int) band[1], (int) (band[2] * glow)),
                                    withAlpha((int) band[1], 0) },
                            new float[] { 0f, 0.5f, 1f }, Shader.TileMode.CLAMP));
                    canvas.drawOval(-size * 0.75f, -62f, size * 0.75f, 62f, paint);
                    canvas.restore();
                }
                paint.setMaskFilter(null);
                break;
            }
            case "sparkles": {
                Paint star = new Paint(Paint.ANTI_ALIAS_FLAG);
                star.setColor(withAlpha(Color.WHITE, 230));
                for (int i = 0; i < 20; i++) {
                    float x = random.nextInt(size);
                    float y = random.nextInt(size);
                    float baseR = 7f + random.nextFloat() * 11f;
                    float tw = (float) Math.abs(Math.sin(frame * 0.9 + i * 1.9));
                    float r = baseR * (0.55f + tw * 0.65f);
                    canvas.save();
                    canvas.translate(x, y);
                    canvas.rotate(random.nextInt(90) + frame * 4);
                    Path path = new Path();
                    path.moveTo(0, -r);
                    path.lineTo(r * 0.28f, -r * 0.28f);
                    path.lineTo(r, 0);
                    path.lineTo(r * 0.28f, r * 0.28f);
                    path.lineTo(0, r);
                    path.lineTo(-r * 0.28f, r * 0.28f);
                    path.lineTo(-r, 0);
                    path.lineTo(-r * 0.28f, -r * 0.28f);
                    path.close();
                    star.setAlpha((int) (110 + tw * 145));
                    canvas.drawPath(path, star);
                    canvas.restore();
                }
                Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
                dot.setColor(withAlpha(Color.WHITE, 210));
                for (int i = 0; i < 40; i++) {
                    canvas.drawCircle(random.nextInt(size), random.nextInt(size), 1.2f + random.nextFloat() * 1.8f, dot);
                }
                break;
            }
            case "leaves": {
                int[] leafColors = { 0xFFE08A3C, 0xFFC75B39, 0xFFA86A2C, 0xFFD9A441, 0xFF9C4A2F };
                Paint leaf = new Paint(Paint.ANTI_ALIAS_FLAG);
                Paint vein = new Paint(Paint.ANTI_ALIAS_FLAG);
                vein.setStrokeWidth(1.6f);
                vein.setColor(withAlpha(0xFF5A3418, 170));
                for (int i = 0; i < 26; i++) {
                    float x = random.nextInt(size) + (float) Math.sin(frame * 0.55 + i) * 16f;
                    float y = wrap(random.nextInt(size) + frame * 12f, size + 28) - 14f;
                    float w = 13f + random.nextInt(13);
                    float h = w * 0.6f;
                    leaf.setColor(withAlpha(leafColors[random.nextInt(leafColors.length)], 220));
                    int rot = random.nextInt(360) + frame * 6;
                    canvas.save();
                    canvas.translate(x, y);
                    canvas.rotate(rot);
                    canvas.drawOval(-w / 2f, -h / 2f, w / 2f, h / 2f, leaf);
                    canvas.drawLine(-w / 2f, 0, w / 2f, 0, vein);
                    canvas.restore();
                }
                break;
            }
            case "confetti": {
                int[] colors = { 0xFFFF5A8A, 0xFFFFD43B, 0xFF4DD0E1, 0xFF8A7CFF, 0xFFFF7A45, 0xFF7EE08A };
                Paint confetti = new Paint(Paint.ANTI_ALIAS_FLAG);
                for (int i = 0; i < 60; i++) {
                    float x = random.nextInt(size) + (float) Math.sin(frame * 0.7 + i) * 8f;
                    float y = wrap(random.nextInt(size) + frame * 24f, size + 32) - 16f;
                    confetti.setColor(withAlpha(colors[random.nextInt(colors.length)], 210));
                    int rot = random.nextInt(360) + frame * 10;
                    canvas.save();
                    canvas.translate(x, y);
                    canvas.rotate(rot);
                    if (i % 3 == 0) {
                        canvas.drawCircle(0, 0, 4f, confetti);
                    } else {
                        float w = 8f + random.nextInt(9);
                        canvas.drawRect(-w / 2f, -2.5f, w / 2f, 2.5f, confetti);
                    }
                    canvas.restore();
                }
                break;
            }
            default:
                break;
        }
    }

    private static float wrap(float value, int span) {
        float result = value % span;
        return result < 0 ? result + span : result;
    }

    private void drawGarland(Canvas canvas) {
        int size = canvas.getWidth();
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
