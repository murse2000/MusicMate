package com.murse2000.youtubemusicmate;

import android.content.Context;
import android.media.*;
import java.nio.*;
import org.json.*;

final class Wave {
    static String analyze(Context context, AudioLibrary.Song song) {
        MediaExtractor source = new MediaExtractor();
        MediaCodec decoder = null;
        try {
            source.setDataSource(context,song.uri(),null);
            int index=0;
            while(!source.getTrackFormat(index).getString(MediaFormat.KEY_MIME).startsWith("audio/")) index++;
            MediaFormat format=source.getTrackFormat(index);
            long duration=format.containsKey(MediaFormat.KEY_DURATION)?format.getLong(MediaFormat.KEY_DURATION):song.duration()*1000;
            if(duration<=0) return null;
            source.selectTrack(index);
            decoder=MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            decoder.configure(format,null,null,0);
            decoder.start();
            int[] peaks=new int[96];
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            boolean end=false;
            int idle=0, max=1;
            while(!Thread.currentThread().isInterrupted() && idle++<300) {
                int input=end?-1:decoder.dequeueInputBuffer(5000);
                if(input>=0) {
                    int size=source.readSampleData(decoder.getInputBuffer(input),0);
                    end=size<0;
                    decoder.queueInputBuffer(input,0,Math.max(size,0),end?0:source.getSampleTime(),end?MediaCodec.BUFFER_FLAG_END_OF_STREAM:0);
                    if(!end) source.advance();
                }
                int output=decoder.dequeueOutputBuffer(info,5000);
                if(output<0) continue;
                idle=0;
                int bin=(int)Math.max(0,Math.min(95,info.presentationTimeUs*96/duration));
                ByteBuffer pcm=decoder.getOutputBuffer(output).order(ByteOrder.nativeOrder());
                for(int i=info.offset;i<info.offset+info.size-1;i+=16)
                    peaks[bin]=Math.max(peaks[bin],Math.abs((int)pcm.getShort(i)));
                max=Math.max(max,peaks[bin]);
                decoder.releaseOutputBuffer(output,false);
                if((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0) {
                    JSONArray bars=new JSONArray();
                    for(int peak:peaks) bars.put(Math.round(18.0*peak/max));
                    return new JSONObject().put("id",song.id()).put("peaks",bars).toString();
                }
            }
        } catch(Exception ignored) {
            // Leave the seek bar usable when a decoder is unavailable.
        } finally {
            if(decoder!=null) decoder.release();
            source.release();
        }
        return null;
    }
}
