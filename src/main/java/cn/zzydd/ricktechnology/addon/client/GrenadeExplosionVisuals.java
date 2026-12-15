package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.weapon.GrenadeParticles;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterParticleProvidersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** AddonNetwork/ClientWeaponFeedback -> one exact collision -> M67 visual recipe.
 * Sounds are handled independently so distant observers do not construct invisible particles. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,bus=Mod.EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
public final class GrenadeExplosionVisuals {
    private static SpriteSet fireSprites,flareSprites,debrisSprites;
    private static boolean unavailableReported;
    private GrenadeExplosionVisuals(){}

    @SubscribeEvent public static void providers(RegisterParticleProvidersEvent event){
        GrenadeFlightTrail.register(event);
        event.registerSpriteSet(GrenadeParticles.FIRE_STAR.get(),sprites->{
            fireSprites=sprites;return (type,level,x,y,z,vx,vy,vz)->
                new GrenadeVisualParticle.FireStar(level,new Vec3(x,y,z),new Vec3(vx,vy,vz),sprites);});
        event.registerSpriteSet(GrenadeParticles.FLARE.get(),sprites->{
            flareSprites=sprites;return (type,level,x,y,z,vx,vy,vz)->
                new GrenadeVisualParticle.Flare(level,new Vec3(x,y,z),new Vec3(vx,vy,vz),sprites,
                    new GrenadeExplosionPattern.Flare(1,1,1,10,.25F,1,.2F,6));});
        event.registerSpriteSet(GrenadeParticles.DEBRIS.get(),sprites->{
            debrisSprites=sprites;return (type,level,x,y,z,vx,vy,vz)->
                new GrenadeVisualParticle.Debris(level,new Vec3(x,y,z),new Vec3(vx,vy,vz),sprites,
                    new GrenadeExplosionPattern.Flare(.5F,.2F,0,12,.75F,8,.01F,.1F));});
        unavailableReported=false;
    }
    public static void receive(ResourceLocation dimension,Vec3 point){
        Minecraft mc=Minecraft.getInstance();ClientLevel level=mc.level;
        if(level==null||!level.dimension().location().equals(dimension)||mc.player==null)return;
        if(mc.player.distanceToSqr(point)>128*128)return;
        if(fireSprites==null||flareSprites==null||debrisSprites==null){
            if(!unavailableReported){unavailableReported=true;Diagnostics.warn("WEAPON_BLAST_SPRITES_UNAVAILABLE");}
            return;
        }
        GrenadeExplosionPattern.spawn(point,level.random,(kind,at,velocity,profile)->{
            switch(kind){
                case EXPLOSION -> nativeParticle(level,ParticleTypes.EXPLOSION,at,velocity);
                case CAMPFIRE_SMOKE -> nativeParticle(level,ParticleTypes.CAMPFIRE_COSY_SMOKE,at,velocity);
                case LARGE_SMOKE -> nativeParticle(level,ParticleTypes.LARGE_SMOKE,at,velocity);
                case FIRE_STAR -> mc.particleEngine.add(new GrenadeVisualParticle.FireStar(level,at,velocity,fireSprites));
                case FLARE -> mc.particleEngine.add(new GrenadeVisualParticle.Flare(level,at,velocity,flareSprites,profile));
                case DEBRIS -> mc.particleEngine.add(new GrenadeVisualParticle.Debris(level,at,velocity,debrisSprites,profile));
            }
        });
    }
    static void trail(ClientLevel level,Vec3 point,GrenadeExplosionPattern.Flare profile){
        if(flareSprites!=null&&Minecraft.getInstance().level==level)
            Minecraft.getInstance().particleEngine.add(new GrenadeVisualParticle.Flare(level,point,Vec3.ZERO,flareSprites,profile));
    }
    private static void nativeParticle(ClientLevel level,net.minecraft.core.particles.ParticleOptions type,Vec3 point,Vec3 velocity){
        level.addParticle(type,true,point.x,point.y,point.z,velocity.x,velocity.y,velocity.z);
    }
}
