package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.client.PhaseAppearance;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Own arms and carried items follow the same envelope as a remotely observed actor. */
@Mixin(value=ItemInHandRenderer.class,remap=false)
public abstract class PhaseHandsMixin {
    @Inject(method="m_109314_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$phaseHands(float partial,PoseStack pose,MultiBufferSource.BufferSource buffers,LocalPlayer player,int light,CallbackInfo ci){
        if(PhaseAppearance.hands((ItemInHandRenderer)(Object)this,partial,pose,player,light))ci.cancel();
    }
}
