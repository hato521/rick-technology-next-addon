package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.api.GunModelDefinition;
import java.util.Objects;

/** Two instances in WeaponPresentation, never a per-player global cache. Monotonic clock is injected
 * so module transitions, delayed first frames and stale shot cleanup can be tested without OpenGL. */
final class WeaponPoseState {
    static final long DRAW_NANOS=530_000_000L, REMOVE_NANOS=430_000_000L;
    static final long SHOT_NANOS=700_000_000L, FLASH_NANOS=50_000_000L;
    private Object gun;
    private GunModelDefinition definition;
    private boolean installed;
    private long transition,shot=Long.MIN_VALUE,flash=Long.MIN_VALUE,stop=Long.MIN_VALUE;
    private double from,fromDraw;
    private int mode;
    private boolean flashSubmitted;

    void update(Object key,GunModelDefinition model,boolean enabled,long now){
        // A visual swap keeps the physical UUID. Never replay the old model's arm or flash after it.
        if(!Objects.equals(gun,key)||definition!=model){
            reset();gun=key;definition=model;
        }
        if(installed==enabled)return;
        double oldWeight=weight(now),oldDraw=drawProgress(now);
        from=oldWeight;fromDraw=oldWeight>0?oldDraw:0;installed=enabled;transition=now;
        if(!enabled)flash=Long.MIN_VALUE;
    }
    void reset(){gun=null;definition=null;installed=false;from=fromDraw=0;transition=0;shot=flash=stop=Long.MIN_VALUE;flashSubmitted=false;}
    boolean fired(int mode,long now){
        if(!installed||gun==null||mode<0||mode>2)return false;
        this.mode=mode;shot=flash=now;stop=Long.MIN_VALUE;flashSubmitted=false;return true;
    }
    void stop(long now){if(mode==1&&shot!=Long.MIN_VALUE&&stop==Long.MIN_VALUE)stop=now;}
    boolean installed(){return installed;}
    double weight(long now){
        double progress=progress(now-transition,installed?DRAW_NANOS:REMOVE_NANOS);
        return from+((installed?1:0)-from)*smooth(progress);
    }
    double drawProgress(long now){return installed?fromDraw+(1-fromDraw)*progress(now-transition,DRAW_NANOS):fromDraw;}
    double shotTime(long now){return shot==Long.MIN_VALUE?1:Math.max(0,(now-shot)/1_000_000_000.0);}
    double shotWeight(long now){
        // Continuous laser feedback keeps its flash/audio, but never moves the gun or hands.
        if(mode==1||shot==Long.MIN_VALUE||now-shot>=SHOT_NANOS)return 0;
        double fade=stop==Long.MIN_VALUE?1:1-smooth(progress(now-stop,100_000_000L));
        return fade;
    }
    boolean flash(long now){
        if(!installed||flash==Long.MIN_VALUE)return false;
        // Guarantee a render opportunity, but never replay a flash after a long menu/perspective pause.
        return !flashSubmitted?now-flash<SHOT_NANOS:now-flash<FLASH_NANOS;
    }
    void flashed(){flashSubmitted=true;}
    double flashGrowth(long now){return Math.max(.2,Math.min(1,(now-flash)/25_000_000.0));}
    private static double progress(long elapsed,long duration){return Math.max(0,Math.min(1,(double)elapsed/duration));}
    private static double smooth(double t){return t*t*(3-2*t);}
}
