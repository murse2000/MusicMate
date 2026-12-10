package com.murse2000.youtubemusicmate;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;

import java.util.List;

/**
 * 다운로드 대기열을 앱 화면을 닫은 뒤에도 계속 처리하기 위한 전경 서비스.
 */
public final class DownloadService extends Service {
    private static final String CHANNEL_ID = "downloads";
    private static final int NOTIFICATION_ID = 42002;
    private static final String ACTION_CANCEL_ALL = "com.murse2000.youtubemusicmate.CANCEL_ALL_DOWNLOADS";

    private final DownloadQueue.Listener listener = this::updateNotification;
    private DownloadQueue queue;

    static void start(Context context) {
        try {
            context.startForegroundService(new Intent(context, DownloadService.class));
        } catch (RuntimeException ignored) {
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        queue = DownloadQueue.get(this);
        queue.addListener(listener);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_CANCEL_ALL.equals(intent.getAction())) {
            queue.cancelAll();
            return START_NOT_STICKY;
        }
        startForegroundWithNotification();
        if (queue.isIdle()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_REDELIVER_INTENT;
    }

    @Override
    public void onDestroy() {
        if (queue != null) queue.removeListener(listener);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void startForegroundWithNotification() {
        NotificationManager manager =
                (NotificationManager) getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL_ID, "다운로드", NotificationManager.IMPORTANCE_LOW));
        }
        startForeground(NOTIFICATION_ID, buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
    }

    private void updateNotification() {
        if (queue == null) return;
        if (queue.isIdle()) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return;
        }
        NotificationManager manager =
                (NotificationManager) getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification());
    }

    private Notification buildNotification() {
        List<DownloadQueue.Item> items = queue.snapshot();
        DownloadQueue.Item current = null;
        int queued = 0;
        for (DownloadQueue.Item item : items) {
            if (item.status == DownloadQueue.Status.RUNNING) current = item;
            else if (item.status == DownloadQueue.Status.QUEUED) queued++;
        }
        String title = current == null ? "다운로드 대기 중" : current.displayTitle();
        String text = current == null ? "대기 중 " + queued + "곡"
                : (current.message.isEmpty() ? "다운로드 중" : current.message)
                + (queued > 0 ? " · 대기 " + queued + "곡" : "");
        Intent openApp = new Intent(this, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPending = PendingIntent.getActivity(this, 0, openApp,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent cancelIntent = new Intent(this, DownloadService.class).setAction(ACTION_CANCEL_ALL);
        PendingIntent cancelPending = PendingIntent.getService(this, 0, cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(openPending)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(
                        android.graphics.drawable.Icon.createWithResource(
                                this, android.R.drawable.ic_menu_close_clear_cancel),
                        "취소", cancelPending).build());
        if (current != null && current.percent >= 0) {
            builder.setProgress(100, current.percent, false);
        } else {
            builder.setProgress(0, 0, true);
        }
        return builder.build();
    }
}
