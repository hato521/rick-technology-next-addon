package cn.zzydd.ricktechnology.addon.phase;

import cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling;
import cn.zzydd.mcmod.rick_technology.api.PortalFluidMeter;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;

/** Quotes in billing units (one ten-thousandth use), including the laser's smaller change. */
public final class VoidGunSelection {
    record Draw(int slot, ItemStack gun, BigDecimal units) {}
    private VoidGunSelection() {}

    private static BigDecimal balance(ItemStack gun) {
        var meter = PortalFluidBilling.meter(gun);
        long units = (long) PortalFluidBilling.availableWhole(gun) * PortalFluidMeter.UNIT + meter.remainder();
        return BigDecimal.valueOf(units).add(BigDecimal.valueOf(meter.fractionalUnit()));
    }

    private static ItemStack phaseGun(Inventory inventory, int slot) {
        if (slot >= 36 && slot < 40) return ItemStack.EMPTY;
        ItemStack gun = inventory.getItem(slot);
        return !gun.isEmpty() && ModuleStore.voidPhase(gun) ? gun : ItemStack.EMPTY;
    }

    // Only queried after a failed manual request. Empty wallets still count as installed.
    public static boolean hasUpgrade(Inventory inventory) {
        for (int slot = 0; slot <= 40; slot++)
            if (!phaseGun(inventory, slot).isEmpty()) return true;
        return false;
    }

    private static List<Draw> ranked(Inventory inventory, ItemStack pinned) {
        List<Draw> sources = new ArrayList<>();
        // An inventory bridge can expose the same live stack twice. Never preflight that
        // account twice and then fail after debiting the first share. Copies remain independent.
        var seen = new IdentityHashMap<ItemStack, Boolean>(4);
        for (int slot = 0; slot <= 40; slot++) {
            ItemStack gun = phaseGun(inventory, slot);
            if (gun.isEmpty() || seen.put(gun, Boolean.TRUE) != null) continue;
            BigDecimal units = balance(gun);
            if (units.signum() > 0) sources.add(new Draw(slot, gun, units));
        }
        // Only this exact stack keeps its place; identical guns and copied NBT never inherit it.
        sources.sort(Comparator.comparing((Draw d) -> d.gun() != pinned)
                .thenComparing(Draw::units, Comparator.reverseOrder()).thenComparingInt(Draw::slot));
        return sources;
    }

    public static int richest(Inventory inventory) {
        var available = ranked(inventory, ItemStack.EMPTY);
        return available.isEmpty() ? -1 : available.get(0).slot();
    }

    /** Preflight every share on the game thread before touching any account, including legacy NBT. */
    static List<Draw> quote(Inventory inventory, ItemStack pinned, long units) {
        BigDecimal remaining = BigDecimal.valueOf(units);
        List<Draw> draws = new ArrayList<>();
        for (Draw source : ranked(inventory, pinned)) {
            BigDecimal debit = remaining.min(source.units());
            draws.add(new Draw(source.slot(), source.gun(), debit));
            remaining = remaining.subtract(debit);
            if (remaining.signum() == 0) return draws;
        }
        return List.of();
    }

    static boolean empty(ItemStack gun) {
        return PortalFluidBilling.availableWhole(gun) == 0 && balance(gun).signum() == 0;
    }

    /** An open lease is required. Keep the fractional subtraction separate from large whole amounts. */
    static long debit(Draw draw) {
        long integral = draw.units().longValue();
        int whole = PortalFluidBilling.payUnits(draw.gun(), integral);
        if (whole < 0) throw new IllegalStateException("Phase quote changed during a server-thread payment");
        double fraction = draw.units().subtract(BigDecimal.valueOf(integral)).doubleValue();
        if (fraction == 0) return whole;
        int before = PortalFluidBilling.availableWhole(draw.gun());
        if (!PortalFluidBilling.pay(draw.gun(), fraction / PortalFluidMeter.UNIT))
            throw new IllegalStateException("Phase subunit quote changed during a server-thread payment");
        return (long) whole + before - PortalFluidBilling.availableWhole(draw.gun());
    }
}
