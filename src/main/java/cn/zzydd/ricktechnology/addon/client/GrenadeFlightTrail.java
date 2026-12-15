package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.weapon.GrenadeParticles;
import cn.zzydd.ricktechnology.addon.weapon.PortalBullet;
import cn.zzydd.ricktechnology.addon.weapon.WeaponProjectiles;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RegisterParticleProvidersEvent;

/** Authorized Java adaptation of M79's GunGrenadeEntity -> shellTrail and CustomCloudParticle.
 * https://github.com/Mercurows/SuperbWarfare/blob/44ec4ace8ec662818a7a9eb5d82513af43bb10db/src/main/kotlin/com/atsuishio/superbwarfare/entity/projectile/FastThrowableProjectile.kt
 * https://github.com/Mercurows/SuperbWarfare/blob/44ec4ace8ec662818a7a9eb5d82513af43bb10db/src/main/kotlin/com/atsuishio/superbwarfare/client/particle/CustomCloudParticle.kt
 * Copyright SuperbWarfare contributors; LGPL-3.0 notices in META-INF/licenses.
 * PortalBullet invokes the common-side callback for tracked client entities only. This uses the
 * current predicted movement segment, never a prior tick's cached position, so portal relocation
 * cannot bridge the two portals. The source's smoke profile and two-block spacing are retained;
 * sampling follows the actual segment instead of extending backwards beyond its start.
 */
final class GrenadeFlightTrail {
    static final int MAX_PARTICLES=16;
    private static SpriteSet sprites;
    private GrenadeFlightTrail(){}
    static void register(RegisterParticleProvidersEvent event){
        event.registerSpriteSet(GrenadeParticles.CLOUD.get(),set->{
            sprites=set;
            return (type,level,x,y,z,vx,vy,vz)->new Cloud(level,new Vec3(x,y,z),set,120,1.5F);
        });
        WeaponProjectiles.clientFlight=GrenadeFlightTrail::tick;
    }
    private static void tick(PortalBullet bullet,Vec3 start){
        Minecraft mc=Minecraft.getInstance();
        if(sprites==null||mc.level!=bullet.level()||mc.player==null||!bullet.blast()||bullet.tickCount<=2)return;
        if(mc.player.distanceToSqr(bullet)>128*128)return;
        if(bullet.getY()<mc.level.getMinBuildHeight()||bullet.getY()>mc.level.getMaxBuildHeight()*2)return;
        Vec3 half=new Vec3(0,bullet.getBbHeight()*.5,0);
        spawn(start.add(half),bullet.position().add(half),mc.level.random,(point,life,size)->
            mc.particleEngine.add(new Cloud(mc.level,point,sprites,life,size)));
    }
    @FunctionalInterface interface Sink {void add(Vec3 point,int life,float size);}
    static void spawn(Vec3 start,Vec3 end,RandomSource random,Sink sink){
        Vec3 delta=end.subtract(start);double distance=delta.length();
        if(!finite(start)||!finite(end)||distance<1e-8||distance>32)return;
        Vec3 direction=delta.scale(1/distance);
        int count=Math.min(MAX_PARTICLES,(int)Math.ceil(distance/2));
        for(int i=0;i<count;i++){
            float r=random.nextFloat();double offset=.25*r;
            sink.add(start.add(direction.scale(i*2)).add(offset,offset,offset),(int)(120+40*r),1.5F+.5F*r);
        }
    }
    private static boolean finite(Vec3 v){return Double.isFinite(v.x)&&Double.isFinite(v.y)&&Double.isFinite(v.z);}
    private static final class Cloud extends TextureSheetParticle {
        private final SpriteSet sprites;
        Cloud(ClientLevel level,Vec3 point,SpriteSet sprites,int life,float size){
            super(level,point.x,point.y,point.z);this.sprites=sprites;
            setSize(.4F,.4F);quadSize*=size;lifetime=Math.max(1,life+random.nextInt(life)-(int)(.1*life));
            gravity=0;hasPhysics=false;xd=yd=zd=0;rCol=.6F;gCol=.58F;bCol=.57F;setSpriteFromAge(sprites);
        }
        @Override public int getLightColor(float partialTick){
            BlockPos pos=BlockPos.containing(x,y+1,z);
            return level.hasChunk(pos.getX()>>4,pos.getZ()>>4)?LevelRenderer.getLightColor(level,pos):0;
        }
        @Override public ParticleRenderType getRenderType(){return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;}
        @Override public void tick(){
            super.tick();if(!removed)setSprite(sprites.get(Math.min(age/8+1,8),8));
            // Preserve CustomCloudParticle's additional age increment and resulting visible fade.
            if(age++<lifetime&&alpha>0)alpha=1-(float)age/lifetime;else remove();
            xd*=.85;yd*=.85;zd*=.85;
        }
    }
}
