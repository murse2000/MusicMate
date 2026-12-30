package com.murse2000.youtubemusicmate;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import androidx.documentfile.provider.DocumentFile;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class MusicSession {
    private static final String DEFAULT_FOLDER = "다운로드 / YoutubeMusicMate";
    private static final Pattern SHARED_URL = Pattern.compile("https?://[^\\s<>]+", Pattern.CASE_INSENSITIVE);
    private static MusicSession instance;

    static MusicSession get(Context context) {
        if (instance == null) instance = new MusicSession(context);
        return instance;
    }

    private final Context context;
    private final MusicEngine engine;
    private final SharedPreferences preferences;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Consumer<JSONObject> listener;
    private volatile MusicEngine.Track track;
    private volatile java.util.List<MusicEngine.LyricsCandidate> lyricsCandidates;
    private volatile boolean lyricsSearching;
    private MusicEngine.PlaylistInfo playlist;
    private String playlistSourceUrl = "";
    private volatile String pendingInspect = "";
    private MusicEngine.Saved saved;
    private Job job;
    private Uri folder;
    private String folderName;
    private String url = "";
    private int urlChange;
    private int trackRevision;
    private String message = "";
    private String tone = "";
    private int progress = -1;
    private volatile JSONObject cleanup = new JSONObject();
    private volatile JSONObject report;
    private volatile boolean reencodeRunning;
    private volatile boolean reencodeCancel;
    private volatile int reencodeDone;
    private volatile int reencodeTotal;
    private volatile int reencodeApplied;
    private volatile int reencodeFailed;
    private volatile Thread reencodeThread;
    private volatile JSONObject storage = new JSONObject();
    private volatile java.util.List<String> storageShrinkIds = java.util.Collections.emptyList();
    private volatile boolean storageScanning;
    private volatile boolean coverFillRunning;
    private volatile boolean coverFillCancel;
    private volatile int coverFillDone;
    private volatile int coverFillTotal;
    private volatile int coverFillApplied;
    private volatile int coverFillFailed;
    private volatile JSONObject migration = new JSONObject();
    private volatile boolean migrating;
    private volatile boolean migrateCancel;

    private MusicSession(Context context) {
        this.context = context;
        engine = new MusicEngine(context);
        preferences = context.getSharedPreferences("music", Context.MODE_PRIVATE);
        String selected = preferences.getString("folder", "");
        folder = selected.isEmpty() ? null : Uri.parse(selected);
        folderName = preferences.getString("folderName", DEFAULT_FOLDER);
        lyricsFailed = loadLyricsFailed();
        DownloadQueue.get(context).addListener(() -> main.post(this::handleQueueChanged));
        CloudBackup.setListener(() -> main.post(this::refresh));
    }

    private void handleQueueChanged() {
        for (DownloadQueue.Item item : DownloadQueue.get(context).snapshot()) {
            if (!item.single || item.reported || item.isActive()) continue;
            item.reported = true;
            if (item.status == DownloadQueue.Status.DONE && item.result != null) {
                saved = item.result;
                setStatus("", "", -1);
            } else if (item.status == DownloadQueue.Status.FAILED) {
                showMessage(item.message.isEmpty() ? "다운로드에 실패했습니다." : item.message);
            } else if (item.status == DownloadQueue.Status.SKIPPED) {
                showMessage("이미 있는 곡입니다.");
            } else if (item.status == DownloadQueue.Status.CANCELLED) {
                setStatus("작업을 취소했습니다.", "", -1);
            }
        }
        refresh();
    }

    void attach(Consumer<JSONObject> listener) { this.listener = listener; }
    void detach(Consumer<JSONObject> listener) {
        // 새 화면이 이미 연결을 맡은 경우 낡은 화면의 종료가 연결을 끊지 않도록 한다.
        if (this.listener == listener) this.listener = null;
    }
    boolean isBusy() { return job != null; }
    Uri savedUri() { return saved == null ? null : saved.uri(); }
    byte[] cover() { MusicEngine.Track current = track; return current == null ? null : current.cover(); }

    void refresh() {
        if (listener == null) return;
        try {
            JSONObject state = new JSONObject().put("url", url).put("urlChange", urlChange)
                    .put("folder", folderName).put("customFolder", folder != null)
                    .put("message", message).put("tone", tone).put("progress", progress)
                    .put("aaTheme", preferences.getString("aaTheme", "auto"))
                    .put("bgEffect", preferences.getString("bgEffect", "none"))
                    .put("downloadQuality", preferences.getString("downloadQuality", "vbr"))
                    .put("normalizeVolume", preferences.getBoolean("normalizeVolume", true))
                    .put("autoBackup", preferences.getBoolean("autoBackup", true))
                    .put("lastBackupAt", preferences.getLong("lastAutoBackupAt", 0))
                    .put("reencodeOutdated", AudioLibrary.get(context).countOutdated(currentEncodeSignature()))
                    .put("reencode", new JSONObject()
                            .put("running", reencodeRunning).put("done", reencodeDone)
                            .put("total", reencodeTotal).put("applied", reencodeApplied)
                            .put("failed", reencodeFailed))
                    .put("cleanup", cleanup)
                    .put("storage", storage)
                    .put("wifiOnlyDownloads", DownloadQueue.get(context).isWifiOnly())
                    .put("downloadPaused", DownloadQueue.get(context).isPaused())
                    .put("downloadBlocked", DownloadQueue.get(context).blockState())
                    .put("lyricsOffsetMs", preferences.getInt("lyricsOffsetMs", 0))
                    .put("equalizerPreset", preferences.getString("equalizerPreset", "flat"))
                    .put("coverFill", new JSONObject()
                            .put("running", coverFillRunning).put("done", coverFillDone)
                            .put("total", coverFillTotal).put("applied", coverFillApplied)
                            .put("failed", coverFillFailed))
                    .put("migration", migration)
                    .put("cloudBackupEnabled", preferences.getBoolean("cloudBackupEnabled", false))
                    .put("webdavUrl", preferences.getString("webdavUrl", ""))
                    .put("webdavUser", preferences.getString("webdavUser", ""))
                    .put("hasWebdavPassword", CloudBackup.hasPassword(context))
                    .put("lastCloudBackupAt", preferences.getLong("lastCloudBackupAt", 0))
                    .put("lastCloudBackupOk", preferences.getBoolean("lastCloudBackupOk", false))
                    .put("lastCloudBackupStatus", preferences.getString("lastCloudBackupStatus", ""))
                    .put("sleepTimer", PlaybackService.sleepInfo())
                    .put("report", report == null ? JSONObject.NULL : report)
                    .put("appVersion", BuildConfig.VERSION_NAME)
                    .put("lyricsSearching", lyricsSearching)
                    .put("bulkLyrics", new JSONObject()
                            .put("running", bulkRunning).put("done", bulkDone).put("total", bulkTotal))
                    .put("lyricsFailed", new org.json.JSONArray(new java.util.ArrayList<>(lyricsFailed)))
                    .put("busy", job == null ? "" : job.action).put("canceling", job != null && job.cancelled);
            if (track != null) {
                String cover = track.cover() == null ? "" : "/cover.jpg?v=" + trackRevision;
                state.put("track", new JSONObject().put("url", track.url()).put("title", track.title()).put("artist", track.artist())
                        .put("album", track.album()).put("duration", track.duration()).put("cover", cover)
                        .put("notice", track.notice()).put("revision", trackRevision));
            }
            if (saved != null) state.put("saved", new JSONObject().put("name", saved.name()).put("summary", saved.summary()));
            org.json.JSONArray queue = new org.json.JSONArray();
            for (DownloadQueue.Item item : DownloadQueue.get(context).snapshot()) {
                queue.put(new JSONObject()
                        .put("id", item.id)
                        .put("url", item.url)
                        .put("title", item.displayTitle())
                        .put("status", item.status.name().toLowerCase(java.util.Locale.ROOT))
                        .put("message", item.message)
                        .put("percent", item.percent));
            }
            state.put("queue", queue);
            if (lyricsCandidates != null) {
                org.json.JSONArray candidates = new org.json.JSONArray();
                for (MusicEngine.LyricsCandidate candidate : lyricsCandidates) {
                    candidates.put(new JSONObject()
                            .put("id", candidate.id())
                            .put("title", candidate.title())
                            .put("artist", candidate.artist())
                            .put("album", candidate.album())
                            .put("duration", candidate.duration())
                            .put("synced", !candidate.synced().isEmpty()));
                }
                state.put("lyricsCandidates", candidates);
            }
            if (playlist != null) {
                org.json.JSONArray entries = new org.json.JSONArray();
                for (MusicEngine.PlaylistEntry entry : playlist.entries()) {
                    entries.put(new JSONObject()
                            .put("id", entry.id())
                            .put("title", entry.title())
                            .put("artist", entry.artist())
                            .put("duration", entry.duration()));
                }
                state.put("playlist", new JSONObject()
                        .put("title", playlist.title())
                        .put("url", playlistSourceUrl)
                        .put("entries", entries));
            }
            listener.accept(state);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    void showMessage(String message) { setStatus(message, "error", -1); }

    private static final java.util.Set<String> AA_THEMES = new java.util.HashSet<>(java.util.Arrays.asList(
            "auto", "black", "warm", "green", "blue", "red", "lavender", "mustard", "christmas"));

    void setAaTheme(String theme) {
        if (theme == null || !AA_THEMES.contains(theme)) return;
        preferences.edit().putString("aaTheme", theme).apply();
        refresh();
    }

    private static final java.util.Set<String> BG_EFFECTS = new java.util.HashSet<>(java.util.Arrays.asList(
            "none", "snow", "rain", "galaxy", "petals", "fireflies",
            "bubbles", "aurora", "sparkles", "leaves", "confetti"));

    void setBgEffect(String effect) {
        if (effect == null || !BG_EFFECTS.contains(effect)) return;
        preferences.edit().putString("bgEffect", effect).apply();
        refresh();
    }

    private static final java.util.Set<String> DOWNLOAD_QUALITIES =
            new java.util.HashSet<>(java.util.Arrays.asList("vbr", "320", "192", "128"));

    void setDownloadQuality(String quality) {
        if (quality == null || !DOWNLOAD_QUALITIES.contains(quality)) return;
        preferences.edit().putString("downloadQuality", quality).apply();
        refresh();
    }

    void setNormalizeVolume(boolean enabled) {
        preferences.edit().putBoolean("normalizeVolume", enabled).apply();
        refresh();
    }

    private String currentEncodeSignature() {
        return preferences.getString("downloadQuality", "vbr") + ":" + preferences.getBoolean("normalizeVolume", true);
    }

    void setAutoBackup(boolean enabled) {
        preferences.edit().putBoolean("autoBackup", enabled).apply();
        if (enabled) BackupManager.schedule(context);
        else BackupManager.cancelPending();
        refresh();
    }

    void backupNow() {
        Thread thread = new Thread(() -> {
            try {
                String name = BackupManager.createBackup(context);
                toast("백업을 저장했습니다: " + name);
            } catch (Exception e) {
                Log.w("YoutubeMusicMate", "Backup failed", e);
                toast("백업을 만들지 못했습니다.");
            }
            main.post(this::refresh);
        }, "musicmate-backup-now");
        thread.start();
    }

    // 기존 라이브러리 곡을 현재 음질·음량 정규화 설정으로 다시 변환한다.
    void reencodeLibrary() {
        if (reencodeRunning) {
            toast("이미 변환이 진행 중입니다.");
            return;
        }
        final String signature = currentEncodeSignature();
        final AudioLibrary library = AudioLibrary.get(context);
        java.util.List<AudioLibrary.Song> targets = new java.util.ArrayList<>();
        for (AudioLibrary.Song song : library.snapshot()) {
            if (!signature.equals(library.convertedSignature(song.id()))) targets.add(song);
        }
        if (targets.isEmpty()) {
            toast("모든 곡에 현재 음질·음량 설정이 이미 적용되어 있습니다.");
            return;
        }
        startReencode(targets, signature, null, false);
    }

    void reencodeSelected(java.util.List<String> ids) {
        if (reencodeRunning) {
            toast("이미 변환이 진행 중입니다.");
            return;
        }
        AudioLibrary library = AudioLibrary.get(context);
        java.util.List<AudioLibrary.Song> targets = new java.util.ArrayList<>();
        for (String id : ids) {
            AudioLibrary.Song song = library.find(id);
            if (song != null) targets.add(song);
        }
        if (targets.isEmpty()) {
            toast("변환할 곡이 없습니다.");
            return;
        }
        startReencode(targets, currentEncodeSignature(), null, false);
    }

    private void startReencode(java.util.List<AudioLibrary.Song> targets, final String signature,
                               final String qualityOverride, final boolean rescanStorage) {
        final AudioLibrary library = AudioLibrary.get(context);
        reencodeRunning = true;
        reencodeCancel = false;
        reencodeDone = 0;
        reencodeTotal = targets.size();
        reencodeApplied = 0;
        reencodeFailed = 0;
        refresh();
        Thread thread = new Thread(() -> {
            TrackDetails details = new TrackDetails(context);
            int applied = 0;
            int failed = 0;
            int skipped = 0;
            try {
                for (AudioLibrary.Song song : targets) {
                    if (reencodeCancel) break;
                    if (song.id().equals(PlaybackService.currentSongId())) {
                        skipped++;
                        reencodeDone++;
                        main.post(this::refresh);
                        continue;
                    }
                    try {
                        byte[] cover = details.artwork(song);
                        String lyrics = details.lyrics(song.uri());
                        MusicEngine.Track track = new MusicEngine.Track(song.uri().toString(),
                                song.title(), song.artist(), song.album(),
                                (int) Math.max(0, song.duration() / 1000),
                                cover.length == 0 ? null : cover, "");
                        MusicEngine.Saved saved = qualityOverride == null
                                ? engine.reencode(song.uri(), track, lyrics, (percent, stage) -> { })
                                : engine.reencode(song.uri(), track, lyrics, (percent, stage) -> { }, qualityOverride);
                        library.updateTags(song.id(), song.title(), song.artist(), song.album(),
                                saved.uri(), song.lyrics(), song.synced());
                        library.markConverted(song.id(), signature);
                        applied++;
                        reencodeApplied = applied;
                    } catch (Exception e) {
                        if (reencodeCancel) break;
                        failed++;
                        reencodeFailed = failed;
                        Log.w("YoutubeMusicMate", "Re-encode failed", e);
                    }
                    reencodeDone++;
                    main.post(this::refresh);
                }
            } finally {
                reencodeRunning = false;
                reencodeThread = null;
                Thread.interrupted();
            }
            main.post(this::refresh);
            String summary = reencodeCancel ? "일괄 변환을 멈췄습니다: " + applied + "곡 변환"
                    : "일괄 변환 완료: " + applied + "곡 변환"
                            + (failed > 0 ? ", " + failed + "곡 실패" : "")
                            + (skipped > 0 ? ", 재생 중 " + skipped + "곡 건너뜀" : "");
            toast(summary);
            if (!reencodeCancel && (rescanStorage || storage.optBoolean("scanned"))) scanStorage();
        }, "musicmate-reencode-library");
        reencodeThread = thread;
        thread.start();
    }

    void cancelReencode() {
        reencodeCancel = true;
        Thread thread = reencodeThread;
        if (thread != null) thread.interrupt();
    }

    private static final java.util.Set<String> EQ_PRESETS =
            new java.util.HashSet<>(java.util.Arrays.asList("flat", "bass", "vocal", "rock"));

    void setEqualizerPreset(String preset) {
        if (preset == null || (!EQ_PRESETS.contains(preset) && !"custom".equals(preset))) return;
        preferences.edit().putString("equalizerPreset", preset).apply();
        refresh();
    }

    void changeLyricsOffset(int delta) {
        int current = preferences.getInt("lyricsOffsetMs", 0);
        int next = Math.max(-5000, Math.min(5000, current + delta));
        preferences.edit().putInt("lyricsOffsetMs", next).apply();
        refresh();
    }

    void setLyricsOffset(int value) {
        int next = Math.max(-5000, Math.min(5000, value));
        preferences.edit().putInt("lyricsOffsetMs", next).apply();
        refresh();
    }

    void setWifiOnlyDownloads(boolean value) {
        DownloadQueue.get(context).setWifiOnly(value);
        refresh();
    }

    void pauseDownloads(boolean paused) {
        DownloadQueue.get(context).setPaused(paused);
        refresh();
    }

    void moveDownload(String id, int direction) {
        DownloadQueue.get(context).movePending(id, direction);
        refresh();
    }

    void retryDownload(String id) {
        DownloadQueue.get(context).retryFailed(id);
        refresh();
    }

    void saveCloudBackup(JSONObject data) {
        CloudBackup.saveConfig(context, data.optString("url", ""), data.optString("user", ""),
                data.optString("password", ""), data.optBoolean("enabled", false));
        refresh();
    }

    JSONObject importM3uSync(String text, String fallbackName) {
        return AudioLibrary.get(context).importM3u(text, fallbackName);
    }

    void setSleepTimer(int minutes) {
        try {
            setSleepTimer(new JSONObject().put("minutes", minutes));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    void setSleepTimer(JSONObject data) {
        boolean stopAfterSong = data.optBoolean("stopAfterSong", false);
        int minutes = data.optInt("minutes", 0);
        if (stopAfterSong) {
            if (!PlaybackService.setSleepAfterSong()) {
                toast("음악을 재생한 뒤 취침 타이머를 설정할 수 있습니다.");
                return;
            }
        } else if (minutes > 0) {
            if (!PlaybackService.setSleepTimer(minutes)) {
                toast("음악을 재생한 뒤 취침 타이머를 설정할 수 있습니다.");
                return;
            }
        } else {
            PlaybackService.cancelSleepTimer();
        }
        refresh();
    }

    void fillMissingCovers() {
        if (coverFillRunning) return;
        coverFillRunning = true;
        coverFillCancel = false;
        coverFillDone = 0;
        coverFillTotal = 0;
        coverFillApplied = 0;
        coverFillFailed = 0;
        refresh();
        Thread thread = new Thread(() -> {
            AudioLibrary library = AudioLibrary.get(context);
            TrackDetails details = new TrackDetails(context);
            java.util.List<AudioLibrary.Song> songs = library.snapshot();
            coverFillTotal = songs.size();
            main.post(this::refresh);
            int applied = 0;
            int failed = 0;
            try {
                for (AudioLibrary.Song song : songs) {
                    if (coverFillCancel) break;
                    if (song.id().equals(PlaybackService.currentSongId())) {
                        coverFillDone++;
                        main.post(this::refresh);
                        continue;
                    }
                    if (details.artwork(song).length == 0) {
                        byte[] cover = CoverFetcher.fetch(song.title(), song.artist(), song.album());
                        if (cover != null) {
                            try {
                                if (song.id().equals(PlaybackService.currentSongId())) {
                                    coverFillDone++;
                                    main.post(this::refresh);
                                    continue;
                                }
                                String lyrics = details.lyrics(song.uri());
                                MusicEngine.Track track = new MusicEngine.Track(song.uri().toString(),
                                        song.title(), song.artist(), song.album(),
                                        (int) Math.max(0, song.duration() / 1000), cover, "");
                                Uri newUri = engine.retag(song.uri(), track, lyrics, cover);
                                library.updateTags(song.id(), song.title(), song.artist(), song.album(),
                                        newUri, song.lyrics(), song.synced());
                                TrackDetails.invalidateSong(song.id());
                                applied++;
                                coverFillApplied = applied;
                            } catch (Exception e) {
                                failed++;
                                coverFillFailed = failed;
                                Log.w("YoutubeMusicMate", "Cover fill failed", e);
                            }
                        }
                    }
                    coverFillDone++;
                    main.post(this::refresh);
                }
            } finally {
                coverFillRunning = false;
                Thread.interrupted();
            }
            final int finishedApplied = applied;
            final int finishedFailed = failed;
            main.post(() -> {
                refresh();
                toast("앨범아트 보완 완료: " + finishedApplied + "곡 추가"
                        + (finishedFailed > 0 ? ", " + finishedFailed + "곡 실패" : ""));
            });
        }, "musicmate-cover-fill");
        thread.start();
    }

    void cancelCoverFill() {
        coverFillCancel = true;
    }

    void updateCover(String id, byte[] jpeg) {
        AudioLibrary.Song song = AudioLibrary.get(context).find(id);
        if (song == null || jpeg == null || jpeg.length == 0) return;
        if (id.equals(PlaybackService.currentSongId())) {
            toast("재생 중인 곡은 다른 곡으로 넘긴 뒤 커버를 변경해 주세요.");
            return;
        }
        Thread thread = new Thread(() -> {
            try {
                AudioLibrary library = AudioLibrary.get(context);
                if (id.equals(PlaybackService.currentSongId())) {
                    toast("재생 중인 곡은 다른 곡으로 넘긴 뒤 커버를 변경해 주세요.");
                    return;
                }
                TrackDetails details = new TrackDetails(context);
                String lyrics = details.lyrics(song.uri());
                MusicEngine.Track track = new MusicEngine.Track(song.uri().toString(), song.title(),
                        song.artist(), song.album(), (int) Math.max(0, song.duration() / 1000), jpeg, "");
                Uri newUri = engine.retag(song.uri(), track, lyrics, jpeg);
                library.updateTags(id, song.title(), song.artist(), song.album(), newUri,
                        song.lyrics(), song.synced());
                TrackDetails.invalidateSong(id);
                toast("커버를 변경했습니다.");
            } catch (Exception e) {
                Log.w("YoutubeMusicMate", "Cover update failed", e);
                toast(MusicEngine.describe(e));
            }
            main.post(this::refresh);
        }, "musicmate-cover-update");
        thread.start();
    }

    void updateCoverFromUri(String id, Uri uri) {
        Thread thread = new Thread(() -> {
            byte[] prepared = CoverFetcher.prepare(context, uri);
            if (prepared == null) {
                toast("이미지를 읽을 수 없습니다.");
                return;
            }
            main.post(() -> updateCover(id, prepared));
        }, "musicmate-cover-load");
        thread.start();
    }

    private void setMigration(int done, int total, int applied, int failed, String message) {
        try {
            migration = new JSONObject().put("running", true).put("done", done).put("total", total)
                    .put("applied", applied).put("failed", failed).put("message", message);
        } catch (JSONException ignored) { }
    }

    void migrateToFolder(Uri selected, int flags) {
        if (migrating) {
            toast("이미 폴더 이전이 진행 중입니다.");
            return;
        }
        if (job != null) {
            toast("다른 작업이 끝난 뒤 다시 시도해 주세요.");
            return;
        }
        String name = DEFAULT_FOLDER;
        DocumentFile targetTree = null;
        if (selected != null) {
            try {
                DocumentFile directory = DocumentFile.fromTreeUri(context, selected);
                if (directory == null || !directory.exists() || !directory.canWrite()) {
                    toast("선택한 폴더에는 파일을 저장할 수 없습니다.");
                    return;
                }
                int grants = flags & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                context.getContentResolver().takePersistableUriPermission(selected, grants);
                name = directory.getName() == null ? "선택한 폴더" : directory.getName();
                targetTree = directory;
            } catch (SecurityException | IllegalArgumentException e) {
                toast("폴더에 접근할 권한을 받을 수 없습니다.");
                return;
            }
        }
        final Uri targetFolder = selected;
        final DocumentFile targetDirectory = targetTree;
        final String targetName = name;
        AudioLibrary library = AudioLibrary.get(context);
        java.util.List<AudioLibrary.Song> songs = library.snapshot();
        int remaining = 0;
        for (AudioLibrary.Song song : songs) {
            if (!isInTargetFolder(song.uri(), targetFolder)) remaining++;
        }
        if (remaining == 0) {
            folder = targetFolder;
            folderName = targetName;
            preferences.edit().putString("folder", folder == null ? "" : folder.toString())
                    .putString("folderName", folderName).apply();
            refresh();
            toast("이미 모든 곡이 이 폴더에 있습니다.");
            return;
        }
        migrating = true;
        migrateCancel = false;
        setMigration(0, songs.size(), 0, 0, "폴더를 준비하는 중…");
        refresh();
        Thread thread = new Thread(() -> {
            int applied = 0;
            int failed = 0;
            int skipped = 0;
            int done = 0;
            try {
                for (AudioLibrary.Song song : songs) {
                    if (migrateCancel) break;
                    if (isInTargetFolder(song.uri(), targetFolder)) {
                        done++;
                        setMigration(done, songs.size(), applied, failed, "폴더로 이동하는 중…");
                        main.post(this::refresh);
                        continue;
                    }
                    if (song.id().equals(PlaybackService.currentSongId())) {
                        skipped++;
                        done++;
                        setMigration(done, songs.size(), applied, failed, "재생 중인 곡 건너뜀");
                        main.post(this::refresh);
                        continue;
                    }
                    try {
                        String display = displayNameOf(song.uri());
                        if (display.isEmpty()) {
                            String base = (song.artist().isEmpty() ? song.title() : song.artist() + " - " + song.title());
                            display = base.replaceAll("[<>:\"/\\\\|?*\\p{Cntrl}]", "_").trim() + ".mp3";
                        }
                        Uri newUri = copyIntoFolder(song.uri(), display, targetFolder, targetDirectory);
                        library.updateTags(song.id(), song.title(), song.artist(), song.album(), newUri,
                                song.lyrics(), song.synced());
                        engine.deleteFile(song.uri());
                        TrackDetails.invalidateSong(song.id());
                        applied++;
                    } catch (Exception e) {
                        failed++;
                        Log.w("YoutubeMusicMate", "Folder migration failed", e);
                    }
                    done++;
                    setMigration(done, songs.size(), applied, failed, "폴더로 이동하는 중…");
                    main.post(this::refresh);
                }
                folder = targetFolder;
                folderName = targetName;
                preferences.edit().putString("folder", folder == null ? "" : folder.toString())
                        .putString("folderName", folderName).apply();
            } finally {
                migrating = false;
                Thread.interrupted();
            }
            try {
                migration = new JSONObject().put("running", false).put("done", done).put("total", songs.size())
                        .put("applied", applied).put("failed", failed).put("skipped", skipped)
                        .put("message", "폴더 이전 완료");
            } catch (JSONException ignored) { }
            final String summary = "저장 폴더를 \"" + targetName + "\"으로 변경했습니다: " + applied + "곡 이동"
                    + (skipped > 0 ? ", 재생 중 " + skipped + "곡 제외" : "")
                    + (failed > 0 ? ", " + failed + "곡 실패" : "");
            main.post(() -> {
                refresh();
                toast(summary);
                if (storage.optBoolean("scanned")) scanStorage();
            });
        }, "musicmate-folder-migrate");
        thread.start();
    }

    void cancelMigration() {
        migrateCancel = true;
    }

    private boolean isInTargetFolder(Uri songUri, Uri targetFolder) {
        try {
            if (targetFolder == null) {
                try (android.database.Cursor cursor = context.getContentResolver().query(songUri,
                        new String[] {android.provider.MediaStore.Downloads.RELATIVE_PATH}, null, null, null)) {
                    if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                        String path = cursor.getString(0);
                        return path != null && path.startsWith(android.os.Environment.DIRECTORY_DOWNLOADS
                                + "/YoutubeMusicMate/");
                    }
                } catch (RuntimeException ignored) { }
                return false;
            }
            String song = songUri.toString();
            String target = targetFolder.toString();
            return song.equals(target) || song.startsWith(target + "/");
        } catch (RuntimeException e) {
            return false;
        }
    }

    private String displayNameOf(Uri uri) {
        try (android.database.Cursor cursor = context.getContentResolver().query(uri,
                new String[] {android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                String name = cursor.getString(0);
                if (name != null) return name;
            }
        } catch (RuntimeException ignored) { }
        return "";
    }

    private Uri copyIntoFolder(Uri source, String displayName, Uri targetFolder, DocumentFile targetTree)
            throws java.io.IOException {
        android.content.ContentResolver resolver = context.getContentResolver();
        if (targetFolder == null) {
            android.content.ContentValues values = new android.content.ContentValues();
            values.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, displayName);
            values.put(android.provider.MediaStore.Downloads.MIME_TYPE, "audio/mpeg");
            values.put(android.provider.MediaStore.Downloads.RELATIVE_PATH,
                    android.os.Environment.DIRECTORY_DOWNLOADS + "/YoutubeMusicMate/");
            values.put(android.provider.MediaStore.Downloads.IS_PENDING, 1);
            Uri created = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (created == null) throw new java.io.IOException("새 파일을 만들지 못했습니다.");
            boolean ok = false;
            try (java.io.InputStream in = resolver.openInputStream(source);
                 java.io.OutputStream out = resolver.openOutputStream(created, "w")) {
                if (in == null || out == null) throw new java.io.IOException("파일을 열지 못했습니다.");
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
                android.content.ContentValues done = new android.content.ContentValues();
                done.put(android.provider.MediaStore.Downloads.IS_PENDING, 0);
                if (resolver.update(created, done, null, null) != 1) {
                    throw new java.io.IOException("파일을 완료하지 못했습니다.");
                }
                ok = true;
                return created;
            } finally {
                if (!ok) {
                    try { resolver.delete(created, null, null); } catch (RuntimeException ignored) { }
                }
            }
        }
        DocumentFile created = targetTree.createFile("audio/mpeg", displayName);
        if (created == null) throw new java.io.IOException("새 파일을 만들지 못했습니다.");
        boolean ok = false;
        try (java.io.InputStream in = resolver.openInputStream(source);
             java.io.OutputStream out = resolver.openOutputStream(created.getUri(), "w")) {
            if (in == null || out == null) throw new java.io.IOException("파일을 열지 못했습니다.");
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            ok = true;
            return created.getUri();
        } finally {
            if (!ok) {
                try { created.delete(); } catch (RuntimeException ignored) { }
            }
        }
    }

    void scanStorage() {
        if (storageScanning) return;
        storageScanning = true;
        try {
            storage = new JSONObject().put("scanned", false).put("scanning", true);
        } catch (JSONException e) {
            storageScanning = false;
            throw new IllegalStateException(e);
        }
        main.post(this::refresh);
        Thread thread = new Thread(() -> {
            try {
                JSONObject result = StorageScanner.scan(context, AudioLibrary.get(context));
                java.util.List<String> shrink = new java.util.ArrayList<>();
                org.json.JSONArray ids = result.optJSONArray("highIds");
                if (ids != null) {
                    for (int i = 0; i < ids.length(); i++) {
                        String id = ids.optString(i);
                        if (!id.isEmpty()) shrink.add(id);
                    }
                }
                result.remove("highIds");
                storageShrinkIds = shrink;
                storage = result;
            } catch (RuntimeException e) {
                Log.w("YoutubeMusicMate", "Storage scan failed", e);
                try {
                    storage = new JSONObject().put("scanned", false).put("scanning", false).put("failed", true);
                } catch (JSONException ignored) { }
            } finally {
                storageScanning = false;
            }
            main.post(this::refresh);
        }, "musicmate-storage-scan");
        thread.start();
    }

    void shrinkHighBitrate() {
        if (reencodeRunning) {
            toast("이미 변환이 진행 중입니다.");
            return;
        }
        AudioLibrary library = AudioLibrary.get(context);
        java.util.List<AudioLibrary.Song> targets = new java.util.ArrayList<>();
        for (String id : storageShrinkIds) {
            AudioLibrary.Song song = library.find(id);
            if (song != null) targets.add(song);
        }
        if (targets.isEmpty()) {
            toast("변환할 고비트레이트 곡이 없습니다.");
            scanStorage();
            return;
        }
        boolean normalize = preferences.getBoolean("normalizeVolume", true);
        // 용량 줄이기는 전역 다운로드 음질 설정을 바꾸지 않는다. 현재 설정 서명으로 기록해
        // 방금 줄인 곡이 곧바로 '기존 곡 일괄 변환' 대상으로 다시 잡히지 않게 한다.
        startReencode(targets, currentEncodeSignature(), "128", true);
    }

    void setFavoritesBatch(JSONObject data) {
        java.util.List<String> ids = idList(data.optJSONArray("ids"));
        boolean favorite = data.optBoolean("favorite", true);
        int changed = AudioLibrary.get(context).setFavorites(ids, favorite);
        toast(favorite ? changed + "곡을 즐겨찾기에 추가했습니다." : changed + "곡을 즐겨찾기에서 해제했습니다.");
    }

    void addToPlaylistBatch(JSONObject data) {
        int added = AudioLibrary.get(context).addToPlaylistAll(data.optString("playlistId"),
                idList(data.optJSONArray("ids")));
        toast(added == 0 ? "이미 모두 이 플레이리스트에 있습니다." : added + "곡을 플레이리스트에 추가했습니다.");
    }

    void reencodeBatch(JSONObject data) {
        reencodeSelected(idList(data.optJSONArray("ids")));
    }

    void deleteSongsBatch(JSONObject data) {
        final java.util.List<String> ids = idList(data.optJSONArray("ids"));
        if (ids.isEmpty()) return;
        Thread thread = new Thread(() -> {
            AudioLibrary library = AudioLibrary.get(context);
            int deleted = 0;
            int skipped = 0;
            for (String id : ids) {
                AudioLibrary.Song song = library.find(id);
                if (song == null) continue;
                if (id.equals(PlaybackService.currentSongId())) {
                    skipped++;
                    continue;
                }
                if (engine.deleteFile(song.uri())) {
                    library.remove(id);
                    deleted++;
                }
            }
            toast(deleted + "곡을 삭제했습니다." + (skipped > 0 ? " (재생 중 " + skipped + "곡 제외)" : ""));
        }, "musicmate-batch-delete");
        thread.start();
    }

    void updateTagsBatch(JSONObject data) {
        final java.util.List<String> ids = idList(data.optJSONArray("ids"));
        final String artist = data.optString("artist", "").trim();
        final String album = data.optString("album", "").trim();
        if (ids.isEmpty() || (artist.isEmpty() && album.isEmpty())) {
            toast("변경할 가수나 앨범을 입력하세요.");
            return;
        }
        Thread thread = new Thread(() -> {
            AudioLibrary library = AudioLibrary.get(context);
            int applied = 0;
            int failed = 0;
            int skipped = 0;
            for (String id : ids) {
                AudioLibrary.Song song = library.find(id);
                if (song == null) continue;
                if (id.equals(PlaybackService.currentSongId())) {
                    skipped++;
                    continue;
                }
                try {
                    String newArtist = artist.isEmpty() ? song.artist() : artist;
                    String newAlbum = album.isEmpty() ? song.album() : album;
                    MusicEngine.Track edited = new MusicEngine.Track(song.uri().toString(), song.title(),
                            newArtist, newAlbum, (int) (song.duration() / 1000), null, "");
                    Uri newUri = engine.retag(song.uri(), edited);
                    library.updateTags(song.id(), song.title(), newArtist, newAlbum, newUri,
                            song.lyrics(), song.synced());
                    applied++;
                } catch (Exception e) {
                    failed++;
                    Log.w("YoutubeMusicMate", "Batch retag failed", e);
                }
            }
            toast(applied + "곡의 태그를 수정했습니다." + (failed > 0 ? ", " + failed + "곡 실패" : "")
                    + (skipped > 0 ? ", 재생 중 " + skipped + "곡 제외" : ""));
        }, "musicmate-batch-tags");
        thread.start();
    }

    private static java.util.List<String> idList(org.json.JSONArray array) {
        java.util.List<String> ids = new java.util.ArrayList<>();
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                String id = array.optString(i);
                if (!id.isEmpty() && !ids.contains(id)) ids.add(id);
            }
        }
        return ids;
    }

    void scanCleanup() {
        // 백그라운드 작업 스레드에서도 호출되므로 상태 갱신은 메인 스레드로 넘긴다.
        main.post(this::beginCleanupScan);
    }

    private void beginCleanupScan() {
        try {
            cleanup = new JSONObject().put("scanned", false).put("scanning", true);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        refresh();
        Thread thread = new Thread(() -> {
            JSONObject result = LibraryCleanup.scan(context, AudioLibrary.get(context));
            cleanup = result;
            main.post(this::refresh);
        }, "musicmate-cleanup-scan");
        thread.start();
    }

    void cleanupRemoveMissing() {
        JSONObject snapshot = cleanup;
        org.json.JSONArray missing = snapshot.optJSONArray("missing");
        if (missing == null || missing.length() == 0) return;
        Thread thread = new Thread(() -> {
            AudioLibrary library = AudioLibrary.get(context);
            int removed = 0;
            for (int i = 0; i < missing.length(); i++) {
                JSONObject item = missing.optJSONObject(i);
                if (item == null) continue;
                String id = item.optString("id", "");
                if (id.isEmpty()) continue;
                library.remove(id);
                removed++;
            }
            toast(removed + "곡을 목록에서 제거했습니다.");
            scanCleanup();
        }, "musicmate-cleanup-missing");
        thread.start();
    }

    void cleanupImportUntracked() {
        JSONObject snapshot = cleanup;
        org.json.JSONArray untracked = snapshot.optJSONArray("untracked");
        if (untracked == null || untracked.length() == 0) return;
        java.util.List<Uri> uris = new java.util.ArrayList<>();
        for (int i = 0; i < untracked.length(); i++) {
            JSONObject item = untracked.optJSONObject(i);
            if (item == null) continue;
            String uri = item.optString("uri", "");
            if (!uri.isEmpty()) {
                Uri parsed = Uri.parse(uri);
                if ("content".equals(parsed.getScheme())) uris.add(parsed);
            }
        }
        if (uris.isEmpty()) {
            toast("추가할 수 있는 파일이 없습니다.");
            return;
        }
        AudioLibrary.get(context).importDocuments(uris, count -> {
            toast(count + "곡을 라이브러리에 추가했습니다.");
            scanCleanup();
        });
    }

    void cleanupDedupe() {
        JSONObject snapshot = cleanup;
        org.json.JSONArray groups = snapshot.optJSONArray("duplicateGroups");
        if (groups == null || groups.length() == 0) return;
        Thread thread = new Thread(() -> {
            AudioLibrary library = AudioLibrary.get(context);
            String active = PlaybackService.currentSongId();
            int removed = 0;
            for (int i = 0; i < groups.length(); i++) {
                JSONObject group = groups.optJSONObject(i);
                if (group == null) continue;
                org.json.JSONArray remove = group.optJSONArray("remove");
                if (remove == null) continue;
                for (int j = 0; j < remove.length(); j++) {
                    JSONObject item = remove.optJSONObject(j);
                    if (item == null) continue;
                    String id = item.optString("id", "");
                    String uri = item.optString("uri", "");
                    // 재생 중인 곡은 건드리지 않는다.
                    if (id.isEmpty() || id.equals(active)) continue;
                    if (!id.isEmpty()) {
                        library.remove(id);
                        removed++;
                    }
                    if (!uri.isEmpty()) engine.deleteFile(Uri.parse(uri));
                }
            }
            toast(removed + "곡의 중복을 정리했습니다.");
            scanCleanup();
        }, "musicmate-cleanup-dupes");
        thread.start();
    }

    void loadReport() {
        Thread thread = new Thread(() -> {
            try {
                report = AudioLibrary.get(context).usageReport();
                main.post(this::refresh);
            } catch (Exception e) {
                Log.w("YoutubeMusicMate", "Usage report failed", e);
            }
        }, "musicmate-usage-report");
        thread.start();
    }

    void receiveLink(CharSequence text) {
        if (job != null) {
            setStatus("현재 작업이 끝나면 새 링크를 열어 주세요.", "", progress);
            return;
        }
        Matcher matcher = SHARED_URL.matcher(text == null ? "" : text);
        while (matcher.find()) {
            try {
                String source = matcher.group();
                if (MusicEngine.looksLikePlaylist(source)) {
                    url = source;
                    urlChange++;
                    track = null;
                    playlist = null;
                    saved = null;
                    setStatus("", "", -1);
                    return;
                }
                MusicEngine.videoUrl(source);
                url = source;
                urlChange++;
                track = null;
                saved = null;
                setStatus("", "", -1);
                return;
            } catch (IllegalArgumentException ignored) { }
        }
        showMessage("공유한 내용에서 YouTube 영상 링크를 찾지 못했습니다.");
    }

    void selectFolder(Uri selected, int flags) {
        if (job != null || (folder == null ? selected == null : folder.equals(selected))) return;
        String name = DEFAULT_FOLDER;
        if (selected != null) {
            try {
                DocumentFile directory = DocumentFile.fromTreeUri(context, selected);
                if (directory == null || !directory.exists() || !directory.canWrite()) {
                    showMessage("이 폴더에는 파일을 저장할 수 없습니다.");
                    return;
                }
                int grants = flags & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                context.getContentResolver().takePersistableUriPermission(selected, grants);
                name = directory.getName() == null ? "선택한 폴더" : directory.getName();
            } catch (SecurityException | IllegalArgumentException e) {
                showMessage("이 폴더에 대한 저장 권한을 받을 수 없습니다.");
                return;
            }
        }
        folder = selected;
        folderName = name;
        preferences.edit().putString("folder", folder == null ? "" : folder.toString()).putString("folderName", name).apply();
        setStatus("", "", -1);
    }

    void inspect(String input) {
        if (job != null) {
            // 다른 작업 중에는 링크를 버리지 않고 끝나면 바로 조회한다.
            pendingInspect = input == null ? "" : input;
            setStatus("현재 작업이 끝나면 링크를 조회합니다.", "", -1);
            return;
        }
        track = null;
        playlist = null;
        saved = null;
        url = input.trim();
        if (MusicEngine.looksLikePlaylist(input)) {
            inspectPlaylist(input);
            return;
        }
        try {
            String videoUrl = MusicEngine.videoUrl(input);
            start("inspect", "영상 정보를 가져오는 중…", current -> {
                MusicEngine.Track result = engine.inspect(videoUrl);
                return () -> { track = result; trackRevision++; setStatus("", "", -1); };
            });
        } catch (IllegalArgumentException e) {
            showMessage(e.getMessage());
        }
    }

    private void inspectPlaylist(String input) {
        try {
            String playlistUrl = MusicEngine.playlistUrl(input);
            playlistSourceUrl = input.trim();
            start("inspectPlaylist", "재생목록을 가져오는 중…", current -> {
                MusicEngine.PlaylistInfo result = engine.inspectPlaylist(playlistUrl);
                return () -> { playlist = result; setStatus("", "", -1); };
            });
        } catch (IllegalArgumentException e) {
            showMessage(e.getMessage());
        }
    }

    void clearPlaylist() {
        playlist = null;
        refresh();
    }

    void enqueuePlaylist(JSONObject data) {
        if (playlist == null) return;
        org.json.JSONArray ids = data.optJSONArray("ids");
        if (ids == null || ids.length() == 0) {
            showMessage("다운로드할 곡을 선택해 주세요.");
            return;
        }
        java.util.Set<String> selected = new java.util.HashSet<>();
        for (int i = 0; i < ids.length(); i++) selected.add(ids.optString(i));
        String group = java.util.UUID.randomUUID().toString();
        Uri destination = folder;
        int added = 0;
        for (MusicEngine.PlaylistEntry entry : playlist.entries()) {
            if (!selected.contains(entry.id())) continue;
            String entryUrl = "https://www.youtube.com/watch?v=" + entry.id();
            if (DownloadQueue.get(context).enqueue(DownloadQueue.batchItem(
                    entryUrl, entry.title(), destination, group, playlist.title()))) {
                added++;
            }
        }
        playlist = null;
        if (added == 0) {
            showMessage("이미 대기열에 있는 곡입니다.");
        } else {
            setStatus(added + "곡을 다운로드 대기열에 추가했습니다. 앱을 닫아도 계속됩니다.", "", -1);
        }
    }

    void updateTags(JSONObject data) {
        String id = data.optString("id");
        String title = data.optString("title").trim();
        String artist = data.optString("artist").trim();
        String album = data.optString("album").trim();
        AudioLibrary.Song song = AudioLibrary.get(context).find(id);
        if (song == null || title.isEmpty()) {
            toast("곡 정보를 찾을 수 없습니다.");
            return;
        }
        if (id.equals(PlaybackService.currentSongId())) {
            toast("재생 중인 곡은 다른 곡으로 넘긴 뒤 태그를 수정해 주세요.");
            return;
        }
        Thread thread = new Thread(() -> {
            try {
                // 대기 중 재생이 이 곡으로 넘어갔을 수 있으므로 작업 직전에 다시 확인한다.
                if (id.equals(PlaybackService.currentSongId())) {
                    toast("재생 중인 곡은 다른 곡으로 넘긴 뒤 태그를 수정해 주세요.");
                    return;
                }
                MusicEngine.Track edited = new MusicEngine.Track(song.uri().toString(), title, artist, album,
                        (int) (song.duration() / 1000), null, "");
                Uri newUri = engine.retag(song.uri(), edited);
                AudioLibrary.get(context).updateTags(id, title, artist, album, newUri);
                toast("태그 정보를 수정했습니다.");
            } catch (Exception e) {
                Log.w("YoutubeMusicMate", "Retag failed", e);
                toast(MusicEngine.describe(e));
            }
        }, "musicmate-retag");
        thread.start();
    }

    void deleteSongFile(String id) {
        AudioLibrary.Song song = AudioLibrary.get(context).find(id);
        if (song == null) {
            toast("곡 정보를 찾을 수 없습니다.");
            return;
        }
        Uri uri = song.uri();
        Thread thread = new Thread(() -> {
            if (engine.deleteFile(uri)) {
                AudioLibrary.get(context).remove(id);
                toast("파일을 삭제했습니다.");
            } else {
                toast("파일을 삭제하지 못했습니다. 저장 폴더 권한을 확인해 주세요.");
            }
        }, "musicmate-delete-file");
        thread.start();
    }

    private void toast(String message) {
        main.post(() -> Toast.makeText(context, message, Toast.LENGTH_SHORT).show());
    }

    void searchLyrics(JSONObject data) {
        String title = data.optString("title").trim();
        String artist = data.optString("artist").trim();
        String album = data.optString("album").trim();
        if (title.isEmpty()) {
            toast("곡명을 입력한 뒤 다시 검색해 주세요.");
            return;
        }
        AudioLibrary.Song song = AudioLibrary.get(context).find(data.optString("id"));
        int duration = song == null ? 0 : (int) (song.duration() / 1000);
        lyricsSearching = true;
        main.post(this::refresh);
        Thread thread = new Thread(() -> {
            try {
                java.util.List<MusicEngine.LyricsCandidate> results =
                        engine.searchLyrics(title, artist, album, duration);
                if (results.isEmpty()) {
                    // [MV] 같은 접미사를 걷어낸 제목으로, 앨범을 빼고 다시 찾는다.
                    String cleaned = cleanTitle(title);
                    if (!cleaned.equals(title) || !album.isEmpty()) {
                        results = engine.searchLyrics(cleaned, artist, "", duration);
                    }
                }
                if (results.isEmpty() && !artist.isEmpty()) {
                    results = engine.searchLyrics(cleanTitle(title), "", "", duration);
                }
                synchronized (MusicSession.this) {
                    lyricsCandidates = results;
                }
                if (results.isEmpty()) toast("일치하는 가사를 찾지 못했습니다.");
            } catch (Exception e) {
                Log.w("YoutubeMusicMate", "Lyrics search failed", e);
                synchronized (MusicSession.this) {
                    lyricsCandidates = java.util.Collections.emptyList();
                }
                toast("가사 검색에 실패했습니다. 네트워크를 확인해 주세요.");
            } finally {
                lyricsSearching = false;
                main.post(this::refresh);
            }
        }, "musicmate-lyrics-search");
        thread.start();
    }

    void applyLyrics(JSONObject data) {
        String id = data.optString("id");
        long candidateId = data.optLong("candidateId", -1);
        AudioLibrary.Song song = AudioLibrary.get(context).find(id);
        MusicEngine.LyricsCandidate candidate = null;
        synchronized (this) {
            if (lyricsCandidates != null) {
                for (MusicEngine.LyricsCandidate item : lyricsCandidates) {
                    if (item.id() == candidateId) candidate = item;
                }
            }
        }
        if (song == null || candidate == null) {
            toast("선택한 가사를 찾을 수 없습니다. 다시 검색해 주세요.");
            return;
        }
        if (id.equals(PlaybackService.currentSongId())) {
            toast("재생 중인 곡의 가사는 다른 곡으로 넘긴 뒤 바꿔 주세요.");
            return;
        }
        final MusicEngine.LyricsCandidate chosen = candidate;
        Thread thread = new Thread(() -> {
            try {
                if (id.equals(PlaybackService.currentSongId())) {
                    toast("재생 중인 곡의 가사는 다른 곡으로 넘긴 뒤 바꿔 주세요.");
                    return;
                }
                applyCandidate(song, chosen);
                removeLyricsFailed(id);
                synchronized (MusicSession.this) {
                    lyricsCandidates = null;
                }
                main.post(this::refresh);
                toast("가사를 저장했습니다.");
            } catch (Exception e) {
                Log.w("YoutubeMusicMate", "Apply lyrics failed", e);
                toast(MusicEngine.describe(e));
            }
        }, "musicmate-apply-lyrics");
        thread.start();
    }

    private void applyCandidate(AudioLibrary.Song song, MusicEngine.LyricsCandidate chosen) throws Exception {
        String plain = chosen.plain();
        if (plain.isEmpty() && !chosen.synced().isEmpty()) {
            plain = chosen.synced().replaceAll("\\[\\d+:\\d+(\\.\\d+)?\\]", "").trim();
        }
        MusicEngine.Track edited = new MusicEngine.Track(song.uri().toString(),
                song.title(), song.artist(), song.album(),
                (int) (song.duration() / 1000), null, "");
        Uri newUri = engine.retag(song.uri(), edited, plain);
        AudioLibrary library = AudioLibrary.get(context);
        if (!chosen.synced().isEmpty()) {
            new LyricsStore(context).cacheOnline(song.id(), chosen.synced());
        }
        // 태그/가사 플래그를 한 번의 저장으로 반영한다.
        library.updateTags(song.id(), song.title(), song.artist(), song.album(), newUri, true, !chosen.synced().isEmpty());
    }

    private volatile boolean bulkRunning;
    private volatile boolean bulkCancel;
    private volatile int bulkDone;
    private volatile int bulkTotal;
    private volatile java.util.List<String> lyricsFailed = new java.util.ArrayList<>();

    private java.util.List<String> loadLyricsFailed() {
        java.util.List<String> result = new java.util.ArrayList<>();
        try {
            org.json.JSONArray array = new org.json.JSONArray(preferences.getString("lyricsFailed", "[]"));
            for (int i = 0; i < array.length(); i++) {
                String id = array.optString(i);
                if (!id.isEmpty() && !result.contains(id)) result.add(id);
            }
        } catch (JSONException ignored) {
        }
        return result;
    }

    private void persistLyricsFailed(java.util.List<String> ids) {
        preferences.edit().putString("lyricsFailed", new org.json.JSONArray(ids).toString()).apply();
    }

    private void addLyricsFailed(String id) {
        java.util.List<String> next = new java.util.ArrayList<>(lyricsFailed);
        if (!next.contains(id)) {
            next.add(id);
            lyricsFailed = next;
            persistLyricsFailed(next);
        }
    }

    private void removeLyricsFailed(String id) {
        if (!lyricsFailed.contains(id)) return;
        java.util.List<String> next = new java.util.ArrayList<>(lyricsFailed);
        next.remove(id);
        lyricsFailed = next;
        persistLyricsFailed(next);
    }

    void clearLyricsFailed() {
        lyricsFailed = new java.util.ArrayList<>();
        persistLyricsFailed(lyricsFailed);
        refresh();
    }

    void bulkLyrics() {
        if (bulkRunning) return;
        java.util.List<AudioLibrary.Song> targets = new java.util.ArrayList<>();
        for (AudioLibrary.Song song : AudioLibrary.get(context).snapshot()) {
            if (!song.synced()) targets.add(song);
        }
        if (targets.isEmpty()) {
            toast("싱크 가사가 모두 있습니다.");
            return;
        }
        bulkRunning = true;
        bulkCancel = false;
        bulkDone = 0;
        bulkTotal = targets.size();
        lyricsFailed = new java.util.ArrayList<>();
        persistLyricsFailed(lyricsFailed);
        main.post(this::refresh);
        Thread thread = new Thread(() -> {
            int applied = 0;
            int failed = 0;
            for (AudioLibrary.Song song : targets) {
                if (bulkCancel) break;
                // 재생 중인 곡은 파일을 다시 쓸 수 없으므로 건너뛴다(다음 실행에서 처리).
                if (song.id().equals(PlaybackService.currentSongId())) {
                    bulkDone++;
                    main.post(this::refresh);
                    continue;
                }
                try {
                    String clean = cleanTitle(song.title());
                    java.util.List<MusicEngine.LyricsCandidate> results =
                            engine.searchLyrics(clean, song.artist(), song.album(), 0);
                    MusicEngine.LyricsCandidate best = pickBest(results, song);
                    if (best != null) {
                        // 검색하는 동안 현재 재생 곡이 이 곡으로 바뀌었을 수 있다.
                        if (!song.id().equals(PlaybackService.currentSongId())) {
                            applyCandidate(song, best);
                            applied++;
                            removeLyricsFailed(song.id());
                        }
                    } else {
                        failed++;
                        addLyricsFailed(song.id());
                    }
                } catch (Exception e) {
                    failed++;
                    addLyricsFailed(song.id());
                }
                bulkDone++;
                main.post(this::refresh);
                try {
                    Thread.sleep(250);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            bulkRunning = false;
            main.post(this::refresh);
            toast(bulkCancel ? "가사 찾기를 멈췄습니다. " + applied + "곡 적용됨"
                    : "가사 찾기 완료: " + applied + "곡 적용, " + failed + "곡 찾지 못함");
        }, "musicmate-bulk-lyrics");
        thread.start();
    }

    void cancelBulkLyrics() {
        bulkCancel = true;
    }

    private static String cleanTitle(String title) {
        String cleaned = title.trim();
        // 맨 앞 [MV]·(M/V) 같은 괄호 꼬리표 제거
        cleaned = cleaned.replaceAll("(?i)^\\s*[\\[\\(][^\\]\\)]*[\\]\\)]\\s*", "");
        cleaned = cleaned.replaceAll("(?i)\\s*[(\\[][^)\\]]*(official|mv|m/v|music video|lyrics?|audio|4k|hd|video)[^)\\]]*[])]", "");
        cleaned = cleaned.replaceAll("(?i)\\s*-\\s*(official|mv|lyrics?|audio|video).*$", "");
        // "가수명 - 곡명" 형식이면 곡명만 남긴다.
        int dash = cleaned.lastIndexOf(" - ");
        if (dash > 0) cleaned = cleaned.substring(dash + 3);
        // 끝부분 괄호(영문 병기·버전 표기 등) 제거
        cleaned = cleaned.replaceAll("\\s*[(\\[][^)\\]]*[\\)\\]]\\s*$", "");
        return cleaned.trim().replaceAll("\\s+", " ");
    }

    private static String normalize(String value) {
        return value.toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N} ]", " ").replaceAll("\\s+", " ").trim();
    }

    private static MusicEngine.LyricsCandidate pickBest(
            java.util.List<MusicEngine.LyricsCandidate> results, AudioLibrary.Song song) {
        String clean = normalize(cleanTitle(song.title()));
        String raw = normalize(song.title());
        MusicEngine.LyricsCandidate best = null;
        int bestScore = -1;
        for (MusicEngine.LyricsCandidate candidate : results) {
            int score = 0;
            String candidateTitle = normalize(candidate.title());
            if (candidateTitle.equals(clean) || candidateTitle.equals(raw)) score += 40;
            else if (!clean.isEmpty() && (candidateTitle.contains(clean) || clean.contains(candidateTitle))) score += 20;
            if (!song.artist().isEmpty()
                    && normalize(candidate.artist()).equals(normalize(song.artist()))) score += 20;
            if (!song.album().isEmpty()
                    && normalize(candidate.album()).equals(normalize(song.album()))) score += 10;
            if (!candidate.synced().isEmpty()) score += 15;
            if (candidate.duration() > 0 && song.duration() > 0) {
                long diff = Math.abs(candidate.duration() - song.duration() / 1000);
                if (diff <= 2) score += 10;
                else if (diff <= 5) score += 5;
                else if (diff > 15) score -= 20;
            }
            if (score > bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return bestScore >= 30 ? best : null;
    }

    void importBackupData(JSONObject data) {
        Thread thread = new Thread(() -> {
            try {
                try {
                    BackupManager.createBackup(context);
                } catch (Exception ignored) { }
                int[] counts = AudioLibrary.get(context).importBackup(data);
                toast("백업에서 " + counts[0] + "곡, 플레이리스트 " + counts[1] + "개, 즐겨찾기 "
                        + counts[2] + "곡을 가져왔습니다.");
            } catch (Exception e) {
                Log.w("YoutubeMusicMate", "Import backup failed", e);
                toast("백업을 가져오지 못했습니다.");
            }
        }, "musicmate-import-backup");
        thread.start();
    }

    void cancelDownload(String id) {
        DownloadQueue.get(context).cancelItem(id);
    }

    void cancelAllDownloads() {
        DownloadQueue.get(context).cancelAll();
    }

    void clearQueue() {
        DownloadQueue.get(context).clearFinished();
    }

    void save(JSONObject data) {
        if (track == null) return;
        try {
            if (!track.url().equals(MusicEngine.videoUrl(data.optString("url")))) {
                showMessage("링크가 바뀌었습니다. 영상 정보를 다시 조회해 주세요.");
                return;
            }
            String title = data.optString("title").trim();
            if (title.isEmpty()) {
                showMessage("곡명을 입력하세요.");
                return;
            }
            MusicEngine.Track edited = track.withDetails(title, data.optString("artist").trim(), data.optString("album").trim());
            if (DownloadQueue.get(context).containsUrl(edited.url())) {
                showMessage("이미 대기열에 있는 곡입니다.");
                return;
            }
            saved = null;
            boolean added = DownloadQueue.get(context).enqueue(
                    DownloadQueue.singleItem(edited, folder));
            if (added) {
                setStatus("다운로드 대기열에 추가했습니다. 앱을 닫아도 계속됩니다.", "", -1);
            }
        } catch (IllegalArgumentException e) {
            showMessage(e.getMessage());
        }
    }

    void cancel() {
        if (job != null) {
            job.stop();
            setStatus("작업을 취소하는 중…", "", progress);
            return;
        }
        DownloadQueue.get(context).cancelAll();
    }

    private void setStatus(String message, String tone, int progress) {
        this.message = message;
        this.tone = tone;
        this.progress = progress;
        refresh();
    }

    private void start(String action, String message, Work work) {
        Job current = new Job(action);
        job = current;
        setStatus(message, "", -1);
        worker.execute(() -> {
            Runnable outcome;
            try {
                current.begin();
                MusicEngine.checkCancellation();
                outcome = work.run(current);
                if (action.equals("inspect")) MusicEngine.checkCancellation();
            } catch (Exception e) {
                if (current.cancelled || e instanceof InterruptedException) {
                    outcome = () -> setStatus("작업을 취소했습니다.", "", -1);
                } else {
                    Log.w("YoutubeMusicMate", "Audio task failed", e);
                    String description = MusicEngine.describe(e);
                    outcome = () -> showMessage(description);
                }
            } finally {
                current.end();
                Thread.interrupted();
            }
            Runnable result = outcome;
            main.post(() -> {
                job = null;
                result.run();
                String pending = pendingInspect;
                pendingInspect = "";
                if (!pending.isEmpty() && job == null) inspect(pending);
            });
        });
    }

    private interface Work { Runnable run(Job current) throws Exception; }

    private static final class Job {
        final String action;
        volatile boolean cancelled;
        private Thread thread;

        Job(String action) { this.action = action; }
        synchronized void begin() { thread = Thread.currentThread(); if (cancelled) thread.interrupt(); }
        synchronized void stop() { cancelled = true; if (thread != null) thread.interrupt(); }
        synchronized void end() { thread = null; }
    }
}
