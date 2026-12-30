package com.murse2000.youtubemusicmate;

import android.content.*;
import android.net.*;
import android.provider.MediaStore;
import android.media.MediaMetadataRetriever;
import com.google.android.gms.tasks.Tasks;
import com.google.android.gms.wearable.Wearable;
import org.json.*;
import java.net.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Transfers {
    private final Context app;
    private final AudioLibrary library;
    final Consumer<String> report;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final java.util.concurrent.atomic.AtomicBoolean busy=new java.util.concurrent.atomic.AtomicBoolean();
    private volatile PcShare server;
    private static final int LIMIT=256*1024*1024;

    Transfers(Context c, Consumer<String> report) {
        app=c.getApplicationContext();
        library=AudioLibrary.get(app);
        this.report=report;
    }

    Consumer<Boolean> finished=success->{};
    boolean sharing() { return server!=null && !server.expired(); }
    void approve(boolean allow) { if(sharing()) server.approve(allow); }

    void close() {
        worker.shutdownNow();
        if(server!=null) server.close();
    }

    void run(String action,String scope) {
        if(action.equals("stop")) {
            if(server!=null) server.close();
            report.accept("PC 전송 닫힘");
            return;
        }
        if(!action.equals("start") && server!=null) server.close();
        if(!busy.compareAndSet(false,true)) { report.accept("전송이 진행 중입니다."); return; }
        worker.execute(()->{
            boolean success=false;
            try {
                if(!scope.equals("all") && !scope.equals("favorites") &&
                        !(scope.startsWith("playlist:") && library.playlist(scope.substring(9))!=null))
                    throw new IOException("선택한 목록이 없습니다.");
                List<AudioLibrary.Song> songs=library.queue(scope);
                if(action.equals("start")) {
                    if(server!=null) server.close();
                    server=new PcShare(app,songs,this);
                    if(worker.isShutdown()) server.close();
                    else server.start();
                    return;
                }
                if(!action.equals("restore") && songs.isEmpty()) throw new IOException("곡을 먼저 선택하세요.");
                switch(action) {
                    case "watch" -> watch(songs,scope);
                    case "upload","restore" -> dav(action,songs);
                }
                success=true;
            } catch(Exception e) {
                report.accept("전송 중단 · "+(e instanceof IOException ? e.getMessage() : e.getClass().getSimpleName()));
            } finally { busy.set(false); finished.accept(success); }
        });
    }

    InputStream open(AudioLibrary.Song song) throws IOException {
        InputStream in=app.getContentResolver().openInputStream(song.uri());
        if(in==null) throw new IOException("파일을 열 수 없습니다.");
        return in;
    }

    static long copy(InputStream in,OutputStream out,long length) throws IOException {
        byte[] buffer=new byte[65536];
        long total=0;
        while(length<0 || total<length) {
            if(Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            int n=in.read(buffer,0,length<0?buffer.length:(int)Math.min(length-total,buffer.length));
            if(n<0) break;
            total+=n;
            if(total>LIMIT) throw new IOException("곡당 최대 256MB입니다.");
            out.write(buffer,0,n);
        }
        if(total==0 || (length>=0 && total!=length)) throw new IOException("전송 길이 오류");
        return total;
    }

    private static String digest(File file) throws Exception {
        var hash=java.security.MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(file)) {
            byte[] block=new byte[65536];
            int count;
            while((count=in.read(block))>0) hash.update(block,0,count);
        }
        StringBuilder id=new StringBuilder();
        for(byte b:hash.digest()) id.append(String.format("%02x",b&255));
        return id.toString();
    }

    void receive(InputStream in,long length,String title,String expected) throws Exception {
        if(length>LIMIT) throw new IOException("파일 크기 초과");
        File file=File.createTempFile("received",".mp3",app.getCacheDir());
        try {
            try(OutputStream out=new FileOutputStream(file)) { copy(in,out,length); }
            String hash=digest(file);
            if(expected!=null && !expected.equals(hash)) throw new IOException("파일 검증 실패");
            SharedPreferences saved=app.getSharedPreferences("transfers",0);
            if(localExists(hash)) return;
            try(MediaMetadataRetriever metadata=new MediaMetadataRetriever()) {
                metadata.setDataSource(file.getAbsolutePath());
                if(!"audio/mpeg".equals(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)))
                    throw new IOException("MP3 파일만 지원합니다.");
            }
            ContentResolver resolver=app.getContentResolver();
            ContentValues row=new ContentValues();
            String safe=title.replaceAll("[^\\p{L}\\p{N} _-]","_").trim();
            if(safe.isEmpty()) safe="MusicMate";
            row.put("_display_name",safe.substring(0,Math.min(70,safe.length()))+".mp3");
            row.put("mime_type","audio/mpeg");
            row.put("relative_path","Download/YoutubeMusicMate/");
            row.put("is_pending",1);
            Uri uri=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,row);
            if(uri==null) throw new IOException("저장 실패");
            try {
                try(OutputStream out=resolver.openOutputStream(uri); InputStream src=new FileInputStream(file)) {
                    copy(src,out,file.length());
                }
                row.clear();
                row.put("is_pending",0);
                if(resolver.update(uri,row,null,null)!=1) throw new IOException("저장 실패");
                String id=library.acceptTransfer(uri,safe);
                saved.edit().putString(hash,id).apply();
            } catch(Exception e) { resolver.delete(uri,null,null); throw e; }
        } finally { file.delete(); }
    }

    private void watch(List<AudioLibrary.Song> songs,String scope) throws Exception {
        var nodes=Tasks.await(Wearable.getNodeClient(app).getConnectedNodes(),15,TimeUnit.SECONDS);
        if(nodes.size()!=1) throw new IOException("워치 한 대를 연결하세요.");
        var client=Wearable.getChannelClient(app);
        String name=scope.startsWith("playlist:")?library.playlist(scope.substring(9)).name():
                scope.equals("all")?"전체 곡":"즐겨찾기";
        int index=0, skipped=0;

        for(var song:songs) {
            report.accept("워치 "+(++index)+" / "+songs.size());
            File temp=File.createTempFile("watch",".mp3",app.getCacheDir());
            try {
                try(InputStream in=open(song); OutputStream out=new FileOutputStream(temp)) { copy(in,out,-1); }
                var channel=Tasks.await(client.openChannel(nodes.get(0).getId(),"/musicmate/audio/v2"),20,TimeUnit.SECONDS);
                android.os.Handler timer=new android.os.Handler(android.os.Looper.getMainLooper());
                Runnable abort=()->client.close(channel);
                timer.postDelayed(abort,600000L);
                try {
                    DataOutputStream out=new DataOutputStream(Tasks.await(client.getOutputStream(channel),20,TimeUnit.SECONDS));
                    String hash=digest(temp);
                    out.writeUTF(hash);
                    out.writeUTF(song.title());
                    out.writeLong(temp.length());
                    out.writeInt(index);
                    out.writeInt(songs.size());
                    out.writeUTF(scope);
                    out.writeUTF(name);
                    out.flush();
                    try(InputStream ack=Tasks.await(client.getInputStream(channel),20,TimeUnit.SECONDS)) {
                        int response=ack.read();
                        if(response==2) skipped++;
                        else if(response==0) {
                            try(InputStream src=new FileInputStream(temp)) { copy(src,out,temp.length()); }
                            out.flush();
                        } else throw new IOException("워치 앱을 v0.18 이상으로 업데이트하세요.");
                        if(ack.read()!=1) throw new IOException("워치 저장 실패");
                    }
                } finally { timer.removeCallbacks(abort); client.close(channel); }
            } finally { temp.delete(); }
        }
        report.accept("워치 저장 완료 · "+index+"곡 · 기존 "+skipped+"곡");
    }

    private HttpURLConnection request(String name,String method) throws Exception {
        SharedPreferences prefs=app.getSharedPreferences("music",0);
        String base=prefs.getString("webdavUrl","").trim();
        if(!base.endsWith("/") || !(base.startsWith("https://") || base.startsWith("http://10.0.2.2:") || base.startsWith("http://127.0.0.1:")))
            throw new IOException("WebDAV 폴더 주소를 https://로 시작하고 /로 끝나게 저장하세요.");
        URL url=new URL(base+name);
        if(url.getUserInfo()!=null || url.getQuery()!=null || url.getRef()!=null ||
                ("http".equals(url.getProtocol()) && !Arrays.asList("10.0.2.2","127.0.0.1").contains(url.getHost())))
            throw new IOException("WebDAV 주소 확인 필요");
        HttpURLConnection connection=(HttpURLConnection)url.openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setRequestMethod(method);
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(45000);
        String user=prefs.getString("webdavUser","");
        if(!user.isEmpty()) connection.setRequestProperty("Authorization","Basic "+Base64.getEncoder()
                .encodeToString((user+":"+CloudBackup.loadPassword(app)).getBytes(UTF_8)));
        return connection;
    }

    private void check(HttpURLConnection c) throws IOException {
        int code=c.getResponseCode();
        if(code<200 || code>=300) throw new IOException("WebDAV HTTP "+code);
    }

    private void put(String name,InputStream in,long length) throws Exception {
        HttpURLConnection c=request(name,"PUT");
        try {
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(length);
            c.setRequestProperty("Content-Type",name.endsWith(".mp3")?"audio/mpeg":"application/json");
            try(OutputStream out=c.getOutputStream()) { copy(in,out,length); }
            check(c);
        } finally { c.disconnect(); }
    }

    private boolean remoteExists(String hash,long length) throws Exception {
        HttpURLConnection c=request(hash+".mp3","HEAD");
        try {
            int code=c.getResponseCode();
            if(code==404 || code==405 || code==501) return false;
            check(c);
            return c.getContentLengthLong()==length;
        } finally { c.disconnect(); }
    }

    private boolean localExists(String hash) {
        var known=library.find(app.getSharedPreferences("transfers",0).getString(hash,""));
        if(known==null) return false;
        try(InputStream source=open(known)) {
            var digest=java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf=new byte[65536];
            int n;
            while((n=source.read(buf))>0) digest.update(buf,0,n);
            return String.format("%064x",new java.math.BigInteger(1,digest.digest())).equals(hash);
        } catch(Exception ignored) { return false; }
    }

    private void dav(String action,List<AudioLibrary.Song> songs) throws Exception {
        String name="musicmate-audio-v1.json";
        int skipped=0;
        JSONArray manifest=new JSONArray();
        if(action.equals("upload")) {
            for(var song:songs) {
                report.accept("백업 "+(manifest.length()+1)+" / "+songs.size());
                File file=File.createTempFile("dav",".mp3",app.getCacheDir());
                try {
                    try(InputStream in=open(song); OutputStream out=new FileOutputStream(file)) { copy(in,out,-1); }
                    String hash=digest(file);
                    if(remoteExists(hash,file.length())) skipped++;
                    else try(InputStream in=new FileInputStream(file)) { put(hash+".mp3",in,file.length()); }
                    manifest.put(new JSONObject().put("hash",hash).put("title",song.title()));
                    app.getSharedPreferences("transfers",0).edit().putString(hash,song.id()).apply();
                } finally { file.delete(); }
            }
            byte[] bytes=manifest.toString().getBytes(UTF_8);
            if(bytes.length>4194304) throw new IOException("목록 크기 초과");
            put(name,new ByteArrayInputStream(bytes),bytes.length);
        } else {
            HttpURLConnection c=request(name,"GET");
            try {
                check(c);
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                try(InputStream in=c.getInputStream()) {
                    byte[] block=new byte[8192];
                    int n;
                    while((n=in.read(block))>0) {
                        if(bytes.size()+n>4194304) throw new IOException("목록 크기 초과");
                        bytes.write(block,0,n);
                    }
                }
                manifest=new JSONArray(bytes.toString("UTF-8"));
            } finally { c.disconnect(); }
            for(int i=0;i<manifest.length();i++) {
                report.accept("복원 "+(i+1)+" / "+manifest.length());
                JSONObject entry=manifest.getJSONObject(i);
                String hash=entry.getString("hash");
                if(!hash.matches("[0-9a-f]{64}")) throw new IOException("목록 오류");
                if(localExists(hash)) { skipped++; continue; }
                c=request(hash+".mp3","GET");
                try {
                    check(c);
                    try(InputStream in=c.getInputStream()) { receive(in,c.getContentLengthLong(),entry.getString("title"),hash); }
                } finally { c.disconnect(); }
            }
        }
        report.accept("WebDAV 처리 완료 · "+manifest.length()+"곡 · 기존 "+skipped+"곡");
    }
}
