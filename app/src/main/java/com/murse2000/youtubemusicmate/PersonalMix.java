package com.murse2000.youtubemusicmate;

import com.murse2000.youtubemusicmate.AudioLibrary.Song;
import java.time.*;
import java.util.*;
import org.json.*;
import static com.murse2000.youtubemusicmate.CarSearch.normalize;

/** All ranking runs on the local library. No listening history goes to a remote service. */
final class PersonalMix {
    static final Map<String, String> NAMES = new LinkedHashMap<>();
    static {
        NAMES.put("daily","데일리 믹스");
        NAMES.put("now","지금 시간대");
        NAMES.put("rediscover","잊고 지낸 명곡");
        NAMES.put("weather","날씨 믹스");
        NAMES.put("morning","아침 · 출근");
        NAMES.put("noon","점심 · 오후");
        NAMES.put("evening","저녁 · 퇴근");
        NAMES.put("night","야간 · 새벽");
        NAMES.put("7080","7080"); NAMES.put("8090","8090");
        NAMES.put("2000","2000년대"); NAMES.put("2010","2010년대");
        NAMES.put("2020","2020년대");
    }

    static final String PREFIX = "mix:";
    private static final long DAY = 86400000L;
    private final AudioLibrary library;
    private final long now = System.currentTimeMillis();
    private final Map<String,Integer> skips = new HashMap<>(), affinity = new HashMap<>();
    private final Map<String,Map<String,Integer>> periods = new HashMap<>();
    private final List<Song> all;
    private final Map<String,String> artists = new HashMap<>();
    private final int seed;
    private final String weather;

    PersonalMix(AudioLibrary library) {
        this.library = library;
        weather = library.weather.condition();
        seed = (int) LocalDate.now().toEpochDay();
        all = library.snapshot();
        var zone = ZoneId.systemDefault();
        for (var event : library.history()) {
            if (event.at() < now - 90 * DAY) continue;
            if (event.skipped() && event.at() >= now - 30 * DAY) skips.merge(event.songId(),1,Integer::sum);
            if (!event.counted()) continue;
            String period = period(Instant.ofEpochMilli(event.at()).atZone(zone).getHour());
            periods.computeIfAbsent(period, k -> new HashMap<>()).merge(event.songId(),1,Integer::sum);
        }
        for (Song song : all) {
            String artist = normalize(song.artist());
            artists.put(song.id(),artist);
            if (!artist.isEmpty()) affinity.merge(artist, Math.min(10,song.playCount())
                    + (library.isFavorite(song.id()) ? 6 : 0),Integer::sum);
        }
    }

    static String period(int hour) {
        if (hour >= 5 && hour < 11) return "morning";
        if (hour >= 11 && hour < 17) return "noon";
        if (hour >= 17 && hour < 22) return "evening";
        return "night";
    }

    static String voiceKey(String text) {
        if (text.contains("데일리믹스") || text.contains("오늘의믹스") || text.equals("오늘의추천")) return "daily";
        if (text.contains("잊고지낸") || text.contains("오랜만에듣는명곡") || text.contains("추억의명곡")) return "rediscover";
        if (text.matches("(?:(?:오늘|지금|현재)(?:의)?)?날씨(?:에맞는|에어울리는|별|에따른)?(?:믹스|노래|음악|곡)?(?:추천)?")) return "weather";
        if (text.matches("(?:2000|2010|2020)(?:년대)?믹스")) return text.substring(0,4);
        if (text.contains("지금시간") || text.contains("이시간")) return "now";
        if (text.startsWith("7080") || text.startsWith("칠공팔공")) return "7080";
        if (text.startsWith("8090") || text.startsWith("팔공구공")) return "8090";
        if (text.matches(".*(?:출근|아침|오전|점심|오후|저녁|퇴근|야간|밤|새벽)(?:길에?|에|할때|시간에?|때)?(?:자주|많이|즐겨)(?:듣는|들었던|들은|재생한).*")
                || text.matches("(?:아침|출근|점심|오후|저녁|퇴근|야간|새벽)(?:추천)?믹스")) {
            if (text.contains("아침") || text.contains("출근") || text.contains("오전")) return "morning";
            if (text.contains("점심") || text.contains("오후")) return "noon";
            if (text.contains("저녁") || text.contains("퇴근")) return "evening";
            return "night";
        }
        return "";
    }

    private static boolean era(String key, int year) {
        switch (key) {
            case "7080": return year >= 1970 && year < 1990;
            case "8090": return year >= 1980 && year < 2000;
            case "2000": return year >= 2000 && year < 2010;
            case "2010": return year >= 2010 && year < 2020;
            case "2020": return year >= 2020 && year < 2030;
            default: return false;
        }
    }

    private int climate(Song song) {
        var tag = library.voiceTags.get(song.id());
        String text = normalize(tag.genre() + " " + tag.mood() + " " + song.title() + " " + song.album());
        String[] clues = switch (weather) {
            case "비" -> new String[]{"비오는","rain","빗","우산","발라드","ballad","재즈","jazz"};
            case "눈" -> new String[]{"눈오는","눈꽃","겨울","snow","winter","크리스마스","피아노","piano"};
            case "맑음" -> new String[]{"맑","햇살","sun","신나","댄스","dance","팝","pop","여름"};
            default -> new String[]{"흐린","흐림","잔잔","감성","chill","인디","indie","acoustic","어쿠스틱"};
        };
        for (String word : clues) if (text.contains(word)) return 48;
        return 0;
    }

    int penalty(String id) { return Math.min(6, skips.getOrDefault(id,0)) * 10; }

    List<Song> songs(String key) {
        if (!NAMES.containsKey(key) || ("weather".equals(key) && weather.isEmpty())) return Collections.emptyList();
        String period = "now".equals(key) ? period(LocalTime.now().getHour()) : key;
        boolean time = Arrays.asList("morning","noon","evening","night").contains(period);
        Map<String,Integer> counts = periods.getOrDefault(period, Collections.emptyMap());
        boolean rediscover = "rediscover".equals(key);
        Map<String,Integer> scores = new HashMap<>();
        List<Song> songs = new ArrayList<>();
        for (Song song : all) {
            String id = song.id();
            if (Character.isDigit(key.charAt(0)) && !era(key, library.voiceTags.get(id).year())) continue;
            if (rediscover && (song.playCount() < 3 || song.lastPlayedAt() <= 0 || song.lastPlayedAt() > now - 30 * DAY)) continue;
            if (time && !counts.isEmpty() && !counts.containsKey(id)) continue;
            int score = Math.min(14, affinity.getOrDefault(artists.get(id),0)) + Math.min(14, song.playCount())
                    + (library.isFavorite(id) ? 14 : 0) - penalty(id);
            if (!rediscover && song.lastPlayedAt() > now - DAY) score -= 20;
            if (time) score += Math.min(20, counts.getOrDefault(id,0))*10;
            if ("weather".equals(key)) score += climate(song);
            if ("daily".equals(key)) score += new Random((long) id.hashCode() * 100003L ^ seed * 1103515245L).nextInt(26);
            scores.put(id, score);
            songs.add(song);
        }
        songs.sort(Comparator.comparingInt((Song song) -> scores.get(song.id())).reversed());
        List<Song> mix = new ArrayList<>();
        while (!songs.isEmpty() && mix.size() < 30) {
            int index = 0;
            if (!mix.isEmpty()) {
                String last = artists.get(mix.get(mix.size()-1).id());
                for (int i=0; i<Math.min(songs.size(),5); i++) {
                    if (!last.equals(artists.get(songs.get(i).id()))) { index = i; break; }
                }
            }
            mix.add(songs.remove(index));
        }
        return mix;
    }

    String label(String key) {
        String period = "now".equals(key) ? period(LocalTime.now().getHour()) : key;
        if ("weather".equals(key)) return weather.isEmpty() ? "도시 또는 날씨를 선택하세요" : "날씨 믹스 · " + weather;
        if (Arrays.asList("morning","noon","evening","night").contains(period))
            return NAMES.get(period) + (periods.containsKey(period) ? " · 자주 들은 곡" : " · 이력 부족, 기본 추천");
        return NAMES.getOrDefault(key, "추천");
    }

    JSONObject view(String key) throws JSONException {
        JSONArray ids = new JSONArray();
        for (Song song : songs(key)) ids.put(song.id());
        return new JSONObject().put("ids",ids).put("label",label(key)).put("key",key)
                .put("mixes", new JSONObject(NAMES)).put("weather",library.weather.view())
                .put("scanning", library.voiceTags.busy()).put("skipped",skips.size());
    }
}
