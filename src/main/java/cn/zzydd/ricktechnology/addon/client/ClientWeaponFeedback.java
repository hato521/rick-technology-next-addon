package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.sound.AddonSounds;
import cn.zzydd.ricktechnology.addon.sound.WeaponSoundProfile;
import cn.zzydd.ricktechnology.addon.weapon.WeaponMovement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.Comparator;
import java.util.PriorityQueue;

/** ClientTargetState -> accepted feedback only. WeaponPresentation owns animation; WeaponSoundProfile
 * owns distances. Pending distant explosion sounds are bounded and never outlive their world/player.
 */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,value=Dist.CLIENT)
public final class ClientWeaponFeedback {
    private record Pending(long due,WeaponSoundProfile.Layer layer,Vec3 point,SoundSource source,float pitch){}
    private static final PriorityQueue<Pending> PENDING=new PriorityQueue<>(Comparator.comparingLong(Pending::due));
    private static ClientLevel world;private static LocalPlayer player;private static long tick;
    private static boolean overflowReported;
    private ClientWeaponFeedback(){}
    private static void sync(){
        var mc=Minecraft.getInstance();
        if(world==mc.level&&player==mc.player)return;
        if(player!=null)WeaponMovement.firing(player,false);
        PENDING.clear();world=mc.level;player=mc.player;tick=0;overflowReported=false;
        if(player!=null)WeaponMovement.firing(player,false);
        WeaponPresentation.stop();
    }
    public static void receive(Object packet){
        sync();if(world==null||player==null)return;
        if(packet instanceof AddonNetwork.WeaponFiring firing){
            if(player.getUUID().equals(firing.owner())){
                WeaponMovement.firing(player,firing.active());
                if(!firing.active())WeaponPresentation.stop();
            }
        }else if(packet instanceof AddonNetwork.WeaponFired shot){
            if(!world.dimension().location().equals(shot.dimension()))return;
            WeaponPresentation.fired(shot.owner(),shot.mode(),shot.hand(),shot.yellow());
            WeaponMuzzleFlashes.receive(shot);
            boolean self=player.getUUID().equals(shot.owner());
            double distance=player.position().distanceTo(shot.muzzle());
            float pitch=1+(world.random.nextFloat()-.5f)*.1f;
            for(var layer:WeaponSoundProfile.firing(shot.mode(),self,distance))queue(layer,shot.muzzle(),SoundSource.PLAYERS,pitch);
        }else if(packet instanceof AddonNetwork.WeaponImpact impact){
            if(!world.dimension().location().equals(impact.dimension()))return;
            GrenadeExplosionVisuals.receive(impact.dimension(),impact.point());
            for(var layer:WeaponSoundProfile.explosion(player.position().distanceTo(impact.point())))
                queue(layer,impact.point(),SoundSource.BLOCKS,1);
        }
    }
    private static void queue(WeaponSoundProfile.Layer layer,Vec3 point,SoundSource source,float pitch){
        var item=new Pending(tick+layer.delay(),layer,point,source,pitch);
        if(layer.delay()==0){play(item);return;}
        if(PENDING.size()<256)PENDING.add(item);
        else if(!overflowReported){overflowReported=true;Diagnostics.warn("WEAPON_SOUND_QUEUE_FULL","capacity",256);}
    }
    private static void play(Pending item){
        var layer=item.layer();Vec3 at=layer.relative()?Vec3.ZERO:item.point();
        var sound=new SimpleSoundInstance(AddonSounds.weaponLocation(layer.sound()),item.source(),layer.volume(),item.pitch(),
            world.random,false,0,layer.relative()?SoundInstance.Attenuation.NONE:SoundInstance.Attenuation.LINEAR,
            at.x,at.y,at.z,layer.relative());
        Minecraft.getInstance().getSoundManager().play(sound);
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event){
        if(event.phase!=TickEvent.Phase.END)return;
        sync();if(world==null||player==null)return;
        tick++;while(!PENDING.isEmpty()&&PENDING.peek().due()<=tick)play(PENDING.remove());
    }
}
