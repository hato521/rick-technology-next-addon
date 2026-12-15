package cn.zzydd.ricktechnology.addon.citadel.resident;

import cn.zzydd.mcmod.rick_technology.client.render.PortalRenderer;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = RickTechnologyAddon.ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ResidentRenderers {
    private ResidentRenderers() {}

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(CitadelResidents.RICK.get(), SkinRenderer::new);
        event.registerEntityRenderer(CitadelResidents.DOOR.get(), DoorRenderer::new);
        event.registerEntityRenderer(CitadelResidents.SHOT.get(), ShotRenderer::new);
    }

    private static final class SkinRenderer extends MobRenderer<CitadelResident, PlayerModel<CitadelResident>> {
        private final PlayerModel<CitadelResident> standard;
        private final PlayerModel<CitadelResident> slim;

        SkinRenderer(EntityRendererProvider.Context context) {
            super(context, new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER), false), .35F);
            standard = model;
            slim = new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER_SLIM), true);
            addLayer(new cn.zzydd.mcmod.rick_technology.client.render.TransitActorLayer<>(this));
            addLayer(new ItemInHandLayer<>(this, context.getItemInHandRenderer()));
        }

        @Override public void render(CitadelResident resident, float yaw, float partial, PoseStack poses,
                                     MultiBufferSource buffers, int light) {
            model = ResidentSkins.slim(resident.skin()) ? slim : standard;
            model.leftArmPose = HumanoidModel.ArmPose.EMPTY;
            model.rightArmPose = HumanoidModel.ArmPose.EMPTY;
            if (!resident.getMainHandItem().isEmpty()) {
                HumanoidModel.ArmPose arm = resident.aiming() ? HumanoidModel.ArmPose.BOW_AND_ARROW : HumanoidModel.ArmPose.ITEM;
                if (resident.getMainArm() == HumanoidArm.LEFT) model.leftArmPose = arm;
                else model.rightArmPose = arm;
            }
            poses.pushPose();
            poses.translate(0, -resident.getBbHeight() * resident.entryFraction(partial), 0);
            super.render(resident, yaw, partial, poses, buffers, light);
            poses.popPose();
        }

        @Override public ResourceLocation getTextureLocation(CitadelResident resident) { return ResidentSkins.texture(resident.skin()); }
    }

    private static final class DoorRenderer extends EntityRenderer<ResidentDoor> {
        private static final ResourceLocation TEXTURE = new ResourceLocation("rick_technology", "textures/entity/portal_vortex.png");

        private final PortalRenderer nativeRenderer;

        DoorRenderer(EntityRendererProvider.Context context) { super(context); nativeRenderer = new PortalRenderer(context); }

        @Override public void render(ResidentDoor door, float yaw, float partial, PoseStack poses, MultiBufferSource buffers, int light) {
            var visual = door.visual();
            if (visual == null) return;
            poses.pushPose();
            poses.mulPose(Axis.YP.rotationDegrees(-door.getYRot()));
            if (door.flat()) poses.mulPose(Axis.XP.rotationDegrees(door.getXRot() == 0 ? -90 : 90));
            nativeRenderer.render(visual, yaw, partial, poses, buffers, light);
            poses.popPose();
        }

        @Override public ResourceLocation getTextureLocation(ResidentDoor door) { return TEXTURE; }
    }

    private static final class ShotRenderer extends EntityRenderer<ResidentShot> {
        private static final ResourceLocation SINGLE = new ResourceLocation(RickTechnologyAddon.ID, "textures/projectile/rhino_tracer.png");
        private static final ResourceLocation BLAST = new ResourceLocation(RickTechnologyAddon.ID, "textures/projectile/m79.png");

        ShotRenderer(EntityRendererProvider.Context context) { super(context); }

        @Override public void render(ResidentShot shot, float yaw, float partial, PoseStack poses, MultiBufferSource buffers, int light) {
            Vec3 motion = shot.getDeltaMovement();
            poses.pushPose();
            VertexConsumer vertices = buffers.getBuffer(RenderType.entityTranslucent(getTextureLocation(shot)));
            if (shot.blast()) {
                poses.mulPose(entityRenderDispatcher.cameraOrientation());
                quad(poses, vertices, .18F, .18F, 174, 255, 185, 255);
            } else {
                poses.mulPose(Axis.YP.rotationDegrees(-ResidentJourney.yaw(motion)));
                poses.mulPose(Axis.XP.rotationDegrees((float) (Mth.atan2(-motion.y, motion.horizontalDistance()) * Mth.RAD_TO_DEG) + 90));
                quad(poses, vertices, .06F, .47F, 116, 255, 164, 255);
                poses.mulPose(Axis.YP.rotationDegrees(90));
                quad(poses, vertices, .06F, .47F, 116, 255, 164, 255);
            }
            poses.popPose();
        }

        @Override public ResourceLocation getTextureLocation(ResidentShot shot) { return shot.blast() ? BLAST : SINGLE; }
    }

    private static void quad(PoseStack poses, VertexConsumer buffer, float width, float height, int red, int green, int blue, int alpha) {
        PoseStack.Pose pose = poses.last();
        vertex(pose, buffer, -width, -height, 0, 1, red, green, blue, alpha);
        vertex(pose, buffer, width, -height, 1, 1, red, green, blue, alpha);
        vertex(pose, buffer, width, height, 1, 0, red, green, blue, alpha);
        vertex(pose, buffer, -width, height, 0, 0, red, green, blue, alpha);
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer buffer, float x, float y, float u, float v,
                               int red, int green, int blue, int alpha) {
        buffer.vertex(pose.pose(), x, y, 0).color(red, green, blue, alpha).uv(u, v)
            .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT).normal(pose.normal(), 0, 0, 1).endVertex();
    }
}
