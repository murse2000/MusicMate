package com.murse2000.youtubemusicmate;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.util.ArrayList;
import java.util.List;

/**
 * M3U/M3U8 재생목록 텍스트 생성·해석.
 */
final class M3u {
    static final class Entry {
        String title = "";
        String artist = "";
        String location = "";
        int durationSec;
    }

    private M3u() { }

    static String build(Context context, String playlistName, List<AudioLibrary.Song> songs) {
        StringBuilder out = new StringBuilder("#EXTM3U\n");
        if (playlistName != null && !playlistName.trim().isEmpty()) {
            out.append("#PLAYLIST:").append(clean(playlistName)).append('\n');
        }
        ContentResolver resolver = context.getContentResolver();
        for (AudioLibrary.Song song : songs) {
            String name = displayName(resolver, song.uri());
            if (name.isEmpty()) name = clean(song.title()) + ".mp3";
            String artist = song.artist() == null ? "" : song.artist();
            String title = song.title() == null ? "" : song.title();
            String label = artist.isEmpty() ? title : artist + " - " + title;
            out.append("#EXTINF:").append(Math.max(0, Math.round(song.duration() / 1000.0)))
                    .append(',').append(clean(label)).append('\n');
            out.append(name).append('\n');
        }
        return out.toString();
    }

    static String playlistName(String text, String fallback) {
        if (text != null) {
            for (String line : text.split("\\r?\\n")) {
                String trimmed = line.trim();
                if (trimmed.regionMatches(true, 0, "#PLAYLIST:", 0, 10)) {
                    String name = trimmed.substring(10).trim();
                    if (!name.isEmpty()) return name;
                }
            }
        }
        return fallback == null || fallback.isEmpty() ? "가져온 플레이리스트" : fallback;
    }

    static List<Entry> parse(String text) {
        List<Entry> entries = new ArrayList<>();
        if (text == null) return entries;
        Entry pending = null;
        for (String raw : text.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXTINF:")) {
                pending = new Entry();
                String body = line.substring(8);
                int comma = body.indexOf(',');
                String duration = comma >= 0 ? body.substring(0, comma).trim() : "";
                try {
                    pending.durationSec = Integer.parseInt(duration);
                } catch (NumberFormatException ignored) { }
                String label = comma >= 0 ? body.substring(comma + 1).trim() : "";
                int dash = label.indexOf(" - ");
                if (dash > 0) {
                    pending.artist = label.substring(0, dash).trim();
                    pending.title = label.substring(dash + 3).trim();
                } else {
                    pending.title = label;
                }
                continue;
            }
            if (line.startsWith("#")) continue;
            Entry entry = pending != null ? pending : new Entry();
            entry.location = line;
            entries.add(entry);
            pending = null;
        }
        return entries;
    }

    static String baseName(String fileName) {
        if (fileName == null) return "";
        String name = fileName;
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) name = name.substring(slash + 1);
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        return name.trim();
    }

    private static String clean(String value) {
        return value == null ? "" : value.replace('\r', ' ').replace('\n', ' ').trim();
    }

    private static String displayName(ContentResolver resolver, Uri uri) {
        try (Cursor cursor = resolver.query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getString(0);
        } catch (RuntimeException ignored) { }
        String last = uri.getLastPathSegment();
        return last == null ? "" : last;
    }
}
