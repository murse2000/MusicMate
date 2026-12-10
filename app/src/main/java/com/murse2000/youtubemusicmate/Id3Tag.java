package com.murse2000.youtubemusicmate;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

final class Id3Tag {
    private Id3Tag() { }

    static void write(OutputStream target, MusicEngine.Track track, String lyrics) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        DataOutputStream frames = new DataOutputStream(buffer);
        textFrame(frames, "TIT2", track.title());
        textFrame(frames, "TPE1", track.artist());
        textFrame(frames, "TALB", track.album());
        if (track.cover() != null) {
            frame(frames, "APIC", "\0image/jpeg\0\u0003\0".getBytes(StandardCharsets.ISO_8859_1), track.cover());
        }
        if (!lyrics.isEmpty()) {
            frame(frames, "USLT", new byte[] {1, 'u', 'n', 'd', (byte) 0xff, (byte) 0xfe, 0, 0}, utf16(lyrics));
        }

        target.write(new byte[] {'I', 'D', '3', 3, 0, 0});
        int size = buffer.size();
        for (int shift = 21; shift >= 0; shift -= 7) target.write((size >> shift) & 0x7f);
        buffer.writeTo(target);
    }

    private static void textFrame(DataOutputStream frames, String id, String value) throws IOException {
        if (!value.isEmpty()) frame(frames, id, new byte[] {1}, utf16(value));
    }

    private static byte[] utf16(String value) {
        return ("\uFEFF" + value.replace("\0", "")).getBytes(StandardCharsets.UTF_16LE);
    }

    private static void frame(DataOutputStream frames, String id, byte[] prefix, byte[] content) throws IOException {
        frames.writeBytes(id);
        frames.writeInt(prefix.length + content.length);
        frames.writeShort(0);
        frames.write(prefix);
        frames.write(content);
    }
}
