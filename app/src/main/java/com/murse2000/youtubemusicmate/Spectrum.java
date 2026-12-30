package com.murse2000.youtubemusicmate;

import android.content.Context;
import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.audio.*;
import java.nio.*;
import java.util.Arrays;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class Spectrum extends DefaultRenderersFactory implements TeeAudioProcessor.AudioBufferSink {
    private static volatile long requested;
    private static volatile String latest="[]";
    static String sample() {
        requested=android.os.SystemClock.elapsedRealtime();
        return latest;
    }

    private int stride;
    private int count;
    private final double[] coefficients=new double[20];
    private final double[] values=new double[1024];
    private final int[] bars=new int[20];
    private long last;

    Spectrum(Context c) { super(c); }

    @Override protected AudioSink buildAudioSink(Context context,boolean floats,boolean params) {
        return new DefaultAudioSink.Builder(context).setEnableFloatOutput(false)
            .setEnableAudioOutputPlaybackParameters(params)
            .setAudioProcessors(new AudioProcessor[]{new TeeAudioProcessor(this)}).build();
    }

    @Override public void flush(int rate,int channels,int encoding) {
        count=0;
        stride=encoding==C.ENCODING_PCM_16BIT ? 2*channels : 0;
        for(int i=0;i<20;i++) coefficients[i]=2*Math.cos(2*Math.PI*Math.min(rate*.46,65*Math.pow(1.31,i))/rate);
    }

    @Override public void handleBuffer(ByteBuffer buffer) {
        long now=android.os.SystemClock.elapsedRealtime();
        if(stride<=0 || now-requested>500 || now-last<45) return;
        buffer.order(ByteOrder.nativeOrder());
        for(int i=buffer.position();i+1<buffer.limit();i+=stride) {
            values[count++]=buffer.getShort(i)/32768.0;
            if(count<values.length) continue;
            for(int b=0;b<20;b++) {
                double p=0,q=0,k=coefficients[b];
                for(double v:values) {
                    double next=v+k*p-q;
                    q=p;
                    p=next;
                }
                double power=Math.max(0,p*p+q*q-k*p*q);
                bars[b]=(int)Math.min(100,18*Math.log1p(power));
            }
            latest=Arrays.toString(bars);
            count=0;
            last=now;
            return;
        }
    }
}
