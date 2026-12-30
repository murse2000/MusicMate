package com.murse2000.youtubemusicmate.wear;

import com.google.android.gms.wearable.*;
import com.google.android.gms.tasks.Tasks;
import java.io.*;
import java.util.concurrent.TimeUnit;

public final class OfflineReceiver extends WearableListenerService {
    @Override public void onChannelOpened(ChannelClient.Channel channel) {
        if(!"/musicmate/audio/v2".equals(channel.getPath())) {
            Wearable.getChannelClient(this).close(channel);
            return;
        }
        ChannelClient client=Wearable.getChannelClient(this);
        File temp=null;
        try {
            DataInputStream in=new DataInputStream(Tasks.await(client.getInputStream(channel),20,TimeUnit.SECONDS));
            String id=in.readUTF(), title=in.readUTF();
            long size=in.readLong();
            int index=in.readInt(), count=in.readInt();
            String scope=in.readUTF(), name=in.readUTF();
            OutputStream response=Tasks.await(client.getOutputStream(channel),20,TimeUnit.SECONDS);
            if(index<1 || index>count) throw new IOException();
            if(!id.matches("[a-f0-9]{64}") || size<=0 || size>268435456)
                throw new IOException();
            File saved=new File(getFilesDir(),id+".mp3");
            boolean known=saved.isFile() && saved.length()==size;
            if(!known && size+10485760>getFilesDir().getUsableSpace()) throw new IOException();
            response.write(known?2:0);
            response.flush();
            if(!known) {
                temp=File.createTempFile("audio",".part",getFilesDir());
                var hash=java.security.MessageDigest.getInstance("SHA-256");
                try(OutputStream out=new FileOutputStream(temp)) {
                    byte[] buf=new byte[32768];
                    while(size>0) {
                        int n=in.read(buf,0,(int)Math.min(size,buf.length));
                        if(n<0) throw new EOFException();
                        hash.update(buf,0,n);
                        out.write(buf,0,n);
                        size-=n;
                    }
                }
                StringBuilder hex=new StringBuilder();
                for(byte b:hash.digest()) hex.append(String.format("%02x",b&255));
                if(!id.equals(hex.toString()) || !temp.renameTo(new File(getFilesDir(),id+".mp3"))) throw new IOException();
            }
            getSharedPreferences("offline",0).edit().putString(id,title).apply();
            var lists=getSharedPreferences("offline_order",0);
            org.json.JSONArray pending=index==1?new org.json.JSONArray():
                    new org.json.JSONArray(lists.getString("pending","[]"));
            if(pending.length()!=index-1) throw new IOException();
            pending.put(id);
            var editor=lists.edit().putString("pending",pending.toString());
            if(index==count) {
                editor.putString("latest",pending.toString()).putString("list:"+scope,pending.toString());
                getSharedPreferences("offline_names",0).edit().putString(scope,name).apply();
            }
            editor.apply();
            response.write(1);
            response.flush();
        } catch(Exception e) { client.close(channel); }
        finally { if(temp!=null) temp.delete(); }
    }
}
