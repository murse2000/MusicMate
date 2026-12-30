package com.murse2000.youtubemusicmate.wear;

import android.app.*;
import android.content.*;
import android.media.*;
import android.os.IBinder;
import java.io.*;
import java.util.*;

public final class OfflinePlayer extends Service {
    private MediaPlayer player;
    private String id="";
    private AudioFocusRequest focus;
    private final BroadcastReceiver unplug=new BroadcastReceiver(){
        public void onReceive(Context context,Intent intent) { pause(); }
    };

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("offline","워치 음악",NotificationManager.IMPORTANCE_LOW));
        focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setOnAudioFocusChangeListener(change->{if(change<0) pause();}).build();
        registerReceiver(unplug,new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
    }

    private void pause() {
        if(player!=null && player.isPlaying()) player.pause();
    }

    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        String action=intent.getAction();
        if("stop".equals(action)) { stopSelf(); return START_NOT_STICKY; }
        if("toggle".equals(action) && player!=null && player.isPlaying()) {
            pause();
            return START_NOT_STICKY;
        }
        String next=intent.getStringExtra("id");
        if(next==null) next=id;
        if(next.isEmpty() || "next".equals(action)) next=nextId();
        play(next);
        return START_NOT_STICKY;
    }

    static List<String> ordered(Context context) {
        Set<String> saved=new TreeSet<>(context.getSharedPreferences("offline",0).getAll().keySet());
        List<String> ids=new ArrayList<>();
        try {
            var prefs=context.getSharedPreferences("offline_order",0);
            String listKey=prefs.getString("selection","latest");
            var order=new org.json.JSONArray(prefs.getString(listKey,"[]"));
            for(int i=0;i<order.length();i++) {
                String key=order.getString(i);
                if(saved.remove(key)) ids.add(key);
            }
        } catch(org.json.JSONException ignored) {}
        if("latest".equals(context.getSharedPreferences("offline_order",0).getString("selection","latest"))) ids.addAll(saved);
        return ids;
    }

    private String nextId() {
        List<String> ids=ordered(this);
        return ids.isEmpty()?"":ids.get((ids.indexOf(id)+1)%ids.size());
    }

    private void play(String key) {
        String name=getSharedPreferences("offline",0).getString(key,"워치 음악");
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,WearMainActivity.class),PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,OfflinePlayer.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
        startForeground(17,new Notification.Builder(this,"offline").setContentTitle(name)
                .setContentText("워치에서 재생").setContentIntent(open).setSmallIcon(R.drawable.watch_icon)
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"정지",stop).build()).build());
        if(!key.matches("[a-f0-9]{64}") || getSystemService(AudioManager.class).requestAudioFocus(focus)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            stopSelf(); return;
        }
        try {
            if(player!=null && key.equals(id) && !player.isPlaying() && player.getCurrentPosition()<player.getDuration()) {
                player.start(); return;
            }
            if(player!=null) player.release();
            player=new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            id=key;
            player.setDataSource(new File(getFilesDir(),id+".mp3").getAbsolutePath());
            player.setOnCompletionListener(mp->{
                String next=nextId();
                if(next.equals(id)) stopSelf(); else play(next);
            });
            player.setOnErrorListener((mp,what,extra)->{stopSelf();return true;});
            player.prepare();
            player.start();
        } catch(Exception e) { stopSelf(); }
    }

    @Override public void onDestroy() {
        unregisterReceiver(unplug);
        getSystemService(AudioManager.class).abandonAudioFocusRequest(focus);
        if(player!=null) player.release();
        super.onDestroy();
    }
}
