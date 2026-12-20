package com.murse2000.youtubemusicmate.wear;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.wear.tiles.TileService;

import com.google.android.gms.wearable.DataEvent;
import com.google.android.gms.wearable.DataEventBuffer;
import com.google.android.gms.wearable.DataItem;
import com.google.android.gms.wearable.DataMapItem;
import com.google.android.gms.wearable.WearableListenerService;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

/**
 * 워치 앱이 화면에 없을 때도 폰의 재생 상태를 캐시해 타일에 반영한다.
 */
public final class WearStateListenerService extends WearableListenerService {
    @Override
    public void onDataChanged(DataEventBuffer events) {
        try {
            for (int i = 0; i < events.getCount(); i++) {
                DataEvent event = events.get(i);
                if (event == null || event.getType() != DataEvent.TYPE_CHANGED) continue;
                DataItem item = event.getDataItem();
                if (item == null || item.getUri() == null
                        || !"/musicmate/state".equals(item.getUri().getPath())) continue;
                byte[] data = DataMapItem.fromDataItem(item).getDataMap().getByteArray("json");
                if (data == null) continue;
                try {
                    JSONObject state = new JSONObject(new String(data, StandardCharsets.UTF_8));
                    if (!state.optBoolean("available", false)) continue;
                    JSONObject track = state.optJSONObject("track");
                    SharedPreferences.Editor editor = getSharedPreferences("watch_state", Context.MODE_PRIVATE).edit()
                            .putBoolean("playing", state.optBoolean("playing", false));
                    if (track != null) {
                        editor.putBoolean("has_track", true)
                                .putString("title", track.optString("title", "MusicMate"))
                                .putString("artist", track.optString("artist", ""));
                    } else {
                        editor.putBoolean("has_track", false)
                                .putString("title", "MusicMate")
                                .putString("artist", "재생 중인 곡이 없습니다");
                    }
                    editor.apply();
                    try {
                        TileService.getUpdater(this).requestUpdate(MusicTileService.class);
                    } catch (RuntimeException ignored) { }
                } catch (Exception ignored) { }
            }
        } finally {
            events.release();
        }
    }
}
