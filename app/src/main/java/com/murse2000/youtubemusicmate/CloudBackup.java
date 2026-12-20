package com.murse2000.youtubemusicmate;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * WebDAV 클라우드 백업. 비밀번호는 Android Keystore AES-GCM으로 암호화해 저장한다.
 */
final class CloudBackup {
    private static final String KEY_ALIAS = "musicmate-webdav-key";
    private static final AtomicBoolean uploading = new AtomicBoolean(false);
    private static volatile Runnable listener;

    private CloudBackup() { }

    static void setListener(Runnable callback) { listener = callback; }

    static boolean isEnabled(Context context) {
        return context.getSharedPreferences("music", Context.MODE_PRIVATE)
                .getBoolean("cloudBackupEnabled", false);
    }

    static void saveConfig(Context context, String url, String user, String password, boolean enabled) {
        SharedPreferences.Editor editor = context.getSharedPreferences("music", Context.MODE_PRIVATE).edit()
                .putString("webdavUrl", url == null ? "" : url.trim())
                .putString("webdavUser", user == null ? "" : user.trim())
                .putBoolean("cloudBackupEnabled", enabled);
        if (password != null && !password.isEmpty()) {
            try {
                editor.putString("webdavPass", encrypt(password));
            } catch (Exception ignored) { }
        }
        editor.apply();
    }

    static boolean hasPassword(Context context) {
        return !loadPassword(context).isEmpty();
    }

    static void uploadAsync(Context context, byte[] json, String name) {
        final Context app = context.getApplicationContext();
        SharedPreferences prefs = app.getSharedPreferences("music", Context.MODE_PRIVATE);
        if (!prefs.getBoolean("cloudBackupEnabled", false)) return;
        String url = prefs.getString("webdavUrl", "").trim();
        if (url.isEmpty()) return;
        if (!uploading.compareAndSet(false, true)) return;
        final String user = prefs.getString("webdavUser", "");
        final String pass = loadPassword(app);
        new Thread(() -> {
            try {
                upload(url, user, pass, json);
                prefs.edit().putLong("lastCloudBackupAt", System.currentTimeMillis())
                        .putBoolean("lastCloudBackupOk", true)
                        .putString("lastCloudBackupStatus", "업로드 완료").apply();
            } catch (Exception e) {
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                prefs.edit().putLong("lastCloudBackupAt", System.currentTimeMillis())
                        .putBoolean("lastCloudBackupOk", false)
                        .putString("lastCloudBackupStatus", "실패: " + message).apply();
            } finally {
                uploading.set(false);
                Runnable callback = listener;
                if (callback != null) callback.run();
            }
        }, "musicmate-webdav").start();
    }

    private static void upload(String folderUrl, String user, String password, byte[] json) throws IOException {
        String target = folderUrl.endsWith("/") ? folderUrl + "musicmate-latest.json" : folderUrl;
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(target).openConnection();
            connection.setRequestMethod("PUT");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(20000);
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(json.length);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            if (!user.isEmpty() || !password.isEmpty()) {
                String token = Base64.encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8),
                        Base64.NO_WRAP);
                connection.setRequestProperty("Authorization", "Basic " + token);
            }
            try (OutputStream out = connection.getOutputStream()) {
                out.write(json);
            }
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                String detail = "";
                try (InputStream error = connection.getErrorStream()) {
                    if (error != null) {
                        byte[] buffer = new byte[256];
                        int read = error.read(buffer);
                        if (read > 0) detail = " " + new String(buffer, 0, read, StandardCharsets.UTF_8).trim();
                    }
                } catch (IOException ignored) { }
                throw new IOException("HTTP " + code + detail);
            }
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static SecretKey secretKey() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (!store.containsAlias(KEY_ALIAS)) {
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build());
            generator.generateKey();
        }
        return ((KeyStore.SecretKeyEntry) store.getEntry(KEY_ALIAS, null)).getSecretKey();
    }

    private static String encrypt(String value) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, secretKey());
        byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        return Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + ":" + Base64.encodeToString(encrypted, Base64.NO_WRAP);
    }

    private static String loadPassword(Context context) {
        String stored = context.getSharedPreferences("music", Context.MODE_PRIVATE).getString("webdavPass", "");
        if (stored == null || stored.isEmpty()) return "";
        try {
            String[] parts = stored.split(":", 2);
            if (parts.length != 2) return "";
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
            return new String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    static JSONObject statusJson(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("music", Context.MODE_PRIVATE);
        try {
            return new JSONObject().put("lastCloudBackupAt", prefs.getLong("lastCloudBackupAt", 0))
                    .put("lastCloudBackupStatus", prefs.getString("lastCloudBackupStatus", ""))
                    .put("lastCloudBackupOk", prefs.getBoolean("lastCloudBackupOk", false));
        } catch (Exception e) {
            return new JSONObject();
        }
    }
}
