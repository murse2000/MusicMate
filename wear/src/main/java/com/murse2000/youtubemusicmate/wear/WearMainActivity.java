package com.murse2000.youtubemusicmate.wear;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.gms.wearable.DataClient;
import com.google.android.gms.wearable.DataEvent;
import com.google.android.gms.wearable.DataEventBuffer;
import com.google.android.gms.wearable.DataItem;
import com.google.android.gms.wearable.DataItemBuffer;
import com.google.android.gms.wearable.DataMap;
import com.google.android.gms.wearable.DataMapItem;
import com.google.android.gms.wearable.MessageClient;
import com.google.android.gms.wearable.Node;
import com.google.android.gms.wearable.NodeClient;
import com.google.android.gms.wearable.Wearable;

import androidx.wear.remote.interactions.RemoteActivityHelper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Galaxy Watch(Wear OS)용 리모컨 앱.
 * 폰의 MusicMate와 Wear Data Layer로 재생 상태를 공유하고 명령을 보낸다.
 */
public final class WearMainActivity extends Activity implements DataClient.OnDataChangedListener {
    private static final int COLOR_BG = 0xFF111016;
    private static final int COLOR_CARD = 0xFF2B2333;
    private static final int COLOR_TEXT = 0xFFFFFFFF;
    private static final int COLOR_MUTED = 0xFFBBAFC4;
    private static final int COLOR_PINK = 0xFFFF9CBB;
    private static final int COLOR_DARK = 0xFF22121B;
    private static final String PATH_STATE = "/musicmate/state";
    private static final String PATH_COMMAND = "/musicmate/command";
    private static final String PATH_REQUEST = "/musicmate/request_state";

    private DataClient dataClient;
    private MessageClient messageClient;
    private NodeClient nodeClient;
    private TextView titleView;
    private TextView artistView;
    private TextView timeView;
    private TextView statusView;
    private ProgressBar progressBar;
    private ImageButton previousButton;
    private ImageButton playPauseButton;
    private ImageButton nextButton;
    private Button favoriteButton;
    private Button savedButton;
    private Button shuffleButton;
    private Button repeatButton;
    private LinearLayout playlistsContainer;
    private final List<Button> quickButtons = new ArrayList<>();
    private final Handler ticker = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::updateProgress;

    private boolean resumed;
    private boolean available;
    private boolean hasTrack;
    private boolean playing;
    private long durationMs;
    private long positionBaseMs;
    private long positionBaseElapsed;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            dataClient = Wearable.getDataClient(this);
            messageClient = Wearable.getMessageClient(this);
            nodeClient = Wearable.getNodeClient(this);
        } catch (RuntimeException e) {
            dataClient = null;
            messageClient = null;
            nodeClient = null;
        }
        setContentView(buildContent());
        applyState(new JSONObject());
    }

    private boolean wearReady() {
        return dataClient != null && messageClient != null && nodeClient != null;
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (!wearReady()) {
            titleView.setText("워치 연결 준비 안 됨");
            artistView.setText("Google Play 서비스를 확인해 주세요");
            statusView.setText("Wear OS 연결 오류");
            return;
        }
        try {
            dataClient.addListener(this);
            loadLatestState();
            requestState();
        } catch (RuntimeException e) {
            showStatus("폰과 연결할 수 없습니다");
        }
        if (playing) {
            ticker.removeCallbacks(tick);
            ticker.postDelayed(tick, 500);
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        ticker.removeCallbacks(tick);
        if (dataClient != null) {
            try {
                dataClient.removeListener(this);
            } catch (RuntimeException ignored) {
            }
        }
        super.onPause();
    }

    @Override
    public void onDataChanged(DataEventBuffer events) {
        try {
            int count = events.getCount();
            for (int i = 0; i < count; i++) {
                DataEvent event = events.get(i);
                if (event == null || event.getType() != DataEvent.TYPE_CHANGED) continue;
                DataItem item = event.getDataItem();
                if (item == null || !PATH_STATE.equals(item.getUri().getPath())) continue;
                byte[] data = DataMapItem.fromDataItem(item).getDataMap().getByteArray("json");
                if (data == null) continue;
                try {
                    final JSONObject next = new JSONObject(new String(data, StandardCharsets.UTF_8));
                    runOnUiThread(() -> {
                        if (resumed) applyState(next);
                    });
                } catch (JSONException ignored) {
                }
            }
        } finally {
            events.release();
        }
    }

    private void loadLatestState() {
        dataClient.getDataItems(Uri.parse("wear://*/musicmate/state")).addOnSuccessListener(buffer -> {
            try {
                JSONObject newest = null;
                long newestAt = 0;
                int count = buffer.getCount();
                for (int i = 0; i < count; i++) {
                    DataItem item = buffer.get(i);
                    if (item == null || !PATH_STATE.equals(item.getUri().getPath())) continue;
                    DataMap map = DataMapItem.fromDataItem(item).getDataMap();
                    byte[] data = map.getByteArray("json");
                    if (data == null) continue;
                    long updatedAt = map.getLong("updatedAt", 0);
                    if (newest == null || updatedAt > newestAt) {
                        try {
                            JSONObject parsed = new JSONObject(new String(data, StandardCharsets.UTF_8));
                            newest = parsed;
                            newestAt = updatedAt;
                        } catch (JSONException ignored) {
                        }
                    }
                }
                if (newest != null && resumed) {
                    final JSONObject state = newest;
                    runOnUiThread(() -> applyState(state));
                }
            } finally {
                buffer.release();
            }
        });
    }

    private void requestState() {
        if (!wearReady()) return;
        nodeClient.getConnectedNodes().addOnSuccessListener(nodes -> {
            boolean sent = false;
            for (Node node : nodes) {
                // 근거리(BT/Wi-Fi)뿐 아니라 LTE/클라우드로 연결된 워치에서도 명령이 가도록
                // isNearby 필터는 쓰지 않는다.
                messageClient.sendMessage(node.getId(), PATH_REQUEST, new byte[0]);
                sent = true;
            }
            if (!sent) {
                titleView.setText("폰 연결 대기 중");
                artistView.setText("폰과 가까이해 주세요");
                statusView.setText("블루투스 연결 대기");
            }
        });
    }

    private void sendCommand(JSONObject command) {
        if (!wearReady()) {
            showStatus("Google Play 서비스가 필요합니다");
            return;
        }
        byte[] payload = command.toString().getBytes(StandardCharsets.UTF_8);
        nodeClient.getConnectedNodes().addOnSuccessListener(nodes -> {
            if (nodes == null || nodes.isEmpty()) {
                showStatus("폰이 연결되어 있지 않습니다");
                return;
            }
            if (!available) {
                // 폰 앱 서비스가 꺼져 있으면 워치에서 폰 앱을 원격 실행하며 명령을 전달한다.
                launchPhoneApp(nodes.get(0).getId(), command);
                return;
            }
            for (Node node : nodes) {
                messageClient.sendMessage(node.getId(), PATH_COMMAND, payload);
            }
            ticker.postDelayed(() -> {
                if (resumed) requestState();
            }, 350);
        }).addOnFailureListener(e -> showStatus("폰으로 명령을 보내지 못했습니다"));
    }

    private void launchPhoneApp(String nodeId, JSONObject command) {
        try {
            Intent intent = new Intent("com.murse2000.youtubemusicmate.OPEN_FROM_WATCH");
            intent.setComponent(new ComponentName("com.murse2000.youtubemusicmate",
                    "com.murse2000.youtubemusicmate.MainActivity"));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            intent.putExtra("wear_command", command.toString());
            new RemoteActivityHelper(this).startRemoteActivity(intent, nodeId);
            showStatus("폰에서 MusicMate를 여는 중…");
        } catch (RuntimeException e) {
            showStatus("폰 앱을 열지 못했습니다");
        }
    }

    private void sendSimple(String cmd) {
        try {
            sendCommand(new JSONObject().put("cmd", cmd));
        } catch (JSONException ignored) {
        }
    }

    private void playScope(String scope, boolean shuffle) {
        try {
            sendCommand(new JSONObject().put("cmd", "play_scope").put("scope", scope).put("shuffle", shuffle));
        } catch (JSONException ignored) {
        }
    }

    private void showStatus(String message) {
        statusView.setText(message);
    }

    private void applyState(JSONObject next) {
        available = next.optBoolean("available", false);
        JSONObject track = available ? next.optJSONObject("track") : null;
        hasTrack = available && track != null;
        playing = next.optBoolean("playing", false);

        boolean shuffle = available && next.optBoolean("shuffle", false);
        int repeat = available ? next.optInt("repeat", 0) : 0;
        shuffleButton.setText(shuffle ? "셔플 켜짐" : "셔플 꺼짐");
        stylePill(shuffleButton, shuffle);
        repeatButton.setText(repeat == 1 ? "한 곡 반복" : repeat == 2 ? "전체 반복" : "반복 꺼짐");
        stylePill(repeatButton, repeat != 0);
        setEnabled(shuffleButton, available);
        setEnabled(repeatButton, available);

        if (!available) {
            titleView.setText("폰 연결 대기 중");
            artistView.setText("빠른 재생을 누르면 폰 앱이 열립니다");
            progressBar.setVisibility(View.GONE);
            timeView.setText("");
            statusView.setText("Galaxy Watch · Wear OS");
            setEnabled(previousButton, false);
            setEnabled(nextButton, false);
            setEnabled(playPauseButton, false);
            setEnabled(favoriteButton, false);
            setEnabled(savedButton, false);
            playPauseButton.setImageResource(android.R.drawable.ic_media_play);
            durationMs = 0;
            positionBaseMs = 0;
        } else if (!hasTrack) {
            titleView.setText("재생 중인 곡이 없습니다");
            artistView.setText("아래에서 바로 재생할 수 있습니다");
            progressBar.setVisibility(View.GONE);
            timeView.setText("");
            statusView.setText("폰과 연결됨");
            setEnabled(previousButton, false);
            setEnabled(nextButton, false);
            setEnabled(playPauseButton, false);
            setEnabled(favoriteButton, false);
            setEnabled(savedButton, false);
            playPauseButton.setImageResource(android.R.drawable.ic_media_play);
            durationMs = 0;
            positionBaseMs = 0;
        } else {
            titleView.setText(track.optString("title", ""));
            artistView.setText(track.optString("artist", ""));
            durationMs = Math.max(0, track.optLong("duration", 0));
            positionBaseMs = Math.max(0, next.optLong("position", 0));
            positionBaseElapsed = SystemClock.elapsedRealtime();
            progressBar.setVisibility(View.VISIBLE);
            progressBar.setMax((int) Math.max(1, durationMs / 1000));
            boolean favorite = track.optBoolean("favorite", false);
            favoriteButton.setText(favorite ? "♥ 즐겨찾기" : "♡ 즐겨찾기");
            stylePill(favoriteButton, favorite);
            boolean saved = track.optBoolean("saved", false);
            savedButton.setText(saved ? "✓ 차플리" : "＋ 차플리");
            stylePill(savedButton, saved);
            setEnabled(playPauseButton, true);
            setEnabled(favoriteButton, true);
            setEnabled(savedButton, true);
            setEnabled(previousButton, next.optBoolean("hasPrevious", false));
            setEnabled(nextButton, next.optBoolean("hasNext", false));
            playPauseButton.setImageResource(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play);
            playPauseButton.setContentDescription(playing ? "일시정지" : "재생");
            statusView.setText("폰과 연결됨");
        }
        // 빠른 재생은 폰 앱이 꺼져 있어도 폰 앱을 원격 실행할 수 있어야 하므로 항상 활성화한다.
        for (Button button : quickButtons) setEnabled(button, true);
        rebuildPlaylists(available ? next.optJSONArray("playlists") : null);
        ticker.removeCallbacks(tick);
        updateProgress();
        if (playing && hasTrack && resumed) ticker.postDelayed(tick, 500);
    }

    private void updateProgress() {
        if (!hasTrack) {
            progressBar.setProgress(0);
            timeView.setText("");
            return;
        }
        long elapsed = playing ? SystemClock.elapsedRealtime() - positionBaseElapsed : 0;
        long max = durationMs > 0 ? durationMs : Long.MAX_VALUE;
        long position = Math.max(0, Math.min(max, positionBaseMs + elapsed));
        if (durationMs > 0) progressBar.setProgress((int) (position / 1000));
        timeView.setText(formatTime(position) + (durationMs > 0 ? " / " + formatTime(durationMs) : ""));
        if (playing && resumed) ticker.postDelayed(tick, 500);
    }

    private static String formatTime(long millis) {
        long seconds = Math.max(0, millis / 1000);
        return String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60);
    }

    private void setEnabled(View view, boolean enabled) {
        view.setEnabled(enabled);
        view.setAlpha(enabled ? 1f : 0.35f);
    }

    private void stylePill(Button button, boolean selected) {
        button.setTextColor(selected ? COLOR_DARK : COLOR_TEXT);
        button.setBackground(roundRect(selected ? COLOR_PINK : COLOR_CARD, 19));
    }

    private void rebuildPlaylists(JSONArray playlists) {
        playlistsContainer.removeAllViews();
        if (playlists == null || playlists.length() == 0) return;
        playlistsContainer.addView(smallLabel("플레이리스트", true));
        for (int i = 0; i < playlists.length(); i++) {
            JSONObject item = playlists.optJSONObject(i);
            if (item == null) continue;
            String id = item.optString("id", "");
            if (id.isEmpty()) continue;
            String name = item.optString("name", "플레이리스트");
            Button button = pill(name + " · " + item.optInt("count", 0) + "곡", 10.5f,
                    v -> playScope("playlist:" + id, false));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(38));
            lp.setMargins(0, dp(3), 0, dp(3));
            button.setLayoutParams(lp);
            setEnabled(button, available);
            playlistsContainer.addView(button);
        }
    }

    private View buildContent() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(COLOR_BG);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(dp(14), dp(8), dp(14), dp(14));
        scroll.addView(content, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        content.addView(smallLabel("MUSICMATE", true));

        titleView = new TextView(this);
        titleView.setTextColor(COLOR_TEXT);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setGravity(Gravity.CENTER);
        titleView.setMaxLines(2);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        content.addView(titleView, fillWidth(2));

        artistView = new TextView(this);
        artistView.setTextColor(COLOR_MUTED);
        artistView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        artistView.setGravity(Gravity.CENTER);
        artistView.setSingleLine(true);
        artistView.setEllipsize(TextUtils.TruncateAt.END);
        content.addView(artistView, fillWidth(0));

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setIndeterminate(false);
        progressBar.setMax(100);
        progressBar.setProgressTintList(ColorStateList.valueOf(COLOR_PINK));
        progressBar.setProgressBackgroundTintList(ColorStateList.valueOf(0x33FFFFFF));
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(22));
        progressParams.setMargins(0, dp(6), 0, 0);
        progressBar.setLayoutParams(progressParams);
        content.addView(progressBar);

        timeView = new TextView(this);
        timeView.setTextColor(COLOR_MUTED);
        timeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        timeView.setGravity(Gravity.CENTER);
        content.addView(timeView, fillWidth(0));

        LinearLayout transportRow = makeRow();
        previousButton = transport(android.R.drawable.ic_media_previous, false, 40, "이전 곡",
                v -> sendSimple("previous"));
        playPauseButton = transport(android.R.drawable.ic_media_play, true, 52, "재생 또는 일시정지",
                v -> sendSimple("toggle"));
        nextButton = transport(android.R.drawable.ic_media_next, false, 40, "다음 곡",
                v -> sendSimple("next"));
        transportRow.addView(previousButton);
        transportRow.addView(playPauseButton);
        transportRow.addView(nextButton);
        content.addView(transportRow);

        LinearLayout modeRow = makeRow();
        shuffleButton = pill("셔플 꺼짐", 10.5f, v -> sendSimple("shuffle"));
        shuffleButton.setLayoutParams(weighted());
        repeatButton = pill("반복 꺼짐", 10.5f, v -> sendSimple("repeat"));
        repeatButton.setLayoutParams(weighted());
        modeRow.addView(shuffleButton);
        modeRow.addView(repeatButton);
        content.addView(modeRow);

        LinearLayout actionRow = makeRow();
        favoriteButton = pill("♡ 즐겨찾기", 10.5f, v -> sendSimple("favorite"));
        favoriteButton.setLayoutParams(weighted());
        savedButton = pill("＋ 차플리", 10.5f, v -> sendSimple("car_playlist"));
        savedButton.setLayoutParams(weighted());
        actionRow.addView(favoriteButton);
        actionRow.addView(savedButton);
        content.addView(actionRow);

        content.addView(smallLabel("빠른 재생", true));
        LinearLayout quickRow1 = makeRow();
        addQuick(quickRow1, "전체 곡", v -> playScope("all", false));
        addQuick(quickRow1, "최근 재생", v -> playScope("recentPlayed", false));
        content.addView(quickRow1);
        LinearLayout quickRow2 = makeRow();
        addQuick(quickRow2, "자주 듣는 곡", v -> playScope("topPlayed", false));
        addQuick(quickRow2, "즐겨찾기", v -> playScope("favorites", false));
        content.addView(quickRow2);
        LinearLayout quickRow3 = makeRow();
        addQuick(quickRow3, "셔플 전체 재생", v -> playScope("all", true));
        content.addView(quickRow3);

        playlistsContainer = new LinearLayout(this);
        playlistsContainer.setOrientation(LinearLayout.VERTICAL);
        playlistsContainer.setGravity(Gravity.CENTER_HORIZONTAL);
        playlistsContainer.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        content.addView(playlistsContainer);

        statusView = smallLabel("폰 연결 대기 중", false);
        content.addView(statusView);
        return scroll;
    }

    private Button addQuick(LinearLayout row, String label, View.OnClickListener click) {
        Button button = pill(label, 10.5f, click);
        button.setLayoutParams(weighted());
        row.addView(button);
        quickButtons.add(button);
        return button;
    }

    private LinearLayout makeRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private LinearLayout.LayoutParams fillWidth(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(topDp), 0, 0);
        return lp;
    }

    private LinearLayout.LayoutParams weighted() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(38), 1f);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        return lp;
    }

    private TextView smallLabel(String text, boolean accent) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        view.setTextColor(accent ? COLOR_PINK : COLOR_MUTED);
        view.setGravity(Gravity.CENTER);
        if (accent) view.setLetterSpacing(0.14f);
        view.setPadding(0, dp(7), 0, dp(2));
        return view;
    }

    private Button pill(String text, float sizeSp, View.OnClickListener click) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        button.setTextColor(COLOR_TEXT);
        button.setBackground(roundRect(COLOR_CARD, 19));
        button.setPadding(dp(8), 0, dp(8), 0);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setSingleLine(true);
        button.setEllipsize(TextUtils.TruncateAt.END);
        button.setStateListAnimator(null);
        button.setOnClickListener(click);
        return button;
    }

    private ImageButton transport(int iconRes, boolean primary, int sizeDp, String label,
                                  View.OnClickListener click) {
        ImageButton button = new ImageButton(this);
        button.setImageResource(iconRes);
        button.setContentDescription(label);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int size = dp(sizeDp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMargins(dp(5), dp(4), dp(5), dp(4));
        button.setLayoutParams(lp);
        GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.OVAL);
        background.setColor(primary ? COLOR_PINK : COLOR_CARD);
        button.setBackground(background);
        button.setColorFilter(primary ? COLOR_DARK : COLOR_TEXT);
        button.setPadding(dp(11), dp(11), dp(11), dp(11));
        button.setStateListAnimator(null);
        button.setOnClickListener(click);
        return button;
    }

    private GradientDrawable roundRect(int color, float radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setCornerRadius(dp(radiusDp));
        drawable.setColor(color);
        return drawable;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
