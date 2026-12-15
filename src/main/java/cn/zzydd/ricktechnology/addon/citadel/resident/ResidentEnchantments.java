package cn.zzydd.ricktechnology.addon.citadel.resident;

import java.util.ArrayList;
import java.util.random.RandomGenerator;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;

/** ResidentGear calls this once per drawn melee weapon and worn armor piece at birth. */
final class ResidentEnchantments {
    private ResidentEnchantments() {}

    static boolean roll(ItemStack stack, RandomGenerator random) {
        if (stack.isEmpty() || random.nextDouble() >= 0.30) return false;
        var pool = new ArrayList<Enchantment>();
        for (var entry : BuiltInRegistries.ENCHANTMENT.entrySet()) {
            if (entry.getKey().location().getNamespace().equals("minecraft") && entry.getValue().canEnchant(stack))
                pool.add(entry.getValue());
        }
        int count = random.nextInt(1, 3);
        for (int i = 0; i < count && !pool.isEmpty(); i++) {
            var selected = pool.remove(random.nextInt(pool.size()));
            stack.enchant(selected, random.nextInt(selected.getMinLevel(), selected.getMaxLevel() + 1));
            pool.removeIf(other -> !selected.isCompatibleWith(other));
        }
        return stack.isEnchanted();
    }
}
