/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 外部入口：Forge 事件订阅；维护事件优先级和注册位置时一并核对以下服务调用。
 * 本类直接引用：
 * {@code Diagnostics.java}、{@code upgrade/OverloadEnchantment.java}、{@code RickTechnologyAddon.java}
 * {@code upgrade/UpgradeRegistry.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.event.AnvilUpdateEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Only this treasure's application/upgrade is priced here. The native anvil owns payment,
 * material removal and output transactions; no player XP or inventory writes in a preview event.
 */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class OverloadAnvil {
    private OverloadAnvil(){}
    @SubscribeEvent public static void update(AnvilUpdateEvent event){
        if(event.getRight().is(Items.ENCHANTED_BOOK))apply(event,UpgradeRegistry.OVERLOAD.get());
    }
    /** Keep registry/event wiring separate from the native anvil transaction policy. */
    private static void apply(AnvilUpdateEvent event,net.minecraft.world.item.enchantment.Enchantment enchantment){
        var left=event.getLeft();var right=event.getRight();
        var incoming=EnchantmentHelper.getEnchantments(right);
        int offered=incoming.getOrDefault(enchantment,0);
        if(offered<=0)return;
        boolean book=left.is(Items.ENCHANTED_BOOK);
        if(!book&&!OverloadEnchantment.module(left)){
            event.setCanceled(true);return; // Also close vanilla creative-mode's item-compatibility bypass.
        }
        var existing=EnchantmentHelper.getEnchantments(left);
        // Mixed books retain native combination/compatibility rules. Module application only takes
        // this enchantment; unrelated book enchantments cannot be smuggled onto the module.
        if(book&&(incoming.size()!=1||existing.size()!=1||!existing.containsKey(enchantment)))return;
        for(var other:existing.keySet())if(other!=enchantment&&!enchantment.isCompatibleWith(other)){
            event.setCanceled(true);return;
        }
        int current=existing.getOrDefault(enchantment,0);
        int level=Math.min(OverloadEnchantment.MAX_LEVEL,current==offered?current+1:Math.max(current,offered));
        if(level<=current){event.setCanceled(true);return;}
        var output=left.copy();output.setCount(1);
        existing.put(enchantment,level);EnchantmentHelper.setEnchantments(existing,output);
        String name=event.getName();
        if(name!=null&&!name.isBlank())output.setHoverName(Component.literal(name));
        else if(output.hasCustomHoverName())output.resetHoverName();
        event.setOutput(output);event.setCost(OverloadEnchantment.ANVIL_LEVEL_COST);event.setMaterialCost(1);
        Diagnostics.info("MODULE_OVERLOAD_ANVIL","fromLevel",current,"toLevel",level,
            "costLevels",OverloadEnchantment.ANVIL_LEVEL_COST,"bookCombination",book,"stage","preview");
    }
}
