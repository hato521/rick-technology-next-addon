/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 注入注册见 src/main/resources/rick_technology_addon.mixins.json；方法名、描述符与位置见本类注解。
 * 本类直接引用：
 * {@code phase/VoidPhase.java}、{@code phase/VoidState.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.phase.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=LivingEntity.class,remap=false)
public abstract class VoidDamageMixin {
    @Inject(method="m_6087_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$notPickable(CallbackInfoReturnable<Boolean> ci){if(VoidState.active((LivingEntity)(Object)this))ci.setReturnValue(false);}
    @Inject(method="m_6094_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$notPushable(CallbackInfoReturnable<Boolean> ci){if(VoidState.active((LivingEntity)(Object)this))ci.setReturnValue(false);}
    @Inject(method="m_7334_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$noPush(net.minecraft.world.entity.Entity other,org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci){
        if(VoidState.active((LivingEntity)(Object)this)||VoidState.active(other))ci.cancel();
    }
    @Inject(method="m_7840_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$noFall(double distance,boolean ground,net.minecraft.world.level.block.state.BlockState block,net.minecraft.core.BlockPos pos,org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci){
        if(VoidState.active((LivingEntity)(Object)this)){((LivingEntity)(Object)this).resetFallDistance();ci.cancel();}
    }
    @Inject(method="m_6469_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$voidImmunity(DamageSource source,float amount,CallbackInfoReturnable<Boolean> ci){
        if((Object)this instanceof ServerPlayer p&&source.is(DamageTypes.GENERIC_KILL))VoidPhase.commandKill(p);
        if(VoidState.protectedFrom((LivingEntity)(Object)this,source))ci.setReturnValue(false);
    }
    // Both native damage branches continue to knockback, hurt animation and projectile effects
    // after Forge cancels the final damage. Only the original reflected call returns a miss.
    @Inject(method="m_6469_",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;m_6475_(Lnet/minecraft/world/damagesource/DamageSource;F)V",shift=At.Shift.AFTER),require=2,cancellable=true,remap=false)
    private void rtaddon$reflected(DamageSource source,float amount,CallbackInfoReturnable<Boolean> ci){
        if((Object)this instanceof ServerPlayer p&&VoidPhase.reflected(p,source))ci.setReturnValue(false);
    }
    @Inject(method="m_21262_",at=@At("RETURN"),cancellable=true,remap=false)
    private void rtaddon$voidLethal(DamageSource source,CallbackInfoReturnable<Boolean> ci){
        if(!ci.getReturnValueZ()&&(Object)this instanceof ServerPlayer p&&VoidPhase.protectLethal(p,source))ci.setReturnValue(true);
    }
}
