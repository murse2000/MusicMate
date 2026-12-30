package com.murse2000.youtubemusicmate;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;
import org.json.*;

final class DriveMode {
    static final String AUTO="androidAuto", MIX="driveMix", AM="driveAM", PM="drivePM", RESUME="driveResume";
    final AudioLibrary library;
    final Context app;
    String key="";
    JSONObject config=new JSONObject();
    private String counted="";
    private long started;

    DriveMode(Context app,AudioLibrary library) {
        this.app=app;
        this.library=library;
    }

    SharedPreferences history() {
        return app.getSharedPreferences("drive_"+(key.isEmpty()?AUTO:key.replace(':','_')),0);
    }

    boolean active() { return !key.isEmpty(); }

    static String scheduled(JSONObject profile, Calendar clock) {
        int day=clock.get(Calendar.DAY_OF_WEEK);
        int minute=clock.get(Calendar.HOUR_OF_DAY)*60+clock.get(Calendar.MINUTE);
        if(profile.optBoolean("weekends") || (day!=Calendar.SATURDAY && day!=Calendar.SUNDAY)) {
            for(String part:new String[]{AM,PM}) {
                String scope=profile.optString(part,"");
                int start=profile.optInt(part+"Start",part.equals(AM)?420:1020);
                int end=profile.optInt(part+"End",part.equals(AM)?600:1200);
                if(!scope.isEmpty() && minute>=start && minute<end) return scope;
            }
        }
        return profile.optString("scope",RESUME);
    }

    void select(String id,JSONObject profile) {
        if(!id.equals(key)) counted="";
        key=id;
        config=profile;
    }

    void listen(String songId) {
        if(songId.equals(counted)) return;
        counted=songId;
        started=android.os.SystemClock.elapsedRealtime();
    }

    void credit(String songId) {
        if(!active() || songId.isEmpty() || !songId.equals(counted) || started<0 ||
                android.os.SystemClock.elapsedRealtime()-started<15000) return;
        started=-1;
        var h=history();
        String k="plays."+songId;
        h.edit().putInt(k,h.getInt(k,0)+1).putLong("last."+songId,System.currentTimeMillis()).apply();
    }

    List<AudioLibrary.Song> mix() {
        var h=history();
        var tracks=library.snapshot();
        long cutoff=System.currentTimeMillis()-4*3600000L;
        Map<String,Integer> scores=new HashMap<>();
        for(var song:tracks) {
            int count=h.getInt("plays."+song.id(),0);
            long last=h.getLong("last."+song.id(),0L);
            int score=Math.min(12,count)*5+(library.isFavorite(song.id())?18:0)
                    +Math.min(song.playCount(),9)-(last>cutoff?80:0);
            scores.put(song.id(),score);
        }
        tracks.sort(Comparator.comparingInt((AudioLibrary.Song s)->scores.get(s.id())).reversed());
        List<AudioLibrary.Song> result=new ArrayList<>();
        while(!tracks.isEmpty() && result.size()<30) {
            int next=0;
            if(!result.isEmpty()) {
                String last=result.get(result.size()-1).artist();
                for(int i=0;i<Math.min(6,tracks.size());i++)
                    if(!last.equals(tracks.get(i).artist())) { next=i; break; }
            }
            result.add(tracks.remove(next));
        }
        return result;
    }

    List<AudioLibrary.Song> list(String scope) {
        if(scope.equals(AM)||scope.equals(PM)) scope=config.optString(scope,"");
        if(scope.equals(MIX)) return mix();
        if(scope.equals("favorites") || scope.equals("all") || scope.startsWith("playlist:"))
            return library.queue(scope);
        return Collections.emptyList();
    }

    List<AudioLibrary.Song> saved() {
        List<AudioLibrary.Song> tracks=new ArrayList<>();
        try {
            JSONArray ids=new JSONArray(history().getString("queue","[]"));
            for(int i=0;i<ids.length();i++) {
                var song=library.find(ids.optString(i));
                if(song!=null) tracks.add(song);
            }
        } catch(JSONException ignored) {}
        return tracks;
    }
}
