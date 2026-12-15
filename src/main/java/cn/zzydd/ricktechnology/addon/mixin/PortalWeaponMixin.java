package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.mcmod.rick_technology.config.PortalClosingDamageMode;
import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** 【本体】PortalWeaponService supplies trap-only transmission and final severance policy.
 * PortalEntityMixin supplies the corresponding mode read. Native pair creation, pixel geometry,
 * close animation and damage attribution stay native. */
@Mixin(targets="cn.zzydd.mcmod.rick_technology.portal.PortalEntity",remap=false)
public abstract class PortalWeaponMixin {
    @ModifyVariable(method="setTransmissionEnabled",at=@At("HEAD"),argsOnly=true,remap=false)
    private boolean rtaddon$trapTransmission(boolean requested){
        return requested&&!PortalWeaponService.trap((PortalEntity)(Object)this);
    }
    @ModifyReturnValue(method="severanceScale",at=@At("RETURN"),remap=false)
    private float rtaddon$trapFullFace(float radius){
        return PortalWeaponService.trap((PortalEntity)(Object)this) ? 1F : radius;
    }
    @WrapOperation(method="canSeverDuringClose",require=1,allow=1,at=@At(value="INVOKE",
        target="Lcn/zzydd/mcmod/rick_technology/config/PortalClosingDamageMode;canSever(Lnet/minecraft/world/entity/LivingEntity;)Z"),remap=false)
    private boolean rtaddon$trapTarget(PortalClosingDamageMode mode,LivingEntity target,Operation<Boolean> original){
        PortalEntity portal=(PortalEntity)(Object)this;
        return original.call(mode,target)&&(!PortalWeaponService.trap(portal)||PortalWeaponService.canSever(portal,target));
    }
    @WrapOperation(method="applySeverance",require=1,allow=1,at=@At(value="INVOKE",
        target="Lnet/minecraft/world/entity/LivingEntity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z"),remap=false)
    private boolean rtaddon$trapDamage(LivingEntity target,DamageSource source,float amount,Operation<Boolean> original){
        PortalEntity portal=(PortalEntity)(Object)this;
        return PortalWeaponService.trap(portal)?PortalWeaponService.hurt(portal,target,source):original.call(target,source,amount);
    }
}
