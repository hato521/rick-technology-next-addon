/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code Diagnostics.java}、{@code upgrade/UpgradeRegistry.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code upgrade/UpgradeRegistry.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraftforge.common.loot.IGlobalLootModifier;
import net.minecraftforge.common.loot.LootModifier;

/** Four exact chest-table conditions live in Forge 1.20.1 GLM resources, including buried_treasure
 * (the chest found with a shipwreck map, not the map chest inside the shipwreck).
 */
public final class OverloadBookLoot extends LootModifier {
    public static final Codec<OverloadBookLoot> CODEC=RecordCodecBuilder.create(instance->codecStart(instance)
        .and(Codec.doubleRange(0,1).fieldOf("chance").forGetter(value->value.chance))
        .apply(instance,OverloadBookLoot::new));
    private final double chance;
    public OverloadBookLoot(LootItemCondition[] conditions,double chance){super(conditions);this.chance=chance;}
    @Override protected ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> loot,LootContext context){
        boolean added=context.getRandom().nextDouble()<chance;
        if(added)loot.add(EnchantedBookItem.createForEnchantment(new EnchantmentInstance(UpgradeRegistry.OVERLOAD.get(),1)));
        Diagnostics.info("MODULE_OVERLOAD_LOOT","chance",chance,"added",added,"level",1);
        return loot;
    }
    @Override public Codec<? extends IGlobalLootModifier> codec(){return CODEC;}
}
