package cn.zzydd.ricktechnology.addon.client.holiday;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.holiday.decoy.Decoy;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

final class DecoyEffects {
    private static final ResourceLocation MARK = new ResourceLocation(RickTechnologyAddon.ID, "textures/entity/decoy_mark.png");
    static final int END = 140;
    private static final int STEPS = 96;
    private static final float[] COS = new float[STEPS], SIN = new float[STEPS];
    static {
        for (int i = 0; i < STEPS; i++) {
            COS[i] = (float) Math.cos(i * 2 * Math.PI / STEPS);
            SIN[i] = (float) Math.sin(i * 2 * Math.PI / STEPS);
        }
    }

    private DecoyEffects() {}

    static int opacity(float age) {
        return Math.round(51 * Mth.clamp((END - age) / 40, 0, 1));
    }

    static void boundary(PoseStack poses, MultiBufferSource buffers, float age, Vec3 camera) {
        int alpha = opacity(age);
        if (alpha <= 0) return;
        // Standard LEQUAL depth test clips the underground half and terrain without sampling any blocks.
        var out = buffers.getBuffer(RenderType.entityTranslucentEmissive(MARK, false));
        float x = (float) camera.x, y = (float) camera.y, z = (float) camera.z;
        poses.pushPose();
        try {
            // Lift the equator by half its thickness to avoid coplanar flicker on a flat floor.
            poses.translate(0, .053F, 0);
            ring(poses.last(), out, x, y - .053F, z, alpha, false);
        } finally {
            poses.popPose();
        }
        poses.pushPose();
        try {
            poses.mulPose(Axis.XP.rotationDegrees(90));
            ring(poses.last(), out, x, z, -y, alpha, true);
        } finally {
            poses.popPose();
        }
        poses.pushPose();
        try {
            poses.mulPose(Axis.ZP.rotationDegrees(90));
            ring(poses.last(), out, y, -x, z, alpha, true);
        } finally {
            poses.popPose();
        }
    }

    private static void ring(PoseStack.Pose pose, VertexConsumer out, float x, float y, float z, int alpha, boolean dashed) {
        float half = dashed ? .030F : .050F;
        for (int i = 0; i < STEPS; i += dashed ? 2 : 1) {
            int next = (i + 1) % STEPS;
            edge(pose, out, i, x, y, z, alpha, half);
            edge(pose, out, i, x, y, z, alpha, -half);
            edge(pose, out, next, x, y, z, alpha, -half);
            edge(pose, out, next, x, y, z, alpha, half);
        }
    }

    private static void edge(PoseStack.Pose pose, VertexConsumer out, int index,
                             float x, float y, float z, int alpha, float width) {
        // Tangent × eye vector keeps the ribbon visible from inside the sphere and at grazing angles.
        float c = COS[index], s = SIN[index];
        float distance = c * x + s * z - Decoy.RADIUS;
        float k = width / (float) Math.sqrt(Math.max(1e-8F, distance * distance + y * y));
        float radius = Decoy.RADIUS - k * y;
        vertex(pose, out, radius * c, distance * k, radius * s, 0xff242e, alpha);
    }

    static void release(PoseStack poses, MultiBufferSource buffers, float t, boolean expired, float facing, Quaternionf camera) {
        // Deterministic geometry avoids spawning particles per render pass, including secondary cameras.
        if (t < .14F || t >= 1) return;
        var out = buffers.getBuffer(RenderType.entityTranslucentEmissive(MARK, false));
        float angle = facing * Mth.DEG_TO_RAD;
        float rightX = Mth.cos(angle), rightZ = Mth.sin(angle);
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i < (expired ? 4 : 9); i++) {
                float f = (t - (side > 0 ? .14F : .295F) - i * .019F) / .33F;
                if (f <= 0 || f >= 1) continue;
                float x = side * (.36F + f * (.51F + (i % 4) * .092F));
                float y = (side > 0 ? 1.08F : .55F) - .036F * i + .25F * f + .11F * Mth.sin(9 * i + f * 2);
                mote(poses, out, camera, rightX * x, y, rightZ * x, .026F - f * .015F, 0xd4eeed, f);
            }
        }
        for (int i = 0; i < (expired ? 10 : 22); i++) {
            float f = (t - .72F - (i % 7) * .01F) / .24F;
            if (f <= 0 || f >= 1) continue;
            float x = (i % 2 == 0 ? -1 : 1) * ((i * 11 % 13) * .028F + (.18F + (i % 5) * .12F) * f);
            float y = .083F + (.68F + (i % 6) * .24F) * f - .8F * f * f;
            mote(poses, out, camera, x, Math.max(y, .025F), (i * 7 % 11 - 5) * .065F, .026F,
                    i % 3 == 0 ? 0xffdf71 : 0xbcf3f5, f);
        }
    }

    private static void mote(PoseStack poses, VertexConsumer out, Quaternionf camera,
                             float x, float y, float z, float half, int rgb, float progress) {
        int alpha = Math.round(225 * (1 - progress));
        poses.pushPose();
        try {
            poses.translate(x, y, z);
            poses.mulPose(camera);
            vertex(poses.last(), out, -half, -half, 0, rgb, alpha);
            vertex(poses.last(), out, half, -half, 0, rgb, alpha);
            vertex(poses.last(), out, half, half, 0, rgb, alpha);
            vertex(poses.last(), out, -half, half, 0, rgb, alpha);
        } finally {
            poses.popPose();
        }
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer out, float x, float y, float z, int rgb, int alpha) {
        out.vertex(pose.pose(), x, y, z).color(rgb >> 16, (rgb >> 8) & 255, rgb & 255, alpha)
                .uv(.5F, .5F).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                .normal(pose.normal(), 0, 1, 0).endVertex();
    }
}
