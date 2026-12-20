package com.murse2000.youtubemusicmate;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 다운로드 대기열. 한 곡씩 처리하며, 앱 화면을 닫아도 전경 서비스와 함께 계속 동작한다.
 * 대기 중인 항목은 저장해 두었다가 프로세스가 다시 시작되면 이어서 처리한다.
 */
final class DownloadQueue {
    enum Status { QUEUED, RUNNING, DONE, FAILED, SKIPPED, CANCELLED }

    interface Listener {
        void onChanged();
    }

    static final class Item {
        final String id = UUID.randomUUID().toString();
        final String url;
        final Uri folder;
        final String playlistGroup;
        final String playlistTitle;
        final boolean single;
        final String titleHint;
        final String editedTitle;
        final String editedArtist;
        final String editedAlbum;
        MusicEngine.Track track;
        volatile Status status = Status.QUEUED;
        volatile int percent = -1;
        volatile String message = "";
        volatile boolean cancelRequested;
        volatile boolean reported;
        MusicEngine.Saved result;

        Item(String url, MusicEngine.Track track, Uri folder, String playlistGroup,
             String playlistTitle, boolean single, String titleHint,
             String editedTitle, String editedArtist, String editedAlbum) {
            this.url = url;
            this.track = track;
            this.folder = folder;
            this.playlistGroup = playlistGroup;
            this.playlistTitle = playlistTitle;
            this.single = single;
            this.titleHint = titleHint;
            this.editedTitle = editedTitle;
            this.editedArtist = editedArtist;
            this.editedAlbum = editedAlbum;
        }

        String displayTitle() {
            if (track != null && !track.title().isEmpty()) return track.title();
            return titleHint == null || titleHint.isEmpty() ? url : titleHint;
        }

        boolean isActive() {
            return status == Status.QUEUED || status == Status.RUNNING;
        }
    }

    private static DownloadQueue instance;

    static synchronized DownloadQueue get(Context context) {
        if (instance == null) instance = new DownloadQueue(context);
        return instance;
    }

    private final Context context;
    private final MusicEngine engine;
    private final SharedPreferences preferences;
    private final ConnectivityManager connectivity;
    private final LinkedList<Item> pending = new LinkedList<>();
    private final Deque<Item> finished = new ArrayDeque<>();
    private final Map<String, List<String>> groupSongs = new HashMap<>();
    private final Map<String, String> groupNames = new HashMap<>();
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network network) { onNetworkChanged(); }
        @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) { onNetworkChanged(); }
        @Override public void onLost(Network network) { onNetworkChanged(); }
    };
    private Item current;
    private Thread worker;
    private boolean paused;
    private boolean wifiOnly;

    private DownloadQueue(Context context) {
        this.context = context.getApplicationContext();
        engine = new MusicEngine(this.context);
        preferences = this.context.getSharedPreferences("download_queue", Context.MODE_PRIVATE);
        paused = preferences.getBoolean("paused", false);
        wifiOnly = preferences.getBoolean("wifiOnly", false);
        connectivity = (ConnectivityManager) this.context.getSystemService(Context.CONNECTIVITY_SERVICE);
        try {
            if (connectivity != null) connectivity.registerDefaultNetworkCallback(networkCallback);
        } catch (RuntimeException ignored) { }
        restore();
        if (!pending.isEmpty()) {
            DownloadService.start(this.context);
            ensureWorker();
        }
    }

    private void onNetworkChanged() {
        ensureWorker();
        notifyChanged();
    }

    private boolean onWifiNetwork() {
        if (connectivity == null) return true;
        try {
            Network active = connectivity.getActiveNetwork();
            NetworkCapabilities caps = active == null ? null : connectivity.getNetworkCapabilities(active);
            if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false;
            boolean wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
            return wifi && !connectivity.isActiveNetworkMetered();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private boolean canRunLocked() {
        return !paused && (!wifiOnly || onWifiNetwork());
    }

    synchronized boolean isPaused() { return paused; }

    synchronized boolean isWifiOnly() { return wifiOnly; }

    // ""이면 실행 가능, "paused" 또는 "wifi"이면 대기 중.
    synchronized String blockState() {
        if (paused) return "paused";
        if (wifiOnly && !onWifiNetwork() && !pending.isEmpty()) return "wifi";
        return "";
    }

    void setPaused(boolean value) {
        synchronized (this) {
            if (paused == value) return;
            paused = value;
            preferences.edit().putBoolean("paused", value).apply();
        }
        if (!value) {
            ensureWorker();
            DownloadService.start(context);
        }
        notifyChanged();
    }

    void setWifiOnly(boolean value) {
        synchronized (this) {
            if (wifiOnly == value) return;
            wifiOnly = value;
            preferences.edit().putBoolean("wifiOnly", value).apply();
        }
        ensureWorker();
        if (value) DownloadService.start(context);
        notifyChanged();
    }

    void addListener(Listener listener) {
        listeners.addIfAbsent(listener);
    }

    void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    private void notifyChanged() {
        for (Listener listener : listeners) listener.onChanged();
    }

    synchronized boolean isIdle() {
        return current == null && pending.isEmpty();
    }

    synchronized List<Item> snapshot() {
        List<Item> all = new ArrayList<>();
        if (current != null) all.add(current);
        all.addAll(pending);
        all.addAll(finished);
        return all;
    }

    synchronized boolean containsUrl(String url) {
        if (current != null && current.url.equals(url)) return true;
        for (Item item : pending) if (item.url.equals(url)) return true;
        return false;
    }

    static Item singleItem(MusicEngine.Track track, Uri folder) {
        return new Item(track.url(), track, folder, null, null, true,
                track.title(), track.title(), track.artist(), track.album());
    }

    static Item batchItem(String url, String title, Uri folder, String group, String playlistTitle) {
        return new Item(url, null, folder, group, playlistTitle, false, title, null, null, null);
    }

    synchronized boolean enqueue(Item item) {
        if (containsUrl(item.url)) return false;
        pending.add(item);
        if (item.playlistGroup != null) {
            groupNames.put(item.playlistGroup, item.playlistTitle);
            groupSongs.computeIfAbsent(item.playlistGroup, key -> new ArrayList<>());
        }
        persistLocked();
        notifyChanged();
        ensureWorker();
        DownloadService.start(context);
        return true;
    }

    synchronized void cancelItem(String id) {
        for (Item item : new ArrayList<>(pending)) {
            if (item.id.equals(id)) {
                pending.remove(item);
                finishItemLocked(item, Status.CANCELLED, "취소됨");
                persistLocked();
                notifyChanged();
                maybeCompleteGroup(item.playlistGroup);
                return;
            }
        }
        if (current != null && current.id.equals(id)) {
            current.cancelRequested = true;
            if (worker != null) worker.interrupt();
        }
    }

    synchronized void cancelAll() {
        for (Item item : new ArrayList<>(pending)) {
            finishItemLocked(item, Status.CANCELLED, "취소됨");
        }
        pending.clear();
        if (current != null) {
            current.cancelRequested = true;
            if (worker != null) worker.interrupt();
        }
        persistLocked();
        notifyChanged();
    }

    synchronized void clearFinished() {
        finished.clear();
        notifyChanged();
    }

    synchronized void movePending(String id, int direction) {
        if (direction == 0) return;
        int index = -1;
        for (int i = 0; i < pending.size(); i++) {
            if (pending.get(i).id.equals(id)) { index = i; break; }
        }
        int target = index + direction;
        if (index < 0 || target < 0 || target >= pending.size()) return;
        Item item = pending.remove(index);
        pending.add(target, item);
        persistLocked();
        notifyChanged();
    }

    synchronized void retryFailed(String id) {
        Item failed = null;
        for (Item item : new ArrayList<>(finished)) {
            if (item.id.equals(id) && item.status == Status.FAILED) { failed = item; break; }
        }
        if (failed == null) return;
        finished.remove(failed);
        if (!containsUrl(failed.url)) {
            String group = failed.playlistGroup != null && groupNames.containsKey(failed.playlistGroup)
                    ? failed.playlistGroup : null;
            Item retry = new Item(failed.url, failed.track, failed.folder, group,
                    group == null ? null : failed.playlistTitle, failed.single, failed.titleHint,
                    failed.editedTitle, failed.editedArtist, failed.editedAlbum);
            pending.add(retry);
            persistLocked();
            ensureWorker();
            DownloadService.start(context);
        }
        notifyChanged();
    }

    private void finishItemLocked(Item item, Status status, String message) {
        item.status = status;
        item.message = message;
        finished.addFirst(item);
        while (finished.size() > 30) finished.removeLast();
    }

    private synchronized void ensureWorker() {
        if (worker != null && worker.isAlive()) return;
        if (!canRunLocked()) return;
        worker = new Thread(this::runLoop, "musicmate-downloads");
        worker.start();
    }

    private void runLoop() {
        while (true) {
            Item item;
            synchronized (this) {
                if (!canRunLocked()) break;
                item = current = pending.pollFirst();
                persistLocked();
            }
            if (item == null) break;
            process(item);
            String group = item.playlistGroup;
            synchronized (this) {
                current = null;
                finishItemLocked(item, item.status, item.message);
                persistLocked();
            }
            notifyChanged();
            maybeCompleteGroup(group);
        }
        synchronized (this) {
            worker = null;
            if (!pending.isEmpty() && canRunLocked()) {
                worker = new Thread(this::runLoop, "musicmate-downloads");
                worker.start();
            }
        }
        notifyChanged();
    }

    private void process(Item item) {
        item.status = Status.RUNNING;
        item.message = "";
        notifyChanged();
        try {
            MusicEngine.checkCancellation();
            MusicEngine.Track track = item.track;
            if (track == null) {
                track = engine.inspect(item.url);
                String title = item.editedTitle != null && !item.editedTitle.isEmpty() ? item.editedTitle : track.title();
                String artist = item.editedArtist != null ? item.editedArtist : track.artist();
                String album = item.editedAlbum != null && !item.editedAlbum.isEmpty() ? item.editedAlbum : track.album();
                if (album.isEmpty() && item.playlistTitle != null) album = item.playlistTitle;
                track = track.withDetails(title, artist, album);
                item.track = track;
            } else if (track == null) {
                track = engine.inspect(item.url);
                if (track.album().isEmpty() && item.playlistTitle != null) {
                    track = track.withDetails(track.title(), track.artist(), item.playlistTitle);
                }
                item.track = track;
            }
            MusicEngine.checkCancellation();
            if (item.cancelRequested) throw new InterruptedException();
            if (engine.existsInDestination(track, item.folder)) {
                item.status = Status.SKIPPED;
                item.message = "이미 있는 곡입니다.";
                return;
            }
            // 진행률 콜백은 곡당 수십 번 온다. 알림/화면 갱신은 단계가 바뀌거나 0.5초마다만 보낸다.
            final long[] lastNotify = {0};
            final String[] lastStage = {""};
            MusicEngine.Saved result = engine.save(track, item.folder, (percent, stage) -> {
                item.percent = percent;
                item.message = stage;
                long now = SystemClock.elapsedRealtime();
                if (!stage.equals(lastStage[0]) || now - lastNotify[0] >= 500) {
                    lastStage[0] = stage;
                    lastNotify[0] = now;
                    notifyChanged();
                }
            });
            if (item.cancelRequested) throw new InterruptedException();
            AudioLibrary library = AudioLibrary.get(context);
            library.addSaved(result, track);
            AudioLibrary.Song song = library.find(result.uri());
            if (song != null) {
                if (!result.timedLyrics().isEmpty()) {
                    new LyricsStore(context).cacheOnline(song.id(), result.timedLyrics());
                }
                if (item.playlistGroup != null) {
                    synchronized (this) {
                        groupSongs.computeIfAbsent(item.playlistGroup, key -> new ArrayList<>()).add(song.id());
                    }
                }
            }
            item.result = result;
            item.percent = 100;
            item.status = Status.DONE;
            item.message = result.summary();
        } catch (InterruptedException e) {
            item.status = Status.CANCELLED;
            item.message = "취소됨";
            Thread.interrupted();
        } catch (Exception e) {
            if (item.cancelRequested) {
                item.status = Status.CANCELLED;
                item.message = "취소됨";
            } else {
                Log.w("YoutubeMusicMate", "Queued download failed", e);
                item.status = Status.FAILED;
                item.message = MusicEngine.describe(e);
            }
        }
        notifyChanged();
    }

    private synchronized void maybeCompleteGroup(String group) {
        if (group == null) return;
        if (current != null && group.equals(current.playlistGroup)) return;
        for (Item item : pending) if (group.equals(item.playlistGroup)) return;
        List<String> songs = groupSongs.remove(group);
        String name = groupNames.remove(group);
        if (songs == null || songs.isEmpty() || name == null) return;
        AudioLibrary.get(context).savePlaylist("", name, new JSONArray(songs));
    }

    private synchronized void persistLocked() {
        JSONArray pendingJson = new JSONArray();
        List<Item> restorable = new ArrayList<>();
        if (current != null) restorable.add(current);
        restorable.addAll(pending);
        for (Item item : restorable) {
            if (item.cancelRequested) continue;
            try {
                JSONObject row = new JSONObject()
                        .put("url", item.url)
                        .put("folder", item.folder == null ? "" : item.folder.toString())
                        .put("group", item.playlistGroup == null ? "" : item.playlistGroup)
                        .put("playlistTitle", item.playlistTitle == null ? "" : item.playlistTitle)
                        .put("single", item.single)
                        .put("titleHint", item.titleHint == null ? "" : item.titleHint)
                        .put("editedTitle", item.editedTitle == null ? "" : item.editedTitle)
                        .put("editedArtist", item.editedArtist == null ? "" : item.editedArtist)
                        .put("editedAlbum", item.editedAlbum == null ? "" : item.editedAlbum)
                        .put("hasTrack", item.track != null);
                pendingJson.put(row);
            } catch (JSONException ignored) {
            }
        }
        preferences.edit().putString("pending", pendingJson.toString()).apply();
    }

    private void restore() {
        try {
            JSONArray data = new JSONArray(preferences.getString("pending", "[]"));
            for (int i = 0; i < data.length(); i++) {
                JSONObject row = data.optJSONObject(i);
                if (row == null) continue;
                String url = row.optString("url", "");
                if (url.isEmpty()) continue;
                String folderText = row.optString("folder", "");
                String group = row.optString("group", "");
                String playlistTitle = row.optString("playlistTitle", "");
                String editedTitle = row.optString("editedTitle", "");
                String editedArtist = row.optString("editedArtist", "");
                String editedAlbum = row.optString("editedAlbum", "");
                Item item = new Item(url, null,
                        folderText.isEmpty() ? null : Uri.parse(folderText),
                        group.isEmpty() ? null : group,
                        playlistTitle.isEmpty() ? null : playlistTitle,
                        row.optBoolean("single"),
                        row.optString("titleHint", ""),
                        editedTitle.isEmpty() ? null : editedTitle,
                        editedArtist.isEmpty() ? null : editedArtist,
                        editedAlbum.isEmpty() ? null : editedAlbum);
                pending.add(item);
                if (item.playlistGroup != null) {
                    groupNames.put(item.playlistGroup, item.playlistTitle);
                    groupSongs.computeIfAbsent(item.playlistGroup, key -> new ArrayList<>());
                }
            }
        } catch (JSONException e) {
            Log.w("YoutubeMusicMate", "Could not restore download queue", e);
        }
    }
}
