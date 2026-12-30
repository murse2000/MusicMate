package com.murse2000.youtubemusicmate;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaMetadataRetriever;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Keep file I/O off the media session thread. User corrections never modify the MP3. */
final class VoiceTags {
    record Tag(int year, String genre, String mood) {}
    private static final Tag EMPTY = new Tag(0, "", "");
    private static final Pattern YEAR = Pattern.compile("(?<!\\d)((?:19|20)\\d{2})");
    private final Context context;
    private final SharedPreferences cache, edits;
    private final Map<String, Tag> tags = new ConcurrentHashMap<>();
    private final AtomicBoolean pending = new AtomicBoolean();
    private volatile boolean scanning;

    VoiceTags(Context context) {
        this.context = context;
        cache = context.getSharedPreferences("voice_metadata", Context.MODE_PRIVATE);
        edits = context.getSharedPreferences("voice_tags", Context.MODE_PRIVATE);
    }

    void refresh(AudioLibrary library, Executor worker) {
        if (!pending.compareAndSet(false, true)) return;
        worker.execute(() -> {
            scanning = true;
            pending.set(false);
            try {
                var songs = library.snapshot();
                Set<String> live = new HashSet<>();
                var batch = cache.edit();
                int writes = 0;
                for (var song : songs) {
                    live.add(song.id());
                    String key = song.uri() + "|" + song.addedAt() + "|" + song.duration();
                    JSONArray row = decode(cache.getString(song.id(), ""));
                    if (key.equals(row.optString(0))) {
                        tags.put(song.id(), new Tag(row.optInt(1), row.optString(2), ""));
                        continue;
                    }
                    Tag tag = read(song);
                    tags.put(song.id(), tag == null ? EMPTY : tag);
                    if (tag == null) continue; // Retry inaccessible files on the next scan.
                    batch.putString(song.id(), new JSONArray().put(key).put(tag.year()).put(tag.genre()).toString());
                    if (++writes % 100 == 0) {
                        batch.apply();
                        batch = cache.edit();
                    }
                }
                tags.keySet().retainAll(live);
                for (String id : cache.getAll().keySet()) if (!live.contains(id)) batch.remove(id);
                batch.apply();
            } finally {
                scanning = false;
            }
        });
    }

    private static JSONArray decode(String value) {
        if (!value.isEmpty()) {
            try { return new JSONArray(value); } catch (org.json.JSONException ignored) {}
        }
        return new JSONArray();
    }

    private Tag read(AudioLibrary.Song song) {
        String scheme = song.uri().getScheme();
        if (!"file".equals(scheme) && !"content".equals(scheme)) return null;
        try (var metadata = new MediaMetadataRetriever()) {
            metadata.setDataSource(context, song.uri());
            String genre = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE);
            String year = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR);
            String date = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE);
            Matcher match = YEAR.matcher(year + " " + date);
            return new Tag(match.find() ? Integer.parseInt(match.group(1)) : 0,
                    genre == null ? "" : genre.trim(), "");
        } catch (RuntimeException | java.io.IOException ignored) {
            return null;
        }
    }

    boolean busy() { return scanning || pending.get(); }

    Tag get(String id) {
        Tag original = tags.getOrDefault(id, EMPTY);
        String edit = edits.getString(id, "");
        if (edit.isEmpty()) return original;
        JSONArray row = decode(edit);
        return new Tag(row.optInt(0) > 0 ? row.optInt(0) : original.year(),
                row.optString(1).isEmpty() ? original.genre() : row.optString(1), row.optString(2));
    }

    void set(String id, JSONObject data) {
        String year = data.optString("year").trim();
        String genre = data.optString("genre").trim();
        String mood = data.optString("mood").trim();
        if (!year.isEmpty() && !YEAR.matcher(year).matches()) throw new IllegalArgumentException("연도는 1900~2099 사이로 입력하세요.");
        if (genre.length() > 50 || mood.length() > 50) throw new IllegalArgumentException("장르와 분위기는 각각 50자까지 입력하세요.");
        if (year.isEmpty() && genre.isEmpty() && mood.isEmpty()) edits.edit().remove(id).apply();
        else edits.edit().putString(id, new JSONArray().put(year).put(genre).put(mood).toString()).apply();
    }

    JSONObject backup() throws org.json.JSONException {
        JSONObject data = new JSONObject();
        for (var item : edits.getAll().entrySet()) {
            if (item.getValue() instanceof String text) {
                JSONArray row = decode(text);
                data.put(item.getKey(), new JSONObject().put("year", row.optString(0))
                        .put("genre", row.optString(1)).put("mood", row.optString(2)));
            }
        }
        return data;
    }

    int restore(JSONObject saved, Map<String, String> mapping) {
        if (saved == null) return 0;
        int changes = 0;
        for (var item : mapping.entrySet()) {
            var row = saved.optJSONObject(item.getKey());
            if (row == null || edits.contains(item.getValue())) continue;
            try {
                set(item.getValue(), row);
                changes++;
            } catch (IllegalArgumentException ignored) {}
        }
        return changes;
    }

    JSONObject describe(String id) throws org.json.JSONException {
        Tag original = tags.getOrDefault(id, EMPTY);
        JSONArray row = decode(edits.getString(id, ""));
        return new JSONObject().put("id", id).put("fileYear", original.year()).put("fileGenre", original.genre())
                .put("year", row.optString(0)).put("genre", row.optString(1)).put("mood", row.optString(2));
    }
}
