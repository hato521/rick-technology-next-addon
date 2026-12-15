package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.client.EnergyCoreRenderer;
import cn.zzydd.ricktechnology.addon.client.FailureSmoke;
import cn.zzydd.ricktechnology.addon.client.GunSpin;
import cn.zzydd.ricktechnology.addon.client.GunInspection;

import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Final item matrix for standalone upgrade items and approved held-failure smoke. */
@Mixin(value=ItemRenderer.class,remap=false)
public abstract class CoreItemRenderMixin {
    // Both vanilla and Punchy reach the gun renderer after their own display transforms.
    // ItemRenderer owns this model matrix and pops it before rendering another object.
    @Inject(method="m_115143_",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/BlockEntityWithoutLevelRenderer;m_108829_(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V"),remap=false)
    private void rtaddon$gunSpin(ItemStack stack,ItemDisplayContext context,boolean leftHand,PoseStack pose,
            MultiBufferSource buffers,int light,int overlay,BakedModel model,CallbackInfo ci){
        GunSpin.transform(stack,context,pose,buffers,light);
        GunInspection.itemMatrix(stack,context,pose);
    }
    @Inject(method="m_115143_",at=@At(value="INVOKE",target="Lcom/mojang/blaze3d/vertex/PoseStack;m_85849_()V",ordinal=1),remap=false)
    private void rtaddon$coreAndSmoke(ItemStack stack,ItemDisplayContext context,boolean leftHand,PoseStack pose,
            MultiBufferSource buffers,int light,int overlay,BakedModel model,CallbackInfo ci){
        EnergyCoreRenderer.render(stack,pose,buffers,light);
        FailureSmoke.renderHeld(stack,context,pose,buffers);
    }
}
