package com.murse2000.youtubemusicmate;

import static com.murse2000.youtubemusicmate.CarSearch.normalize;

import android.content.Context;

import com.murse2000.youtubemusicmate.AudioLibrary.Song;
import com.murse2000.youtubemusicmate.CarSearch.PlaybackPlan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Deterministic matching for the text and structured media hints delivered by the host. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class VoiceQuery {
    private static final String DEFAULTS = "아이유=IU\n방탄소년단=BTS,비티에스,비티에쓰\n"
            + "블랙핑크=Blackpink\n뉴진스=NewJeans\n아이브=IVE\n악동뮤지션=AKMU,악뮤\n"
            + "소녀시대=Girls Generation,SNSD\n빅뱅=BigBang\n트와이스=Twice\n에스파=aespa\n볼빨간사춘기=볼사,BOL4\n아일릿=ILLIT\n정국=Jung Kook\n임영웅=Lim Young Woong\n"
            + "르세라핌=LE SSERAFIM\n데이식스=DAY6\n라이즈=RIIZE\n세븐틴=SEVENTEEN\n태연=Taeyeon\n지드래곤=G-Dragon,GD";
    private static final String APP_NAME = "(?:유튜브|youtube)?(?:뮤직메이트|musicmate)(?:앱)?";
    private static final Pattern APP = Pattern.compile("^(?:" + APP_NAME + "(?:에서|으로|로|한테|에게)?|앱(?:으로|에서))");
    private static final Pattern APP_AFTER_TITLE = Pattern.compile(APP_NAME + "(?:에서|으로|로)(?=(?:재생|틀어|들려|$))");
    private static final Pattern ERA = Pattern.compile("((?:19|20)?[0-9]{2})년(대)?(?:에나온|에발매된|의)?");
    private static final Pattern FILLER = Pattern.compile(
            "(?:듣기좋은|듣고싶어|노래들|곡들|노래|음악|곡|뮤직|장르|위주로|쭉|계속|연속으로|추천해줘|추천|만|좀|의|를|을)+$");
    private static final Pattern EARLIER = Pattern.compile("(?:방금|바로전|아까|직전|이전)(?:에)?(?:들었던|들은|듣던|나왔던|나온|재생한|재생했던)?(?:노래|음악|곡)(?:을|를)?(?:다시|한번더)?");
    private static final Pattern OTHER = Pattern.compile(
            "(?:지금|현재|같은|이)(?:재생중인|듣고있는|듣는|나오는|나온|이)?(?:노래|음악|곡)?(?:의|를부른|을부른)?(?:가수|아티스트)(?:의|가부른)?(?:다른|다음|노래더|곡더|노래|곡).*");
    private static final Pattern SIMILAR = Pattern.compile(
            "(?:(?:지금|현재|이)(?:재생중인|듣고있는|듣는|나오는|이)?(?:노래|곡|음악)?(?:이랑|이랑비교해서|하고|와|과|같은|랑)?)?(?:비슷한|비슷하게|같은느낌의|비슷한느낌의)(?:노래|곡|음악|거|것)?(?:추천|추천해줘|더)?");
    private static final Pattern OLD = Pattern.compile("(?:최근에?|요즘|한동안|오랫동안|오래|오랜만에)(?:잘)?(?:안들었던|안들은|안듣는|도통안들은|듣지않은|못들은|안틀었던|안들어본|재생하지않은).*");

    private record Rule(String name, String[] terms, String[] hints) {
        Rule(String name, String synonyms, String clues) {
            this(name, (name + "|" + synonyms).split("\\|"), clues.isEmpty() ? new String[0] : clues.split("\\|"));
        }
        String token(String text) {
            for (String term : terms) if (text.contains(term)) return term;
            return "";
        }
        boolean matches(String text) {
            if (!token(text).isEmpty()) return true;
            for (String hint : hints) if (text.contains(hint)) return true;
            return false;
        }
    }

    private static final List<Rule> GENRES = Arrays.asList(
            new Rule("발라드", "ballad", ""), new Rule("댄스", "dance", ""),
            new Rule("힙합", "hiphop|랩음악", "rap"), new Rule("트로트", "트롯|trot", ""),
            new Rule("재즈", "째즈|jazz", ""), new Rule("클래식", "classical", ""),
            new Rule("알앤비", "알엔비|r&b|rnb", ""), new Rule("케이팝", "kpop", ""),
            new Rule("팝", "pop", ""), new Rule("록", "락음악|rock", ""),
            new Rule("인디", "indie", ""), new Rule("일렉트로닉", "edm|electronic", ""),
            new Rule("어쿠스틱", "acoustic", ""), new Rule("ost", "오에스티|사운드트랙|soundtrack", ""));
    private static final List<Rule> MOODS = Arrays.asList(
            new Rule("비오는날", "비올때|비내리는날|비오는|빗소리|rainy", "비가|빗물|빗속|우산|장마|소나기|rain|발라드|ballad|재즈|jazz"),
            new Rule("신나는", "신나게|신나는느낌|흥겨운|경쾌한|기분좋아지는|기분전환|업템포|upbeat", "신남|댄스|dance|edm|파티|party|신나|경쾌|운동|펑크|disco"),
            new Rule("잔잔한", "조용한|차분한|편안한|잠잘때|힐링|릴렉스|chill", "잔잔|차분|편안|힐링|발라드|ballad|어쿠스틱|acoustic|piano|피아노|lofi|calm"),
            new Rule("슬픈", "우울한|이별|눈물|sad", "슬픔|그리움|이별|눈물"),
            new Rule("운동", "러닝|달릴때|달리기|헬스|workout", "신나는|댄스|dance|edm|rock|upbeat"),
            new Rule("감성", "새벽에|밤에|밤운전|야간운전", "감성|새벽|밤|night|재즈|jazz|발라드|ballad|lofi"));

    private final AudioLibrary library;
    private final Map<String, String> aliases = new HashMap<>();

    VoiceQuery(AudioLibrary library, Context context) {
        this.library = library;
        readAliases(DEFAULTS);
        readAliases(VoiceSettings.prefs(context).getString("aliases", ""));
    }

    static String clean(String key) {
        return APP_AFTER_TITLE.matcher(APP.matcher(key).replaceFirst("")).replaceFirst("");
    }

    private void readAliases(String text) {
        for (String row : text.split("\n")) {
            String[] words = row.split("[=,]");
            if (words.length < 2) continue;
            String first = normalize(words[0]);
            String name = aliases.getOrDefault(first, first);
            for (String word : words) {
                String key = normalize(word);
                if (!key.isEmpty()) aliases.put(key, name);
            }
        }
    }

    private static final Pattern BILINGUAL = Pattern.compile("^([^()]+)\\(([^()]+)\\)\\s*$");
    private static final Pattern TOPIC = Pattern.compile("(?iu)\\s*[-–]\\s*(?:topic|주제)$");

    String artist(String value) {
        String clean = TOPIC.matcher(value).replaceFirst("");
        var names = BILINGUAL.matcher(clean);
        if (names.matches()) {
            String first = normalize(names.group(1)), second = normalize(names.group(2));
            String canonical = aliases.getOrDefault(first, first);
            if (canonical.equals(aliases.getOrDefault(second, second))) return canonical;
        }
        String key = normalize(clean);
        return aliases.getOrDefault(key, key);
    }

    boolean sameArtist(Song song, String key) {
        return !key.isEmpty() && artist(song.artist()).equals(artist(key));
    }

    private static Rule rule(List<Rule> source, String key) {
        for (Rule item : source) if (!item.token(key).isEmpty()) return item;
        return null;
    }

    private String genre(Song song) {
        String value = normalize(library.voiceTags.get(song.id()).genre());
        Rule rule = rule(GENRES, value);
        return rule == null ? value : rule.name();
    }

    boolean genreMatches(Song song, String key) {
        Rule rule = rule(GENRES, key);
        String value = normalize(library.voiceTags.get(song.id()).genre());
        if (value.isEmpty()) value = normalize(song.title() + " " + song.album());
        return rule == null ? value.contains(key) : rule.matches(value);
    }

    private PlaybackPlan related(Song current, boolean similar, boolean shuffle) {
        String reason = similar ? "현재 곡과 비슷한 곡" : "같은 가수의 다른 곡";
        if (current == null) return new PlaybackPlan(Collections.emptyList(), shuffle, "재생 중인 곡이 없습니다");
        String artist = artist(current.artist());
        String album = normalize(current.album());
        String genre = genre(current);
        String mood = normalize(library.voiceTags.get(current.id()).mood());
        Map<String, Integer> scores = new HashMap<>();
        List<Song> matches = new ArrayList<>();
        for (Song song : library.snapshot()) {
            if (song.id().equals(current.id())) continue;
            int score = sameArtist(song, artist) ? 4 : 0;
            if (similar) {
                if (!album.isEmpty() && album.equals(normalize(song.album()))) score += 2;
                if (!genre.isEmpty() && genre.equals(genre(song))) score += 3;
                if (!mood.isEmpty() && mood.equals(normalize(library.voiceTags.get(song.id()).mood()))) score += 2;
            }
            if (score > 0) {
                scores.put(song.id(), score);
                matches.add(song);
            }
        }
        matches.sort(Comparator.comparingInt((Song s) -> scores.get(s.id())).reversed());
        return new PlaybackPlan(matches, shuffle, reason);
    }

    private PlaybackPlan recommend(String currentId, boolean shuffle) {
        Map<String, Integer> affinity = new HashMap<>();
        List<Song> songs = library.snapshot();
        for (Song song : songs) {
            String name = artist(song.artist());
            if (!name.isEmpty()) affinity.merge(name, Math.min(10, song.playCount())
                    + (library.isFavorite(song.id()) ? 8 : 0), Integer::sum);
        }
        if (songs.size() > 1) songs.removeIf(s -> s.id().equals(currentId));
        long recent = System.currentTimeMillis() - 24 * 60 * 60 * 1000L;
        Map<String, Integer> scores = new HashMap<>();
        var habits = new PersonalMix(library);
        for (Song song : songs) {
            int score = Math.min(20, affinity.getOrDefault(artist(song.artist()), 0))
                    + (library.isFavorite(song.id()) ? 15 : 0) + Math.min(10, song.playCount())
                    - (song.lastPlayedAt() > recent ? 40 : 0) - habits.penalty(song.id());
            scores.put(song.id(), score);
        }
        songs.sort(Comparator.comparingInt((Song s) -> scores.get(s.id())).reversed());
        return new PlaybackPlan(songs.subList(0, Math.min(songs.size(), 30)), shuffle, "청취 이력과 즐겨찾기 추천");
    }

    // null means no special intent. A recognized intent with zero matches must stay empty.
    PlaybackPlan interpret(String text, boolean shuffle) {
        String current = PlaybackService.currentSongId();
        String key = text.replaceFirst("(?:만)?(?:연속으로|연달아|쭉|계속)$", "");
        String mixKey = PersonalMix.voiceKey(key);
        if (!mixKey.isEmpty()) {
            var mix = new PersonalMix(library);
            return new PlaybackPlan(mix.songs(mixKey), shuffle, mix.label(mixKey));
        }
        if (EARLIER.matcher(key).matches()) {
            Song previous = library.previous(current);
            if (previous != null) return new PlaybackPlan(Collections.singletonList(previous), shuffle, "직전에 들은 곡");
            return new PlaybackPlan(Collections.emptyList(), shuffle, "이전 재생 기록이 없습니다");
        }
        if (key.matches("(?:현재|지금|이)(?:나오는|듣는)?(?:가수|아티스트)(?:의)?(?:노래|음악|곡)?(?:전부|모두|다|전곡)(?:노래|음악|곡)?")) {
            Song playing = library.find(current);
            List<Song> songs = new ArrayList<>();
            if (playing != null) for (Song song : library.snapshot())
                if (sameArtist(song, playing.artist())) songs.add(song);
            return new PlaybackPlan(songs, shuffle, "현재 가수 전곡");
        }
        if (OTHER.matcher(key).matches()) return related(library.find(current), false, shuffle);
        if (SIMILAR.matcher(key).matches()) return related(library.find(current), true, shuffle);
        if (OLD.matcher(key).matches()) {
            long cutoff = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000;
            List<Song> songs = library.snapshot();
            songs.removeIf(s -> s.lastPlayedAt() >= cutoff || s.id().equals(current));
            songs.sort(Comparator.comparingLong(Song::lastPlayedAt));
            return new PlaybackPlan(songs, shuffle, "최근 30일간 듣지 않은 곡");
        }
        if (key.matches("(?:내가|나는|내)?(?:가장|제일)많이(?:들은|들었던|재생한)(?:노래|음악|곡)?")) {
            var songs = library.mostPlayed();
            return new PlaybackPlan(songs.isEmpty() ? songs : Collections.singletonList(songs.get(0)), shuffle, "최다 재생 곡");
        }
        if (key.matches("(?:내취향에맞는|내취향|나한테맞는|나를위한|추천|오늘의추천)(?:노래|음악|곡)?(?:추천해줘|추천)?|(?:음악|노래|곡)?추천해줘")) {
            return recommend(current, shuffle);
        }
        return filter(key, shuffle);
    }

    private PlaybackPlan filter(String text, boolean shuffle) {
        String key = text.replace("구십년대", "90년대").replace("팔십년대", "80년대")
                .replace("칠십년대", "70년대").replace("이천년대", "2000년대");
        List<String> reason = new ArrayList<>();
        Matcher date = ERA.matcher(key);
        int year = 0, span = 0;
        if (date.find()) {
            year = Integer.parseInt(date.group(1));
            if (date.group(1).length() == 2) year += year >= 30 ? 1900 : 2000;
            span = date.group(2) == null ? 1 : 10;
            if (span == 10) year -= year % 10;
            reason.add(year + (span == 10 ? "년대" : "년"));
            key = date.replaceFirst("");
        }
        Rule mood = rule(MOODS, key);
        if (mood != null) {
            reason.add(mood.name());
            key = key.replace(mood.token(key), "").replace("듣기좋은", "").replace("할때", "");
        }
        Rule genre = key.contains("목록") ? null : rule(GENRES, key);
        if (genre != null) {
            reason.add(genre.name());
            key = key.replace(genre.token(key), "");
        }
        key = FILLER.matcher(key).replaceFirst("");
        boolean alias = aliases.containsKey(key);
        if (reason.isEmpty() && !alias) return null;
        if (!key.isEmpty()) reason.add(alias ? "가수 별칭" : "곡 정보");
        Map<String, String> lists = new HashMap<>();
        if (mood != null || genre != null) {
            for (var list : library.playlists()) {
                String name = normalize(list.name());
                if ((mood == null || !mood.matches(name)) && (genre == null || !genre.matches(name))) continue;
                for (String id : list.tracks()) lists.merge(id, name, (a, b) -> a + " " + b);
            }
        }
        List<Song> matches = new ArrayList<>();
        for (Song song : library.snapshot()) {
            if (!key.isEmpty() && !sameArtist(song, key)
                    && !normalize(song.title()).contains(key) && !normalize(song.album()).contains(key)) continue;
            var tag = library.voiceTags.get(song.id());
            if (year > 0 && (tag.year() < year || tag.year() >= year + span)) continue;
            if (genre == null && mood == null) {
                matches.add(song);
                continue;
            }
            String info = normalize(song.title()) + " " + normalize(song.album()) + " " + lists.getOrDefault(song.id(), "");
            String style = normalize(tag.genre());
            if (genre != null && !genre.matches(style.isEmpty() ? info : style)) continue;
            if (mood != null && !mood.matches(normalize(tag.mood()) + " " + style + " " + info)) continue;
            matches.add(song);
        }
        return new PlaybackPlan(matches, shuffle, String.join(" · ", reason));
    }
}
