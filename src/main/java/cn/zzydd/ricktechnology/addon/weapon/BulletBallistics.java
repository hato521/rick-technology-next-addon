package cn.zzydd.ricktechnology.addon.weapon;

import net.minecraft.world.phys.Vec3;

/** Linked: PortalBullet movement, MuzzleAim zeroing and WeaponProjectileTest.
 * Rhino profile with user-requested 8 blocks/tick; retain .97 drag and .15 gravity.
 * SBW 44ec4ace M79: 3.75 speed / 2, .07 gravity * 1.2; no air drag.
 * Both sources move with the old velocity, then apply drag, then gravity.
 * Source data: https://github.com/MCModderAnchor/TACZ/tree/b482eff8c94a733ac8d0910193fca3893954027c
 * and https://github.com/Mercurows/SuperbWarfare/tree/44ec4ace8ec662818a7a9eb5d82513af43bb10db
 * Only movement parameters are adapted; WeaponDamage retains the addon's damage rules.
 */
public final class BulletBallistics {
    public static final double SINGLE_SPEED=8, SINGLE_GRAVITY=.15, SINGLE_DRAG=.97;
    public static final double BLAST_SPEED=1.875, BLAST_GRAVITY=.084;
    public static final float SINGLE_SIZE=.0625F, BLAST_SIZE=.5F;
    private BulletBallistics(){}
    public static double speed(boolean blast){return blast?BLAST_SPEED:SINGLE_SPEED;}
    public static double gravity(boolean blast,boolean water){return blast?BLAST_GRAVITY:SINGLE_GRAVITY*(water?.6:1);}
    public static double drag(boolean blast,boolean water){return water?(blast?.8:.6):(blast?1:SINGLE_DRAG);}
    public static Vec3 next(Vec3 velocity,boolean blast,boolean water){
        return velocity.scale(drag(blast,water)).add(0,-gravity(blast,water),0);
    }
    /** First low trajectory that can reach a real sight target at the exact discrete-tick speed.
     * Fixed 800 brackets + 40 bisections maximum; no world reads or iterative collision queries.
     * Out-of-range targets retain their natural unzeroed trajectory rather than gaining speed.
     */
    public static Vec3 aim(Vec3 delta,boolean blast,boolean water){
        double speed=speed(blast),drag=drag(blast,water),gravity=gravity(blast,water);
        if(delta.lengthSqr()<1e-10)return new Vec3(0,0,speed);
        double previous=1e-5;
        for(int sample=1;sample<=800;sample++){
            double time=sample*.25;
            if(required(delta,time,drag,gravity).lengthSqr()<=speed*speed){
                double lo=previous,hi=time;
                for(int i=0;i<40;i++){
                    double mid=(lo+hi)*.5;
                    if(required(delta,mid,drag,gravity).lengthSqr()>speed*speed)lo=mid;else hi=mid;
                }
                return required(delta,(lo+hi)*.5,drag,gravity).normalize().scale(speed);
            }
            previous=time;
        }
        return delta.normalize().scale(speed);
    }
    private static Vec3 required(Vec3 delta,double time,double drag,double gravity){
        int ticks=(int)Math.floor(time);double fraction=time-ticks;
        double power=Math.pow(drag,ticks);
        double sum=drag==1?ticks:(1-power)/(1-drag);
        double fall=drag==1?gravity*ticks*(ticks-1)*.5:gravity*(ticks-sum)/(1-drag);
        return delta.add(0,fall+fraction*gravity*sum,0).scale(1/(sum+fraction*power));
    }
}
