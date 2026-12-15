package cn.zzydd.ricktechnology.addon.client.holiday;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.client.DecoyShellRenderer;
import cn.zzydd.ricktechnology.addon.holiday.decoy.Decoy;
import cn.zzydd.ricktechnology.addon.holiday.decoy.DecoyService;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = RickTechnologyAddon.ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class DecoyRenderer extends EntityRenderer<Decoy> {
    private static final ResourceLocation SKIN = new ResourceLocation(RickTechnologyAddon.ID, "textures/entity/morty_decoy.png");
    private final DecoyModel model;

    private DecoyRenderer(EntityRendererProvider.Context context) {
        super(context);
        model = new DecoyModel(context.bakeLayer(ModelLayers.PLAYER));
        shadowRadius = .3F;
    }

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(DecoyService.DECOY.get(), DecoyRenderer::new);
        event.registerEntityRenderer(DecoyService.SHELL.get(), DecoyShellRenderer::new);
        Diagnostics.debug("HOLIDAY_DECOY_RENDERERS", "skin", SKIN, "radius", Decoy.RADIUS);
    }

    @Override public ResourceLocation getTextureLocation(Decoy entity) { return SKIN; }

    @Override public boolean shouldRender(Decoy entity, Frustum view, double x, double y, double z) {
        if (super.shouldRender(entity, view, x, y, z)) return true;
        // Part of the boundary can be in view while the decoy itself is behind the camera.
        if (entity.deflating() || entity.age(0) >= DecoyEffects.END || !entity.shouldRender(x, y, z)) return false;
        return view.isVisible(new AABB(entity.position(), entity.position()).inflate(Decoy.RADIUS + .15));
    }

    @Override public void render(Decoy entity, float yaw, float partial, PoseStack poses, MultiBufferSource buffers, int light) {
        float age = entity.age(partial);
        float time = entity.deflating() ? Mth.clamp(entity.deflation(partial), 0, 1) : -1;
        float facing = Mth.rotLerp(partial, entity.yRotO, entity.getYRot());
        shadowStrength = time < 0 ? 1 : 1 - time;
        if (!entity.isInvisible() && time < 1) {
            poses.pushPose();
            try {
                poses.mulPose(Axis.YP.rotationDegrees(180 - facing));
                float scale = entity.getBbHeight() / 2F;
                poses.scale(-scale, -scale, scale);
                model.draw(poses, buffers.getBuffer(RenderType.entityCutoutNoCull(SKIN)), light, age, time);
            } finally {
                poses.popPose();
            }
        }
        // The server has already detached attackers. Rendering never extends targetability or resets the age.
        if (time >= 0) {
            DecoyEffects.release(poses, buffers, time, entity.expired(), facing, entityRenderDispatcher.cameraOrientation());
        } else if (age < DecoyEffects.END && entityRenderDispatcher.camera != null) {
            DecoyEffects.boundary(poses, buffers, age,
                    entityRenderDispatcher.camera.getPosition().subtract(entity.getPosition(partial)));
        }
    }
}
