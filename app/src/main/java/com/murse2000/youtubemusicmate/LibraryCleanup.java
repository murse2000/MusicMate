package com.murse2000.youtubemusicmate;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import androidx.documentfile.provider.DocumentFile;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 라이브러리 정리 검사: 사라진 파일, 목록에 없는 MP3 파일, 중복 곡을 찾는다.
 */
final class LibraryCleanup {
    private LibraryCleanup() { }

    static JSONObject scan(Context context, AudioLibrary library) {
        JSONArray missing = new JSONArray();
        ContentResolver resolver = context.getContentResolver();
        List<AudioLibrary.Song> songs = library.snapshot();
        for (AudioLibrary.Song song : songs) {
            if (!readable(resolver, song.uri())) {
                missing.put(entry(song.id(), song.title(), song.artist(), song.uri().toString()));
            }
        }
        JSONArray untracked = new JSONArray();
        addUntrackedFromDownloads(context, library, untracked);
        addUntrackedFromFolder(context, library, untracked);
        JSONArray duplicates = findDuplicates(songs);
        try {
            return new JSONObject().put("scanned", true).put("scanning", false)
                    .put("missing", missing).put("untracked", untracked)
                    .put("duplicateGroups", duplicates);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean readable(ContentResolver resolver, Uri uri) {
        try (ParcelFileDescriptor descriptor = resolver.openFileDescriptor(uri, "r")) {
            return descriptor != null;
        } catch (Exception e) {
            return false;
        }
    }

    private static void addUntrackedFromDownloads(Context context, AudioLibrary library, JSONArray out) {
        Uri downloads = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        String filter = MediaStore.Downloads.RELATIVE_PATH + " = ? AND " + MediaStore.Downloads.MIME_TYPE + " = ? AND "
                + MediaStore.Downloads.IS_PENDING + " = 0";
        String[] args = {Environment.DIRECTORY_DOWNLOADS + "/YoutubeMusicMate/", "audio/mpeg"};
        try (Cursor cursor = context.getContentResolver().query(downloads,
                new String[] {MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME},
                filter, args, null)) {
            if (cursor == null) return;
            while (cursor.moveToNext()) {
                Uri uri = ContentUris.withAppendedId(downloads, cursor.getLong(0));
                if (library.find(uri) != null) continue;
                out.put(untrackedEntry(uri.toString(), cursor.getString(1)));
            }
        } catch (Exception ignored) {
        }
    }

    private static void addUntrackedFromFolder(Context context, AudioLibrary library, JSONArray out) {
        SharedPreferences prefs = context.getSharedPreferences("music", Context.MODE_PRIVATE);
        String folder = prefs.getString("folder", "");
        if (folder.isEmpty()) return;
        try {
            DocumentFile directory = DocumentFile.fromTreeUri(context, Uri.parse(folder));
            if (directory == null || !directory.isDirectory()) return;
            DocumentFile[] files = directory.listFiles();
            for (DocumentFile file : files) {
                if (!file.isFile()) continue;
                String name = file.getName() == null ? "" : file.getName();
                String type = file.getType() == null ? "" : file.getType();
                if (!"audio/mpeg".equals(type) && !name.toLowerCase(Locale.ROOT).endsWith(".mp3")) continue;
                Uri uri = file.getUri();
                if (library.find(uri) != null) continue;
                out.put(untrackedEntry(uri.toString(), name));
            }
        } catch (Exception ignored) {
        }
    }

    private static JSONArray findDuplicates(List<AudioLibrary.Song> songs) {
        Map<String, List<AudioLibrary.Song>> groups = new LinkedHashMap<>();
        for (AudioLibrary.Song song : songs) {
            String key = duplicateKey(song);
            if (key == null) continue;
            groups.computeIfAbsent(key, k -> new ArrayList<>()).add(song);
        }
        JSONArray result = new JSONArray();
        for (List<AudioLibrary.Song> group : groups.values()) {
            if (group.size() < 2) continue;
            AudioLibrary.Song keep = chooseKeeper(group);
            JSONArray remove = new JSONArray();
            for (AudioLibrary.Song song : group) {
                if (song.id().equals(keep.id())) continue;
                remove.put(entry(song.id(), song.title(), song.artist(), song.uri().toString()));
            }
            try {
                result.put(new JSONObject()
                        .put("keep", entry(keep.id(), keep.title(), keep.artist(), keep.uri().toString()))
                        .put("remove", remove));
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
        }
        return result;
    }

    private static String duplicateKey(AudioLibrary.Song song) {
        if (song.title().trim().isEmpty() || song.duration() <= 0) return null;
        String title = song.title().trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        String artist = song.artist().trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        return title + "|" + artist + "|" + Math.round(song.duration() / 1000.0);
    }

    private static AudioLibrary.Song chooseKeeper(List<AudioLibrary.Song> group) {
        AudioLibrary.Song best = group.get(0);
        for (AudioLibrary.Song song : group) {
            if (betterKeeper(song, best)) best = song;
        }
        return best;
    }

    private static boolean betterKeeper(AudioLibrary.Song candidate, AudioLibrary.Song current) {
        if (candidate.synced() != current.synced()) return candidate.synced();
        if (candidate.lyrics() != current.lyrics()) return candidate.lyrics();
        if (candidate.playCount() != current.playCount()) return candidate.playCount() > current.playCount();
        return candidate.addedAt() < current.addedAt();
    }

    private static JSONObject entry(String id, String title, String artist, String uri) {
        try {
            return new JSONObject().put("id", id).put("title", title).put("artist", artist).put("uri", uri);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JSONObject untrackedEntry(String uri, String name) {
        try {
            return new JSONObject().put("uri", uri).put("name", name == null ? "음악" : name);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
