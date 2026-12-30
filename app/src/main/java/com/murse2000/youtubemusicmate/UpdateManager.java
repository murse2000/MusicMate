package com.murse2000.youtubemusicmate;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.method.ScrollingMovementMethod;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * GitHub 릴리스 기반 자동 업데이트.
 * 실행 시 최신 릴리스를 확인하고, 새 버전이 있으면 변경 내역을 알린 뒤
 * APK를 자동으로 내려받아 시스템 설치 화면을 실행한다.
 * 설치 자체는 Android 정책상 시스템 확인 화면에서 사용자가 눌러야 한다.
 */
final class UpdateManager {
    private static final String PREFS = "update_prefs";
    private static final String KEY_SKIPPED = "skipped_version";
    private static final String CHANNEL_ID = "app_updates";
    private static final String CHANNEL_DONE_ID = "app_updates_done";
    private static final int NOTIFICATION_ID = 42001;
    private static volatile boolean checkedThisProcess;

    private static final class ReleaseInfo {
        String version;
        String notes;
        String apkUrl;
        String apkName;
        long apkSize;
    }

    private UpdateManager() {
    }

    static void checkOnLaunch(Activity activity) {
        if (checkedThisProcess) return;
        checkedThisProcess = true;
        check(activity, false);
    }

    static void checkNow(Activity activity) {
        check(activity, true);
    }

    private static void check(Activity activity, boolean manual) {
        Thread thread = new Thread(() -> {
            try {
                ReleaseInfo info = fetchLatest("murse2000/MusicMate");
                if (info == null) {
                    if (manual) toast(activity, "업데이트 확인에 실패했습니다. 네트워크를 확인해 주세요.");
                    return;
                }
                if (!isNewer(info.version, BuildConfig.VERSION_NAME)) {
                    if (manual) toast(activity, "이미 최신 버전입니다. (현재 " + BuildConfig.VERSION_NAME + ")");
                    return;
                }
                if (!manual) {
                    SharedPreferences prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                    if (info.version.equals(prefs.getString(KEY_SKIPPED, ""))) return;
                }
                activity.runOnUiThread(() -> showUpdateDialog(activity, info));
            } catch (Exception ignored) {
                if (manual) toast(activity, "업데이트 확인에 실패했습니다. 네트워크를 확인해 주세요.");
            }
        });
        thread.setName("app-update-check");
        thread.start();
    }

    private static void toast(Activity activity, String message) {
        activity.runOnUiThread(() -> {
            if (!activity.isFinishing() && !activity.isDestroyed()) {
                Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private static ReleaseInfo fetchLatest(String repo) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(
                "https://api.github.com/repos/" + repo + "/releases/latest").openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(30000);
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        connection.setRequestProperty("User-Agent", "MusicMate-Updater");
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) return null;
            java.io.ByteArrayOutputStream bodyOut = new java.io.ByteArrayOutputStream();
            try (InputStream in = connection.getInputStream()) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) != -1) bodyOut.write(buffer, 0, read);
            }
            JSONObject json = new JSONObject(bodyOut.toString("UTF-8"));
            ReleaseInfo info = new ReleaseInfo();
            String tag = json.optString("tag_name", "");
            info.version = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
            info.notes = json.optString("body", "").trim();
            JSONArray assets = json.optJSONArray("assets");
            if (assets == null) return null;
            String abi = "";
            if (Build.SUPPORTED_ABIS.length > 0) abi = Build.SUPPORTED_ABIS[0];
            // 같은 릴리스에 워치용 APK도 함께 올라오므로 워치 APK는 제외하고 폰용만 고른다.
            JSONObject best = null;
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.getJSONObject(i);
                String name = asset.optString("name", "");
                String lower = name.toLowerCase(java.util.Locale.ROOT);
                if (!lower.endsWith(".apk") || lower.contains("watch") || lower.contains("wear")) continue;
                if (best == null) {
                    best = asset;
                    continue;
                }
                String bestLower = best.optString("name", "").toLowerCase(java.util.Locale.ROOT);
                boolean betterAbi = !abi.isEmpty() && lower.contains(abi) && !bestLower.contains(abi);
                boolean betterName = lower.contains("youtubemusicmate") && !bestLower.contains("youtubemusicmate");
                boolean samePrefs = !betterAbi && !betterName && lower.contains(abi) == bestLower.contains(abi)
                        && lower.contains("youtubemusicmate") == bestLower.contains("youtubemusicmate");
                if (betterAbi || betterName
                        || (samePrefs && asset.optLong("size", 0) > best.optLong("size", 0))) {
                    best = asset;
                }
            }
            if (best == null) return null;
            info.apkName = best.optString("name", "update.apk");
            info.apkUrl = best.optString("browser_download_url", "");
            info.apkSize = best.optLong("size", 0);
            if (info.version.isEmpty() || info.apkUrl.isEmpty()) return null;
            return info;
        } finally {
            connection.disconnect();
        }
    }

    static boolean isNewer(String latest, String current) {
        int[] a = parseVersion(latest);
        int[] b = parseVersion(current);
        int length = Math.max(a.length, b.length);
        for (int i = 0; i < length; i++) {
            int x = i < a.length ? a[i] : 0;
            int y = i < b.length ? b[i] : 0;
            if (x != y) return x > y;
        }
        return false;
    }

    private static int[] parseVersion(String version) {
        String[] parts = version.split("\\.");
        int[] result = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            StringBuilder digits = new StringBuilder();
            for (int j = 0; j < parts[i].length(); j++) {
                char c = parts[i].charAt(j);
                if (Character.isDigit(c)) digits.append(c);
                else break;
            }
            result[i] = digits.length() == 0 ? 0 : Integer.parseInt(digits.toString());
        }
        return result;
    }

    private static void showUpdateDialog(Activity activity, ReleaseInfo info) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        String notes = info.notes.isEmpty()
                ? "이 릴리스에 대한 변경 내용이 없습니다."
                : info.notes;

        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(activity, 20);
        content.setPadding(padding, padding / 2, padding, 0);

        TextView notesView = new TextView(activity);
        notesView.setText(notes);
        notesView.setTextSize(14f);
        notesView.setMovementMethod(new ScrollingMovementMethod());
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(notesView);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(activity, 160));
        scroll.setLayoutParams(scrollParams);
        content.addView(scroll);

        ProgressBar progress = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        progressParams.topMargin = dp(activity, 16);
        progress.setLayoutParams(progressParams);
        content.addView(progress);

        TextView status = new TextView(activity);
        status.setTextSize(13f);
        status.setTextColor(Color.GRAY);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        statusParams.topMargin = dp(activity, 8);
        status.setLayoutParams(statusParams);
        content.addView(status);

        // APK 설치 허용이 없으면 다운로드 전에 설정으로 안내한다.
        boolean canInstall = Build.VERSION.SDK_INT < 26
                || activity.getPackageManager().canRequestPackageInstalls();
        AtomicBoolean cancelled = new AtomicBoolean(false);
        final File[] downloaded = new File[1];

        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle("새 버전 " + info.version + " 이용 가능")
                .setView(content)
                .setCancelable(false);
        if (canInstall) {
            status.setText("업데이트를 자동으로 내려받는 중입니다…");
            builder.setPositiveButton("지금 설치", (dialog, which) -> {
                if (downloaded[0] != null) launchInstaller(activity, downloaded[0]);
            });
            builder.setNegativeButton("나중에", (dialog, which) -> {
                cancelled.set(true);
                skipVersion(activity, info.version);
                cancelNotification(activity);
            });
        } else {
            status.setText("설치하려면 앱 설치 허용이 필요합니다.");
            progress.setVisibility(View.GONE);
            builder.setPositiveButton("설정 열기", (dialog, which) -> {
                Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.getPackageName()));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    activity.startActivity(intent);
                } catch (RuntimeException ignored) {
                }
            });
            builder.setNegativeButton("나중에", (dialog, which) -> skipVersion(activity, info.version));
        }
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> {
            if (dialog.getButton(AlertDialog.BUTTON_POSITIVE) != null) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(!canInstall || downloaded[0] != null);
            }
        });
        // 다운로드 중 화면이 꺼지면 설치 화면 실행이 차단되므로 화면을 켜 둔다.
        PowerManager.WakeLock wakeLock = null;
        if (canInstall) {
            activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            PowerManager powerManager =
                    (PowerManager) activity.getSystemService(Context.POWER_SERVICE);
            if (powerManager != null) {
                wakeLock = powerManager.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK, "MusicMate:UpdateDownload");
                wakeLock.acquire(10 * 60 * 1000L);
            }
        }
        final PowerManager.WakeLock downloadWakeLock = wakeLock;
        dialog.setOnDismissListener(d -> {
            activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (downloadWakeLock != null && downloadWakeLock.isHeld()) downloadWakeLock.release();
        });
        dialog.show();
        if (!canInstall) return;

        // 안내와 동시에 자동으로 내려받는다.
        WeakReference<Activity> ref = new WeakReference<>(activity);
        Thread downloadThread = new Thread(() -> downloadAndInstall(ref, info, cancelled, downloaded,
                progress, status, dialog));
        downloadThread.setName("app-update-download");
        downloadThread.start();
    }

    private static void downloadAndInstall(WeakReference<Activity> ref, ReleaseInfo info,
                                           AtomicBoolean cancelled, File[] downloaded,
                                           ProgressBar progress, TextView status, AlertDialog dialog) {
        Activity activity = ref.get();
        if (activity == null) return;
        Handler handler = new Handler(Looper.getMainLooper());
        File file = new File(new File(activity.getCacheDir(), "updates"), sanitize(info.apkName));
        try {
            file.getParentFile().mkdirs();
            if (file.exists()) file.delete();
            HttpURLConnection connection = (HttpURLConnection) new URL(info.apkUrl).openConnection();
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(60000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "MusicMate-Updater");
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                throw new IllegalStateException("HTTP " + connection.getResponseCode());
            }
            long total = info.apkSize > 0 ? info.apkSize : connection.getContentLengthLong();
            long done = 0;
            int lastPercent = -1;
            try (InputStream in = connection.getInputStream();
                 OutputStream out = new FileOutputStream(file)) {
                byte[] buffer = new byte[16384];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    if (cancelled.get()) {
                        connection.disconnect();
                        file.delete();
                        return;
                    }
                    out.write(buffer, 0, read);
                    done += read;
                    if (total > 0) {
                        int percent = (int) (done * 100 / total);
                        if (percent != lastPercent) {
                            lastPercent = percent;
                            updateProgress(activity, info, percent, total, done);
                            int shown = percent;
                            handler.post(() -> {
                                progress.setProgress(shown);
                                status.setText("내려받는 중… " + shown + "%");
                            });
                        }
                    }
                }
            } finally {
                connection.disconnect();
            }
            if (cancelled.get()) {
                file.delete();
                return;
            }
            if (total > 0 && done != total) throw new IllegalStateException("다운로드 크기 불일치");
            downloaded[0] = file;
            handler.post(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                status.setText("다운로드 완료. [지금 설치]를 눌러주세요.");
                progress.setProgress(100);
                if (dialog.getButton(AlertDialog.BUTTON_POSITIVE) != null) {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                }
                Toast.makeText(activity, "업데이트 다운로드 완료", Toast.LENGTH_SHORT).show();
                // 자동으로 닫지 않고 설치 버튼을 기다린다. 자리를 비운 경우를 대비해 알림으로도 안내한다.
                showInstallNotification(activity, file);
            });
        } catch (Exception e) {
            file.delete();
            handler.post(() -> {
                cancelNotification(activity);
                if (!activity.isFinishing() && !activity.isDestroyed() && !cancelled.get()) {
                    status.setText("다운로드에 실패했습니다. 잠시 후 다시 실행해 주세요.");
                    Toast.makeText(activity, "업데이트 다운로드 실패", Toast.LENGTH_LONG).show();
                }
            });
        }
    }

    private static Intent installerIntent(Activity activity, File file) {
        Uri uri = FileProvider.getUriForFile(activity,
                activity.getPackageName() + ".updates", file);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        return intent;
    }

    private static void launchInstaller(Activity activity, File file) {
        try {
            activity.startActivity(installerIntent(activity, file));
            cancelNotification(activity);
        } catch (RuntimeException e) {
            showInstallNotification(activity, file);
            Toast.makeText(activity, "설치 화면을 열 수 없어 알림으로 안내합니다.", Toast.LENGTH_LONG).show();
        }
    }

    private static void showInstallNotification(Activity activity, File file) {
        try {
            PendingIntent pending = PendingIntent.getActivity(activity, 0, installerIntent(activity, file),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            NotificationManager manager = (NotificationManager)
                    activity.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null) return;
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL_DONE_ID, "앱 업데이트", NotificationManager.IMPORTANCE_DEFAULT));
            Notification notification = new Notification.Builder(activity, CHANNEL_DONE_ID)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle("업데이트 다운로드 완료")
                    .setContentText("눌러서 설치를 시작하세요.")
                    .setContentIntent(pending)
                    .setAutoCancel(true)
                    .build();
            if (manager.areNotificationsEnabled()) manager.notify(NOTIFICATION_ID, notification);
        } catch (RuntimeException ignored) {
        }
    }

    private static void updateProgress(Context context, ReleaseInfo info,
                                       int percent, long total, long done) {
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        manager.createNotificationChannel(new NotificationChannel(
                CHANNEL_ID, "앱 업데이트", NotificationManager.IMPORTANCE_LOW));
        Notification notification = new Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("새 버전 " + info.version + " 다운로드 중")
                .setContentText(percent + "% (" + (done / 1024 / 1024) + "MB"
                        + (total > 0 ? " / " + (total / 1024 / 1024) + "MB" : "") + ")")
                .setProgress(100, percent, false)
                .setOngoing(true)
                .build();
        if (manager.areNotificationsEnabled()) manager.notify(NOTIFICATION_ID, notification);
    }

    private static void cancelNotification(Context context) {
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) manager.cancel(NOTIFICATION_ID);
    }

    private static void skipVersion(Activity activity, String version) {
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_SKIPPED, version).apply();
    }

    private static String sanitize(String name) {
        String cleaned = name.replaceAll("[^A-Za-z0-9._-]", "_");
        return cleaned.isEmpty() ? "update.apk" : cleaned;
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
