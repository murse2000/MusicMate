package com.murse2000.youtubemusicmate;

import com.google.android.gms.wearable.MessageEvent;
import com.google.android.gms.wearable.WearableListenerService;

import java.nio.charset.StandardCharsets;

/**
 * 워치 앱이 보낸 명령(재생/일시정지, 다음 곡 등)과 상태 요청을 받는다.
 */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class WearCommandService extends WearableListenerService {
    @Override
    public void onMessageReceived(MessageEvent event) {
        if (event == null || event.getPath() == null) return;
        String path = event.getPath();
        if (WearBridge.PATH_REQUEST.equals(path)) {
            PlaybackService.requestWearStateFromWatch(getApplicationContext());
        } else if (WearBridge.PATH_COMMAND.equals(path)) {
            byte[] data = event.getData();
            String raw = data == null ? "" : new String(data, StandardCharsets.UTF_8);
            PlaybackService.commandFromWatch(getApplicationContext(), raw);
        }
    }
}
