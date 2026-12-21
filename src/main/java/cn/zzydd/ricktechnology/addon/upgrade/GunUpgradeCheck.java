package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** 本体专用升枪配方由 GunUpgradeRecipeMixin 实现，工作台提示只读同一份判断。 */
public interface GunUpgradeCheck {
    /** 原配方不匹配返回 -1，匹配时返回本次会随绿枪消失的模块数。 */
    int rtaddon$checkUpgrade(CraftingContainer grid, Level level);

    static int atRisk(CraftingContainer grid, ItemStack result) {
        if (!result.is(ModItems.EVIL_MORTY_PORTAL_GUN.get())) return 0;
        int count = 0;
        for (int i = 0; i < grid.getContainerSize(); i++) {
            var input = grid.getItem(i);
            if (input.is(ModItems.RICK_PORTAL_GUN.get())) count += ModuleStore.occupiedSlots(input);
        }
        return count;
    }
}
