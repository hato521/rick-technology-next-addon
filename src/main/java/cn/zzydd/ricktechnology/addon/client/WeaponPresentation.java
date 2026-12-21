package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.api.GunMounts;
import cn.zzydd.mcmod.rick_technology.client.api.GunClientModels;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.mixin.WeaponCameraAccess;
import cn.zzydd.ricktechnology.addon.server.RefundService;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.*;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.*;
import java.util.UUID;

/** 【主附属】WeaponHandMixin 只替换杀伤模块枪的第一人称握姿，
 * GunClientModels 解析本体和第三方外观的握把、前端与展示变换。普通传送枪保留原手持动画。
 * 联动：ClientWeaponFeedback 的成功开火 S2C -> fired/stop；ModuleStore 授权；
 * WeaponPoseGeometry -> weapon/MuzzleAim 唯一枪口坐标；RhinoAnimation/WeaponPoseState 管理有限动画。
 * beta5 only replaces the skin-arm grip; the beta3 gun rig is retained. Laser recoil is disabled
 * in WeaponPoseState, while the single/grenade root animation and flash remain unchanged.
 * Authorized Rhino flash/root animation:
 * https://github.com/MCModderAnchor/TACZ/tree/b482eff8c94a733ac8d0910193fca3893954027c
 */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,value=Dist.CLIENT)
public final class WeaponPresentation {
    private static final WeaponPoseState[] HANDS={new WeaponPoseState(),new WeaponPoseState()};
    private static final ResourceLocation FLASH=new ResourceLocation(RickTechnologyAddon.ID,"textures/weapon/rhino_muzzle_flash.png");
    private static RhinoAnimation animation;
    private static boolean loadAttempted;
    private static Object world,player;
    private WeaponPresentation(){}

    /** Called only by a validated successful-fire packet on the client game thread. */
    public static void fired(UUID owner,int mode,int hand,boolean yellow){
        sync();var local=Minecraft.getInstance().player;
        if(local==null||!local.getUUID().equals(owner)||hand<0||hand>1||mode<0||mode>2)return;
        ItemStack gun=local.getItemInHand(InteractionHand.values()[hand]);
        if(!ModuleStore.lethalActive(gun)||ModuleStore.weaponMode(gun)!=mode||yellow!=yellow(gun))return;
        long now=System.nanoTime();HANDS[hand].update(key(gun),GunClientModels.resolve(gun),true,now);HANDS[hand].fired(mode,now);
    }
    public static void stop(){long now=System.nanoTime();for(var state:HANDS)state.stop(now);}
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event){
        if(event.phase!=TickEvent.Phase.END)return;
        sync();var local=Minecraft.getInstance().player;if(local==null)return;
        long now=System.nanoTime();
        for(InteractionHand hand:InteractionHand.values()){
            ItemStack gun=local.getItemInHand(hand);
            if(ModuleStore.supported(gun))HANDS[hand.ordinal()].update(key(gun),GunClientModels.resolve(gun),projectileMode(gun),now);
            else HANDS[hand.ordinal()].reset();
        }
    }
    private static void sync(){
        var mc=Minecraft.getInstance();
        if(world==mc.level&&player==mc.player)return;
        world=mc.level;player=mc.player;for(var state:HANDS)state.reset();
    }
    private static Object key(ItemStack gun){
        return gun.hasTag()&&gun.getTag().hasUUID(RefundService.GUN_ID)?gun.getTag().getUUID(RefundService.GUN_ID):gun;
    }
    private static boolean yellow(ItemStack gun){return gun.getItem() instanceof PortalGunItem item&&item.tier()==PortalGunTier.EVIL_MORTY;}
    static boolean projectileMode(ItemStack gun){
        return ModuleStore.lethalActive(gun)&&!cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService.mode(gun);
    }
    private static boolean ready(){
        if(!loadAttempted){
            loadAttempted=true;
            try{animation=RhinoAnimation.load();Diagnostics.info("WEAPON_POSE_READY","source","TACZ_Rhino357","hands",2,"grip","pistol","laserRecoil",false);}
            catch(Exception failure){Diagnostics.error("WEAPON_POSE_ASSET_FAILED",failure);}
        }
        return animation!=null;
    }

    /** Local first-person hook; returning false leaves native rendering entirely intact. */
    public static boolean render(AbstractClientPlayer local,InteractionHand hand,ItemStack stack,float equip,float swing,float partial,
            PoseStack pose,MultiBufferSource buffers,int light){
        sync();var mc=Minecraft.getInstance();
        if(local!=mc.player||mc.level==null||mc.getCameraEntity()!=local||local.isScoping()||!mc.options.getCameraType().isFirstPerson())return false;
        if(stack.isEmpty()){
            // A left/offhand gun may render both pistol hands: do not draw a duplicate empty main arm.
            return hand==InteractionHand.MAIN_HAND&&projectileMode(local.getOffhandItem())&&ready()
                &&HANDS[InteractionHand.OFF_HAND.ordinal()].weight(System.nanoTime())>0;
        }
        if(!ModuleStore.supported(stack))return false;
        WeaponPoseState state=HANDS[hand.ordinal()];long now=System.nanoTime();
        // Inspect the actual held stack, not an equip-animation snapshot from before module removal.
        ItemStack current=local.getItemInHand(hand);
        if(!ModuleStore.supported(current)||!key(stack).equals(key(current)))return false;
        var definition=GunClientModels.resolve(current);
        if(stack!=current&&GunClientModels.resolve(stack)!=definition)return false;
        state.update(key(current),definition,projectileMode(current),now);
        float weight=(float)state.weight(now);if(weight<=0||!ready())return false;
        boolean right=(hand==InteractionHand.MAIN_HAND?local.getMainArm():local.getMainArm().getOpposite())==HumanoidArm.RIGHT;
        boolean yellow=yellow(stack);double draw=state.drawProgress(now);
        RhinoAnimation.Pose root=draw<1?animation.pose("draw","root",draw*animation.duration("draw")):RhinoAnimation.Pose.IDENTITY;
        root=root.add(animation.pose("shoot","root",state.shotTime(now)).weighted(state.shotWeight(now)));
        var camera=(WeaponCameraAccess)mc.gameRenderer;
        double projection=WeaponPoseGeometry.projectionRatio(camera.rtaddon$weaponFov(mc.gameRenderer.getMainCamera(),partial,false),
            camera.rtaddon$weaponFov(mc.gameRenderer.getMainCamera(),partial,true));
        var mounts=definition.mounts();
        Matrix4f model=WeaponPoseGeometry.blend(nativePose(stack,right,equip,swing),
            WeaponPoseGeometry.project(WeaponPoseGeometry.model(mounts,yellow,right,root),right,projection),weight);
        pose.pushPose();
        try{
            apply(pose,model);
            cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi.withHeldAppearance(stack,right,()->
                mc.getItemRenderer().renderStatic(local,stack,ItemDisplayContext.NONE,false,pose,buffers,local.level(),light,OverlayTexture.NO_OVERLAY,local.getId()));
        }finally{pose.popPose();}
        if(!local.isInvisible()){
            pose.pushPose();
            try{
                // Hands enter/leave below the frame together with the module's smooth transition.
                pose.translate(0,-(1-weight)*.8,0);apply(pose,WeaponPoseGeometry.project(WeaponPoseGeometry.rig(yellow,right,root),right,projection));
                boolean main=hand==InteractionHand.MAIN_HAND;
                arm(local,pose,buffers,light,mounts,yellow,right,true,main);
                ItemStack other=local.getItemInHand(hand==InteractionHand.MAIN_HAND?InteractionHand.OFF_HAND:InteractionHand.MAIN_HAND);
                if(other.isEmpty())arm(local,pose,buffers,light,mounts,yellow,right,false,main);
            }finally{pose.popPose();}
        }
        if(state.flash(now)){
            Vector3f muzzle=WeaponPoseGeometry.muzzle(mounts).sub(.5f,.5f,.5f);model.transformPosition(muzzle);
            flash(pose,buffers,muzzle,yellow,(float)state.flashGrowth(now));state.flashed();
        }
        return true;
    }
    static Matrix4f nativePose(ItemStack stack,boolean right,float equip,float swing){
        int side=right?1:-1;float root=(float)java.lang.Math.sqrt(swing),s=(float)java.lang.Math.sin(root*java.lang.Math.PI);
        PoseStack nativePose=new PoseStack();
        nativePose.translate(-.4f*s*side,.2f*java.lang.Math.sin(root*2*java.lang.Math.PI),-.2f*java.lang.Math.sin(swing*java.lang.Math.PI));
        nativePose.translate(side*.56f,-.52f-equip*.6f,-.72f);
        nativePose.mulPose(Axis.YP.rotationDegrees(side*(45-20*s)));
        nativePose.mulPose(Axis.ZP.rotationDegrees(side*-20*(float)java.lang.Math.sin(swing*swing*java.lang.Math.PI)));
        nativePose.mulPose(Axis.XP.rotationDegrees(-80*s));nativePose.mulPose(Axis.YP.rotationDegrees(side*-45));
        var context=right?ItemDisplayContext.FIRST_PERSON_RIGHT_HAND:ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        // Same display transform as the base's real held pass. NONE below is already in view space.
        GunClientModels.applyTransform(stack,context,nativePose,!right);
        return new Matrix4f(nativePose.last().pose());
    }
    private static void arm(AbstractClientPlayer player,PoseStack pose,MultiBufferSource buffers,int light,GunMounts mounts,
                            boolean yellow,boolean right,boolean primary,boolean main){
        var renderer=Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player);
        if(!(renderer instanceof PlayerRenderer skin))return;
        boolean armRight=primary==right;
        pose.pushPose();
        try{
            apply(pose,WeaponPoseGeometry.pistolArm(mounts,yellow,right,primary,"slim".equals(player.getModelName())));
            GunInspection.weaponArm(main,armRight,pose);
            var model=skin.getModel();var texture=player.getSkinTextureLocation();
            renderNeutralArm(armRight?model.rightArm:model.leftArm,pose,buffers.getBuffer(RenderType.entitySolid(texture)),light);
            if(player.isModelPartShown(armRight?PlayerModelPart.RIGHT_SLEEVE:PlayerModelPart.LEFT_SLEEVE))
                renderNeutralArm(armRight?model.rightSleeve:model.leftSleeve,pose,buffers.getBuffer(RenderType.entityTranslucent(texture)),light);
        }finally{pose.popPose();}
    }
    /** Render native Steve/Alex skin geometry without inherited walk/use-item arm rotations.
     * Restore every touched property even on a failed draw; other player renders share this model.
     */
    static void renderNeutralArm(ModelPart part,PoseStack pose,VertexConsumer vertices,int light){
        PartPose old=part.storePose();float xScale=part.xScale,yScale=part.yScale,zScale=part.zScale;
        boolean visible=part.visible,skip=part.skipDraw;
        try{
            part.loadPose(PartPose.ZERO);part.visible=true;part.skipDraw=false;
            part.render(pose,vertices,light,OverlayTexture.NO_OVERLAY);
        }finally{
            part.loadPose(old);part.xScale=xScale;part.yScale=yScale;part.zScale=zScale;part.visible=visible;part.skipDraw=skip;
        }
    }
    static void apply(PoseStack pose,Matrix4f matrix){
        pose.mulPoseMatrix(matrix);pose.last().normal().mul(new Matrix3f(matrix).invert().transpose());
    }
    private static void flash(PoseStack pose,MultiBufferSource buffers,Vector3f muzzle,boolean yellow,float growth){
        pose.pushPose();
        try{
            pose.translate(muzzle.x,muzzle.y,muzzle.z-.002);float size=.175f*growth;
            VertexConsumer vertices=buffers.getBuffer(RenderType.entityTranslucentEmissive(FLASH));
            float red=1,green=1,blue=1; // Preserve the Rhino texture's original muzzle-flash color.
            var p=pose.last();
            vertex(vertices,p,-size,-size,0,1,red,green,blue);vertex(vertices,p,size,-size,1,1,red,green,blue);
            vertex(vertices,p,size,size,1,0,red,green,blue);vertex(vertices,p,-size,size,0,0,red,green,blue);
        }finally{pose.popPose();}
    }
    private static void vertex(VertexConsumer vertices,PoseStack.Pose pose,float x,float y,float u,float v,float r,float g,float b){
        vertices.vertex(pose.pose(),x,y,0).color(r,g,b,1).uv(u,v).overlayCoords(OverlayTexture.NO_OVERLAY)
            .uv2(LightTexture.FULL_BRIGHT).normal(pose.normal(),0,0,1).endVertex();
    }
}
