package com.murse2000.youtubemusicmate;


import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.SettableFuture;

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

/** A single storefront feed. The original Korean feed retains its local cache across upgrades. */
final class KoreaChart {
    static final String SCOPE = "koreaTop100";
    static final String PLAYLIST = "pl.d3d10c32fbc540b38e266367dc8cb00c";
    static final String SOURCE = "https://music.apple.com/kr/playlist/"
            + "%EC%98%A4%EB%8A%98%EC%9D%98-top-100-%EB%8C%80%ED%95%9C%EB%AF%BC%EA%B5%AD/" + PLAYLIST;
    private static final Pattern DATA = Pattern.compile(
            "<script\\b[^>]*\\bid\\s*=\\s*[\"']?serialized-server-data[\"']?[^>]*>(.*?)</script>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final long TTL = 6 * 60 * 60 * 1000L;
    enum Region {
        KR("한국", "kr", PLAYLIST, SOURCE),
        US("미국", "us", "pl.606afcbb70264d2eb2b51d8dbcfa6a12", "top-100-usa"),
        JP("일본", "jp", "pl.043a2c9876114d95a4659988497567be", "top-100-japan"),
        GLOBAL("글로벌", "us", "pl.d25f5d1181894928af76c85c967f8f31", "top-100-global");

        final String label, store, playlist, source;
        Region(String label, String store, String playlist, String slug) {
            this.label = label;
            this.store = store;
            this.playlist = playlist;
            this.source = slug.startsWith("https:") ? slug : "https://music.apple.com/" + store + "/playlist/" + slug + "/" + playlist;
        }

        static Region from(String value) {
            for (Region r : values()) if (r.name().equalsIgnoreCase(value)) return r;
            return KR;
        }
    }
    final Region region;
    private final SharedPreferences cache;
    private final Handler main = new Handler(Looper.getMainLooper());
    private static final Executor worker = Executors.newFixedThreadPool(2);
    private final Set<Runnable> listeners = new HashSet<>();
    volatile List<Entry> rows = Collections.emptyList();
    private long fetchedAt;
    private String error = "";
    private SettableFuture<Boolean> loading;

    record Entry(String id, String title, String artist, int previous, String art) {
        static Entry read(JSONObject e) throws JSONException {
            return new Entry(e.getString("id"), e.getString("title"), e.getString("artist"),
                    e.optInt("previous"), e.optString("art"));
        }
        JSONObject json() throws JSONException {
            return new JSONObject().put("id", id).put("title", title).put("artist", artist).put("previous", previous).put("art", art);
        }
    }

    KoreaChart(Context context, Region region) {
        this.region = region;
        cache = context.getSharedPreferences(region == Region.KR ? "korea_chart" : "chart_" + region.name(), Context.MODE_PRIVATE);
        try {
            JSONArray saved = new JSONArray(cache.getString("tracks", "[]"));
            if (saved.length() != 100) return;
            var restored = new ArrayList<Entry>();
            for (int i = 0; i < saved.length(); i++) {
                var e = saved.getJSONObject(i);
                restored.add(Entry.read(e));
            }
            rows = restored;
            fetchedAt = cache.getLong("time", 0);
            if (!cache.contains("hasArt")) {
                if (fetchedAt > 0) saveDay(cache.edit(), rows, fetchedAt).apply();
                // Fetch thumbnail URLs on the first refresh after upgrading from 0.18.2.
            }
        } catch (JSONException ignored) {}
    }

    void addListener(Runnable listener) { listeners.add(listener); }
    void removeListener(Runnable listener) { listeners.remove(listener); }
    boolean hasData() { return !rows.isEmpty(); }

    // Share one refresh between phone and car. Publish the new list atomically on the main thread.
    ListenableFuture<Boolean> refresh(boolean force) {
        if (loading != null) return Futures.nonCancellationPropagating(loading);
        long age = System.currentTimeMillis() - fetchedAt;
        if (!force && cache.getBoolean("hasArt", false) && hasData() && age >= 0 && age < TTL) return Futures.immediateFuture(true);
        SettableFuture<Boolean> result = SettableFuture.create();
        loading = result;
        error = "";
        worker.execute(() -> {
            try {
                List<Entry> downloaded = parse(fetch(), region);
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
                saveDay(cache.edit(), next, now).putLong("time", now).putString("tracks", saved.toString())
                        .putBoolean("hasArt", true).apply();
                fetchedAt = now;
                rows = next;
            } catch (JSONException e) {
                error = "순위 정보를 저장하지 못했습니다.";
            }
        }
        result.set(hasData());
        for (Runnable listener : new ArrayList<>(listeners)) listener.run();
    }

    private String fetch() throws IOException {
        return fetch(new URL(region.source), 2);
    }

    private String fetch(URL url, int redirects) throws IOException {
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
                        && next.getPath().endsWith("/" + region.playlist)) return fetch(next, redirects - 1);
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
    static List<Entry> parse(String html, Region region) throws JSONException {
        Matcher data = DATA.matcher(html);
        if (!data.find()) throw new JSONException("Missing playlist metadata");
        var pages = new JSONObject(data.group(1)).getJSONArray("data");
        for (int p = 0; p < pages.length(); p++) {
            var page = pages.getJSONObject(p);
            if (!region.playlist.equals(page.getJSONObject("intent").getJSONObject("contentDescriptor")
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
                    var art = row.optJSONObject("artwork");
                    var dict = art == null ? null : art.optJSONObject("dictionary");
                    String url = dict == null ? "" : dict.optString("url", "").replace("{w}", "120")
                            .replace("{h}", "120").replace("{f}", "jpg");
                    entries.add(new Entry(id, title, artist, 0, url));
                }
                return entries;
            }
        }
        throw new JSONException("TOP 100 missing");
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
            updated.add(new Entry(e.id(), e.title(), e.artist(), before, e.art()));
        }
        return updated;
    }

    JSONObject status() throws JSONException {
        return new JSONObject().put("region", region.name()).put("regionLabel", region.label)
                .put("time", fetchedAt).put("error", error).put("loading", loading != null);
    }

    private SharedPreferences.Editor saveDay(SharedPreferences.Editor editor, List<Entry> list, long time) {
        long day = java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay();
        JSONArray ids = new JSONArray();
        for (Entry row : list) ids.put(row.id());
        for (String key : cache.getAll().keySet()) {
            if (!key.startsWith("day.")) continue;
            try {
                if (Long.parseLong(key.substring(4)) < day - 29) editor.remove(key);
            } catch (NumberFormatException ignored) { editor.remove(key); }
        }
        return editor.putString("day." + day, ids.toString());
    }

    // null is an unobserved day. 101 means observed but not in that day's Top 100.
    JSONArray trend(String id) {
        long today = java.time.LocalDate.now().toEpochDay();
        JSONArray days = new JSONArray();
        for (long day = today - 29; day <= today; day++) {
            String value = cache.getString("day." + day, "");
            if (value.isEmpty()) { days.put(JSONObject.NULL); continue; }
            try {
                JSONArray ids = new JSONArray(value);
                int rank = 101;
                for (int i = 0; i < ids.length(); i++) {
                    if (id.equals(ids.optString(i))) { rank = i + 1; break; }
                }
                days.put(rank);
            } catch (JSONException e) { days.put(JSONObject.NULL); }
        }
        return days;
    }
}
