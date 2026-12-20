package com.murse2000.youtubemusicmate;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.media3.common.util.UnstableApi;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

@UnstableApi
public final class MainActivity extends Activity {
    private static final String ASSET_HOST = "appassets.androidplatform.net";
    private static final String INDEX = "https://" + ASSET_HOST + "/index.html";
    private static final int FOLDER_REQUEST = 1;
    private static final int MP3_REQUEST = 2;
    private static final int LYRICS_REQUEST = 3;
    private static final int EXPORT_REQUEST = 4;
    private static final int IMPORT_REQUEST = 5;

    private WebView page;
    private AlertDialog exitDialog;
    private MusicSession session;
    private AudioLibrary library;
    private PlaybackUi playback;
    private TrackDetails details;
    private LyricsStore lyricsStore;
    private final ExecutorService detailWorker = Executors.newFixedThreadPool(2);
    private boolean ready;
    private boolean resumed;
    private final Runnable libraryListener = this::displayLibrary;
    private final Runnable statsListener = () -> { if (resumed) displayLibrary(); };
    private final java.util.function.Consumer<JSONObject> sessionListener = this::display;
    private String requestedTab;
    private String lyricImportId = "";
    private String requestedLyricId = "";
    private int lyricRequest;
    private Future<?> lyricTask;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        session = MusicSession.get(getApplicationContext());
        library = AudioLibrary.get(getApplicationContext());
        details = new TrackDetails(getApplicationContext());
        lyricsStore = new LyricsStore(getApplicationContext());
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        library.addListener(libraryListener);
        library.addStatsListener(statsListener);
        playback = new PlaybackUi(getApplicationContext(), data -> sendToPage("renderPlayback", data.toString()));
        page = new WebView(this);
        page.setBackgroundColor(0xff120e18);
        page.getSettings().setJavaScriptEnabled(true);
        page.getSettings().setAllowFileAccess(false);
        page.getSettings().setAllowContentAccess(false);
        page.getSettings().setSupportMultipleWindows(false);
        page.setWebViewClient(new LocalAssets());
        page.addJavascriptInterface(new AppBridge(), "MusicMate");

        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(0xff120e18);
        frame.addView(page, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        frame.setOnApplyWindowInsetsListener((view, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                var keyboard = insets.getInsets(WindowInsets.Type.ime());
                view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard.bottom));
                return WindowInsets.CONSUMED;
            }
            return insets;
        });
        if (android.os.Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        setContentView(frame);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::handleBackPressed);
        }
        session.attach(sessionListener);
        UpdateManager.checkOnLaunch(this);
        if (savedInstanceState == null) handleIntent(getIntent());
        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true);
        }
        page.loadUrl(INDEX);
    }

    @Override
    public void onBackPressed() {
        handleBackPressed();
    }

    private void handleBackPressed() {
        if (exitDialog != null && exitDialog.isShowing()) return;
        if (page != null) {
            page.evaluateJavascript("window.MusicMateExit && window.MusicMateExit.show()", value -> {
                if (!"true".equals(value)) showNativeExitDialog();
            });
            return;
        }
        showNativeExitDialog();
    }

    private void showNativeExitDialog() {
        if (exitDialog != null && exitDialog.isShowing()) return;
        exitDialog = new AlertDialog.Builder(this)
                .setTitle("앱 종료")
                .setMessage("앱을 종료할까요?")
                .setPositiveButton("종료", (dialog, which) -> finish())
                .setNegativeButton("취소", null)
                .create();
        exitDialog.show();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        String wearCommand = intent.getStringExtra("wear_command");
        if (wearCommand != null && !wearCommand.isEmpty()) {
            // 워치가 폰 앱을 깨우며 전달한 명령. 서비스가 곧 시작되면 대기열에 저장됐다가 실행된다.
            selectTab("home");
            PlaybackService.commandFromWatch(getApplicationContext(), wearCommand);
        }
        if (Intent.ACTION_SEND.equals(intent.getAction())) {
            selectTab("download");
            session.receiveLink(intent.getCharSequenceExtra(Intent.EXTRA_TEXT));
        } else if (PlaybackService.SHOW_PLAYLIST.equals(intent.getAction())) {
            selectTab("home");
        }
    }

    private void display(JSONObject state) {
        sendToPage("renderMusicMate", state.toString());
    }

    private void displayLibrary() {
        sendToPage("renderPlaylist", library.forInterface().toString());
    }

    private void selectTab(String name) {
        if (ready) sendToPage("showMusicMateTab", name);
        else requestedTab = name;
    }

    private void sendToPage(String callback, String data) {
        // 화면이 백그라운드(주머니 속 차량 재생 등)일 때는 WebView로 보내지 않는다.
        // 복귀(onResume) 때 현재 상태를 다시 보내 맞춘다.
        if (ready && resumed && page != null) {
            page.evaluateJavascript("window." + callback + "(" + JSONObject.quote(data) + ")", null);
        }
    }

    private void paste() {
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        ClipData clip = clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            session.showMessage("클립보드가 비어 있습니다.");
            return;
        }
        session.receiveLink(clip.getItemAt(0).coerceToText(this));
    }

    private void chooseFolder() {
        if (session.isBusy()) return;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        try {
            startActivityForResult(intent, FOLDER_REQUEST);
        } catch (ActivityNotFoundException e) {
            session.showMessage("이 기기에서 저장 폴더 선택기를 열 수 없습니다.");
        }
    }

    private void chooseMp3() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("audio/mpeg")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(intent, MP3_REQUEST);
        } catch (ActivityNotFoundException e) {
            playback.showMessage("이 기기에서 MP3 선택기를 열 수 없습니다.");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;
        if (requestCode == FOLDER_REQUEST && data.getData() != null) {
            session.selectFolder(data.getData(), data.getFlags());
        } else if (requestCode == MP3_REQUEST) {
            importMp3(data);
        } else if (requestCode == LYRICS_REQUEST && data.getData() != null) {
            importLyrics(lyricImportId, data.getData());
        } else if (requestCode == EXPORT_REQUEST && data.getData() != null) {
            writeBackup(data.getData());
        } else if (requestCode == IMPORT_REQUEST && data.getData() != null) {
            readBackup(data.getData());
        }
    }

    private void importMp3(Intent selection) {
        List<Uri> picked = new ArrayList<>();
        ClipData multiple = selection.getClipData();
        if (multiple != null) {
            for (int index = 0; index < multiple.getItemCount(); index++) picked.add(multiple.getItemAt(index).getUri());
        } else if (selection.getData() != null) {
            picked.add(selection.getData());
        }
        picked.removeIf(uri -> {
            if (uri == null) return true;
            try {
                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                return false;
            } catch (SecurityException | IllegalArgumentException e) {
                return true;
            }
        });
        library.importDocuments(picked, count -> {
            if (page != null) playback.showMessage(count == 0 ? "새로 추가할 수 있는 MP3가 없습니다."
                    : count + "곡을 재생목록에 추가했습니다.");
        });
    }

    private void openSaved() {
        Uri uri = session.savedUri();
        if (uri == null) return;
        AudioLibrary.Song song = library.find(uri);
        if (song != null) {
            selectTab("home");
            playback.play(song.id(), library.snapshot());
        } else session.showMessage("재생목록에서 제거한 MP3입니다. 재생목록에서 다시 추가할 수 있습니다.");
    }

    private void showLyrics(String id) {
        AudioLibrary.Song song = library.find(id);
        if (song == null) return;
        requestedLyricId = id;
        int request = ++lyricRequest;
        if (lyricTask != null) lyricTask.cancel(true);
        lyricTask = detailWorker.submit(() -> {
            String embedded = details.lyrics(song.uri());
            LyricsStore.TimedLyrics timed = lyricsStore.get(song.id());
            if (!timed.value().isEmpty()) {
                publishLyrics(request, song.id(), embedded, timed.value(), timed.source(), "", false);
            } else if (song.artist().isEmpty() || song.duration() <= 0) {
                publishLyrics(request, song.id(), embedded, "", "", "", false);
            } else {
                publishLyrics(request, song.id(), embedded, "", "", "", true);
                MusicEngine.Lyrics online = MusicEngine.lookupLyrics(song.title(), song.artist(), song.album(),
                        (int) Math.round(song.duration() / 1000.0));
                String synced = LyricsStore.isTimed(online.synced()) ? online.synced() : "";
                lyricsStore.cacheOnline(song.id(), synced);
                String plain = embedded.isEmpty() ? online.text() : embedded;
                publishLyrics(request, song.id(), plain, synced, !synced.isEmpty() ? "LRCLIB" : "",
                        plain.isEmpty() && synced.isEmpty() ? online.notice() : "", false);
            }
        });
    }

    private void chooseLyrics(String id) {
        if (library.find(id) == null) return;
        lyricImportId = id;
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(picker, LYRICS_REQUEST);
        } catch (ActivityNotFoundException e) {
            sendToPage("lyricsImportError", "이 기기에서 가사 파일 선택기를 열 수 없습니다.");
        }
    }

    private void chooseExport() {
        String name = "musicmate-backup-"
                + new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date()) + ".json";
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, name)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        try {
            startActivityForResult(intent, EXPORT_REQUEST);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "이 기기에서 파일 선택기를 열 수 없습니다.", Toast.LENGTH_SHORT).show();
        }
    }

    private void chooseImport() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(intent, IMPORT_REQUEST);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "이 기기에서 파일 선택기를 열 수 없습니다.", Toast.LENGTH_SHORT).show();
        }
    }

    private void writeBackup(Uri uri) {
        new Thread(() -> {
            try {
                String json = library.backupJson().toString(2);
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new IOException("파일을 열 수 없습니다.");
                    out.write(json.getBytes(StandardCharsets.UTF_8));
                }
                runOnUiThread(() -> Toast.makeText(this, "백업을 만들었습니다.", Toast.LENGTH_SHORT).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "백업을 만들지 못했습니다.", Toast.LENGTH_SHORT).show());
            }
        }, "musicmate-export-backup").start();
    }

    private void readBackup(Uri uri) {
        new Thread(() -> {
            try {
                ByteArrayOutputStream content = new ByteArrayOutputStream();
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new IOException("파일을 열 수 없습니다.");
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = in.read(buffer)) != -1) {
                        if (content.size() + count > 16 * 1024 * 1024) throw new IOException("백업 파일이 너무 큽니다.");
                        content.write(buffer, 0, count);
                    }
                }
                JSONObject data = new JSONObject(content.toString(StandardCharsets.UTF_8.name()));
                session.importBackupData(data);
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "백업 파일을 읽을 수 없습니다.", Toast.LENGTH_SHORT).show());
            }
        }, "musicmate-import-backup-read").start();
    }

    private void importLyrics(String id, Uri uri) {
        AudioLibrary.Song song = library.find(id);
        if (song == null) return;
        detailWorker.execute(() -> {
            try {
                lyricsStore.importFile(song, uri);
                runOnUiThread(() -> { if (page != null && requestedLyricId.equals(song.id())) showLyrics(song.id()); });
            } catch (IOException | SecurityException e) {
                runOnUiThread(() -> sendToPage("lyricsImportError", e instanceof IOException
                        ? e.getMessage() : "선택한 가사 파일을 읽을 수 없습니다."));
            }
        });
    }

    private void publishLyrics(int request, String id, String text, String synced, String source, String status, boolean loading) {
        runOnUiThread(() -> {
            if (request != lyricRequest || page == null) return;
            try {
                JSONObject data = new JSONObject().put("id", id).put("text", text).put("synced", synced)
                        .put("source", source).put("status", status).put("loading", loading);
                sendToPage("renderLyrics", data.toString());
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        session.attach(sessionListener);
        playback.setVisible(true);
        if (ready) {
            session.refresh();
            displayLibrary();
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        playback.setVisible(false);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        session.detach(sessionListener);
        library.removeListener(libraryListener);
        library.removeStatsListener(statsListener);
        playback.close();
        detailWorker.shutdownNow();
        ready = false;
        page.removeJavascriptInterface("MusicMate");
        page.destroy();
        page = null;
        super.onDestroy();
    }

    private final class AppBridge {
        @JavascriptInterface
        public void send(String command, String payload) {
            if (payload == null || payload.length() > 262_144 || command == null) return;
            runOnUiThread(() -> {
                if (page == null) return;
                try {
                    JSONObject data = new JSONObject(payload);
                    switch (command) {
                        case "ready" -> {
                            ready = true;
                            session.refresh();
                            displayLibrary();
                            playback.refresh();
                            if (requestedTab != null) {
                                selectTab(requestedTab);
                                requestedTab = null;
                            }
                        }
                        case "paste" -> paste();
                        case "inspect" -> session.inspect(data.optString("url"));
                        case "save" -> session.save(data);
                        case "enqueuePlaylist" -> session.enqueuePlaylist(data);
                        case "clearPlaylist" -> session.clearPlaylist();
                        case "cancelDownload" -> session.cancelDownload(data.optString("id"));
                        case "cancelAllDownloads" -> session.cancelAllDownloads();
                        case "clearQueue" -> session.clearQueue();
                        case "setAaTheme" -> session.setAaTheme(data.optString("theme"));
                        case "setBgEffect" -> session.setBgEffect(data.optString("effect"));
                        case "setDownloadQuality" -> session.setDownloadQuality(data.optString("value"));
                        case "setNormalizeVolume" -> session.setNormalizeVolume(data.optBoolean("value", true));
                        case "setAutoBackup" -> session.setAutoBackup(data.optBoolean("value", true));
                        case "backupNow" -> session.backupNow();
                        case "reencodeLibrary" -> session.reencodeLibrary();
                        case "cancelReencode" -> session.cancelReencode();
                        case "reencodeBatch" -> session.reencodeBatch(data);
                        case "setSleepTimer" -> session.setSleepTimer(data.optInt("minutes", 0));
                        case "scanStorage" -> session.scanStorage();
                        case "shrinkHighBitrate" -> session.shrinkHighBitrate();
                        case "setFavoritesBatch" -> session.setFavoritesBatch(data);
                        case "addToPlaylistBatch" -> session.addToPlaylistBatch(data);
                        case "deleteSongsBatch" -> session.deleteSongsBatch(data);
                        case "updateTagsBatch" -> session.updateTagsBatch(data);
                        case "scanCleanup" -> session.scanCleanup();
                        case "cleanupRemoveMissing" -> session.cleanupRemoveMissing();
                        case "cleanupImportUntracked" -> session.cleanupImportUntracked();
                        case "cleanupDedupe" -> session.cleanupDedupe();
                        case "loadReport" -> session.loadReport();
                        case "checkUpdate" -> UpdateManager.checkNow(MainActivity.this);
                        case "exitApp" -> finish();
                        case "cancel" -> session.cancel();
                        case "folder" -> chooseFolder();
                        case "defaultFolder" -> session.selectFolder(null, 0);
                        case "open" -> openSaved();
                        case "pickMp3" -> chooseMp3();
                        case "playTrack" -> {
                            String id = data.optString("id");
                            if (library.find(id) != null) {
                                selectTab("home");
                                playback.play(id, library.queue(data.optString("scope")));
                            }
                        }
                        case "playToggle" -> playback.toggle();
                        case "playPrevious" -> playback.step(false);
                        case "playNext" -> playback.step(true);
                        case "seek" -> playback.seek(data.optLong("position"));
                        case "playJump" -> playback.jump(data.optString("id"));
                        case "queueRemove" -> playback.removeFromQueue(data.optInt("index", -1));
                        case "queueMove" -> playback.moveInQueue(data.optInt("from", -1), data.optInt("to", -1));
                        case "playRepeat" -> playback.repeat();
                        case "playShuffle" -> playback.shuffle();
                        case "playVolume" -> playback.setVolume(data.optDouble("volume", 1));
                        case "trackLyrics" -> showLyrics(data.optString("id"));
                        case "pickLrc" -> chooseLyrics(data.optString("id"));
                        case "lyricsVisible" -> playback.setLyricsVisible(data.optBoolean("visible"));
                        case "favorite" -> library.toggleFavorite(data.optString("id"));
                        case "savePlaylist" -> {
                            String id = library.savePlaylist(data.optString("id"), data.optString("name"), data.optJSONArray("tracks"));
                            if (id != null) sendToPage("playlistSaved", id);
                        }
                        case "deletePlaylist" -> library.deletePlaylist(data.optString("id"));
                        case "addToPlaylist" -> library.addToPlaylist(data.optString("id"), data.optString("song"));
                        case "removeTrack" -> library.remove(data.optString("id"));
                        case "updateTags" -> session.updateTags(data);
                        case "deleteSongFile" -> session.deleteSongFile(data.optString("id"));
                        case "searchLyrics" -> session.searchLyrics(data);
                        case "applyLyrics" -> session.applyLyrics(data);
                        case "bulkLyrics" -> session.bulkLyrics();
                        case "cancelBulkLyrics" -> session.cancelBulkLyrics();
                        case "clearLyricsFailed" -> session.clearLyricsFailed();
                        case "exportLibrary" -> chooseExport();
                        case "importLibrary" -> chooseImport();
                        default -> { }
                    }
                } catch (JSONException e) {
                    session.showMessage("요청을 읽을 수 없습니다.");
                }
            });
        }
    }

    private final class LocalAssets extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return true;
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            String path = uri.getPath();
            if ("https".equals(uri.getScheme()) && ASSET_HOST.equals(uri.getHost())
                    && (uri.getPort() == -1 || uri.getPort() == 443) && path != null
                    && !path.contains("..")) {
                if (path.equals("/cover.jpg")) {
                    byte[] cover = session.cover();
                    if (cover != null) return new WebResourceResponse("image/jpeg", null, new ByteArrayInputStream(cover));
                }
                if (path.startsWith("/car-art/") && path.endsWith(".jpg")) {
                    String id = path.substring("/car-art/".length(), path.length() - 4);
                    AudioLibrary.Song song = library.find(id);
                    if (song != null) {
                        byte[] cover = details.squareArtwork(song, uri.getQueryParameter("theme"), uri.getQueryParameter("fx"), 0);
                        return new WebResourceResponse("image/jpeg", null, new ByteArrayInputStream(cover));
                    }
                }
                if (path.startsWith("/song-art/") && path.endsWith(".jpg")) {
                    String id = path.substring("/song-art/".length(), path.length() - 4);
                    AudioLibrary.Song song = library.find(id);
                    if (song != null) {
                        byte[] cover = details.artwork(song);
                        if (cover.length != 0) return new WebResourceResponse("image/jpeg", null, new ByteArrayInputStream(cover));
                    }
                }
                if (path.equals("/index.html") || path.startsWith("/assets/")) {
                    try {
                        return new WebResourceResponse(mimeType(path), null, getAssets().open(path.substring(1)));
                    } catch (IOException ignored) {
                        // The file can only come from the packaged build.
                    }
                }
            }
            return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", Collections.emptyMap(),
                    new ByteArrayInputStream(new byte[0]));
        }

        private String mimeType(String path) {
            if (path.endsWith(".html")) return "text/html";
            if (path.endsWith(".js")) return "text/javascript";
            if (path.endsWith(".css")) return "text/css";
            if (path.endsWith(".webp")) return "image/webp";
            if (path.endsWith(".jpg")) return "image/jpeg";
            if (path.endsWith(".png")) return "image/png";
            return "application/octet-stream";
        }
    }
}
