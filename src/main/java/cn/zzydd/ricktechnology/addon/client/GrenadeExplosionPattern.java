package cn.zzydd.ricktechnology.addon.client;

import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/** Java adaptation of SuperbWarfare M67's default radius-6/MEDIUM visual recipe (not damage):
 * https://github.com/Mercurows/SuperbWarfare/blob/44ec4ace8ec662818a7a9eb5d82513af43bb10db/src/main/kotlin/com/atsuishio/superbwarfare/tools/ParticleTool.kt
 * spawnMediumExplosionParticlesInternal and sendParticleClient. Copyright SuperbWarfare contributors,
 * LGPL-3.0; full notices: META-INF/licenses/SuperbWarfare-COPYING{,.LESSER}.txt.
 * GrenadeExplosionVisuals is the sole caller; this recipe has no world mutation or entity API.
 */
final class GrenadeExplosionPattern {
    enum Kind { EXPLOSION,CAMPFIRE_SMOKE,LARGE_SMOKE,FIRE_STAR,FLARE,DEBRIS }
    record Flare(float r,float g,float b,int life,float fade,int animationSpeed,float growth,float size){}
    interface Sink { void particle(Kind kind,Vec3 point,Vec3 velocity,Flare flare); }
    private GrenadeExplosionPattern(){}

    static void spawn(Vec3 point,RandomSource random,Sink sink){
        Vec3 lifted=point.add(0,1,0);
        burst(sink,random,Kind.EXPLOSION,lifted,4,1,1,1,1,null);
        burst(sink,random,Kind.CAMPFIRE_SMOKE,lifted,3,.2,1,.2,.02,null);
        burst(sink,random,Kind.LARGE_SMOKE,lifted,6,.8,1,.8,.02,null);
        burst(sink,random,Kind.FIRE_STAR,point.add(0,.2,0),8,0,0,0,.8,null);
        burst(sink,random,Kind.FLARE,point,1,0,0,0,.005,new Flare(1,1,1,10,.25F,1,.2F,6));
        burst(sink,random,Kind.FLARE,point,1,0,0,0,.005,new Flare(1,.9F,.8F,10,.25F,1,.4F,8));
        burst(sink,random,Kind.FLARE,point.add(0,.5,0),1,.75,1.2,.75,.05,
            new Flare(.5F,.25F,0,40,.85F,1,.25F,1));
        burst(sink,random,Kind.FLARE,point,16,2.4,.05,2.4,.02,
            new Flare(.667F,.631F,.592F,40,.85F,8+random.nextInt(16),.002F,.6F+.8F*random.nextFloat()));
        burst(sink,random,Kind.DEBRIS,point.add(0,.5,0),8,0,0,0,.8,
            new Flare(.5F,.2F,0,12,.75F,8+random.nextInt(8),.01F,.1F));
    }
    private static void burst(Sink sink,RandomSource random,Kind kind,Vec3 point,int count,
            double dx,double dy,double dz,double speed,Flare flare){
        for(int i=0;i<count;i++){
            // Independent Gaussian position and velocity draws match upstream's particle packet emulation.
            Vec3 at=point.add(random.nextGaussian()*dx,random.nextGaussian()*dy,random.nextGaussian()*dz);
            Vec3 velocity=new Vec3(random.nextGaussian()*speed,random.nextGaussian()*speed,random.nextGaussian()*speed);
            sink.particle(kind,at,velocity,flare);
        }
    }
}
