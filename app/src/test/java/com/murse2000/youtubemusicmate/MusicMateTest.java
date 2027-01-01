package com.murse2000.youtubemusicmate;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.murse2000.youtubemusicmate.KoreaChart.Region.*;

public class MusicMateTest {
    @Test public void voiceRoutingWordsAreSeparateFromTheMusicRequest() {
        assertEquals("음악재생해줘", VoiceQuery.clean(CarSearch.normalize("유튜브뮤직메이트 앱으로 음악재생해줘.")));
        assertEquals("음악재생해줘", VoiceQuery.clean(CarSearch.normalize("앱으로 음악 재생해줘")));
        assertEquals("머무르노래재생해줘", VoiceQuery.clean(CarSearch.normalize("머무르 노래 유튜브뮤직메이트 앱으로 재생해줘")));
        assertEquals("머무르노래재생해줘", VoiceQuery.clean(CarSearch.normalize("머무르 노래 재생해줘")));
        assertEquals("앱솔루트", VoiceQuery.clean("앱솔루트"));
    }

    @Test public void onlyQualifyAfterHalfOrThirtySeconds() {
        assertEquals(30000L, ListeningTracker.threshold(0));
        assertEquals(30000L, ListeningTracker.threshold(180000));
        assertEquals(15000L, ListeningTracker.threshold(30000));
        assertEquals(15001L, ListeningTracker.threshold(30001));
    }

    @Test public void rankLimitAndRegionAreIndependent() {
        var top = CarSearch.chartRequest("뮤직메이트에서 인기곡 10위까지만 틀어줘", null);
        assertEquals(new CarSearch.ChartRequest(KR, 10, false), top);
        assertEquals(new CarSearch.ChartRequest(US, 20, false),
                CarSearch.chartRequest("미국 인기곡 이십 위까지만 틀어줘", null));
        assertEquals(new CarSearch.ChartRequest(JP, 100, false),
                CarSearch.chartRequest("일본 TOP 100 틀어줘", null));
        assertEquals(new CarSearch.ChartRequest(GLOBAL, 100, false),
                CarSearch.chartRequest("글로벌 인기 차트 틀어줘", null));
        assertEquals(new CarSearch.ChartRequest(KR, 100, true),
                CarSearch.chartRequest("이번에 새로 진입한 곡 틀어줘", null));
        assertNull(CarSearch.chartRequest("내가 가장 많이 들은 노래 틀어줘", null));
        assertNull(CarSearch.chartRequest("인기곡 110위까지만 틀어줘", null));
        assertNull(CarSearch.chartRequest(null, null));
    }

    @Test public void firstLoadIsNotAllNewAndUnchangedRanksKeepMovement() {
        var a = new KoreaChart.Entry("1", "A", "One", 0, "");
        var b = new KoreaChart.Entry("2", "B", "Two", 0, "");
        var c = new KoreaChart.Entry("3", "C", "Three", 0, "");
        var dayOne = KoreaChart.compare(Arrays.asList(a, b), Collections.emptyList());
        assertEquals(0, dayOne.get(0).previous());
        var dayTwo = KoreaChart.compare(Arrays.asList(b, c), dayOne);
        assertEquals(2, dayTwo.get(0).previous());
        assertEquals(-1, dayTwo.get(1).previous());
        assertEquals(dayTwo, KoreaChart.compare(Arrays.asList(b, c), dayTwo));
    }

    @Test public void timeAndVoiceMixSelection() {
        assertEquals("morning", PersonalMix.period(5));
        assertEquals("noon", PersonalMix.period(11));
        assertEquals("evening", PersonalMix.period(17));
        assertEquals("night", PersonalMix.period(22));
        assertEquals("night", PersonalMix.period(4));
        assertEquals("morning", PersonalMix.voiceKey("출근할때자주듣는음악"));
        assertEquals("", PersonalMix.voiceKey("출근길"));
        assertEquals("weather", PersonalMix.voiceKey("지금날씨에어울리는곡"));
        assertEquals("8090", PersonalMix.voiceKey("팔공구공노래"));
        assertEquals("2000", PersonalMix.voiceKey("2000년대믹스"));
        assertEquals("rediscover", PersonalMix.voiceKey("잊고지낸명곡"));
    }

    private static String video(String id, String name, String duration) {
        return "{\"videoRenderer\":{\"videoId\":\"" + id + "\",\"title\":{\"runs\":[{\"text\":\"" + name
                + "\"}]},\"lengthText\":{\"simpleText\":\"" + duration + "\"}}}";
    }

    @Test public void lyricsVideoLinksUseArtistAndTrackFromSelectedChart() throws Exception {
        var song = new KoreaChart.Entry("100", "A & B", "가수명", 0, "");
        assertEquals("가수명 A & B 가사 Lyrics", LyricsVideo.query(KR,song));
        assertEquals("가수명 A & B 歌詞 Lyrics", LyricsVideo.query(JP,song));
        String start = "<script>var ytInitialData = {\"contents\":{\"twoColumnSearchResultsRenderer\":"
                + "{\"primaryContents\":{\"sectionListRenderer\":{\"contents\":[{\"itemSectionRenderer\":{\"contents\":[";
        String end = "]}}]}}}}};</script>";
        String unrelated = String.join(",",
                video("a1234567890","가수명 A & B Official Video","3:15"),
                video("b1234567890","다른가수 A & B 가사","3:16"),
                video("c1234567890","가수명 A & B 가사 커버","3:16"),
                video("d1234567890","가수명 A & B lyrics","0:21"),
                video("e1234567890","가수명 A & B lyrics","1:01:15"),
                video("f1234567890","가수명 A & Beyond Lyrics","3:15"),
                video("../invalid!","가수명 A & B Lyrics","3:15"));
        assertEquals("", LyricsVideo.select(start + unrelated + end, song));
        for (String label : Arrays.asList("가사","Lyrics","歌詞","Official Lyric Video")) {
            assertEquals("z1234567890", LyricsVideo.select(start + unrelated + ","
                    + video("z1234567890","가수명 - A & B [" + label + "]","3:14") + end, song));
        }
        assertEquals("", LyricsVideo.select("<html>Unavailable</html>", song));
    }

    @Test public void mobileSearchMetadataIsReadWithoutEvaluatingScripts() throws Exception {
        String data = "{\"contents\":{\"sectionListRenderer\":{\"contents\":[{\"itemSectionRenderer\":{\"contents\":["
                + "{\"videoWithContextRenderer\":{\"videoId\":\"u9876543210\","
                + "\"headline\":{\"runs\":[{\"text\":\"Test Artist - \"},{\"text\":\"One (가사)\"}]},"
                + "\"lengthText\":{\"runs\":[{\"text\":\"3:39\"}]}}}]}}]}}}";
        String wrapped = "var ytInitialData = '" + data.replace("{","\\x7b").replace("\"","\\x22") + "';unused();";
        var entry = new KoreaChart.Entry("1", "One", "Test Artist", 0, "");
        assertEquals("u9876543210", LyricsVideo.select(wrapped,entry));
        assertThrows(java.io.IOException.class, () -> LyricsVideo.select("ytInitialData = '\\x5", entry));
    }

    @Test public void weatherCodes() {
        assertEquals("맑음", MixWeather.classify(0));
        assertEquals("흐림", MixWeather.classify(3));
        assertEquals("비", MixWeather.classify(61));
        assertEquals("눈", MixWeather.classify(73));
        assertEquals("눈", MixWeather.classify(86));
        assertEquals("", MixWeather.classify(-1));
    }
}
