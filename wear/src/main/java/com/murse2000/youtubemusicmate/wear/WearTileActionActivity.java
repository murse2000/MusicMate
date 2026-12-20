package com.murse2000.youtubemusicmate.wear;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.wear.tiles.TileService;

import com.google.android.gms.wearable.Node;
import com.google.android.gms.wearable.Wearable;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * 타일 버튼을 눌렀을 때 폰으로 명령을 보내는 투명 런처.
 */
public final class WearTileActionActivity extends Activity {
    private static final Set<String> ALLOWED = new HashSet<>(Arrays.asList("toggle", "next", "previous"));

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String cmd = getIntent() == null ? "" : getIntent().getStringExtra("cmd");
        if (cmd != null && ALLOWED.contains(cmd)) {
            try {
                byte[] payload = new JSONObject().put("cmd", cmd).toString().getBytes(StandardCharsets.UTF_8);
                Wearable.getNodeClient(this).getConnectedNodes().addOnSuccessListener(nodes -> {
                    try {
                        for (Node node : nodes) {
                            Wearable.getMessageClient(this).sendMessage(node.getId(), "/musicmate/command", payload);
                        }
                    } catch (RuntimeException ignored) { }
                });
            } catch (Exception ignored) { }
        }
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try {
                TileService.getUpdater(this).requestUpdate(MusicTileService.class);
            } catch (RuntimeException ignored) { }
            finish();
        }, 450);
    }
}
