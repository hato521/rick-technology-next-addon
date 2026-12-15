package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.client.PhaseAppearance;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The shared visual owns one whole visible silhouette, including armor, held items and shadows at zero. */
@Mixin(value=EntityRenderDispatcher.class,remap=false)
public abstract class PhaseDispatchMixin {
    @Inject(method="m_114384_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$phaseActor(Entity entity,double x,double y,double z,float yaw,float partial,
                                    PoseStack pose,MultiBufferSource buffers,int light,CallbackInfo ci){
        if(PhaseAppearance.render((EntityRenderDispatcher)(Object)this,entity,x,y,z,yaw,partial,pose,light))ci.cancel();
    }
}
