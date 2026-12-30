package com.murse2000.youtubemusicmate;

import android.content.*;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.bluetooth.*;
import android.os.*;
import org.json.*;
import androidx.media3.session.*;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class Studio extends BroadcastReceiver {
    static JSONObject read(Context c) {
        try { return new JSONObject(c.getSharedPreferences("studio",0).getString("config","{}")); }
        catch(JSONException e) { return new JSONObject(); }
    }

    private static String key(AudioDeviceInfo d) {
        return d.getAddress().isEmpty() ? "audio-"+d.getType() : d.getAddress();
    }

    static String output(Context c) {
        String wired="speaker";
        for(AudioDeviceInfo d:c.getSystemService(AudioManager.class).getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            switch(d.getType()) {
                case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET,
                     AudioDeviceInfo.TYPE_BLE_SPEAKER -> { return key(d); }
                case AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
                     AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE -> wired=key(d);
            }
        }
        return wired;
    }

    static JSONObject options(Context c) throws JSONException {
        JSONArray lists=new JSONArray();
        for(var list:AudioLibrary.get(c).playlists())
            lists.put(new JSONObject().put("name",list.name()).put("id","playlist:"+list.id()));
        JSONObject devices=new JSONObject().put("speaker","휴대전화").put("androidAuto","Android Auto 공통");
        String current=output(c);
        for(var d:c.getSystemService(AudioManager.class).getDevices(AudioManager.GET_DEVICES_OUTPUTS))
            if(key(d).equals(current)) devices.put(current,d.getProductName().toString());
        boolean allowed=Build.VERSION.SDK_INT<31 || c.checkSelfPermission("android.permission.BLUETOOTH_CONNECT")==android.content.pm.PackageManager.PERMISSION_GRANTED;
        try {
            BluetoothAdapter adapter=c.getSystemService(BluetoothManager.class).getAdapter();
            if(allowed && adapter!=null) for(BluetoothDevice d:adapter.getBondedDevices())
                devices.put(d.getAddress(),d.getName()==null?d.getAddress():d.getName());
        } catch(SecurityException ignored) {}
        return new JSONObject().put("config",read(c)).put("devices",devices).put("current",current)
                .put("lists",lists).put("allowed",allowed);
    }

    @Override public void onReceive(Context context, Intent intent) {
        if(!BluetoothDevice.ACTION_ACL_CONNECTED.equals(intent.getAction())) return;
        BluetoothDevice device=intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
        if(device==null) return;
        String address=device.getAddress();
        JSONObject preset=read(context).optJSONObject(address);
        if(preset==null || !preset.optBoolean("auto")) return;
        Context app=context.getApplicationContext();
        PendingResult result=goAsync();
        Handler handler=new Handler(Looper.getMainLooper());
        AudioManager manager=app.getSystemService(AudioManager.class);
        class WaitForAudio extends android.media.AudioDeviceCallback implements Runnable {
            boolean done;
            @Override public void onAudioDevicesAdded(AudioDeviceInfo[] list) {
                if(done || !address.equals(output(app))) return;
                done=true;
                manager.unregisterAudioDeviceCallback(this);
                handler.removeCallbacks(this);
                connect(app,address,preset,handler,result);
            }
            @Override public void run() {
                if(done) return;
                done=true;
                manager.unregisterAudioDeviceCallback(this);
                result.finish();
            }
        }
        WaitForAudio callback=new WaitForAudio();
        manager.registerAudioDeviceCallback(callback,handler);
        handler.postDelayed(callback,6000);
    }

    private static void connect(Context app,String address,JSONObject preset,Handler handler,PendingResult result) {
            SessionToken token=new SessionToken(app,new ComponentName(app,PlaybackService.class));
            var future=new MediaController.Builder(app,token).buildAsync();
            handler.postDelayed(()->future.cancel(false),2500);
            future.addListener(()->{
                try {
                    MediaController controller=future.get();
                    if(address.equals(output(app))) {
                        PlaybackService.commandFromWatch(app,new JSONObject().put("cmd",preset.optBoolean("vehicle")?"vehicle_connected":"play_scope")
                                .put("scope",preset.optString("scope","all")).toString());
                    }
                    handler.postDelayed(controller::release,1000);
                } catch(Exception ignored) {
                } finally { result.finish(); }
            },app.getMainExecutor());

    }
}
