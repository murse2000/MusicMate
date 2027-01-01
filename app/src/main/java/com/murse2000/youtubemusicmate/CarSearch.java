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
    private static final Pattern MEDIA_SUFFIX = Pattern.compile("(?:의?(?:노래|음악|곡)|앨범)(?:만)?$");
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
            "차량이어듣기", "차에서이어듣기", "계속", "듣던거", "듣던노래", "듣던음악", "듣던곡", "듣던거이어서", "듣던노래이어서", "듣던음악이어서", "듣던곡이어서", "계속재생", "계속듣기", "이어서", "이어서듣기", "이어", "이어재생", "이어듣기",
            "다시", "다시재생", "resume", "continue", "keep");
    private static final List<String> GENERIC_TARGETS = Arrays.asList(
            "음악", "노래", "곡", "뮤직", "music", "song", "songs", "play", "all");

    private final AudioLibrary library;

    enum Action { PLAY, FAVORITE, TIMER, NEXT }

    record PlaybackPlan(List<AudioLibrary.Song> songs, boolean shuffle, String reason, boolean resume,
                        boolean ranked, Action action, int minutes) {
        PlaybackPlan(List<AudioLibrary.Song> songs, boolean shuffle, String reason, boolean resume, boolean ranked) {
            this(songs, shuffle, reason, resume, ranked, Action.PLAY, 0);
        }
        boolean control() { return action != Action.PLAY; }

        PlaybackPlan(List<AudioLibrary.Song> songs, boolean shuffle, String reason) {
            this(songs, shuffle, reason, false, false);
        }
    }

    private final DriveMode drive;
    CarSearch(AudioLibrary library,DriveMode drive) { this.library = library; this.drive=drive; }

    List<AudioLibrary.Playlist> playlists(String query) {
        String key = normalize(query);
        if (key.isEmpty()) return Collections.emptyList();
        return matches(library.playlists(), AudioLibrary.Playlist::name, key);
    }

    private static final Pattern CHART = Pattern.compile(
            "(?:애플뮤직|applemusic)?(?:대한민국|한국|국내|요즘|오늘의|오늘|최신|현재|지금)?"
            + "(?:top100|탑100|톱100|탑백|톱백|인기차트|인기순위|유행하는(?:노래|음악|곡)|뜨는(?:노래|음악|곡)|인기곡순위|인기곡차트|인기곡top100)"
            + "(?:의|에서|중에|순서대로|순위대로|노래|음악|곡|들|만|을|를)*"
            + "|(?:요즘|오늘|한국|국내|애플뮤직|지금|현재|최신)(?:인기곡|인기있는(?:노래|음악|곡)|인기노래|차트)(?:들|만|을|를|순위대로)?");

    record ChartRequest(KoreaChart.Region region, int limit, boolean fresh) {}
    private static final Pattern RANK = Pattern.compile("(?:인기곡|인기차트|인기순위|차트|인기노래|상위|톱|탑|top)(?:상위)?([1-9][0-9]?|100|십|이십|삼십|사십|오십|육십|칠십|팔십|구십|백)(?:위|곡)?(?:까지)?(?:만|를|을)?");
    private static final Pattern FRESH = Pattern.compile("(?:이번에|이번주에?|오늘|요즘)?(?:차트에?)?(?:새로|신규로?|새롭게)(?:진입한?|들어온|올라온)(?:노래|음악|곡)?(?:들|만|을|를)?");
    private static final Pattern NEXT = Pattern.compile("(?:(?:이|지금|현재)(?:듣는|나오는|재생중인)?(?:노래|곡|음악))?다음에(.+)");
    private static final Pattern TIMER = Pattern.compile("(?:지금부터)?([0-9]{1,4}|십|이십|삼십|사십|오십|육십)분(?:후에?|뒤에?|있다가)(?:노래|음악|재생|타이머)?(?:를|을)?(?:꺼|꺼줘|꺼주세요|멈춰줘|멈춰|정지해줘|중지해줘|종료해줘|정지|중지|종료)");

    private static int numberValue(String number) {
        if (number.equals("백")) return 100;
        if (number.equals("십")) return 10;
        if (number.endsWith("십")) return ("이삼사오육칠팔구".indexOf(number.charAt(0)) + 2) * 10;
        return Integer.parseInt(number);
    }

    static ChartRequest chartRequest(String query, Bundle extras) {
        for (String raw : Arrays.asList(query, extra(extras, MediaStore.EXTRA_MEDIA_PLAYLIST), extra(extras, MediaStore.EXTRA_MEDIA_TITLE))) {
            String key = spokenTarget(stripShuffle(VoiceQuery.clean(normalize(raw))));
            KoreaChart.Region region = KoreaChart.Region.KR;
            for (var candidate : KoreaChart.Region.values()) {
                if (key.contains(candidate.label)) { region = candidate; break; }
            }
            boolean chart = CHART.matcher(key).matches();
            key = key.replaceFirst("^(?:애플뮤직|applemusic)?(?:대한민국|한국|국내|미국|일본|글로벌|세계)?(?:오늘의|요즘)?", "");
            if (raw != null && raw.contains("세계")) region = KoreaChart.Region.GLOBAL;
            if (FRESH.matcher(key).matches()) return new ChartRequest(region, 100, true);
            var rank = RANK.matcher(key);
            if (rank.matches()) return new ChartRequest(region, numberValue(rank.group(1)), false);
            if (chart || CHART.matcher(key).matches() || (region != KoreaChart.Region.KR
                    && (key.equals("차트") || key.equals("인기곡")))) return new ChartRequest(region, 100, false);
        }
        return null;
    }

    @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
    private PlaybackPlan control(String raw, String target) {
        var timer = TIMER.matcher(raw);
        AudioLibrary.Song current = library.find(PlaybackService.currentSongId());
        if (timer.matches()) {
            int minutes = numberValue(timer.group(1));
            if (minutes < 1 || minutes > 240) return new PlaybackPlan(Collections.emptyList(),false,"타이머는 1~240분입니다");
            if (current == null) return new PlaybackPlan(Collections.emptyList(),false,"먼저 음악을 재생하세요");
            return new PlaybackPlan(Collections.emptyList(), false, minutes + "분 후 정지", false, false, Action.TIMER, minutes);
        }
        if (raw.matches("(?:(?:이|지금|현재)(?:듣는|나오는|재생중인)?(?:곡|음악|노래)(?:을|를)?)?즐겨찾기(?:에|로)?(?:추가|등록|넣어)(?:해)?(?:줘|주세요)?")) {
            if (current == null) return new PlaybackPlan(Collections.emptyList(),false,"먼저 음악을 재생하세요");
            return new PlaybackPlan(Collections.singletonList(current),false,"현재 곡 즐겨찾기 추가",false,false,Action.FAVORITE,0);
        }
        var next = NEXT.matcher(target);
        if (!next.matches()) return null;
        if (current == null) return new PlaybackPlan(Collections.emptyList(),false,"먼저 음악을 재생하세요");
        String key = next.group(1);
        String artist = MEDIA_SUFFIX.matcher(key).replaceFirst("");
        VoiceQuery voice = new VoiceQuery(library, drive.app);
        List<AudioLibrary.Song> options = new ArrayList<>();
        for (var song : library.snapshot()) if (voice.sameArtist(song, artist)) options.add(song);
        if (options.isEmpty()) options.addAll(songsForKey(key));
        if (options.isEmpty() && !artist.equals(key)) options.addAll(songsForKey(artist));
        if (options.size() > 1) options.removeIf(s -> s.id().equals(current.id()));
        if (options.isEmpty()) return new PlaybackPlan(Collections.emptyList(),false,"다음에 재생할 곡을 찾지 못했습니다");
        return new PlaybackPlan(Collections.singletonList(options.get(0)),false,"다음 곡 예약",false,false,Action.NEXT,0);
    }

    PlaybackPlan plan(String query, Bundle extras) {
        String rawKey = VoiceQuery.clean(normalize(query));
        boolean shuffle = isShuffleCommand(rawKey);
        String key = shuffle ? stripShuffle(rawKey) : rawKey;
        String target = spokenTarget(key);
        String rawTarget = spokenTarget(rawKey);
        PlaybackPlan command = control(rawKey, target);
        if (command != null) return command;
        ChartRequest chart = chartRequest(query, extras);
        String listName = normalize(extra(extras, MediaStore.EXTRA_MEDIA_PLAYLIST));
        if (!listName.isEmpty()) {
            List<AudioLibrary.Song> tracks = requestedPlaylist(listName);
            if (tracks.isEmpty() && chart == null) {
                List<AudioLibrary.Song> builtin = builtinSongs(stripShuffle(listName));
                if (builtin != null) tracks = builtin;
            }
            if (!tracks.isEmpty()) return new PlaybackPlan(tracks, shuffle, "요청한 플레이리스트");
        }

        if (chart != null) {
            var songs = library.chart.queue(library, chart.region(), chart.limit(), chart.fresh());
            String reason = library.chart.feed(chart.region()).hasData()
                    ? chart.region().label + (chart.fresh() ? " 신규 진입곡" : " TOP " + chart.limit()) + " · 보관함 일치"
                    : "해당 차트 탭에서 순위를 먼저 받아주세요";
            return new PlaybackPlan(songs, shuffle, reason, false, true);
        }

        VoiceQuery voice = new VoiceQuery(library, drive.app);
        String title = normalize(extra(extras, MediaStore.EXTRA_MEDIA_TITLE));
        String artist = normalize(extra(extras, MediaStore.EXTRA_MEDIA_ARTIST));
        String album = normalize(extra(extras, MediaStore.EXTRA_MEDIA_ALBUM));
        String genre = normalize(extra(extras, MediaStore.EXTRA_MEDIA_GENRE));
        if (!artist.isEmpty() || !album.isEmpty() || !title.isEmpty() || !genre.isEmpty()) {
            List<AudioLibrary.Song> catalog = library.snapshot();
            if (!artist.isEmpty()) {
                List<AudioLibrary.Song> byArtist = new ArrayList<>();
                for (var song : catalog) if (voice.sameArtist(song, artist)) byArtist.add(song);
                catalog = byArtist.isEmpty() ? matches(catalog, AudioLibrary.Song::artist, artist) : byArtist;
            }
            if (!album.isEmpty()) catalog = matches(catalog, AudioLibrary.Song::album, album);
            if (!title.isEmpty()) catalog = matches(catalog, AudioLibrary.Song::title, title);
            if (!genre.isEmpty()) catalog.removeIf(song -> !voice.genreMatches(song, genre));
            if (!catalog.isEmpty()) return new PlaybackPlan(catalog, shuffle, "전달받은 곡 정보");
        }

        if (isGenericTarget(target) || isResumeRequest(key, target) || (shuffle && isLooseRequest(key))) {
            // Some hosts put the spoken request in EXTRA_MEDIA_TITLE, even for "play music".
            // Only retry a title by itself. Never discard an explicit artist, list or album.
            if (!title.isEmpty() && artist.isEmpty() && album.isEmpty() && genre.isEmpty() && listName.isEmpty()) {
                PlaybackPlan fallback = plan(title, null);
                if (!fallback.control() && (!fallback.songs().isEmpty() || fallback.resume())) return fallback;
            }
            if (hasStructuredTarget(extras)) return new PlaybackPlan(Collections.emptyList(), shuffle, "요청한 곡 정보와 일치하지 않음");
            if (shuffle) return new PlaybackPlan(library.snapshot(), true, "전체 곡");
            return new PlaybackPlan(Collections.emptyList(), false, "이어듣기", true, false);
        }

        List<AudioLibrary.Song> playlist = playlistForQuery(rawKey, rawTarget);
        if (playlist.isEmpty() && shuffle) playlist = playlistForQuery(key, target);
        if (!playlist.isEmpty()) return new PlaybackPlan(playlist, shuffle, "플레이리스트");

        List<AudioLibrary.Song> exact = new ArrayList<>();
        List<AudioLibrary.Song> byArtist = new ArrayList<>();
        for (var song : library.snapshot()) {
            String name = normalize(song.title());
            if (name.equals(key) || name.equals(target)) exact.add(song);
            if (!name.isEmpty() && target.length() > name.length() && target.endsWith(name)) {
                String prefix = target.substring(0, target.length() - name.length());
                if (voice.sameArtist(song, prefix) || (prefix.endsWith("의")
                        && voice.sameArtist(song, prefix.substring(0, prefix.length() - 1)))) byArtist.add(song);
            }
        }
        if (!exact.isEmpty()) return new PlaybackPlan(exact, shuffle, "곡 제목");
        if (!byArtist.isEmpty()) return new PlaybackPlan(byArtist, shuffle, "가수와 곡 제목");

        PlaybackPlan interpreted = voice.interpret(target, shuffle);
        if (interpreted != null) return interpreted;
        List<AudioLibrary.Song> builtin = builtinSongs(target);
        if (builtin == null && !target.equals(key)) builtin = builtinSongs(key);
        if (builtin != null) return new PlaybackPlan(builtin, shuffle, "보관함 모음");

        List<AudioLibrary.Song> songs = songsForKey(key);
        if (songs.isEmpty() && !target.equals(key)) songs = songsForKey(target);
        if (songs.isEmpty() && !target.isEmpty()) {
            String stripped = MEDIA_SUFFIX.matcher(target).replaceFirst("");
            if (!stripped.equals(target)) songs = songsForKey(stripped);
        }
        return new PlaybackPlan(songs, shuffle, "곡명 · 가수 · 앨범");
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
        if (containsAny(key,"드라이브믹스","운전추천","운전할때","드라이브추천","drivemix"))
            return drive.mix();
        if (containsAny(key,"출근길","출근음악","아침운전")) return drive.list(DriveMode.AM);
        if (containsAny(key,"퇴근길","퇴근음악","저녁운전")) return drive.list(DriveMode.PM);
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
        if(exact.isEmpty() && partial.isEmpty()) {
            String candidate=null;
            for(var song:library.snapshot()) {
                String title=normalize(song.title()),artist=normalize(song.artist()),album=normalize(song.album());
                if(initialMatch(key,title) || initialMatch(key,artist) || initialMatch(key,album)) {
                    partial.add(song);
                } else if(near(key,title) || near(key,artist)) {
                    String field=near(key,title)?title:artist;
                    candidate=candidate==null || candidate.equals(field)?field:"";
                }
            }
            if(partial.isEmpty() && candidate!=null && !candidate.isEmpty()) {
                for(var song:library.snapshot())
                    if(candidate.equals(normalize(song.title())) || candidate.equals(normalize(song.artist()))) partial.add(song);
            }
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
            else if (value.contains(key) || initialMatch(key,value)) partial.add(entry);
        }
        return exact.isEmpty() ? partial : exact;
    }

    static boolean hasStructuredTarget(Bundle extras) {
        return !extra(extras, MediaStore.EXTRA_MEDIA_PLAYLIST).isEmpty()
                || !extra(extras, MediaStore.EXTRA_MEDIA_TITLE).isEmpty()
                || !extra(extras, MediaStore.EXTRA_MEDIA_ARTIST).isEmpty()
                || !extra(extras, MediaStore.EXTRA_MEDIA_GENRE).isEmpty()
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

    // NFKC converts keyboard consonants to initial jamo (U+1100..U+1112).
    static boolean initialMatch(String key,String value) {
        if(key.length()<2) return false;
        for(int i=0;i<key.length();i++) if(key.charAt(i)<0x1100 || key.charAt(i)>0x1112) return false;
        StringBuilder initials=new StringBuilder();
        for(int i=0;i<value.length();i++) {
            char ch=value.charAt(i);
            initials.append(ch>='가' && ch<='힣'?(char)(0x1100+(ch-'가')/588):ch);
        }
        return initials.indexOf(key)>=0;
    }

    static boolean near(String key,String value) {
        if(key.length()<4 || Math.abs(key.length()-value.length())>1) return false;
        int i=0,j=0,edits=0;
        while(i<key.length() && j<value.length()) {
            if(key.charAt(i)==value.charAt(j)) { i++; j++; continue; }
            if(++edits>1) return false;
            if(key.length()>=value.length()) i++;
            if(value.length()>=key.length()) j++;
        }
        return edits+key.length()-i+value.length()-j<=1;
    }

    static String normalize(String text) {
        if (text == null) return "";
        String folded = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return SEPARATORS.matcher(folded).replaceAll("");
    }
}
