package com.murse2000.youtubemusicmate;

import android.net.Uri;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Resolve just the selected chart row from public search metadata. Playback belongs to YouTube. */
final class LyricsVideo {
    private static final Pattern INITIAL = Pattern.compile("(?:var\\s+)?ytInitialData\\s*=\\s*(?=[{'\\\"])");
    private static final Pattern LYRICS = Pattern.compile("가사|歌詞|(?<![a-z])lyrics?(?![a-z])", Pattern.CASE_INSENSITIVE);
    private static final Pattern EXCLUDE = Pattern.compile(
            "노래방|커버|모음|무한반복|한시간|1시간|カラオケ|歌ってみた|\\b(cover|karaoke|instrumental|playlist|slowed|sped up|reaction|mix|remix|hour|hours|loop)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SPACE = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final Pattern DURATION = Pattern.compile("(?:[1-9]|1[0-4]):[0-5][0-9]");

    static String query(KoreaChart.Region region, KoreaChart.Entry entry) {
        String terms = switch (region) {
            case KR -> "가사 Lyrics";
            case JP -> "歌詞 Lyrics";
            default -> "Lyrics 가사";
        };
        return entry.artist().trim() + " " + entry.title().trim() + " " + terms;
    }

    static Uri search(KoreaChart.Region region, KoreaChart.Entry entry) {
        return Uri.parse("https://www.youtube.com/results").buildUpon()
                .appendQueryParameter("search_query", query(region, entry)).build();
    }

    private static String words(String text) {
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return SPACE.matcher(normalized).replaceAll(" ").trim();
    }

    private static boolean matches(KoreaChart.Entry entry, String heading) {
        if (!LYRICS.matcher(heading).find() || EXCLUDE.matcher(heading).find()) return false;
        String title = words(entry.title()), artist = words(entry.artist());
        if (title.isEmpty() || artist.isEmpty()) return false;
        String text = " " + words(LYRICS.matcher(heading).replaceAll(" ")) + " ";
        String by = " " + artist + " ";
        return text.contains(by) && text.replace(by, " ").contains(" " + title + " ");
    }

    private static String initialData(String html, int start) throws IOException {
        char quote = html.charAt(start);
        if (quote == '{') return html.substring(start);
        // Mobile search wraps JSON in a quoted string with hex escapes. Decode data only.
        StringBuilder json = new StringBuilder();
        for (int i = start + 1; i < html.length(); i++) {
            char c = html.charAt(i);
            if (c == quote) return json.toString();
            if (c == '\\') {
                if (++i == html.length()) break;
                c = html.charAt(i);
                if (c == 'x' || c == 'u') {
                    int n = c == 'x' ? 2 : 4;
                    int code = 0;
                    for (int k = 0; k < n; k++) {
                        if (++i == html.length()) throw new IOException("Short escape");
                        int digit = Character.digit(html.charAt(i), 16);
                        if (digit == -1) throw new IOException("Invalid escape");
                        code = 16 * code + digit;
                    }
                    c = (char) code;
                } else if (c == 'n') c = '\n';
                else if (c == 't') c = '\t';
                else if (c == 'r') c = '\r';
            }
            json.append(c);
        }
        throw new IOException("Truncated result data");
    }

    private static String value(JsonNode field) {
        if (field.has("simpleText")) return field.path("simpleText").asText("");
        if (field.isTextual()) return field.asText("");
        StringBuilder result = new StringBuilder();
        for (JsonNode run : field.path("runs")) result.append(run.path("text").asText(""));
        return result.toString();
    }

    static String select(String html, KoreaChart.Entry entry) throws IOException {
        var data = INITIAL.matcher(html);
        if (!data.find()) return "";
        // Read one JSON object, never evaluate page scripts or use a URL from the results.
        var root = new ObjectMapper().readTree(initialData(html, data.end()));
        var contents = root.path("contents");
        if (contents.has("twoColumnSearchResultsRenderer"))
            contents = contents.path("twoColumnSearchResultsRenderer").path("primaryContents");
        for (JsonNode section : contents.path("sectionListRenderer").path("contents")) {
            for (JsonNode item : section.path("itemSectionRenderer").path("contents")) {
                boolean mobile = item.has("videoWithContextRenderer");
                JsonNode video = item.path(mobile ? "videoWithContextRenderer" : "videoRenderer");
                String id = video.path("videoId").asText("");
                if (!ID.matcher(id).matches() || !DURATION.matcher(value(video.path("lengthText"))).matches())
                    continue;
                if (matches(entry, value(video.path(mobile ? "headline" : "title")))) return id;
            }
        }
        return "";
    }

    static Uri resolve(KoreaChart.Region region, KoreaChart.Entry entry) {
        Uri results = search(region, entry);
        try {
            Uri metadata = results.buildUpon().authority("m.youtube.com").build();
            var http = (HttpURLConnection) new URL(metadata.toString()).openConnection();
            http.setRequestProperty("Accept", "text/html");
            http.setRequestProperty("Accept-Language", "ko-KR,ko;q=0.9");
            http.setInstanceFollowRedirects(false);
            http.setConnectTimeout(2200);
            http.setReadTimeout(2500);
            try {
                if (http.getResponseCode() != 200) return results;
                try (InputStream input = http.getInputStream(); var out = new ByteArrayOutputStream()) {
                    byte[] buffer = new byte[16384];
                    for (int n; (n = input.read(buffer)) != -1;) {
                        if (Thread.currentThread().isInterrupted() || out.size() + n > 3_000_000) return results;
                        out.write(buffer, 0, n);
                    }
                    String id = select(out.toString(StandardCharsets.UTF_8.name()), entry);
                    if (!id.isEmpty()) return Uri.parse("https://www.youtube.com/watch?v=" + id);
                }
            } finally { http.disconnect(); }
        } catch (IOException | RuntimeException unavailable) {
            // Consent, network and page layout changes should still allow opening the normal search UI.
        }
        return results;
    }
}
