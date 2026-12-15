package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.api.GunMounts;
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

/** TaCZ 1.1.8-hotfix2 Glock 17 loaded inspect, retargeted to the native portal-gun grip.
 * The two hand tracks are siblings of g17 in the source rig. Composing them with g17 would
 * rotate the arms twice. Only their placement at rest is fitted to the two different shells. */
public final class GunInspectionPose {
    private static final float RAD=(float)(Math.PI/180);
    private static final float UNIT=.035f;
    // The last quiet tilted hold is at 5.30 s. The support hand reaches at 5.55 s,
    // followed by the first magazine displacement at 6.0333 s in the upstream loaded inspect.
    static final float HOLD_END=106, HOST_RETURN=109, END=117;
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
    public static float durationTicks(){return CLIP==null?0:END;}

    static float smooth(float value){
        float t=Math.max(0,Math.min(1,value));
        return t*t*(3-2*t);
    }

    public static void render(AbstractClientPlayer player,ItemStack gun,boolean right,boolean yellow,
                              float equip,float swing,float elapsedTicks,PoseStack pose,MultiBufferSource buffers,int light){
        if(CLIP==null)return;
        float time=Math.max(0,Math.min(HOLD_END,elapsedTicks)/20);
        float side=right?1:-1;
        float weight=smooth(elapsedTicks/5);
        if(!GunInspection.handBack()&&!GunInspection.punchyReturn())weight*=1-smooth((elapsedTicks-HOLD_END)/(END-HOLD_END));
        var grip=GunMounts.of(yellow).grip();
        var localGrip=new Vector3f(grip.x()-.5f,grip.y()-.5f,grip.z()-.5f);
        var restingPalm=new Vector3f(side*.17f,-.20f,-.74f);
        // Offset between g17's pivot and the gripping palm at rest, in the portal rig's view frame.
        var wristOffset=new Vector3f(side*.026f,-.055f,-.031f);
        var turn=CLIP.body.orientation(time,right);
        var pivot=new Vector3f(restingPalm).sub(wristOffset).add(CLIP.body.movement(time,right));
        var gunPalm=turn.transform(new Vector3f(wristOffset)).add(pivot);
        var target=new Matrix4f().translation(gunPalm).rotate(turn)
                .rotateY((right?-69:-111)*RAD).scale(yellow?.24f:.32f).translate(localGrip.negate());
        var model=WeaponPoseGeometry.blend(WeaponPresentation.nativePose(gun,player,right,equip,swing),target,weight);
        pose.pushPose();
        try{
            WeaponPresentation.apply(pose,GunInspection.towardPunchy(model,pose,-1,elapsedTicks));
            RickTechnologyClientApi.withHeldAppearance(gun,right,()->Minecraft.getInstance().getItemRenderer()
                    .renderStatic(player,gun,ItemDisplayContext.NONE,false,pose,buffers,player.level(),light,OverlayTexture.NO_OVERLAY,player.getId()));
        }finally{pose.popPose();}
        if(player.isInvisible()||weight<=0)return;
        var renderer=Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player);
        if(!(renderer instanceof PlayerRenderer skin))return;
        // Primary palm stays against the physical OBJ handle. Small independent wrist movement
        // from the source survives the change in handle thickness without detaching the hand.
        var mainPalm=new Vector3f(restingPalm).add(CLIP.main.movement(time,right)).lerp(gunPalm,.85f);
        drawArm(player,skin,pose,buffers,light,right,right,CLIP.main,time,elapsedTicks,GunInspection.armWeight(right,elapsedTicks,weight),mainPalm);
        if(player.getOffhandItem().isEmpty()){
            var supportPalm=new Vector3f(restingPalm).add(-side*.07f,-.028f,-.035f).add(CLIP.support.movement(time,right));
            drawArm(player,skin,pose,buffers,light,!right,right,CLIP.support,time,elapsedTicks,GunInspection.armWeight(!right,elapsedTicks,weight),supportPalm);
        }
    }
    private static void drawArm(AbstractClientPlayer player,PlayerRenderer skin,PoseStack pose,MultiBufferSource buffers,
                                int light,boolean armRight,boolean right,Bone bone,float time,float age,float weight,Vector3f palm){
        float side=armRight?1:-1;
        var idleDirection=new Vector3f(-side*.27f,.39f,-.48f).normalize();
        var rotation=bone.orientation(time,right).mul(new Quaternionf().rotationTo(new Vector3f(0,1,0),idleDirection));
        float palmX=-side*("slim".equals(player.getModelName())?.5f:1f)/16;
        var arm=new Matrix4f().translation(palm.x,palm.y-(1-weight)*.7f,palm.z)
                .rotate(rotation).scale(.58f).translate(-palmX,-.5f,0);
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
