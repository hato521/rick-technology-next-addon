package cn.zzydd.ricktechnology.addon.client.holiday;

import cn.zzydd.ricktechnology.addon.holiday.halloween.VisitFrame;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;
import static cn.zzydd.ricktechnology.addon.client.holiday.ParallelSelves.Motion;
import static cn.zzydd.ricktechnology.addon.holiday.halloween.VisitFrame.Act;

/** Articulated skin and clothes only. Does not spawn, clone, or render-dispatch a player. */
final class SelfModel implements RenderLayerParent<Player,PlayerModel<Player>> {
    private static final int NO=OverlayTexture.NO_OVERLAY;
    private static final ResourceLocation WHITE=new ResourceLocation("minecraft","textures/block/white_concrete.png");
    private final PlayerModel<Player> m;
    private final HumanoidArmorLayer<Player,PlayerModel<Player>,HumanoidModel<Player>> armor;
    private final ModelPart bow,device,core;
    private final Minecraft mc=Minecraft.getInstance();

    SelfModel(boolean slim){
        var set=mc.getEntityModels();
        m=new PlayerModel<>(set.bakeLayer(slim?ModelLayers.PLAYER_SLIM:ModelLayers.PLAYER),slim);
        // Outside LivingEntityRenderer the model defaults to baby proportions, including a separate head scale.
        m.young=false;
        armor=new HumanoidArmorLayer<>(this,new HumanoidModel<>(set.bakeLayer(slim?ModelLayers.PLAYER_SLIM_INNER_ARMOR:ModelLayers.PLAYER_INNER_ARMOR)),
            new HumanoidModel<>(set.bakeLayer(slim?ModelLayers.PLAYER_SLIM_OUTER_ARMOR:ModelLayers.PLAYER_OUTER_ARMOR)),mc.getModelManager());
        bow=prop(CubeListBuilder.create().addBox(-.7f,-4,-.7f,1.4f,8,1.4f)
            .addBox(-.6f,-7,0,1.2f,3,1.6f).addBox(-.6f,4,0,1.2f,3,1.6f)
            .addBox(-.5f,-8,1,1,2,2).addBox(-.5f,6,1,1,2,2).addBox(-.12f,-8,2.9f,.24f,16,.24f));
        device=prop(CubeListBuilder.create().addBox(-1.7f,-2,-7,3.4f,3,10).addBox(-1,0,-1,2,4,2)
            .addBox(-1,-1.5f,-9,2,2,2));
        core=prop(CubeListBuilder.create().addBox(-1,-5,-4,2,3,3).addBox(-1.25f,-1.75f,-9.5f,2.5f,2.5f,.6f));
    }
    private static ModelPart prop(CubeListBuilder shape){
        var mesh=new MeshDefinition();
        mesh.getRoot().addOrReplaceChild("prop",shape,PartPose.ZERO);
        return LayerDefinition.create(mesh,64,64).bakeRoot().getChild("prop");
    }
    @Override public PlayerModel<Player> getModel(){return m;}
    @Override public ResourceLocation getTextureLocation(Player p){return skin(p.getUUID());}
    private ResourceLocation skin(UUID owner){
        var info=mc.getConnection().getPlayerInfo(owner);
        return info==null?DefaultPlayerSkin.getDefaultSkin(owner):info.getSkinLocation();
    }

    void visitor(PoseStack stack,MultiBufferSource buf,Vec3 camera,Vec3 pos,VisitFrame old,VisitFrame f,float q,Player source,float partial){
        float t=Mth.lerp(q,old.age(),f.age());
        float yaw=Mth.rotLerp(q,old.yaw(),f.yaw());
        int light=LevelRenderer.getLightColor(mc.level,BlockPos.containing(pos.add(0,1,0)));
        base(Mth.lerp(q,old.step(),f.step()),Mth.lerp(q,old.stride(),f.stride()),
            Mth.rotLerp(q,old.head(),f.head()),Mth.lerp(q,old.pitch(),f.pitch()),f.crouch(),f.airborne(),t);
        if(source!=null){
            boolean left=source.getMainArm()==HumanoidArm.LEFT;
            if(!(left?source.getOffhandItem():source.getMainHandItem()).isEmpty())m.rightArm.xRot=m.rightArm.xRot*.65f-.32f;
            if(!(left?source.getMainHandItem():source.getOffhandItem()).isEmpty())m.leftArm.xRot=m.leftArm.xRot*.65f-.32f;
        }
        // Only at a change of gesture do we need to evaluate two sets of poses.
        if(old.act()!=f.act()&&q<1){
            var base=Arms.save(m);
            gesture(old.act(),t);
            var previous=Arms.save(m);
            base.restore(m);
            gesture(f.act(),t);
            previous.blendToCurrent(m,q);
        }else gesture(f.act(),t);
        boolean vanishing=f.life()-t<9;
        float alpha=Mth.clamp(Math.min((t+1)/5f,(f.life()-t)/9f),0,1);
        stack.pushPose();
        try{
            place(stack,pos.subtract(camera),yaw);
            if(vanishing)stack.translate(.08f*Mth.sin(t*1.2f)*(1-alpha),0,0);
            paint(stack,buf,source,skin(f.owner()),light,alpha,false);
            if(source!=null&&alpha>=.8f){
                armor.render(stack,buf,light,source,0,0,partial,t,f.head(),f.pitch());
                held(stack,buf,light,source,HumanoidArm.RIGHT);
                held(stack,buf,light,source,HumanoidArm.LEFT);
            }
        }finally{stack.popPose();}
    }
    private void held(PoseStack s,MultiBufferSource buf,int light,Player source,HumanoidArm arm){
        boolean left=arm==HumanoidArm.LEFT;
        var item=source.getMainArm()==arm?source.getMainHandItem():source.getOffhandItem();
        if(item.isEmpty())return;
        s.pushPose();
        try{
            m.translateToHand(arm,s);
            s.mulPose(Axis.XP.rotationDegrees(-90));s.mulPose(Axis.YP.rotationDegrees(180));
            s.translate((left?-1:1)/16d,.125,-.625);
            mc.getItemRenderer().renderStatic(source,item,left?ItemDisplayContext.THIRD_PERSON_LEFT_HAND:
                ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,left,s,buf,source.level(),light,NO,source.getId());
        }finally{s.popPose();}
    }
    private record Arms(PartPose left,PartPose right,PartPose head) {
        static Arms save(PlayerModel<Player> m){
            return new Arms(m.leftArm.storePose(),m.rightArm.storePose(),m.head.storePose());
        }
        void restore(PlayerModel<Player> m){
            m.leftArm.loadPose(left);m.rightArm.loadPose(right);m.head.loadPose(head);
        }
        void blendToCurrent(PlayerModel<Player> m,float q){
            blend(m.leftArm,left,q);blend(m.rightArm,right,q);blend(m.head,head,q);
        }
        private static void blend(ModelPart part,PartPose old,float q){
            part.setRotation(Mth.lerp(q,old.xRot,part.xRot),Mth.lerp(q,old.yRot,part.yRot),Mth.lerp(q,old.zRot,part.zRot));
        }
    }

    private void gesture(Act act,float t){
        switch(act){
            case WAVE, GREET -> {
                m.leftArm.xRot=-2.66f;m.leftArm.zRot=.42f+.28f*Mth.sin(t*.46f);
                m.head.xRot+=.13f*Mth.sin(t*.35f);
            }
            case CURIOUS -> {m.head.zRot=.24f;m.rightArm.xRot=-1.08f;m.rightArm.yRot=-.42f;}
            case CHECK -> {m.rightArm.xRot=-1.16f;m.rightArm.yRot=-.54f;m.head.zRot=-.14f;}
            case BECKON -> {m.leftArm.xRot=-1.64f+.36f*Mth.sin(t*.45f);m.leftArm.yRot=.3f;}
            case WAIT -> m.head.yRot+=.19f*Mth.sin(t*.16f);
            default -> {}
        }
    }

    void glimpse(PoseStack s,MultiBufferSource buf,Vec3 camera,ParallelSelves.Moment moment,float t,Player p,float partial){
        float phase=t/moment.duration();
        Motion action=moment.motion();
        float walk=action==Motion.STOP?1-phase:1;
        Vec3 foot=moment.origin().add(moment.velocity().scale(t*walk));
        if(action==Motion.JUMP)foot=foot.add(0,.43*Mth.sin(phase*Mth.PI),0);
        if(foot.distanceToSqr(camera)<1)return;
        base(t*.58f,action==Motion.RUN||action==Motion.STOP?walk:0,0,0,action==Motion.CROUCH,action==Motion.JUMP,t);
        switch(action){
            case TEASE -> {m.head.zRot=.29f;m.leftArm.xRot=-2.32f;m.leftArm.zRot=.5f+.25f*Mth.sin(t*.86f);m.rightArm.zRot=-.72f;}
            case ARCHER -> {m.leftArm.xRot=-1.55f;m.leftArm.yRot=-.12f;m.rightArm.xRot=-1.48f;m.rightArm.yRot=phase>.62f?.25f:-.77f;m.head.yRot=-.2f;}
            case OPEN -> {m.rightArm.xRot=-1.45f-.15f*Mth.sin(phase*Mth.PI);m.rightArm.yRot=-.23f;m.head.zRot=-.12f;}
            case LISTEN -> {m.head.zRot=-.18f;m.rightArm.zRot=-.32f;m.rightArm.xRot=-2.93f;}
            case RUN -> {m.body.xRot=.2f;m.head.yRot=.32f;}
            case CROUCH -> {m.head.yRot=-.48f;m.leftArm.xRot=-.95f;}
            case STOP -> {m.head.yRot=phase*1.05f;m.head.zRot=.21f;}
            case WAVE -> gesture(Act.WAVE,t);
            default -> m.head.yRot=.4f;
        }
        Vec3 offset=foot.subtract(camera);
        if(!cn.zzydd.ricktechnology.addon.client.PhaseAppearance.glimpse(p,s,offset,partial,
                batch->drawMoment(s,batch,offset,moment.yaw(),action,p,1f))){
            // Keep the previous translucent silhouette if a nonstandard viewport prevents capture.
            drawMoment(s,buf,offset,moment.yaw(),action,p,.5f);
        }
    }

    private void drawMoment(PoseStack s,MultiBufferSource buf,Vec3 offset,float yaw,Motion action,Player p,float opacity){
        s.pushPose();
        try{
            place(s,offset,yaw);
            paint(s,buf,p,getTextureLocation(p),LightTexture.FULL_BRIGHT,opacity,opacity<1);
            // These are silhouettes of props. No real item use, projectile, portal, inventory change or input.
            if(action==Motion.OPEN||action==Motion.ARCHER){
                boolean arch=action==Motion.ARCHER;
                m.translateToHand(arch?HumanoidArm.LEFT:HumanoidArm.RIGHT,s);
                s.translate(0,.60,0);
                s.mulPose(Axis.XP.rotationDegrees(90));
                var out=buf.getBuffer(opacity==1?RenderType.entityCutoutNoCull(WHITE):RenderType.entityTranslucent(WHITE));
                (arch?bow:device).render(s,out,LightTexture.FULL_BRIGHT,NO,.53f,.82f,1,opacity);
                if(!arch)core.render(s,out,LightTexture.FULL_BRIGHT,NO,.24f,1,.84f,opacity);
            }
        }finally{s.popPose();}
    }

    private static void place(PoseStack s,Vec3 v,float yaw){
        s.translate(v.x,v.y,v.z);
        s.mulPose(Axis.YP.rotationDegrees(180-yaw));
        s.scale(-.9375f,-.9375f,.9375f);
        s.translate(0,-1.501,0);
    }

    private void base(float step,float stride,float head,float pitch,boolean crouching,boolean air,float t){
        m.head.resetPose();m.body.resetPose();m.leftArm.resetPose();m.rightArm.resetPose();
        m.leftLeg.resetPose();m.rightLeg.resetPose();
        m.crouching=crouching;m.head.yRot=head*Mth.DEG_TO_RAD;m.head.xRot=pitch*Mth.DEG_TO_RAD;
        float swing=Mth.cos(step)*stride;
        m.leftArm.xRot=swing*1.24f;m.rightArm.xRot=-swing*1.24f;
        m.leftLeg.xRot=-swing*1.35f;m.rightLeg.xRot=swing*1.35f;
        m.rightArm.zRot=.065f+.04f*Mth.cos(t*.09f);m.leftArm.zRot=-m.rightArm.zRot;
        if(crouching){
            m.body.xRot=.5f;m.body.y=3.2f;m.head.y=4.2f;
            m.rightLeg.z=m.leftLeg.z=4;m.rightLeg.y=m.leftLeg.y=12.2f;
            m.rightArm.y=m.leftArm.y=5.2f;m.leftArm.xRot+=.4f;m.rightArm.xRot+=.4f;
        }else if(air){
            m.rightLeg.xRot=-.8f;m.leftLeg.xRot=.55f;
            m.rightArm.zRot=.69f;m.leftArm.zRot=-.69f;
            m.leftArm.xRot=-1.1f;m.rightArm.xRot=.46f;
        }
    }

    private void paint(PoseStack s,MultiBufferSource buf,Player p,ResourceLocation skin,int light,float alpha,boolean ghost){
        m.jacket.copyFrom(m.body);m.hat.copyFrom(m.head);m.leftSleeve.copyFrom(m.leftArm);m.rightSleeve.copyFrom(m.rightArm);
        m.leftPants.copyFrom(m.leftLeg);m.rightPants.copyFrom(m.rightLeg);
        m.jacket.visible=p==null||p.isModelPartShown(PlayerModelPart.JACKET);
        m.hat.visible=p==null||p.isModelPartShown(PlayerModelPart.HAT);
        m.rightSleeve.visible=p==null||p.isModelPartShown(PlayerModelPart.RIGHT_SLEEVE);
        m.leftSleeve.visible=p==null||p.isModelPartShown(PlayerModelPart.LEFT_SLEEVE);
        m.leftPants.visible=p==null||p.isModelPartShown(PlayerModelPart.LEFT_PANTS_LEG);
        m.rightPants.visible=p==null||p.isModelPartShown(PlayerModelPart.RIGHT_PANTS_LEG);
        var type=alpha<1?RenderType.entityTranslucentCull(skin):RenderType.entityCutoutNoCull(skin);
        m.renderToBuffer(s,buf.getBuffer(type),light,NO,ghost?.60f:1,ghost?.94f:1,1,alpha);
    }
}
