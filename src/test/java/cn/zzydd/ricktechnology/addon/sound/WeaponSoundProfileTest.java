package cn.zzydd.ricktechnology.addon.sound;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;

public final class WeaponSoundProfileTest {
    public static void main(String[] args){
        net.minecraft.SharedConstants.tryDetectVersion();net.minecraft.server.Bootstrap.bootStrap();
        var nativeSound=SoundEvent.createVariableRangeEvent(new ResourceLocation("test:shot"));
        for(int mode:new int[]{0,2}){
            var self=WeaponSoundProfile.firing(mode,true,0);
            assert self.size()==1&&self.get(0).relative()&&self.get(0).volume()==4&&self.get(0).sound().endsWith("1p");
            var listeners=WeaponSoundProfile.firing(mode,false,15.99);
            assert listeners.size()==3;
            assert listeners.get(0).volume()==.4f&&listeners.get(1).volume()==.7f&&listeners.get(2).volume()==1;
            for(var layer:listeners)assert !layer.relative()&&layer.delay()==0&&nativeSound.getRange(layer.volume())==16;
            assert WeaponSoundProfile.firing(mode,false,16).size()==3;
            assert WeaponSoundProfile.firing(mode,false,16.001).isEmpty();
        }
        assert WeaponSoundProfile.firing(1,true,0).isEmpty():"No unrelated single-shot sound added to continuous laser";
        assert WeaponSoundProfile.firing(0,false,Double.NaN).isEmpty();
        assert WeaponSoundProfile.explosion(63.9).size()==3;
        assert WeaponSoundProfile.explosion(64.01).size()==2;
        assert WeaponSoundProfile.explosion(256.01).size()==1;
        assert WeaponSoundProfile.explosion(512.01).isEmpty();
        var distant=WeaponSoundProfile.explosion(340).get(0);
        assert distant.delay()==20&&distant.volume()==32&&nativeSound.getRange(distant.volume())==512;
        assert WeaponSoundProfile.explosion(0).get(0).delay()==0;
        System.out.println("PASS weapon sound profile: native M79 self4 and simultaneous .4/.7/1 external layers all16 blocks, exact boundary exclusion and no gun delay; independent M67 64/256/512 explosion layers and distance/17 delay");
    }
}
