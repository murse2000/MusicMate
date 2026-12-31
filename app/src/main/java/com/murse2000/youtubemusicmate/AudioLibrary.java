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

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

final class AudioLibrary {
    private static AudioLibrary instance;

    static synchronized AudioLibrary get(Context context) {
        if (instance == null) instance = new AudioLibrary(context.getApplicationContext());
        return instance;
    }

    record Song(String id, Uri uri, String title, String artist, String album, long duration, long addedAt,
                boolean lyrics, boolean synced, int playCount, long lastPlayedAt) {
        private JSONObject toJson(boolean includeUri) throws JSONException {
            JSONObject data = new JSONObject().put("id", id).put("title", title).put("artist", artist)
                    .put("album", album).put("duration", duration).put("addedAt", addedAt)
                    .put("lyrics", lyrics).put("synced", synced)
                    .put("playCount", playCount).put("lastPlayedAt", lastPlayedAt);
            if (includeUri) data.put("uri", uri.toString());
            return data;
        }
    }

    record Playlist(String id, String name, List<String> tracks) {
        private JSONObject toJson() throws JSONException {
            return new JSONObject().put("id", id).put("name", name).put("tracks", new JSONArray(tracks));
        }
    }

    record PlayEvent(String songId, long at, long durationMs, boolean counted, boolean skipped) { }

    private static final int MAX_PLAY_LOG = 5000;
    private static final long PLAY_LOG_RETENTION_MS = 400L * 24 * 60 * 60 * 1000;

    private final Context context;
    private final SharedPreferences preferences;
    private final LinkedHashMap<String, Song> songs = new LinkedHashMap<>();
    private final LinkedHashMap<String, Playlist> playlists = new LinkedHashMap<>();
    private final LinkedHashSet<String> favorites = new LinkedHashSet<>();
    private final List<PlayEvent> playLog = new ArrayList<>();
    // 곡별로 마지막으로 적용한 음질·음량 정규화 서명(예: "192:true").
    private final Map<String, String> converted = new HashMap<>();
    private final Set<String> removed;
    private final Set<Runnable> listeners = new CopyOnWriteArraySet<>();
    private final Set<Runnable> statsListeners = new CopyOnWriteArraySet<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    final MixWeather weather;
    final MusicCharts chart;
    final VoiceTags voiceTags;
    private final ExecutorService scanner = Executors.newSingleThreadExecutor();

    private AudioLibrary(Context context) {
        this.context = context;
        weather = new MixWeather(context);
        chart = new MusicCharts(context);
        voiceTags = new VoiceTags(context);
        preferences = context.getSharedPreferences("audio_library", Context.MODE_PRIVATE);
        removed = new HashSet<>(preferences.getStringSet("removed", Collections.emptySet()));
        Map<String, String> idRemap = new HashMap<>();
        boolean deduped = false;
        try {
            JSONArray data = new JSONArray(preferences.getString("songs", "[]"));
            Map<String, Song> byUri = new HashMap<>();
            for (int index = 0; index < data.length(); index++) {
                JSONObject row = data.getJSONObject(index);
                Song song = new Song(row.getString("id"), Uri.parse(row.getString("uri")), row.getString("title"),
                        row.optString("artist"), row.optString("album"), row.optLong("duration"), row.optLong("addedAt"),
                        row.optBoolean("lyrics"), row.optBoolean("synced"),
                        row.optInt("playCount"), row.optLong("lastPlayedAt"));
                Song existing = byUri.get(song.uri().toString());
                if (existing != null && !existing.id().equals(song.id())) {
                    // 같은 파일인데 id가 다른 중복 곡을 하나로 합친다 (백업 가져오기 후 생긴 중복 정리).
                    idRemap.put(song.id(), existing.id());
                    Song merged = mergeStats(existing, song);
                    songs.put(existing.id(), merged);
                    byUri.put(existing.uri().toString(), merged);
                    deduped = true;
                    continue;
                }
                songs.put(song.id(), song);
                byUri.put(song.uri().toString(), song);
            }
        } catch (JSONException e) {
            Log.w("AudioLibrary", "Could not read the MP3 library", e);
        }
        try {
            favorites.addAll(knownIds(new JSONArray(preferences.getString("favorites", "[]")), idRemap));
            JSONArray lists = new JSONArray(preferences.getString("playlists", "[]"));
            for (int index = 0; index < lists.length(); index++) {
                JSONObject row = lists.getJSONObject(index);
                Playlist playlist = new Playlist(row.getString("id"), row.getString("name"),
                        knownIds(row.optJSONArray("tracks"), idRemap));
                playlists.put(playlist.id(), playlist);
            }
        } catch (JSONException e) {
            Log.w("AudioLibrary", "Could not read playlists", e);
        }
        try {
            JSONArray events = new JSONArray(preferences.getString("play_log", "[]"));
            for (int index = 0; index < events.length(); index++) {
                JSONArray row = events.optJSONArray(index);
                if (row == null || row.length() < 2) continue;
                String songId = row.optString(0, "");
                long at = row.optLong(1, 0);
                if (!songId.isEmpty() && at > 0) playLog.add(new PlayEvent(idRemap.getOrDefault(songId, songId), at, row.optLong(2, 0), row.optBoolean(3, true), row.optBoolean(4)));
            }
        } catch (JSONException e) {
            Log.w("AudioLibrary", "Could not read the play log", e);
        }
        try {
            JSONObject rows = new JSONObject(preferences.getString("converted", "{}"));
            java.util.Iterator<String> keys = rows.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                converted.put(key, rows.optString(key, ""));
            }
        } catch (JSONException e) {
            Log.w("AudioLibrary", "Could not read conversion state", e);
        }
        voiceTags.refresh(this, scanner);
        if (deduped) persist();
        scanner.execute(() -> {
            if (!preferences.getBoolean("importedDownloads", false)) importExistingDownloads();
            scanLyricsFlags();
        });
    }

    private void scanLyricsFlags() {
        java.io.File directory = new java.io.File(context.getNoBackupFilesDir(), "lyrics");
        String[] files = directory.list();
        Set<String> cached = new HashSet<>();
        if (files != null) {
            for (String file : files) cached.add(file.replaceAll("-(online|local)\\.lrc$", ""));
        }
        TrackDetails details = new TrackDetails(context);
        Set<String> checked = new HashSet<>();
        try {
            JSONArray rows = new JSONArray(preferences.getString("lyricsChecked", "[]"));
            for (int i = 0; i < rows.length(); i++) {
                String id = rows.optString(i);
                if (!id.isEmpty()) checked.add(id);
            }
        } catch (JSONException ignored) {
        }
        // 파일 읽기는 라이브러리 락 밖에서 한다. 락을 잡은 채 I/O를 하면 메인 스레드의
        // 조회가 막혀 차량 연결/재생 시작이 스캔이 끝날 때까지 멈춘다.
        List<Song> snapshot;
        synchronized (this) {
            snapshot = new ArrayList<>(songs.values());
        }
        List<Song> updates = new ArrayList<>();
        boolean checkedChanged = false;
        for (Song song : snapshot) {
            boolean synced = cached.contains(song.id());
            boolean lyrics = song.lyrics();
            if (!lyrics && !checked.contains(song.id())) {
                try {
                    lyrics = !details.lyrics(song.uri()).isEmpty();
                } catch (RuntimeException ignored) {
                }
                checked.add(song.id());
                checkedChanged = true;
            }
            if (lyrics != song.lyrics() || synced != song.synced()) {
                updates.add(new Song(song.id(), song.uri(), song.title(), song.artist(),
                        song.album(), song.duration(), song.addedAt(), lyrics, synced,
                        song.playCount(), song.lastPlayedAt()));
            }
        }
        boolean changed = false;
        synchronized (this) {
            for (Song updated : updates) {
                Song current = songs.get(updated.id());
                if (current != null && current.uri().equals(updated.uri())) {
                    songs.put(updated.id(), updated);
                    changed = true;
                }
            }
            if (checked.retainAll(new HashSet<>(songs.keySet()))) checkedChanged = true;
        }
        if (checkedChanged) {
            preferences.edit().putString("lyricsChecked", new JSONArray(checked).toString()).apply();
        }
        if (changed) persist();
    }

    synchronized List<PlayEvent> history() { return new ArrayList<>(playLog); }

    synchronized Song previous(String current) {
        for (int i = playLog.size() - 1; i >= 0; i--) {
            Song song = songs.get(playLog.get(i).songId());
            if (song != null && !song.id().equals(current)) return song;
        }
        for (Song song : recentlyPlayed()) if (!song.id().equals(current)) return song;
        return null;
    }

    synchronized void recordListen(PlayEvent entry, boolean increment) {
        String id = entry.songId();
        Song old = songs.get(id);
        if (old == null) return;
        long now = System.currentTimeMillis();
        if (increment) {
            songs.put(id, new Song(id, old.uri(), old.title(), old.artist(), old.album(), old.duration(),
                    old.addedAt(), old.lyrics(), old.synced(), old.playCount() + 1, now));
            persist(false);
            BackupManager.schedule(context);
        }
        if (!playLog.isEmpty()) {
            PlayEvent last = playLog.get(playLog.size() - 1);
            if (last.songId().equals(id) && last.at() == entry.at()) playLog.remove(playLog.size() - 1);
        }
        playLog.add(entry);
        long cutoff = now - PLAY_LOG_RETENTION_MS;
        while (!playLog.isEmpty() && (playLog.get(0).at() < cutoff || playLog.size() > MAX_PLAY_LOG)) {
            playLog.remove(0);
        }
        JSONArray log = new JSONArray();
        for (PlayEvent event : playLog) {
            log.put(new JSONArray().put(event.songId()).put(event.at()).put(event.durationMs()).put(event.counted()).put(event.skipped()));
        }
        preferences.edit().putString("play_log", log.toString()).apply();
        if (!increment && !entry.skipped()) return;
        main.post(() -> {
            for (Runnable listener : statsListeners) listener.run();
        });
    }

    // 월별 청취 리포트: 재생 횟수, 총 재생 시간, 최다 곡/가수.
    synchronized JSONObject usageReport() throws JSONException {
        Map<String, MonthBucket> months = new java.util.TreeMap<>(Collections.reverseOrder());
        int currentYear = java.time.Year.now().getValue();
        int yearPlays = 0;
        long yearMs = 0;
        Set<String> yearMonths = new HashSet<>();
        Map<String, SongCount> yearSongs = new HashMap<>();
        Map<String, ArtistCount> yearArtists = new HashMap<>();
        int qualified = 0;
        for (PlayEvent event : playLog) {
            int count = event.counted() ? 1 : 0;
            qualified += count;
            YearMonth yearMonth = YearMonth.from(Instant.ofEpochMilli(event.at()).atZone(ZoneId.systemDefault()));
            String key = yearMonth.toString();
            MonthBucket bucket = months.computeIfAbsent(key, MonthBucket::new);
            long duration = Math.max(0, event.durationMs());
            bucket.plays += count;
            bucket.totalMs += duration;
            boolean inYear = yearMonth.getYear() == currentYear;
            if (inYear) {
                yearPlays += count;
                yearMs += duration;
                yearMonths.add(key);
            }
            Song song = songs.get(event.songId());
            if (song == null || !event.counted()) continue;
            SongCount songCount = bucket.songs.computeIfAbsent(song.id(),
                    id -> new SongCount(song.title(), song.artist()));
            songCount.plays += count;
            songCount.totalMs += duration;
            String artistName = song.artist().trim().isEmpty() ? "가수 미상" : song.artist().trim();
            ArtistCount artistCount = bucket.artists.computeIfAbsent(artistName, ArtistCount::new);
            artistCount.plays += count;
            artistCount.totalMs += duration;
            if (inYear) {
                SongCount yearSong = yearSongs.computeIfAbsent(song.id(),
                        id -> new SongCount(song.title(), song.artist()));
                yearSong.plays += count;
                yearSong.totalMs += duration;
                ArtistCount yearArtist = yearArtists.computeIfAbsent(artistName, ArtistCount::new);
                yearArtist.plays += count;
                yearArtist.totalMs += duration;
            }
        }
        JSONArray reportMonths = new JSONArray();
        for (MonthBucket bucket : months.values()) {
            YearMonth yearMonth = YearMonth.parse(bucket.month);
            List<SongCount> topSongs = new ArrayList<>(bucket.songs.values());
            topSongs.sort(Comparator.comparingInt((SongCount c) -> -c.plays)
                    .thenComparing(c -> -c.totalMs).thenComparing(c -> c.title));
            JSONArray songsJson = new JSONArray();
            for (int i = 0; i < Math.min(3, topSongs.size()); i++) {
                SongCount c = topSongs.get(i);
                songsJson.put(new JSONObject().put("title", c.title).put("artist", c.artist)
                        .put("plays", c.plays).put("totalMs", c.totalMs));
            }
            List<ArtistCount> topArtists = new ArrayList<>(bucket.artists.values());
            topArtists.sort(Comparator.comparingInt((ArtistCount c) -> -c.plays)
                    .thenComparing(c -> -c.totalMs).thenComparing(c -> c.name));
            JSONArray artistsJson = new JSONArray();
            for (int i = 0; i < Math.min(3, topArtists.size()); i++) {
                ArtistCount c = topArtists.get(i);
                artistsJson.put(new JSONObject().put("name", c.name)
                        .put("plays", c.plays).put("totalMs", c.totalMs));
            }
            reportMonths.put(new JSONObject()
                    .put("month", bucket.month)
                    .put("label", yearMonth.getYear() + "년 " + yearMonth.getMonthValue() + "월")
                    .put("plays", bucket.plays).put("totalMs", bucket.totalMs)
                    .put("topSongs", songsJson).put("topArtists", artistsJson));
        }
        List<SongCount> topYearSongs = new ArrayList<>(yearSongs.values());
        topYearSongs.sort(Comparator.comparingInt((SongCount c) -> -c.plays)
                .thenComparing(c -> -c.totalMs).thenComparing(c -> c.title));
        JSONArray yearSongJson = new JSONArray();
        for (int i = 0; i < Math.min(5, topYearSongs.size()); i++) {
            SongCount c = topYearSongs.get(i);
            yearSongJson.put(new JSONObject().put("title", c.title).put("artist", c.artist)
                    .put("plays", c.plays).put("totalMs", c.totalMs));
        }
        List<ArtistCount> topYearArtists = new ArrayList<>(yearArtists.values());
        topYearArtists.sort(Comparator.comparingInt((ArtistCount c) -> -c.plays)
                .thenComparing(c -> -c.totalMs).thenComparing(c -> c.name));
        JSONArray yearArtistJson = new JSONArray();
        for (int i = 0; i < Math.min(5, topYearArtists.size()); i++) {
            ArtistCount c = topYearArtists.get(i);
            yearArtistJson.put(new JSONObject().put("name", c.name)
                    .put("plays", c.plays).put("totalMs", c.totalMs));
        }
        JSONObject yearJson = new JSONObject().put("year", currentYear).put("plays", yearPlays)
                .put("totalMs", yearMs).put("months", yearMonths.size())
                .put("topSongs", yearSongJson).put("topArtists", yearArtistJson);
        return new JSONObject().put("months", reportMonths).put("events", qualified).put("year", yearJson);
    }

    private static final class MonthBucket {
        final String month;
        int plays;
        long totalMs;
        final Map<String, SongCount> songs = new HashMap<>();
        final Map<String, ArtistCount> artists = new HashMap<>();
        MonthBucket(String month) { this.month = month; }
    }

    private static final class SongCount {
        final String title;
        final String artist;
        int plays;
        long totalMs;
        SongCount(String title, String artist) { this.title = title; this.artist = artist; }
    }

    private static final class ArtistCount {
        final String name;
        int plays;
        long totalMs;
        ArtistCount(String name) { this.name = name; }
    }

    synchronized List<Song> recentlyPlayed() {
        List<Song> played = new ArrayList<>();
        for (Song song : songs.values()) if (song.lastPlayedAt() > 0) played.add(song);
        played.sort(Comparator.comparingLong(Song::lastPlayedAt).reversed());
        return played.size() <= 50 ? played : new ArrayList<>(played.subList(0, 50));
    }

    synchronized List<Song> mostPlayed() {
        List<Song> played = new ArrayList<>();
        for (Song song : songs.values()) if (song.playCount() > 0) played.add(song);
        played.sort(Comparator.comparingInt(Song::playCount).reversed()
                .thenComparing(Comparator.comparingLong(Song::lastPlayedAt).reversed()));
        return played.size() <= 50 ? played : new ArrayList<>(played.subList(0, 50));
    }

    synchronized List<Song> snapshot() { return new ArrayList<>(songs.values()); }
    synchronized Song find(String id) { return songs.get(id); }
    Song find(Uri uri) { return find(id(uri)); }

    synchronized List<Playlist> playlists() { return new ArrayList<>(playlists.values()); }
    synchronized List<Playlist> browsePlaylists() {
        var all = chart.automatic(this);
        all.addAll(playlists.values());
        return all;
    }
    synchronized Playlist playlist(String id) {
        if (id.startsWith("chart-")) {
            for (Playlist list : chart.automatic(this)) if (id.equals(list.id())) return list;
        }
        return playlists.get(id);
    }

    synchronized List<Song> favorites() { return resolve(new ArrayList<>(favorites)); }
    synchronized boolean isFavorite(String id) { return favorites.contains(id); }

    List<Song> recentlyAdded() {
        List<Song> tracks = snapshot();
        tracks.sort(Comparator.comparingLong(Song::addedAt).reversed());
        return tracks.subList(0, Math.min(50, tracks.size()));
    }

    synchronized List<Song> playlistSongs(String id) {
        Playlist playlist = playlist(id);
        return playlist == null ? Collections.emptyList() : resolve(playlist.tracks());
    }

    synchronized List<Song> queue(String scope) {
        if (scope.equals("favorites")) return favorites();
        if (scope.equals("recent")) return recentlyPlayed();
        if (scope.equals("frequent")) return mostPlayed();
        if (scope.startsWith("smart:")) return smartList(scope.substring("smart:".length()));
        if (scope.startsWith("playlist:")) return playlistSongs(scope.substring("playlist:".length()));
        List<Song> tracks = snapshot();
        if (scope.startsWith("artist:")) tracks.removeIf(song -> !song.artist().equals(scope.substring(7)));
        if (scope.startsWith("album:")) tracks.removeIf(song -> !song.album().equals(scope.substring(6)));
        return tracks;
    }

    // Resolve the exact order shown by the phone, including searches and custom sorting.
    synchronized List<Song> selectedSongs(JSONArray ids) {
        return resolve(knownIds(ids));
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
    void addStatsListener(Runnable listener) { statsListeners.add(listener); }
    void removeStatsListener(Runnable listener) { statsListeners.remove(listener); }

    synchronized JSONObject forInterface() {
        try {
            String signature = currentEncodeSignature();
            JSONArray tracks = new JSONArray();
            for (Song song : songs.values()) {
                JSONObject row = song.toJson(false);
                row.put("needsEncode", !signature.equals(converted.get(song.id())));
                row.put("artRev", song.uri().toString().hashCode());
                tracks.put(row);
            }
            JSONArray automatic = new JSONArray();
            for (Playlist list : chart.automatic(this)) automatic.put(list.toJson());
            return new JSONObject().put("songs", tracks).put("playlists", playlistJson()).put("automatic", automatic)
                    .put("favorites", new JSONArray(favorites));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    synchronized List<Song> smartList(String rule) {
        List<Song> result = new ArrayList<>();
        String signature = currentEncodeSignature();
        long cutoff = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000;
        String normalizedRule = rule == null ? "" : rule;
        for (Song song : songs.values()) {
            switch (normalizedRule) {
                case "no_lyrics" -> {
                    if (!song.lyrics() && !song.synced()) result.add(song);
                }
                case "needs_encode" -> {
                    if (!signature.equals(converted.get(song.id()))) result.add(song);
                }
                case "recent_added" -> {
                    if (song.addedAt() >= cutoff) result.add(song);
                }
                case "never_played" -> {
                    if (song.playCount() == 0 && song.lastPlayedAt() == 0) result.add(song);
                }
                case "played_10plus" -> {
                    if (song.playCount() >= 10) result.add(song);
                }
                default -> { }
            }
        }
        switch (normalizedRule) {
            case "no_lyrics" -> result.sort((a, b) -> a.title().compareToIgnoreCase(b.title()));
            case "recent_added", "never_played" -> result.sort((a, b) -> Long.compare(b.addedAt(), a.addedAt()));
            case "played_10plus" -> result.sort((a, b) -> {
                int byCount = Integer.compare(b.playCount(), a.playCount());
                return byCount != 0 ? byCount : Long.compare(b.lastPlayedAt(), a.lastPlayedAt());
            });
            default -> { }
        }
        return result;
    }

    synchronized int setFavorites(List<String> ids, boolean favorite) {
        int changed = 0;
        for (String id : ids) {
            if (!songs.containsKey(id)) continue;
            if (favorite ? favorites.add(id) : favorites.remove(id)) changed++;
        }
        if (changed > 0) persist();
        return changed;
    }

    synchronized int addToPlaylistAll(String playlistId, List<String> ids) {
        Playlist playlist = playlists.get(playlistId);
        if (playlist == null) return 0;
        List<String> tracks = new ArrayList<>(playlist.tracks());
        int added = 0;
        for (String id : ids) {
            if (songs.containsKey(id) && !tracks.contains(id)) {
                tracks.add(id);
                added++;
            }
        }
        if (added == 0) return 0;
        playlists.put(playlistId, new Playlist(playlistId, playlist.name(), Collections.unmodifiableList(tracks)));
        persist();
        return added;
    }

    synchronized void addSaved(MusicEngine.Saved saved, MusicEngine.Track track) {
        String id = id(saved.uri());
        boolean synced = !saved.timedLyrics().isEmpty();
        boolean lyrics = synced || saved.summary().contains("일반 가사 포함");
        Song previous = songs.get(id);
        Song song = new Song(id, saved.uri(), track.title(), track.artist(), track.album(), track.duration() * 1000L,
                System.currentTimeMillis(), lyrics, synced,
                previous == null ? 0 : previous.playCount(), previous == null ? 0 : previous.lastPlayedAt());
        LinkedHashMap<String, Song> updated = new LinkedHashMap<>();
        updated.put(song.id(), song);
        songs.forEach(updated::putIfAbsent);
        songs.clear();
        songs.putAll(updated);
        converted.put(id, currentEncodeSignature());
        removed.remove(id);
        persist();
    }

    private String currentEncodeSignature() {
        SharedPreferences music = context.getSharedPreferences("music", Context.MODE_PRIVATE);
        return music.getString("downloadQuality", "vbr") + ":" + music.getBoolean("normalizeVolume", true);
    }

    synchronized String convertedSignature(String id) { return converted.get(id); }

    synchronized void markConverted(String id, String signature) {
        if (id == null || signature == null) return;
        if (signature.equals(converted.put(id, signature))) return;
        preferences.edit().putString("converted", convertedJson().toString()).apply();
        main.post(() -> {
            for (Runnable listener : listeners) listener.run();
        });
    }

    synchronized int countOutdated(String signature) {
        int count = 0;
        for (Song song : songs.values()) {
            if (!signature.equals(converted.get(song.id()))) count++;
        }
        return count;
    }

    private JSONObject convertedJson() {
        JSONObject result = new JSONObject();
        try {
            for (Map.Entry<String, String> entry : converted.entrySet()) {
                result.put(entry.getKey(), entry.getValue());
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return result;
    }

    synchronized void updateTags(String id, String title, String artist, String album, Uri uri) {
        Song old = songs.get(id);
        if (old == null) return;
        updateTags(id, title, artist, album, uri, old.lyrics(), old.synced());
    }

    synchronized void updateTags(String id, String title, String artist, String album, Uri uri,
                                 boolean lyrics, boolean synced) {
        Song old = songs.get(id);
        if (old == null) return;
        if (old.uri().equals(uri) && old.title().equals(title) && old.artist().equals(artist)
                && old.album().equals(album) && old.lyrics() == lyrics && old.synced() == synced) return;
        songs.put(id, new Song(id, uri, title, artist, album, old.duration(), old.addedAt(),
                lyrics, synced, old.playCount(), old.lastPlayedAt()));
        persist();
    }

    synchronized void remove(String id) {
        if (songs.remove(id) == null) return;
        converted.remove(id);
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

    synchronized JSONObject backupJson() throws JSONException {
        JSONArray songRows = new JSONArray();
        for (Song song : songs.values()) {
            JSONObject row = song.toJson(true);
            row.put("fileName", displayName(song.uri()));
            songRows.put(row);
        }
        return new JSONObject()
                .put("version", 2)
                .put("artistAliases", VoiceSettings.prefs(context).getString("aliases", ""))
                .put("voiceTags", voiceTags.backup())
                .put("chartLibrary", chart.backup())
                .put("exportedAt", System.currentTimeMillis())
                .put("songs", songRows)
                .put("playlists", playlistJson())
                .put("favorites", new JSONArray(favorites));
    }

    private boolean restoreAliases(String text) {
        if (text.trim().isEmpty() || text.length() > 3000) return false;
        var prefs = VoiceSettings.prefs(context);
        String current = prefs.getString("aliases", "");
        Set<String> rows = new LinkedHashSet<>();
        for (String line : (current + "\n" + text).split("\n"))
            if (!line.trim().isEmpty()) rows.add(line.trim());
        String merged = String.join("\n", rows);
        if (merged.equals(current)) return false;
        try { VoiceSettings.validate(merged); }
        catch (IllegalArgumentException invalid) { return false; }
        prefs.edit().putString("aliases", merged).apply();
        return true;
    }

    synchronized int[] importBackup(JSONObject root) {
        int addedSongs = 0;
        int playlistCount = 0;
        int favoritesAdded = 0;
        Map<String, String> idMap = new HashMap<>();
        JSONArray songRows = root.optJSONArray("songs");
        boolean mergedAny = false;
        Map<String, String> byFileName = new HashMap<>();
        for (Song song : songs.values()) {
            String name = displayName(song.uri());
            if (!name.isEmpty() && !"음악".equals(name)) byFileName.putIfAbsent(name, song.id());
        }
        if (songRows != null) {
            for (int i = 0; i < songRows.length(); i++) {
                JSONObject row = songRows.optJSONObject(i);
                if (row == null) continue;
                String oldId = row.optString("id", "");
                String rowFileName = row.optString("fileName", "");
                // 같은 기기에서 만든 백업이면 id가 그대로 맞아 중복 없이 통계만 합친다.
                String existingId = !oldId.isEmpty() && songs.containsKey(oldId) ? oldId
                        : byFileName.getOrDefault(rowFileName, "");
                if (!existingId.isEmpty()) {
                    if (!oldId.isEmpty()) idMap.put(oldId, existingId);
                    Song current = songs.get(existingId);
                    Song incoming = new Song(current.id(), current.uri(), current.title(), current.artist(),
                            current.album(), current.duration(), current.addedAt(),
                            row.optBoolean("lyrics"), row.optBoolean("synced"),
                            row.optInt("playCount"), row.optLong("lastPlayedAt"));
                    Song merged = mergeStats(current, incoming);
                    if (!merged.equals(current)) {
                        songs.put(existingId, merged);
                        mergedAny = true;
                    }
                    continue;
                }
                Uri uri = resolveBackupUri(row.optString("uri", ""), rowFileName);
                if (uri == null) continue;
                String newId = id(uri);
                if (!oldId.isEmpty()) idMap.put(oldId, newId);
                if (songs.containsKey(newId)) continue;
                songs.put(newId, new Song(newId, uri, row.optString("title", "음악"),
                        row.optString("artist", ""), row.optString("album", ""), row.optLong("duration"),
                        row.optLong("addedAt", System.currentTimeMillis()),
                        row.optBoolean("lyrics"), row.optBoolean("synced"),
                        row.optInt("playCount"), row.optLong("lastPlayedAt")));
                if (!rowFileName.isEmpty()) byFileName.putIfAbsent(rowFileName, newId);
                removed.remove(newId);
                addedSongs++;
            }
        }
        JSONArray lists = root.optJSONArray("playlists");
        if (lists != null) {
            for (int i = 0; i < lists.length(); i++) {
                JSONObject list = lists.optJSONObject(i);
                if (list == null) continue;
                String name = list.optString("name", "").trim();
                if (name.isEmpty()) continue;
                List<String> mapped = new ArrayList<>();
                JSONArray tracks = list.optJSONArray("tracks");
                if (tracks != null) {
                    for (int j = 0; j < tracks.length(); j++) {
                        String mappedId = idMap.getOrDefault(tracks.optString(j), tracks.optString(j));
                        if (songs.containsKey(mappedId) && !mapped.contains(mappedId)) mapped.add(mappedId);
                    }
                }
                if (mapped.isEmpty()) continue;
                Playlist existing = null;
                for (Playlist playlist : playlists.values()) {
                    if (playlist.name().equals(name)) existing = playlist;
                }
                if (existing == null) {
                    String newId = java.util.UUID.randomUUID().toString();
                    playlists.put(newId, new Playlist(newId, name, Collections.unmodifiableList(mapped)));
                    playlistCount++;
                } else {
                    List<String> merged = new ArrayList<>(existing.tracks());
                    for (String track : mapped) if (!merged.contains(track)) merged.add(track);
                    playlists.put(existing.id(), new Playlist(existing.id(), name, Collections.unmodifiableList(merged)));
                }
            }
        }
        JSONArray favs = root.optJSONArray("favorites");
        if (favs != null) {
            for (int i = 0; i < favs.length(); i++) {
                String mappedId = idMap.getOrDefault(favs.optString(i), favs.optString(i));
                if (songs.containsKey(mappedId) && favorites.add(mappedId)) favoritesAdded++;
            }
        }
        if (root.optInt("version") >= 2) {
            mergedAny |= restoreAliases(root.optString("artistAliases"));
            mergedAny |= voiceTags.restore(root.optJSONObject("voiceTags"), idMap) > 0;
            mergedAny |= chart.restore(root.optJSONObject("chartLibrary"), idMap);
        }
        if (addedSongs > 0 || playlistCount > 0 || favoritesAdded > 0 || mergedAny) persist();
        return new int[] { addedSongs, playlistCount, favoritesAdded };
    }

    // 백업을 실제로 반영하기 전에 추가/갱신/중복 규모를 미리 계산한다.
    synchronized JSONObject previewImport(JSONObject root) {
        int newSongs = 0;
        int existingSongs = 0;
        int updatedSongs = 0;
        int newPlaylists = 0;
        int updatedPlaylists = 0;
        int favoritesAdded = 0;
        int totalSongs = 0;
        int totalPlaylists = 0;
        Map<String, String> idMap = new HashMap<>();
        Map<String, String> byFileName = new HashMap<>();
        for (Song song : songs.values()) {
            String name = displayName(song.uri());
            if (!name.isEmpty() && !"음악".equals(name)) byFileName.putIfAbsent(name, song.id());
        }
        JSONArray songRows = root.optJSONArray("songs");
        if (songRows != null) {
            totalSongs = songRows.length();
            for (int i = 0; i < songRows.length(); i++) {
                JSONObject row = songRows.optJSONObject(i);
                if (row == null) continue;
                String oldId = row.optString("id", "");
                String rowFileName = row.optString("fileName", "");
                String existingId = !oldId.isEmpty() && songs.containsKey(oldId) ? oldId
                        : byFileName.getOrDefault(rowFileName, "");
                if (!existingId.isEmpty()) {
                    if (!oldId.isEmpty()) idMap.put(oldId, existingId);
                    Song current = songs.get(existingId);
                    Song incoming = new Song(current.id(), current.uri(), current.title(), current.artist(),
                            current.album(), current.duration(), current.addedAt(),
                            row.optBoolean("lyrics"), row.optBoolean("synced"),
                            row.optInt("playCount"), row.optLong("lastPlayedAt"));
                    if (!mergeStats(current, incoming).equals(current)) updatedSongs++;
                    else existingSongs++;
                    continue;
                }
                Uri uri = resolveBackupUri(row.optString("uri", ""), rowFileName);
                if (uri == null) continue;
                String newId = id(uri);
                if (!oldId.isEmpty()) idMap.put(oldId, newId);
                if (songs.containsKey(newId)) {
                    existingSongs++;
                    continue;
                }
                newSongs++;
                if (!rowFileName.isEmpty()) byFileName.putIfAbsent(rowFileName, newId);
            }
        }
        JSONArray lists = root.optJSONArray("playlists");
        if (lists != null) {
            totalPlaylists = lists.length();
            for (int i = 0; i < lists.length(); i++) {
                JSONObject list = lists.optJSONObject(i);
                if (list == null) continue;
                String name = list.optString("name", "").trim();
                if (name.isEmpty()) continue;
                int valid = 0;
                JSONArray tracks = list.optJSONArray("tracks");
                if (tracks != null) {
                    for (int j = 0; j < tracks.length(); j++) {
                        String mappedId = idMap.getOrDefault(tracks.optString(j), tracks.optString(j));
                        if (songs.containsKey(mappedId)) valid++;
                    }
                }
                if (valid == 0) continue;
                boolean exists = false;
                for (Playlist playlist : playlists.values()) {
                    if (playlist.name().equals(name)) { exists = true; break; }
                }
                if (exists) updatedPlaylists++;
                else newPlaylists++;
            }
        }
        JSONArray favs = root.optJSONArray("favorites");
        if (favs != null) {
            for (int i = 0; i < favs.length(); i++) {
                String mappedId = idMap.getOrDefault(favs.optString(i), favs.optString(i));
                if (songs.containsKey(mappedId) && !favorites.contains(mappedId)) favoritesAdded++;
            }
        }
        try {
            return new JSONObject().put("newSongs", newSongs).put("existingSongs", existingSongs)
                    .put("updatedSongs", updatedSongs).put("newPlaylists", newPlaylists)
                    .put("updatedPlaylists", updatedPlaylists).put("favoritesAdded", favoritesAdded)
                    .put("chartEntries", root.optJSONObject("chartLibrary") == null ? 0 : root.optJSONObject("chartLibrary").length())
                    .put("voiceTags", root.optJSONObject("voiceTags") == null ? 0 : root.optJSONObject("voiceTags").length())
                    .put("artistAliases", !root.optString("artistAliases").trim().isEmpty())
                    .put("totalSongs", totalSongs).put("totalPlaylists", totalPlaylists)
                    .put("exportedAt", root.optLong("exportedAt", 0));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    // M3U 파일을 현재 라이브러리 곡과 맞춰 재생목록으로 저장한다.
    synchronized JSONObject importM3u(String text, String fallbackName) {
        List<M3u.Entry> entries = M3u.parse(text);
        List<Song> catalog = snapshot();
        List<String> matched = new ArrayList<>();
        int skipped = 0;
        for (M3u.Entry entry : entries) {
            if ((entry.location == null || entry.location.isEmpty())
                    && (entry.title == null || entry.title.isEmpty())) continue;
            String base = M3u.baseName(entry.location == null ? "" : entry.location.replace('\\', '/'));
            String baseKey = searchKey(base);
            String titleKey = searchKey(entry.title == null ? "" : entry.title);
            String artistKey = searchKey(entry.artist == null ? "" : entry.artist);
            Song best = null;
            int bestScore = 0;
            for (Song song : catalog) {
                String fileName = searchKey(M3u.baseName(displayName(song.uri())));
                String songTitle = searchKey(song.title());
                String songArtist = searchKey(song.artist());
                int score = 0;
                if (!baseKey.isEmpty() && baseKey.equals(fileName)) score += 100;
                if (!titleKey.isEmpty() && titleKey.equals(songTitle)) score += 50;
                if (!artistKey.isEmpty() && artistKey.equals(songArtist)) score += 15;
                if (!titleKey.isEmpty() && !titleKey.equals(songTitle)
                        && (songTitle.contains(titleKey) || titleKey.contains(songTitle))) score += 20;
                if (score > bestScore && score >= 50) {
                    bestScore = score;
                    best = song;
                }
            }
            if (best != null) {
                if (!matched.contains(best.id())) matched.add(best.id());
            } else {
                skipped++;
            }
        }
        try {
            if (matched.isEmpty()) {
                return new JSONObject().put("playlistId", "").put("matched", 0)
                        .put("skipped", skipped).put("total", entries.size());
            }
            String name = M3u.playlistName(text, fallbackName).trim();
            if (name.length() > 80) name = name.substring(0, 80);
            if (name.isEmpty()) name = "가져온 플레이리스트";
            String existingId = "";
            for (Playlist playlist : playlists.values()) {
                if (playlist.name().equals(name)) { existingId = playlist.id(); break; }
            }
            String savedId = savePlaylist(existingId, name, new JSONArray(matched));
            return new JSONObject().put("playlistId", savedId == null ? "" : savedId)
                    .put("matched", matched.size()).put("skipped", skipped)
                    .put("total", entries.size()).put("name", name);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String searchKey(String text) {
        if (text == null) return "";
        String folded = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return folded.replaceAll("[\\p{Punct}\\s]+", "");
    }

    private Uri resolveBackupUri(String uriText, String fileName) {
        if (!uriText.isEmpty()) {
            try {
                Uri uri = Uri.parse(uriText);
                try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                    if (in != null) return uri;
                }
            } catch (RuntimeException | java.io.IOException ignored) {
            }
        }
        if (fileName.isEmpty()) return null;
        try (Cursor cursor = context.getContentResolver().query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                new String[] { MediaStore.Downloads._ID },
                MediaStore.Downloads.DISPLAY_NAME + "=? AND " + MediaStore.Downloads.RELATIVE_PATH + "=?",
                new String[] { fileName, Environment.DIRECTORY_DOWNLOADS + "/YoutubeMusicMate/" }, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                return ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cursor.getLong(0));
            }
        } catch (RuntimeException ignored) {
        }
        return null;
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
        return knownIds(tracks, Collections.emptyMap());
    }

    private List<String> knownIds(JSONArray tracks, Map<String, String> remap) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        if (tracks != null) {
            for (int index = 0; index < tracks.length(); index++) {
                String id = remap.getOrDefault(tracks.optString(index), tracks.optString(index));
                if (songs.containsKey(id)) result.add(id);
            }
        }
        return Collections.unmodifiableList(new ArrayList<>(result));
    }

    private static Song mergeStats(Song base, Song other) {
        return new Song(base.id(), base.uri(), base.title(), base.artist(), base.album(), base.duration(),
                base.addedAt(), base.lyrics() || other.lyrics(), base.synced() || other.synced(),
                Math.max(base.playCount(), other.playCount()),
                Math.max(base.lastPlayedAt(), other.lastPlayedAt()));
    }

    private JSONArray playlistJson() throws JSONException {
        JSONArray result = new JSONArray();
        for (Playlist playlist : playlists.values()) result.put(playlist.toJson());
        return result;
    }

    String acceptTransfer(Uri uri,String title) throws java.io.IOException {
        Song song=scan(uri,title,true,System.currentTimeMillis());
        if(song==null) throw new java.io.IOException("MP3 읽기 실패");
        merge(java.util.Collections.singletonList(song),true);
        return song.id();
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
        persist(true);
    }

    private void persist(boolean notifyListeners) {
        try {
            JSONArray json = new JSONArray();
            for (Song song : songs.values()) json.put(song.toJson(true));
            preferences.edit().putString("songs", json.toString()).putStringSet("removed", new HashSet<>(removed))
                    .putString("playlists", playlistJson().toString()).putString("favorites", new JSONArray(favorites).toString())
                    .putString("converted", convertedJson().toString()).apply();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        if (!notifyListeners) return;
        chart.invalidate();
        voiceTags.refresh(this, scanner);
        BackupManager.schedule(context);
        main.post(() -> {
            for (Runnable listener : listeners) listener.run();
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
        return new Song(id(uri), uri, title, artist, album, duration, addedAt, false, false, 0, 0);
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
