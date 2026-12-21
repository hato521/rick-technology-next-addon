package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.api.GunMounts;
import cn.zzydd.mcmod.rick_technology.client.api.GunInspectionClip;
import cn.zzydd.mcmod.rick_technology.client.api.GunModelDefinition;
import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** A model's optional GunInspectionClip drives the gripping palm, with both arms placed here.
 * The default TaCZ 1.1.8-hotfix2 Glock 17 loaded inspect remains available to any model.
 * The two hand tracks are siblings of g17 in the source rig. Composing them with g17 would
 * rotate the arms twice. Only their placement at rest is fitted to the two different shells. */
public final class GunInspectionPose {
    private static final float RAD=(float)(Math.PI/180);
    private static final float UNIT=.035f;
    // The last quiet tilted hold is at 5.30 s. The support hand reaches at 5.55 s,
    // followed by the first magazine displacement at 6.0333 s in the upstream loaded inspect.
    private static final float CLASSIC_HOLD=106;
    static final float RETURN_TICKS=11;
    private static final String RESOURCE="/assets/rick_technology_addon/gun_animations/glock17_inspection.json";
    private static final Clip CLIP=load();
    private GunInspectionPose(){}

    private record Channel(float[] times,Vector3f[] values){
        static Channel read(JsonArray array){
            float[] times=new float[array.size()];
            Vector3f[] values=new Vector3f[array.size()];
            for(int i=0;i<times.length;i++){
                JsonArray row=array.get(i).getAsJsonArray();
                times[i]=row.get(0).getAsFloat();
                values[i]=new Vector3f(row.get(1).getAsFloat(),row.get(2).getAsFloat(),row.get(3).getAsFloat());
            }
            return new Channel(times,values);
        }
        Vector3f sample(float seconds){
            int i=Arrays.binarySearch(times,seconds);
            if(i>=0)return new Vector3f(values[i]);
            int next=-i-1;
            if(next==0)return new Vector3f(values[0]);
            if(next==times.length)return new Vector3f(values[next-1]);
            float t=(seconds-times[next-1])/(times[next]-times[next-1]);
            return new Vector3f(values[next-1]).lerp(values[next],t);
        }
    }
    private record Bone(Channel position,Channel rotation){
        static Bone read(JsonObject bones,String name){
            JsonObject bone=bones.getAsJsonObject(name);
            return new Bone(Channel.read(bone.getAsJsonArray("position")),Channel.read(bone.getAsJsonArray("rotation")));
        }
        Vector3f movement(float seconds,boolean right){
            Vector3f delta=position.sample(seconds).sub(position.values[0]).mul(UNIT);
            if(right)delta.x=-delta.x;
            return delta;
        }
        Quaternionf orientation(float seconds,boolean right){
            return rotation(rotation.sample(seconds),right)
                    .mul(rotation(rotation.values[0],right).conjugate());
        }
        private static Quaternionf rotation(Vector3f value,boolean right){
            float side=right?1:-1;
            return new Quaternionf().rotationZYX(side*value.z*RAD,-side*value.y*RAD,-value.x*RAD);
        }
    }
    private record Clip(float seconds,Bone body,Bone main,Bone support){}
    private static Clip load(){
        try(var stream=GunInspectionPose.class.getResourceAsStream(RESOURCE)){
            if(stream==null)throw new IOException("Missing "+RESOURCE);
            var json=JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();
            var bones=json.getAsJsonObject("channels");
            return new Clip(json.get("duration").getAsFloat(),Bone.read(bones,"g17"),
                    Bone.read(bones,"righthand"),Bone.read(bones,"lefthand"));
        }catch(IOException|RuntimeException ex){
            Diagnostics.error("GUN_INSPECT_ASSET",ex);
            return null;
        }
    }
    public static float durationTicks(){return CLIP==null?0:CLASSIC_HOLD+RETURN_TICKS;}
    static float holdTicks(GunInspectionClip clip){
        if(clip==null)return CLIP==null?0:CLASSIC_HOLD;
        return clip.keys().get(clip.keys().size()-1).tick();
    }

    static float smooth(float value){
        float t=Math.max(0,Math.min(1,value));
        return t*t*(3-2*t);
    }

    /** Relative to the neutral right-handed grip. Reflect X, yaw and roll for the other arm.
     * Offsets are camera-space blocks; applying OBJ scale to them would change the inspection path. */
    static void sample(GunInspectionClip clip,float ticks,boolean right,Vector3f palm,Quaternionf turn){
        var keys=clip.keys();
        int lo=0,hi=keys.size()-1;
        while(hi-lo>1){
            int mid=(lo+hi)>>>1;
            if(keys.get(mid).tick()<=ticks)lo=mid;else hi=mid;
        }
        var a=keys.get(lo);
        var b=keys.get(hi);
        float t=smooth((ticks-a.tick())/(b.tick()-a.tick()));
        float side=right?1:-1;
        palm.set(side*(.17f+a.x()+(b.x()-a.x())*t),-.20f+a.y()+(b.y()-a.y())*t,-.74f+a.z()+(b.z()-a.z())*t);
        turn.rotationZYX(side*(a.roll()+(b.roll()-a.roll())*t)*RAD,
                side*(a.yaw()+(b.yaw()-a.yaw())*t)*RAD,(a.pitch()+(b.pitch()-a.pitch())*t)*RAD);
    }

    static Matrix4f target(GunMounts mounts,boolean right,boolean yellow,Vector3f palm,Quaternionf turn){
        var grip=mounts.grip();
        return new Matrix4f().translation(palm).rotate(turn)
                .rotateY((right?-69:-111)*RAD).scale(yellow?.24f:.32f)
                .translate(.5f-grip.x(),.5f-grip.y(),.5f-grip.z());
    }

    static void render(AbstractClientPlayer player,ItemStack gun,GunModelDefinition definition,boolean right,boolean yellow,
                       float equip,float swing,float elapsedTicks,PoseStack pose,MultiBufferSource buffers,int light){
        var custom=definition.inspection();
        float hold=holdTicks(custom);
        if(hold<=0)return;
        float time=Math.max(0,Math.min(hold,elapsedTicks)/20);
        float side=right?1:-1;
        float weight=smooth(elapsedTicks/5);
        if(!GunInspection.handBack()&&!GunInspection.punchyReturn())weight*=1-smooth((elapsedTicks-hold)/RETURN_TICKS);
        var restingPalm=new Vector3f(side*.17f,-.20f,-.74f);
        Vector3f gunPalm;
        Quaternionf turn;
        if(custom!=null){
            gunPalm=new Vector3f();turn=new Quaternionf();
            sample(custom,elapsedTicks,right,gunPalm,turn);
        }else{
            // Offset between g17's pivot and the gripping palm at rest, in the portal rig's view frame.
            var wristOffset=new Vector3f(side*.026f,-.055f,-.031f);
            turn=CLIP.body.orientation(time,right);
            var pivot=new Vector3f(restingPalm).sub(wristOffset).add(CLIP.body.movement(time,right));
            gunPalm=turn.transform(new Vector3f(wristOffset)).add(pivot);
        }
        var target=target(definition.mounts(),right,yellow,gunPalm,turn);
        var model=WeaponPoseGeometry.blend(WeaponPresentation.nativePose(gun,right,equip,swing),target,weight);
        pose.pushPose();
        try{
            WeaponPresentation.apply(pose,GunInspection.towardPunchy(model,pose,-1,elapsedTicks));
            RickTechnologyClientApi.withHeldAppearance(gun,right,()->Minecraft.getInstance().getItemRenderer()
                    .renderStatic(player,gun,ItemDisplayContext.NONE,false,pose,buffers,player.level(),light,OverlayTexture.NO_OVERLAY,player.getId()));
        }finally{pose.popPose();}
        if(player.isInvisible()||weight<=0)return;
        var renderer=Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player);
        if(!(renderer instanceof PlayerRenderer skin))return;
        if(custom!=null){
            // A single hand track is sufficient. Keep the primary skin at the grip, cup it with
            // the support hand if free and let each forearm reach back towards its own shoulder.
            var palm=new Vector3f(gunPalm).add(side*.014f,0,.005f);
            drawArm(player,skin,pose,buffers,light,right,null,elapsedTicks,weight,palm);
            if(player.getOffhandItem().isEmpty()){
                // 托手始终从副手一侧向内托住握把。翻看另一面时不随模型转到主手的外侧。
                var support=turn.transform(new Vector3f(-side*.115f,-.042f,-.061f));
                support.x=side*Math.min(-.108f,side*support.x);
                support.y=Math.min(-.02f,support.y);
                support.add(gunPalm);
                drawArm(player,skin,pose,buffers,light,!right,null,elapsedTicks,weight,support);
            }
            return;
        }
        // Primary palm stays against the physical OBJ handle. Small independent wrist movement
        // from the source survives the change in handle thickness without detaching the hand.
        var mainPalm=new Vector3f(restingPalm).add(CLIP.main.movement(time,right)).lerp(gunPalm,.85f);
        drawArm(player,skin,pose,buffers,light,right,classicArm(CLIP.main,time,right,right),elapsedTicks,weight,mainPalm);
        if(player.getOffhandItem().isEmpty()){
            var supportPalm=new Vector3f(restingPalm).add(-side*.07f,-.028f,-.035f).add(CLIP.support.movement(time,right));
            drawArm(player,skin,pose,buffers,light,!right,classicArm(CLIP.support,time,right,!right),elapsedTicks,weight,supportPalm);
        }
    }
    private static Quaternionf classicArm(Bone bone,float time,boolean right,boolean armRight){
        float side=armRight?1:-1;
        var idleDirection=new Vector3f(-side*.27f,.39f,-.48f).normalize();
        return bone.orientation(time,right).mul(new Quaternionf().rotationTo(new Vector3f(0,1,0),idleDirection));
    }
    static Matrix4f armPose(Vector3f palm,boolean armRight,boolean slim,float weight,Quaternionf classic){
        float palmX=(armRight?-1:1)*(slim?.5f:1f)/16;
        var arm=new Matrix4f().translation(palm.x,palm.y-(1-weight)*.7f,palm.z);
        if(classic!=null)return arm.rotate(classic).scale(.58f).translate(-palmX,-.5f,0);

        // Keyframed grips can cross the camera's centre. Stretch the forearm to an offscreen
        // shoulder, keeping the fingertips exactly two skin pixels beyond the grip in Steve/Alex.
        var ray=new Vector3f(palm).sub(armRight?.38f:-.38f,-.61f,-.23f);
        float reach=ray.length();
        if(reach<1.e-4f)ray.set(0,1,0);else ray.div(reach);
        float fingers=2*.58f/16;
        float length=Math.max(.58f,(reach+fingers)/.75f);
        return arm.rotate(new Quaternionf().rotationTo(new Vector3f(0,1,0),ray))
                .scale(.58f,length,.58f).translate(-palmX,-.625f+fingers/length,0);
    }
    private static void drawArm(AbstractClientPlayer player,PlayerRenderer skin,PoseStack pose,MultiBufferSource buffers,
                                int light,boolean armRight,Quaternionf rotation,float age,float weight,Vector3f palm){
        var arm=armPose(palm,armRight,"slim".equals(player.getModelName()),GunInspection.armWeight(armRight,age,weight),rotation);
        var model=skin.getModel();
        var texture=player.getSkinTextureLocation();
        pose.pushPose();
        try{
            WeaponPresentation.apply(pose,GunInspection.towardPunchy(arm,pose,armRight?1:0,age));
            GunInspection.rememberArm(armRight,pose.last().pose());
            WeaponPresentation.renderNeutralArm(armRight?model.rightArm:model.leftArm,pose,buffers.getBuffer(RenderType.entitySolid(texture)),light);
            if(player.isModelPartShown(armRight?PlayerModelPart.RIGHT_SLEEVE:PlayerModelPart.LEFT_SLEEVE))
                WeaponPresentation.renderNeutralArm(armRight?model.rightSleeve:model.leftSleeve,pose,buffers.getBuffer(RenderType.entityTranslucent(texture)),light);
        }finally{pose.popPose();}
    }
}
