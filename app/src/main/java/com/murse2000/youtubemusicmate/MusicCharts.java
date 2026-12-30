package com.murse2000.youtubemusicmate;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.LruCache;
import com.murse2000.youtubemusicmate.AudioLibrary.Song;
import com.murse2000.youtubemusicmate.KoreaChart.Entry;
import com.murse2000.youtubemusicmate.KoreaChart.Region;
import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;

final class MusicCharts {
    private final Context context;
    private final SharedPreferences prefs;
    private final Map<Region, KoreaChart> feeds = new EnumMap<>(Region.class);
    private final LruCache<String, byte[]> covers = new LruCache<>(120);

    private volatile ChartMatches matcher;
    void invalidate() { matcher = null; }
    private ChartMatches matcher(AudioLibrary library) {
        synchronized (library) {
            if (matcher == null) matcher = new ChartMatches(context, library, prefs);
            return matcher;
        }
    }

    List<AudioLibrary.Playlist> automatic(AudioLibrary library) {
        List<AudioLibrary.Playlist> lists = new ArrayList<>();
        for (Region region : Region.values()) {
            if (!feed(region).hasData()) continue;
            List<String> ids = new ArrayList<>();
            for (Song song : queue(library, region, 100, false)) ids.add(song.id());
            lists.add(new AudioLibrary.Playlist("chart-" + region.name(), region.label + " TOP 100 · 자동", ids));
        }
        return lists;
    }

    MusicCharts(Context context) {
        this.context = context;
        prefs = context.getSharedPreferences("chart_library", Context.MODE_PRIVATE);
        for (Region region : Region.values()) feeds.put(region, new KoreaChart(context, region));
    }

    void addListener(Runnable r) { for (var chart : feeds.values()) chart.addListener(r); }
    void removeListener(Runnable r) { for (var chart : feeds.values()) chart.removeListener(r); }
    KoreaChart feed(Region region) { return feeds.get(region); }
    boolean hasData() { for (var chart : feeds.values()) if (chart.hasData()) return true; return false; }
    void refreshSaved() { for (var chart : feeds.values()) if (chart.hasData()) chart.refresh(false); }

    private List<Entry> entries(Region region) {
        List<Entry> all = new ArrayList<>(feed(region).rows);
        Set<String> ids = new HashSet<>();
        for (Entry entry : all) ids.add(entry.id());
        for (String key : prefs.getAll().keySet()) {
            if (!key.startsWith("wish." + region.name() + ".")) continue;
            try {
                Entry entry = Entry.read(new JSONObject(prefs.getString(key, "")));
                if (ids.add(entry.id())) all.add(entry);
            } catch (JSONException ignored) {}
        }
        return all;
    }

    Entry find(Region region, String id) {
        for (Entry e : feed(region).rows) if (id.equals(e.id())) return e;
        String raw = prefs.getString(wishKey(region, id), "");
        if (!raw.isEmpty()) try { return Entry.read(new JSONObject(raw)); } catch (JSONException ignored) {}
        return null;
    }

    private static String wishKey(Region region, String id) { return "wish." + region.name() + "." + id; }

    void edit(Region region, String action, String id, String localId, AudioLibrary library) throws JSONException {
        Entry entry = find(region, id);
        if (entry == null) return;
        var editor = prefs.edit();
        if (action.equals("wish")) {
            String key = wishKey(region, id);
            if (prefs.contains(key)) editor.remove(key);
            else editor.putString(key, entry.json().toString());
        } else if (action.equals("linkTrack")) {
            if (localId.isEmpty()) editor.remove("link." + id);
            else if (localId.equals("-") || library.find(localId) != null) editor.putString("link." + id, localId);
        }
        editor.apply();
    }

    Uri link(Region region, String id) {
        if (id.matches("[0-9]{1,20}") && find(region, id) != null)
            return Uri.parse("https://music.apple.com/" + region.store + "/song/" + id);
        return Uri.parse(region.source);
    }

    List<Song> queue(AudioLibrary library) { return queue(library, Region.KR, 100, false); }

    List<Song> queue(AudioLibrary library, Region region, int limit, boolean freshOnly) {
        List<Song> songs = new ArrayList<>();
        var rows = feed(region).rows;
        if (rows.isEmpty()) return songs;
        ChartMatches matches = matcher(library);
        Set<String> used = new HashSet<>();
        for (int i = 0; i < Math.min(rows.size(), limit); i++) {
            Entry entry = rows.get(i);
            if (freshOnly && entry.previous() != -1) continue;
            Song song = matches.match(entry);
            if (song != null && used.add(song.id())) {
                Song current = library.find(song.id());
                if (current != null) songs.add(current);
            }
        }
        return songs;
    }

    JSONObject view(AudioLibrary library, Region region) throws JSONException {
        var matches = matcher(library);
        var chart = feed(region);
        var list = new JSONArray();
        Set<String> used = new HashSet<>();
        int rank = 0;
        for (Entry row : entries(region)) {
            Song song = matches.match(row);
            boolean ranked = ++rank <= chart.rows.size();
            if (ranked && song != null) used.add(song.id());
            list.put(row.json().put("rank", ranked ? rank : 0).put("localId", song == null ? "" : song.id())
                    .put("manual", prefs.contains("link." + row.id()))
                    .put("wish", prefs.contains(wishKey(region,row.id()))));
        }
        return chart.status().put("tracks", list).put("localCount", used.size());
    }

    JSONObject detail(AudioLibrary library, Region region, String id) throws JSONException {
        Entry entry = find(region, id);
        var data = new JSONObject().put("id", id).put("region", region.name()).put("days", feed(region).trend(id));
        if (entry != null) data.put("candidates", new JSONArray(matcher(library).candidates(entry)));
        return data;
    }

    // The WebView asks by chart ID only. Never forward a caller-supplied URL.
    byte[] artwork(Region region, String id) {
        Entry e = find(region, id);
        if (e == null || e.art().isEmpty()) return null;
        byte[] cached = covers.get(e.art());
        if (cached != null) return cached;
        try {
            URL url = new URL(e.art());
            if (!url.getProtocol().equals("https") || !url.getHost().matches("is[0-9]+-ssl\\.mzstatic\\.com")
                    || url.getPort() != -1 || url.getUserInfo() != null || !url.getPath().startsWith("/image/thumb/")) return null;
            var http = (HttpURLConnection) url.openConnection();
            http.setConnectTimeout(4000);
            http.setReadTimeout(5000);
            http.setInstanceFollowRedirects(false);
            try {
                if (http.getResponseCode() != 200 || !"image/jpeg".equalsIgnoreCase(http.getContentType())) return null;
                try (InputStream in = http.getInputStream(); var out = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[8192];
                    for (int n; (n = in.read(buf)) != -1;) {
                        if (out.size() + n > 180000) return null;
                        out.write(buf,0,n);
                    }
                    byte[] image = out.toByteArray();
                    covers.put(e.art(), image);
                    return image;
                }
            } finally { http.disconnect(); }
        } catch (IOException | RuntimeException ignored) { return null; }
    }

    JSONObject backup() throws JSONException { return new JSONObject(prefs.getAll()); }

    boolean restore(JSONObject data, Map<String, String> mapping) {
        if (data == null) return false;
        var editor = prefs.edit();
        int changed = 0;
        for (Iterator<String> keys = data.keys(); keys.hasNext() && changed < 2000;) {
            String key = keys.next();
            if (prefs.contains(key)) continue;
            String value = data.optString(key);
            if (key.matches("link\\.[0-9]{1,20}")) {
                if (!value.equals("-") && !mapping.containsKey(value)) continue;
                editor.putString(key, mapping.getOrDefault(value, value));
            } else if (key.matches("wish\\.(KR|US|JP|GLOBAL)\\.[0-9]{1,20}") && value.length() <= 4000) {
                try {
                    Entry e = Entry.read(new JSONObject(value));
                    if (!key.endsWith("." + e.id()) || !e.id().matches("[0-9]{1,20}")) continue;
                    editor.putString(key, e.json().toString());
                } catch (JSONException invalid) { continue; }
            } else continue;
            changed++;
        }
        editor.apply();
        return changed > 0;
    }
}
