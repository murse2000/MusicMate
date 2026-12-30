package com.murse2000.youtubemusicmate;

import android.app.*;
import android.content.*;
import android.os.*;
import java.util.function.Consumer;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class TransferService extends Service {
    private static final String CHANNEL="musicmate-transfers";
    private static final int ID=182;
    static volatile boolean running;
    private static volatile String latest="";
    static Consumer<String> listener;
    private Transfers task;
    private final Handler main=new Handler(Looper.getMainLooper());

    static String current(Context context) {
        if(!latest.isEmpty()) return latest;
        return context.getSharedPreferences(CHANNEL,0).contains("action")?"이전 전송이 중단됐습니다. 다시 시도하세요.":"";
    }

    static void start(Context c,String action,String scope) {
        if(running) { if(listener!=null) listener.accept(latest); return; }
        SharedPreferences prefs=c.getSharedPreferences(CHANNEL,0);
        if("retry".equals(action)) {
            action=prefs.getString("action","");
            scope=prefs.getString("scope","");
            if(!prefs.getString("endpoint","").equals(endpoint(c,action))) {
                if(listener!=null) listener.accept("서버 설정이 바뀌었습니다. 전송 대상을 다시 선택하세요.");
                return;
            }
        }
        if(!("upload".equals(action)||"restore".equals(action)||"watch".equals(action))) {
            if(listener!=null) listener.accept("다시 시도할 전송이 없습니다.");
            return;
        }
        prefs.edit().putString("action",action).putString("scope",scope)
            .putString("endpoint",endpoint(c,action)).apply();
        running=true;
        try {
            c.startForegroundService(new Intent(c,TransferService.class).setAction(action).putExtra("scope",scope));
        } catch(RuntimeException e) {
            running=false;
            if(listener!=null) listener.accept("앱을 연 상태에서 전송을 시작하세요.");
        }
    }

    private static String endpoint(Context c,String action) {
        if("watch".equals(action)) return "";
        SharedPreferences p=c.getSharedPreferences("music",0);
        return p.getString("webdavUrl","")+"\n"+p.getString("webdavUser","");
    }

    private Notification notice(String text) {
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b=new Notification.Builder(this,CHANNEL).setContentTitle("MusicMate · 음악 전송")
                .setSmallIcon(android.R.drawable.stat_sys_upload).setContentText(text)
                .setOnlyAlertOnce(true).setOngoing(true).setContentIntent(open);
        var matcher=java.util.regex.Pattern.compile("(\\d+) / (\\d+)").matcher(text);
        if(matcher.find()) b.setProgress(Integer.parseInt(matcher.group(2)),Integer.parseInt(matcher.group(1)),false);
        return b.build();
    }

    @Override public int onStartCommand(Intent intent,int flags,int id) {
        NotificationManager manager=getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,"음악 파일 전송",NotificationManager.IMPORTANCE_LOW));
        latest="전송 준비 중…";
        startForeground(ID,notice(latest));
        if(task!=null) return START_NOT_STICKY;
        task=new Transfers(this,message->main.post(()->{
            latest=message;
            if(listener!=null) listener.accept(message);
            if (manager.areNotificationsEnabled()) manager.notify(ID,notice(message));
        }));
        task.finished=success->main.post(()->{
            if(success) getSharedPreferences(CHANNEL,0).edit().clear().apply();
            stopSelf();
        });
        task.run(intent.getAction(),intent.getStringExtra("scope"));
        return START_NOT_STICKY;
    }
    @Override public void onTimeout(int startId,int type) { stopSelf(); }
    @Override public void onDestroy() {
        if(task!=null) task.close();
        main.removeCallbacksAndMessages(null);
        running=false;
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
