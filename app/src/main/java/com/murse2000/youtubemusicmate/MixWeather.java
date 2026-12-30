package com.murse2000.youtubemusicmate;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.Executors;
import org.json.*;

/** Only a manually selected city's public coordinates are sent. */
final class MixWeather {
    private static final Map<String,String> CITIES = new LinkedHashMap<>();
    static {
        CITIES.put("서울","37.57,126.98"); CITIES.put("부산","35.18,129.08");
        CITIES.put("인천","37.46,126.71"); CITIES.put("대구","35.87,128.60");
        CITIES.put("광주","35.16,126.85"); CITIES.put("대전","36.35,127.38");
        CITIES.put("울산","35.54,129.31"); CITIES.put("세종","36.48,127.29");
        CITIES.put("수원","37.26,127.03"); CITIES.put("춘천","37.88,127.73");
        CITIES.put("강릉","37.75,128.88"); CITIES.put("청주","36.64,127.49");
        CITIES.put("천안","36.82,127.15"); CITIES.put("전주","35.82,127.15");
        CITIES.put("목포","34.81,126.39"); CITIES.put("여수","34.76,127.66");
        CITIES.put("포항","36.02,129.34"); CITIES.put("창원","35.23,128.68");
        CITIES.put("제주","33.50,126.53");
    }
    static final List<String> CONDITIONS = Arrays.asList("맑음","흐림","비","눈");
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final java.util.concurrent.Executor worker = Executors.newSingleThreadExecutor();
    private final Set<Runnable> observers = new HashSet<>();
    private String waiting = "", error = "";
    private long attempt;

    MixWeather(Context context) { prefs = context.getSharedPreferences("mix_weather", Context.MODE_PRIVATE); }
    void observe(Runnable r) { observers.add(r); }
    void remove(Runnable r) { observers.remove(r); }

    String selection() { return prefs.getString("choice", ""); }
    String condition() {
        String selected = selection();
        if (CONDITIONS.contains(selected)) return selected;
        if (CITIES.containsKey(selected) && selected.equals(prefs.getString("city",""))
                && System.currentTimeMillis() - prefs.getLong("at",0) < 3 * 3600000L)
            return prefs.getString("condition","");
        return "";
    }

    void select(String choice) {
        if (!choice.isEmpty() && !CITIES.containsKey(choice) && !CONDITIONS.contains(choice)) return;
        prefs.edit().clear().putString("choice",choice).apply();
        waiting = error = "";
        attempt = 0;
        refresh(true);
    }

    static String classify(int code) {
        if (code < 0 || code > 99) return "";
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return "눈";
        if (code >= 51) return "비";
        return code <= 1 ? "맑음" : "흐림";
    }

    void refresh(boolean force) {
        String city = selection();
        if (!CITIES.containsKey(city) || waiting.equals(city)) return;
        long now = System.currentTimeMillis();
        if (!force && (now - prefs.getLong("at",0) < 3600000L || now - attempt < 60000)) return;
        attempt = now;
        waiting = city;
        error = "";
        worker.execute(() -> {
            String value = lookup(city);
            main.post(() -> {
                if (!selection().equals(city)) return;
                waiting = "";
                if (value.isEmpty()) error = "날씨를 받지 못했습니다. 직접 날씨를 고를 수도 있습니다.";
                else prefs.edit().putString("city", city).putString("condition", value)
                        .putLong("at", System.currentTimeMillis()).apply();
                for (var r : new ArrayList<>(observers)) r.run();
            });
        });
    }

    private static String lookup(String city) {
        try {
            String[] point = CITIES.get(city).split(",");
            URL url = new URL("https://api.open-meteo.com/v1/forecast?latitude=" + point[0]
                    + "&longitude=" + point[1] + "&current=weather_code&timezone=auto");
            var http = (HttpURLConnection) url.openConnection();
            http.setInstanceFollowRedirects(false);
            http.setConnectTimeout(5000);
            http.setReadTimeout(6000);
            try (var in = http.getInputStream(); var out = new ByteArrayOutputStream()) {
                byte[] buf = new byte[1024];
                for (int n; (n = in.read(buf)) != -1;) {
                    if (out.size() + n > 16384) return "";
                    out.write(buf,0,n);
                }
                return classify(new JSONObject(out.toString("UTF-8")).getJSONObject("current").getInt("weather_code"));
            } finally { http.disconnect(); }
        } catch (Exception ignored) { return ""; }
    }

    JSONObject view() throws JSONException {
        return new JSONObject().put("choice", selection()).put("condition", condition())
                .put("at", prefs.getLong("at",0)).put("cities", new JSONArray(CITIES.keySet()))
                .put("waiting", !waiting.isEmpty()).put("error", error);
    }
}
