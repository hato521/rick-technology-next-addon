package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.api.GunMounts;
import cn.zzydd.mcmod.rick_technology.client.api.GunInspectionClip;
import cn.zzydd.mcmod.rick_technology.client.api.GunModelDefinition;
import cn.zzydd.mcmod.rick_technology.client.api.GunSpinProfile;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import java.nio.file.*;
import java.util.*;

/** No OpenGL fake: verifies real source keyframes, pose anchors and bounded animation lifecycle. */
public final class WeaponPresentationTest {
    public static void main(String[] args)throws Exception{
        assert WeaponPresentationTest.class.getResource("/assets/rick_technology_addon/animations/glock17_inspection.json")==null
            : "GeckoLib scans this directory and cannot parse the inspection sampler";
        assert GunInspectionPose.durationTicks()==117 : "Default inspection must retain the accepted timing";
        RhinoAnimation animation=RhinoAnimation.load();
        near(animation.duration("shoot"),.7);near(animation.duration("draw"),.7667);
        var peak=animation.pose("shoot","root",.0667);
        near(peak.rotation().x(),-27.47747);near(peak.position().z(),1.745);
        near(animation.pose("shoot","root",.5).position().z(),0);
        near(animation.pose("draw","root",0).position().y(),-15.29625);
        near(animation.pose("static_idle","righthand",0).rotation().x(),93.96827);
        for(int i=0;i<=700;i++){
            var pose=animation.pose("shoot","root",i/1000.0);
            assert Double.isFinite(pose.rotation().x())&&Double.isFinite(pose.position().z());
        }
        anchors();lifecycle();pistolHands();modelPoses();
        if(args.length>0)export(Path.of(args[0]));
        System.out.println("PASS pistol presentation: classic and custom model anchors, mirrored grip inspection curves, spin profiles, Rhino feedback, native Steve/Alex arm vertices, bounded model and module transitions (no OpenGL gameplay claim)");
    }
    private static void anchors(){
        for(boolean yellow:new boolean[]{false,true})for(boolean right:new boolean[]{false,true}){
            Matrix4f matrix=WeaponPoseGeometry.model(GunMounts.of(yellow),yellow,right,RhinoAnimation.Pose.IDENTITY);
            Vector3f muzzle=WeaponPoseGeometry.muzzle(GunMounts.of(yellow)).sub(.5f,.5f,.5f);
            matrix.transformPosition(muzzle);
            // Literals are the server/client contract, independent of the implementation constants.
            near(muzzle.x,right?.22:-.22);near(muzzle.y,-.22);near(muzzle.z,-.65);
            double ratio=WeaponPoseGeometry.projectionRatio(70,110);
            Matrix4f projected=WeaponPoseGeometry.project(matrix,right,ratio);
            Vector3f visible=WeaponPoseGeometry.muzzle(GunMounts.of(yellow)).sub(.5f,.5f,.5f);projected.transformPosition(visible);
            double actual=visible.x/-visible.z/java.lang.Math.tan(java.lang.Math.toRadians(35));
            double expected=(right?.22:-.22)/.65/java.lang.Math.tan(java.lang.Math.toRadians(55));near(actual,expected);
            near(WeaponPoseGeometry.projectionRatio(Double.NaN,110),1);
            Vector3f grip=new Vector3f(yellow?1.04f:1.05f,.25f,.5f).sub(.5f,.5f,.5f);
            matrix.transformPosition(grip);assert grip.z<-.15:"Original grip must remain in front of the camera";
            Matrix4f other=new Matrix4f().translation(1,2,3).rotateY(.4f).scale(.6f);
            assert WeaponPoseGeometry.blend(other,matrix,0).equals(other,1e-5f);
            assert WeaponPoseGeometry.blend(other,matrix,1).equals(matrix,1e-5f);
        }
    }
    private static GunModelDefinition fixture(){
        var id=new ResourceLocation("test","independent");
        var mounts=new GunMounts(new GunMounts.Point(-.39f,.64f,.50f),new GunMounts.Point(.73f,.15f,.50f),
                new GunMounts.Point(.22f,1.03f,.50f),-14,.25f);
        return GunModelDefinition.builder(id).body(id).mounts(mounts)
                .spin(new GunSpinProfile(36,-.32f,-1.03f))
                .inspection(new GunInspectionClip(List.of(new GunInspectionClip.Key(0,0,0,0,0,0,0),
                        new GunInspectionClip.Key(12,.04f,.02f,.05f,10,45,-12),
                        new GunInspectionClip.Key(31,-.01f,-.04f,.08f,25,-41,5)))).build();
    }
    private static void modelPoses(){
        var definition=fixture();
        var clip=definition.inspection();
        var mounts=definition.mounts();
        near(GunInspectionPose.holdTicks(null),106);
        near(GunInspectionPose.holdTicks(clip),31);
        for(boolean right:new boolean[]{false,true}){
            int side=right?1:-1;
            var palm=new Vector3f();
            var rotation=new Quaternionf();
            GunInspectionPose.sample(clip,12,right,palm,rotation);
            near(palm.x,.21*side);near(palm.y,-.18);near(palm.z,-.69);
            GunInspectionPose.sample(clip,6,right,palm,rotation);
            near(palm.x,.19*side);near(palm.y,-.19);near(palm.z,-.715);
            GunInspectionPose.sample(clip,42,right,palm,rotation);
            near(palm.x,.16*side);near(palm.y,-.24);near(palm.z,-.66);
            assert GunInspectionPose.armPose(new Vector3f(side*.38f,-.61f,-.23f),right,false,1,null).isFinite();
            var offset=new Vector3f();
            GunSpinPose.setOffset(palm,side,definition.spin(),offset);
            near(offset.y+palm.y,-.32);near(offset.z+palm.z,-1.03);
            GunSpinPose.setOffset(palm,side,GunSpinProfile.DEFAULT,offset);
            near(offset.y+palm.y,-.22);near(offset.z+palm.z,-.91);
            var rig=WeaponPoseGeometry.rig(false,right,RhinoAnimation.Pose.IDENTITY);
            var model=WeaponPoseGeometry.model(mounts,false,right,RhinoAnimation.Pose.IDENTITY);
            Vector3f nose=model.transformPosition(WeaponPoseGeometry.muzzle(mounts).sub(.5f,.5f,.5f));
            near(nose.x,.22*side);near(nose.y,-.22);near(nose.z,-.65);
            var arm=rig.mul(WeaponPoseGeometry.pistolArm(mounts,false,right,true,false));
            var grip=model.transformPosition(new Vector3f(.73f,.15f,.5f).sub(.5f,.5f,.5f));
            assert arm.transformPosition(new Vector3f(-side/16f,.5f,0)).distance(grip)<.04f;
        }
        for(int frame=0;frame<=42*8;frame++){
            Vector3f previous=null;
            for(boolean right:new boolean[]{false,true}){
                var palm=new Vector3f();var turn=new Quaternionf();
                GunInspectionPose.sample(clip,frame/8f,right,palm,turn);
                var held=GunInspectionPose.target(mounts,right,false,palm,turn);
                assert held.transformPosition(new Vector3f(.23f,-.35f,0)).distance(palm)<1e-5f;
                for(boolean slim:new boolean[]{true,false})for(boolean armRight:new boolean[]{true,false}){
                    var arm=GunInspectionPose.armPose(palm,armRight,slim,1,null);
                    float x=(armRight?-1:1)*(slim?.5f:1)/16;
                    near(arm.transformPosition(new Vector3f(x,.625f,0)).distance(palm),.58*2/16);
                    var shoulder=arm.transformPosition(new Vector3f(x,-.125f,0));
                    near(shoulder.x,armRight?.38:-.38);near(shoulder.y,-.61);near(shoulder.z,-.23);
                }
                var nose=held.transformPosition(WeaponPoseGeometry.muzzle(mounts).sub(.5f,.5f,.5f));
                if(previous!=null){near(nose.x,-previous.x);near(nose.y,previous.y);near(nose.z,previous.z);}
                previous=nose;
            }
        }
    }
    private static void lifecycle(){
        var model=fixture();
        WeaponPoseState state=new WeaponPoseState();Object gun=new Object();long now=1_000_000_000L;
        state.update(gun,model,false,now);assert !state.fired(0,now)&&!state.flash(now):"Uninstalled guns cannot invent feedback";
        state.update(gun,model,true,now);near(state.weight(now),0);
        near(state.weight(now+265_000_000L),.5);near(state.weight(now+530_000_000L),1);
        now+=530_000_000L;assert state.fired(0,now);
        assert state.flash(now+100_000_000L):"A delayed first render gets one flash opportunity";
        state.flashed();assert !state.flash(now+100_000_000L);
        near(state.shotWeight(now),1);state.stop(now);near(state.shotWeight(now),1);
        assert state.fired(1,now);near(state.shotWeight(now),0);state.stop(now);
        near(state.shotWeight(now+100_000_000L),0);
        for(int i=0;i<=700;i++)near(state.shotWeight(now+i*1_000_000L),0);
        assert state.flash(now):"Removing laser recoil must preserve its accepted-shot flash";
        for(int mode:new int[]{0,2}){
            assert state.fired(mode,now);near(state.shotWeight(now),1);near(state.shotWeight(now+699_000_000L),1);
            near(state.shotWeight(now+700_000_000L),0);
        }
        assert state.fired(2,now);assert !state.flash(now+700_000_000L):"No stale flash after a menu/perspective pause";
        state.update(gun,model,false,now);near(state.weight(now),1);assert !state.flash(now)&&!state.fired(0,now);
        near(state.weight(now+215_000_000L),.5);near(state.weight(now+430_000_000L),0);
        // Reversing a module change midway must not snap either the blend or draw timeline.
        state.update(gun,model,true,now+215_000_000L);near(state.weight(now+215_000_000L),.5);
        double draw=state.drawProgress(now+300_000_000L),weight=state.weight(now+300_000_000L);
        state.update(gun,model,false,now+300_000_000L);near(state.weight(now+300_000_000L),weight);near(state.drawProgress(now+300_000_000L),draw);
        state.update(new Object(),model,false,now+400_000_000L);near(state.weight(now+400_000_000L),0);assert !state.flash(now+400_000_000L);
        state.update(gun,model,true,now);state.fired(0,now);state.reset();assert !state.flash(now)&&!state.installed();
        state.update(gun,model,true,now);state.fired(0,now);
        state.update(gun,model,true,now);assert state.flash(now);
        state.update(gun,fixture(),true,now);assert !state.flash(now)&&state.installed():"A re-baked model invalidates stale feedback";
    }
    private static void pistolHands(){
        for(boolean yellow:new boolean[]{false,true})for(boolean primary:new boolean[]{false,true})for(boolean slim:new boolean[]{false,true}){
            Vector3f previous=null;
            for(boolean right:new boolean[]{false,true}){
                Matrix4f matrix=WeaponPoseGeometry.rig(yellow,right,RhinoAnimation.Pose.IDENTITY)
                    .mul(WeaponPoseGeometry.pistolArm(GunMounts.of(yellow),yellow,right,primary,slim));
                float localX=(primary==right?-1:1)*(slim?.5f:1)/16;
                Vector3f palm=matrix.transformPosition(new Vector3f(localX,.5f,0));
                Vector3f grip=WeaponPoseGeometry.model(GunMounts.of(yellow),yellow,right,RhinoAnimation.Pose.IDENTITY)
                    .transformPosition(new Vector3f(yellow?1.025f:.88f,.18f,.5f).sub(.5f,.5f,.5f));
                assert palm.distance(grip)<.08:"Both palms meet the rear grip, not the barrel";
                Vector3f forearm=matrix.transformPosition(new Vector3f(localX,-.125f,0));
                assert forearm.y<palm.y-.2&&forearm.z>palm.z+.2:"Forearms extend from below and behind the wrist";
                if(previous!=null){near(palm.x,-previous.x);near(palm.y,previous.y);near(palm.z,previous.z);}
                previous=palm;
                ModelPart part=armPart(primary==right,slim);var before=part.storePose();
                // Renderer models are shared. Even non-neutral hidden/scaled parts must be restored.
                part.x=12;part.y=-4;part.z=7;part.xRot=.3f;part.yRot=-.2f;part.zRot=.1f;
                part.xScale=2;part.yScale=3;part.zScale=4;part.visible=false;part.skipDraw=true;
                PoseStack pose=new PoseStack();pose.mulPoseMatrix(matrix);var sink=new Sink();
                WeaponPresentation.renderNeutralArm(part,pose,sink,0xf000f0);
                assert sink.vertices.size()==24:"Render actual native arm cube faces, including hidden shared-model state";
                restored(part);
                receiverClearance(sink,grip,yellow);
                var sleeve=PlayerModel.createMesh(CubeDeformation.NONE,slim).getRoot().bake(64,64)
                    .getChild(primary==right?"right_sleeve":"left_sleeve");
                var coat=new Sink();
                WeaponPresentation.renderNeutralArm(sleeve,pose,coat,0xf000f0);
                assert coat.vertices.size()==24:"Keep the whole sleeve with the arm";
                receiverClearance(coat,grip,yellow);
                try{
                    WeaponPresentation.renderNeutralArm(part,pose,new Sink(){public void endVertex(){throw new IllegalStateException("test draw failure");}},0);
                    throw new AssertionError("Expected failing vertex sink");
                }catch(IllegalStateException expected){restored(part);}
                part.loadPose(before);
            }
        }
    }
    private static void receiverClearance(Sink mesh,Vector3f grip,boolean yellow){
        // Measured vertical room at the palm, including the slope towards the rear bevel.
        // The grip and arm are in the same idle rig, so this bound is independent of FOV and skin color.
        float room=yellow?.097f:.122f;
        for(var vertex:mesh.vertices)
            assert vertex[1]-grip.y<room:"Receiver top pierced by "+(yellow?"yellow":"green")+" gun hand or sleeve";
    }
    private static void restored(ModelPart part){
        near(part.x,12);near(part.y,-4);near(part.z,7);near(part.xRot,.3);near(part.yRot,-.2);near(part.zRot,.1);
        near(part.xScale,2);near(part.yScale,3);near(part.zScale,4);assert !part.visible&&part.skipDraw;
    }
    private static ModelPart armPart(boolean right,boolean slim){
        return PlayerModel.createMesh(CubeDeformation.NONE,slim).getRoot().bake(64,64).getChild(right?"right_arm":"left_arm");
    }
    private static void export(Path output)throws Exception{
        Files.createDirectories(output);
        for(boolean yellow:new boolean[]{false,true})for(boolean right:new boolean[]{false,true}){
            var json=new StringBuilder("[");
            for(boolean primary:new boolean[]{true,false}){
                var matrix=WeaponPoseGeometry.project(WeaponPoseGeometry.rig(yellow,right,RhinoAnimation.Pose.IDENTITY),right,
                    WeaponPoseGeometry.projectionRatio(70,90)).mul(WeaponPoseGeometry.pistolArm(GunMounts.of(yellow),yellow,right,primary,false));
                PoseStack pose=new PoseStack();pose.mulPoseMatrix(matrix);var sink=new Sink();
                WeaponPresentation.renderNeutralArm(armPart(primary==right,false),pose,sink,0xf000f0);
                for(float[] vertex:sink.vertices){if(json.length()>1)json.append(',');json.append(Arrays.toString(vertex));}
            }
            Files.writeString(output.resolve((yellow?"yellow":"green")+(right?"-right":"-left")+".json"),json.append(']').toString());
            var matrix=WeaponPoseGeometry.project(WeaponPoseGeometry.model(GunMounts.of(yellow),yellow,right,RhinoAnimation.Pose.IDENTITY),right,
                WeaponPoseGeometry.projectionRatio(70,90));
            Files.writeString(output.resolve((yellow?"yellow":"green")+(right?"-right":"-left")+"-model.json"),Arrays.toString(matrix.get(new float[16])));
        }
    }
    private static class Sink implements VertexConsumer{
        final List<float[]> vertices=new ArrayList<>();float[] current=new float[5];
        public VertexConsumer vertex(double x,double y,double z){current[0]=(float)x;current[1]=(float)y;current[2]=(float)z;return this;}
        public VertexConsumer color(int r,int g,int b,int a){return this;}
        public VertexConsumer uv(float u,float v){current[3]=u;current[4]=v;return this;}
        public VertexConsumer overlayCoords(int u,int v){return this;}
        public VertexConsumer uv2(int u,int v){return this;}
        public VertexConsumer normal(float x,float y,float z){return this;}
        public void endVertex(){for(float v:current)assert Float.isFinite(v);vertices.add(current);current=new float[5];}
        public void defaultColor(int r,int g,int b,int a){}
        public void unsetDefaultColor(){}
    }
    private static void near(double actual,double expected){assert java.lang.Math.abs(actual-expected)<2e-5:actual+" != "+expected;}
}
