package cn.zzydd.ricktechnology.addon.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;

/** Java ports of SuperbWarfare FireStarParticle, CustomFlareParticle and ExplosionDebrisParticle:
 * https://github.com/Mercurows/SuperbWarfare/tree/44ec4ace8ec662818a7a9eb5d82513af43bb10db/src/main/kotlin/com/atsuishio/superbwarfare/client/particle
 * Copyright SuperbWarfare contributors; LGPL-3.0 notices in META-INF/licenses/SuperbWarfare-COPYING{,.LESSER}.txt.
 * GrenadeExplosionVisuals creates these client-only particles; no server explosion/entity is created.
 */
final class GrenadeVisualParticle {
    private GrenadeVisualParticle(){}

    static final class FireStar extends TextureSheetParticle {
        private final SpriteSet sprites;
        FireStar(ClientLevel level,Vec3 point,Vec3 velocity,SpriteSet sprites){
            super(level,point.x,point.y,point.z);this.sprites=sprites;
            setSize(.35F,.35F);quadSize*=.75F;lifetime=Math.max(1,40+random.nextInt(40)-20);
            gravity=1;hasPhysics=true;xd=velocity.x*.98;yd=velocity.y*.98;zd=velocity.z*.98;
            setSpriteFromAge(sprites);
        }
        @Override public int getLightColor(float partialTick){return 15728880;}
        @Override public ParticleRenderType getRenderType(){return ParticleRenderType.PARTICLE_SHEET_LIT;}
        @Override public void tick(){super.tick();if(!removed)setSprite(sprites.get((age/2)%8+1,8));}
    }

    static final class Flare extends TextureSheetParticle {
        private final SpriteSet sprites;
        private final GrenadeExplosionPattern.Flare profile;
        Flare(ClientLevel level,Vec3 point,Vec3 velocity,SpriteSet sprites,GrenadeExplosionPattern.Flare profile){
            super(level,point.x,point.y,point.z);this.sprites=sprites;this.profile=profile;
            setSize(.45F,.45F);quadSize*=profile.size()*14;lifetime=Math.max(1,profile.life());
            gravity=-.05F;hasPhysics=false;xd=velocity.x*.6;yd=velocity.y*.6;zd=velocity.z*.6;
            setSpriteFromAge(sprites);rCol=1;gCol=1;bCol=1;roll=random.nextFloat()*(float)Math.PI*.01F;
        }
        @Override public int getLightColor(float partialTick){
            BlockPos pos=BlockPos.containing(x,y,z);int block=0,sky=15;
            // Do not use the original's getChunk access from the render path.
            if(level.hasChunk(pos.getX()>>4,pos.getZ()>>4)&&y<=level.getMaxBuildHeight()){
                block=level.getBrightness(LightLayer.BLOCK,pos);sky=level.getBrightness(LightLayer.SKY,pos);
            }
            return Mth.clamp((int)Mth.lerp(alpha,block,15),0,15)<<4 |
                Mth.clamp((int)Mth.lerp(alpha,sky,15),0,15)<<20;
        }
        @Override public ParticleRenderType getRenderType(){return GrenadeSoftParticles.TYPE;}
        @Override public void tick(){
            super.tick();if(!removed)setSprite(sprites.get(Mth.clamp((age/profile.animationSpeed())%12+1,0,12),12));
            quadSize+=profile.growth();alpha*=profile.fade();
            rCol=Mth.lerp(.1F,rCol,profile.r());gCol=Mth.lerp(.15F,gCol,profile.g());bCol=Mth.lerp(.2F,bCol,profile.b());
            if(y>level.getMaxBuildHeight()*2)remove();
        }
    }

    static final class Debris extends TextureSheetParticle {
        private final SpriteSet sprites;
        private final GrenadeExplosionPattern.Flare profile;
        private float targetR,targetG,targetB,fade,size;
        Debris(ClientLevel level,Vec3 point,Vec3 velocity,SpriteSet sprites,GrenadeExplosionPattern.Flare profile){
            super(level,point.x,point.y,point.z);this.sprites=sprites;this.profile=profile;
            setSize(.35F,.35F);quadSize*=.75F;lifetime=Math.max(1,profile.life());gravity=1;hasPhysics=true;
            xd=velocity.x;yd=velocity.y;zd=velocity.z;setSpriteFromAge(sprites);
            targetR=profile.r();targetG=profile.g();targetB=profile.b();rCol=1;gCol=1;bCol=1;fade=profile.fade();size=profile.size();
        }
        @Override public int getLightColor(float partialTick){return 15728880;}
        @Override public ParticleRenderType getRenderType(){return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;}
        @Override public void tick(){
            super.tick();if(removed)return;
            setSprite(sprites.get((age/2)%8+1,8));if(onGround){remove();return;}
            targetR*=.92F;targetG*=.92F;targetB*=.92F;fade*=.994F;size*=.99F;quadSize*=.99F;
            Vec3 velocity=new Vec3(xd,yd,zd),start=new Vec3(xo,yo+bbHeight/2,zo),axis=velocity.normalize();
            // Preserve the source's .3-block initial trail spacing, with a bounded extreme-velocity guard.
            int steps=Math.min(16,(int)Math.ceil(velocity.length()/Math.max(.03F,size*3)));
            for(int i=0;i<steps;i++){
                Vec3 at=start.add(axis.scale(-i*size*3));double offset=(random.nextFloat()-.5)*.1;
                GrenadeExplosionVisuals.trail(level,at.add(offset,offset,offset),new GrenadeExplosionPattern.Flare(
                    targetR,targetG,targetB,profile.life(),fade,profile.animationSpeed(),profile.growth(),size));
            }
            xd*=.96;yd*=.96;zd*=.99;
        }
    }
}
