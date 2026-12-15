package cn.zzydd.ricktechnology.addon.client;

import org.joml.Matrix4f;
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
        assert GunInspectionPose.durationTicks()>0 : "Inspection sampler was not loaded";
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
        anchors();lifecycle();pistolHands();
        if(args.length>0)export(Path.of(args[0]));
        System.out.println("PASS pistol presentation: original beta3 gun/muzzle registration and Rhino single/grenade recoil, zero laser recoil, grip-centered mirrored Steve/Alex native arm vertices, forearms below/behind grip, temporary model state restoration, smooth module reversal and bounded flash/session lifecycle (no OpenGL gameplay claim)");
    }
    private static void anchors(){
        for(boolean yellow:new boolean[]{false,true})for(boolean right:new boolean[]{false,true}){
            Matrix4f matrix=WeaponPoseGeometry.model(yellow,right,RhinoAnimation.Pose.IDENTITY);
            Vector3f muzzle=WeaponPoseGeometry.muzzle(yellow).sub(.5f,.5f,.5f);
            matrix.transformPosition(muzzle);
            // Literals are the server/client contract, independent of the implementation constants.
            near(muzzle.x,right?.22:-.22);near(muzzle.y,-.22);near(muzzle.z,-.65);
            double ratio=WeaponPoseGeometry.projectionRatio(70,110);
            Matrix4f projected=WeaponPoseGeometry.project(matrix,right,ratio);
            Vector3f visible=WeaponPoseGeometry.muzzle(yellow).sub(.5f,.5f,.5f);projected.transformPosition(visible);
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
    private static void lifecycle(){
        WeaponPoseState state=new WeaponPoseState();Object gun=new Object();long now=1_000_000_000L;
        state.update(gun,false,now);assert !state.fired(0,now)&&!state.flash(now):"Uninstalled guns cannot invent feedback";
        state.update(gun,true,now);near(state.weight(now),0);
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
        state.update(gun,false,now);near(state.weight(now),1);assert !state.flash(now)&&!state.fired(0,now);
        near(state.weight(now+215_000_000L),.5);near(state.weight(now+430_000_000L),0);
        // Reversing a module change midway must not snap either the blend or draw timeline.
        state.update(gun,true,now+215_000_000L);near(state.weight(now+215_000_000L),.5);
        double draw=state.drawProgress(now+300_000_000L),weight=state.weight(now+300_000_000L);
        state.update(gun,false,now+300_000_000L);near(state.weight(now+300_000_000L),weight);near(state.drawProgress(now+300_000_000L),draw);
        state.update(new Object(),false,now+400_000_000L);near(state.weight(now+400_000_000L),0);assert !state.flash(now+400_000_000L);
        state.update(gun,true,now);state.fired(0,now);state.reset();assert !state.flash(now)&&!state.installed();
    }
    private static void pistolHands(){
        for(boolean yellow:new boolean[]{false,true})for(boolean primary:new boolean[]{false,true})for(boolean slim:new boolean[]{false,true}){
            Vector3f previous=null;
            for(boolean right:new boolean[]{false,true}){
                Matrix4f matrix=WeaponPoseGeometry.rig(yellow,right,RhinoAnimation.Pose.IDENTITY)
                    .mul(WeaponPoseGeometry.pistolArm(yellow,right,primary,slim));
                float localX=(primary==right?-1:1)*(slim?.5f:1)/16;
                Vector3f palm=matrix.transformPosition(new Vector3f(localX,.5f,0));
                Vector3f grip=WeaponPoseGeometry.model(yellow,right,RhinoAnimation.Pose.IDENTITY)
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
                try{
                    WeaponPresentation.renderNeutralArm(part,pose,new Sink(){public void endVertex(){throw new IllegalStateException("test draw failure");}},0);
                    throw new AssertionError("Expected failing vertex sink");
                }catch(IllegalStateException expected){restored(part);}
                part.loadPose(before);
            }
        }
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
                    WeaponPoseGeometry.projectionRatio(70,90)).mul(WeaponPoseGeometry.pistolArm(yellow,right,primary,false));
                PoseStack pose=new PoseStack();pose.mulPoseMatrix(matrix);var sink=new Sink();
                WeaponPresentation.renderNeutralArm(armPart(primary==right,false),pose,sink,0xf000f0);
                for(float[] vertex:sink.vertices){if(json.length()>1)json.append(',');json.append(Arrays.toString(vertex));}
            }
            Files.writeString(output.resolve((yellow?"yellow":"green")+(right?"-right":"-left")+".json"),json.append(']').toString());
            var matrix=WeaponPoseGeometry.project(WeaponPoseGeometry.model(yellow,right,RhinoAnimation.Pose.IDENTITY),right,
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
