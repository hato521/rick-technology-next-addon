package cn.zzydd.ricktechnology.addon.client.holiday;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;

/** Part centres are measured from the feet in 64×64 skin pixels. Preserve both layers of each limb. */
final class DecoyModel {
    private final PlayerModel<LivingEntity> skin;

    DecoyModel(ModelPart baked) {
        skin = new PlayerModel<>(baked, false);
        skin.young = false;
    }

    static float ease(float t, float start, float end) {
        float x = Mth.clamp((t - start) / (end - start), 0, 1);
        return x * x * (3 - 2 * x);
    }

    private static float pulse(float t, float centre, float width) {
        float x = (t - centre) / width;
        return (float) Math.exp(-x * x);
    }

    void draw(PoseStack poses, VertexConsumer out, int light, float age, float time) {
        // First lose the legs, then the chest. Keep the face recognisable until the last quarter.
        float legs = ease(time, .09F, .43F);
        float body = ease(time, .195F, .60F);
        float head = ease(time, .445F, .74F);
        float gasp = time < 0 ? 0 : pulse(time, .055F, .053F);
        float sway = time < 0 ? 0 : .66F * Mth.sin((time + .02F) * 16) * pulse(time, .35F, .28F);
        float tilt = time < 0 ? 0 : pulse(time, .52F, .105F);
        float breath = .12F * Mth.sin(age * .105F) * (1 - body);
        float legHeight = 12 - 11.02F * legs + .54F * gasp;
        float chestHeight = 12 - 10.73F * body + .6F * gasp + breath;
        float headHeight = 8 - 7.13F * head + (time < 0 ? 0 : .53F * pulse(time, .782F, .055F));
        float width = 1 + .25F * body + .056F * gasp;
        float shoulder = legHeight + chestHeight;
        float size = 1 - ease(time, .895F, 1);
        if (size < .003F) return;
        poses.scale(size, size, size);
        for (int side = -1; side <= 1; side += 2) {
            boolean right = side < 0;
            part(poses, out, light, right ? skin.rightLeg : skin.leftLeg, right ? skin.rightPants : skin.leftPants,
                    1.9F * side, 18, side * (2 + .84F * legs), legHeight * .5F + .10F,
                    1 + .34F * legs, legHeight / 12, 1 + .32F * legs, 0, 0, .044F * side);
            float drop = ease(time, .19F - .024F * side, .66F - .035F * side);
            float spread = side * (.07F + breath * .35F + .43F * gasp + .63F * drop +
                    (time < 0 ? 0 : 1.02F * pulse(time, .285F - .04F * side, .143F)));
            float armLength = 12 - 10.2F * drop;
            float horizontal = Mth.sin(spread);
            float half = armLength * Mth.cos(spread) / 2;
            float x = sway * .58F + side * (4 * width + 2.03F + .10F * drop)
                    + horizontal * armLength * .44F * (1 - .90F * drop);
            float y = Math.max(half + Math.abs(horizontal) * 2, shoulder - half - 1.1F * gasp);
            y = Mth.lerp(ease(drop, .68F, 1), y, 1.02F);
            part(poses, out, light, right ? skin.rightArm : skin.leftArm, right ? skin.rightSleeve : skin.leftSleeve,
                    side * 6, 6, x, y, 1 + .40F * drop, armLength / 12, 1 + .32F * drop,
                    -spread * (1 - .91F * drop), -.10F * (1 - drop), 0);
        }
        part(poses, out, light, skin.body, skin.jacket, 0, 6, sway * .35F, legHeight + chestHeight / 2,
                width, chestHeight / 12, 1 + .64F * body, .105F * sway, 0, .07F * sway);
        part(poses, out, light, skin.head, skin.hat, 0, -4, 1.08F * sway + tilt,
                shoulder + headHeight / 2 + .16F + tilt * .43F, 1 - .06F * gasp + .33F * head, headHeight / 8,
                1 + .22F * head, (.035F * Mth.sin(age * .075F) - .18F * sway + .22F * tilt) * (1 - head),
                (.03F - .18F * gasp + .245F * tilt) * (1 - head), .20F * gasp - .14F * tilt);
    }

    private static void part(PoseStack poses, VertexConsumer out, int light, ModelPart base, ModelPart overlay,
                             float centreX, float centreY, float x, float y, float sx, float sy, float sz,
                             float roll, float pitch, float yaw) {
        // Translate around each baked part's own rest centre. Shared player renderers are never modified.
        poses.pushPose();
        try {
            poses.translate(x / 16, -y / 16, 0);
            if (roll != 0) poses.mulPose(Axis.ZP.rotation(roll));
            if (pitch != 0) poses.mulPose(Axis.XP.rotation(pitch));
            if (yaw != 0) poses.mulPose(Axis.YP.rotation(yaw));
            poses.scale(sx, sy, sz);
            poses.translate(-centreX / 16, -centreY / 16, 0);
            base.render(poses, out, light, OverlayTexture.NO_OVERLAY);
            overlay.render(poses, out, light, OverlayTexture.NO_OVERLAY);
        } finally {
            poses.popPose();
        }
    }
}
