package com.murse2000.youtubemusicmate;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class MusicTileService extends TileService {
    static void requestUpdate(Context context) {
        try {
            requestListeningState(context, new ComponentName(context, MusicTileService.class));
        } catch (RuntimeException ignored) { }
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        updateTile();
    }

    private void updateTile() {
        Tile tile = getQsTile();
        if (tile == null) return;
        SharedPreferences prefs = getSharedPreferences("widget_state", MODE_PRIVATE);
        boolean playing = prefs.getBoolean("playing", false);
        String title = prefs.getString("title", "MusicMate");
        tile.setLabel(playing ? "MusicMate 일시정지" : "MusicMate 재생");
        tile.setSubtitle(title);
        boolean active = prefs.getBoolean("has_track", false);
        tile.setState(active ? (playing ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE) : Tile.STATE_INACTIVE);
        tile.setIcon(Icon.createWithResource(this, R.drawable.ic_tile_music));
        tile.updateTile();
    }

    // The PendingIntent overload was added in API 34. Only the legacy branch calls this.
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    @SuppressWarnings("deprecation")
    private void openBeforeAndroid14(Intent intent) {
        startActivityAndCollapse(intent);
    }

    @Override
    public void onClick() {
        super.onClick();
        if (!PlaybackService.externalCommand(this, "toggle")) {
            Intent open = new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                if (android.os.Build.VERSION.SDK_INT >= 34) {
                    startActivityAndCollapse(PendingIntent.getActivity(this, 0, open,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
                } else {
                    openBeforeAndroid14(open);
                }
            } catch (RuntimeException ignored) { }
            return;
        }
        new Handler(Looper.getMainLooper()).postDelayed(this::updateTile, 450);
    }
}
