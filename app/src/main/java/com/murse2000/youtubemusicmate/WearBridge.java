package com.murse2000.youtubemusicmate;

import android.content.Context;

import com.google.android.gms.wearable.PutDataMapRequest;
import com.google.android.gms.wearable.Wearable;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

/**
 * Galaxy Watch(Wear OS) 컴패니언 앱과 Wear Data Layer로 상태를 공유한다.
 */
final class WearBridge {
    static final String PATH_STATE = "/musicmate/state";
    static final String PATH_COMMAND = "/musicmate/command";
    static final String PATH_REQUEST = "/musicmate/request_state";

    private WearBridge() { }

    static void publish(Context context, JSONObject state) {
        try {
            PutDataMapRequest request = PutDataMapRequest.create(PATH_STATE);
            request.getDataMap().putByteArray("json", state.toString().getBytes(StandardCharsets.UTF_8));
            request.getDataMap().putLong("updatedAt", System.currentTimeMillis());
            request.setUrgent();
            Wearable.getDataClient(context.getApplicationContext())
                    .putDataItem(request.asPutDataRequest());
        } catch (RuntimeException ignored) {
            // Play Services가 없는 기기 등에서는 워치 연동만 건너뛴다.
        }
    }

    static void publishUnavailable(Context context) {
        try {
            publish(context, new JSONObject().put("available", false)
                    .put("updatedAt", System.currentTimeMillis()));
        } catch (JSONException ignored) { }
    }
}
