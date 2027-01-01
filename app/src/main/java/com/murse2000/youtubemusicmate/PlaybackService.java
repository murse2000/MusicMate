package com.murse2000.youtubemusicmate;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.media.audiofx.Equalizer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.ForwardingPlayer;
import androidx.media3.common.HeartRating;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.common.Rating;
import androidx.media3.common.Timeline;
import androidx.media3.common.ThumbRating;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.CommandButton;
import androidx.media3.session.DefaultMediaNotificationProvider;
import androidx.media3.session.LibraryResult;
import androidx.media3.session.MediaLibraryService;
import androidx.media3.session.MediaConstants;
import androidx.media3.session.MediaSession;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionError;
import androidx.media3.session.SessionResult;

import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

@UnstableApi
public final class PlaybackService extends MediaLibraryService {
    static final String SHOW_PLAYLIST = "com.murse2000.youtubemusicmate.SHOW_PLAYLIST";
    static final String EXPLICIT_QUEUE = "com.murse2000.youtubemusicmate.EXPLICIT_QUEUE";
    private static final String ROOT = "musicmate-root";
    private static final String ALL = "musicmate-playlist";
    private static final String FAVORITES = "favorites";
    private static final String COLLECTION = "playlists";
    private static final String EXPLORE = "explore";
    private static final String RECENT = "recent";
    private static final String RECENT_PLAYED = "recentPlayed";
    private static final String TOP_PLAYED = "topPlayed";
    private static final String SMART = "smart";
    private static final String SMART_PREFIX = "smart:";
    private static final String[][] SMART_LISTS = {
            {SMART_PREFIX + "no_lyrics", "가사 없는 곡"},
            {SMART_PREFIX + "needs_encode", "음질·음량 설정이 다른 곡"},
            {SMART_PREFIX + "recent_added", "최근 7일 추가"},
            {SMART_PREFIX + "never_played", "한 번도 안 들은 곡"},
            {SMART_PREFIX + "played_10plus", "10회 이상 재생"},
    };
    private static final String ARTISTS = "artists";
    private static final String ALBUMS = "albums";
    private static final String LIST_PREFIX = "playlist:";
    private static final String ARTIST_PREFIX = "artist:";
    private static final String ALBUM_PREFIX = "album:";
    private static final MediaItem ROOT_ITEM = folder(ROOT, "YoutubeMusicMate", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED);
    private static final MediaItem ALL_ITEM = folder(ALL, "전체 곡", MediaMetadata.MEDIA_TYPE_PLAYLIST);
    private static final MediaItem FAVORITES_ITEM = folder(FAVORITES, "즐겨찾기", MediaMetadata.MEDIA_TYPE_PLAYLIST);
    private static final MediaItem COLLECTION_ITEM = folder(COLLECTION, "플레이리스트", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS);
    private static final MediaItem EXPLORE_ITEM = folder(EXPLORE, "둘러보기", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED);
    private static final MediaItem RECENT_ITEM = folder(RECENT, "최근 추가한 곡", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED);
    private static final MediaItem RECENT_PLAYED_ITEM = folder(RECENT_PLAYED, "최근 재생", MediaMetadata.MEDIA_TYPE_PLAYLIST);
    private static final MediaItem TOP_PLAYED_ITEM = folder(TOP_PLAYED, "자주 듣는 곡", MediaMetadata.MEDIA_TYPE_PLAYLIST);
    private static final MediaItem SMART_ITEM = folder(SMART, "스마트 목록", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED);
    private static final MediaItem ARTISTS_ITEM = folder(ARTISTS, "가수별", MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS);
    private static final MediaItem ALBUMS_ITEM = folder(ALBUMS, "앨범별", MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS);
    private static final List<MediaItem> ROOT_CHILDREN = Arrays.asList(ALL_ITEM, FAVORITES_ITEM, COLLECTION_ITEM, EXPLORE_ITEM);
    private static final List<MediaItem> EXPLORE_CHILDREN = Arrays.asList(
            folder(KoreaChart.SCOPE, "한국 TOP 100 · 보관함", MediaMetadata.MEDIA_TYPE_PLAYLIST),
            folder(DriveMode.MIX,"드라이브 믹스",MediaMetadata.MEDIA_TYPE_PLAYLIST),
            folder(DriveMode.AM,"출근길",MediaMetadata.MEDIA_TYPE_PLAYLIST),
            folder(DriveMode.PM,"퇴근길",MediaMetadata.MEDIA_TYPE_PLAYLIST),
            RECENT_ITEM, RECENT_PLAYED_ITEM, TOP_PLAYED_ITEM,
            SMART_ITEM, ARTISTS_ITEM, ALBUMS_ITEM);
    private static final SessionCommand ADD_FAVORITE = new SessionCommand("musicmate.addFavorite", Bundle.EMPTY);
    private static final SessionCommand REMOVE_FAVORITE = new SessionCommand("musicmate.removeFavorite", Bundle.EMPTY);
    private static final CommandButton ADD_FAVORITE_BUTTON = new CommandButton.Builder(CommandButton.ICON_HEART_UNFILLED)
            .setDisplayName("즐겨찾기에 추가").setSessionCommand(ADD_FAVORITE)
            .setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW).build();
    private static final CommandButton REMOVE_FAVORITE_BUTTON = new CommandButton.Builder(CommandButton.ICON_HEART_FILLED)
            .setDisplayName("즐겨찾기 해제").setSessionCommand(REMOVE_FAVORITE)
            .setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW).build();
    private static final String CAR_PLAYLIST = "차에서 담은 곡";
    private static final SessionCommand ADD_TO_CAR_PLAYLIST = new SessionCommand("musicmate.addToCarPlaylist", Bundle.EMPTY);
    private static final CommandButton ADD_TO_CAR_BUTTON = new CommandButton.Builder(CommandButton.ICON_BOOKMARK_UNFILLED)
            .setDisplayName("차에서 담은 곡에 추가").setSessionCommand(ADD_TO_CAR_PLAYLIST)
            .setSlots(CommandButton.SLOT_OVERFLOW).build();

    private static final CommandButton SAVED_TO_CAR_BUTTON = new CommandButton.Builder(CommandButton.ICON_BOOKMARK_FILLED)
            .setDisplayName("차에서 담은 곡에 저장됨").setSessionCommand(ADD_TO_CAR_PLAYLIST)
            .setSlots(CommandButton.SLOT_OVERFLOW).build();
    private static final SessionCommand SHUFFLE = new SessionCommand("musicmate.shuffle", Bundle.EMPTY);
    private static final SessionCommand REPEAT = new SessionCommand("musicmate.repeat", Bundle.EMPTY);

    private static CommandButton modeButton(int icon, String label, SessionCommand command) {
        return new CommandButton.Builder(icon).setDisplayName(label).setSessionCommand(command)
                .setSlots(CommandButton.SLOT_OVERFLOW).build();
    }

    private AudioLibrary library;
    private CarSearch search;
    private MediaLibrarySession session;
    private ExoPlayer player;
    private SharedPreferences lastPlayback;
    private List<CommandButton> playbackButtons = Collections.emptyList();
    private ListeningTracker listening;
    private Set<String> browsedGroups = Collections.emptySet();
    private final Runnable mixListener = this::mixChanged;
    private final Runnable chartListener = this::chartChanged;
    private final Runnable libraryListener = this::libraryChanged;
    private final Runnable statsListener = this::statsChanged;
    private final SharedPreferences.OnSharedPreferenceChangeListener themeListener = (prefs, key) -> {
        if ("bgEffect".equals(key) || "aaTheme".equals(key)) refreshArtwork();
        else if ("equalizerPreset".equals(key)) applyEqualizer();
    };
    // 현재 재생 중인(일시정지 포함) 곡 id. 이 곡은 파일을 다시 쓰는 태그 수정/가사 적용을 피한다.
    private static volatile String activeSongId = "";
    private static volatile PlaybackService activeInstance;
    private QueueEditor queueEditor;

    static String queueUndoLabel() {
        PlaybackService service = activeInstance;
        return service == null ? "" : service.queueEditor.undoLabel();
    }

    static String editQueue(String command, JSONObject data) {
        PlaybackService service = activeInstance;
        if (service == null) return "재생 서비스 연결 후 다시 시도하세요.";
        if (!command.equals("queueNext") && !command.equals("queueLast")) {
            return service.queueEditor.edit(command, data);
        }
        JSONArray ids = data.optJSONArray("ids");
        if (ids == null) ids = new JSONArray().put(data.optString("id"));
        var chosen = service.library.selectedSongs(ids);
        if (chosen.isEmpty()) return "예약할 곡을 찾지 못했습니다.";
        // A cold start has an empty player even when the phone has a saved queue.
        // Restore paused so a reservation neither overwrites it nor starts audio.
        if (service.player.getMediaItemCount() == 0) service.restoreForReservation();
        return service.queueEditor.reserve(chosen, command.equals("queueNext"));
    }

    private static volatile String pendingWearCommand = "";
    private static volatile long pendingWearCommandAt = 0;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable wearPublish = this::pushWearState;
    private static final long SLEEP_FADE_MS = 15_000L;
    private final Runnable sleepTick = this::onSleepTick;
    private volatile long sleepEndsAt;
    private volatile long sleepEndsAtWall;
    private volatile int sleepMinutes;
    private float sleepBaseVolume = 1f;
    private float lastSleepVolume = -1f;
    private boolean sleepFading;
    private volatile boolean sleepStopAfterSong;
    private Equalizer equalizer;
    private boolean equalizerFailed;
    private int audioSessionId;
    private final Runnable widgetUpdate = this::publishWidgetState;

    static CarSearch.PlaybackPlan previewSearch(String query) {
        PlaybackService service = activeInstance;
        return service == null ? null : service.search.plan(query, null);
    }

    static boolean testControl(String query, CarSearch.PlaybackPlan plan) {
        var service = activeInstance;
        if (service == null || !service.applyVoiceControl(plan)) return false;
        VoiceSettings.record(service, service.getPackageName(), service.projected, "휴대폰 테스트", query, null, plan);
        return true;
    }

    private boolean applyVoiceControl(CarSearch.PlaybackPlan plan) {
        MediaItem current = player.getCurrentMediaItem();
        if (current == null) return false;
        switch (plan.action()) {
            case FAVORITE -> {
                if (!library.setFavorite(songKey(current.mediaId), true)) return false;
                updatePlaybackButtons();
            }
            case TIMER -> startSleepTimer(plan.minutes());
            case NEXT -> {
                int next = player.getCurrentMediaItemIndex() + 1;
                var song = plan.songs().get(0);
                player.setShuffleModeEnabled(false);
                if (player.getRepeatMode() == Player.REPEAT_MODE_ONE) player.setRepeatMode(Player.REPEAT_MODE_OFF);
                for (int i = next; i < player.getMediaItemCount(); i++) {
                    if (songKey(player.getMediaItemAt(i).mediaId).equals(song.id())) {
                        if (i != next) player.moveMediaItem(i, next);
                        return true;
                    }
                }
                player.addMediaItem(next, item(song, true, song.id()));
            }
            default -> { return false; }
        }
        return true;
    }

    static void checkpointListen() {
        var service = activeInstance;
        if (service != null && service.listening != null) service.listening.checkpoint();
    }

    static String currentSongId() { return activeSongId; }

    static boolean setSleepAfterSong() {
        PlaybackService service = activeInstance;
        if (service == null || service.player == null) return false;
        service.mainHandler.post(service::startStopAfterSong);
        return true;
    }

    static boolean externalCommand(Context context, String cmd) {
        PlaybackService service = activeInstance;
        if (service == null || service.player == null) return false;
        service.mainHandler.post(() -> {
            try {
                service.runWearCommand(new JSONObject().put("cmd", cmd).toString());
            } catch (JSONException ignored) { }
        });
        return true;
    }

    static void requestWearStateFromWatch(Context context) {
        PlaybackService service = activeInstance;
        if (service != null) service.mainHandler.post(service::pushWearState);
        else WearBridge.publishUnavailable(context);
    }

    static boolean setSleepTimer(int minutes) {
        PlaybackService service = activeInstance;
        if (service == null || service.player == null) return false;
        service.mainHandler.post(() -> service.startSleepTimer(minutes));
        return true;
    }

    static void cancelSleepTimer() {
        PlaybackService service = activeInstance;
        if (service != null && service.player != null) service.mainHandler.post(service::stopSleepTimer);
    }

    static JSONObject sleepInfo() {
        try {
            PlaybackService service = activeInstance;
            JSONObject info = new JSONObject();
            if (service == null || (service.sleepEndsAt <= 0 && !service.sleepStopAfterSong)) {
                return info.put("active", false).put("minutes", 0).put("remainingMs", 0)
                        .put("endsAt", 0).put("stopAfterSong", false);
            }
            if (service.sleepStopAfterSong) {
                return info.put("active", true).put("minutes", 0).put("remainingMs", 0)
                        .put("endsAt", 0).put("stopAfterSong", true);
            }
            long remaining = Math.max(0, service.sleepEndsAt - android.os.SystemClock.elapsedRealtime());
            return info.put("active", remaining > 0).put("minutes", service.sleepMinutes)
                    .put("remainingMs", remaining).put("endsAt", service.sleepEndsAtWall)
                    .put("stopAfterSong", false);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    static void commandFromWatch(Context context, String raw) {
        PlaybackService service = activeInstance;
        if (service != null && service.player != null) {
            service.mainHandler.post(() -> service.runWearCommand(raw));
            return;
        }
        // 서비스가 아직 없으면(워치가 폰 앱을 막 깨운 경우 등) 잠시 보관했다가 onCreate에서 실행한다.
        if (raw != null && !raw.isEmpty()) {
            pendingWearCommand = raw;
            pendingWearCommandAt = android.os.SystemClock.elapsedRealtime();
        }
        WearBridge.publishUnavailable(context);
    }
    @Override
    public void onCreate() {
        super.onCreate();
        setMediaNotificationProvider(new DefaultMediaNotificationProvider.Builder(this).build());
        library = AudioLibrary.get(this);
        drive=new DriveMode(this,library);
        search = new CarSearch(library,drive);
        lastPlayback = getSharedPreferences("last_playback", MODE_PRIVATE);
        AudioAttributes audio = new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build();
        player = new ExoPlayer.Builder(this,new Spectrum(this)).setAudioAttributes(audio, true)
                .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_LOCAL).build();
        queueEditor = new QueueEditor(player, id -> {
            var song = library.find(id);
            return song == null ? null : item(song, true, song.id());
        });
        player.setShuffleModeEnabled(lastPlayback.getBoolean("shuffle", false));
        player.setRepeatMode(lastPlayback.getInt("repeat", Player.REPEAT_MODE_OFF));
        player.setVolume(lastPlayback.getFloat("volume", 1f));
        try {
            AudioManager audioManager = getSystemService(AudioManager.class);
            if (audioManager != null) {
                int sessionId = audioManager.generateAudioSessionId();
                if (sessionId > 0) {
                    audioSessionId = sessionId;
                    player.setAudioSessionId(sessionId);
                }
            }
        } catch (RuntimeException ignored) { }
        configureStudio();
        getSystemService(AudioManager.class).registerAudioDeviceCallback(routes,mainHandler);
        mainHandler.post(blend);
        listening = new ListeningTracker(library, player, mainHandler, id -> {
            if (drive.active() && !waitingForDrive && drivingPlayback) drive.credit(id);
        });
        player.addListener(new Player.Listener() {
            private boolean playlistChanged;

            @Override
            public void onPlayerError(androidx.media3.common.PlaybackException error) {
                VoiceSettings.diagnostic(PlaybackService.this, getPackageName(), projected, "재생 오류", error.getErrorCodeName());
            }

            @Override
            public void onTimelineChanged(Timeline timeline, int reason) {
                // A move, removal or reservation does not necessarily change the current song.
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) playlistChanged = true;
            }

            @Override
            public void onMediaItemTransition(MediaItem mediaItem, int reason) {
                listening.transition(mediaItem == null ? "" : songKey(mediaItem.mediaId), reason);
                if (sleepStopAfterSong && (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
                        || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)) {
                    sleepStopAfterSong = false;
                    if (player.getPlayWhenReady()) player.pause();
                    notifySleepChanged();
                    scheduleWearPublish();
                }
            }

            @Override
            public void onEvents(Player source, Player.Events events) {
                if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                    queueEditor.timelineChanged();
                }
                if (incoming != null && handoffAt==0 && (!player.isPlaying() || events.containsAny(
                        Player.EVENT_POSITION_DISCONTINUITY,Player.EVENT_TIMELINE_CHANGED,
                        Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED))) endBlend();
                if (player.getShuffleModeEnabled() && studio.optBoolean("smart",true) &&
                        (events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED) ||
                        (events.contains(Player.EVENT_TIMELINE_CHANGED) && (orderSize != player.getMediaItemCount() ||
                            (player.getMediaItemCount()>0 && !orderKey.equals(player.getMediaItemAt(0).mediaId))))))
                    smartOrder();
                updateCurrentSong();
                if(!waitingForDrive && drive.active() && events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_IS_PLAYING_CHANGED,Player.EVENT_POSITION_DISCONTINUITY,Player.EVENT_TIMELINE_CHANGED)) {
                    if(player.isPlaying() && player.getCurrentMediaItem()!=null) {
                        drivingPlayback=true;
                    }
                    saveDrive();
                }
                boolean transition = events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION);
                if (playlistChanged || transition) {
                    playlistChanged = false;
                    if (player.getMediaItemCount() == 0) {
                        lastPlayback.edit().remove("queue").remove("id").remove("position").remove("occurrence").apply();
                    } else rememberPosition(true);
                } else if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_POSITION_DISCONTINUITY)) {
                    rememberPosition(false);
                }
                if (transition || events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED,
                        Player.EVENT_TIMELINE_CHANGED)) listening.update();
                if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_REPEAT_MODE_CHANGED,
                        Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) {
                    updatePlaybackButtons();
                }
                if (sleepStopAfterSong && player.getPlaybackState() == Player.STATE_ENDED) {
                    sleepStopAfterSong = false;
                    notifySleepChanged();
                }
                if (events.containsAny(Player.EVENT_VOLUME_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED,
                        Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) {
                    boolean fadeVolume = incoming != null || sleepEndsAt > 0 && lastSleepVolume >= 0f
                            && Math.abs(player.getVolume() - lastSleepVolume) < 0.001f;
                    SharedPreferences.Editor editor = lastPlayback.edit()
                            .putBoolean("shuffle", player.getShuffleModeEnabled()).putInt("repeat", player.getRepeatMode());
                    if (events.contains(Player.EVENT_VOLUME_CHANGED) && !fadeVolume) {
                        if (sleepEndsAt > 0) sleepBaseVolume = player.getVolume();
                        editor.putFloat("volume", player.getVolume());
                    }
                    editor.apply();
                }
                scheduleWearPublish();
                scheduleWidgetUpdate();
            }
        });
        Intent openPlayer = new Intent(this, MainActivity.class).setAction(SHOW_PLAYLIST);
        PendingIntent sessionActivity = PendingIntent.getActivity(this, 0, openPlayer, PendingIntent.FLAG_IMMUTABLE);
        Player mediaPlayer = new ForwardingPlayer(player) {
            // A voice control returns the exact live queue to Media3. Do not restart or seek it.
            @Override public void setMediaItems(List<MediaItem> items, int index, long position) {
                if (!items.isEmpty() && index == player.getCurrentMediaItemIndex() &&
                        items.size() == player.getMediaItemCount() && items.get(0) == player.getMediaItemAt(0)) {
                    boolean same = true;
                    for (int i = 1; i < items.size(); i++) same &= items.get(i) == player.getMediaItemAt(i);
                    if (same) return;
                }
                super.setMediaItems(items, index, position);
            }

            @Override public MediaMetadata getMediaMetadata() {
                MediaMetadata metadata = super.getMediaMetadata();
                MediaItem playing=player.getCurrentMediaItem();
                if(playing!=null) {
                    String id=songKey(playing.mediaId);
                    AudioLibrary.Song current=library.find(id);
                    if(current!=null) metadata=metadata.buildUpon()
                            .setUserRating(new androidx.media3.common.HeartRating(library.isFavorite(id)))
                            .setArtworkUri(PlaybackArtworkProvider.uri(PlaybackService.this,current)).build();
                }
                if (metadata.artworkUri == null || metadata.artworkData == null) return metadata;
                return metadata.buildUpon().setArtworkData(null, null).build();
            }
        };
        session = new MediaLibrarySession.Builder(this, mediaPlayer, new BrowserCallback())
                .setSessionActivity(sessionActivity)
                .build();
        library.weather.observe(mixListener);
        library.weather.refresh(false);
        library.chart.addListener(chartListener);
        library.addListener(libraryListener);
        library.addStatsListener(statsListener);
        getSharedPreferences("music", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(themeListener);
        updateBrowseGroups();
        activeInstance = this;
        connection=new androidx.car.app.connection.CarConnection(this).getType();
        connection.observeForever(projection);
        mainHandler.post(driveTick);
        String pending = pendingWearCommand;
        long pendingAge = android.os.SystemClock.elapsedRealtime() - pendingWearCommandAt;
        pendingWearCommand = "";
        if (!pending.isEmpty() && pendingAge < 60_000) {
            mainHandler.post(() -> runWearCommand(pending));
        }
        scheduleWearPublish();
    }

    private void startSleepTimer(int minutes) {
        if (player == null) return;
        stopSleepTimerInternal();
        sleepMinutes = Math.max(1, minutes);
        sleepEndsAt = android.os.SystemClock.elapsedRealtime() + sleepMinutes * 60_000L;
        sleepEndsAtWall = System.currentTimeMillis() + sleepMinutes * 60_000L;
        sleepBaseVolume = player.getVolume();
        lastSleepVolume = -1f;
        sleepFading = false;
        mainHandler.removeCallbacks(sleepTick);
        mainHandler.post(sleepTick);
        notifySleepChanged();
    }

    private void stopSleepTimerInternal() {
        mainHandler.removeCallbacks(sleepTick);
        if (sleepFading && player != null && lastSleepVolume >= 0f) {
            lastSleepVolume = -1f;
            player.setVolume(sleepBaseVolume);
        }
        sleepEndsAt = 0;
        sleepEndsAtWall = 0;
        sleepMinutes = 0;
        sleepFading = false;
        lastSleepVolume = -1f;
        sleepStopAfterSong = false;
    }

    private void startStopAfterSong() {
        if (player == null) return;
        stopSleepTimerInternal();
        sleepStopAfterSong = true;
        notifySleepChanged();
    }

    private void stopSleepTimer() {
        stopSleepTimerInternal();
        notifySleepChanged();
    }

    private void onSleepTick() {
        if (sleepEndsAt <= 0) return;
        if (player == null) {
            sleepEndsAt = 0;
            sleepEndsAtWall = 0;
            sleepMinutes = 0;
            return;
        }
        long remaining = sleepEndsAt - android.os.SystemClock.elapsedRealtime();
        if (remaining <= 0) {
            if (sleepFading && lastSleepVolume >= 0f) {
                lastSleepVolume = -1f;
                player.setVolume(sleepBaseVolume);
            }
            if (player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED) player.pause();
            sleepEndsAt = 0;
            sleepEndsAtWall = 0;
            sleepMinutes = 0;
            sleepFading = false;
            lastSleepVolume = -1f;
            notifySleepChanged();
            scheduleWearPublish();
            return;
        }
        if (remaining <= SLEEP_FADE_MS) {
            float factor = Math.max(0f, Math.min(1f, remaining / (float) SLEEP_FADE_MS));
            float target = sleepBaseVolume * factor;
            sleepFading = true;
            lastSleepVolume = target;
            player.setVolume(target);
        }
        mainHandler.postDelayed(sleepTick, 500);
    }

    private void notifySleepChanged() {
        MusicSession.get(getApplicationContext()).refresh();
    }

    private DriveMode drive;
    private boolean projected,drivingPlayback,waitingForDrive;
    private androidx.lifecycle.LiveData<Integer> connection;
    private final androidx.lifecycle.Observer<Integer> projection=value->{
        projected=value!=null && value==androidx.car.app.connection.CarConnection.CONNECTION_TYPE_PROJECTION;
        if (projected) { library.chart.refreshSaved(); library.weather.refresh(false); }
        updateDrive();
    };

    private final Runnable driveTick=new Runnable() {
        @Override public void run() {
            if(!waitingForDrive && drive.active() && player.isPlaying() && player.getCurrentMediaItem()!=null) {
                if(!drivingPlayback) {
                    drivingPlayback=true;
                    saveDrive();
                } else drive.history().edit().putLong("position",player.getCurrentPosition()).apply();
            }
            mainHandler.postDelayed(this,5000);
        }
    };

    private void saveDrive() {
        if(waitingForDrive || !drive.active() || !drivingPlayback || player.getCurrentMediaItem()==null) return;
        savePosition(drive.history(), true);
    }

    private final Runnable startDrive=this::startDrivePlayback;
    private void startDrivePlayback() {
        waitingForDrive=false;
        if(!drive.active() || !drive.config.optBoolean("auto")) return;
        String scope=DriveMode.scheduled(drive.config,java.util.Calendar.getInstance());
        boolean resume=DriveMode.RESUME.equals(scope);
        var tracks = resume ? savedTracks(drive.history()) : drive.list(scope);
        if(tracks.isEmpty() && resume) tracks=drive.mix();
        if(tracks.isEmpty()) return;
        int index = resume ? savedIndex(tracks, drive.history()) : -1;
        long position=index<0?0:drive.history().getLong("position",0);
        player.setMediaItems(items(tracks,true,""),Math.max(0,index),position);
        player.prepare();
        player.play();
    }

    private void updateDrive() {
        String next=profile.optBoolean("vehicle")?output:projected?DriveMode.AUTO:"";
        JSONObject settings=studio.optJSONObject(next.isEmpty()?DriveMode.AUTO:next);
        if(settings==null) settings=new JSONObject();
        boolean changed=!drive.key.equals(next);
        if(changed) {
            mainHandler.removeCallbacks(startDrive);
            saveDrive();
            if(drive.active() && !waitingForDrive && drive.config.optBoolean("stop",true)) {
                endBlend();
                player.pause();
            }
            drivingPlayback=false;
        }
        boolean listsChanged=changed || !settings.toString().equals(drive.config.toString());
        drive.select(next,settings);
        if(listsChanged && session!=null) {
            session.notifyChildrenChanged(EXPLORE, exploreItems().size(), null);
            for(String id:Arrays.asList(DriveMode.AM,DriveMode.PM,DriveMode.MIX))
                session.notifyChildrenChanged(id,drive.list(id).size(),null);
        }
        boolean pause=drive.active() && settings.optBoolean("pauseGuidance");
        int content=pause?C.AUDIO_CONTENT_TYPE_SPEECH:C.AUDIO_CONTENT_TYPE_MUSIC;
        if(player.getAudioAttributes().contentType!=content) {
            endBlend();
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                    .setContentType(content).build(),true);
        }
        if(changed) {
            waitingForDrive=drive.active() && settings.optBoolean("auto");
            if(waitingForDrive) mainHandler.postDelayed(startDrive,900);
        }
    }

    static boolean loopActive;
    private JSONObject studio = new JSONObject(), profile = new JSONObject();
    private int orderSize = -1;
    private String orderKey = "";
    private String output = "";
    private final android.media.AudioDeviceCallback routes = new android.media.AudioDeviceCallback() {
        @Override public void onAudioDevicesAdded(android.media.AudioDeviceInfo[] devices) { configureStudio(); }
        @Override public void onAudioDevicesRemoved(android.media.AudioDeviceInfo[] devices) { configureStudio(); }
    };

    static void reloadStudio() {
        PlaybackService service = activeInstance;
        if(service != null) service.configureStudio();
    }

    private void configureStudio() {
        if(player == null) return;
        endBlend();
        boolean wasSmart=studio.optBoolean("smart",true);
        studio = Studio.read(this);
        output = Studio.output(this);
        profile = studio.optJSONObject(output);
        if(profile == null) profile = new JSONObject();
        updateDrive();
        player.setPlaybackSpeed((float)Math.max(.5,Math.min(2,studio.optDouble("speed",1))));
        player.setSkipSilenceEnabled(studio.optBoolean("silence"));
        applyEqualizer();
        if(wasSmart!=studio.optBoolean("smart",true)) {
            if(wasSmart) player.setShuffleOrder(new androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder(player.getMediaItemCount()));
            else if(player.getShuffleModeEnabled()) smartOrder();
        }
    }

    private void smartOrder() {
        int count = player.getMediaItemCount();
        orderSize = count;
        orderKey = count==0?"":player.getMediaItemAt(0).mediaId;
        if(count < 2) return;
        java.util.LinkedList<Integer> pool = new java.util.LinkedList<>();
        String[] artist = new String[count];
        long[] recent = new long[count];
        int[] order = new int[count];
        order[0] = Math.max(0,player.getCurrentMediaItemIndex());
        for(int i=0;i<count;i++) {
            AudioLibrary.Song song = library.find(songKey(player.getMediaItemAt(i).mediaId));
            artist[i] = song == null ? "" : song.artist();
            recent[i] = song == null ? 0 : song.lastPlayedAt();
            if(i!=order[0]) pool.add(i);
        }
        java.util.Collections.shuffle(pool);
        long cutoff = System.currentTimeMillis()-86400000L;
        pool.sort(java.util.Comparator.comparingInt(i -> recent[i]>cutoff ? 1 : 0));
        for(int i=1;i<count;i++) {
            var candidates=pool.iterator();
            int chosen=-1;
            for(int tries=0;tries<64 && candidates.hasNext();tries++) {
                int candidate=candidates.next();
                if(!artist[order[i-1]].equals(artist[candidate])) {
                    chosen=candidate;
                    candidates.remove();
                    break;
                }
            }
            order[i]=chosen<0?pool.removeFirst():chosen;
        }
        player.setShuffleOrder(new androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder(order,System.nanoTime()));
    }

    private ExoPlayer incoming;
    private float baseVolume;
    private long handoffAt;
    private long readyAt;
    private int target;
    private void endBlend() {
        if(incoming == null) return;
        ExoPlayer old = incoming;
        incoming = null;
        handoffAt=readyAt=0;
        old.release();
        player.setVolume(baseVolume);
    }

    private final Runnable blend = new Runnable() {
        @Override public void run() {
            if(handoffAt!=0) {
                long now=android.os.SystemClock.elapsedRealtime();
                if(!player.getPlayWhenReady() || player.getCurrentMediaItemIndex()!=target ||
                        now-handoffAt>1200 || !incoming.isPlaying() || player.getPlaybackSuppressionReason()!=Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
                    endBlend();
                } else if(player.isPlaying()) {
                    if(readyAt==0) readyAt=now;
                    float part=Math.min(1,(now-readyAt)/160f);
                    player.setVolume(baseVolume*part);
                    incoming.setVolume(baseVolume*(1-part));
                    if(part>=1) endBlend();
                }
                mainHandler.postDelayed(this,20);
                return;
            }
            int seconds = Math.min(12,studio.optInt("fade"));
            long left = player.getDuration()-player.getCurrentPosition();
            int next = player.getNextMediaItemIndex();
            if(seconds<=0 || !player.isPlaying() || sleepStopAfterSong || sleepEndsAt>0 || loopActive ||
                    next<0 || next==player.getCurrentMediaItemIndex() || left<=0 ||
                    player.getDuration()<=seconds*1000L || left>seconds*1000L) {
                endBlend();
            } else if(incoming==null && left>350) {
                target=next;
                baseVolume=player.getVolume();
                incoming=new ExoPlayer.Builder(PlaybackService.this)
                        .setAudioAttributes(player.getAudioAttributes(),false).setHandleAudioBecomingNoisy(true).build();
                incoming.setSkipSilenceEnabled(player.getSkipSilenceEnabled());
                if(audioSessionId>0) incoming.setAudioSessionId(audioSessionId);
                incoming.setMediaItem(player.getMediaItemAt(next));
                incoming.setPlaybackParameters(player.getPlaybackParameters());
                incoming.setVolume(0);
                incoming.prepare();
                incoming.play();
            } else if(incoming!=null && incoming.isPlaying()) {
                float fraction=Math.min(1f,left/(seconds*1000f));
                if(incoming.getDuration()>0 && incoming.getDuration()<seconds*1000L+500) {
                    endBlend();
                    mainHandler.postDelayed(this,Math.max(200,left));
                    return;
                }
                player.setVolume(baseVolume*(float)Math.sin(fraction*Math.PI/2));
                incoming.setVolume(baseVolume*(float)Math.cos(fraction*Math.PI/2));
                if(left<Math.min(360,seconds*160) || (incoming.getDuration()>0 && incoming.getDuration()-incoming.getCurrentPosition()<200)) {
                    long offset=incoming.getCurrentPosition();
                    handoffAt=android.os.SystemClock.elapsedRealtime();
                    player.setVolume(0);
                    incoming.setVolume(baseVolume);
                    player.seekTo(target,offset);
                }
            } else if(incoming!=null && incoming.getPlayerError()!=null) endBlend();
            mainHandler.postDelayed(this,incoming!=null?40:seconds>0 && player.isPlaying()?180:1000);
        }
    };

    private void applyEqualizer() {
        if (player == null) return;
        releaseEqualizer();
        String preset = profile.optString("eq","");
        if (preset.isEmpty()) preset = getSharedPreferences("music", MODE_PRIVATE).getString("equalizerPreset", "flat");
        if (preset == null || preset.isEmpty() || "flat".equals(preset) || equalizerFailed || audioSessionId <= 0) {
            return;
        }
        try {
            Equalizer effect = new Equalizer(0, audioSessionId);
            short bands = effect.getNumberOfBands();
            short[] range = effect.getBandLevelRange();
            float top = Math.min(range[1], 1200f);
            for (short band = 0; band < bands; band++) {
                float f = bands <= 1 ? 0.5f : (float) band / (bands - 1);
                float level;
                switch (preset) {
                    case "custom" -> {
                        org.json.JSONArray levels = studio.optJSONArray("bands");
                        level = levels == null ? 0 : levels.optInt(Math.round(f * 4)) * 100f;
                    }
                    case "bass" -> level = f < 0.34f ? top * (1f - f / 0.34f) * 0.85f : 0f;
                    case "vocal" -> level = (f >= 0.25f && f <= 0.75f) ? top * 0.62f : -top * 0.1f;
                    case "rock" -> level = f < 0.34f ? top * (0.9f - f * 1.6f)
                            : (f > 0.66f ? top * ((f - 0.66f) / 0.34f) * 0.75f : -top * 0.08f);
                    default -> level = 0f;
                }
                short value = (short) Math.max(range[0], Math.min(top, level));
                effect.setBandLevel(band, value);
            }
            effect.setEnabled(true);
            equalizer = effect;
        } catch (Throwable ignored) {
            equalizerFailed = true;
            equalizer = null;
        }
    }

    private void releaseEqualizer() {
        if (equalizer == null) return;
        try {
            equalizer.setEnabled(false);
        } catch (Throwable ignored) { }
        try {
            equalizer.release();
        } catch (Throwable ignored) { }
        equalizer = null;
    }

    private void scheduleWidgetUpdate() {
        mainHandler.removeCallbacks(widgetUpdate);
        mainHandler.postDelayed(widgetUpdate, 150);
    }

    private void publishWidgetState() {
        if (player == null) return;
        MediaItem current = player.getCurrentMediaItem();
        AudioLibrary.Song song = current == null ? null : library.find(songKey(current.mediaId));
        String title = song == null ? "MusicMate" : song.title();
        String artist = song == null ? "재생할 곡을 선택하세요" : artistLabel(song);
        boolean playing = player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED;
        MusicWidgetProvider.updateState(this, title, artist, playing, song != null);
        MusicTileService.requestUpdate(this);
    }

    @Override
    public MediaLibrarySession onGetSession(MediaSession.ControllerInfo controller) {
        return session;
    }

    @Override
    public void onDestroy() {
        if (listening != null) listening.finish(false);
        if(connection!=null) connection.removeObserver(projection);
        mainHandler.removeCallbacks(startDrive);
        mainHandler.removeCallbacks(driveTick);
        saveDrive();
        mainHandler.removeCallbacks(blend);
        getSystemService(AudioManager.class).unregisterAudioDeviceCallback(routes);
        endBlend();
        loopActive = false;
        mainHandler.removeCallbacks(wearPublish);
        mainHandler.removeCallbacks(sleepTick);
        mainHandler.removeCallbacks(widgetUpdate);
        sleepEndsAt = 0;
        sleepEndsAtWall = 0;
        sleepMinutes = 0;
        sleepStopAfterSong = false;
        releaseEqualizer();
        MusicWidgetProvider.updateState(this, "MusicMate", "재생할 곡을 선택하세요", false, false);
        MusicTileService.requestUpdate(this);
        if (activeInstance == this) activeInstance = null;
        WearBridge.publishUnavailable(this);
        getSharedPreferences("music", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(themeListener);
        library.weather.remove(mixListener);
        library.chart.removeListener(chartListener);
        library.removeListener(libraryListener);
        library.removeStatsListener(statsListener);
        activeSongId = "";
        rememberPosition(true);
        session.release();
        player.release();
        super.onDestroy();
    }

    private void updateCurrentSong() {
        MediaItem current = player == null ? null : player.getCurrentMediaItem();
        activeSongId = current == null ? "" : songKey(current.mediaId);
    }

    static String songKey(String mediaId) {
        return mediaId.contains("/") ? trackId(mediaId) : mediaId;
    }

    private void rememberPosition(boolean includeQueue) {
        savePosition(lastPlayback, includeQueue);
    }

    private void savePosition(SharedPreferences source, boolean includeQueue) {
        MediaItem current = player.getCurrentMediaItem();
        if (current == null) return;
        String id = songKey(current.mediaId);
        if (library.find(id) == null) return;
        SharedPreferences.Editor editor = source.edit()
                .putString("id", id).putLong("position", Math.max(0, player.getCurrentPosition()));
        if (includeQueue) {
            JSONArray queue = new JSONArray();
            int currentIndex = player.getCurrentMediaItemIndex();
            int occurrence = 0;
            for (int i = 0; i < player.getMediaItemCount(); i++) {
                String key = songKey(player.getMediaItemAt(i).mediaId);
                queue.put(key);
                if (i <= currentIndex && key.equals(id)) occurrence++;
            }
            editor.putString("queue", queue.toString()).putInt("occurrence", occurrence);
        }
        editor.apply();
    }

    static JSONArray savedIds(SharedPreferences source) {
        try {
            JSONArray raw = new JSONArray(source.getString("queue", "[]"));
            JSONArray ids = new JSONArray();
            for (int i = 0; i < raw.length(); i++) ids.put(songKey(raw.optString(i)));
            return ids;
        } catch (JSONException ignored) { return new JSONArray(); }
    }

    private List<AudioLibrary.Song> savedTracks(SharedPreferences source) {
        var tracks = new ArrayList<AudioLibrary.Song>();
        JSONArray ids = savedIds(source);
        for (int i = 0; i < ids.length(); i++) {
            var song = library.find(ids.optString(i));
            if (song != null) tracks.add(song);
        }
        return tracks;
    }

    private void restoreForReservation() {
        var tracks = savedTracks(lastPlayback);
        if (tracks.isEmpty()) return;
        int index = savedIndex(tracks, lastPlayback);
        long position = index < 0 ? 0 : lastPlayback.getLong("position", 0);
        player.pause();
        player.setMediaItems(items(tracks, true, ""), Math.max(index, 0), position);
    }

    private static int savedIndex(List<AudioLibrary.Song> tracks, SharedPreferences source) {
        return QueueOrder.resumeIndex(tracks, AudioLibrary.Song::id,
                songKey(source.getString("id", "")), source.getInt("occurrence", 1));
    }

    private void mixChanged() {
        if (session == null) return;
        session.notifyChildrenChanged(EXPLORE, exploreItems().size(), null);
        session.notifyChildrenChanged("mix:weather", new PersonalMix(library).songs("weather").size(), null);
    }

    private static boolean isMix(String id) {
        return id.startsWith(PersonalMix.PREFIX) && PersonalMix.NAMES.containsKey(id.substring(PersonalMix.PREFIX.length()));
    }

    private List<MediaItem> exploreItems() {
        List<MediaItem> visible = new ArrayList<>(EXPLORE_CHILDREN);
        visible.removeIf(item -> (DriveMode.AM.equals(item.mediaId) || DriveMode.PM.equals(item.mediaId))
                && drive.config.optString(item.mediaId, "").isEmpty());
        if (library.chart.queue(library).isEmpty()) visible.removeIf(item -> KoreaChart.SCOPE.equals(item.mediaId));
        for (String key : Arrays.asList("daily", "now", "rediscover", "weather", "7080", "8090", "2000", "2010", "2020")) {
            if (key.equals("weather") && library.weather.condition().isEmpty()) continue;
            visible.add(folder(PersonalMix.PREFIX + key, PersonalMix.NAMES.get(key), MediaMetadata.MEDIA_TYPE_PLAYLIST));
        }
        return visible;
    }

    static void refreshCharts() {
        var service = activeInstance;
        if (service != null) service.chartChanged();
    }

    private void chartChanged() {
        if (session == null) return;
        session.notifyChildrenChanged(KoreaChart.SCOPE, library.chart.queue(library).size(), null);
        session.notifyChildrenChanged(COLLECTION, library.browsePlaylists().size(), null);
        for (var list : library.chart.automatic(library)) session.notifyChildrenChanged(LIST_PREFIX + list.id(), list.tracks().size(), null);
        session.notifyChildrenChanged(EXPLORE, exploreItems().size(), null);
    }

    private void libraryChanged() {
        if (library.chart.hasData()) {
            session.notifyChildrenChanged(KoreaChart.SCOPE, library.chart.queue(library).size(), null);
            session.notifyChildrenChanged(EXPLORE, exploreItems().size(), null);
        }
        for (int index = player.getMediaItemCount() - 1; index >= 0; index--) {
            if (library.find(songKey(player.getMediaItemAt(index).mediaId)) == null) player.removeMediaItem(index);
        }
        refreshQueuedItems();
        session.notifyChildrenChanged(ALL, library.snapshot().size(), null);
        session.notifyChildrenChanged(FAVORITES, library.favorites().size(), null);
        session.notifyChildrenChanged(RECENT, library.recentlyAdded().size(), null);
        session.notifyChildrenChanged(RECENT_PLAYED, library.recentlyPlayed().size(), null);
        session.notifyChildrenChanged(TOP_PLAYED, library.mostPlayed().size(), null);
        List<AudioLibrary.Playlist> lists = library.browsePlaylists();
        session.notifyChildrenChanged(COLLECTION, lists.size(), null);
        for (AudioLibrary.Playlist list : lists) session.notifyChildrenChanged(LIST_PREFIX + list.id(), list.tracks().size(), null);
        notifySmartChanged();
        updateBrowseGroups();
        updatePlaybackButtons();
        scheduleWearPublish();
    }

    // 재생 통계(재생 횟수/최근 재생)만 바뀌었을 때는 해당 폴더 두 곳만 알린다.
    private void statsChanged() {
        if (session == null) return;
        session.notifyChildrenChanged(RECENT_PLAYED, library.recentlyPlayed().size(), null);
        session.notifyChildrenChanged(TOP_PLAYED, library.mostPlayed().size(), null);
        notifySmartChanged();
        scheduleWearPublish();
    }

    private void notifySmartChanged() {
        if (session == null) return;
        session.notifyChildrenChanged(SMART, SMART_LISTS.length, null);
        for (String[] entry : SMART_LISTS) {
            session.notifyChildrenChanged(entry[0], browseQueue(entry[0]).size(), null);
        }
    }

    private void scheduleWearPublish() {
        mainHandler.removeCallbacks(wearPublish);
        mainHandler.postDelayed(wearPublish, 150);
    }

    private void pushWearState() {
        if (player == null) return;
        try {
            WearBridge.publish(this, buildWearState());
        } catch (Exception ignored) {
        }
    }

    // Galaxy Watch 앱이 표시할 재생 상태/목록.
    private JSONObject buildWearState() throws JSONException {
        JSONObject state = new JSONObject().put("available", true).put("updatedAt", System.currentTimeMillis());
        JSONArray playlists = new JSONArray();
        for (AudioLibrary.Playlist playlist : library.playlists()) {
            if (playlist.tracks().isEmpty()) continue;
            playlists.put(new JSONObject().put("id", playlist.id()).put("name", playlist.name())
                    .put("count", playlist.tracks().size()));
            if (playlists.length() >= 8) break;
        }
        state.put("playlists", playlists);
        JSONArray songs = new JSONArray();
        for (AudioLibrary.Song entry : library.snapshot()) {
            songs.put(new JSONObject().put("id", entry.id()).put("title", entry.title())
                    .put("artist", artistLabel(entry)).put("duration", entry.duration()));
            if (songs.length() >= 150) break;
        }
        state.put("songs", songs);
        MediaItem current = player.getCurrentMediaItem();
        AudioLibrary.Song song = current == null ? null : library.find(songKey(current.mediaId));
        if (current != null && song != null) {
            String id = song.id();
            boolean saved = false;
            for (AudioLibrary.Playlist playlist : library.playlists()) {
                if (CAR_PLAYLIST.equals(playlist.name()) && playlist.tracks().contains(id)) {
                    saved = true;
                    break;
                }
            }
            long duration = song.duration() > 0 ? song.duration() : Math.max(0, player.getDuration());
            long position = Math.max(0, Math.min(player.getCurrentPosition(), duration > 0 ? duration : Long.MAX_VALUE));
            state.put("track", new JSONObject().put("id", id).put("title", song.title())
                    .put("artist", artistLabel(song)).put("favorite", library.isFavorite(id))
                    .put("saved", saved).put("duration", duration));
            state.put("position", position);
            state.put("hasPrevious", player.hasPreviousMediaItem());
            state.put("hasNext", player.hasNextMediaItem());
        }
        state.put("playing", player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED);
        state.put("shuffle", player.getShuffleModeEnabled());
        state.put("repeat", player.getRepeatMode());
        state.put("queueLength", player.getMediaItemCount());
        JSONArray upcoming = new JSONArray();
        int currentIndex = player.getCurrentMediaItemIndex();
        for (int index = currentIndex + 1; index >= 0 && index < player.getMediaItemCount() && upcoming.length() < 5; index++) {
            AudioLibrary.Song next = library.find(songKey(player.getMediaItemAt(index).mediaId));
            if (next == null) continue;
            upcoming.put(new JSONObject().put("title", next.title()).put("artist", artistLabel(next)));
        }
        state.put("upcoming", upcoming);
        state.put("volume", player.getVolume());
        state.put("sleepTimer", sleepInfo());
        return state;
    }

    private void runWearCommand(String raw) {
        if (player == null) return;
        try {
            JSONObject command = new JSONObject(raw == null || raw.isEmpty() ? "{}" : raw);
            String action = command.optString("cmd", "");
            MediaItem current = player.getCurrentMediaItem();
            switch (action) {
                case "toggle" -> {
                    if (player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED) {
                        player.pause();
                    } else {
                        if (player.getPlaybackState() == Player.STATE_ENDED) player.seekToDefaultPosition();
                        if (player.getPlaybackState() == Player.STATE_IDLE && current != null) player.prepare();
                        player.play();
                    }
                }
                case "next" -> {
                    if (player.hasNextMediaItem()) player.seekToNextMediaItem();
                }
                case "previous" -> player.seekToPrevious();
                case "shuffle" -> player.setShuffleModeEnabled(!player.getShuffleModeEnabled());
                case "repeat" -> player.setRepeatMode(PlaybackUi.nextRepeatMode(player.getRepeatMode()));
                case "favorite" -> {
                    if (current != null) {
                        String id = songKey(current.mediaId);
                        if (library.find(id) != null) library.toggleFavorite(id);
                    }
                }
                case "car_playlist" -> addToCarPlaylist(current);
                case "vehicle_connected" -> configureStudio();
                case "play_scope" -> playWearScope(command.optString("scope", "all"),
                        command.optBoolean("shuffle", false));
                case "volume_up" -> player.setVolume(Math.min(1f, player.getVolume() + 0.1f));
                case "volume_down" -> player.setVolume(Math.max(0f, player.getVolume() - 0.1f));
                case "set_volume" -> player.setVolume((float) Math.max(0, Math.min(1,
                        command.optDouble("volume", player.getVolume()))));
                case "sleep_timer" -> {
                    if (command.optBoolean("stopAfterSong", false)) startStopAfterSong();
                    else if (command.optInt("minutes", 0) > 0) startSleepTimer(command.optInt("minutes"));
                    else stopSleepTimer();
                }
                case "play_song" -> playWearSong(command.optString("id", ""));
                default -> { }
            }
            scheduleWearPublish();
        } catch (JSONException ignored) {
        }
    }

    private void playWearSong(String id) {
        List<AudioLibrary.Song> catalog = library.snapshot();
        int index = indexOf(catalog, id);
        if (index == C.INDEX_UNSET) return;
        player.setMediaItems(items(catalog, true, ""), index, C.TIME_UNSET);
        player.prepare();
        player.play();
    }

    private void playWearScope(String scope, boolean shuffle) {
        List<AudioLibrary.Song> catalog;
        if (scope == null || scope.isEmpty() || "all".equals(scope)) catalog = library.snapshot();
        else if ("favorites".equals(scope)) catalog = library.favorites();
        else if ("recentPlayed".equals(scope)) catalog = library.recentlyPlayed();
        else if ("topPlayed".equals(scope) || "frequent".equals(scope)) catalog = library.mostPlayed();
        else if ("recent".equals(scope)) catalog = library.recentlyAdded();
        else if (scope.startsWith(LIST_PREFIX)) catalog = library.playlistSongs(scope.substring(LIST_PREFIX.length()));
        else catalog = library.queue(scope);
        if (catalog.isEmpty()) return;
        player.setMediaItems(items(catalog, true, ""), 0, C.TIME_UNSET);
        if (shuffle) player.setShuffleModeEnabled(true);
        player.prepare();
        player.play();
    }

    private boolean addToCarPlaylist(MediaItem current) {
        if (current == null) return false;
        String songId = songKey(current.mediaId);
        if (library.find(songId) == null) return false;
        String playlistId = null;
        for (AudioLibrary.Playlist playlist : library.playlists()) {
            if (CAR_PLAYLIST.equals(playlist.name())) {
                if (playlist.tracks().contains(songId)) return true;
                playlistId = playlist.id();
            }
        }
        if (playlistId == null) playlistId = library.savePlaylist("", CAR_PLAYLIST, new JSONArray());
        if (playlistId == null) return false;
        library.addToPlaylist(playlistId, songId);
        return true;
    }

    // 태그 수정 등으로 곡의 URI/제목이 바뀌면 아직 재생하지 않은 대기열 항목을 새 정보로 바꾼다.
    // 현재 재생 중인 항목은 건드리지 않는다(소스가 다시 준비되어 재생이 끊길 수 있음).
    private void refreshQueuedItems() {
        int current = player.getCurrentMediaItemIndex();
        int count = player.getMediaItemCount();
        int runStart = -1;
        List<MediaItem> run = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            MediaItem original = player.getMediaItemAt(index);
            AudioLibrary.Song song = index == current ? null : library.find(songKey(original.mediaId));
            if (song != null && queueItemStale(original, song)) {
                if (runStart < 0) runStart = index;
                run.add(refreshedItem(original, song));
            } else if (runStart >= 0) {
                player.replaceMediaItems(runStart, runStart + run.size(), run);
                runStart = -1;
                run = new ArrayList<>();
            }
        }
        if (runStart >= 0) player.replaceMediaItems(runStart, runStart + run.size(), run);
    }

    private static boolean queueItemStale(MediaItem original, AudioLibrary.Song song) {
        if (original.localConfiguration != null && original.localConfiguration.uri != null
                && !original.localConfiguration.uri.equals(song.uri())) return true;
        MediaMetadata meta = original.mediaMetadata;
        return !sameText(meta.title, song.title()) || !sameText(meta.artist, artistLabel(song))
                || !sameText(meta.albumTitle, song.album());
    }

    private MediaItem refreshedItem(MediaItem original, AudioLibrary.Song song) {
        MediaMetadata metadata = original.mediaMetadata.buildUpon()
                .setTitle(song.title()).setArtist(artistLabel(song)).setAlbumTitle(song.album())
                .setArtworkUri(PlaybackArtworkProvider.uri(this, song)).build();
        MediaItem.Builder builder = original.buildUpon().setMediaMetadata(metadata);
        if (original.localConfiguration != null && original.localConfiguration.uri != null
                && !original.localConfiguration.uri.equals(song.uri())) builder.setUri(song.uri());
        return builder.build();
    }

    private static boolean sameText(CharSequence left, CharSequence right) {
        String a = left == null ? "" : left.toString();
        String b = right == null ? "" : right.toString();
        return a.equals(b);
    }

    // 배경 테마/효과가 바뀌면 차량 화면의 목록과 재생 중인 곡 아트워크를 갱신한다.
    private void refreshArtwork() {
        if (session == null || player == null) return;
        session.notifyChildrenChanged(ALL, library.snapshot().size(), null);
        session.notifyChildrenChanged(FAVORITES, library.favorites().size(), null);
        session.notifyChildrenChanged(RECENT, library.recentlyAdded().size(), null);
        session.notifyChildrenChanged(RECENT_PLAYED, library.recentlyPlayed().size(), null);
        session.notifyChildrenChanged(TOP_PLAYED, library.mostPlayed().size(), null);
        notifySmartChanged();
        session.notifyChildrenChanged(EXPLORE, exploreItems().size(), null);
        List<AudioLibrary.Playlist> lists = library.browsePlaylists();
        session.notifyChildrenChanged(COLLECTION, lists.size(), null);
        for (AudioLibrary.Playlist list : lists) {
            session.notifyChildrenChanged(LIST_PREFIX + list.id(), list.tracks().size(), null);
        }
        updateBrowseGroups();
        // Refresh artwork across the queue. Same URI -> media3 updates metadata in place without
        // recreating sources (canUpdateMediaItems fast path), so the current track keeps playing.
        int count = player.getMediaItemCount();
        if (count == 0) return;
        List<MediaItem> refreshed = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            MediaItem original = player.getMediaItemAt(index);
            AudioLibrary.Song song = library.find(songKey(original.mediaId));
            if (song != null) {
                MediaMetadata metadata = original.mediaMetadata.buildUpon()
                        .setArtworkUri(PlaybackArtworkProvider.uri(this, song)).build();
                original = original.buildUpon().setMediaMetadata(metadata).build();
            }
            refreshed.add(original);
        }
        player.replaceMediaItems(0, count, refreshed);
    }

    private void updateBrowseGroups() {
        Set<String> visibleGroups = new HashSet<>();
        for (String category : Arrays.asList(ARTISTS, ALBUMS)) {
            Map<String, Integer> names = groupNames(category);
            session.notifyChildrenChanged(category, names.size(), null);
            for (var group : names.entrySet()) {
                String id = groupId(category, group.getKey());
                visibleGroups.add(id);
                session.notifyChildrenChanged(id, group.getValue(), null);
            }
        }
        for (String id : browsedGroups) {
            if (!visibleGroups.contains(id)) session.notifyChildrenChanged(id, 0, null);
        }
        browsedGroups = visibleGroups;
    }

    private void updatePlaybackButtons() {
        MediaItem current = player.getCurrentMediaItem();
        List<CommandButton> buttons = Collections.emptyList();
        if (current != null && library.find(songKey(current.mediaId)) != null) {
            boolean saved = library.playlists().stream().anyMatch(list ->
                    CAR_PLAYLIST.equals(list.name()) && list.tracks().contains(current.mediaId));
            CommandButton shuffle = player.getShuffleModeEnabled()
                    ? modeButton(CommandButton.ICON_SHUFFLE_ON, "셔플 끄기", SHUFFLE)
                    : modeButton(CommandButton.ICON_SHUFFLE_OFF, "셔플 켜기", SHUFFLE);
            CommandButton repeat = switch (player.getRepeatMode()) {
                case Player.REPEAT_MODE_ALL -> modeButton(CommandButton.ICON_REPEAT_ALL, "한 곡 반복으로 변경", REPEAT);
                case Player.REPEAT_MODE_ONE -> modeButton(CommandButton.ICON_REPEAT_ONE, "반복 끄기", REPEAT);
                default -> modeButton(CommandButton.ICON_REPEAT_OFF, "전체 반복 켜기", REPEAT);
            };
            buttons = Arrays.asList(library.isFavorite(songKey(current.mediaId)) ? REMOVE_FAVORITE_BUTTON : ADD_FAVORITE_BUTTON,
                    shuffle, repeat, saved ? SAVED_TO_CAR_BUTTON : ADD_TO_CAR_BUTTON);
        }
        if (session == null || buttons.equals(playbackButtons)) return;
        playbackButtons = buttons;
        session.setMediaButtonPreferences(buttons);
    }

    private static boolean systemControls(MediaSession.ControllerInfo controller) {
        return controller.isPackageNameVerified() && controller.isTrusted()
                && "com.android.systemui".equals(controller.getPackageName());
    }

    private static boolean canControlLibrary(MediaSession.ControllerInfo controller) {
        return controller.getUid() == Process.myUid()
                || ("com.google.android.projection.gearhead".equals(controller.getPackageName())
                && controller.isPackageNameVerified());
    }

    // A Google voice client may bind separately from Android Auto without media-control
    // privileges. Require both the actual calling UID and the system Play services signer.
    private boolean verifiedVoiceClient(MediaSession.ControllerInfo controller) {
        String name = controller.getPackageName();
        if (!"com.google.android.googlequicksearchbox".equals(name)
                && !"com.google.android.apps.bard".equals(name)) return false;
        PackageManager pm = getPackageManager();
        try {
            ApplicationInfo gms = pm.getApplicationInfo("com.google.android.gms", 0);
            return (gms.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
                    && pm.getApplicationInfo(name, 0).uid == controller.getUid()
                    && pm.checkSignatures(name, gms.packageName) == PackageManager.SIGNATURE_MATCH;
        } catch (PackageManager.NameNotFoundException | SecurityException ignored) {
            return false;
        }
    }

    private final class BrowserCallback implements MediaLibrarySession.Callback {
        @Override
        public MediaSession.ConnectionResult onConnect(MediaSession mediaSession, MediaSession.ControllerInfo controller) {
            boolean libraryController = canControlLibrary(controller);
            boolean standard = controller.isTrusted() || "com.android.systemui".equals(controller.getPackageName())
                    || (!libraryController && verifiedVoiceClient(controller));
            if (controller.getUid() != Process.myUid() && !"com.android.systemui".equals(controller.getPackageName())) {
                VoiceSettings.diagnostic(PlaybackService.this, controller.getPackageName(), projected,
                        libraryController || standard ? "미디어 연결" : "연결 거절",
                        libraryController || standard ? "연결 허용 · 검색 요청은 별도 표시" : "미디어 컨트롤러 인증 실패");
            }
            if (libraryController) {
                return new MediaSession.ConnectionResult.AcceptedResultBuilder(mediaSession)
                        .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                                .buildUpon().add(ADD_FAVORITE).add(REMOVE_FAVORITE).add(ADD_TO_CAR_PLAYLIST)
                                .add(SHUFFLE).add(REPEAT).build())
                        .build();
            }
            if (systemControls(controller)) {
                return new MediaSession.ConnectionResult.AcceptedResultBuilder(mediaSession)
                        .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                                .buildUpon().add(ADD_FAVORITE).add(REMOVE_FAVORITE).build()).build();
            }
            if (standard) {
                return MediaLibrarySession.Callback.super.onConnect(mediaSession, controller);
            }
            return MediaSession.ConnectionResult.reject();
        }

        @Override
        public boolean onMediaButtonEvent(MediaSession session, MediaSession.ControllerInfo controller, Intent intent) {
            android.view.KeyEvent key = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
            if (key != null && key.getAction() == android.view.KeyEvent.ACTION_DOWN && key.getRepeatCount() == 0) {
                VoiceSettings.diagnostic(PlaybackService.this, controller.getPackageName(), projected,
                        "미디어 버튼", android.view.KeyEvent.keyCodeToString(key.getKeyCode()));
            }
            return MediaLibrarySession.Callback.super.onMediaButtonEvent(session, controller, intent);
        }

        @Override
        public int onPlayerCommandRequest(MediaSession session, MediaSession.ControllerInfo controller, int command) {
            if (controller.getUid() != Process.myUid() && command == Player.COMMAND_PLAY_PAUSE) {
                VoiceSettings.diagnostic(PlaybackService.this, controller.getPackageName(), projected,
                        "재생 제어", "재생 또는 일시정지 요청 수신");
            }
            return MediaLibrarySession.Callback.super.onPlayerCommandRequest(session, controller, command);
        }

        @Override
        public ListenableFuture<SessionResult> onSetRating(MediaSession session, MediaSession.ControllerInfo controller,
                Rating rating) {
            MediaItem current = player.getCurrentMediaItem();
            if (current == null) return Futures.immediateFuture(new SessionResult(SessionError.ERROR_BAD_VALUE));
            return applyRating(controller, current.mediaId, rating);
        }

        @Override
        public ListenableFuture<SessionResult> onSetRating(MediaSession session, MediaSession.ControllerInfo controller,
                String mediaId, Rating rating) {
            return applyRating(controller, mediaId, rating);
        }

        @Override
        public ListenableFuture<SessionResult> onCustomCommand(MediaSession session, MediaSession.ControllerInfo controller,
                SessionCommand command, Bundle args) {
            if (!ADD_FAVORITE.equals(command) && !REMOVE_FAVORITE.equals(command)
                    && !ADD_TO_CAR_PLAYLIST.equals(command) && !SHUFFLE.equals(command) && !REPEAT.equals(command)) {
                return MediaLibrarySession.Callback.super.onCustomCommand(session, controller, command, args);
            }
            if (!canControlLibrary(controller) && !(systemControls(controller)
                    && (ADD_FAVORITE.equals(command) || REMOVE_FAVORITE.equals(command)))) {
                return Futures.immediateFuture(new SessionResult(SessionError.ERROR_PERMISSION_DENIED));
            }
            MediaItem current = player.getCurrentMediaItem();
            if (current == null || library.find(songKey(current.mediaId)) == null) {
                return Futures.immediateFuture(new SessionResult(SessionError.ERROR_BAD_VALUE));
            }
            if (SHUFFLE.equals(command) || REPEAT.equals(command)) {
                if (SHUFFLE.equals(command)) player.setShuffleModeEnabled(!player.getShuffleModeEnabled());
                else player.setRepeatMode(PlaybackUi.nextRepeatMode(player.getRepeatMode()));
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            }
            if (ADD_TO_CAR_PLAYLIST.equals(command)) {
                return Futures.immediateFuture(new SessionResult(addToCarPlaylist(current)
                        ? SessionResult.RESULT_SUCCESS : SessionError.ERROR_BAD_VALUE));
            }
            if (!library.setFavorite(songKey(current.mediaId), ADD_FAVORITE.equals(command))) {
                return Futures.immediateFuture(new SessionResult(SessionError.ERROR_BAD_VALUE));
            }
            updatePlaybackButtons();
            return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
        }

        @Override
        public ListenableFuture<LibraryResult<MediaItem>> onGetLibraryRoot(MediaLibrarySession session,
                MediaSession.ControllerInfo browser, LibraryParams params) {
            return Futures.immediateFuture(LibraryResult.ofItem(ROOT_ITEM, params));
        }

        @Override
        public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetChildren(MediaLibrarySession session,
                MediaSession.ControllerInfo browser, String parentId, int page, int pageSize, LibraryParams params) {
            if (ROOT.equals(parentId)) return page(ROOT_CHILDREN, page, pageSize, params);
            if (EXPLORE.equals(parentId)) {
                return page(exploreItems(), page, pageSize, params);
            }
            if (SMART.equals(parentId)) return page(smartFolders(), page, pageSize, params);
            if (COLLECTION.equals(parentId)) {
                List<MediaItem> folders = new ArrayList<>();
                for (AudioLibrary.Playlist list : library.browsePlaylists()) folders.add(playlistFolder(list));
                return page(folders, page, pageSize, params);
            }
            if (ARTISTS.equals(parentId) || ALBUMS.equals(parentId)) {
                List<MediaItem> folders = new ArrayList<>();
                for (String name : groupNames(parentId).keySet()) folders.add(groupFolder(groupId(parentId, name)));
                return page(folders, page, pageSize, params);
            }
            if (ALL.equals(parentId)) return page(items(library.snapshot(), false, ""), page, pageSize, params);
            if (isScopedQueue(parentId)) {
                return page(items(browseQueue(parentId), false, parentId), page, pageSize, params);
            }
            return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE));
        }

        @Override
        public ListenableFuture<LibraryResult<MediaItem>> onGetItem(MediaLibrarySession session,
                MediaSession.ControllerInfo browser, String mediaId) {
            if (ROOT.equals(mediaId)) return Futures.immediateFuture(LibraryResult.ofItem(ROOT_ITEM, null));
            for (List<MediaItem> folders : Arrays.asList(ROOT_CHILDREN, exploreItems())) {
                for (MediaItem folder : folders) {
                    if (folder.mediaId.equals(mediaId)) return Futures.immediateFuture(LibraryResult.ofItem(folder, null));
                }
            }
            if (mediaId.startsWith(LIST_PREFIX) && !mediaId.contains("/")) {
                AudioLibrary.Playlist list = library.playlist(mediaId.substring(LIST_PREFIX.length()));
                if (list != null) return Futures.immediateFuture(LibraryResult.ofItem(playlistFolder(list), null));
            }
            if (isSmartScope(mediaId)) {
                MediaItem smart = smartFolder(mediaId);
                if (smart != null) return Futures.immediateFuture(LibraryResult.ofItem(smart, null));
            }
            if (isGroup(mediaId) && !mediaId.contains("/") && !browseQueue(mediaId).isEmpty()) {
                return Futures.immediateFuture(LibraryResult.ofItem(groupFolder(mediaId), null));
            }
            AudioLibrary.Song song = resolveId(mediaId);
            return Futures.immediateFuture(song == null ? LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
                    : LibraryResult.ofItem(item(song, false, mediaId), null));
        }

        private <T> ListenableFuture<T> withChart(String query, Bundle extras,
                java.util.function.Supplier<ListenableFuture<T>> next) {
            var request = CarSearch.chartRequest(query, extras);
            if (request != null) {
                var feed = library.chart.feed(request.region());
                boolean cold = !feed.hasData();
                var refreshed = feed.refresh(false);
                if (cold) return Futures.transformAsync(refreshed, available -> {
                    if (activeInstance != PlaybackService.this)
                        return Futures.immediateFailedFuture(new IllegalStateException("Playback service closed"));
                    return next.get();
                }, mainHandler::post);
            }
            return next.get();
        }

        private CarSearch.PlaybackPlan requestedPlan(MediaSession.ControllerInfo controller,
                                                     String action, String query, Bundle extras) {
            CarSearch.PlaybackPlan plan = search.plan(query, extras);
            if (controller.getUid() == Process.myUid() && extras != null) {
                if (extras.getBoolean(VoiceSettings.TEST_KEY)) action = "휴대폰 테스트";
                if (extras.getBoolean(VoiceSettings.INTENT_KEY)) action = "미디어 검색 인텐트";
            }
            VoiceSettings.record(PlaybackService.this, controller.getPackageName(), projected, action, query, extras, plan);
            return plan;
        }

        @Override
        public ListenableFuture<LibraryResult<Void>> onSearch(MediaLibrarySession session, MediaSession.ControllerInfo browser,
                String query, LibraryParams params) {
            Bundle extras = params == null ? null : params.extras;
            return withChart(query, extras, () -> {
                CarSearch.PlaybackPlan plan = requestedPlan(browser, "검색", query, extras);
                session.notifySearchResultChanged(browser, query, searchResults(query, plan).size(), params);
                return Futures.immediateFuture(LibraryResult.ofVoid(params));
            });
        }

        @Override
        public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetSearchResult(MediaLibrarySession session,
                MediaSession.ControllerInfo browser, String query, int page, int pageSize, LibraryParams params) {
            return page(searchResults(query, search.plan(query, params == null ? null : params.extras)), page, pageSize, params);
        }

        @Override
        public ListenableFuture<List<MediaItem>> onAddMediaItems(MediaSession session, MediaSession.ControllerInfo controller,
                List<MediaItem> requested) {
            if (requested.size() == 1) {
                MediaItem selection = requested.get(0);
                var metadata = selection.requestMetadata;
                if ((metadata.searchQuery != null || CarSearch.hasStructuredTarget(metadata.extras))
                        && resolveId(selection.mediaId) == null) {
                    return withChart(metadata.searchQuery, metadata.extras, () -> {
                        var plan = requestedPlan(controller, "대기열 추가", metadata.searchQuery, metadata.extras);
                        if (plan.control()) return Futures.immediateFuture(Collections.emptyList());
                        if (plan.resume()) {
                            var saved = savedTracks(lastPlayback);
                            if (saved.isEmpty()) saved = library.snapshot();
                            int index = Math.max(0, savedIndex(saved, lastPlayback));
                            return Futures.immediateFuture(items(saved.subList(index, saved.size()), true, ""));
                        }
                        return Futures.immediateFuture(items(plan.songs(), true, ""));
                    });
                }
            }
            return Futures.immediateFuture(items(resolve(requested), true, ""));
        }

        @Override
        public ListenableFuture<MediaSession.MediaItemsWithStartPosition> onSetMediaItems(MediaSession session,
                MediaSession.ControllerInfo controller, List<MediaItem> requested, int startIndex, long startPositionMs) {
            if(waitingForDrive) {
                mainHandler.removeCallbacks(startDrive);
                waitingForDrive=false;
            }
            if (requested.isEmpty()) return queue(Collections.emptyList(), C.INDEX_UNSET, C.TIME_UNSET);
            Bundle options = requested.get(0).requestMetadata.extras;
            boolean explicitQueue = controller.getUid() == Process.myUid() && options != null && options.getBoolean(EXPLICIT_QUEUE);
            if (requested.size() == 1 && !explicitQueue) {
                MediaItem selection = requested.get(0);
                String scope = scope(selection.mediaId);
                if (KoreaChart.SCOPE.equals(selection.mediaId) || KoreaChart.SCOPE.equals(scope) || selection.mediaId.startsWith(LIST_PREFIX + "chart-"))
                    player.setShuffleModeEnabled(false);
                if (ALL.equals(selection.mediaId) || isScopedQueue(selection.mediaId)) {
                    List<AudioLibrary.Song> catalog = browseQueue(selection.mediaId);
                    if (!catalog.isEmpty()) return queue(items(catalog, true, ""), 0, startPositionMs);
                }
                if (!scope.isEmpty() || !selection.mediaId.contains("/")) {
                    List<AudioLibrary.Song> catalog = browseQueue(scope);
                    int index = indexOf(catalog, trackId(selection.mediaId));
                    if (index != C.INDEX_UNSET) return queue(items(catalog, true, ""), index, startPositionMs);
                }
                String query = selection.requestMetadata.searchQuery;
                if (query != null || CarSearch.hasStructuredTarget(options)) {
                    return withChart(query, options, () -> playQuery(session, controller, query, options, startPositionMs));
                }
            } else {
                // Resolve each identifier and keep its position in the requested queue.
                List<AudioLibrary.Song> resolved = resolve(requested);
                if (resolved.size() == requested.size()) return queue(items(resolved, true, ""), startIndex, startPositionMs);
            }
            return Futures.immediateFailedFuture(new IllegalArgumentException("Track is unavailable"));
        }

        private ListenableFuture<MediaSession.MediaItemsWithStartPosition> playQuery(MediaSession session,
                MediaSession.ControllerInfo controller, String query, Bundle options, long startPositionMs) {
            CarSearch.PlaybackPlan plan = requestedPlan(controller, "검색 재생", query, options);
            if (plan.control()) {
                if ((!canControlLibrary(controller) && !controller.isTrusted()) ||
                        (options != null && options.getBoolean(VoiceSettings.INTENT_KEY)))
                    return Futures.immediateFailedFuture(new SecurityException("Use a trusted media controller"));
                if (!applyVoiceControl(plan)) return Futures.immediateFailedFuture(new IllegalStateException("No current item"));
                List<MediaItem> live = new ArrayList<>();
                for (int i = 0; i < player.getMediaItemCount(); i++) live.add(player.getMediaItemAt(i));
                return queue(live, player.getCurrentMediaItemIndex(), player.getCurrentPosition());
            }
            if (!plan.songs().isEmpty()) {
                if (plan.shuffle() || plan.ranked()) player.setShuffleModeEnabled(plan.shuffle());
                return queue(items(plan.songs(), true, ""), 0, startPositionMs);
            }
            if (plan.resume()) return resumeQueue();
            return Futures.immediateFailedFuture(new IllegalArgumentException("No matching tracks"));
        }

        @Override
        public ListenableFuture<MediaSession.MediaItemsWithStartPosition> onPlaybackResumption(MediaSession session,
                MediaSession.ControllerInfo controller, boolean isForPlayback) {
            if (isForPlayback && controller.getUid() != Process.myUid()) {
                VoiceSettings.diagnostic(PlaybackService.this, controller.getPackageName(), projected,
                        "이어 듣기 요청", "검색어 없이 재생 요청 수신");
            }
            return resumeQueue();
        }

        private ListenableFuture<MediaSession.MediaItemsWithStartPosition> resumeQueue() {
            SharedPreferences source=drive.active() && drive.history().contains("queue")?drive.history():lastPlayback;
            List<AudioLibrary.Song> catalog = savedTracks(source);
            if (catalog.isEmpty()) catalog = library.snapshot();
            if (catalog.isEmpty()) return Futures.immediateFailedFuture(new IllegalStateException("Playlist is empty"));
            int index = savedIndex(catalog, source);
            long position = index == C.INDEX_UNSET ? 0 : source.getLong("position", 0);
            return queue(items(catalog, true, ""), Math.max(0, index), position);
        }

        private List<AudioLibrary.Song> resolve(List<MediaItem> requested) {
            List<AudioLibrary.Song> result = new ArrayList<>();
            for (MediaItem mediaItem : requested) {
                AudioLibrary.Song song = resolve(mediaItem);
                if (song != null) result.add(song);
            }
            return result;
        }

        private AudioLibrary.Song resolve(MediaItem requested) {
            AudioLibrary.Song song = resolveId(requested.mediaId);
            if (song != null) return song;
            String query = requested.requestMetadata.searchQuery;
            if (query == null && !CarSearch.hasStructuredTarget(requested.requestMetadata.extras)) return null;
            List<AudioLibrary.Song> matches = search.plan(query, requested.requestMetadata.extras).songs();
            return matches.isEmpty() ? null : matches.get(0);
        }
    }

    private ListenableFuture<SessionResult> applyRating(MediaSession.ControllerInfo controller, String mediaId, Rating rating) {
        if (!canControlLibrary(controller) && !controller.isTrusted()) {
            return Futures.immediateFuture(new SessionResult(SessionError.ERROR_PERMISSION_DENIED));
        }
        AudioLibrary.Song song = resolveId(mediaId);
        if (song == null) return Futures.immediateFuture(new SessionResult(SessionError.ERROR_BAD_VALUE));
        Boolean favorite = ratingFavorite(rating);
        if (favorite == null) return Futures.immediateFuture(new SessionResult(SessionError.ERROR_NOT_SUPPORTED));
        if (!library.setFavorite(song.id(), favorite)) {
            return Futures.immediateFuture(new SessionResult(SessionError.ERROR_BAD_VALUE));
        }
        updatePlaybackButtons();
        return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
    }

    private static Boolean ratingFavorite(Rating rating) {
        if (rating instanceof HeartRating heart) return heart.isHeart();
        if (rating instanceof ThumbRating thumb) return thumb.isThumbsUp();
        return null;
    }

    private AudioLibrary.Song resolveId(String id) {
        if (!id.contains("/")) return library.find(id);
        String scope = scope(id);
        if (scope.isEmpty()) return null;
        for (AudioLibrary.Song song : browseQueue(scope)) {
            if (song.id().equals(trackId(id))) return song;
        }
        return null;
    }

    private static String scope(String id) {
        int separator = id.indexOf('/');
        if (separator < 0) return "";
        String parent = id.substring(0, separator);
        return isScopedQueue(parent) ? parent : "";
    }

    private static String trackId(String id) { return id.substring(id.indexOf('/') + 1); }

    private static boolean isScopedQueue(String id) {
        return !id.contains("/") && (isMix(id) || KoreaChart.SCOPE.equals(id) || DriveMode.MIX.equals(id) || DriveMode.AM.equals(id) || DriveMode.PM.equals(id) || FAVORITES.equals(id) || RECENT.equals(id) || RECENT_PLAYED.equals(id)
                || TOP_PLAYED.equals(id) || id.startsWith(LIST_PREFIX) || id.startsWith(SMART_PREFIX) || isGroup(id));
    }

    private static boolean isSmartScope(String id) {
        return id.startsWith(SMART_PREFIX) && !id.contains("/");
    }

    private static boolean isGroup(String id) { return id.startsWith(ARTIST_PREFIX) || id.startsWith(ALBUM_PREFIX); }

    private List<AudioLibrary.Song> browseQueue(String scope) {
        if (isMix(scope)) return new PersonalMix(library).songs(scope.substring(PersonalMix.PREFIX.length()));
        if (KoreaChart.SCOPE.equals(scope)) return library.chart.queue(library);
        if(DriveMode.MIX.equals(scope)||DriveMode.AM.equals(scope)||DriveMode.PM.equals(scope)) return drive.list(scope);
        if (RECENT.equals(scope)) return library.recentlyAdded();
        if (RECENT_PLAYED.equals(scope)) return library.recentlyPlayed();
        if (TOP_PLAYED.equals(scope)) return library.mostPlayed();
        return library.queue(isGroup(scope) ? Uri.decode(scope) : scope);
    }

    private Map<String, Integer> groupNames(String category) {
        Collator collator = Collator.getInstance(Locale.KOREAN);
        Map<String, Integer> groups = new TreeMap<>(Comparator.<String>comparingInt(name -> name.isEmpty() ? 1 : 0)
                .thenComparing(collator::compare).thenComparing(Comparator.naturalOrder()));
        for (AudioLibrary.Song song : library.snapshot()) {
            groups.merge(ARTISTS.equals(category) ? song.artist() : song.album(), 1, Integer::sum);
        }
        return groups;
    }

    private static String groupId(String category, String name) {
        return (ARTISTS.equals(category) ? ARTIST_PREFIX : ALBUM_PREFIX) + Uri.encode(name);
    }

    private MediaItem groupFolder(String id) {
        boolean artist = id.startsWith(ARTIST_PREFIX);
        String name = Uri.decode(id.substring((artist ? ARTIST_PREFIX : ALBUM_PREFIX).length()));
        if (name.isEmpty()) name = artist ? "가수 미상" : "앨범 미상";
        List<AudioLibrary.Song> songs = browseQueue(id);
        Uri artwork = songs.isEmpty() ? null : PlaybackArtworkProvider.uri(this, songs.get(0));
        return folder(id, name, artist ? MediaMetadata.MEDIA_TYPE_ARTIST : MediaMetadata.MEDIA_TYPE_ALBUM, artwork, songs.size());
    }

    private MediaItem playlistFolder(AudioLibrary.Playlist list) {
        var first = list.tracks().isEmpty() ? null : library.find(list.tracks().get(0));
        Uri artwork = first == null ? null : PlaybackArtworkProvider.uri(this, first);
        return folder(LIST_PREFIX + list.id(), list.name(), MediaMetadata.MEDIA_TYPE_PLAYLIST, artwork, list.tracks().size());
    }

    private List<MediaItem> smartFolders() {
        List<MediaItem> folders = new ArrayList<>();
        for (String[] entry : SMART_LISTS) {
            MediaItem folder = smartFolder(entry[0]);
            if (folder != null) folders.add(folder);
        }
        return folders;
    }

    private MediaItem smartFolder(String id) {
        for (String[] entry : SMART_LISTS) {
            if (!entry[0].equals(id)) continue;
            List<AudioLibrary.Song> songs = browseQueue(id);
            Uri artwork = songs.isEmpty() ? null : PlaybackArtworkProvider.uri(this, songs.get(0));
            return folder(id, entry[1], MediaMetadata.MEDIA_TYPE_PLAYLIST, artwork, songs.size());
        }
        return null;
    }

    private List<MediaItem> searchResults(String query, CarSearch.PlaybackPlan plan) {
        List<MediaItem> results = new ArrayList<>();
        if (plan.control()) return results;
        for (AudioLibrary.Playlist list : search.playlists(query)) results.add(playlistFolder(list));
        results.addAll(items(plan.resume() ? library.snapshot() : plan.songs(), false, ""));
        return results;
    }

    private static int indexOf(List<AudioLibrary.Song> songs, String id) {
        for (int index = 0; index < songs.size(); index++) if (songs.get(index).id().equals(id)) return index;
        return C.INDEX_UNSET;
    }

    private static MediaItem folder(String id, String title, int type) {
        int icon = switch (id) {
            case DriveMode.MIX, KoreaChart.SCOPE -> R.drawable.car_chart;
            case DriveMode.AM, DriveMode.PM -> R.drawable.car_history;
            case RECENT -> R.drawable.car_new;
            case RECENT_PLAYED -> R.drawable.car_history;
            case TOP_PLAYED -> R.drawable.car_chart;
            case SMART -> R.drawable.car_chart;
            case ARTISTS -> R.drawable.car_artist;
            case ALBUMS -> R.drawable.car_album;
            default -> isMix(id) ? R.drawable.car_chart : 0;
        };
        Uri art = icon == 0 ? null : Uri.parse("android.resource://" + BuildConfig.APPLICATION_ID + "/" + icon);
        return folder(id, title, type, art, -1);
    }

    private static MediaItem folder(String id, String title, int type, Uri artwork, int count) {
        MediaMetadata.Builder metadata = new MediaMetadata.Builder()
                .setTitle(title).setIsBrowsable(true).setIsPlayable(false).setMediaType(type);
        if (artwork != null) metadata.setArtworkUri(artwork);
        if (count >= 0) metadata.setSubtitle(count + "곡");
        Bundle styles = new Bundle();
        if (count >= 0 || artwork != null) {
            styles.putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM, count >= 0
                    ? MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                    : MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_CATEGORY_GRID_ITEM);
        }
        styles.putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM);
        metadata.setExtras(styles);
        return new MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata.build()).build();
    }

    private static String artistLabel(AudioLibrary.Song song) {
        String artist = song.artist().trim().isEmpty() ? song.album() : song.artist();
        return artist.trim().isEmpty() ? "가수 미상" : artist.trim();
    }

    private MediaItem item(AudioLibrary.Song song, boolean playableUri, String mediaId) {
        MediaMetadata.Builder metadata = new MediaMetadata.Builder().setTitle(song.title())
                .setArtist(artistLabel(song))
                .setAlbumTitle(song.album()).setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .setArtworkUri(PlaybackArtworkProvider.uri(this, song));
        if (song.duration() > 0) metadata.setDurationMs(song.duration());
        MediaItem.Builder item = new MediaItem.Builder().setMediaId(mediaId).setMediaMetadata(metadata.build());
        if (playableUri) item.setUri(song.uri()).setMimeType("audio/mpeg");
        return item.build();
    }

    private List<MediaItem> items(List<AudioLibrary.Song> songs, boolean playableUri, String parent) {
        List<MediaItem> result = new ArrayList<>(songs.size());
        for (AudioLibrary.Song song : songs) {
            result.add(item(song, playableUri, parent.isEmpty() ? song.id() : parent + "/" + song.id()));
        }
        return result;
    }

    private static ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> page(List<MediaItem> items, int page,
            int size, LibraryParams params) {
        if (page < 0 || size < 1) return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE));
        int start = (int) Math.min((long) page * size, items.size());
        int end = (int) Math.min((long) start + size, items.size());
        return Futures.immediateFuture(LibraryResult.ofItemList(items.subList(start, end), params));
    }

    private static ListenableFuture<MediaSession.MediaItemsWithStartPosition> queue(List<MediaItem> items, int index, long position) {
        return Futures.immediateFuture(new MediaSession.MediaItemsWithStartPosition(items, index, position));
    }
}
