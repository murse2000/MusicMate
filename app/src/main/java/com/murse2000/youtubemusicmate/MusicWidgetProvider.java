package com.murse2000.youtubemusicmate;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.RemoteViews;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class MusicWidgetProvider extends AppWidgetProvider {
    static final String ACTION_WIDGET = "com.murse2000.youtubemusicmate.WIDGET_COMMAND";
    private static final String EXTRA_CMD = "cmd";

    static void updateState(Context context, String title, String artist, boolean playing, boolean hasTrack) {
        context.getSharedPreferences("widget_state", Context.MODE_PRIVATE).edit()
                .putString("title", title).putString("artist", artist).putBoolean("playing", playing)
                .putBoolean("has_track", hasTrack).apply();
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        if (manager == null) return;
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, MusicWidgetProvider.class));
        for (int id : ids) updateWidget(context, manager, id, title, artist, playing);
    }

    private static void updateWidget(Context context, AppWidgetManager manager, int id,
                                     String title, String artist, boolean playing) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.music_widget);
        views.setTextViewText(R.id.widget_title, title == null || title.isEmpty() ? "MusicMate" : title);
        views.setTextViewText(R.id.widget_artist, artist == null || artist.isEmpty() ? "재생할 곡을 선택하세요" : artist);
        views.setImageViewResource(R.id.widget_play, playing ? R.drawable.widget_pause : R.drawable.widget_play);
        views.setOnClickPendingIntent(R.id.widget_play, command(context, "toggle"));
        views.setOnClickPendingIntent(R.id.widget_prev, command(context, "previous"));
        views.setOnClickPendingIntent(R.id.widget_next, command(context, "next"));
        Intent open = new Intent(context, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        views.setOnClickPendingIntent(R.id.widget_title, PendingIntent.getActivity(context, 10, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        views.setOnClickPendingIntent(R.id.widget_artist, PendingIntent.getActivity(context, 11, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        manager.updateAppWidget(id, views);
    }

    private static PendingIntent command(Context context, String cmd) {
        Intent intent = new Intent(context, MusicWidgetProvider.class).setAction(ACTION_WIDGET).putExtra(EXTRA_CMD, cmd);
        return PendingIntent.getBroadcast(context, cmd.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        SharedPreferences prefs = context.getSharedPreferences("widget_state", Context.MODE_PRIVATE);
        String title = prefs.getString("title", "MusicMate");
        String artist = prefs.getString("artist", "재생할 곡을 선택하세요");
        boolean playing = prefs.getBoolean("playing", false);
        for (int id : appWidgetIds) updateWidget(context, manager, id, title, artist, playing);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && ACTION_WIDGET.equals(intent.getAction())) {
            String cmd = intent.getStringExtra(EXTRA_CMD);
            if (cmd != null && !PlaybackService.externalCommand(context, cmd)) {
                Intent open = new Intent(context, MainActivity.class)
                        .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                try {
                    context.startActivity(open);
                } catch (RuntimeException ignored) { }
            }
            return;
        }
        super.onReceive(context, intent);
    }
}
