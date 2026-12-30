package com.murse2000.youtubemusicmate;

import android.content.Context;
import android.content.SharedPreferences;
import com.murse2000.youtubemusicmate.AudioLibrary.Song;
import com.murse2000.youtubemusicmate.KoreaChart.Entry;
import java.util.*;
import java.util.regex.Pattern;
import static com.murse2000.youtubemusicmate.CarSearch.normalize;

final class ChartMatches {
    private static final Pattern FEATURE = Pattern.compile(
            "(?iu)\\s*[(\\[]\\s*(?:feat\\.?|ft\\.?|featuring|피처링)\\s*[^)\\]]+[)\\]]|\\s+(?:feat\\.?|ft\\.?|featuring)\\s+.*$");
    private static final Pattern SPLIT = Pattern.compile("(?iu)\\s*(?:,|&|×|\\s+x\\s+|\\s+feat\\.?\\s+)\\s*");
    private final Map<String, List<Song>> titles = new HashMap<>();
    private final Map<String, Song> byId = new LinkedHashMap<>();
    private final VoiceQuery voice;
    private final SharedPreferences prefs;

    ChartMatches(Context context, AudioLibrary library, SharedPreferences prefs) {
        voice = new VoiceQuery(library, context);
        this.prefs = prefs;
        for (Song song : library.snapshot()) {
            byId.put(song.id(), song);
            titles.computeIfAbsent(title(song.title()), k -> new ArrayList<>()).add(song);
        }
    }

    private static String title(String name) {
        return normalize(FEATURE.matcher(name).replaceAll(""));
    }

    private String artist(String name) {
        return voice.artist(name);
    }

    private boolean compatible(String left, String right) {
        String a = artist(left), b = artist(right);
        if (a.isEmpty() || b.isEmpty()) return false;
        if (a.equals(b)) return true;
        String[] one = SPLIT.split(left), two = SPLIT.split(right);
        if (one.length == 0 || two.length == 0) return false;
        // A featured artist may be omitted. Don't merge two different collaborations.
        return (one.length == 1 || two.length == 1) && artist(one[0]).equals(artist(two[0]));
    }

    Song match(Entry entry) {
        String mapped = prefs.getString("link." + entry.id(), "");
        if ("-".equals(mapped)) return null;
        if (byId.containsKey(mapped)) return byId.get(mapped);
        String title = title(entry.title());
        if (title.isEmpty()) return null;
        Song match = null;
        boolean ambiguous = false;
        for (Song song : titles.getOrDefault(title, Collections.emptyList())) {
            if (!compatible(song.artist(), entry.artist())) continue;
            if (normalize(song.title()).equals(normalize(entry.title()))
                    && artist(song.artist()).equals(artist(entry.artist()))) return song;
            if (match != null) ambiguous = true;
            match = song;
        }
        return ambiguous ? null : match;
    }

    List<String> candidates(Entry entry) {
        String key = title(entry.title());
        List<String> similar = new ArrayList<>();
        for (Song song : byId.values()) {
            String value = title(song.title());
            if (key.isEmpty() || value.isEmpty()) continue;
            if (value.equals(key) || (compatible(song.artist(), entry.artist()) &&
                    (CarSearch.near(key, value) || value.contains(key) || key.contains(value)))) {
                similar.add(song.id());
                if (similar.size() >= 8) break;
            }
        }
        return similar;
    }
}
