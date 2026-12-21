package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle;
import cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.portal.PortalHooks;
import cn.zzydd.ricktechnology.addon.emergency.EmergencyHeat;
import cn.zzydd.ricktechnology.addon.server.RefundService;
import cn.zzydd.ricktechnology.addon.parallel.UniverseTravel;
import cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import java.util.Map;

/** PortalLifecycle selects this account for supported guns. ModuleOverload and the base billing account retain
 * their existing write-through semantics for ordinary fluid. The receipt carries actual deltas. */
public enum ModuleOpeningAccount implements PortalLifecycle.Account {
    INSTANCE;
    public static final ResourceLocation OVERLOAD = new ResourceLocation("rick_technology_addon", "overload");
    public int availableEnergy(ItemStack stack) { return UpgradePower.energyForGate(stack, PortalGunData.energy(stack)); }
    public int availableFluid(ItemStack stack) { return UpgradePower.fluidForGate(stack, PortalGunData.fluid(stack)); }

    @Override public ResourceLocation deploymentIcon(PortalLifecycle.Requested request,cn.zzydd.mcmod.rick_technology.portal.PortalEntity source) {
        return cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService.trap(source)
                ? cn.zzydd.ricktechnology.addon.weapon.WeaponMode.PORTAL.screenTexture():null;
    }
    @Override public boolean usesPortalPlacement(ItemStack gun) {
        return !ModuleStore.lethalActive(gun) || cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService.mode(gun);
    }
    @Override public PortalLifecycle.ScreenBlock screenBlock(net.minecraft.server.level.ServerPlayer player, ItemStack gun) {
        if (!usesPortalPlacement(gun)) return cn.zzydd.ricktechnology.addon.weapon.WeaponService.screenBlock(player,gun);
        if (availableFluid(gun) <= 0) return PortalLifecycle.ScreenBlock.NO_FLUID;
        if (!UpgradePower.canPayForShot(gun)) return PortalLifecycle.ScreenBlock.NO_POWER;
        // Paid portal weapons share native placement but retain their own per-gun firing deadline.
        if (!cn.zzydd.ricktechnology.addon.weapon.WeaponService.blocksPortalCooldown(player,gun))
            return PortalLifecycle.ScreenBlock.READY;
        var cooldowns=player.getCooldowns();
        return ModuleStore.lethalActive(gun) && (!cooldowns.isOnCooldown(gun.getItem())
                || ((cn.zzydd.ricktechnology.addon.compat.CooldownAccess)cooldowns).rtaddon$isBlast(gun.getItem()))
                ? PortalLifecycle.ScreenBlock.ACTION_COOLDOWN : PortalLifecycle.ScreenBlock.UNAVAILABLE;
    }
    /** TicketedDestination 和实体加入回调都可能移动物品或改变余额。失败交回本体撤门。 */
    @Override public boolean canCommit(PortalLifecycle.Requested request) {
        var scope = PortalHooks.active();
        return scope != null && scope.player == request.player && scope.gun == request.stack
            && request.id.equals(scope.pair) && scope.debit == null && !scope.foreignAccount
            && scope.metadata.hasUUID(UpgradePortals.GUN)
            && request.stack.hasTag() && request.stack.getTag().hasUUID(RefundService.GUN_ID)
            && scope.metadata.getUUID(UpgradePortals.GUN).equals(request.stack.getTag().getUUID(RefundService.GUN_ID))
            && PortalWeaponService.pendingAllowed(scope)
            && UniverseTravel.canCommit(request, scope)
            && UpgradePower.canPayForShot(request.stack);
    }
    public PortalLifecycle.Receipt debit(PortalLifecycle.Requested request) {
        var scope = PortalHooks.active();
        var receipt = debit(request.stack);
        if (scope != null && scope.gun == request.stack) scope.debit = receipt;
        return receipt;
    }
    public PortalLifecycle.Receipt debit(ItemStack stack) {
        var tier = ((PortalGunItem)stack.getItem()).tier();
        var scope = PortalHooks.active();
        int energy = PortalGunData.energy(stack);
        if (scope != null && scope.gun == stack) {
            scope.fuelCost = UpgradePower.fuelCost(stack);
            scope.refundOverload = AddonConfig.settings().moduleOverloadRefund();
        }
        boolean fuelPowered = UpgradePower.chargingWithFluid(stack);
        int cost = Math.max(1, UpgradePower.chargingFluidCost(stack));
        if (scope != null && scope.gun == stack && scope.metadata.getBoolean("emergency")) {
            // 选枪只核底价。真实提交才取当前持有者的整层热量，零头不参与，代偿也只加一次。
            int extra = EmergencyHeat.surcharge(scope.player, stack);
            if (extra > 0) {
                scope.emergencyQuote = cost + extra;
                cost = Math.min(PortalFluidBilling.availableWhole(stack), scope.emergencyQuote);
                if (fuelPowered) scope.fuelCost = cost;
            }
        }
        var fluid = java.util.Objects.requireNonNull(PortalFluidBilling.debitWhole(stack, cost),
                "Portal charge no longer covered by its selected account");
        if (!fuelPowered) {
            int remaining = UpgradePower.chargingEnergy(stack, energy - tier.defaultOpenEnergyCost(), tier);
            PortalGunData.setEnergy(stack, remaining, tier);
        }
        if (fluid.reserve() > 0) {
            Diagnostics.info("MODULE_OVERLOAD_SPENT", "amount", fluid.reserve(), "remaining", ModuleOverload.active(stack),
                    "baseFluidSpent", fluid.ordinary(), "fuelPowered", fuelPowered, "extraUses", cost - 1,
                    "totalFluidCost", cost, "refundPolicy", UpgradePower.chargingRefundEligible(stack));
        }
        return new PortalLifecycle.Receipt(Math.max(0, energy - PortalGunData.energy(stack)), fluid.ordinary(),
                fluid.reserve() == 0 ? Map.of() : Map.of(OVERLOAD, fluid.reserve()));
    }
}
