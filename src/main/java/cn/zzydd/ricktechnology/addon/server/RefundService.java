/** 【主附属】经 PortalLedger 结算未使用门真实资源到原枪；gun_id 同时供 HeatLedger/UpgradePortals 定位。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code Diagnostics.java}、{@code upgrade/ModuleOverload.java}
 * {@code logging/PerformanceTracker.java}、{@code server/PortalLedger.java}、{@code core/RefundCapacity.java}
 * {@code server/ServerRuntime.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code emergency/EmergencyHeat.java}、{@code server/EmergencyService.java}
 * {@code upgrade/ModuleStore.java}、{@code portal/PortalHooks.java}、{@code server/ServerRuntime.java}
 * {@code upgrade/UpgradeMenu.java}、{@code upgrade/UpgradePortals.java}、{@code server/FailureFeedback.java}（失败烟雾逐枪身份）
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.logging.PerformanceTracker;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import java.util.*;

/** Settle actual native charges once, within current native free capacity; overload uses its separate actual-debit balance and current free capacity. */
public final class RefundService {
    public static final String GUN_ID="rick_technology_addon:gun_id";
    private RefundService() {}
    public static UUID identify(ItemStack stack) {
        var tag=stack.getOrCreateTag();if(!tag.hasUUID(GUN_ID))tag.putUUID(GUN_ID,UUID.randomUUID());
        return tag.getUUID(GUN_ID);
    }
    public static void traversed(net.minecraft.server.MinecraftServer server,UUID pair) {
        UUID id=PortalLedger.get(server).traversed(pair);
        if (id==null) return;
        var player=server.getPlayerList().getPlayer(id);
        if (player!=null) pay(player);
    }
    public static void pay(ServerPlayer player) {
        long started=PerformanceTracker.begin();
        try{payNow(player);}finally{
            if(started!=0)ServerRuntime.get(player.server).performance.end(PerformanceTracker.Task.REFUND,started);
        }
    }
    private static void payNow(ServerPlayer player) {
        PortalLedger ledger=PortalLedger.get(player.server);
        Map<PortalLedger.Wallet,PortalLedger.Amount> pending=ledger.credits(player.getUUID());
        if(pending.isEmpty() && !ledger.hasAwards(player.getUUID()))return;
        Set<UUID> visited=new HashSet<>();
        for(int slot=0;slot<player.getInventory().getContainerSize();slot++) {
            ItemStack stack=player.getInventory().getItem(slot);
            if(!(stack.getItem() instanceof PortalGunItem gun) || !stack.hasTag() || !stack.getTag().hasUUID(GUN_ID))continue;
            UUID id=stack.getTag().getUUID(GUN_ID);if(!visited.add(id))continue;
            var wallet=new PortalLedger.Wallet(player.getUUID(),id);var amount=pending.get(wallet);
            for (var award:ledger.takeAwards(wallet))
                cn.zzydd.ricktechnology.addon.upgrade.DiceBilling.prepaid(player,stack,award.price(),award.prize());
            if(amount==null)continue;
            int beforeEnergy=PortalGunData.energy(stack),beforeFluid=PortalGunData.fluid(stack);
            var payment=cn.zzydd.ricktechnology.addon.core.RefundCapacity.fit(amount.energy(),amount.fluid(),beforeEnergy,beforeFluid,
                gun.tier().defaultEnergyCapacity(),gun.tier().defaultFuelCapacity());
            if(payment.energy()>0)PortalGunData.setEnergy(stack,beforeEnergy+payment.energy(),gun.tier());
            if(payment.fluid()>0)PortalGunData.setFluid(stack,beforeFluid+payment.fluid(),gun.tier());
            int actualEnergy=Math.max(0,PortalGunData.energy(stack)-beforeEnergy),actualFluid=Math.max(0,PortalGunData.fluid(stack)-beforeFluid);
            int actualOverload=cn.zzydd.ricktechnology.addon.upgrade.ModuleOverload.refund(stack,amount.overload(),
                cn.zzydd.ricktechnology.addon.config.AddonConfig.settings().modules());
            // A full reservoir ends this settlement, rather than banking excess for a later shot.
            ledger.paid(wallet,amount.energy(),amount.fluid(),amount.overload());
            Diagnostics.info("REFUND_SETTLED","owner",player.getUUID(),"gun",id,"energy",actualEnergy,"fluid",actualFluid,
                "unrestoredEnergy",amount.energy()-actualEnergy,"unrestoredFluid",amount.fluid()-actualFluid,"overloadPaid",actualOverload,"unrestoredOverload",amount.overload()-actualOverload);
            if(actualEnergy==0&&actualFluid==0&&actualOverload==0)continue;
            // Only credit that actually landed wakes its gun. Settlement may run again with an empty wallet.
            var changed=new java.util.ArrayList<net.minecraft.resources.ResourceLocation>(3);
            if(actualFluid>0)changed.add(cn.zzydd.mcmod.rick_technology.api.GunScreenOptions.FLUID);
            if(actualEnergy>0)changed.add(cn.zzydd.mcmod.rick_technology.api.GunScreenOptions.ENERGY);
            if(actualOverload>0)changed.add(AddonGunDisplay.OVER_LIQ);
            cn.zzydd.mcmod.rick_technology.api.GunDisplay.balancesChanged(player,stack,changed);
            player.getInventory().setChanged();player.containerMenu.broadcastChanges();
            Diagnostics.info("REFUND_APPLIED","owner",player.getUUID(),"gun",id,"energy",actualEnergy,"fluid",actualFluid);
        }
    }
}
