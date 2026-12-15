package cn.zzydd.ricktechnology.addon.client;

import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import java.util.EnumMap;

/** Exercises the production M67 visual recipe without a level, entities, block writes or GPU. */
public final class GrenadeExplosionPatternTest {
    public static void main(String[] args){
        Vec3 point=new Vec3(-12.25,64.125,900.75);
        for(int seed=0;seed<128;seed++){
            var counts=new EnumMap<GrenadeExplosionPattern.Kind,Integer>(GrenadeExplosionPattern.Kind.class);
            int[] total={0},flashes={0},dust={0},debris={0};
            GrenadeExplosionPattern.spawn(point,RandomSource.create(seed),(kind,at,velocity,profile)->{
                total[0]++;counts.merge(kind,1,Integer::sum);
                assert Double.isFinite(at.lengthSqr())&&Double.isFinite(velocity.lengthSqr());
                if(kind==GrenadeExplosionPattern.Kind.FIRE_STAR)
                    assert at.equals(point.add(0,.2,0)):"Fire stars start at the fractional collision point plus the M67 offset";
                if(kind==GrenadeExplosionPattern.Kind.FLARE&&profile.size()>=6){
                    flashes[0]++;assert at.equals(point)&&profile.life()==10&&profile.fade()==.25F;
                }
                if(kind==GrenadeExplosionPattern.Kind.FLARE&&profile.growth()==.002F){
                    dust[0]++;assert profile.animationSpeed()>=8&&profile.animationSpeed()<=23;
                    assert profile.size()>=.6F&&profile.size()<1.4F&&profile.life()==40;
                }
                if(kind==GrenadeExplosionPattern.Kind.DEBRIS){
                    debris[0]++;assert at.equals(point.add(0,.5,0))&&profile.life()==12&&profile.size()==.1F;
                }
            });
            assert total[0]==48&&flashes[0]==2&&dust[0]==16&&debris[0]==8;
            assert counts.get(GrenadeExplosionPattern.Kind.EXPLOSION)==4;
            assert counts.get(GrenadeExplosionPattern.Kind.CAMPFIRE_SMOKE)==3;
            assert counts.get(GrenadeExplosionPattern.Kind.LARGE_SMOKE)==6;
            assert counts.get(GrenadeExplosionPattern.Kind.FIRE_STAR)==8;
            assert counts.get(GrenadeExplosionPattern.Kind.FLARE)==19;
        }
        System.out.println("PASS M67 visual recipe: 128 seeds, exact 48-particle MEDIUM burst, fractional impact, dual flash, smoke, fire-star and bounded-lifetime debris profiles; no GPU/audio/FML exercised");
    }
}
