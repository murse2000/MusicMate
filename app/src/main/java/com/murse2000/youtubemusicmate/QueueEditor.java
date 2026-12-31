package com.murse2000.youtubemusicmate;

import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

import org.json.JSONObject;

/** Phone queue edits are applied on the service's main thread, alongside Auto and Wear commands. */
@UnstableApi
final class QueueEditor {
    private final Player player;
    private final Function<String, MediaItem> lookup;
    private Undo undo;

    private record Undo(String label, List<String> expected, int anchor, Runnable restore) { }

    QueueEditor(Player player, Function<String, MediaItem> lookup) {
        this.player = player;
        this.lookup = lookup;
    }

    private String idAt(int index) {
        return PlaybackService.songKey(player.getMediaItemAt(index).mediaId);
    }

    private List<String> ids(int start, int end) {
        List<String> result = new ArrayList<>(end - start);
        for (int i = start; i < end; i++) result.add(idAt(i));
        return result;
    }

    private List<MediaItem> items(List<String> ids) {
        List<MediaItem> result = new ArrayList<>(ids.size());
        for (String id : ids) {
            MediaItem item = lookup.apply(id);
            if (item != null) result.add(item);
        }
        return result;
    }

    private void remember(String label, Runnable restore) {
        remember(label, -1, restore);
    }

    private void remember(String label, int anchor, Runnable restore) {
        undo = new Undo(label, ids(0, player.getMediaItemCount()), anchor, restore);
    }

    void timelineChanged() {
        if (undo != null && ((undo.anchor >= 0 && undo.anchor != player.getCurrentMediaItemIndex())
                || !undo.expected.equals(ids(0, player.getMediaItemCount())))) undo = null;
    }

    String undoLabel() { return undo == null ? "" : undo.label; }

    // Explicit reservations follow the same rules as Android Auto's "play next".
    String reserve(List<AudioLibrary.Song> tracks, boolean next) {
        List<String> chosen = new ArrayList<>();
        for (var track : tracks) chosen.add(track.id());
        int count = player.getMediaItemCount();
        int current = player.getCurrentMediaItemIndex();
        boolean shuffle = player.getShuffleModeEnabled();
        boolean one = player.getRepeatMode() == Player.REPEAT_MODE_ONE;
        if (shuffle) player.setShuffleModeEnabled(false);
        if (one) player.setRepeatMode(Player.REPEAT_MODE_OFF);
        if (count == 0 || current < 0) {
            undo = null;
            player.setMediaItems(items(chosen));
            player.prepare();
            player.play();
            return chosen.size() + "곡으로 재생을 시작했습니다.";
        }
        int from = current + 1;
        List<String> before = ids(from, count);
        List<String> after = QueueOrder.place(before, chosen, next);
        boolean changed = !after.equals(before);
        // Leave the active item and the elapsed playback position untouched.
        if (changed) player.replaceMediaItems(from, count, items(after));
        if (changed || shuffle || one) {
            remember("예약", current, () -> {
                if (changed) player.replaceMediaItems(from, player.getMediaItemCount(), items(before));
                if (shuffle) player.setShuffleModeEnabled(true);
                if (one) player.setRepeatMode(Player.REPEAT_MODE_ONE);
            });
        }
        if (player.getPlaybackState() == Player.STATE_IDLE) player.prepare();
        return chosen.size() + (next ? "곡을 다음에 재생합니다." : "곡을 맨 뒤에 예약했습니다.")
                + (shuffle || one ? " 순서대로 재생합니다." : "");
    }

    String edit(String command, JSONObject data) {
        int count = player.getMediaItemCount();
        int current = player.getCurrentMediaItemIndex();
        if (command.equals("queueUndo")) {
            timelineChanged();
            if (undo == null) return "대기열이 바뀌어 되돌릴 수 없습니다.";
            Undo previous = undo;
            undo = null;
            previous.restore.run();
            return "";
        }
        if (command.equals("queueKeepCurrent")) {
            if (count < 2 || current < 0 || current != data.optInt("index", -1)
                    || !idAt(current).equals(data.optString("id"))) return "현재 곡이 바뀌었습니다.";
            List<String> past = ids(0, current);
            List<String> future = ids(current + 1, count);
            if (!future.isEmpty()) player.removeMediaItems(current + 1, count);
            if (!past.isEmpty()) player.removeMediaItems(0, current);
            remember("대기열 정리", () -> {
                if (!future.isEmpty()) player.addMediaItems(items(future));
                if (!past.isEmpty()) player.addMediaItems(0, items(past));
            });
            return "";
        }

        int index = data.optInt("index", -1);
        if (index < 0 || index >= count || !idAt(index).equals(data.optString("id"))) {
            return "대기열이 바뀌었습니다. 곡을 다시 선택해 주세요.";
        }
        switch (command) {
            case "playJump" -> {
                player.seekToDefaultPosition(index);
                if (player.getPlaybackState() == Player.STATE_IDLE) player.prepare();
                player.play();
            }
            case "queueRemove" -> {
                String id = idAt(index);
                player.removeMediaItem(index);
                remember("곡 제거", () -> player.addMediaItems(index, items(Collections.singletonList(id))));
            }
            case "queueMove" -> {
                int to = data.optInt("to", -1);
                if (to < 0 || to >= count || !idAt(to).equals(data.optString("targetId"))) return "대기열이 바뀌었습니다.";
                if (index == to) return "";
                player.moveMediaItem(index, to);
                remember("순서 변경", () -> player.moveMediaItem(to, index));
            }
            default -> { return "지원하지 않는 대기열 작업입니다."; }
        }
        return "";
    }
}
