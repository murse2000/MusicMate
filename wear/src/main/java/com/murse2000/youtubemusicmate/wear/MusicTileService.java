package com.murse2000.youtubemusicmate.wear;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.wear.protolayout.ActionBuilders;
import androidx.wear.protolayout.ColorBuilders;
import androidx.wear.protolayout.DimensionBuilders;
import androidx.wear.protolayout.LayoutElementBuilders;
import androidx.wear.protolayout.ModifiersBuilders;
import androidx.wear.protolayout.TimelineBuilders;
import androidx.wear.tiles.RequestBuilders;
import androidx.wear.tiles.TileBuilders;
import androidx.wear.tiles.TileService;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

/**
 * 워치 타일: 현재 곡 표시와 이전/재생·일시정지/다음 버튼을 제공한다.
 */
public final class MusicTileService extends TileService {
    @Override
    protected ListenableFuture<TileBuilders.Tile> onTileRequest(RequestBuilders.TileRequest requestParams) {
        return Futures.immediateFuture(buildTile());
    }

    private TileBuilders.Tile buildTile() {
        SharedPreferences prefs = getSharedPreferences("watch_state", Context.MODE_PRIVATE);
        String title = prefs.getString("title", "MusicMate");
        String artist = prefs.getString("artist", "폰 앱과 연결해 주세요");
        boolean playing = prefs.getBoolean("playing", false);
        boolean hasTrack = prefs.getBoolean("has_track", false);
        if (!hasTrack) title = "MusicMate";
        LayoutElementBuilders.Column.Builder column = new LayoutElementBuilders.Column.Builder()
                .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                .setModifiers(new ModifiersBuilders.Modifiers.Builder()
                        .setBackground(new ModifiersBuilders.Background.Builder()
                                .setColor(new ColorBuilders.ColorProp.Builder(0xFF17121F).build())
                                .setCorner(new ModifiersBuilders.Corner.Builder()
                                        .setRadius(new DimensionBuilders.DpProp.Builder(24f).build()).build())
                                .build())
                        .setPadding(new ModifiersBuilders.Padding.Builder()
                                .setAll(new DimensionBuilders.DpProp.Builder(12f).build()).build())
                        .setClickable(new ModifiersBuilders.Clickable.Builder()
                                .setId("open")
                                .setOnClick(launchActivity(0xFF17121F, ""))
                                .build())
                        .build());
        column.addContent(text("MUSICMATE", 11f, 0xFFFF9CBB, true));
        column.addContent(text(title, 16f, 0xFFFFFFFF, true));
        column.addContent(text(artist, 12f, 0xFFBBAFC4, false));
        column.addContent(spacer(8f));
        LayoutElementBuilders.Row.Builder row = new LayoutElementBuilders.Row.Builder()
                .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER);
        row.addContent(tileButton("이전", "previous", 0xFF2B2333, 0xFFFFFFFF));
        row.addContent(spacerWidth(4f));
        row.addContent(tileButton(playing ? "일시정지" : "재생", "toggle", 0xFFFF9CBB, 0xFF22121B));
        row.addContent(spacerWidth(4f));
        row.addContent(tileButton("다음", "next", 0xFF2B2333, 0xFFFFFFFF));
        column.addContent(row.build());
        TimelineBuilders.Timeline timeline = new TimelineBuilders.Timeline.Builder()
                .addTimelineEntry(TimelineBuilders.TimelineEntry.fromLayoutElement(column.build()))
                .build();
        return new TileBuilders.Tile.Builder()
                .setTileTimeline(timeline)
                .setResourcesVersion("1")
                .build();
    }

    private LayoutElementBuilders.Text tileButton(String label, String cmd, int background, int color) {
        return new LayoutElementBuilders.Text.Builder()
                .setText(label)
                .setMaxLines(1)
                .setFontStyle(new LayoutElementBuilders.FontStyle.Builder()
                        .setSize(new DimensionBuilders.SpProp.Builder().setValue(13f).build())
                        .setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD)
                        .setColor(new ColorBuilders.ColorProp.Builder(color).build())
                        .build())
                .setModifiers(new ModifiersBuilders.Modifiers.Builder()
                        .setBackground(new ModifiersBuilders.Background.Builder()
                                .setColor(new ColorBuilders.ColorProp.Builder(background).build())
                                .setCorner(new ModifiersBuilders.Corner.Builder()
                                        .setRadius(new DimensionBuilders.DpProp.Builder(15f).build()).build())
                                .build())
                        .setPadding(new ModifiersBuilders.Padding.Builder()
                                .setStart(new DimensionBuilders.DpProp.Builder(10f).build())
                                .setEnd(new DimensionBuilders.DpProp.Builder(10f).build())
                                .setTop(new DimensionBuilders.DpProp.Builder(6f).build())
                                .setBottom(new DimensionBuilders.DpProp.Builder(6f).build())
                                .build())
                        .setClickable(new ModifiersBuilders.Clickable.Builder()
                                .setId(cmd)
                                .setOnClick(launchActivity(background, cmd))
                                .build())
                        .build())
                .build();
    }

    private ActionBuilders.Action launchActivity(int background, String cmd) {
        ActionBuilders.AndroidActivity.Builder activity = new ActionBuilders.AndroidActivity.Builder()
                .setPackageName(getPackageName())
                .setClassName(cmd.isEmpty() ? WearMainActivity.class.getName() : WearTileActionActivity.class.getName());
        if (!cmd.isEmpty()) {
            activity.addKeyToExtraMapping("cmd",
                    new ActionBuilders.AndroidStringExtra.Builder().setValue(cmd).build());
        }
        return new ActionBuilders.LaunchAction.Builder().setAndroidActivity(activity.build()).build();
    }

    private LayoutElementBuilders.Text text(String value, float sizeSp, int color, boolean bold) {
        return new LayoutElementBuilders.Text.Builder()
                .setText(value)
                .setMaxLines(1)
                .setOverflow(LayoutElementBuilders.TEXT_OVERFLOW_ELLIPSIZE_END)
                .setFontStyle(new LayoutElementBuilders.FontStyle.Builder()
                        .setSize(new DimensionBuilders.SpProp.Builder().setValue(sizeSp).build())
                        .setWeight(bold ? LayoutElementBuilders.FONT_WEIGHT_BOLD : LayoutElementBuilders.FONT_WEIGHT_NORMAL)
                        .setColor(new ColorBuilders.ColorProp.Builder(color).build())
                        .build())
                .build();
    }

    private LayoutElementBuilders.Spacer spacer(float dp) {
        return new LayoutElementBuilders.Spacer.Builder()
                .setHeight(new DimensionBuilders.DpProp.Builder(dp).build()).build();
    }

    private LayoutElementBuilders.Spacer spacerWidth(float dp) {
        return new LayoutElementBuilders.Spacer.Builder()
                .setWidth(new DimensionBuilders.DpProp.Builder(dp).build()).build();
    }
}
