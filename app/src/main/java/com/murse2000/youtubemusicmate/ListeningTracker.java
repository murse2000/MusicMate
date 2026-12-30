package com.murse2000.youtubemusicmate;

import android.os.Handler;
import android.os.SystemClock;
import androidx.media3.common.Player;

/** One entry per listen. A seek changes position, not the amount of time spent listening. */
final class ListeningTracker {
    private final AudioLibrary library;
    private final Player player;
    private final java.util.function.Consumer<String> onCount;
    private final Handler main;
    private final Runnable checkpoint = this::update;
    private String id = "";
    private long started, runningSince = -1, heard, saved, duration;
    private boolean counted;

    ListeningTracker(AudioLibrary library, Player player, Handler main, java.util.function.Consumer<String> onCount) {
        this.onCount = onCount;
        this.library = library;
        this.player = player;
        this.main = main;
    }

    static long threshold(long duration) {
        return duration > 0 ? Math.min(30_000, duration / 2 + duration % 2) : 30_000;
    }

    void transition(String next, int reason) {
        if (id.equals(next) && reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) return;
        finish(reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && !next.equals(id));
        id = next;
        var song = library.find(id);
        duration = song == null ? 0 : song.duration();
    }

    private void accrue(long now) {
        if (runningSince >= 0) heard += Math.max(0, now - runningSince);
        runningSince = -1;
    }

    void update() {
        main.removeCallbacks(checkpoint);
        if (id.isEmpty()) return;
        long now = SystemClock.elapsedRealtime();
        accrue(now);
        if (player.getDuration() > 0) duration = player.getDuration();
        boolean playing = player.isPlaying();
        if (!playing || heard - saved >= 15000 || (!counted && heard >= threshold(duration))) save(false);
        if (playing) {
            if (started == 0) started = System.currentTimeMillis();
            runningSince = now;
            long delay = counted ? 15000 : Math.min(15000, threshold(duration) - heard);
            main.postDelayed(checkpoint, Math.max(1, delay));
        }
    }

    void checkpoint() {
        update();
        save(false);
    }

    void finish(boolean skipped) {
        main.removeCallbacks(checkpoint);
        accrue(SystemClock.elapsedRealtime());
        save(skipped);
        heard = saved = started = duration = 0;
        counted = false;
        id = "";
    }

    private void save(boolean skipped) {
        if (heard <= 0 || started == 0 || (heard == saved && !skipped)) return;
        boolean qualifies = counted || heard >= threshold(duration);
        library.recordListen(new AudioLibrary.PlayEvent(id, started, heard, qualifies,
                skipped && !qualifies && heard >= 500), qualifies && !counted);
        if (qualifies && !counted) onCount.accept(id);
        counted = qualifies;
        saved = heard;
    }
}
