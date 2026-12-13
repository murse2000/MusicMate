package com.murse2000.youtubemusicmate;

import android.Manifest;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import android.os.Process;

import java.io.FileNotFoundException;
import java.io.IOException;

public final class PlaybackArtworkProvider extends ContentProvider {
    private AudioLibrary library;
    private TrackDetails details;

    static Uri uri(Context context, AudioLibrary.Song song) {
        return uri(context, song, 0);
    }

    static Uri uri(Context context, AudioLibrary.Song song, int frame) {
        // 테마/효과/프레임을 쿼리에 포함해 차량 화면이 새 아트워크를 다시 불러오게 한다.
        android.content.SharedPreferences prefs =
                context.getSharedPreferences("music", Context.MODE_PRIVATE);
        String theme = prefs.getString("aaTheme", "auto");
        String effect = prefs.getString("bgEffect", "none");
        return Uri.parse("content://" + BuildConfig.APPLICATION_ID + ".artwork/" + song.id())
                .buildUpon().appendQueryParameter("design", "2").appendQueryParameter("theme", theme == null ? "auto" : theme)
                .appendQueryParameter("fx", effect == null ? "none" : effect)
                .appendQueryParameter("f", String.valueOf(frame)).build();
    }

    @Override public boolean onCreate() {
        Context context = getContext();
        if (context == null) return false;
        library = AudioLibrary.get(context);
        details = new TrackDetails(context);
        return true;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        Context context = getContext();
        if (context == null || !"r".equals(mode) || uri.getPathSegments().size() != 1) throw new FileNotFoundException();
        if (Binder.getCallingUid() != Process.myUid() && !"com.google.android.projection.gearhead".equals(getCallingPackage())
                && context.checkCallingPermission(Manifest.permission.MEDIA_CONTENT_CONTROL) != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException("Artwork is available only to trusted media controllers");
        }
        AudioLibrary.Song song = library.find(uri.getLastPathSegment());
        if (song == null) throw new FileNotFoundException();
        int frame = 0;
        try {
            frame = Integer.parseInt(uri.getQueryParameter("f"));
        } catch (Exception ignored) {
        }
        long token = Binder.clearCallingIdentity();
        byte[] image;
        try {
            image = details.squareArtwork(song, uri.getQueryParameter("theme"), uri.getQueryParameter("fx"), frame);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
        if (image.length == 0) throw new FileNotFoundException();
        return openPipeHelper(uri, "image/jpeg", null, image, (output, target, type, options, bytes) -> {
            try (ParcelFileDescriptor.AutoCloseOutputStream stream = new ParcelFileDescriptor.AutoCloseOutputStream(output)) {
                stream.write(bytes);
            } catch (IOException ignored) { }
        });
    }

    @Override public String getType(Uri uri) { return "image/jpeg"; }
    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] arguments, String sort) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] arguments) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] arguments) { throw new UnsupportedOperationException(); }
}
