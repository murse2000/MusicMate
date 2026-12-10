package com.murse2000.youtubemusicmate;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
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

    byte[] squareArtwork(AudioLibrary.Song song) {
        String key = "square:" + song.id();
        byte[] cached = artwork.get(key);
        if (cached != null) return cached;
        byte[] original = artwork(song);
        Bitmap source = BitmapFactory.decodeByteArray(original, 0, original.length);
        if (source == null) return new byte[0];
        try {
            int size = Math.min(source.getWidth(), source.getHeight());
            if (source.getWidth() == source.getHeight() && size <= 640) return original;
            int width = Math.min(size, 640);
            int left = (source.getWidth() - size) / 2;
            int top = (source.getHeight() - size) / 2;
            Bitmap square = Bitmap.createBitmap(width, width, Bitmap.Config.ARGB_8888);
            try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                new Canvas(square).drawBitmap(source, new Rect(left, top, left + size, top + size), new Rect(0, 0, width, width),
                        new Paint(Paint.FILTER_BITMAP_FLAG));
                square.compress(Bitmap.CompressFormat.JPEG, 87, output);
                byte[] result = output.toByteArray();
                artwork.put(key, result);
                return result;
            } catch (IOException e) {
                return original;
            } finally {
                square.recycle();
            }
        } finally {
            source.recycle();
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
