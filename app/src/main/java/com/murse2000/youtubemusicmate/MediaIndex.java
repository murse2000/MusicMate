package com.murse2000.youtubemusicmate;

import android.content.*;
import android.database.sqlite.*;
import android.system.Os;
import java.io.File;
import java.util.*;
import org.json.JSONArray;

final class MediaIndex extends SQLiteOpenHelper {
    private final Context app;
    private static MediaIndex singleton;
    static synchronized MediaIndex get(Context context) {
        if(singleton==null) singleton=new MediaIndex(context.getApplicationContext());
        return singleton;
    }
    private MediaIndex(Context c) {
        super(c,"media-index.db",null,1);
        app=c;
        setWriteAheadLoggingEnabled(true);
    }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE media(id TEXT PRIMARY KEY, audio TEXT, wave TEXT, lyrics TEXT, words TEXT)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion) {}

    private String stamp(AudioLibrary.Song song) {
        String key=song.uri()+"|"+song.duration()+"|"+song.addedAt();
        try(var fd=app.getContentResolver().openFileDescriptor(song.uri(),"r")) {
            var stat=Os.fstat(fd.getFileDescriptor());
            return key+"|"+stat.st_size+"|"+stat.st_mtim.tv_sec+"|"+stat.st_mtim.tv_nsec;
        } catch(Exception ignored) { return key; }
    }

    private String cached(String id,String column,String key,String field) {
        try(var cursor=getReadableDatabase().rawQuery("SELECT "+field+" FROM media WHERE id=? AND "+column+"=?",new String[]{id,key})) {
            return cursor.moveToFirst()?cursor.getString(0):null;
        }
    }
    private void put(String id,String column,String key,String field,String value) {
        SQLiteDatabase db=getWritableDatabase();
        db.execSQL("INSERT OR IGNORE INTO media(id) VALUES(?)",new Object[]{id});
        ContentValues row=new ContentValues();
        row.put(column,key);
        row.put(field,value);
        db.update("media",row,"id=?",new String[]{id});
    }

    String waveform(AudioLibrary.Song song) {
        String key=stamp(song);
        String data=cached(song.id(),"audio",key,"wave");
        if(data!=null) return data;
        data=Wave.analyze(app,song);
        if(data!=null) put(song.id(),"audio",key,"wave",data);
        return data;
    }

    JSONArray search(List<AudioLibrary.Song> songs,LyricsStore store,TrackDetails details,String query) {
        Set<String> live=new HashSet<>();
        File dir=new File(app.getNoBackupFilesDir(),"lyrics");
        for(var song:songs) {
            if(Thread.currentThread().isInterrupted()) return null;
            live.add(song.id());
            String key=stamp(song);
            for(String suffix:new String[]{"-local.lrc","-online.lrc"}) {
                File lrc=new File(dir,song.id()+suffix);
                key+="|"+lrc.lastModified()+":"+lrc.length();
            }
            if(cached(song.id(),"lyrics",key,"1")!=null) continue;
            String words=store.get(song.id()).value()+"\n"+details.lyrics(song.uri());
            put(song.id(),"lyrics",key,"words",words.replaceAll("\\[[^\\]]*\\]|<[^>]*>|\\s+","").toLowerCase(Locale.ROOT));
        }
        JSONArray ids=new JSONArray();
        try(var rows=getReadableDatabase().rawQuery("SELECT id FROM media WHERE instr(words,?)>0",
                new String[]{query.toLowerCase(Locale.ROOT).replaceAll("\\s+","")})) {
            while(rows.moveToNext()) if(live.contains(rows.getString(0))) ids.put(rows.getString(0));
        }
        return ids;
    }
}
