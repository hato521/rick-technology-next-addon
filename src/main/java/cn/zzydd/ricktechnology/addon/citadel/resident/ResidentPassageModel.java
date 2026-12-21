package cn.zzydd.ricktechnology.addon.citadel.resident;

import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi;
import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi.GunReadout;
import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi.ScreenPriority;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.mcmod.rick_technology.util.NbtKeys;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** 返程只借用居民外观。实体同步动作时间，开门和结算始终由服务端负责。 */
final class ResidentPassageModel extends PlayerModel<CitadelResident> {
    private final boolean slim;
    private float passage = -1;
    private float flip;

    ResidentPassageModel(ModelPart root, boolean slim) {
        super(root, slim);
        this.slim = slim;
    }

    @Override public void prepareMobModel(CitadelResident resident, float walk, float speed, float partial) {
        super.prepareMobModel(resident, walk, speed, partial);
        // 两款模型都由多个居民共用。每次绘制只取一次同步时间，掉帧或中途开始追踪也不补播。
        passage = resident.passageAge(partial);
    }

    @Override public void setupAnim(CitadelResident resident, float walk, float speed, float age, float yaw, float pitch) {
        super.setupAnim(resident, walk, speed, age, yaw, pitch);
        float t = passage;
        if (t < 0) return;
        int side = resident.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
        ModelPart gun = side > 0 ? rightArm : leftArm;
        ModelPart free = side > 0 ? leftArm : rightArm;
        float lift = ease(t, 0, 7);
        float aim = ease(t, 29, 39);
        float reach = ease(t, 3, 9) * (1 - ease(t, 29, 36));
        float first = pulse(t, 9, 11, 14);
        float last = pulse(t, 22, 25, 28);
        float tap = first + pulse(t, 15, 18, 20) + last;
        float kick = pulse(t, 40, 41, 44);
        flip = lift * (1 - aim);

        // 枪向胸前送一像素，让空手沿小屏依次点三下，避开脸和前端液芯。
        gun.z -= flip;
        rotate(free, reach, -89 + 9 * tap - (slim ? 1 : 0),
                side * (16 + 13 * tap - 2 * first + 2 * last - (slim ? 2 : 0)), side * 4 * tap);
        rotate(free, aim, -8, 0, -4 * side);
        // 本体经典款第三人称变换已偏转 12°。发射时沿 facePassage 的视线瞄准，之后再回弹。
        rotate(gun, lift, Mth.lerp(aim, -34, pitch - 78) - 6 * kick, Mth.lerp(aim, -24 * side, yaw), 0);
        head.xRot = Mth.lerp(lift, head.xRot, (Mth.lerp(aim, 28 + 1.5F * tap, pitch) - 2 * kick) * Mth.DEG_TO_RAD);
        head.yRot = Mth.lerp(lift, head.yRot, Mth.lerp(aim, 10 * side, yaw) * Mth.DEG_TO_RAD);
        hat.copyFrom(head);
        leftSleeve.copyFrom(leftArm);
        rightSleeve.copyFrom(rightArm);
    }

    private static float ease(float t, float from, float to) {
        float u = Mth.clamp((t - from) / (to - from), 0, 1);
        return u * u * (3 - 2 * u);
    }

    private static float pulse(float t, float from, float peak, float to) {
        return ease(t, from, peak) - ease(t, peak, to);
    }

    private static void rotate(ModelPart arm, float amount, float pitch, float yaw, float roll) {
        arm.xRot = Mth.lerp(amount, arm.xRot, pitch * Mth.DEG_TO_RAD);
        arm.yRot = Mth.lerp(amount, arm.yRot, yaw * Mth.DEG_TO_RAD);
        arm.zRot = Mth.lerp(amount, arm.zRot, roll * Mth.DEG_TO_RAD);
    }

    @Override public void translateToHand(HumanoidArm arm, PoseStack poses) {
        super.translateToHand(arm, poses);
        if (passage < 0 || flip == 0) return;
        // 原版已处理窄臂半像素修正。绕经典枪握把在手臂局部的落点翻屏，避免枪在手中滑动。
        int side = arm == HumanoidArm.RIGHT ? 1 : -1;
        poses.translate(-1.2F * side / 16, 8.9F / 16, -1.8F / 16);
        poses.mulPose(Axis.ZP.rotationDegrees(36 * side * flip));
        poses.mulPose(Axis.XP.rotationDegrees(-54 * flip));
        poses.translate(1.2F * side / 16, -8.9F / 16, 1.8F / 16);
    }

    static final class Hands extends ItemInHandLayer<CitadelResident, ResidentPassageModel> {
        // 只有这一把客户端样枪。和本体 CabinetSample 一样只给液芯提供亮度，不借用装备或账户。
        private static final ItemStack DISPLAY = new ItemStack(ModItems.RICK_PORTAL_GUN.get());
        private static final GunReadout X = GunReadout.text("X__").withPriority(ScreenPriority.MEDIUM);
        private static final GunReadout XY = GunReadout.text("XY_").withPriority(ScreenPriority.MEDIUM);
        private static final GunReadout XYZ = GunReadout.text("XYZ").withPriority(ScreenPriority.MEDIUM);
        private static GunReadout screen;

        static void registerScreen() {
            // 本体小屏只看本次绘制的样枪引用。真实地址不随演出公开，资源重载不重复注册。
            RickTechnologyClientApi.registerGunScreen((stack, hand, choice) -> stack == DISPLAY ? screen : null);
        }

        Hands(RenderLayerParent<CitadelResident, ResidentPassageModel> parent, ItemInHandRenderer items) {
            super(parent, items);
        }

        @Override public void render(PoseStack poses, MultiBufferSource buffers, int light, CitadelResident resident,
                                     float walk, float speed, float partial, float age, float yaw, float pitch) {
            float t = getParentModel().passage;
            if (t < 0) {
                super.render(poses, buffers, light, resident, walk, speed, partial, age, yaw, pitch);
                return;
            }
            HumanoidArm arm = resident.getMainArm();
            ItemDisplayContext view = arm == HumanoidArm.RIGHT
                ? ItemDisplayContext.THIRD_PERSON_RIGHT_HAND : ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
            int capacity = PortalGunTier.RICK.defaultFuelCapacity();
            var tag = DISPLAY.getOrCreateTag();
            if (tag.getInt(NbtKeys.GUN_PORTAL_FLUID) != capacity) tag.putInt(NbtKeys.GUN_PORTAL_FLUID, capacity);
            GunReadout previous = screen;
            screen = t < 11 || t >= 40 ? null : t < 18 ? X : t < 25 ? XY : XYZ;
            try {
                renderArmWithItem(resident, DISPLAY, view, arm, poses, buffers, light);
            } finally {
                screen = previous;
            }
        }
    }
}
