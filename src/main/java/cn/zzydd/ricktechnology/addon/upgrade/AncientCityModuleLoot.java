/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code Diagnostics.java}、{@code upgrade/UpgradeRegistry.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code upgrade/UpgradeRegistry.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraftforge.common.loot.*;

/** JSON conditions restrict this additive, once-per-loot-table roll to vanilla ancient-city chests. */
public final class AncientCityModuleLoot extends LootModifier {
    public static final Codec<AncientCityModuleLoot> CODEC=RecordCodecBuilder.create(instance->codecStart(instance).apply(instance,AncientCityModuleLoot::new));
    public AncientCityModuleLoot(LootItemCondition[] conditions){super(conditions);}
    @Override protected ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> loot,LootContext context) {
        double chance=AddonConfig.settings().modules().ancientCityChancePercent();
        if(chance<=0){Diagnostics.info("MODULE_LOOT_ROLL","table","minecraft:chests/ancient_city","chancePercent",0,"result","disabled");return loot;}
        boolean added=context.getRandom().nextDouble()<chance/100.0;
        if(added)loot.add(new ItemStack(UpgradeRegistry.ANTI_CRUSH.get()));
        Diagnostics.info("MODULE_LOOT_ROLL","table","minecraft:chests/ancient_city","chancePercent",chance,"added",added);
        return loot;
    }
    @Override public Codec<? extends IGlobalLootModifier> codec(){return CODEC;}
}
