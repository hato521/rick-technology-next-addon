package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.client.GunSpin;
import cn.zzydd.ricktechnology.addon.client.GunInspection;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Punchy can draw a third-person item context inside the camera's first-person pass. Bound the
 * gun effect to that pass, including any phase compositing within it; world items stay separate. */
@Mixin(value=GameRenderer.class,remap=false)
public abstract class GunSpinHandPassMixin {
    @WrapOperation(method="m_109120_",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/ItemInHandRenderer;m_109314_(FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;Lnet/minecraft/client/player/LocalPlayer;I)V"),remap=false)
    private void rtaddon$spinPass(ItemInHandRenderer renderer,float partial,PoseStack pose,
            MultiBufferSource.BufferSource buffers,LocalPlayer player,int light,Operation<Void> original){
        float previous=GunSpin.enterHandPass(player,partial,(GunSpin.EquipHeight)(Object)renderer);
        float previousInspect=GunInspection.beginPass(player,partial);
        try{original.call(renderer,partial,pose,buffers,player,light);}
        finally{GunInspection.endPass(previousInspect);GunSpin.leaveHandPass(previous);}
    }
}
