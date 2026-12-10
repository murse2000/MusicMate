package com.murse2000.youtubemusicmate;

import android.content.Context;
import android.net.Uri;
import android.util.AtomicFile;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

final class LyricsStore {
    private static final int MAX_BYTES = 256 * 1024;
    private static final Pattern TIMESTAMP = Pattern.compile("(?m)^\\h*\\[\\d{1,3}:[0-5]\\d(?:[.:]\\d{1,3})?]");

    record TimedLyrics(String value, String source) { }

    private final Context context;
    private final File directory;

    LyricsStore(Context context) {
        this.context = context;
        directory = new File(context.getNoBackupFilesDir(), "lyrics");
    }

    TimedLyrics get(String songId) {
        String local = read(songId, true);
        return local.isEmpty() ? new TimedLyrics(read(songId, false), "LRCLIB") : new TimedLyrics(local, "가져온 LRC");
    }

    TimedLyrics importFile(AudioLibrary.Song song, Uri uri) throws IOException {
        String lyrics;
        try (InputStream input = context.getContentResolver().openInputStream(uri);
             ByteArrayOutputStream content = new ByteArrayOutputStream()) {
            if (input == null) throw new IOException("가사 파일을 열 수 없습니다.");
            byte[] buffer = new byte[8192];
            int size;
            while ((size = input.read(buffer)) != -1) {
                if (content.size() + size > MAX_BYTES) throw new IOException("가사 파일이 너무 큽니다.");
                content.write(buffer, 0, size);
            }
            lyrics = decode(content.toByteArray()).replaceFirst("^\uFEFF", "");
        }
        if (!isTimed(lyrics)) throw new IOException("시간 정보가 들어 있는 LRC 파일을 선택하세요.");
        write(song.id(), lyrics, true);
        return new TimedLyrics(lyrics, "가져온 LRC");
    }

    void cacheOnline(String songId, String lyrics) {
        if (!isTimed(lyrics)) return;
        try { write(songId, lyrics, false); } catch (IOException ignored) { }
    }

    static boolean isTimed(String text) {
        return !text.isEmpty() && TIMESTAMP.matcher(text).find();
    }

    private String read(String songId, boolean local) {
        AtomicFile file = file(songId, local);
        try {
            return new String(file.readFully(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private void write(String songId, String lyrics, boolean local) throws IOException {
        byte[] bytes = lyrics.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES) throw new IOException("가사 파일이 너무 큽니다.");
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) throw new IOException("가사를 저장하지 못했습니다.");
        AtomicFile file = file(songId, local);
        FileOutputStream output = file.startWrite();
        try {
            output.write(bytes);
            file.finishWrite(output);
        } catch (IOException e) {
            file.failWrite(output);
            throw e;
        }
    }

    private AtomicFile file(String songId, boolean local) {
        return new AtomicFile(new File(directory, songId + (local ? "-local.lrc" : "-online.lrc")));
    }

    private static String decode(byte[] bytes) throws IOException {
        if (bytes.length >= 2 && ((bytes[0] == (byte) 255 && bytes[1] == (byte) 254)
                || (bytes[0] == (byte) 254 && bytes[1] == (byte) 255))) return new String(bytes, StandardCharsets.UTF_16);
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return Charset.forName("EUC-KR").newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        }
    }
}
