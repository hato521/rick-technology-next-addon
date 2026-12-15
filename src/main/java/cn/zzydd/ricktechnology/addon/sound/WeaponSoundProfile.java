package cn.zzydd.ricktechnology.addon.sound;

import java.util.List;

/** Reference: https://github.com/Mercurows/SuperbWarfare/blob/de47713107fd44e52d44334c1a670a7c3685161d/src/main/java/com/atsuishio/superbwarfare/item/gun/GunItem.java
 * M79's computed SoundRadius is 1: three simultaneous volumes .4/.7/1, all native minimum 16 blocks.
 * User explicitly selected this rule, not invented long-distance bands. ClientWeaponFeedback consumes it.
 * Grenade sound uses the upstream ParticleTool MEDIUM profile separately (4/16/32, distance/17 ticks).
 */
public final class WeaponSoundProfile {
    public static final double MAX_DISTANCE=16,EXPLOSION_DISTANCE=512;
    public record Layer(String sound,float volume,int delay,boolean relative){}
    private WeaponSoundProfile(){}
    public static List<Layer> firing(int mode,boolean self,double distance){
        if(mode==1||mode<0||mode>2||!Double.isFinite(distance)||distance<0)return List.of();
        String prefix=mode==2?"blast_fire_":"single_fire_";
        if(self)return List.of(new Layer(prefix+"1p",4,0,true));
        if(distance>MAX_DISTANCE)return List.of();
        return List.of(new Layer(prefix+"3p",.4f,0,false),new Layer(prefix+"far",.7f,0,false),
            new Layer(prefix+"veryfar",1,0,false));
    }
    public static List<Layer> explosion(double distance){
        if(!Double.isFinite(distance)||distance<0||distance>EXPLOSION_DISTANCE)return List.of();
        int delay=(int)Math.floor(distance/17);
        var layers=new java.util.ArrayList<Layer>(3);
        if(distance<=64)layers.add(new Layer("grenade_explosion_close",4,delay,false));
        if(distance<=256)layers.add(new Layer("grenade_explosion_far",16,delay,false));
        layers.add(new Layer("grenade_explosion_veryfar",32,delay,false));
        return List.copyOf(layers);
    }
}
