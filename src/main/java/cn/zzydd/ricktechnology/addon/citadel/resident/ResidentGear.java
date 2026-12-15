package cn.zzydd.ricktechnology.addon.citadel.resident;

import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.ricktechnology.addon.parallel.ParallelChunkRules;
import cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeRegistry;
import cn.zzydd.ricktechnology.addon.weapon.WeaponMode;
import net.minecraft.core.NonNullList;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

final class ResidentGear {
    private static final List<EquipmentSlot> ARMOR_SLOTS = List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST,
        EquipmentSlot.LEGS, EquipmentSlot.FEET);
    private static final List<List<Item>> ARMOR = List.of(
        List.of(Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS),
        List.of(Items.GOLDEN_HELMET, Items.GOLDEN_CHESTPLATE, Items.GOLDEN_LEGGINGS, Items.GOLDEN_BOOTS),
        List.of(Items.CHAINMAIL_HELMET, Items.CHAINMAIL_CHESTPLATE, Items.CHAINMAIL_LEGGINGS, Items.CHAINMAIL_BOOTS),
        List.of(Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS),
        List.of(Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS),
        List.of(Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS));
    private static final int[][] ARMOR_WEIGHTS = {{50, 20, 20, 10, 0, 0}, {45, 15, 25, 14, 1, 0},
        {10, 10, 20, 50, 9, 1}, {0, 5, 5, 40, 40, 10}};
    private static final int[][] MELEE_WEIGHTS = {{45, 45, 10}, {45, 45, 10}, {15, 45, 40}, {5, 25, 70}};
    private static final List<Item> SWORDS = List.of(Items.WOODEN_SWORD, Items.STONE_SWORD, Items.IRON_SWORD);
    private static final List<Item> AXES = List.of(Items.WOODEN_AXE, Items.STONE_AXE, Items.IRON_AXE);
    private static final List<WeaponMode> MODES = List.of(WeaponMode.SINGLE, WeaponMode.LASER, WeaponMode.BLAST);

    private static final int GUN = 0, MELEE = 1, EMPTY = -1;
    private CitadelResident owner;
    private int held = EMPTY;
    final WeaponMode mode;
    private boolean meleeOnly;
    private boolean shotSession;

    private ResidentGear(CitadelResident owner, ItemStack melee, ItemStack gun, WeaponMode mode) {
        this.owner = owner;
        owner.getInventory().setItem(GUN, gun.isEmpty() ? new ItemStack(ModItems.RICK_PORTAL_GUN.get()) : gun);
        owner.getInventory().setItem(MELEE, melee);
        this.mode = mode;
        meleeOnly = gun.isEmpty();
    }

    static ResidentGear create(CitadelResident resident, Random random, double rangedChance, Difficulty difficulty) {
        int level = difficulty.getId();
        ItemStack melee = new ItemStack((random.nextBoolean() ? SWORDS : AXES).get(weighted(random, MELEE_WEIGHTS[level])));
        WeaponMode mode = null;
        ItemStack gun = ItemStack.EMPTY;
        if (random.nextDouble() < rangedChance) {
            gun = ParallelChunkRules.greenGun(random);
            mode = MODES.get(random.nextInt(MODES.size()));
            ModuleStore.setWeaponMode(gun, mode.id());
            NonNullList<ItemStack> modules = NonNullList.withSize(ModuleStore.SLOT_COUNT, ItemStack.EMPTY);
            modules.set(0, new ItemStack(UpgradeRegistry.LETHAL.get()));
            ContainerHelper.saveAllItems(gun.getOrCreateTagElement(ModuleStore.KEY), modules);
        }
        ResidentGear gear = new ResidentGear(resident, melee, gun, mode);
        gear.showPortalGun(resident);
        List<EquipmentSlot> slots = new ArrayList<>(ARMOR_SLOTS);
        Collections.shuffle(slots, random);
        int count = Math.max(0, level - 1) + random.nextInt(3);
        for (int index = 0; index < count; index++) {
            EquipmentSlot slot = slots.get(index);
            List<Item> material = ARMOR.get(weighted(random, ARMOR_WEIGHTS[level]));
            resident.setItemSlot(slot, new ItemStack(material.get(ARMOR_SLOTS.indexOf(slot))));
        }
        // Roll only at birth, after equipment selection. Hand changes and transfer reuse these stacks.
        int enchanted = ResidentEnchantments.roll(melee, random) ? 1 : 0;
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            if (ResidentEnchantments.roll(resident.getItemBySlot(slot), random)) enchanted++;
        }
        if (enchanted > 0) cn.zzydd.ricktechnology.addon.Diagnostics.debug("RESIDENT_GEAR_ENCHANTED",
            "resident", resident.getUUID(), "pieces", enchanted);
        for (EquipmentSlot slot : EquipmentSlot.values()) resident.setDropChance(slot, 0);
        return gear;
    }

    private static int weighted(Random random, int[] weights) {
        int remaining = random.nextInt(100);
        for (int index = 0; index < weights.length; index++) {
            remaining -= weights[index];
            if (remaining < 0) return index;
        }
        throw new IllegalStateException("Invalid Citadel equipment weights");
    }

    boolean ranged() { return !meleeOnly; }
    private ItemStack gun() { return held == GUN ? owner.getMainHandItem() : owner.getInventory().getItem(GUN); }
    boolean canPay(double cost, boolean laser) {
        return ranged() && (laser ? PortalFluidBilling.canPay(gun(), cost) : PortalFluidBilling.availableWhole(gun()) >= cost);
    }

    boolean pay(double use, boolean laser) {
        if (!laser) return PortalFluidBilling.debitWhole(gun(), (int)use) != null;
        if (!shotSession) {
            PortalFluidBilling.begin(gun(),owner,-1);
            shotSession = true;
        }
        return PortalFluidBilling.pay(gun(), use);
    }

    void endShotSession() {
        if (!shotSession) return;
        PortalFluidBilling.finish(gun());
        shotSession = false;
    }

    void fallback(CitadelResident resident) {
        endShotSession();
        meleeOnly = true;
        resume(resident);
    }

    void resume(CitadelResident resident) {
        equip(resident, ranged() ? GUN : MELEE);
    }

    void showPortalGun(CitadelResident resident) {
        endShotSession();
        equip(resident, GUN);
    }

    void idleHand(CitadelResident resident) {
        equip(resident, resident.getRandom().nextInt(3) - 1);
    }

    void transfer(CitadelResident replacement) {
        endShotSession();
        for (int slot = GUN; slot <= MELEE; slot++)
            replacement.getInventory().setItem(slot, owner.getInventory().removeItemNoUpdate(slot));
        replacement.setItemSlot(EquipmentSlot.MAINHAND, owner.getMainHandItem());
        owner.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        owner = replacement;
    }

    private void equip(CitadelResident resident, int slot) {
        if (held == slot) return;
        if (held != EMPTY) resident.getInventory().setItem(held, resident.getMainHandItem());
        resident.setItemSlot(EquipmentSlot.MAINHAND, slot == EMPTY ? ItemStack.EMPTY : resident.getInventory().removeItemNoUpdate(slot));
        held = slot;
    }
}
