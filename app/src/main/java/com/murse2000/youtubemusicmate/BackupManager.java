package com.murse2000.youtubemusicmate;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;

import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 라이브러리가 바뀐 뒤 잠시 후 자동으로 JSON 백업을 만들고 최근 N개만 남긴다.
 * 파일은 Download/YoutubeMusicMate/backups/ 에 저장되어 파일 관리자에서도 볼 수 있다.
 */
final class BackupManager {
    static final String BACKUP_PATH = Environment.DIRECTORY_DOWNLOADS + "/YoutubeMusicMate/backups/";
    private static final String NAME_PREFIX = "musicmate-auto-backup-";
    private static final int MAX_BACKUPS = 5;
    private static final long DEBOUNCE_MS = 60_000L;

    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static final Object TOKEN = new Object();
    private static volatile Context appContext;

    private BackupManager() { }

    static void schedule(Context context) {
        appContext = context.getApplicationContext();
        SharedPreferences prefs = appContext.getSharedPreferences("music", Context.MODE_PRIVATE);
        if (!prefs.getBoolean("autoBackup", true)) return;
        handler.removeCallbacksAndMessages(TOKEN);
        handler.postAtTime(() -> {
            final Context ctx = appContext;
            if (ctx == null) return;
            if (!ctx.getSharedPreferences("music", Context.MODE_PRIVATE).getBoolean("autoBackup", true)) return;
            new Thread(() -> {
                try {
                    createBackup(ctx);
                } catch (Exception ignored) {
                }
            }, "musicmate-auto-backup").start();
        }, TOKEN, SystemClock.uptimeMillis() + DEBOUNCE_MS);
    }

    static void cancelPending() {
        handler.removeCallbacksAndMessages(TOKEN);
    }

    static String createBackup(Context context) throws Exception {
        JSONObject backup = AudioLibrary.get(context).backupJson();
        byte[] bytes = backup.toString(2).getBytes(StandardCharsets.UTF_8);
        ContentResolver resolver = context.getContentResolver();
        String name = NAME_PREFIX + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".json";
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, name);
        values.put(MediaStore.Downloads.MIME_TYPE, "application/json");
        values.put(MediaStore.Downloads.RELATIVE_PATH, BACKUP_PATH);
        values.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri created = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (created == null) throw new IOException("백업 파일을 만들지 못했습니다.");
        boolean committed = false;
        try {
            try (OutputStream out = resolver.openOutputStream(created, "w")) {
                if (out == null) throw new IOException("백업 파일을 열지 못했습니다.");
                out.write(bytes);
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.Downloads.IS_PENDING, 0);
            if (resolver.update(created, done, null, null) != 1) throw new IOException("백업 파일을 완료하지 못했습니다.");
            committed = true;
        } finally {
            if (!committed) {
                try {
                    resolver.delete(created, null, null);
                } catch (RuntimeException ignored) {
                }
            }
        }
        prune(context);
        context.getSharedPreferences("music", Context.MODE_PRIVATE).edit()
                .putLong("lastAutoBackupAt", System.currentTimeMillis()).apply();
        try {
            CloudBackup.uploadAsync(context, bytes, name);
        } catch (RuntimeException ignored) { }
        return name;
    }

    private static void prune(Context context) {
        ContentResolver resolver = context.getContentResolver();
        String selection = MediaStore.Downloads.RELATIVE_PATH + " = ? AND "
                + MediaStore.Downloads.DISPLAY_NAME + " LIKE ?";
        String[] args = {BACKUP_PATH, NAME_PREFIX + "%"};
        List<Uri> uris = new ArrayList<>();
        try (Cursor cursor = resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                new String[] {MediaStore.Downloads._ID}, selection, args,
                MediaStore.Downloads.DISPLAY_NAME + " DESC")) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    uris.add(ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cursor.getLong(0)));
                }
            }
        } catch (RuntimeException ignored) {
        }
        for (int index = MAX_BACKUPS; index < uris.size(); index++) {
            try {
                resolver.delete(uris.get(index), null, null);
            } catch (RuntimeException ignored) {
            }
        }
    }
}
