package com.murse2000.youtubemusicmate;

import android.os.Bundle;
import android.provider.MediaStore;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Android Auto / Gemini 음성 검색과 재생 요청 해석.
 * Gemini가 해석한 발화는 Media3 {@code onSetMediaItems}의 searchQuery와 MediaStore extras로 전달된다.
 */
final class CarSearch {
    private static final Pattern SEPARATORS = Pattern.compile("[\\p{Z}\\p{P}\\s]+");
    private static final Pattern PLAY_REQUEST = Pattern.compile(
            "(?:을|를|좀)?(?:재생|틀어|들려)(?:해)?(?:줘요|줄래요|주실래요|주세요|보세요|줘|줄래|봐)?$");
    private static final Pattern MEDIA_SUFFIX = Pattern.compile("(?:의?(?:노래|음악)|앨범)$");
    private static final String PLAYLIST_SUFFIX = "플레이리스트";

    // "셔플"이 곡 제목에 들어간 경우(예: Shuffle Dance)를 건드리지 않도록 명령형 표현만 인식한다.
    private static final List<String> SHUFFLE_PHRASES = Arrays.asList(
            "셔플해서", "셔플로", "셔플모드로", "셔플모드", "셔플재생", "셔플틀어", "셔플들려", "셔플해줘", "셔플해",
            "랜덤으로", "랜덤하게", "랜덤모드로", "랜덤모드", "랜덤재생", "랜덤틀어", "랜덤들려",
            "무작위로", "무작위모드로", "무작위모드", "무작위재생", "무작위틀어", "임의로",
            "아무거나", "아무노래나", "아무곡이나", "아무음악이나",
            "shuffleplay", "shuffleall", "shufflemy", "shufflemusic", "shufflesongs",
            "randomplay", "randomly", "playrandom", "playshuffle");
    private static final List<String> SHUFFLE_WORDS = Arrays.asList(
            "셔플해서", "셔플로", "셔플모드로", "셔플모드", "셔플",
            "랜덤으로", "랜덤하게", "랜덤모드로", "랜덤모드", "랜덤",
            "무작위로", "무작위모드로", "무작위모드", "무작위", "임의로",
            "아무음악이나", "아무노래나", "아무곡이나", "아무거나", "shuffle", "randomly", "random");
    private static final List<String> RESUME_WORDS = Arrays.asList(
            "계속", "계속재생", "계속듣기", "이어서", "이어서듣기", "이어", "이어재생", "이어듣기",
            "다시", "다시재생", "resume", "continue", "keep");
    private static final List<String> GENERIC_TARGETS = Arrays.asList(
            "음악", "노래", "곡", "뮤직", "music", "song", "songs", "play", "all");

    private final AudioLibrary library;

    record PlaybackPlan(List<AudioLibrary.Song> songs, boolean shuffle) { }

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

    // AA 검색창에 "최근 재생", "즐겨찾기"처럼 입력했을 때도 모음 목록을 보여준다.
    List<AudioLibrary.Song> collection(String query) {
        String key = normalize(query);
        if (key.isEmpty()) return Collections.emptyList();
        List<AudioLibrary.Song> songs = builtinSongs(stripShuffle(key));
        return songs == null ? Collections.emptyList() : songs;
    }

    boolean isGeneralRequest(String query, Bundle extras) {
        if (hasStructuredTarget(extras)) return false;
        String key = normalize(query);
        if (key.isEmpty()) return true;
        if (isShuffleCommand(key)) return false;
        String target = spokenTarget(key);
        if (target.isEmpty()) return true;
        if (isGenericTarget(target)) return true;
        return isResumeRequest(key, target);
    }

    List<AudioLibrary.Song> playback(String query, Bundle extras) {
        return plan(query, extras).songs();
    }

    PlaybackPlan plan(String query, Bundle extras) {
        String rawKey = normalize(query == null ? "" : query);
        boolean shuffle = isShuffleCommand(rawKey);
        String key = shuffle ? stripShuffle(rawKey) : rawKey;
        String target = spokenTarget(key);
        String rawTarget = spokenTarget(rawKey);

        // 1. Assistant가 플레이리스트로 분류한 extras.
        String playlistExtra = normalize(extra(extras, MediaStore.EXTRA_MEDIA_PLAYLIST));
        if (!playlistExtra.isEmpty()) {
            List<AudioLibrary.Song> tracks = requestedPlaylist(playlistExtra);
            if (tracks.isEmpty()) {
                List<AudioLibrary.Song> builtin = builtinSongs(stripShuffle(playlistExtra));
                if (builtin != null) tracks = builtin;
            }
            if (!tracks.isEmpty()) return new PlaybackPlan(tracks, shuffle);
        }

        // 2. Assistant가 곡·가수·앨범으로 분류한 구조화된 extras.
        List<AudioLibrary.Song> catalog = library.snapshot();
        String title = normalize(extra(extras, MediaStore.EXTRA_MEDIA_TITLE));
        String artist = normalize(extra(extras, MediaStore.EXTRA_MEDIA_ARTIST));
        String album = normalize(extra(extras, MediaStore.EXTRA_MEDIA_ALBUM));
        if (!artist.isEmpty()) catalog = matches(catalog, AudioLibrary.Song::artist, artist);
        if (!album.isEmpty()) catalog = matches(catalog, AudioLibrary.Song::album, album);
        if (!title.isEmpty()) catalog = matches(catalog, AudioLibrary.Song::title, title);
        if (hasStructuredTarget(extras) && !catalog.isEmpty()) return new PlaybackPlan(catalog, shuffle);

        // 3. 사용자 플레이리스트 이름과 정확히 일치하면 사용자 목록을 우선한다.
        List<AudioLibrary.Song> playlist = playlistForQuery(rawKey, rawTarget);
        if (playlist.isEmpty() && shuffle) playlist = playlistForQuery(key, target);
        if (!playlist.isEmpty()) return new PlaybackPlan(playlist, shuffle);

        // 4. 최근 재생·자주 듣는 곡·즐겨찾기·스마트 목록·전체 곡 같은 기본 모음.
        List<AudioLibrary.Song> builtin = builtinSongs(target);
        if (builtin == null && !target.equals(key)) builtin = builtinSongs(key);
        if (builtin != null) return new PlaybackPlan(builtin, shuffle);

        // 5. "셔플해서 틀어줘"·"아무거나 틀어줘"처럼 대상이 없는 셔플 요청은 전체 곡을 섞는다.
        if (shuffle && (target.isEmpty() || isLooseRequest(key) || isGenericTarget(target))) {
            return new PlaybackPlan(library.snapshot(), true);
        }

        // 6. 기존 곡·가수·앨범 검색.
        List<AudioLibrary.Song> songs = songsForKey(key);
        if (songs.isEmpty() && !target.equals(key)) songs = songsForKey(target);
        if (songs.isEmpty() && !target.isEmpty() && !target.equals(key)) {
            String stripped = MEDIA_SUFFIX.matcher(target).replaceFirst("");
            if (!stripped.equals(target)) songs = songsForKey(stripped);
        }
        return new PlaybackPlan(songs, shuffle);
    }

    private List<AudioLibrary.Song> playlistForQuery(String key, String target) {
        if (key.isEmpty() && target.isEmpty()) return Collections.emptyList();
        if (!target.isEmpty() && target.endsWith(PLAYLIST_SUFFIX)) {
            List<AudioLibrary.Song> tracks = requestedPlaylist(target);
            if (!tracks.isEmpty()) return tracks;
        }
        for (AudioLibrary.Playlist list : library.playlists()) {
            String name = normalize(list.name());
            if (!name.isEmpty() && (name.equals(key) || name.equals(target))) {
                return library.playlistSongs(list.id());
            }
        }
        return Collections.emptyList();
    }

    // null이면 기본 모음 명령이 아님. 빈 목록이면 명령은 맞지만 해당 곡이 없음.
    private List<AudioLibrary.Song> builtinSongs(String key) {
        if (key == null || key.isEmpty()) return null;
        if (containsAny(key, "가사없는", "가사가없는", "nolyrics", "withoutlyrics")) {
            return library.smartList("no_lyrics");
        }
        if (containsAny(key, "10회이상", "십회이상", "열번이상", "10번이상", "played10", "playedten")) {
            return library.smartList("played_10plus");
        }
        if (containsAny(key, "한번도안들은", "한번도안들어본", "안들은", "듣지않은", "neverplayed", "unplayed")) {
            return library.smartList("never_played");
        }
        if (containsAny(key, "음질이다른", "음질음량", "음질설정", "설정이다른", "변환안된", "정규화안된",
                "needsencode", "outdated")) {
            return library.smartList("needs_encode");
        }
        if (containsAny(key, "즐겨찾기", "즐겨찾은", "즐겨듣는", "즐겨들은", "좋아하는", "좋아요한", "내가좋아",
                "favorite", "favourite", "likedsongs", "likedmusic", "mylikes")) {
            return library.favorites();
        }
        if (containsAny(key, "최근7일", "지난7일", "7일이내", "최근일주일")) {
            return library.smartList("recent_added");
        }
        if (containsAny(key, "최근추가", "최근에추가", "새로추가", "새로나온", "신곡", "최신곡", "최신음악", "새곡", "새음악",
                "recentlyadded", "newlyadded", "newsongs")) {
            return library.recentlyAdded();
        }
        // "최근 재생"은 요청 접미사 제거 후 "최근"만 남을 수 있어 최근 추가를 먼저 본 뒤 최근 재생으로 처리한다.
        if (containsAny(key, "최근", "요즘들은", "recentlyplayed", "recentplay", "recentlylistened", "recent", "myhistory")) {
            return library.recentlyPlayed();
        }
        if (containsAny(key, "자주듣는", "자주들은", "자주재생", "인기곡", "가장많이", "많이들은", "많이재생", "베스트곡",
                "mostplayed", "topplayed", "frequentlyplayed", "frequent", "popular")) {
            return library.mostPlayed();
        }
        if (containsAny(key, "전체곡", "전체음악", "전체노래", "모든곡", "모든음악", "모든노래", "내음악", "내노래",
                "라이브러리", "전곡", "전체", "allsongs", "allmusic", "mymusic", "mysongs", "mylibrary", "musiclibrary",
                "library", "playmusic", "playsomemusic")) {
            return library.snapshot();
        }
        return null;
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

    private static String spokenTarget(String key) {
        return PLAY_REQUEST.matcher(key).replaceFirst("");
    }

    private static boolean isGenericTarget(String target) {
        return target.isEmpty() || GENERIC_TARGETS.contains(target);
    }

    private static boolean isResumeRequest(String key, String target) {
        if (RESUME_WORDS.contains(target) || RESUME_WORDS.contains(key)) return true;
        return key.startsWith("resume") || key.startsWith("continue") || key.startsWith("keep");
    }

    private static boolean isLooseRequest(String key) {
        return key.isEmpty() || key.equals("해줘") || key.equals("해") || key.equals("줘")
                || key.equals("주세요") || key.equals("줄래") || key.equals("봐") || key.equals("play")
                || key.equals("재생") || key.equals("틀어") || key.equals("들려");
    }

    private static boolean isShuffleCommand(String rawKey) {
        if (rawKey.isEmpty()) return false;
        if (rawKey.equals("셔플") || rawKey.equals("랜덤") || rawKey.equals("shuffle") || rawKey.equals("random")) {
            return true;
        }
        for (String phrase : SHUFFLE_PHRASES) {
            if (rawKey.contains(phrase)) return true;
        }
        return false;
    }

    private static String stripShuffle(String rawKey) {
        String result = rawKey;
        for (String word : SHUFFLE_WORDS) result = result.replace(word, "");
        return result;
    }

    private static boolean containsAny(String key, String... tokens) {
        for (String token : tokens) {
            if (key.contains(token)) return true;
        }
        return false;
    }

    private static String normalize(String text) {
        String folded = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return SEPARATORS.matcher(folded).replaceAll("");
    }
}
