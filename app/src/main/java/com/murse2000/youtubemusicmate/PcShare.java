package com.murse2000.youtubemusicmate;

import android.content.Context;
import android.net.*;
import java.io.*;
import java.net.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

final class PcShare extends Thread {
    private final ServerSocket server;
    private final String path="/"+UUID.randomUUID().toString().replace("-","")+"/";
    private final List<AudioLibrary.Song> songs;
    private final Transfers owner;
    private volatile Socket active;

    PcShare(Context context,List<AudioLibrary.Song> songs,Transfers owner) throws IOException {
        this.songs=songs;
        this.owner=owner;
        ConnectivityManager cm=context.getSystemService(ConnectivityManager.class);
        Network network=cm.getActiveNetwork();
        NetworkCapabilities caps=cm.getNetworkCapabilities(network);
        LinkProperties props=cm.getLinkProperties(network);
        if(caps==null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || props==null)
            throw new IOException("Wi-Fi에 연결하세요.");
        for(LinkAddress link:props.getLinkAddresses()) {
            InetAddress ip=link.getAddress();
            if(ip instanceof Inet4Address && ip.isSiteLocalAddress()) {
                server=new ServerSocket(0,4,ip);
                return;
            }
        }
        throw new IOException("사설 IPv4 Wi-Fi가 필요합니다.");
    }

    private final String pin=String.format(Locale.ROOT,"%06d",new java.security.SecureRandom().nextInt(1000000));
    private volatile String cookie="", pending="";
    private volatile boolean authorized;
    private int attempts;

    boolean expired() { return server.isClosed(); }

    synchronized void approve(boolean accept) {
        if(pending.isEmpty()) return;
        if(!accept) {
            close();
            owner.report.accept("PC 연결을 거절했습니다.");
            return;
        }
        authorized=true;
        owner.report.accept("PC 연결 승인 · "+pending+" · 사용 후 닫으세요.");
        pending="";
    }

    private void prompt(OutputStream out,String text) throws IOException {
        respond(out,"200 OK","<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width'>"+
            "<body style='background:#181420;color:white;font:18px system-ui;padding:10vw'><h1>MusicMate</h1>"+
            "<p>"+text+"</p><form method=post action=pair><input type=password name=pin inputmode=numeric "+
            "pattern='[0-9]{6}' maxlength=6 required autocomplete=off><button>연결 요청</button></form>");
    }

    void close() {
        try { server.close(); } catch(IOException ignored) {}
        Socket socket=active;
        if(socket!=null) try { socket.close(); } catch(IOException ignored) {}
    }

    public void run() {
        owner.report.accept("http://"+server.getInetAddress().getHostAddress()+":"+server.getLocalPort()+path+"|"+pin);
        android.os.Handler timer=new android.os.Handler(android.os.Looper.getMainLooper());
        Runnable expire=()->{if(!server.isClosed()){close();owner.report.accept("PC 전송 만료");}};
        timer.postDelayed(expire,600000);
        while(!server.isClosed()) {
            try(Socket socket=server.accept()) {
                active=socket;
                socket.setSoTimeout(15000);
                if(!server.isClosed() && socket.getInetAddress().isSiteLocalAddress()) handle(socket);
            } catch(Exception ignored) {
            } finally { active=null; }
        }
        timer.removeCallbacks(expire);
    }

    private void handle(Socket socket) throws Exception {
        InputStream in=new BufferedInputStream(socket.getInputStream());
        OutputStream out=socket.getOutputStream();
        StringBuilder headers=new StringBuilder();
        while(headers.length()<8192) {
            int b=in.read();
            if(b<0) return;
            headers.append((char)b);
            int n=headers.length();
            if(n>=4 && headers.substring(n-4).equals("\r\n\r\n")) break;
        }
        if(headers.length()>=8192) return;
        String[] lines=headers.toString().split("\r\n");
        String[] request=lines[0].split(" ");
        if(request.length!=3 || !request[1].startsWith(path)) return;
        String file=request[1].substring(path.length());
        long length=-1;
        String filename="MusicMate",token="";
        for(String line:lines) {
            int colon=line.indexOf(':');
            if(colon<0) continue;
            String value=line.substring(colon+1).trim();
            switch(line.substring(0,colon).toLowerCase(Locale.ROOT)) {
                case "cookie" -> {
                    for(String part:value.split(";")) if(part.trim().startsWith("mm18=")) token=part.trim().substring(5);
                }
                case "content-length" -> length=Long.parseLong(value);
                case "x-musicmate" -> filename=URLDecoder.decode(value,"UTF-8").replaceFirst("(?i)\\.mp3$","");
                case "origin" -> { if(!value.equals("http://"+server.getInetAddress().getHostAddress()+":"+server.getLocalPort())) return; }
            }
        }
        if(cookie.isEmpty() || !cookie.equals(token)) {
            if(!cookie.isEmpty()) { respond(out,"403 Forbidden","이미 연결 중입니다."); return; }
            if(file.isEmpty() && request[0].equals("GET")) { prompt(out,"휴대전화의 6자리 코드를 입력하세요."); return; }
            if(file.equals("pair") && request[0].equals("POST") && length==10) {
                byte[] form=new byte[10];
                new DataInputStream(in).readFully(form);
                if(new String(form,UTF_8).equals("pin="+pin)) {
                    cookie=UUID.randomUUID().toString();
                    pending=socket.getInetAddress().getHostAddress();
                    owner.report.accept("승인 요청|"+pending);
                    out.write(("HTTP/1.1 303 See Other\r\nLocation: "+path+"\r\nSet-Cookie: mm18="+cookie+
                        "; Path="+path+"; HttpOnly; SameSite=Strict; Max-Age=600\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes(UTF_8));
                    return;
                }
                if(++attempts>=5) { close(); owner.report.accept("인증 실패 5회 · 다시 열어 주세요."); return; }
                prompt(out,"코드를 다시 확인하세요.");
                return;
            }
            respond(out,"403 Forbidden","인증이 필요합니다.");
            return;
        }
        if(!authorized) {
            respond(out,"200 OK","<meta charset=utf-8><meta http-equiv=refresh content=2><h2>휴대전화에서 연결을 승인하세요.</h2>");
            return;
        }
        if(request[0].equals("POST") && file.equals("send") && length>0) {
            try {
                owner.receive(in,length,filename,null);
                respond(out,"200 OK","등록 완료");
            } catch(Exception e) { respond(out,"400 Bad Request","MP3 형식과 크기를 확인하세요."); }
        } else if(request[0].equals("GET") && file.matches("[0-9]+[.]mp3")) {
            int i=Integer.parseInt(file.substring(0,file.length()-4));
            try(InputStream audio=owner.open(songs.get(i))) {
                out.write(("HTTP/1.1 200 OK\r\nContent-Type: audio/mpeg\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes(UTF_8));
                Transfers.copy(audio,out,-1);
            }
        } else if(request[0].equals("GET") && file.isEmpty()) {
            StringBuilder html=new StringBuilder("""
                <!doctype html><html lang="ko"><meta charset="utf-8"><title>MusicMate</title>
                <style>body{font:16px system-ui;background:#191421;color:#fdf6ff;max-width:700px;margin:8vh auto;padding:24px}
                a,button{color:#ffc9de}a{display:block;padding:12px;border-bottom:1px solid #48384a}
                button{padding:12px 24px;background:#65324d;border:0;border-radius:22px}</style>
                <h1>MusicMate</h1><p>휴대전화로 보내기 · MP3 한 곡당 최대 256MB</p>
                <input type=file accept=".mp3" multiple id="files"><button id="go">전송</button><p id="status"></p>
                <script>document.querySelector('#go').onclick=async function(){
                this.disabled=true;const info=document.querySelector('#status');info.textContent='';
                try{for(const f of document.querySelector('#files').files){
                const r=await fetch('send',{method:'POST',headers:{'X-MusicMate':encodeURIComponent(f.name)},body:f});
                info.textContent+=f.name+' · '+await r.text()+' ';}}
                catch{info.textContent+=' 연결을 확인하세요.'}finally{this.disabled=false}}</script>
                <h2>PC에 저장</h2>
                """);
            int i=0;
            for(var song:songs) {
                String title=android.text.TextUtils.htmlEncode(song.title());
                html.append("<a href=\"").append(i++).append(".mp3\" download=\"").append(title)
                    .append(".mp3\">").append(title).append("</a>");
            }
            respond(out,"200 OK",html.toString());
        }
    }

    private void respond(OutputStream out,String status,String body) throws IOException {
        out.write(("HTTP/1.1 "+status+"\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n"+body).getBytes(UTF_8));
    }
}
