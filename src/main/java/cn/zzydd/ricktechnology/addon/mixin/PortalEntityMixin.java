/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 【本体】cn.zzydd.mcmod.rick_technology.portal.PortalEntity；关联 configure / severanceMode / tickServerLifecycle 与同步、NBT 注入。
 * 该修改通过附属运行时 Hook/Accessor 接入；本体与 BTC 原始 JAR 不改写。
 * 注入注册见 src/main/resources/rick_technology_addon.mixins.json；方法名、描述符与位置见本类注解。
 * 本类直接引用：
 * {@code Diagnostics.java}、{@code portal/EmergencyOpening.java}、{@code core/OpeningTicks.java}
 * {@code portal/PortalAccess.java}、{@code portal/PortalHooks.java}、{@code upgrade/UpgradePortals.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.ricktechnology.addon.portal.*;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.*;

@Mixin(targets="cn.zzydd.mcmod.rick_technology.portal.PortalEntity",remap=false)
public abstract class PortalEntityMixin implements PortalAccess {
    @ModifyExpressionValue(method="severanceMode",at=@At(value="INVOKE",
        target="Lcn/zzydd/mcmod/rick_technology/config/ServerConfig;portalClosingDamageMode()Lcn/zzydd/mcmod/rick_technology/config/PortalClosingDamageMode;"),remap=false)
    private cn.zzydd.mcmod.rick_technology.config.PortalClosingDamageMode rtaddon$moduleClosingMode(
            cn.zzydd.mcmod.rick_technology.config.PortalClosingDamageMode original) {
        // One native mode read gates both the final face and any same-pair observer.
        if(cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService.trap((PortalEntity)(Object)this))
            return cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService.closingMode((PortalEntity)(Object)this,original);
        return cn.zzydd.ricktechnology.addon.upgrade.UpgradePortals.closingMode((PortalEntity)(Object)this,original);
    }
    @Unique private static final String rtaddon$guardKey="rick_technology_addon:bound_arrival";
    @Unique private UUID rtaddon$guard;
    @Unique private boolean rtaddon$guardLoaded;
    public UUID rtaddon$boundArrival() {
        if(!rtaddon$guardLoaded) {
            var data=EntityIdentity.data((PortalEntity)(Object)this);
            rtaddon$guard=data.hasUUID(rtaddon$guardKey)?data.getUUID(rtaddon$guardKey):null;
            rtaddon$guardLoaded=true;
        }
        return rtaddon$guard;
    }
    public void rtaddon$boundArrival(UUID selected) {
        rtaddon$guardLoaded=true;
        rtaddon$guard=selected;
        var data=EntityIdentity.data((PortalEntity)(Object)this);
        if(selected==null)data.remove(rtaddon$guardKey);else data.putUUID(rtaddon$guardKey,selected);
    }
    @Inject(method="tickServerLifecycle",at=@At("TAIL"),remap=false)
    private void rtaddon$releaseBoundArrival(CallbackInfo ci) {
        UUID selected=rtaddon$boundArrival();
        if(selected!=null)BoundArrival.afterMovement((PortalEntity)(Object)this,this,selected);
    }
    @Unique private boolean rtaddon$policyLoaded;
    @Unique private Set<UUID> rtaddon$policy;
    @Unique private long rtaddon$nextDenialLog;
    public boolean rtaddon$logDenial(long tick) {
        if(tick<rtaddon$nextDenialLog)return false;
        rtaddon$nextDenialLog=tick+20;return true;
    }
    public Set<UUID> rtaddon$allowed() {
        if(!rtaddon$policyLoaded){rtaddon$policy=PortalHooks.restoreAllowed((PortalEntity)(Object)this);rtaddon$policyLoaded=true;}
        return rtaddon$policy;
    }
    @Inject(method="configure",at=@At("TAIL"),remap=false)
    private void rtaddon$configured(CallbackInfo ci) {
        rtaddon$policyLoaded=false;
        PortalHooks.configured((PortalEntity)(Object)this);
    }
    @Inject(method="m_142687_",at=@At("HEAD"),remap=false)
    private void rtaddon$removed(Entity.RemovalReason reason,CallbackInfo ci) {
        cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService.removed((PortalEntity)(Object)this);
    }
}
