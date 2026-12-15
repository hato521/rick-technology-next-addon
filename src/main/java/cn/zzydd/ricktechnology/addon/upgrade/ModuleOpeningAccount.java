package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle;
import cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.portal.PortalHooks;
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
    public PortalLifecycle.Receipt debit(PortalLifecycle.Requested request) { return debit(request.stack); }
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
