/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 注入注册见 src/main/resources/rick_technology_addon.mixins.json；方法名、描述符与位置见本类注解。
 * 本类直接引用：
 * {@code phase/VoidState.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.phase.VoidState;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=LivingEntityRenderer.class,remap=false)
public abstract class VoidRenderMixin {
    @Inject(method="m_7225_",at=@At("RETURN"),cancellable=true,remap=false)
    private void rtaddon$phaseTranslucent(LivingEntity entity,boolean visible,boolean ghost,boolean glowing,CallbackInfoReturnable<RenderType> ci){
        if(ci.getReturnValue()!=null&&(visible||ghost)&&cn.zzydd.ricktechnology.addon.client.PhaseAppearance.vanillaDifference(entity))
            ci.setReturnValue(RenderType.entityTranslucent(
            ((LivingEntityRenderer)(Object)this).getTextureLocation(entity)));
    }
    @WrapOperation(method="m_7392_(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
        at=@At(value="INVOKE",target="Lnet/minecraft/client/model/EntityModel;m_7695_(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V"),remap=false)
    private void rtaddon$phaseAlpha(EntityModel model,PoseStack pose,VertexConsumer vertices,int light,int overlay,
            float red,float green,float blue,float alpha,Operation<Void> original,@Local(argsOnly=true) LivingEntity entity){
        original.call(model,pose,vertices,light,overlay,red,green,blue,
            cn.zzydd.ricktechnology.addon.client.PhaseAppearance.vanillaDifference(entity)?alpha*.5f:alpha);
    }
}
