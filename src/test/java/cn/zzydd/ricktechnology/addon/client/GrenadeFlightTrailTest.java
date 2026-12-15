package cn.zzydd.ricktechnology.addon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import java.util.ArrayList;

/** Actual trail sampler and upstream projectile pose, without an OpenGL or world fixture. */
public final class GrenadeFlightTrailTest {
    public static void main(String[] args){
        for(int seed=0;seed<128;seed++){
            var points=new ArrayList<Vec3>();
            GrenadeFlightTrail.spawn(Vec3.ZERO,new Vec3(0,0,1.875),RandomSource.create(seed),(point,life,size)->{
                assert life>=120&&life<160;assert size>=1.5F&&size<2;
                assert point.x>=0&&point.x<.25&&point.x==point.y&&point.y==point.z;points.add(point);
            });
            assert points.size()==1;
            points.clear();GrenadeFlightTrail.spawn(Vec3.ZERO,new Vec3(0,0,32),RandomSource.create(seed),(p,l,s)->points.add(p));
            assert points.size()==16;for(int i=0;i<points.size();i++)assert Math.abs(points.get(i).z-points.get(i).x-i*2)<1e-7;
            points.clear();
            for(Vec3 end:new Vec3[]{new Vec3(0,0,33),Vec3.ZERO,new Vec3(Double.NaN,0,0),new Vec3(Double.POSITIVE_INFINITY,0,0)})
                GrenadeFlightTrail.spawn(Vec3.ZERO,end,RandomSource.create(seed),(p,l,s)->points.add(p));
            assert points.isEmpty();
            // A remote portal exit is a fresh current-tick segment, not joined to the old origin.
            Vec3 exit=new Vec3(1000,64,-1000);
            GrenadeFlightTrail.spawn(exit,exit.add(0,0,1.875),RandomSource.create(seed),(p,l,s)->points.add(p));
            assert points.size()==1&&points.get(0).distanceTo(exit)<.5;
        }
        for(Vec3 direction:new Vec3[]{new Vec3(0,0,1),new Vec3(1,.5,1),new Vec3(0,1,0),new Vec3(-1,-1,-1)}){
            PoseStack pose=new PoseStack();PortalBulletRenderer.grenadePose(pose,direction,.5F);
            // M79 nose -Y becomes -Z after its root's converted +90 X rotation.
            Vector3f nose=pose.last().pose().transformDirection(new Vector3f(0,0,-1)).normalize();
            Vec3 expected=direction.normalize();assert new Vec3(nose.x,nose.y,nose.z).distanceTo(expected)<1e-5;
            Vector3f origin=pose.last().pose().transformPosition(new Vector3f());assert Math.abs(origin.y-.25)<1e-6;
        }
        System.out.println("PASS M79 cloud trail: source profile, bounded two-block sampling, teleport separation, finite guards, and source renderer nose/center transforms. No GPU claim.");
    }
}
