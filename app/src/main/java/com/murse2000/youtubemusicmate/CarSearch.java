package com.murse2000.youtubemusicmate;

import android.os.Bundle;
import android.provider.MediaStore;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Pattern;

final class CarSearch {
    private static final Pattern SEPARATORS = Pattern.compile("[\\p{Z}\\p{P}\\s]+");
    private static final Pattern PLAY_REQUEST = Pattern.compile(
            "(?:을|를)?(?:재생(?:해(?:줘|주세요)?)?|틀어(?:줘|주세요)?|들려(?:줘|주세요)?)$");
    private static final Pattern MEDIA_SUFFIX = Pattern.compile("(?:의?(?:노래|음악)|앨범)$");
    private static final String PLAYLIST_SUFFIX = "플레이리스트";

    private final AudioLibrary library;

    CarSearch(AudioLibrary library) { this.library = library; }

    List<AudioLibrary.Playlist> playlists(String query) {
        String key = normalize(query);
        if (key.isEmpty()) return Collections.emptyList();
        return matches(library.playlists(), AudioLibrary.Playlist::name, key);
    }

    List<AudioLibrary.Song> songs(String query) {
        if (query.trim().isEmpty()) return library.snapshot();
        return songsForKey(normalize(query));
    }

    boolean isGeneralRequest(String query, Bundle extras) {
        if (hasStructuredTarget(extras)) return false;
        String target = spokenTarget(query);
        return query.trim().isEmpty() || (!normalize(query).isEmpty() && target.isEmpty())
                || "음악".equals(target) || "노래".equals(target);
    }

    List<AudioLibrary.Song> playback(String query, Bundle extras) {
        String playlist = normalize(extra(extras, MediaStore.EXTRA_MEDIA_PLAYLIST));
        if (!playlist.isEmpty()) return requestedPlaylist(playlist);

        List<AudioLibrary.Song> catalog = library.snapshot();
        String title = normalize(extra(extras, MediaStore.EXTRA_MEDIA_TITLE));
        String artist = normalize(extra(extras, MediaStore.EXTRA_MEDIA_ARTIST));
        String album = normalize(extra(extras, MediaStore.EXTRA_MEDIA_ALBUM));
        if (!artist.isEmpty()) catalog = matches(catalog, AudioLibrary.Song::artist, artist);
        if (!album.isEmpty()) catalog = matches(catalog, AudioLibrary.Song::album, album);
        if (!title.isEmpty()) catalog = matches(catalog, AudioLibrary.Song::title, title);
        if (hasStructuredTarget(extras) && !catalog.isEmpty()) return catalog;

        String key = normalize(query);
        String target = spokenTarget(query);
        if (target.endsWith(PLAYLIST_SUFFIX)) return requestedPlaylist(target);
        for (AudioLibrary.Playlist list : library.playlists()) {
            String name = normalize(list.name());
            if (name.equals(key) || name.equals(target)) return library.playlistSongs(list.id());
        }
        List<AudioLibrary.Song> songs = songsForKey(key);
        if (songs.isEmpty() && !target.equals(key)) songs = songsForKey(target);
        return songs.isEmpty() ? songsForKey(MEDIA_SUFFIX.matcher(target).replaceFirst("")) : songs;
    }

    private List<AudioLibrary.Song> requestedPlaylist(String name) {
        List<AudioLibrary.Song> tracks = playlistTracks(name);
        if (tracks.isEmpty() && name.endsWith(PLAYLIST_SUFFIX)) {
            return playlistTracks(name.substring(0, name.length() - PLAYLIST_SUFFIX.length()));
        }
        return tracks;
    }

    private List<AudioLibrary.Song> playlistTracks(String key) {
        if (key.isEmpty()) return Collections.emptyList();
        List<AudioLibrary.Playlist> candidates = matches(library.playlists(), AudioLibrary.Playlist::name, key);
        if (candidates.isEmpty()) return Collections.emptyList();
        AudioLibrary.Playlist first = candidates.get(0);
        if (candidates.size() == 1 || normalize(first.name()).equals(key)) return library.playlistSongs(first.id());
        return Collections.emptyList();
    }

    private List<AudioLibrary.Song> songsForKey(String key) {
        if (key.isEmpty()) return Collections.emptyList();
        List<AudioLibrary.Song> exact = new ArrayList<>();
        List<AudioLibrary.Song> partial = new ArrayList<>();
        for (AudioLibrary.Song song : library.snapshot()) {
            String title = normalize(song.title());
            String artist = normalize(song.artist());
            String album = normalize(song.album());
            if (title.equals(key) || artist.equals(key) || album.equals(key)) exact.add(song);
            else if ((title + artist + album).contains(key)) partial.add(song);
        }
        exact.addAll(partial);
        return exact;
    }

    private static <T> List<T> matches(List<T> catalog, Function<T, String> name, String key) {
        List<T> exact = new ArrayList<>();
        List<T> partial = new ArrayList<>();
        for (T entry : catalog) {
            String value = normalize(name.apply(entry));
            if (value.equals(key)) exact.add(entry);
            else if (value.contains(key)) partial.add(entry);
        }
        return exact.isEmpty() ? partial : exact;
    }

    private static boolean hasStructuredTarget(Bundle extras) {
        return !extra(extras, MediaStore.EXTRA_MEDIA_PLAYLIST).isEmpty()
                || !extra(extras, MediaStore.EXTRA_MEDIA_TITLE).isEmpty()
                || !extra(extras, MediaStore.EXTRA_MEDIA_ARTIST).isEmpty()
                || !extra(extras, MediaStore.EXTRA_MEDIA_ALBUM).isEmpty();
    }

    private static String extra(Bundle extras, String name) {
        if (extras == null) return "";
        String value = extras.getString(name);
        return value == null ? "" : value.trim();
    }

    private static String spokenTarget(String query) {
        return PLAY_REQUEST.matcher(normalize(query)).replaceFirst("");
    }

    private static String normalize(String text) {
        String folded = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return SEPARATORS.matcher(folded).replaceAll("");
    }
}
