package cn.zzydd.ricktechnology.addon.citadel.resident;

import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.citadel.trade.PassagePrices;
import cn.zzydd.ricktechnology.addon.parallel.UniverseDimension;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.IdentityHashMap;
import java.util.UUID;

/**
 * The journey is synchronous. A Forge leave/join listener can nevertheless spend an
 * item between the last veto and registration at the destination. Hold only plain
 * currency during that call. A full bag on rollback leaves a player-owned claim.
 */
public final class FieldFare {
    private static final String KEY = "rick_technology_addon:field_fare";
    private static final int SLOTS = 37;
    private FieldFare() {}

    private static int slot(int i) { return i == 36 ? Inventory.SLOT_OFFHAND : i; }

    private static int[] plan(ServerPlayer player, ItemStack price) {
        if (EntityIdentity.data(player).contains(KEY)) return null;
        var seen = new IdentityHashMap<ItemStack, Boolean>();
        int[] amounts = new int[SLOTS];
        int left = price.getCount();
        for (int i = SLOTS - 1; i >= 0; --i) {
            var stack = player.getInventory().getItem(slot(i));
            if (stack.isEmpty() || !ItemStack.isSameItemSameTags(stack, price)) continue;
            if (seen.put(stack, true) != null) return null;
            amounts[i] = Math.min(left, stack.getCount());
            left -= amounts[i];
        }
        return left == 0 ? amounts : null;
    }

    static boolean affordable(ServerPlayer player, ItemStack price) {
        return plan(player, price) != null;
    }

    static boolean reserve(ServerPlayer player, UUID pair, UniverseDimension child, int quoted) {
        if (quoted < 1 || quoted > 64) return false;
        var price = PassagePrices.base(child).copyWithCount(quoted);
        var amounts = plan(player, price);
        if (amounts == null) return false;
        var hold = new CompoundTag();
        hold.putUUID("pair", pair);
        hold.putString("child", child.suffix());
        // Store the accepted cap with the claim. The player may reconnect after a
        // price reload or when the resident is gone. The slots hold the unpaid remainder.
        hold.putInt("quoted", quoted);
        hold.putIntArray("slots", amounts);
        // No event or save boundary between the vanilla removals and the claim.
        for (int i = 0; i < SLOTS; ++i)
            if (amounts[i] != 0) player.getInventory().removeItem(slot(i), amounts[i]);
        EntityIdentity.data(player).put(KEY, hold);
        Diagnostics.debug("FIELD_FARE_HELD", "player", player.getUUID(), "pair", pair, "price", price);
        return true;
    }

    static boolean finish(ServerPlayer player, UUID pair, boolean arrived) {
        var root = EntityIdentity.data(player);
        var hold = root.getCompound(KEY);
        if (!hold.hasUUID("pair") || !pair.equals(hold.getUUID("pair"))) return true;
        if (!arrived) return refund(player);
        root.remove(KEY);
        return true;
    }

    public static void retry(ServerPlayer player) {
        if (player.isAlive() && !player.isRemoved() && EntityIdentity.data(player).contains(KEY, Tag.TAG_COMPOUND)
                && !PortalPairService.awaitingPersonalArrival(player)) refund(player);
    }

    public static void copy(ServerPlayer original, ServerPlayer replacement) {
        var root = EntityIdentity.data(original);
        if (root.contains(KEY, Tag.TAG_COMPOUND))
            EntityIdentity.data(replacement).put(KEY, root.getCompound(KEY).copy());
    }

    private static boolean refund(ServerPlayer player) {
        var root = EntityIdentity.data(player);
        var hold = root.getCompound(KEY);
        var child = UniverseDimension.fromSuffix(hold.getString("child"));
        var plan = hold.getIntArray("slots");
        if (child == null || plan.length != SLOTS || !hold.hasUUID("pair")) return false;
        var coin = PassagePrices.base(child);
        // 【迁移】Unversioned claims use the original fixed tariff as their bound.
        int ceiling = hold.contains("quoted") ? hold.getInt("quoted") : coin.getCount();
        if (ceiling < 1 || ceiling > 64) return false;
        int left = 0;
        for (int amount : plan) {
            if (amount < 0 || amount > ceiling - left) return false;
            left += amount;
        }
        int before = left;
        // Original slots first. If a callback filled them, merge with a compatible stack
        // or use an empty main-inventory slot. Never call drop(), even in creative.
        var inventory = player.getInventory();
        for (int i = 0; i < SLOTS && left > 0; ++i) {
            if (plan[i] > 0) left -= put(inventory, slot(i), coin, Math.min(left, plan[i]));
        }
        for (int pass = 0; pass < 2 && left > 0; ++pass) {
            for (int i = 35; i >= 0 && left > 0; --i) {
                if (inventory.getItem(i).isEmpty() == (pass == 1)) left -= put(inventory, i, coin, left);
            }
        }
        if (left == 0) root.remove(KEY);
        else if (before != left) {
            // Only the balance still owed survives a partial delivery.
            int[] rest = new int[SLOTS];
            rest[0] = left;
            hold.putIntArray("slots", rest);
        }
        if (left != before) {
            inventory.setChanged();
            player.inventoryMenu.broadcastChanges();
            Diagnostics.debug("FIELD_FARE_RESTORED", "player", player.getUUID(), "pair", hold.getUUID("pair"),
                    "returned", before - left, "owed", left);
        }
        return left == 0;
    }

    private static int put(Inventory inventory, int slot, ItemStack coin, int requested) {
        var at = inventory.getItem(slot);
        if (!at.isEmpty() && !ItemStack.isSameItemSameTags(at, coin)) return 0;
        int cap = Math.min(inventory.getMaxStackSize(), coin.getMaxStackSize());
        int count = Math.min(requested, cap - at.getCount());
        if (count <= 0) return 0;
        if (at.isEmpty()) inventory.setItem(slot, coin.copyWithCount(count));
        else at.grow(count);
        return count;
    }
}

