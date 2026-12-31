package com.murse2000.youtubemusicmate;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Intent;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.core.content.FileProvider;
import androidx.media3.common.util.UnstableApi;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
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
    private static final int M3U_IMPORT_REQUEST = 6;
    private static final int M3U_EXPORT_REQUEST = 7;
    private static final int COVER_REQUEST = 8;
    private static final int MIGRATE_FOLDER_REQUEST = 9;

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
    private String visibleMix = "";
    private final Runnable weatherListener = this::displayMix;
    private int videoRequest;
    private Future<?> videoTask;
    private Runnable videoTimeout;
    private boolean chartVisible;
    private KoreaChart.Region region = KoreaChart.Region.KR;
    private final Runnable chartListener = this::displayLibrary;
    private final Runnable libraryListener = () -> { displayLibrary(); displayMix(); };
    private final Runnable statsListener = () -> { if (resumed) displayLibrary(); };
    private final java.util.function.Consumer<JSONObject> sessionListener = this::display;
    private String requestedTab;
    private String lyricImportId = "";
    private String requestedLyricId = "";
    private int lyricRequest;
    private Future<?> lyricTask;
    private String coverImportId = "";
    private String m3uExportPlaylistId = "";
    private JSONObject pendingImportData;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        transfers=new Transfers(this,message->runOnUiThread(()->{
            transferInfo=message;
            sendToPage("syncInfo",message);
        }));
        session = MusicSession.get(getApplicationContext());
        library = AudioLibrary.get(getApplicationContext());
        details = new TrackDetails(getApplicationContext());
        lyricsStore = new LyricsStore(getApplicationContext());
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        library.weather.observe(weatherListener);
        library.chart.addListener(chartListener);
        library.addListener(libraryListener);
        library.addStatsListener(statsListener);
        playback = new PlaybackUi(getApplicationContext(), data -> sendToPage("renderPlayback", data.toString()));
        page = new WebView(this);
        page.setBackgroundColor(0xff120e18);
        page.getSettings().setJavaScriptEnabled(true);
        page.getSettings().setDomStorageEnabled(true);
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
        if (MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH.equals(intent.getAction())) {
            playback.playFromIntent(intent);
            selectTab("home");
            return;
        }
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

    private void displayMix() {
        if (!ready || !resumed || visibleMix.isEmpty()) return;
        try { sendToPage("renderPersonalMix", new PersonalMix(library).view(visibleMix).toString()); }
        catch (JSONException e) { session.showMessage("추천을 표시할 수 없습니다."); }
    }

    private void mixAction(JSONObject data) {
        String key = data.optString("key", "daily");
        if (!PersonalMix.NAMES.containsKey(key)) return;
        visibleMix = key;
        switch (data.optString("action")) {
            case "close" -> { visibleMix = ""; return; }
            case "weather" -> library.weather.select(data.optString("choice"));
            case "update" -> library.weather.refresh(true);
            case "play" -> {
                List<AudioLibrary.Song> songs = new ArrayList<>();
                var ids = data.optJSONArray("ids");
                if (ids != null) for (int i = 0; i < Math.min(ids.length(), 30); i++) {
                    var song = library.find(ids.optString(i));
                    if (song != null && !songs.contains(song)) songs.add(song);
                }
                if (!songs.isEmpty()) playback.playRanked(data.optString("id", songs.get(0).id()), songs);
                return;
            }
            default -> library.weather.refresh(false);
        }
        displayMix();
    }

    private void displayChart() {
        if (!ready || !resumed || !chartVisible) return;
        try { sendToPage("renderKoreaChart", library.chart.view(library, region).toString()); }
        catch (JSONException e) { session.showMessage("차트를 표시할 수 없습니다."); }
    }

    private void cancelVideo() {
        videoRequest++;
        if (videoTimeout != null && page != null) page.removeCallbacks(videoTimeout);
        if (videoTask != null) {
            videoTask.cancel(true);
            sendToPage("chartVideoPending", "");
        }
        videoTask = null;
        videoTimeout = null;
    }

    private void launchVideo(int request, Uri target) {
        if (request != videoRequest || !chartVisible || !resumed || isFinishing() || isDestroyed()) return;
        cancelVideo();
        Intent view = new Intent(Intent.ACTION_VIEW, target);
        try {
            startActivity(new Intent(view).setPackage("com.google.android.youtube"));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            try { startActivity(view); }
            catch (ActivityNotFoundException | SecurityException missing) {
                Toast.makeText(this, "YouTube 앱 또는 웹 브라우저를 설치해 주세요.", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void openChartVideo(String id, boolean searchOnly) {
        if (!chartVisible || !resumed) return;
        cancelVideo();
        var selected = region;
        var entry = library.chart.find(selected, id);
        if (entry == null) {
            Toast.makeText(this, "차트가 변경되었습니다. 곡을 다시 선택하세요.", Toast.LENGTH_SHORT).show();
            return;
        }
        int request = videoRequest;
        if (searchOnly) {
            launchVideo(request, LyricsVideo.search(selected, entry));
            return;
        }
        sendToPage("chartVideoPending", id);
        videoTimeout = () -> launchVideo(request, LyricsVideo.search(selected, entry));
        page.postDelayed(videoTimeout, 4000);
        videoTask = detailWorker.submit(() -> {
            Uri target = LyricsVideo.resolve(selected, entry);
            runOnUiThread(() -> launchVideo(request, target));
        });
    }

    private void chartAction(JSONObject data) throws JSONException {
        String id = data.optString("id");
        region = KoreaChart.Region.from(data.optString("region", region.name()));
        switch (data.optString("action")) {
            case "close" -> { cancelVideo(); chartVisible = false; }
            case "lyricsVideo", "lyricsSearch" -> openChartVideo(id, "lyricsSearch".equals(data.optString("action")));
            case "load", "refresh" -> {
                chartVisible = true;
                library.chart.feed(region).refresh("refresh".equals(data.optString("action")));
                displayChart();
            }
            case "detail" -> sendToPage("chartDetail", library.chart.detail(library, region, id).toString());
            case "wish", "linkTrack" -> {
                library.chart.edit(region, data.getString("action"), id, data.optString("localId"), library);
                BackupManager.schedule(getApplicationContext());
                displayLibrary();
                PlaybackService.refreshCharts();
            }
            case "link" -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW, library.chart.link(region, id))); }
                catch (ActivityNotFoundException e) { session.showMessage("Apple Music을 열 수 있는 앱이 없습니다."); }
            }
            case "play" -> {
                var songs = library.chart.queue(library, region, 100, data.optBoolean("fresh"));
                if (data.optBoolean("savedOnly") && library.find(id) != null) songs = Collections.singletonList(library.find(id));
                if (songs.isEmpty() || !id.isEmpty() && songs.stream().noneMatch(s -> s.id().equals(id))) {
                    displayChart();
                    session.showMessage("보관함에서 재생할 곡을 찾지 못했습니다.");
                    return;
                }
                playback.playRanked(id.isEmpty() ? songs.get(0).id() : id, songs);
            }
        }
    }

    private void displayLibrary() {
        displayChart();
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
            page.evaluateJavascript("window." + callback + "?.(" + JSONObject.quote(data) + ")", null);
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
        } else if (requestCode == M3U_IMPORT_REQUEST && data.getData() != null) {
            readM3u(data.getData());
        } else if (requestCode == M3U_EXPORT_REQUEST && data.getData() != null) {
            writeM3u(data.getData());
        } else if (requestCode == COVER_REQUEST && data.getData() != null) {
            session.updateCoverFromUri(coverImportId, data.getData());
        } else if (requestCode == MIGRATE_FOLDER_REQUEST && data.getData() != null) {
            session.migrateToFolder(data.getData(), data.getFlags());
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

    private Transfers transfers;
    private String transferInfo="";
    private java.util.concurrent.Future<?> waveJob, wordJob;

    private void searchWords(String term) {
        if (wordJob != null) wordJob.cancel(true);
        wordJob = detailWorker.submit(() -> {
            org.json.JSONArray ids=MediaIndex.get(this).search(library.snapshot(),lyricsStore,details,term);
            if(ids==null) return;
            try {
                String payload = new JSONObject().put("term", term).put("ids", ids).toString();
                runOnUiThread(() -> sendToPage("wordResults", payload));
            } catch (org.json.JSONException ignored) {}
        });
    }

    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        if(code==117) try { sendToPage("studioState",Studio.options(this).toString()); }
        catch(org.json.JSONException ignored) {}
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
        final String fileName = displayNameOf(uri);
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
                JSONObject preview = library.previewImport(data);
                preview.put("fileName", fileName);
                pendingImportData = data;
                runOnUiThread(() -> sendToPage("renderImportPreview", preview.toString()));
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "백업 파일을 읽을 수 없습니다.", Toast.LENGTH_SHORT).show());
            }
        }, "musicmate-import-backup-read").start();
    }

    private void chooseM3uImport() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(intent, M3U_IMPORT_REQUEST);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "이 기기에서 파일 선택기를 열 수 없습니다.", Toast.LENGTH_SHORT).show();
        }
    }

    private void chooseM3uExport(String playlistId) {
        m3uExportPlaylistId = playlistId == null ? "" : playlistId;
        String name = "MusicMate-all";
        if (!m3uExportPlaylistId.isEmpty()) {
            AudioLibrary.Playlist list = library.playlist(m3uExportPlaylistId);
            if (list == null) return;
            name = list.name().replaceAll("[\\\\/:*?\"<>|]", "_");
        }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("audio/x-mpegurl").putExtra(Intent.EXTRA_TITLE, name + ".m3u")
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        try {
            startActivityForResult(intent, M3U_EXPORT_REQUEST);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "이 기기에서 파일 선택기를 열 수 없습니다.", Toast.LENGTH_SHORT).show();
        }
    }

    private void writeM3u(Uri uri) {
        final String playlistId = m3uExportPlaylistId;
        new Thread(() -> {
            try {
                List<AudioLibrary.Song> songs;
                String name;
                if (playlistId == null || playlistId.isEmpty()) {
                    songs = library.snapshot();
                    name = "전체 곡";
                } else {
                    AudioLibrary.Playlist list = library.playlist(playlistId);
                    songs = library.playlistSongs(playlistId);
                    name = list == null ? "플레이리스트" : list.name();
                }
                String text = M3u.build(this, name, songs);
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new IOException("파일을 열 수 없습니다.");
                    out.write(text.getBytes(StandardCharsets.UTF_8));
                }
                final int count = songs.size();
                runOnUiThread(() -> Toast.makeText(this, "M3U를 내보냈습니다 (" + count + "곡).", Toast.LENGTH_SHORT).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "M3U를 내보내지 못했습니다.", Toast.LENGTH_SHORT).show());
            }
        }, "musicmate-export-m3u").start();
    }

    private void readM3u(Uri uri) {
        final String fallback = stripExtension(displayNameOf(uri));
        new Thread(() -> {
            try {
                ByteArrayOutputStream content = new ByteArrayOutputStream();
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new IOException("파일을 열 수 없습니다.");
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = in.read(buffer)) != -1) {
                        if (content.size() + count > 4 * 1024 * 1024) throw new IOException("M3U 파일이 너무 큽니다.");
                        content.write(buffer, 0, count);
                    }
                }
                JSONObject result = session.importM3uSync(content.toString(StandardCharsets.UTF_8.name()), fallback);
                final String id = result.optString("playlistId", "");
                final int matched = result.optInt("matched", 0);
                final int total = result.optInt("total", 0);
                runOnUiThread(() -> {
                    if (id.isEmpty()) {
                        Toast.makeText(this, "M3U에서 일치하는 곡을 찾지 못했습니다.", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this, "M3U 가져오기: " + matched + "/" + total + "곡 일치", Toast.LENGTH_SHORT).show();
                        sendToPage("playlistSaved", id);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "M3U 파일을 읽을 수 없습니다.", Toast.LENGTH_SHORT).show());
            }
        }, "musicmate-import-m3u").start();
    }

    private void chooseCover(String id) {
        if (library.find(id) == null) return;
        coverImportId = id;
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*")
                .addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(picker, COVER_REQUEST);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "이 기기에서 이미지 선택기를 열 수 없습니다.", Toast.LENGTH_SHORT).show();
        }
    }

    private void chooseMigrateFolder() {
        if (session.isBusy()) return;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        try {
            startActivityForResult(intent, MIGRATE_FOLDER_REQUEST);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "이 기기에서 저장 폴더 선택기를 열 수 없습니다.", Toast.LENGTH_SHORT).show();
        }
    }

    private String displayNameOf(Uri uri) {
        if (uri == null) return "";
        try (android.database.Cursor cursor = getContentResolver().query(uri,
                new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                String name = cursor.getString(0);
                if (name != null) return name;
            }
        } catch (RuntimeException ignored) { }
        String last = uri.getLastPathSegment();
        return last == null ? "" : last;
    }

    private static String stripExtension(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private void shareCard(JSONObject data) {
        try {
            String url = data.optString("dataUrl", "");
            int comma = url.indexOf(',');
            if (comma < 0) return;
            byte[] bytes = Base64.decode(url.substring(comma + 1), Base64.DEFAULT);
            File dir = new File(getCacheDir(), "share");
            if (!dir.exists() && !dir.mkdirs()) throw new IOException("공유 폴더를 만들지 못했습니다.");
            File file = new File(dir, "musicmate-year-card.jpg");
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(bytes);
            }
            try {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Downloads.DISPLAY_NAME, "musicmate-" + data.optInt("year", 2026) + "-summary.jpg");
                values.put(MediaStore.Downloads.MIME_TYPE, "image/jpeg");
                values.put(MediaStore.Downloads.RELATIVE_PATH, "Download/YoutubeMusicMate/");
                Uri saved = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                if (saved != null) {
                    try (OutputStream out = getContentResolver().openOutputStream(saved, "w")) {
                        if (out != null) out.write(bytes);
                    }
                }
            } catch (Exception ignored) { }
            Uri uri = FileProvider.getUriForFile(this, BuildConfig.APPLICATION_ID + ".share", file);
            Intent send = new Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri);
            String caption = data.optString("text", "");
            if (!caption.isEmpty()) send.putExtra(Intent.EXTRA_TEXT, caption);
            send.setClipData(ClipData.newRawUri("", uri));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, "결산 카드 공유"));
        } catch (Exception e) {
            Toast.makeText(this, "공유 카드를 만들지 못했습니다.", Toast.LENGTH_SHORT).show();
        }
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
        library.chart.refreshSaved();
        TransferService.listener=message->{ transferInfo=message; sendToPage("syncInfo",message); };
        if(!transfers.sharing()) transferInfo=TransferService.current(this);
        session.attach(sessionListener);
        playback.setVisible(true);
        if (ready) {
            session.refresh();
            displayLibrary();
            displayMix();
            if(!transferInfo.isEmpty()) sendToPage("syncInfo",transferInfo);
        }
    }

    @Override
    protected void onPause() {
        cancelVideo();
        resumed = false;
        TransferService.listener=null;
        playback.setVisible(false);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        cancelVideo();
        transfers.close();
        session.detach(sessionListener);
        library.weather.remove(weatherListener);
        library.chart.removeListener(chartListener);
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

    private void playCollection(JSONObject data) {
        List<AudioLibrary.Song> tracks = library.selectedSongs(data.optJSONArray("ids"));
        if (tracks.isEmpty()) {
            Toast.makeText(this, "재생할 곡이 없습니다.", Toast.LENGTH_SHORT).show();
            return;
        }
        String id = data.optString("id", tracks.get(0).id());
        if (tracks.stream().noneMatch(song -> song.id().equals(id))) {
            Toast.makeText(this, "선택한 곡이 보관함에 없습니다.", Toast.LENGTH_SHORT).show();
            return;
        }
        selectTab("home");
        switch (data.optString("mode")) {
            case "order" -> playback.playSelection(id, tracks, false);
            case "shuffle" -> playback.playSelection(id, tracks, true);
            case "ranked" -> playback.playRanked(id, tracks);
            default -> playback.play(id, tracks);
        }
    }

    private void editQueue(String command, JSONObject data) {
        String message = PlaybackService.editQueue(command, data);
        if (!message.isEmpty()) Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        playback.refresh();
    }

    private final class AppBridge {
        @JavascriptInterface public String spectrum() { return Spectrum.sample(); }
        @JavascriptInterface
        public void send(String command, String payload) {
            if (payload == null || command == null) return;
            int maxPayload = switch (command) {
                case "shareYearCard", "playCollection", "queueNext", "queueLast", "saveQueuePlaylist",
                        "savePlaylist", "addToPlaylistBatch" -> 2_500_000;
                default -> 262_144;
            };
            if (payload.length() > maxPayload) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this,
                        "한 번에 처리할 수 있는 크기를 넘었습니다. 항목 수를 줄여 주세요.", Toast.LENGTH_SHORT).show());
                return;
            }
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
                        case "personalMix" -> mixAction(data);
                        case "koreaChart" -> chartAction(data);
                        case "voice" -> {
                            sendToPage("voiceState", VoiceSettings.handle(MainActivity.this, library, playback, data).toString());
                            if ("aliases".equals(data.optString("action"))) {
                                displayLibrary();
                                PlaybackService.refreshCharts();
                            }
                        }
                        case "words" -> searchWords(data.optString("term"));
                        case "wave" -> {
                            if (waveJob != null) waveJob.cancel(true);
                            AudioLibrary.Song song = library.find(data.optString("id"));
                            if (song != null) waveJob = detailWorker.submit(() -> {
                                String result = MediaIndex.get(MainActivity.this).waveform(song);
                                if(result!=null) runOnUiThread(() -> sendToPage("waveResult",result));
                            });
                        }
                        case "studio" -> {
                            sendToPage("studioState",Studio.options(MainActivity.this).toString());
                            sendToPage("syncInfo",transferInfo);
                        }
                        case "devices" -> {
                            if(android.os.Build.VERSION.SDK_INT>=31) requestPermissions(new String[]{"android.permission.BLUETOOTH_CONNECT"},117);
                        }
                        case "saveStudio" -> {
                            getSharedPreferences("studio",0).edit().putString("config",data.toString()).apply();
                            PlaybackService.reloadStudio();
                        }
                        case "transfer" -> {
                            String action=data.optString("action"), scope=data.optString("scope");
                            switch(action) {
                                case "approve","deny" -> transfers.approve(action.equals("approve"));
                                case "start","stop" -> {
                                    if("start".equals(action) && TransferService.running)
                                        sendToPage("syncInfo","전송 완료 후 PC 연결을 열어 주세요.");
                                    else transfers.run(action,scope);
                                }
                                default -> {
                                    if(transfers.sharing()) transfers.run("stop","");
                                    TransferService.start(MainActivity.this,action,scope);
                                }
                            }
                        }
                        case "copyPc" -> {
                            String url=data.optString("url");
                            if(transfers.sharing() && transferInfo.startsWith(url+"|") && url.startsWith("http://"))
                                getSystemService(android.content.ClipboardManager.class).setPrimaryClip(
                                    android.content.ClipData.newPlainText("MusicMate",url));
                        }
                        case "paste" -> paste();
                        case "inspect" -> session.inspect(data.optString("url"));
                        case "save" -> session.save(data);
                        case "enqueuePlaylist" -> session.enqueuePlaylist(data);
                        case "clearPlaylist" -> session.clearPlaylist();
                        case "cancelDownload" -> session.cancelDownload(data.optString("id"));
                        case "cancelAllDownloads" -> session.cancelAllDownloads();
                        case "clearQueue" -> session.clearQueue();
                        case "pauseDownloads" -> session.pauseDownloads(true);
                        case "resumeDownloads" -> session.pauseDownloads(false);
                        case "moveDownload" -> session.moveDownload(data.optString("id"), data.optInt("direction", 0));
                        case "retryDownload" -> session.retryDownload(data.optString("id"));
                        case "setWifiOnlyDownloads" -> session.setWifiOnlyDownloads(data.optBoolean("value", false));
                        case "setAaTheme" -> session.setAaTheme(data.optString("theme"));
                        case "setBgEffect" -> session.setBgEffect(data.optString("effect"));
                        case "setDownloadQuality" -> session.setDownloadQuality(data.optString("value"));
                        case "setNormalizeVolume" -> session.setNormalizeVolume(data.optBoolean("value", true));
                        case "setEqualizerPreset" -> session.setEqualizerPreset(data.optString("value"));
                        case "setAutoBackup" -> session.setAutoBackup(data.optBoolean("value", true));
                        case "backupNow" -> session.backupNow();
                        case "saveCloudBackup" -> session.saveCloudBackup(data);
                        case "fillMissingCovers" -> session.fillMissingCovers();
                        case "cancelCoverFill" -> session.cancelCoverFill();
                        case "pickCover" -> chooseCover(data.optString("id"));
                        case "reencodeLibrary" -> session.reencodeLibrary();
                        case "cancelReencode" -> session.cancelReencode();
                        case "reencodeBatch" -> session.reencodeBatch(data);
                        case "setSleepTimer" -> session.setSleepTimer(data);
                        case "lyricsOffsetDelta" -> session.changeLyricsOffset(data.optInt("delta", 0));
                        case "lyricsOffsetSet" -> session.setLyricsOffset(data.optInt("value", 0));
                        case "playSavedIndex" -> playback.jumpSaved(library, data.optInt("index", -1), data.optString("id"));
                        case "playCollection" -> playCollection(data);
                        case "playJump", "queueNext", "queueLast", "queueRemove", "queueMove",
                                "queueKeepCurrent", "queueUndo" -> editQueue(command, data);
                        case "saveQueuePlaylist" -> {
                            String id = library.savePlaylist("", data.optString("name"), data.optJSONArray("ids"));
                            Toast.makeText(MainActivity.this, id == null ? "플레이리스트를 저장하지 못했습니다."
                                    : "현재 대기열을 플레이리스트로 저장했습니다.", Toast.LENGTH_SHORT).show();
                        }
                        case "abSetA" -> playback.setLoopA();
                        case "abSetB" -> playback.setLoopB();
                        case "abClear" -> playback.clearLoop();
                        case "exportM3u" -> chooseM3uExport(data.optString("playlistId", ""));
                        case "importM3u" -> chooseM3uImport();
                        case "migrateFolder" -> chooseMigrateFolder();
                        case "migrateDefaultFolder" -> session.migrateToFolder(null, 0);
                        case "cancelMigration" -> session.cancelMigration();
                        case "confirmImportBackup" -> {
                            JSONObject pending = pendingImportData;
                            pendingImportData = null;
                            if (pending != null) session.importBackupData(pending);
                        }
                        case "cancelImportBackup" -> pendingImportData = null;
                        case "shareYearCard" -> shareCard(data);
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
                        case "loadReport" -> {
                            PlaybackService.checkpointListen();
                            session.loadReport();
                        }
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
                                String scope = data.optString("scope");
                                if (scope.startsWith("playlist:chart-")) playback.playRanked(id, library.queue(scope));
                                else playback.play(id, library.queue(scope));
                            }
                        }
                        case "playToggle" -> playback.toggle();
                        case "playPrevious" -> playback.step(false);
                        case "playNext" -> playback.step(true);
                        case "seek" -> playback.seek(data.optLong("position"));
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
                if (path.startsWith("/chart-cover/") && uri.getPathSegments().size() == 3) {
                    var parts = uri.getPathSegments();
                    byte[] image = library.chart.artwork(KoreaChart.Region.from(parts.get(1)), parts.get(2));
                    if (image != null) return new WebResourceResponse("image/jpeg", null, new ByteArrayInputStream(image));
                }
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
