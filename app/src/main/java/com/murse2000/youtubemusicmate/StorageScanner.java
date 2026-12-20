package com.murse2000.youtubemusicmate;

import android.content.ContentResolver;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 저장공간 분석: 전체 용량, 추정 음질별 분포, 용량 큰 곡, 128k로 줄일 만한 고비트레이트 곡.
 */
final class StorageScanner {
    static final int HIGH_BITRATE_KBPS = 160;

    private StorageScanner() { }

    private static final class Entry {
        final AudioLibrary.Song song;
        final long bytes;
        final int kbps;
        Entry(AudioLibrary.Song song, long bytes, int kbps) {
            this.song = song;
            this.bytes = bytes;
            this.kbps = kbps;
        }
    }

    static JSONObject scan(Context context, AudioLibrary library) {
        ContentResolver resolver = context.getContentResolver();
        List<AudioLibrary.Song> songs = library.snapshot();
        long totalBytes = 0;
        long[] bucketBytes = new long[4];
        int[] bucketCounts = new int[4];
        long unknownBytes = 0;
        int unknownCount = 0;
        long highBytes = 0;
        int highCount = 0;
        List<String> highIds = new ArrayList<>();
        List<Entry> entries = new ArrayList<>();
        for (AudioLibrary.Song song : songs) {
            long bytes = sizeOf(resolver, song.uri());
            int kbps = song.duration() > 0 ? (int) Math.round(bytes * 8.0 / song.duration()) : 0;
            totalBytes += bytes;
            entries.add(new Entry(song, bytes, kbps));
            if (kbps <= 0 || bytes <= 0) {
                unknownCount++;
                unknownBytes += bytes;
            } else if (kbps <= 145) {
                bucketCounts[0]++; bucketBytes[0] += bytes;
            } else if (kbps <= 215) {
                bucketCounts[1]++; bucketBytes[1] += bytes;
            } else if (kbps <= 290) {
                bucketCounts[2]++; bucketBytes[2] += bytes;
            } else {
                bucketCounts[3]++; bucketBytes[3] += bytes;
            }
            if (kbps >= HIGH_BITRATE_KBPS) {
                highCount++;
                highBytes += bytes;
                highIds.add(song.id());
            }
        }
        entries.sort(Comparator.comparingLong((Entry e) -> e.bytes).reversed());
        try {
            JSONArray buckets = new JSONArray();
            String[] names = {"128k 이하", "192k대", "256k대", "320k 이상"};
            for (int i = 0; i < names.length; i++) {
                buckets.put(new JSONObject().put("name", names[i])
                        .put("count", bucketCounts[i]).put("bytes", bucketBytes[i]));
            }
            if (unknownCount > 0) {
                buckets.put(new JSONObject().put("name", "알 수 없음")
                        .put("count", unknownCount).put("bytes", unknownBytes));
            }
            JSONArray large = new JSONArray();
            for (int i = 0; i < Math.min(8, entries.size()); i++) {
                Entry entry = entries.get(i);
                large.put(new JSONObject().put("id", entry.song.id())
                        .put("title", entry.song.title()).put("artist", entry.song.artist())
                        .put("bytes", entry.bytes).put("kbps", entry.kbps));
            }
            JSONArray high = new JSONArray();
            for (String id : highIds) high.put(id);
            return new JSONObject().put("scanned", true).put("scanning", false)
                    .put("totalSongs", songs.size()).put("totalBytes", totalBytes)
                    .put("buckets", buckets).put("large", large)
                    .put("highCount", highCount).put("highBytes", highBytes)
                    .put("highIds", high);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static long sizeOf(ContentResolver resolver, Uri uri) {
        try (ParcelFileDescriptor descriptor = resolver.openFileDescriptor(uri, "r")) {
            if (descriptor != null) {
                long size = descriptor.getStatSize();
                if (size > 0) return size;
            }
        } catch (Exception ignored) {
        }
        try (AssetFileDescriptor descriptor = resolver.openAssetFileDescriptor(uri, "r")) {
            if (descriptor != null && descriptor.getLength() > 0) return descriptor.getLength();
        } catch (IOException | RuntimeException ignored) {
        }
        return 0;
    }
}
