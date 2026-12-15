package cn.zzydd.ricktechnology.addon.client.holiday;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.holiday.Holiday;
import cn.zzydd.ricktechnology.addon.holiday.Holidays;
import cn.zzydd.ricktechnology.addon.holiday.christmas.GiftPacket;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.LinkedHashMap;
import java.util.Map;

/** The server only announces paper and box size. The local drop supplies movement and spin. */
@Mod.EventBusSubscriber(modid = RickTechnologyAddon.ID, value = Dist.CLIENT)
public final class GiftRenderer {
    private GiftRenderer() {}

    // Tracking may start before the client has processed the spawn. Check both identities at draw time.
    private static final Map<Integer, GiftPacket> BOXES = new LinkedHashMap<>();
    private static final int[] PAPER = { 0xD42740, 0x168854, 0x235FCB, 0xFFBC28, 0x17384A };
    private static final int[] RIBBON = { 0xFFCF42, 0xFFF7E1, 0xE0F4FF, 0xD72B41, 0x52FFC0 };

    public static void receive(GiftPacket gift) {
        if (gift.window() == 0 || gift.paper() >= PAPER.length || gift.paper() < 0) return;
        if (gift.sizeTier() > 3 || gift.sizeTier() < 0) return;
        BOXES.put(gift.id(), gift);
        if (BOXES.size() > 4096) BOXES.remove(BOXES.keySet().iterator().next());
    }

    @SubscribeEvent public static void gone(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide || !(event.getEntity() instanceof ItemEntity item)) return;
        GiftPacket gift = BOXES.get(item.getId());
        if (gift != null && gift.uuid().equals(item.getUUID())) BOXES.remove(item.getId());
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { BOXES.clear(); }

    public static boolean draw(ItemEntity item, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        if (BOXES.isEmpty()) return false;
        GiftPacket gift = BOXES.get(item.getId());
        if (gift == null || gift.window() != Holidays.clientToken(Holiday.CHRISTMAS)
                || !gift.uuid().equals(item.getUUID()) || item.getItem().isEmpty()) return false;
        float size = .48f + .093f * gift.sizeTier();
        float t = item.getAge() + partial;
        float bob = Mth.sin(t * .12f + item.bobOffs);
        pose.pushPose();
        try {
            pose.translate(0, .062f + .025f * bob, 0);
            pose.mulPose(Axis.YP.rotation(item.getSpin(partial) * .56f));
            pose.mulPose(Axis.ZP.rotation(.055f * bob));
            pose.scale(size, size, size);
            VertexConsumer vertex = buffers.getBuffer(Art.PAPER_TYPE);
            int index = gift.paper();
            tint(Art.BOX, pose, vertex, light, PAPER[index], .82f);
            tint(Art.LID, pose, vertex, light, PAPER[index], 1);
            tint(Art.TIE, pose, vertex, light, RIBBON[index], 1);
            tint(Art.KNOT, pose, vertex, light, RIBBON[index], .78f);
        } finally {
            pose.popPose();
        }
        return true;
    }

    private static void tint(ModelPart part, PoseStack pose, VertexConsumer vertex, int light, int color, float brightness) {
        float f = brightness / 255;
        part.render(pose, vertex, light, OverlayTexture.NO_OVERLAY,
                (color >> 16) * f, (color >> 8 & 255) * f, (color & 255) * f, 1);
    }

    /** One reusable mesh with a raised lid, two crossing ribbon bands and open bow loops. */
    private static final class Art {
        static final RenderType PAPER_TYPE = RenderType.entityCutoutNoCull(
                new ResourceLocation("minecraft", "textures/block/white_concrete.png"));
        static final ModelPart BOX, LID, TIE, KNOT;

        static {
            MeshDefinition mesh = new MeshDefinition();
            var root = mesh.getRoot();
            root.addOrReplaceChild("box", CubeListBuilder.create().addBox(-5, 0, -5, 10, 6, 10), PartPose.ZERO);
            root.addOrReplaceChild("lid", CubeListBuilder.create().addBox(-5.4f, 6, -5.4f, 10.8f, 2, 10.8f), PartPose.ZERO);
            var tie = root.addOrReplaceChild("tie", CubeListBuilder.create()
                    .addBox(-.9f, .02f, -5.05f, 1.8f, 6, 10.1f)
                    .addBox(-5.05f, .04f, -.9f, 10.1f, 6, 1.8f)
                    .addBox(-.9f, 5.96f, -5.45f, 1.8f, 2.11f, 10.9f)
                    .addBox(-5.45f, 5.94f, -.9f, 10.9f, 2.18f, 1.8f), PartPose.ZERO);
            for (int side : new int[]{ -1, 1 }) {
                float left = side < 0 ? -3.7f : .4f;
                tie.addOrReplaceChild("loop" + side, CubeListBuilder.create()
                        .addBox(left, 0, -.72f, 3.3f, .55f, 1.44f)
                        .addBox(left, 1.6f, -.72f, 3.3f, .55f, 1.44f)
                        .addBox(side < 0 ? left : left + 2.7f, .55f, -.72f, .6f, 1.05f, 1.44f),
                        PartPose.offsetAndRotation(0, 8.14f, 0, 0, 0, side * .3f));
            }
            root.addOrReplaceChild("knot", CubeListBuilder.create().addBox(-1, 8.12f, -1, 2, 2.25f, 2), PartPose.ZERO);
            var model = LayerDefinition.create(mesh, 64, 32).bakeRoot();
            BOX = model.getChild("box");
            LID = model.getChild("lid");
            TIE = model.getChild("tie");
            KNOT = model.getChild("knot");
        }
    }
}
