package tv.nature.home;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.SystemClock;
import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Only active while the user is running the volume test in Diagnostics. All callbacks on main. */
final class VolumeProbe {
    static final int TIMEOUT_MS=60000;
    private static final String N="-?\\d{1,10}";
    private static final Pattern SAFE=Pattern.compile("Volume (?:test ms="+N+" service=(?:true|false)"
            +" route=(?:speaker|bt|hdmi|optical|wired|usb|other|multiple|unknown)"
            +" fixed=(?:true|false|unknown) level="+N+"->"+N+"/"+N+" min="+N+" max="+N+" changes="+N
            +" serviceDown="+N+" screenDown="+N
            +"|(?:service|screen) key=2[45] down="+N+" up="+N+" repeats="+N+" peak="+N
            +" firstMs="+N+" lastUpMs="+N+" heldMs="+N+" canceled="+N+")");
    static boolean safe(String line) { return SAFE.matcher(line).matches(); }

    static final class Presses {
        int down,up,repeats,peak,canceled;
        long first=-1,lastUp=-1,held=-1;
        void note(KeyEvent event,long start) {
            long time=Math.max(0,event.getEventTime()-start);
            if (event.getAction()==KeyEvent.ACTION_DOWN) {
                if (first<0) first=time;
                down++;
                if (event.getRepeatCount()>0) repeats++;
                peak=Math.max(peak,event.getRepeatCount());
            } else if (event.getAction()==KeyEvent.ACTION_UP) {
                up++;
                lastUp=time;
                if (event.isCanceled()) canceled++;
                else if (event.getDownTime()>=start)
                    held=Math.max(held,event.getEventTime()-event.getDownTime());
            }
        }
        String line(String source,int key) {
            return "Volume "+source+" key="+key+" down="+down+" up="+up+" repeats="+repeats
                    +" peak="+peak+" firstMs="+first+" lastUpMs="+lastUp+" heldMs="+held+" canceled="+canceled;
        }
    }

    private static VolumeProbe active;
    private final long start=SystemClock.uptimeMillis();
    private final boolean connected=RemoteKeyService.isConnected();
    private final AudioManager audio;
    private final Presses[] presses={new Presses(),new Presses(),new Presses(),new Presses()};
    private int initial=-1,level=-1,min=-1,max=-1,limit=-1,changes;
    private String route="unknown",fixed="unknown";

    VolumeProbe(Context context) {
        audio=context.getApplicationContext().getSystemService(AudioManager.class);
        try {
            limit=audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            fixed=Boolean.toString(audio.isVolumeFixed());
            if (Build.VERSION.SDK_INT>=33) {
                AudioAttributes media=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build();
                List<AudioDeviceInfo> devices=audio.getAudioDevicesForAttributes(media);
                if (devices.size()==1) route=output(devices.get(0).getType());
                else if (!devices.isEmpty()) route="multiple";
            } else if (audio.isBluetoothA2dpOn()) route="bt";
            else if (audio.isWiredHeadsetOn()) route="wired";
        } catch (RuntimeException unavailable) { /* No device identifiers or guesses about the route. */ }
        sample();
        active=this;
    }

    private static String output(int type) {
        switch(type) {
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: return "speaker";
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
            case AudioDeviceInfo.TYPE_BLE_HEADSET:
            case AudioDeviceInfo.TYPE_BLE_SPEAKER: return "bt";
            case AudioDeviceInfo.TYPE_HDMI: case AudioDeviceInfo.TYPE_HDMI_ARC:
            case AudioDeviceInfo.TYPE_HDMI_EARC: return "hdmi";
            case AudioDeviceInfo.TYPE_LINE_DIGITAL: return "optical";
            case AudioDeviceInfo.TYPE_WIRED_HEADSET: case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
            case AudioDeviceInfo.TYPE_LINE_ANALOG: return "wired";
            case AudioDeviceInfo.TYPE_USB_HEADSET: case AudioDeviceInfo.TYPE_USB_DEVICE: return "usb";
            default: return "other";
        }
    }

    static void observe(KeyEvent event,boolean service) {
        VolumeProbe test=active;
        if (test==null || test.remaining()==0) return;
        int code=event.getKeyCode();
        if (code!=KeyEvent.KEYCODE_VOLUME_UP && code!=KeyEvent.KEYCODE_VOLUME_DOWN) return;
        test.presses[(service?0:2)+(code==KeyEvent.KEYCODE_VOLUME_UP?0:1)].note(event,test.start);
    }

    long remaining() {return Math.max(0,start+TIMEOUT_MS-SystemClock.uptimeMillis());}

    void sample() {
        try {
            int value=audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            if (level<0) initial=min=max=value;
            else if (value!=level) changes++;
            level=value;
            min=Math.min(min,value);
            max=Math.max(max,value);
        } catch (RuntimeException unavailable) { /* Keep key observations even without an audio reading. */ }
    }

    String live() {
        return (UiLanguage.text(R.string.ui_hold_volume_for_3_seconds,"Удерживайте громкость 3 с, отпустите и нажмите OK. Осталось") + " ")+((remaining()+999)/1000)+(" " + UiLanguage.text(R.string.ui_s,"с") + "\n")
                +(UiLanguage.text(R.string.ui_level,"Уровень") + " ")+(level<0?"—":initial+" → "+level)+("   " + UiLanguage.text(R.string.ui_service_repeats,"·   Повторы в службе") + " ")+(presses[0].repeats+presses[1].repeats)
                +("   " + UiLanguage.text(R.string.ui_on_screen,"·   На экране") + " ")+(presses[2].repeats+presses[3].repeats);
    }

    List<String> finish() {
        if (active==this) active=null;
        sample();
        List<String> lines=new ArrayList<>();
        lines.add("Volume test ms="+(SystemClock.uptimeMillis()-start)+" service="+connected
                +" route="+route+" fixed="+fixed+" level="+initial+"->"+level+"/"+limit
                +" min="+min+" max="+max+" changes="+changes+" serviceDown="+(presses[0].down+presses[1].down)
                +" screenDown="+(presses[2].down+presses[3].down));
        for (int i=0;i<presses.length;i++) {
            Presses p=presses[i];
            if (p.down+p.up>0) lines.add(p.line(i<2?"service":"screen",
                    i%2==0?KeyEvent.KEYCODE_VOLUME_UP:KeyEvent.KEYCODE_VOLUME_DOWN));
        }
        return lines;
    }
}
