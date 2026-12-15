package cn.zzydd.ricktechnology.addon.weapon;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.Set;

/** Geometric boundary checks against specified speeds/footprint and worked blast examples. */
public final class WeaponProjectileTest {
    public static void main(String[] args){
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        assert PortalBullet.SINGLE_SPEED==8&&PortalBullet.BLAST_SPEED==1.875&&PortalBullet.BLAST_GRAVITY==.084;
        assert PortalBullet.MAX_FLIGHT_TICKS==200&&PortalBullet.MAX_HEIGHT==400;
        assert BulletBallistics.next(new Vec3(8,0,0),false,false).distanceTo(new Vec3(7.76,-.15,0))<1e-10;
        assert BulletBallistics.next(new Vec3(8,0,0),false,true).distanceTo(new Vec3(4.8,-.09,0))<1e-10;
        assert BulletBallistics.next(new Vec3(1.875,0,0),true,false).distanceTo(new Vec3(1.875,-.084,0))<1e-10;
        assert BulletBallistics.next(new Vec3(1.875,0,0),true,true).distanceTo(new Vec3(1.5,-.084,0))<1e-10;
        assert BulletBallistics.SINGLE_SIZE==.0625F&&BulletBallistics.BLAST_SIZE==.5F;
        for(boolean blast:new boolean[]{false,true})for(Vec3 target:new Vec3[]{new Vec3(10,0,0),new Vec3(30,0,0),new Vec3(20,5,7),new Vec3(0,10,0)}){
            Vec3 velocity=BulletBallistics.aim(target,blast,false),position=Vec3.ZERO;
            assert Math.abs(velocity.length()-BulletBallistics.speed(blast))<1e-8:"Zeroing cannot add speed";
            double closest=Double.POSITIVE_INFINITY;
            for(int tick=0;tick<200;tick++){
                Vec3 end=position.add(velocity);double fraction=Math.max(0,Math.min(1,target.subtract(position).dot(velocity)/velocity.lengthSqr()));
                closest=Math.min(closest,target.distanceTo(position.lerp(end,fraction)));
                position=end;velocity=BulletBallistics.next(velocity,blast,false);
            }
            assert closest<1e-6:"Discrete ballistic zero must meet sight target: "+blast+" "+target+" miss="+closest;
        }
        Vec3 far=BulletBallistics.aim(new Vec3(1000,0,0),true,false);
        assert far.equals(new Vec3(1.875,0,0)):"Unreachable sight point must retain physical speed and gravity";
        Vec3 eye=new Vec3(0,65,0),look=new Vec3(0,0,1);
        assert MuzzleAim.muzzle(eye,look,0,true).equals(new Vec3(-.22,64.78,.65));
        assert MuzzleAim.muzzle(eye,look,0,false).equals(new Vec3(.22,64.78,.65));
        assert MuzzleAim.muzzle(eye,new Vec3(0,1,0),0,true).distanceTo(eye)<1:
            "Vertical look keeps a finite yaw-defined right/up frame";
        var origin = net.minecraft.world.phys.Vec3.ZERO;
        var front = new net.minecraft.world.phys.Vec3(0, 0, 4);
        var back = new net.minecraft.world.phys.Vec3(0, 0, -5);
        assert close(cn.zzydd.mcmod.rick_technology.portal.PortalFootprint.sweep(
            net.minecraft.core.Direction.SOUTH, origin, 1, front, back, 0, 0, 0, 0), 4.0/9);
        assert ProjectileTickets.footprint(new Vec3(8,64,8),new Vec3(8,64,8)).equals(Set.of(new ChunkPos(0,0)));
        assert ProjectileTickets.footprint(new Vec3(15,64,15),new Vec3(15,64,15)).equals(Set.of(new ChunkPos(0,0))):"Portal index does not need loading its outer radius";
        assert ProjectileTickets.footprint(new Vec3(15.75,64,15.75),new Vec3(15.75,64,15.75)).equals(Set.of(
            new ChunkPos(0,0),new ChunkPos(0,1),new ChunkPos(1,0),new ChunkPos(1,1))):"Only the physical half-block safety margin crosses four borders";
        assert ProjectileTickets.footprint(new Vec3(-.25,64,-.25),new Vec3(-.25,64,-.25)).equals(Set.of(
            new ChunkPos(-1,-1),new ChunkPos(-1,0),new ChunkPos(0,-1),new ChunkPos(0,0)));
        assert ProjectileTickets.footprint(Vec3.ZERO,new Vec3(1_000_000,0,0)).isEmpty():"Malicious reflected motion cannot allocate a huge ticket set";
        for(int x=-32;x<=32;x++)for(int z=-32;z<=32;z++){
            Set<ChunkPos> chunks=ProjectileTickets.footprint(new Vec3(x,64,z),new Vec3(x+19,64,z));
            assert chunks.size()<=6:"19-block sweep stays a bounded chunk footprint";
            assert chunks.contains(new ChunkPos(x>>4,z>>4))&&chunks.contains(new ChunkPos((x+19)>>4,z>>4));
        }
        assert close(WeaponDamage.blastDamage(.12,true,0),.60)&&close(WeaponDamage.blastDamage(.12,true,1),.24);
        assert close(WeaponDamage.blastDamage(.12,true,2),.12)&&close(WeaponDamage.blastDamage(.30,false,1),.60);
        assert close(WeaponDamage.blastDamage(.30,false,2),.30):"Default ordinary outer band remains one 30% single shot";
        assert close(WeaponDamage.blastDamage(.45,false,1),.90)&&close(WeaponDamage.blastDamage(.45,false,2),.45):
            "Custom single damage must scale both middle and outer blast bands";
        assert close(WeaponDamage.blastDamage(.10,true,1),.20)&&close(WeaponDamage.blastDamage(.10,true,2),.10);
        assert close(WeaponDamage.blastDamage(.20,true,0),1)&&close(WeaponDamage.blastDamage(.20,true,2),.20):
            "Boss bands consume the already-clamped boss single-shot fraction";
        assert WeaponDamage.blastDamage(.30,false,0)==Double.MAX_VALUE:"Ordinary center retains lethal severance";
        assert close(WeaponDamage.distanceToBox(new Vec3(0,0,0),new AABB(3,-2,-2,19,6,2)),3):"Large target's collision volume, not its distant center, determines blast band";
        assert WeaponDamage.distanceToBox(Vec3.ZERO,new AABB(-8,-4,-8,8,4,8))==0;
        System.out.println("PASS weapon projectile geometry: Rhino 8/.15/.97 and M79 1.875/.084 including water; fixed 200tick/Y400 limits; discrete low-arc zeroing at unchanged speed, unreachable fallback and mirrored/vertical muzzle; 4225 bounded 19-block chunk sweeps; portal crossing, single-linked blast middle/outer bands and preserved ordinary/boss center rules");
    }
    private static boolean close(double left,double right){return Math.abs(left-right)<1e-10;}
}
