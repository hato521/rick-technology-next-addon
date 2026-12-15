package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.client.holiday.GiftRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Replace only the dropped-item drawing. Inventory, callers, hitbox and pickup use the real stack. */
@Mixin(value = ItemEntityRenderer.class, remap = false)
abstract class GiftRendererMixin {
    @Inject(method = "m_7392_", at = @At("HEAD"), cancellable = true)
    private void rtaddon$gift(ItemEntity item, float yaw, float partial, PoseStack pose,
                              MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (GiftRenderer.draw(item, partial, pose, buffers, light)) ci.cancel();
    }
}
