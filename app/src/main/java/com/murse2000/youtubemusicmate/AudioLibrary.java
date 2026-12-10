package com.murse2000.youtubemusicmate;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

final class AudioLibrary {
    private static AudioLibrary instance;

    static synchronized AudioLibrary get(Context context) {
        if (instance == null) instance = new AudioLibrary(context.getApplicationContext());
        return instance;
    }

    record Song(String id, Uri uri, String title, String artist, String album, long duration, long addedAt) {
        private JSONObject toJson(boolean includeUri) throws JSONException {
            JSONObject data = new JSONObject().put("id", id).put("title", title).put("artist", artist)
                    .put("album", album).put("duration", duration);
            if (includeUri) data.put("uri", uri.toString()).put("addedAt", addedAt);
            return data;
        }
    }

    record Playlist(String id, String name, List<String> tracks) {
        private JSONObject toJson() throws JSONException {
            return new JSONObject().put("id", id).put("name", name).put("tracks", new JSONArray(tracks));
        }
    }

    private final Context context;
    private final SharedPreferences preferences;
    private final LinkedHashMap<String, Song> songs = new LinkedHashMap<>();
    private final LinkedHashMap<String, Playlist> playlists = new LinkedHashMap<>();
    private final LinkedHashSet<String> favorites = new LinkedHashSet<>();
    private final Set<String> removed;
    private final Set<Runnable> listeners = new HashSet<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService scanner = Executors.newSingleThreadExecutor();

    private AudioLibrary(Context context) {
        this.context = context;
        preferences = context.getSharedPreferences("audio_library", Context.MODE_PRIVATE);
        removed = new HashSet<>(preferences.getStringSet("removed", Collections.emptySet()));
        try {
            JSONArray data = new JSONArray(preferences.getString("songs", "[]"));
            for (int index = 0; index < data.length(); index++) {
                JSONObject row = data.getJSONObject(index);
                Song song = new Song(row.getString("id"), Uri.parse(row.getString("uri")), row.getString("title"),
                        row.optString("artist"), row.optString("album"), row.optLong("duration"), row.optLong("addedAt"));
                songs.put(song.id(), song);
            }
        } catch (JSONException e) {
            Log.w("AudioLibrary", "Could not read the MP3 library", e);
        }
        try {
            favorites.addAll(knownIds(new JSONArray(preferences.getString("favorites", "[]"))));
            JSONArray lists = new JSONArray(preferences.getString("playlists", "[]"));
            for (int index = 0; index < lists.length(); index++) {
                JSONObject row = lists.getJSONObject(index);
                Playlist playlist = new Playlist(row.getString("id"), row.getString("name"),
                        knownIds(row.optJSONArray("tracks")));
                playlists.put(playlist.id(), playlist);
            }
        } catch (JSONException e) {
            Log.w("AudioLibrary", "Could not read playlists", e);
        }
        if (!preferences.getBoolean("importedDownloads", false)) scanner.execute(this::importExistingDownloads);
    }

    synchronized List<Song> snapshot() { return new ArrayList<>(songs.values()); }
    synchronized Song find(String id) { return songs.get(id); }
    Song find(Uri uri) { return find(id(uri)); }

    synchronized List<Playlist> playlists() { return new ArrayList<>(playlists.values()); }
    synchronized Playlist playlist(String id) { return playlists.get(id); }

    synchronized List<Song> favorites() { return resolve(new ArrayList<>(favorites)); }
    synchronized boolean isFavorite(String id) { return favorites.contains(id); }

    List<Song> recentlyAdded() {
        List<Song> tracks = snapshot();
        tracks.sort(Comparator.comparingLong(Song::addedAt).reversed());
        return tracks.subList(0, Math.min(50, tracks.size()));
    }

    synchronized List<Song> playlistSongs(String id) {
        Playlist playlist = playlists.get(id);
        return playlist == null ? Collections.emptyList() : resolve(playlist.tracks());
    }

    synchronized List<Song> queue(String scope) {
        if (scope.equals("favorites")) return favorites();
        if (scope.startsWith("playlist:")) return playlistSongs(scope.substring("playlist:".length()));
        List<Song> tracks = snapshot();
        if (scope.startsWith("artist:")) tracks.removeIf(song -> !song.artist().equals(scope.substring(7)));
        if (scope.startsWith("album:")) tracks.removeIf(song -> !song.album().equals(scope.substring(6)));
        return tracks;
    }

    private List<Song> resolve(List<String> ids) {
        List<Song> result = new ArrayList<>();
        for (String id : ids) {
            Song song = songs.get(id);
            if (song != null) result.add(song);
        }
        return result;
    }

    void addListener(Runnable listener) { listeners.add(listener); }
    void removeListener(Runnable listener) { listeners.remove(listener); }

    synchronized JSONObject forInterface() {
        try {
            JSONArray tracks = new JSONArray();
            for (Song song : songs.values()) tracks.put(song.toJson(false));
            return new JSONObject().put("songs", tracks).put("playlists", playlistJson())
                    .put("favorites", new JSONArray(favorites));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    synchronized void addSaved(MusicEngine.Saved saved, MusicEngine.Track track) {
        String id = id(saved.uri());
        Song song = new Song(id, saved.uri(), track.title(), track.artist(), track.album(), track.duration() * 1000L,
                System.currentTimeMillis());
        LinkedHashMap<String, Song> updated = new LinkedHashMap<>();
        updated.put(song.id(), song);
        songs.forEach(updated::putIfAbsent);
        songs.clear();
        songs.putAll(updated);
        removed.remove(id);
        persist();
    }

    synchronized void updateTags(String id, String title, String artist, String album, Uri uri) {
        Song old = songs.get(id);
        if (old == null) return;
        songs.put(id, new Song(id, uri, title, artist, album, old.duration(), old.addedAt()));
        persist();
    }

    synchronized void remove(String id) {
        if (songs.remove(id) == null) return;
        removed.add(id);
        favorites.remove(id);
        playlists.replaceAll((key, playlist) -> {
            if (!playlist.tracks().contains(id)) return playlist;
            List<String> tracks = new ArrayList<>(playlist.tracks());
            tracks.remove(id);
            return new Playlist(key, playlist.name(), tracks);
        });
        persist();
    }

    synchronized void toggleFavorite(String id) {
        setFavorite(id, !favorites.contains(id));
    }

    synchronized boolean setFavorite(String id, boolean favorite) {
        if (!songs.containsKey(id)) return false;
        boolean changed = favorite ? favorites.add(id) : favorites.remove(id);
        if (changed) persist();
        return true;
    }

    synchronized String savePlaylist(String id, String name, JSONArray tracks) {
        String cleanName = name.trim();
        if (cleanName.isEmpty() || cleanName.length() > 80) return null;
        if (id.isEmpty()) id = UUID.randomUUID().toString();
        else if (!playlists.containsKey(id)) return null;
        playlists.put(id, new Playlist(id, cleanName, knownIds(tracks)));
        persist();
        return id;
    }

    synchronized void deletePlaylist(String id) {
        if (playlists.remove(id) != null) persist();
    }

    synchronized void addToPlaylist(String id, String songId) {
        Playlist playlist = playlists.get(id);
        if (playlist == null || !songs.containsKey(songId) || playlist.tracks().contains(songId)) return;
        List<String> tracks = new ArrayList<>(playlist.tracks());
        tracks.add(songId);
        playlists.put(id, new Playlist(id, playlist.name(), Collections.unmodifiableList(tracks)));
        persist();
    }

    private List<String> knownIds(JSONArray tracks) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        if (tracks != null) {
            for (int index = 0; index < tracks.length(); index++) {
                String id = tracks.optString(index);
                if (songs.containsKey(id)) result.add(id);
            }
        }
        return Collections.unmodifiableList(new ArrayList<>(result));
    }

    private JSONArray playlistJson() throws JSONException {
        JSONArray result = new JSONArray();
        for (Playlist playlist : playlists.values()) result.put(playlist.toJson());
        return result;
    }

    void importDocuments(List<Uri> uris, Consumer<Integer> done) {
        scanner.execute(() -> {
            List<Song> imported = new ArrayList<>();
            for (Uri uri : uris) {
                if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) continue;
                try {
                    String name = displayName(uri);
                    String type = context.getContentResolver().getType(uri);
                    if (!"audio/mpeg".equals(type) && !name.toLowerCase(Locale.ROOT).endsWith(".mp3")) continue;
                    Song song = scan(uri, name, true, System.currentTimeMillis());
                    if (song != null) imported.add(song);
                } catch (RuntimeException e) {
                    Log.w("AudioLibrary", "Could not import an MP3 document", e);
                }
            }
            int count = merge(imported, true);
            main.post(() -> done.accept(count));
        });
    }

    private void importExistingDownloads() {
        Uri downloads = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        String[] columns = {MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME, MediaStore.Downloads.DATE_ADDED};
        String filter = MediaStore.Downloads.RELATIVE_PATH + " = ? AND " + MediaStore.Downloads.MIME_TYPE + " = ? AND "
                + MediaStore.Downloads.OWNER_PACKAGE_NAME + " = ? AND " + MediaStore.Downloads.IS_PENDING + " = 0";
        String[] args = {Environment.DIRECTORY_DOWNLOADS + "/YoutubeMusicMate/", "audio/mpeg", context.getPackageName()};
        List<Song> imported = new ArrayList<>();
        try (Cursor cursor = context.getContentResolver().query(downloads, columns, filter, args,
                MediaStore.Downloads.DATE_ADDED + " DESC, " + MediaStore.Downloads._ID + " DESC")) {
            if (cursor == null) return;
            while (cursor.moveToNext()) {
                Uri uri = ContentUris.withAppendedId(downloads, cursor.getLong(0));
                if (find(uri) != null) continue;
                Song song = scan(uri, cursor.getString(1), false, cursor.getLong(2) * 1000L);
                if (song != null) imported.add(song);
            }
            merge(imported, false);
            preferences.edit().putBoolean("importedDownloads", true).apply();
        } catch (RuntimeException e) {
            Log.w("AudioLibrary", "Could not import existing app downloads", e);
        }
    }

    private synchronized int merge(List<Song> imported, boolean manual) {
        int added = 0;
        for (Song song : imported) {
            if (manual) removed.remove(song.id());
            if (!songs.containsKey(song.id()) && !removed.contains(song.id())) {
                songs.put(song.id(), song);
                added++;
            }
        }
        if (added > 0) persist();
        return added;
    }

    private void persist() {
        try {
            JSONArray json = new JSONArray();
            for (Song song : songs.values()) json.put(song.toJson(true));
            preferences.edit().putString("songs", json.toString()).putStringSet("removed", new HashSet<>(removed))
                    .putString("playlists", playlistJson().toString()).putString("favorites", new JSONArray(favorites).toString()).apply();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        main.post(() -> {
            for (Runnable listener : new ArrayList<>(listeners)) listener.run();
        });
    }

    private Song scan(Uri uri, String displayName, boolean requireReadable, long addedAt) {
        String title = displayName == null ? "음악" : displayName.replaceFirst("(?i)\\.mp3$", "");
        String artist = "";
        String album = "";
        long duration = 0;
        try (MediaMetadataRetriever tags = new MediaMetadataRetriever()) {
            tags.setDataSource(context, uri);
            String taggedTitle = value(tags, MediaMetadataRetriever.METADATA_KEY_TITLE);
            if (!taggedTitle.isEmpty()) title = taggedTitle;
            artist = value(tags, MediaMetadataRetriever.METADATA_KEY_ARTIST);
            album = value(tags, MediaMetadataRetriever.METADATA_KEY_ALBUM);
            String millis = value(tags, MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (!millis.isEmpty()) duration = Math.max(0, Long.parseLong(millis));
        } catch (RuntimeException | java.io.IOException e) {
            if (requireReadable) return null;
            Log.w("AudioLibrary", "Using filename for MP3 metadata", e);
        }
        return new Song(id(uri), uri, title, artist, album, duration, addedAt);
    }

    private String displayName(Uri uri) {
        try (Cursor cursor = context.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getString(0);
        }
        return "음악";
    }

    private static String value(MediaMetadataRetriever tags, int key) {
        String value = tags.extractMetadata(key);
        return value == null ? "" : value.trim();
    }

    private static String id(Uri uri) {
        return UUID.nameUUIDFromBytes(uri.toString().getBytes(StandardCharsets.UTF_8)).toString();
    }
}
