package com.murse2000.youtubemusicmate;

import static com.murse2000.youtubemusicmate.CarSearch.normalize;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.SettableFuture;
import com.murse2000.youtubemusicmate.AudioLibrary.Song;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only chart metadata is downloaded. All playback items are resolved from the local library. */
final class KoreaChart {
    static final String SCOPE = "koreaTop100";
    static final String PLAYLIST = "pl.d3d10c32fbc540b38e266367dc8cb00c";
    static final String SOURCE = "https://music.apple.com/kr/playlist/"
            + "%EC%98%A4%EB%8A%98%EC%9D%98-top-100-%EB%8C%80%ED%95%9C%EB%AF%BC%EA%B5%AD/" + PLAYLIST;
    private static final Pattern DATA = Pattern.compile(
            "<script\\b[^>]*\\bid\\s*=\\s*[\"']?serialized-server-data[\"']?[^>]*>(.*?)</script>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final long TTL = 6 * 60 * 60 * 1000L;
    private final Context context;
    private final SharedPreferences cache;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Executor worker = Executors.newSingleThreadExecutor();
    private final Set<Runnable> listeners = new HashSet<>();
    private List<Entry> rows = Collections.emptyList();
    private long fetchedAt;
    private String error = "";
    private SettableFuture<Boolean> loading;

    record Entry(String id, String title, String artist, int previous) {
        JSONObject json() throws JSONException {
            return new JSONObject().put("id", id).put("title", title).put("artist", artist).put("previous", previous);
        }
    }

    KoreaChart(Context context) {
        this.context = context;
        cache = context.getSharedPreferences("korea_chart", Context.MODE_PRIVATE);
        try {
            JSONArray saved = new JSONArray(cache.getString("tracks", "[]"));
            if (saved.length() != 100) return;
            var restored = new ArrayList<Entry>();
            for (int i = 0; i < saved.length(); i++) {
                var e = saved.getJSONObject(i);
                restored.add(new Entry(e.getString("id"), e.getString("title"), e.getString("artist"), e.optInt("previous")));
            }
            rows = restored;
            fetchedAt = cache.getLong("time", 0);
        } catch (JSONException ignored) {}
    }

    void addListener(Runnable listener) { listeners.add(listener); }
    void removeListener(Runnable listener) { listeners.remove(listener); }
    boolean hasData() { return !rows.isEmpty(); }

    // Share one refresh between phone and car. Publish the new list atomically on the main thread.
    ListenableFuture<Boolean> refresh(boolean force) {
        if (loading != null) return Futures.nonCancellationPropagating(loading);
        long age = System.currentTimeMillis() - fetchedAt;
        if (!force && hasData() && age >= 0 && age < TTL) return Futures.immediateFuture(true);
        SettableFuture<Boolean> result = SettableFuture.create();
        loading = result;
        error = "";
        worker.execute(() -> {
            try {
                List<Entry> downloaded = parse(fetch());
                main.post(() -> complete(result, downloaded, ""));
            } catch (JSONException | IllegalArgumentException e) {
                main.post(() -> complete(result, null, "Apple Music에서 100곡 전체를 확인하지 못했습니다."));
            } catch (IOException | RuntimeException e) {
                main.post(() -> complete(result, null, "Apple Music에 연결할 수 없습니다. 네트워크를 확인하세요."));
            }
        });
        return Futures.nonCancellationPropagating(result);
    }

    private void complete(SettableFuture<Boolean> result, List<Entry> downloaded, String message) {
        error = message;
        loading = null;
        if (downloaded != null) {
            try {
                List<Entry> next = compare(downloaded, rows);
                JSONArray saved = new JSONArray();
                for (Entry entry : next) saved.put(entry.json());
                long now = System.currentTimeMillis();
                cache.edit().putLong("time", now).putString("tracks", saved.toString()).apply();
                fetchedAt = now;
                rows = next;
            } catch (JSONException e) {
                error = "순위 정보를 저장하지 못했습니다.";
            }
        }
        result.set(hasData());
        for (Runnable listener : new ArrayList<>(listeners)) listener.run();
    }

    private static String fetch() throws IOException {
        return fetch(new URL(SOURCE), 2);
    }

    private static String fetch(URL url, int redirects) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestProperty("Accept-Language", "ko-KR,ko;q=0.9");
        connection.setRequestProperty("Accept", "text/html");
        connection.setConnectTimeout(7000);
        connection.setReadTimeout(10000);
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        try {
            int code = connection.getResponseCode();
            if (code >= 300 && code < 400 && redirects > 0 && connection.getHeaderField("Location") != null) {
                URL next = new URL(url, connection.getHeaderField("Location"));
                if ("https".equals(next.getProtocol()) && "music.apple.com".equalsIgnoreCase(next.getHost())
                        && next.getPath().endsWith("/" + PLAYLIST)) return fetch(next, redirects - 1);
            }
            if (code != 200) throw new IOException("Chart unavailable");
            try (var stream = connection.getInputStream(); var buffer = new ByteArrayOutputStream()) {
                byte[] block = new byte[16384];
                for (int n; (n = stream.read(block)) != -1;) {
                    if (buffer.size() + n > 4 * 1024 * 1024) throw new IOException("Chart too large");
                    buffer.write(block, 0, n);
                }
                return buffer.toString(StandardCharsets.UTF_8.name());
            }
        } finally { connection.disconnect(); }
    }

    // The public page contains an ordered JSON track list. Reject partial or unrelated pages.
    static List<Entry> parse(String html) throws JSONException {
        Matcher data = DATA.matcher(html);
        if (!data.find()) throw new JSONException("Missing playlist metadata");
        var pages = new JSONObject(data.group(1)).getJSONArray("data");
        for (int p = 0; p < pages.length(); p++) {
            var page = pages.getJSONObject(p);
            if (!PLAYLIST.equals(page.getJSONObject("intent").getJSONObject("contentDescriptor")
                    .getJSONObject("identifiers").optString("storeAdamID"))) continue;
            var sections = page.getJSONObject("data").getJSONArray("sections");
            for (int s = 0; s < sections.length(); s++) {
                JSONObject section = sections.getJSONObject(s);
                if (!"trackLockup".equals(section.optString("itemKind"))) continue;
                JSONArray items = section.getJSONArray("items");
                if (items.length() != 100) continue;
                List<Entry> entries = new ArrayList<>();
                Set<String> ids = new HashSet<>();
                for (int i = 0; i < items.length(); i++) {
                    var row = items.getJSONObject(i);
                    String title = row.optString("title", "").trim();
                    String artist = row.optString("artistName", "").trim();
                    String id = row.getJSONObject("contentDescriptor").getJSONObject("identifiers").getString("storeAdamID");
                    if (!id.matches("[0-9]{1,20}") || !ids.add(id) || title.isEmpty() || title.length() > 500
                            || artist.isEmpty() || artist.length() > 500 || row.optInt("rankingText", -1) != i + 1)
                        throw new JSONException("Invalid ranking");
                    entries.add(new Entry(id, title, artist, 0));
                }
                return entries;
            }
        }
        throw new JSONException("Korean TOP 100 missing");
    }

    static List<Entry> compare(List<Entry> fresh, List<Entry> saved) {
        if (saved.isEmpty()) return fresh;
        Map<String, Integer> previous = new HashMap<>();
        for (int i = 0; i < saved.size(); i++) previous.put(saved.get(i).id(), i + 1);
        boolean changed = false;
        for (int i = 0; i < fresh.size(); i++) if (!fresh.get(i).id().equals(saved.get(i).id())) changed = true;
        List<Entry> updated = new ArrayList<>();
        for (int i = 0; i < fresh.size(); i++) {
            Entry e = fresh.get(i);
            int before = changed ? previous.getOrDefault(e.id(), -1) : saved.get(i).previous();
            updated.add(new Entry(e.id(), e.title(), e.artist(), before));
        }
        return updated;
    }

    Uri link(String id) {
        if (id.isEmpty()) return Uri.parse(SOURCE);
        for (Entry entry : rows) {
            if (entry.id().equals(id) && id.matches("[0-9]{1,20}"))
                return Uri.parse("https://music.apple.com/kr/song/" + id);
        }
        return Uri.parse(SOURCE);
    }

    // No library data leaves the device. A shared title alone cannot establish a match.
    private Map<String, Song> localMatches(AudioLibrary library) {
        Map<String, Song> result = new HashMap<>();
        if (!hasData()) return result;
        var voice = new VoiceQuery(library, context);
        Map<String, List<Song>> titles = new HashMap<>();
        for (Song song : library.snapshot())
            titles.computeIfAbsent(normalize(song.title()), k -> new ArrayList<>()).add(song);
        Set<String> used = new HashSet<>();
        for (var entry : rows) {
            String artist = normalize(entry.artist());
            for (var song : titles.getOrDefault(normalize(entry.title()), Collections.emptyList())) {
                if (voice.sameArtist(song, artist) && used.add(song.id())) {
                    result.put(entry.id(), song);
                    break;
                }
            }
        }
        return result;
    }

    List<Song> queue(AudioLibrary library) {
        var matches = localMatches(library);
        List<Song> songs = new ArrayList<>();
        for (Entry row : rows) {
            Song song = matches.get(row.id());
            if (song != null) songs.add(song);
        }
        return songs;
    }

    JSONObject view(AudioLibrary library) throws JSONException {
        var matches = localMatches(library);
        var list = new JSONArray();
        for (Entry row : rows) {
            Song song = matches.get(row.id());
            list.put(row.json().put("rank", list.length() + 1).put("localId", song == null ? "" : song.id()));
        }
        return new JSONObject().put("tracks", list).put("time", fetchedAt).put("error", error)
                .put("loading", loading != null).put("localCount", matches.size());
    }
}
