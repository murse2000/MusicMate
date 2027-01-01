package com.murse2000.youtubemusicmate;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class VoiceSettings {
    static final String INTENT_KEY = "com.murse2000.youtubemusicmate.FROM_SEARCH_INTENT";
    static final String TEST_KEY = "com.murse2000.youtubemusicmate.TEST_SEARCH";
    private static final int LIMIT = 20;
    private static final String[] FIELDS = { MediaStore.EXTRA_MEDIA_TITLE, MediaStore.EXTRA_MEDIA_ARTIST,
            MediaStore.EXTRA_MEDIA_ALBUM, MediaStore.EXTRA_MEDIA_GENRE, MediaStore.EXTRA_MEDIA_PLAYLIST };
    private static final String[] LABELS = {"제목", "가수", "앨범", "장르", "목록"};

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("voice_settings", Context.MODE_PRIVATE);
    }

    static Bundle intentHints(android.content.Intent intent) {
        Bundle hints = new Bundle();
        hints.putBoolean(INTENT_KEY, true);
        for (String name : FIELDS) {
            String value = shortText(intent.getStringExtra(name));
            if (!value.isEmpty()) hints.putString(name, value);
        }
        return hints;
    }

    private static JSONArray history(SharedPreferences prefs) {
        try { return new JSONArray(prefs.getString("events", "[]")); }
        catch (JSONException e) { return new JSONArray(); }
    }

    static String shortText(String text) {
        if (text == null) return "";
        return text.substring(0, Math.min(160, text.length()));
    }

    // Only the media request is visible here. No assumption about the assistant or the user's speech.
    static void record(Context context, String source, boolean projected, String action, String query,
                       Bundle extras, CarSearch.PlaybackPlan plan) {
        SharedPreferences prefs = prefs(context);
        if (!prefs.getBoolean("enabled", false)) return;
        try {
            JSONArray hints = new JSONArray();
            if (extras != null) {
                for (int i = 0; i < FIELDS.length; i++) {
                    String value = shortText(extras.getString(FIELDS[i]));
                    if (!value.isEmpty()) hints.put(LABELS[i] + " " + value);
                }
            }
            JSONObject event = new JSONObject().put("time", System.currentTimeMillis()).put("action", action)
                    .put("source", shortText(source)).put("projected", projected)
                    .put("query", shortText(query)).put("hints", hints)
                    .put("reason", plan.reason()).put("shuffle", plan.shuffle()).put("resume", plan.resume())
                    .put("count", plan.songs().size());
            append(prefs, event);
        } catch (JSONException ignored) {}
    }

    static void diagnostic(Context context, String source, boolean projected, String action, String reason) {
        SharedPreferences prefs = prefs(context);
        if (!prefs.getBoolean("enabled", false)) return;
        try {
            append(prefs, new JSONObject().put("time", System.currentTimeMillis()).put("action", action)
                    .put("source", shortText(source)).put("projected", projected).put("diagnostic", true)
                    .put("reason", reason).put("hints", new JSONArray()).put("query", ""));
        } catch (JSONException ignored) {}
    }

    private static void append(SharedPreferences prefs, JSONObject event) {
        JSONArray rows = history(prefs);
        while (rows.length() >= LIMIT) rows.remove(0);
        prefs.edit().putString("events", rows.put(event).toString()).apply();
    }

    static void validate(String text) {
        if (text.length() > 3000) throw new IllegalArgumentException("별칭 사전은 3,000자까지 저장할 수 있습니다.");
        int line = 0;
        for (String row : text.split("\n")) {
            line++;
            if (row.trim().isEmpty()) continue;
            if (row.indexOf('=') <= 0 || row.indexOf('=') != row.lastIndexOf('=') || row.split("=", 2)[0].contains(","))
                throw new IllegalArgumentException(line + "번째 줄을 가수명=별칭,다른 별칭 형식으로 입력하세요.");
            for (String word : row.split("[=,]", -1)) {
                if (CarSearch.normalize(word).isEmpty()) throw new IllegalArgumentException(line + "번째 줄에 빈 이름이 있습니다.");
            }
        }
    }

    static JSONObject handle(Context app, AudioLibrary library, PlaybackUi playback, JSONObject data) throws JSONException {
        SharedPreferences prefs = prefs(app);
        String action = data.optString("action");
        String id = data.optString("id");
        JSONObject result = new JSONObject().put("action", action);
        try {
            switch (action) {
                case "logging" -> {
                    boolean enabled = data.optBoolean("enabled");
                    var editor = prefs.edit().putBoolean("enabled", enabled);
                    if (!enabled) editor.remove("events");
                    editor.apply();
                }
                case "clear" -> prefs.edit().remove("events").apply();
                case "aliases" -> {
                    String text = data.optString("aliases").trim();
                    validate(text);
                    prefs.edit().putString("aliases", text).apply();
                    library.chart.invalidate();
                    BackupManager.schedule(app.getApplicationContext());
                    result.put("message", "가수 별칭을 저장했습니다.");
                }
                case "tags" -> {
                    if (library.find(id) == null) throw new IllegalArgumentException("보관함에서 곡을 찾을 수 없습니다.");
                    library.voiceTags.set(id, data);
                    BackupManager.schedule(app.getApplicationContext());
                    result.put("message", "검색 정보를 저장했습니다.");
                }
                case "preview", "play" -> {
                    String query = data.optString("query").trim();
                    if (query.isEmpty() || query.length() > 160) throw new IllegalArgumentException("명령을 1~160자로 입력하세요.");
                    CarSearch.PlaybackPlan plan = PlaybackService.previewSearch(query);
                    if (plan == null) throw new IllegalArgumentException("재생 서비스 연결 후 다시 시도하세요.");
                    JSONArray items = new JSONArray();
                    for (var song : plan.songs()) {
                        items.put(new JSONObject().put("artist", song.artist()).put("title", song.title()));
                        if (items.length() == 5) break;
                    }
                    result.put("preview", new JSONObject().put("query", query).put("count", plan.songs().size())
                            .put("reason", plan.reason()).put("shuffle", plan.shuffle()).put("resume", plan.resume())
                            .put("control", plan.control()).put("items", items));
                    if (action.equals("play") && plan.control()) {
                        if (!PlaybackService.testControl(query, plan)) throw new IllegalArgumentException("재생 상태를 확인하세요.");
                        result.put("message", plan.reason() + " 완료");
                    } else if (action.equals("play") && (plan.resume() || !plan.songs().isEmpty())) {
                        if (!playback.playSearch(query)) throw new IllegalArgumentException("재생 서비스에 연결되지 않았습니다.");
                        result.put("message", "재생을 요청했습니다.");
                    }
                }
            }
        } catch (IllegalArgumentException e) {
            result.put("error", e.getMessage());
        }
        return result.put("enabled", prefs.getBoolean("enabled", false)).put("events", history(prefs))
                .put("aliases", prefs.getString("aliases", "")).put("scanning", library.voiceTags.busy())
                .put("tag", library.voiceTags.describe(id));
    }
}
