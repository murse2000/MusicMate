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

    static Uri uri(AudioLibrary.Song song) {
        return Uri.parse("content://" + BuildConfig.APPLICATION_ID + ".artwork/" + song.id());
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
        long token = Binder.clearCallingIdentity();
        byte[] image;
        try {
            image = details.squareArtwork(song);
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
