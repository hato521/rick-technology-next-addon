/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code RickTechnologyAddon.java}、{@code upgrade/UpgradeItem.java}、{@code upgrade/UpgradeKind.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code upgrade/ModuleOverload.java}、{@code upgrade/ModuleStore.java}、{@code upgrade/OverloadAnvil.java}
 * {@code upgrade/UpgradeRegistry.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentCategory;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

/** Forge 1.20.1 enchantment/NBT, not the 1.21 data-component enchantment system.
 * ModuleStore reads the installed module's enchantment; ModuleOverload owns gun-local fluid.
 */
public final class OverloadEnchantment extends Enchantment {
    public static final String ID=RickTechnologyAddon.ID+":reagent_overload";
    public static final int MAX_LEVEL=5,ANVIL_LEVEL_COST=7;
    public OverloadEnchantment(){super(Rarity.VERY_RARE,EnchantmentCategory.BREAKABLE,EquipmentSlot.values());}
    @Override public int getMaxLevel(){return MAX_LEVEL;}
    @Override public boolean canEnchant(ItemStack stack){return module(stack);}
    @Override public boolean isTreasureOnly(){return true;}
    // Vanilla fishing's enchant_with_levels filters isDiscoverable, even with treasure enabled.
    @Override public boolean isDiscoverable(){return false;}
    public static boolean module(ItemStack stack){
        return stack.getItem() instanceof UpgradeItem item
            &&(item.kind==UpgradeKind.GREEN_REAGENT||item.kind==UpgradeKind.YELLOW_REAGENT);
    }
    /** Read the native serialized module tag without rebuilding six ItemStacks on each resource check. */
    static int level(CompoundTag moduleTag){
        var enchantments=moduleTag.getList("Enchantments",Tag.TAG_COMPOUND);
        for(int i=0;i<enchantments.size();i++){
            var enchantment=enchantments.getCompound(i);
            if(ID.equals(enchantment.getString("id")))
                return Math.min(MAX_LEVEL,EnchantmentHelper.getEnchantmentLevel(enchantment));
        }
        return 0;
    }
}
