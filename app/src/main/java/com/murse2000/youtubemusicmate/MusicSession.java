package com.murse2000.youtubemusicmate;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.documentfile.provider.DocumentFile;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

    private MusicSession(Context context) {
        this.context = context;
        engine = new MusicEngine(context);
        preferences = context.getSharedPreferences("music", Context.MODE_PRIVATE);
        String selected = preferences.getString("folder", "");
        folder = selected.isEmpty() ? null : Uri.parse(selected);
        folderName = preferences.getString("folderName", DEFAULT_FOLDER);
    }

    void attach(Consumer<JSONObject> listener) { this.listener = listener; }
    void detach() { listener = null; }
    boolean isBusy() { return job != null; }
    Uri savedUri() { return saved == null ? null : saved.uri(); }
    byte[] cover() { MusicEngine.Track current = track; return current == null ? null : current.cover(); }

    void refresh() {
        if (listener == null) return;
        try {
            JSONObject state = new JSONObject().put("url", url).put("urlChange", urlChange)
                    .put("folder", folderName).put("customFolder", folder != null)
                    .put("message", message).put("tone", tone).put("progress", progress)
                    .put("busy", job == null ? "" : job.action).put("canceling", job != null && job.cancelled);
            if (track != null) {
                String cover = track.cover() == null ? "" : "/cover.jpg?v=" + trackRevision;
                state.put("track", new JSONObject().put("title", track.title()).put("artist", track.artist())
                        .put("album", track.album()).put("duration", track.duration()).put("cover", cover)
                        .put("notice", track.notice()).put("revision", trackRevision));
            }
            if (saved != null) state.put("saved", new JSONObject().put("name", saved.name()).put("summary", saved.summary()));
            listener.accept(state);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    void showMessage(String message) { setStatus(message, "error", -1); }

    void receiveLink(CharSequence text) {
        if (job != null) {
            setStatus("현재 작업이 끝나면 새 링크를 열어 주세요.", "", progress);
            return;
        }
        Matcher matcher = SHARED_URL.matcher(text == null ? "" : text);
        while (matcher.find()) {
            try {
                String source = matcher.group();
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
        if (job != null) return;
        track = null;
        saved = null;
        url = input.trim();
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

    void save(JSONObject data) {
        if (job != null || track == null) return;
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
            Uri destination = folder;
            saved = null;
            start("save", "음원 다운로드 준비 중…", current -> {
                MusicEngine.Saved result = engine.save(edited, destination, (percent, stage) ->
                        main.post(() -> {
                            if (job == current && !current.cancelled) setStatus(stage, "", percent);
                        }));
                AudioLibrary library = AudioLibrary.get(context);
                library.addSaved(result, edited);
                AudioLibrary.Song song = library.find(result.uri());
                if (song != null && !result.timedLyrics().isEmpty()) {
                    new LyricsStore(context).cacheOnline(song.id(), result.timedLyrics());
                }
                return () -> { saved = result; setStatus("", "", -1); };
            });
        } catch (IllegalArgumentException e) {
            showMessage(e.getMessage());
        }
    }

    void cancel() {
        if (job == null) return;
        job.stop();
        setStatus("작업을 취소하는 중…", "", progress);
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
            main.post(() -> { job = null; result.run(); });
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
