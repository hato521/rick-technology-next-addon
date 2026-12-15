package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** FailureSmoke owns this client bank: replay stops only this owner's previous failure audio.
 * The original 2.3-second asset stays intact; separate players may still sound simultaneously.
 */
public final class FailureSoundBank<S> {
    public static final int CAPACITY=128;
    private record Playing<S>(S sound,long started){}
    private final Map<UUID,Playing<S>> playing=new HashMap<>();
    private final Consumer<S> stop,play;
    public FailureSoundBank(Consumer<S> stop,Consumer<S> play){this.stop=stop;this.play=play;}
    /** FailureSmoke supplies the server-approved owner. Self feedback follows the listener at
     * full volume; observers retain the original fixed origin and native 16-block decay.
     */
    static SoundInstance sound(UUID owner,UUID listener,Vec3 point,RandomSource random){
        boolean self=owner.equals(listener);
        return new SimpleSoundInstance(new ResourceLocation(RickTechnologyAddon.ID,"portal_failure"),SoundSource.PLAYERS,
            1,1,random,false,0,self?SoundInstance.Attenuation.NONE:SoundInstance.Attenuation.LINEAR,
            self?0:point.x,self?0:point.y,self?0:point.z,self);
    }
    public boolean replace(UUID owner,S sound,long now){
        Playing<S> old=playing.remove(owner);
        if(old!=null)stop.accept(old.sound());
        if(playing.size()>=CAPACITY)return false;
        playing.put(owner,new Playing<>(sound,now));play.accept(sound);return true;
    }
    public void removeFinished(long now,Predicate<S> active){
        // SoundManager queues channel creation asynchronously; allow its first few ticks to settle.
        playing.values().removeIf(value->now-value.started()>5&&!active.test(value.sound()));
    }
    public void clear(){for(var value:playing.values())stop.accept(value.sound());playing.clear();}
    public int size(){return playing.size();}
}
