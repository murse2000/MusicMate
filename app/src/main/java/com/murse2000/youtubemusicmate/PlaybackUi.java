package com.murse2000.youtubemusicmate;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.media3.common.MediaItem;
import androidx.media3.common.C;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;

import com.google.common.util.concurrent.ListenableFuture;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@UnstableApi
final class PlaybackUi {
    private final Consumer<JSONObject> listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ListenableFuture<MediaController> connection;
    private final Runnable tick = this::refresh;
    private final SharedPreferences history;
    private MediaController player;
    private boolean visible;
    private boolean lyricsVisible;
    private boolean released;
    private MediaItem.RequestMetadata deferredSearch;
    private String deferredId = "";
    private List<AudioLibrary.Song> deferredQueue = Collections.emptyList();
    private JSONArray queue = new JSONArray();
    private String error = "";
    private long loopA = -1;
    private long loopB = -1;
    private String loopTrackId = "";

    PlaybackUi(Context context, Consumer<JSONObject> listener) {
        this.listener = listener;
        history = context.getSharedPreferences("last_playback", Context.MODE_PRIVATE);
        SessionToken token = new SessionToken(context, new ComponentName(context, PlaybackService.class));
        connection = new MediaController.Builder(context, token).setListener(new MediaController.Listener() {
            @Override
            public void onDisconnected(MediaController controller) {
                player = null;
                if (!released) showMessage("재생 연결이 끊겼습니다. 앱을 다시 열어 주세요.");
            }
        }).buildAsync();
        connection.addListener(this::connected, command -> main.post(command));
    }

    private void connected() {
        if (released) return;
        try {
            player = connection.get();
            player.addListener(new Player.Listener() {
                @Override
                public void onEvents(Player source, Player.Events events) {
                    if (events.contains(Player.EVENT_TIMELINE_CHANGED)) updateQueue();
                    refresh();
                }

                @Override
                public void onPlayerError(PlaybackException error) {
                    showMessage("이 MP3를 재생할 수 없습니다. 파일이 이동했거나 접근 권한이 바뀌었는지 확인하세요.");
                }
            });
            updateQueue();
            if (deferredSearch != null) {
                playSearch(deferredSearch);
                deferredSearch = null;
            } else if (!deferredId.isEmpty()) {
                String id = deferredId;
                deferredId = "";
                play(id, deferredQueue);
                deferredQueue = Collections.emptyList();
            }
            refresh();
        } catch (ExecutionException | InterruptedException e) {
            showMessage("재생 서비스에 연결하지 못했습니다.");
        }
    }

    void playFromIntent(android.content.Intent intent) {
        String query = VoiceSettings.shortText(intent.getStringExtra(android.app.SearchManager.QUERY));
        var request = new MediaItem.RequestMetadata.Builder().setSearchQuery(query)
                .setExtras(VoiceSettings.intentHints(intent)).build();
        if (player != null) playSearch(request);
        else if (!released) {
            deferredId = "";
            deferredQueue = Collections.emptyList();
            deferredSearch = request;
        }
    }

    boolean playSearch(String query) {
        if (player == null) return false;
        Bundle extras = new Bundle();
        extras.putBoolean(VoiceSettings.TEST_KEY, true);
        playSearch(new MediaItem.RequestMetadata.Builder().setSearchQuery(query).setExtras(extras).build());
        return true;
    }

    private void playSearch(MediaItem.RequestMetadata metadata) {
        player.setMediaItem(new MediaItem.Builder().setRequestMetadata(metadata).build());
        player.prepare();
        player.play();
    }

    void playRanked(String id, List<AudioLibrary.Song> tracks) {
        if (player == null) {
            showMessage("재생 서비스 연결 후 다시 시도하세요.");
            return;
        }
        player.setShuffleModeEnabled(false);
        play(id, tracks);
    }

    void play(String id, List<AudioLibrary.Song> tracks) {
        int start = -1;
        List<MediaItem> items = new ArrayList<>(tracks.size());
        Bundle options = new Bundle();
        options.putBoolean(PlaybackService.EXPLICIT_QUEUE, true);
        MediaItem.RequestMetadata request = new MediaItem.RequestMetadata.Builder().setExtras(options).build();
        for (AudioLibrary.Song track : tracks) {
            if (track.id().equals(id)) start = items.size();
            items.add(new MediaItem.Builder().setMediaId(track.id()).setRequestMetadata(request).build());
        }
        if (start < 0) return;
        if (player == null) {
            if (!connection.isDone()) {
                deferredSearch = null;
                deferredId = id;
                deferredQueue = tracks;
            } else showMessage("재생 서비스에 연결하지 못했습니다.");
            return;
        }
        error = "";
        player.setMediaItems(items, start, C.TIME_UNSET);
        player.prepare();
        player.play();
        refresh();
    }

    void toggle() {
        if (player == null) return;
        error = "";
        if (player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED) player.pause();
        else {
            if (player.getPlaybackState() == Player.STATE_ENDED) player.seekToDefaultPosition();
            if (player.getPlaybackState() == Player.STATE_IDLE && player.getCurrentMediaItem() != null) player.prepare();
            player.play();
        }
    }

    void step(boolean next) {
        if (player == null) return;
        error = "";
        if (next) player.seekToNextMediaItem();
        else player.seekToPrevious();
    }

    void jump(String id) {
        if (player == null) return;
        for (int index = 0; index < player.getMediaItemCount(); index++) {
            if (id.equals(player.getMediaItemAt(index).mediaId)) {
                player.seekToDefaultPosition(index);
                if (player.getPlaybackState() == Player.STATE_IDLE) player.prepare();
                player.play();
                return;
            }
        }
    }

    void removeFromQueue(int index) {
        if (player != null && index >= 0 && index < player.getMediaItemCount()) player.removeMediaItem(index);
    }

    void moveInQueue(int from, int to) {
        if (player == null) return;
        int count = player.getMediaItemCount();
        if (from < 0 || to < 0 || from >= count || to >= count || from == to) return;
        player.moveMediaItem(from, to);
    }

    void setVolume(double value) { if (player != null) player.setVolume((float) Math.max(0, Math.min(1, value))); }
    void shuffle() { if (player != null) player.setShuffleModeEnabled(!player.getShuffleModeEnabled()); }

    void playNext(String id) {
        if (player == null) return;
        Bundle options = new Bundle();
        options.putBoolean(PlaybackService.EXPLICIT_QUEUE, true);
        MediaItem.RequestMetadata request = new MediaItem.RequestMetadata.Builder().setExtras(options).build();
        MediaItem item = new MediaItem.Builder().setMediaId(id).setRequestMetadata(request).build();
        error = "";
        int count = player.getMediaItemCount();
        int current = player.getCurrentMediaItemIndex();
        if (count == 0 || current == C.INDEX_UNSET) {
            player.addMediaItem(item);
            player.prepare();
            player.play();
        } else {
            player.addMediaItem(Math.min(count, current + 1), item);
            if (player.getPlaybackState() == Player.STATE_IDLE) player.prepare();
        }
        updateQueue();
        refresh();
    }

    void setLoopA() {
        if (player == null) return;
        MediaItem current = player.getCurrentMediaItem();
        if (current == null) return;
        error = "";
        loopTrackId = current.mediaId;
        loopA = Math.max(0, player.getCurrentPosition());
        if (loopB >= 0 && loopB <= loopA) { loopB = -1; PlaybackService.loopActive = false; }
        refresh();
    }

    void setLoopB() {
        if (player == null) return;
        MediaItem current = player.getCurrentMediaItem();
        if (current == null) return;
        if (!current.mediaId.equals(loopTrackId) || loopA < 0) {
            error = "먼저 A 지점을 설정하세요.";
            refresh();
            return;
        }
        long position = Math.max(0, player.getCurrentPosition());
        if (position <= loopA + 500) {
            error = "B 지점은 A 지점보다 0.5초 뒤에 설정하세요.";
            refresh();
            return;
        }
        error = "";
        loopB = position;
        PlaybackService.loopActive = true;
        refresh();
    }

    void clearLoop() {
        PlaybackService.loopActive = false;
        loopA = -1;
        loopB = -1;
        loopTrackId = "";
        refresh();
    }

    void repeat() {
        if (player == null) return;
        player.setRepeatMode(nextRepeatMode(player.getRepeatMode()));
    }

    static int nextRepeatMode(int mode) {
        return switch (mode) {
            case Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL;
            case Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE;
            default -> Player.REPEAT_MODE_OFF;
        };
    }

    void seek(long position) {
        if (player == null || !player.isCurrentMediaItemSeekable() || player.getDuration() <= 0) return;
        player.seekTo(Math.max(0, Math.min(position, player.getDuration())));
    }

    void showMessage(String message) { error = message; refresh(); }

    void setVisible(boolean visible) {
        this.visible = visible;
        refresh();
    }

    void setLyricsVisible(boolean visible) {
        lyricsVisible = visible;
        refresh();
    }

    void refresh() {
        main.removeCallbacks(tick);
        if (released) return;
        try {
            JSONObject data = new JSONObject().put("ready", player != null).put("message", error)
                    .put("lastId", history.getString("id", "")).put("queue", queue);
            if (player != null) {
                MediaItem current = player.getCurrentMediaItem();
                if (current != null) {
                    data.put("id", current.mediaId);
                    if (!current.mediaId.equals(loopTrackId)) {
                        loopA = -1;
                        loopB = -1;
                        PlaybackService.loopActive = false;
                        loopTrackId = "";
                    }
                }
                boolean playing = player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED;
                long position = Math.max(0, player.getCurrentPosition());
                if (playing && loopA >= 0 && loopB > loopA && position >= loopB) {
                    player.seekTo(loopA);
                    position = loopA;
                }
                int nextIndex = player.getNextMediaItemIndex();
                if (nextIndex >= 0 && nextIndex < player.getMediaItemCount()) {
                    data.put("nextId", player.getMediaItemAt(nextIndex).mediaId);
                }
                data.put("currentIndex", player.getCurrentMediaItemIndex());
                data.put("playing", playing)
                        .put("position", position)
                        .put("duration", Math.max(0, player.getDuration()))
                        .put("seekable", player.isCurrentMediaItemSeekable())
                        .put("previous", player.hasPreviousMediaItem() || player.isCurrentMediaItemSeekable())
                        .put("next", player.hasNextMediaItem()).put("volume", player.getVolume())
                        .put("shuffle", player.getShuffleModeEnabled()).put("repeat", player.getRepeatMode())
                        .put("loopA", loopA).put("loopB", loopB);
                boolean hasLoop = loopA >= 0 && loopB > loopA;
                if (visible && player.isPlaying()) main.postDelayed(tick, (lyricsVisible || hasLoop) ? 160 : 650);
            }
            listener.accept(data);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private void updateQueue() {
        JSONArray order = new JSONArray();
        for (int index = 0; index < player.getMediaItemCount(); index++) order.put(player.getMediaItemAt(index).mediaId);
        queue = order;
    }

    void close() {
        released = true;
        PlaybackService.loopActive = false;
        main.removeCallbacks(tick);
        MediaController.releaseFuture(connection);
    }
}
