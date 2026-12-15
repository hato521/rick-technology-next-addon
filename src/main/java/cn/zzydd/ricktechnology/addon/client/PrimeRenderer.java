package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.prime.*;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraftforge.client.model.pipeline.VertexConsumerWrapper;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = RickTechnologyAddon.ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class PrimeRenderer extends EntityRenderer<PrimeActor> {
    private static final ResourceLocation SKIN = new ResourceLocation(RickTechnologyAddon.ID,
        "textures/entity/citadel/resident/8f5d6df170c65908.png");
    private final PlayerModel<LivingEntity> model;
    private final ItemStack greenGun = new ItemStack(ModItems.RICK_PORTAL_GUN.get());
    private final ItemRenderer items;
    private PrimeRenderer(EntityRendererProvider.Context context) {
        super(context);
        model = new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER), false);
        // PrimeActor is a non-living performance entity. LivingEntityRenderer normally sets
        // this flag before drawing both the model and its equipment. EntityModel defaults to young.
        model.young = false;
        shadowRadius = .3F;
        items = context.getItemRenderer();
    }
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(PrimeInvitation.ACTOR.get(), PrimeRenderer::new);
    }
    @Override public ResourceLocation getTextureLocation(PrimeActor actor) { return SKIN; }
    @Override public void render(PrimeActor actor, float yaw, float partial, PoseStack poses, MultiBufferSource buffers, int light) {
        float opacity = actor.opacity(partial);
        shadowStrength = opacity;
        if (opacity <= 0) return;
        poses.pushPose();
        poses.translate(0, -actor.getBbHeight() * actor.sunk(partial), 0);
        poses.mulPose(Axis.YP.rotationDegrees(180 - Mth.rotLerp(partial, actor.yRotO, actor.getYRot())));
        // Same reflection, 15/16 scale and foot origin as the 1.20.1 Steve renderer.
        poses.scale(-.9375F, -.9375F, .9375F);
        poses.translate(0, -1.501, 0);
        double dx = actor.getX() - actor.xo, dz = actor.getZ() - actor.zo;
        float stride = Mth.sin((actor.tickCount + partial) * .65F) * Math.min(.75F, (float)Math.sqrt(dx * dx + dz * dz) * 5);
        model.leftLeg.xRot = model.rightArm.xRot = stride;
        model.rightLeg.xRot = -stride;
        model.leftArm.xRot = -stride * .5F - (float)Math.PI / 10;
        boolean holdingGift = actor.step() == PrimeScript.GOOD || actor.step() == PrimeScript.HELL_YES || actor.step() == PrimeScript.OKAY;
        if (holdingGift) model.rightArm.xRot = -.85F;
        model.leftPants.copyFrom(model.leftLeg);
        model.rightPants.copyFrom(model.rightLeg);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightSleeve.copyFrom(model.rightArm);
        var skinLayer = opacity < 1 ? RenderType.entityTranslucent(SKIN) : model.renderType(SKIN);
        model.renderToBuffer(poses, buffers.getBuffer(skinLayer), light, OverlayTexture.NO_OVERLAY, 1, 1, 1, opacity);
        cn.zzydd.mcmod.rick_technology.client.render.TransitActorLayer.renderModel(
            actor, model, SKIN, poses, buffers, partial, opacity);
        // His own portal gun stays in the left hand. The separate right-hand gift leaves
        // that hand at WELCOME, when PrimeInvitation.gift creates the real dropped stack.
        MultiBufferSource guns = opacity < 1 ? fadingGun(buffers, opacity) : buffers;
        renderGun(actor, HumanoidArm.LEFT, poses, guns, light);
        if (holdingGift) renderGun(actor, HumanoidArm.RIGHT, poses, guns, light);
        poses.popPose();
    }

    private void renderGun(PrimeActor actor, HumanoidArm arm, PoseStack poses, MultiBufferSource buffers, int light) {
        boolean left = arm == HumanoidArm.LEFT;
        poses.pushPose();
        model.translateToHand(arm, poses);
        poses.mulPose(Axis.XP.rotationDegrees(-90));
        poses.mulPose(Axis.YP.rotationDegrees(180));
        poses.translate((left ? -1F : 1F) / 16, .125F, -.625F);
        items.renderStatic(null, greenGun, left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
            left, poses, buffers, actor.level(), light, OverlayTexture.NO_OVERLAY, actor.getId());
        poses.popPose();
    }

    /** The two unenchanted OBJ item models use the block atlas. Fade their quads with the
     * body during a doorway crossing, including on the first tracking frame. */
    private static MultiBufferSource fadingGun(MultiBufferSource buffers, float opacity) {
        var quads = new VertexConsumerWrapper(buffers.getBuffer(Sheets.translucentItemSheet())) {
            @Override public VertexConsumer color(int r, int g, int b, int alpha) {
                return super.color(r, g, b, Math.round(alpha * opacity));
            }
        };
        return layer -> quads;
    }
}
