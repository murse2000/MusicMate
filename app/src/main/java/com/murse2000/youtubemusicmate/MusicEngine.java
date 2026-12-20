package com.murse2000.youtubemusicmate;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;

import androidx.documentfile.provider.DocumentFile;

import com.yausername.ffmpeg.FFmpeg;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.Arrays;
import java.util.HashSet;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;

final class MusicEngine {
    private static final String AGENT = "YoutubeMusicMate-Android/0.1.0";
    private static final String DOWNLOAD_PATH = Environment.DIRECTORY_DOWNLOADS + "/YoutubeMusicMate/";
    private static final Set<String> HOSTS = new HashSet<>(Arrays.asList("youtube.com", "www.youtube.com", "music.youtube.com", "m.youtube.com", "youtu.be"));
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final int MAX_IMAGE_BYTES = 5 * 1024 * 1024;
    private final Context context;
    private final YoutubeDL downloader = YoutubeDL.getInstance();
    private boolean initialized;

    record Track(String url, String title, String artist, String album, int duration, byte[] cover, String notice) {
        Track withDetails(String title, String artist, String album) {
            return new Track(url, title, artist, album, duration, cover, notice);
        }
    }

    record LyricsCandidate(long id, String title, String artist, String album, int duration, String plain, String synced) { }
    record PlaylistEntry(String id, String title, String artist, int duration) { }
    record PlaylistInfo(String title, java.util.List<PlaylistEntry> entries) { }
    record Saved(Uri uri, String name, String summary, String timedLyrics) { }
    record Lyrics(String text, String synced, String notice) { }
    interface Progress { void report(int percent, String message); }

    MusicEngine(Context context) { this.context = context; }

    private void initialize() throws Exception {
        if (initialized) return;
        SharedPreferences runtime = context.getSharedPreferences("runtime", Context.MODE_PRIVATE);
        if (!BuildConfig.YTDLP_VERSION.equals(runtime.getString("ytDlpVersion", ""))) {
            File script = new File(context.getNoBackupFilesDir(), "youtubedl-android/yt-dlp/yt-dlp");
            Files.deleteIfExists(script.toPath());
        }
        downloader.init(context);
        runtime.edit().putString("ytDlpVersion", BuildConfig.YTDLP_VERSION).apply();
        FFmpeg.getInstance().init(context);
        initialized = true;
    }

    static String videoUrl(String input) {
        URI parsed;
        try {
            parsed = URI.create(input.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("YouTube 또는 YouTube Music 영상 링크를 입력하세요.");
        }
        String scheme = parsed.getScheme() == null ? "" : parsed.getScheme().toLowerCase(Locale.ROOT);
        String host = parsed.getHost() == null ? "" : parsed.getHost().toLowerCase(Locale.ROOT);
        if ((!scheme.equals("https") && !scheme.equals("http")) || !HOSTS.contains(host)
                || parsed.getUserInfo() != null || (parsed.getPort() != -1 && parsed.getPort() != (scheme.equals("https") ? 443 : 80))) {
            throw new IllegalArgumentException("YouTube 또는 YouTube Music 영상 링크를 입력하세요.");
        }

        String path = parsed.getPath();
        String id = "";
        if (host.equals("youtu.be") && path.startsWith("/")) {
            id = path.substring(1);
        } else if (path.equals("/watch")) {
            String parameter = Uri.parse(parsed.toString()).getQueryParameter("v");
            id = parameter == null ? "" : parameter;
        } else if (path.startsWith("/shorts/") || path.startsWith("/live/")) {
            id = path.substring(path.lastIndexOf('/') + 1);
        }
        if (!VIDEO_ID.matcher(id).matches()) {
            throw new IllegalArgumentException("재생목록이나 채널 대신 개별 영상 링크를 입력하세요.");
        }
        return "https://www.youtube.com/watch?v=" + id;
    }

    static boolean looksLikePlaylist(String input) {
        try {
            playlistUrl(input);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    static String playlistUrl(String input) {
        URI parsed;
        try {
            parsed = URI.create(input.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("YouTube 또는 YouTube Music 링크를 입력하세요.");
        }
        String scheme = parsed.getScheme() == null ? "" : parsed.getScheme().toLowerCase(Locale.ROOT);
        String host = parsed.getHost() == null ? "" : parsed.getHost().toLowerCase(Locale.ROOT);
        if ((!scheme.equals("https") && !scheme.equals("http")) || !HOSTS.contains(host)
                || parsed.getUserInfo() != null || (parsed.getPort() != -1 && parsed.getPort() != (scheme.equals("https") ? 443 : 80))) {
            throw new IllegalArgumentException("YouTube 또는 YouTube Music 링크를 입력하세요.");
        }
        String list = Uri.parse(parsed.toString()).getQueryParameter("list");
        if (list == null || !list.matches("[A-Za-z0-9_-]+")) {
            throw new IllegalArgumentException("재생목록 링크가 아닙니다. 영상 링크나 재생목록 링크를 입력하세요.");
        }
        String video = Uri.parse(parsed.toString()).getQueryParameter("v");
        if (video != null && VIDEO_ID.matcher(video).matches()) {
            // 믹스(RD...) 링크는 watch 형식을 그대로 조회해야 한다.
            return "https://www.youtube.com/watch?v=" + video + "&list=" + list;
        }
        if (list.startsWith("RD") && list.length() > 2) {
            // playlist?list=RD... 형식의 믹스는 시드 영상 없이 조회할 수 없다.
            String seed = list.substring(2);
            if (VIDEO_ID.matcher(seed).matches()) {
                return "https://www.youtube.com/watch?v=" + seed + "&list=" + list;
            }
        }
        return "https://www.youtube.com/playlist?list=" + list;
    }

    private YoutubeDLRequest request(String url) {
        return request(url, true);
    }

    private YoutubeDLRequest request(String url, boolean noPlaylist) {
        YoutubeDLRequest request = new YoutubeDLRequest(url);
        request.addOption("--ignore-config");
        if (noPlaylist) request.addOption("--no-playlist");
        request.addOption("--socket-timeout", "15");
        request.addOption("--retries", "2");
        request.addOption("--fragment-retries", "2");
        return request;
    }

    PlaylistInfo inspectPlaylist(String playlistUrl) throws Exception {
        initialize();
        checkCancellation();
        YoutubeDLRequest request = request(playlistUrl, false);
        request.addOption("--dump-single-json");
        request.addOption("--flat-playlist");
        request.addOption("--skip-download");
        request.addOption("--ignore-no-formats-error");
        request.addOption("--playlist-end", "200");
        String raw;
        try {
            raw = downloader.execute(request, UUID.randomUUID().toString(), false, null).getOut();
        } catch (Exception first) {
            // 네트워크가 잠깐 흔들리는 경우 재생목록 조회를 한 번 더 시도한다.
            checkCancellation();
            raw = downloader.execute(request, UUID.randomUUID().toString(), false, null).getOut();
        }
        checkCancellation();
        JSONObject info = new JSONObject(raw);
        org.json.JSONArray entries = info.optJSONArray("entries");
        if (entries == null || entries.length() == 0) {
            throw new IllegalArgumentException("재생목록에서 곡을 찾지 못했습니다.");
        }
        java.util.List<PlaylistEntry> result = new java.util.ArrayList<>();
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.optJSONObject(i);
            if (entry == null) continue;
            String id = value(entry, "id");
            String title = value(entry, "title");
            if (!VIDEO_ID.matcher(id).matches() || title.isEmpty()
                    || title.equals("[Private video]") || title.equals("[Deleted video]")) continue;
            String artist = value(entry, "artist");
            if (artist.isEmpty()) artist = value(entry, "uploader");
            if (artist.isEmpty()) artist = value(entry, "channel");
            result.add(new PlaylistEntry(id, title, artist, Math.max(0, entry.optInt("duration"))));
        }
        if (result.isEmpty()) throw new IllegalArgumentException("재생목록에서 저장할 곡을 찾지 못했습니다.");
        String title = value(info, "title");
        return new PlaylistInfo(title.isEmpty() ? "재생목록" : title, result);
    }

    static String filenameForTrack(Track track) {
        return filename(track);
    }

    boolean existsInDestination(Track track, Uri folder) {
        String name = filename(track);
        try {
            if (folder == null) {
                try (Cursor cursor = context.getContentResolver().query(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        new String[] { MediaStore.Downloads._ID },
                        MediaStore.Downloads.DISPLAY_NAME + "=? AND "
                                + MediaStore.Downloads.RELATIVE_PATH + "=?",
                        new String[] { name, DOWNLOAD_PATH }, null)) {
                    return cursor != null && cursor.getCount() > 0;
                }
            }
            DocumentFile directory = DocumentFile.fromTreeUri(context, folder);
            return directory != null && directory.findFile(name) != null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    Track inspect(String url) throws Exception {
        initialize();
        checkCancellation();
        YoutubeDLRequest request = request(url);
        request.addOption("--dump-single-json");
        request.addOption("--skip-download");
        request.addOption("--ignore-no-formats-error");
        String raw = downloader.execute(request, UUID.randomUUID().toString(), false, null).getOut();
        checkCancellation();
        JSONObject info = new JSONObject(raw);
        String type = value(info, "_type");
        String live = value(info, "live_status");
        if (type.equals("playlist") || type.equals("multi_video")) throw new IllegalArgumentException("개별 영상 링크를 입력하세요.");
        if (info.optBoolean("is_live") || live.equals("is_live") || live.equals("is_upcoming")) {
            throw new IllegalArgumentException("진행 중이거나 예정된 라이브 방송은 저장할 수 없습니다.");
        }
        String title = value(info, "track");
        if (title.isEmpty()) title = value(info, "title");
        String artist = value(info, "artist");
        String album = value(info, "album");
        byte[] cover = thumbnail(value(info, "thumbnail"));
        checkCancellation();
        String notice = artist.isEmpty() ? "가수명을 입력하면 일반 가사를 조회할 수 있어요." : "";
        return new Track(url, title, artist, album, Math.max(0, info.optInt("duration")), cover, notice);
    }

    Saved save(Track track, Uri folder, Progress progress) throws Exception {
        initialize();
        checkCancellation();
        File work = Files.createTempDirectory(context.getCacheDir().toPath(), "musicmate-").toFile();
        try {
            progress.report(0, "음원을 다운로드하는 중…");
            File source = download(track.url(), work, progress);
            checkCancellation();
            progress.report(75, "MP3로 변환하는 중…");
            File converted = new File(work, "converted.mp3");
            convert(source, converted, track.duration(), progress);
            checkCancellation();
            progress.report(90, "일반 가사를 조회하는 중…");
            Lyrics lyrics = lookupLyrics(track.title(), track.artist(), track.album(), track.duration());
            checkCancellation();
            progress.report(96, "표지와 가사를 넣고 저장하는 중…");
            return publish(converted, folder, track, lyrics);
        } finally {
            File[] files = work.listFiles();
            if (files != null) for (File file : files) file.delete();
            work.delete();
        }
    }

    private File download(String url, File work, Progress progress) throws Exception {
        YoutubeDLRequest request = request(url);
        request.addOption("--match-filter", "live_status != is_live & live_status != is_upcoming");
        request.addOption("--format", "bestaudio/best");
        request.addOption("--newline");
        request.addOption("--progress");
        request.addOption("--no-simulate");
        request.addOption("--no-mtime");
        request.addOption("--progress-delta", "0.4");
        request.addOption("--output", new File(work, "source.%(ext)s").getAbsolutePath());
        String pathMarker = "MusicMateFile:";
        request.addOption("--print", "after_move:" + pathMarker + "%(filepath)s");
        int[] latest = {-1};
        String output = downloader.execute(request, UUID.randomUUID().toString(), false, (percent, eta, line) -> {
            int displayed = Math.min(74, (int) (percent * 0.74));
            if (displayed > latest[0]) {
                latest[0] = displayed;
                progress.report(displayed, "음원을 다운로드하는 중…");
            }
            return kotlin.Unit.INSTANCE;
        }).getOut();
        String path = null;
        for (String line : output.split("\\r?\\n")) {
            if (line.startsWith(pathMarker)) path = line.substring(pathMarker.length());
        }
        if (path == null) throw new IOException("다운로드한 음원이 없습니다.");
        File source = new File(path).getCanonicalFile();
        if (!work.getCanonicalFile().equals(source.getParentFile()) || !source.isFile() || source.length() == 0) {
            throw new IOException("다운로드한 음원을 읽을 수 없습니다.");
        }
        return source;
    }

    private void convert(File source, File mp3, int duration, Progress progress) throws Exception {
        convert(source, mp3, duration, progress, null);
    }

    private void convert(File source, File mp3, int duration, Progress progress, String qualityOverride) throws Exception {
        File ffmpeg = new File(context.getApplicationInfo().nativeLibraryDir, "libffmpeg.so");
        File packages = new File(context.getNoBackupFilesDir(), "youtubedl-android/packages");
        File ffmpegLibs = new File(packages, "ffmpeg/usr/lib");
        File pythonLibs = new File(packages, "python/usr/lib");
        SharedPreferences prefs = context.getSharedPreferences("music", Context.MODE_PRIVATE);
        String quality = qualityOverride != null ? qualityOverride : prefs.getString("downloadQuality", "vbr");
        boolean normalize = prefs.getBoolean("normalizeVolume", true);
        if (!"vbr".equals(quality) && !"320".equals(quality) && !"192".equals(quality) && !"128".equals(quality)) {
            quality = "vbr";
        }
        List<String> command = new ArrayList<>(Arrays.asList(ffmpeg.getAbsolutePath(),
                "-nostdin", "-hide_banner", "-loglevel", "error",
                "-i", source.getAbsolutePath(), "-map", "0:a:0", "-vn", "-map_metadata", "-1", "-codec:a", "libmp3lame"));
        if ("vbr".equals(quality)) {
            command.add("-q:a");
            command.add("0");
        } else {
            command.add("-b:a");
            command.add(quality + "k");
        }
        if (normalize) {
            // 곡마다 다른 음량을 -14 LUFS로 맞춰 차량에서 곡 전환 시 볼륨 차이를 줄인다.
            command.add("-af");
            command.add("loudnorm=I=-14:TP=-1.5:LRA=11");
            command.add("-ar");
            command.add("44100");
        }
        command.addAll(Arrays.asList("-id3v2_version", "0", "-write_id3v1", "0", "-progress", "pipe:1", mp3.getAbsolutePath()));
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.environment().put("LD_LIBRARY_PATH", ffmpegLibs.getAbsolutePath() + ":" + pythonLibs.getAbsolutePath());
        Process process = builder.redirectErrorStream(true).start();
        Thread reader = new Thread(() -> conversionProgress(process, duration, progress), "FFmpeg progress");
        reader.setDaemon(true);
        reader.start();
        try {
            if (process.waitFor() != 0 || !mp3.isFile() || mp3.length() == 0) {
                throw new IOException("MP3 변환을 완료하지 못했습니다.");
            }
            reader.join();
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
            }
        }
    }

    private static void conversionProgress(Process process, int duration, Progress progress) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            int latest = 75;
            String line;
            while ((line = reader.readLine()) != null) {
                if (duration > 0 && line.startsWith("out_time_us=") && !line.endsWith("N/A")) {
                    long micros = Long.parseLong(line.substring("out_time_us=".length()));
                    int percent = Math.min(89, 75 + (int) (14 * micros / (duration * 1_000_000L)));
                    if (percent > latest) {
                        latest = percent;
                        progress.report(percent, "MP3로 변환하는 중…");
                    }
                }
            }
        } catch (IOException | NumberFormatException ignored) { }
    }

    private Saved publish(File source, Uri folder, Track track, Lyrics lyrics) throws Exception {
        ContentResolver resolver = context.getContentResolver();
        String name = filename(track);
        Uri uri;
        if (folder == null) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, name);
            values.put(MediaStore.Downloads.MIME_TYPE, "audio/mpeg");
            values.put(MediaStore.Downloads.RELATIVE_PATH, DOWNLOAD_PATH);
            values.put(MediaStore.Downloads.IS_PENDING, 1);
            uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        } else {
            DocumentFile directory = DocumentFile.fromTreeUri(context, folder);
            if (directory == null || !directory.canWrite()) {
                throw new IOException("선택한 폴더에 쓸 수 없습니다. 저장 폴더를 다시 선택해 주세요.");
            }
            DocumentFile document = directory.createFile("audio/mpeg", name);
            uri = document == null ? null : document.getUri();
        }
        if (uri == null) throw new IOException("저장할 파일을 만들지 못했습니다.");

        boolean committed = false;
        try {
            try (OutputStream output = resolver.openOutputStream(uri, "w"); InputStream input = Files.newInputStream(source.toPath())) {
                if (output == null) throw new IOException("저장할 파일을 열지 못했습니다.");
                Id3Tag.write(output, track, lyrics.text());
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    checkCancellation();
                    output.write(buffer, 0, count);
                }
            }
            checkCancellation();
            if (folder == null) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Downloads.IS_PENDING, 0);
                if (resolver.update(uri, values, null, null) != 1) throw new IOException("MP3 저장을 완료하지 못했습니다.");
            }
            committed = true;
        } finally {
            if (!committed) {
                try { resolver.delete(uri, null, null); } catch (RuntimeException ignored) { }
            }
        }
        String cover = track.cover() == null ? "표지 없음" : "표지 포함";
        return new Saved(uri, displayName(resolver, uri, name), cover + " · " + lyrics.notice(), lyrics.synced());
    }

    Uri retag(Uri sourceUri, Track edited) throws Exception {
        return retag(sourceUri, edited, null);
    }

    Uri retag(Uri sourceUri, Track edited, String lyricsOverride) throws Exception {
        return retag(sourceUri, edited, lyricsOverride, null);
    }

    Uri retag(Uri sourceUri, Track edited, String lyricsOverride, byte[] coverOverride) throws Exception {
        initialize();
        checkCancellation();
        TrackDetails details = new TrackDetails(context);
        AudioLibrary.Song probe = new AudioLibrary.Song(
                "retag-" + sourceUri.hashCode(), sourceUri, edited.title(), edited.artist(), edited.album(), 0, 0,
                false, false, 0, 0);
        byte[] cover = coverOverride != null ? coverOverride : details.artwork(probe);
        String lyricsText = lyricsOverride != null ? lyricsOverride : details.lyrics(sourceUri);
        Track withCover = new Track(edited.url(), edited.title(), edited.artist(), edited.album(),
                edited.duration(), cover.length == 0 ? null : cover, "");
        File temp = File.createTempFile("retag-", ".mp3", context.getCacheDir());
        try {
            ContentResolver resolver = context.getContentResolver();
            try (InputStream in = resolver.openInputStream(sourceUri);
                 OutputStream out = Files.newOutputStream(temp.toPath())) {
                if (in == null) throw new IOException("파일을 읽을 수 없습니다.");
                byte[] header = new byte[10];
                int read = 0;
                while (read < 10) {
                    int count = in.read(header, read, 10 - read);
                    if (count < 0) break;
                    read += count;
                }
                Id3Tag.write(out, withCover, lyricsText);
                if (read == 10) skipFully(in, oldTagLength(header));
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    checkCancellation();
                    out.write(buffer, 0, count);
                }
            }
            checkCancellation();
            return copyRetagged(temp, sourceUri, filename(edited));
        } finally {
            temp.delete();
        }
    }

    private static long oldTagLength(byte[] header) {
        if (header.length < 10 || header[0] != 'I' || header[1] != 'D' || header[2] != '3') return 0;
        long size = ((header[6] & 0x7fL) << 21) | ((header[7] & 0x7fL) << 14)
                | ((header[8] & 0x7fL) << 7) | (header[9] & 0x7fL);
        return 10 + size + ((header[5] & 0x10) != 0 ? 10 : 0);
    }

    private static void skipFully(InputStream in, long count) throws IOException {
        long remaining = count;
        while (remaining > 0) {
            long skipped = in.skip(remaining);
            if (skipped <= 0) {
                if (in.read() < 0) break;
                skipped = 1;
            }
            remaining -= skipped;
        }
    }

    private Uri copyRetagged(File temp, Uri sourceUri, String newName) throws Exception {
        ContentResolver resolver = context.getContentResolver();
        String authority = sourceUri.getAuthority() == null ? "" : sourceUri.getAuthority();
        if (authority.contains("media")) {
            String relativePath = DOWNLOAD_PATH;
            try (Cursor cursor = resolver.query(sourceUri,
                    new String[] { MediaStore.Downloads.RELATIVE_PATH }, null, null, null)) {
                if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                    relativePath = cursor.getString(0);
                }
            }
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, newName);
            values.put(MediaStore.Downloads.MIME_TYPE, "audio/mpeg");
            values.put(MediaStore.Downloads.RELATIVE_PATH, relativePath);
            values.put(MediaStore.Downloads.IS_PENDING, 1);
            Uri created = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (created == null) throw new IOException("새 파일을 만들지 못했습니다.");
            boolean committed = false;
            try {
                try (OutputStream out = resolver.openOutputStream(created, "w");
                     InputStream in = Files.newInputStream(temp.toPath())) {
                    if (out == null) throw new IOException("새 파일을 열지 못했습니다.");
                    copyFully(in, out);
                }
                ContentValues done = new ContentValues();
                done.put(MediaStore.Downloads.IS_PENDING, 0);
                if (resolver.update(created, done, null, null) != 1) {
                    throw new IOException("MP3 저장을 완료하지 못했습니다.");
                }
                committed = true;
            } finally {
                if (!committed) {
                    try { resolver.delete(created, null, null); } catch (RuntimeException ignored) { }
                }
            }
            resolver.delete(sourceUri, null, null);
            return created;
        }
        DocumentFile source = DocumentFile.fromSingleUri(context, sourceUri);
        DocumentFile parent = source == null ? null : source.getParentFile();
        if (parent != null && parent.canWrite()) {
            DocumentFile created = parent.createFile("audio/mpeg", newName);
            if (created != null) {
                try (OutputStream out = resolver.openOutputStream(created.getUri(), "w");
                     InputStream in = Files.newInputStream(temp.toPath())) {
                    if (out == null) throw new IOException("새 파일을 열지 못했습니다.");
                    copyFully(in, out);
                }
                source.delete();
                return created.getUri();
            }
        }
        try (OutputStream out = resolver.openOutputStream(sourceUri, "wt");
             InputStream in = Files.newInputStream(temp.toPath())) {
            if (out == null) throw new IOException("파일을 열지 못했습니다.");
            copyFully(in, out);
        }
        return sourceUri;
    }

    private static void copyFully(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        int count;
        while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
    }

    // 이미 받아 둔 MP3를 현재 음질·음량 정규화 설정으로 다시 변환해 같은 자리에 교체한다.
    Saved reencode(Uri sourceUri, Track track, String lyricsText, Progress progress) throws Exception {
        return reencode(sourceUri, track, lyricsText, progress, null);
    }

    Saved reencode(Uri sourceUri, Track track, String lyricsText, Progress progress, String qualityOverride) throws Exception {
        initialize();
        checkCancellation();
        File work = Files.createTempDirectory(context.getCacheDir().toPath(), "musicmate-reencode-").toFile();
        try {
            File input = new File(work, "source.mp3");
            progress.report(0, "음원을 불러오는 중…");
            try (InputStream in = context.getContentResolver().openInputStream(sourceUri);
                 OutputStream out = Files.newOutputStream(input.toPath())) {
                if (in == null) throw new IOException("파일을 읽을 수 없습니다.");
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    checkCancellation();
                    out.write(buffer, 0, count);
                }
            }
            checkCancellation();
            File converted = new File(work, "converted.mp3");
            convert(input, converted, track.duration(), progress, qualityOverride);
            checkCancellation();
            progress.report(94, "파일을 저장하는 중…");
            return republish(converted, sourceUri, track, lyricsText == null ? "" : lyricsText);
        } finally {
            File[] files = work.listFiles();
            if (files != null) for (File file : files) file.delete();
            work.delete();
        }
    }

    private Saved republish(File converted, Uri sourceUri, Track track, String lyricsText) throws Exception {
        ContentResolver resolver = context.getContentResolver();
        String scheme = sourceUri.getScheme() == null ? "" : sourceUri.getScheme();
        if ("file".equals(scheme)) {
            File target = new File(sourceUri.getPath());
            try (OutputStream out = new FileOutputStream(target, false)) {
                writeTagged(converted, out, track, lyricsText);
            }
            return new Saved(sourceUri, target.getName(), "다시 변환됨", "");
        }
        String authority = sourceUri.getAuthority() == null ? "" : sourceUri.getAuthority();
        if (authority.contains("media")) {
            String relativePath = DOWNLOAD_PATH;
            String name = filename(track);
            try (Cursor cursor = resolver.query(sourceUri,
                    new String[] {MediaStore.Downloads.RELATIVE_PATH, MediaStore.Downloads.DISPLAY_NAME},
                    null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    if (!cursor.isNull(0)) {
                        String value = cursor.getString(0);
                        if (value != null && !value.isEmpty()) relativePath = value;
                    }
                    if (cursor.getColumnCount() > 1 && !cursor.isNull(1)) {
                        String value = cursor.getString(1);
                        if (value != null && !value.isEmpty()) name = value;
                    }
                }
            } catch (RuntimeException ignored) {
            }
            String tempName = "mm-reencode-" + System.nanoTime() + ".mp3";
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, tempName);
            values.put(MediaStore.Downloads.MIME_TYPE, "audio/mpeg");
            values.put(MediaStore.Downloads.RELATIVE_PATH, relativePath);
            values.put(MediaStore.Downloads.IS_PENDING, 1);
            Uri created = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (created == null) throw new IOException("새 파일을 만들지 못했습니다.");
            boolean committed = false;
            try {
                try (OutputStream out = resolver.openOutputStream(created, "w")) {
                    if (out == null) throw new IOException("새 파일을 열지 못했습니다.");
                    writeTagged(converted, out, track, lyricsText);
                }
                ContentValues done = new ContentValues();
                done.put(MediaStore.Downloads.IS_PENDING, 0);
                if (resolver.update(created, done, null, null) != 1) throw new IOException("MP3 저장을 완료하지 못했습니다.");
                committed = true;
            } finally {
                if (!committed) {
                    try {
                        resolver.delete(created, null, null);
                    } catch (RuntimeException ignored) {
                    }
                }
            }
            resolver.delete(sourceUri, null, null);
            try {
                ContentValues rename = new ContentValues();
                rename.put(MediaStore.Downloads.DISPLAY_NAME, name);
                resolver.update(created, rename, null, null);
            } catch (RuntimeException ignored) {
            }
            return new Saved(created, name, "다시 변환됨", "");
        }
        // SAF 문서 등: 재생 중이 아닌 곡만 이 경로로 들어온다(호출자가 현재 곡 제외).
        try (OutputStream out = resolver.openOutputStream(sourceUri, "wt")) {
            if (out == null) throw new IOException("파일을 열지 못했습니다.");
            writeTagged(converted, out, track, lyricsText);
        }
        return new Saved(sourceUri, filename(track), "다시 변환됨", "");
    }

    private static void writeTagged(File converted, OutputStream out, Track track, String lyricsText) throws IOException {
        Id3Tag.write(out, track, lyricsText);
        try (InputStream in = Files.newInputStream(converted.toPath())) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
        }
    }

    boolean deleteFile(Uri uri) {
        try {
            if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
                return new File(uri.getPath()).delete();
            }
            String authority = uri.getAuthority() == null ? "" : uri.getAuthority();
            if (authority.contains("media")) {
                return context.getContentResolver().delete(uri, null, null) > 0;
            }
            DocumentFile document = DocumentFile.fromSingleUri(context, uri);
            return document != null && document.delete();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String displayName(ContentResolver resolver, Uri uri, String fallback) {
        try (Cursor cursor = resolver.query(uri, new String[] { OpenableColumns.DISPLAY_NAME }, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getString(0);
        } catch (RuntimeException ignored) { }
        return fallback;
    }

    private static String filename(Track track) {
        String name = (track.artist().isEmpty() ? track.title() : track.artist() + " - " + track.title())
                .replaceAll("[<>:\"/\\\\|?*\\p{Cntrl}]", "_").replaceAll("^[ .]+|[ .]+$", "");
        int end = Math.min(120, name.codePointCount(0, name.length()));
        name = name.substring(0, name.offsetByCodePoints(0, end));
        while (name.getBytes(StandardCharsets.UTF_8).length > 180) {
            name = name.substring(0, name.offsetByCodePoints(name.length(), -1));
        }
        name = name.replaceAll("[ .]+$", "");
        return (name.isEmpty() ? "음악" : name) + ".mp3";
    }

    private static byte[] thumbnail(String source) {
        if (!source.startsWith("https://")) return null;
        try {
            byte[] raw = fetch(source, MAX_IMAGE_BYTES);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(raw, 0, raw.length, options);
            options.inSampleSize = 1;
            while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 960) options.inSampleSize *= 2;
            options.inJustDecodeBounds = false;
            Bitmap image = BitmapFactory.decodeByteArray(raw, 0, raw.length, options);
            if (image == null) return null;
            try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                return image.compress(Bitmap.CompressFormat.JPEG, 88, output) ? output.toByteArray() : null;
            } finally {
                image.recycle();
            }
        } catch (IOException ignored) {
            return null;
        }
    }

    java.util.List<LyricsCandidate> searchLyrics(String title, String artist, String album, int duration) throws Exception {
        Uri.Builder request = Uri.parse("https://lrclib.net/api/search").buildUpon()
                .appendQueryParameter("track_name", title);
        if (!artist.isEmpty()) request.appendQueryParameter("artist_name", artist);
        if (!album.isEmpty()) request.appendQueryParameter("album_name", album);
        if (duration > 0) request.appendQueryParameter("duration", String.valueOf(duration));
        try {
            org.json.JSONArray results = new org.json.JSONArray(
                    new String(fetch(request.build().toString(), 1024 * 1024), StandardCharsets.UTF_8));
            java.util.List<LyricsCandidate> candidates = new java.util.ArrayList<>();
            for (int i = 0; i < results.length() && candidates.size() < 10; i++) {
                JSONObject item = results.optJSONObject(i);
                if (item == null) continue;
                String plain = value(item, "plainLyrics");
                String synced = value(item, "syncedLyrics");
                if (plain.isEmpty() && synced.isEmpty()) continue;
                candidates.add(new LyricsCandidate(item.optLong("id"),
                        value(item, "trackName"), value(item, "artistName"), value(item, "albumName"),
                        Math.max(0, item.optInt("duration")), plain, synced));
            }
            return candidates;
        } catch (MissingResponse e) {
            return java.util.Collections.emptyList();
        }
    }

    static Lyrics lookupLyrics(String title, String artist, String album, int duration) {
        if (artist.isEmpty()) return new Lyrics("", "", "가수 정보가 없어 가사 없이 저장했습니다.");
        Uri.Builder request = Uri.parse("https://lrclib.net/api/get").buildUpon()
                .appendQueryParameter("track_name", title).appendQueryParameter("artist_name", artist);
        if (!album.isEmpty()) request.appendQueryParameter("album_name", album);
        if (duration > 0) request.appendQueryParameter("duration", String.valueOf(duration));
        try {
            JSONObject data = new JSONObject(new String(fetch(request.build().toString(), 512 * 1024), StandardCharsets.UTF_8));
            if (data.optBoolean("instrumental")) return new Lyrics("", "", "연주곡으로 등록되어 있습니다.");
            String plain = value(data, "plainLyrics");
            return new Lyrics(plain, value(data, "syncedLyrics"), plain.isEmpty() ? "등록된 일반 가사가 없습니다." : "일반 가사 포함");
        } catch (MissingResponse e) {
            return new Lyrics("", "", "일치하는 가사가 없습니다.");
        } catch (Exception e) {
            return new Lyrics("", "", "가사 서비스에 연결하지 못했습니다.");
        }
    }

    private static byte[] fetch(String address, int limit) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(10_000);
        connection.setRequestProperty("User-Agent", AGENT);
        try {
            if (connection.getResponseCode() == 404) throw new MissingResponse();
            try (InputStream stream = connection.getInputStream(); ByteArrayOutputStream content = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = stream.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted() || content.size() + read > limit) throw new IOException("Response interrupted or too large");
                    content.write(buffer, 0, read);
                }
                return content.toByteArray();
            }
        } finally {
            connection.disconnect();
        }
    }

    private static String value(JSONObject data, String key) {
        return data.isNull(key) ? "" : data.optString(key).trim();
    }

    static void checkCancellation() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }

    static String describe(Exception error) {
        String message = error.getMessage() == null ? "" : error.getMessage();
        String detail = message.toLowerCase(Locale.ROOT);
        if (message.matches("(?s)^(MP3 )?[가-힣].*")) return message;
        if (detail.contains("sign in") || detail.contains("403") || detail.contains("not a bot")) return "YouTube가 이 연결에서 영상 접근을 제한했습니다.";
        if (detail.contains("private video") || detail.contains("video unavailable")) return "비공개이거나 사용할 수 없는 영상입니다.";
        if (detail.contains("no video formats") || detail.contains("requested format")) return "이 영상에서 저장할 음원 형식을 찾지 못했습니다.";
        if (detail.contains("timed out") || detail.contains("network") || detail.contains("unable to download")) return "영상에 연결하지 못했습니다. 네트워크와 링크를 확인해 주세요.";
        if (detail.contains("permission") || detail.contains("no space")) return "저장 권한이나 기기의 여유 공간을 확인해 주세요.";
        return "작업을 완료하지 못했습니다. 잠시 후 다시 시도해 주세요.";
    }

    private static final class MissingResponse extends IOException { }
}
