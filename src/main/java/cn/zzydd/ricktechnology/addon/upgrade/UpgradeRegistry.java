/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code upgrade/AncientCityModuleLoot.java}、{@code upgrade/OverloadBookLoot.java}
 * {@code upgrade/OverloadEnchantment.java}、{@code RickTechnologyAddon.java}
 * {@code upgrade/UpgradeItem.java}、{@code upgrade/UpgradeKind.java}、{@code upgrade/UpgradeMenu.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code upgrade/AncientCityModuleLoot.java}、{@code client/ClientEvents.java}
 * {@code upgrade/OverloadAnvil.java}、{@code upgrade/OverloadBookLoot.java}、{@code RickTechnologyAddon.java}
 * {@code upgrade/UpgradeMenu.java}、{@code parallel/ParallelChunkRules.java}（容器共享奖励仅读取已注册防夹模块）
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import com.mojang.serialization.Codec;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.common.loot.IGlobalLootModifier;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.*;

public final class UpgradeRegistry {
    public static final DeferredRegister<Item> ITEMS=DeferredRegister.create(ForgeRegistries.ITEMS,RickTechnologyAddon.ID);
    public static final DeferredRegister<MenuType<?>> MENUS=DeferredRegister.create(ForgeRegistries.MENU_TYPES,RickTechnologyAddon.ID);
    public static final DeferredRegister<Enchantment> ENCHANTMENTS=DeferredRegister.create(ForgeRegistries.ENCHANTMENTS,RickTechnologyAddon.ID);
    public static final RegistryObject<Enchantment> OVERLOAD=ENCHANTMENTS.register("reagent_overload",OverloadEnchantment::new);
    public static final DeferredRegister<Codec<? extends IGlobalLootModifier>> LOOT=
        DeferredRegister.create(ForgeRegistries.Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS,RickTechnologyAddon.ID);
    public static final RegistryObject<Item> CUSTOMS_SEAL=ITEMS.register("customs_seal",CustomsSeal::new);
    public static final RegistryObject<Item> DICE=ITEMS.register(UpgradeKind.DICE.path,()->new UpgradeItem(UpgradeKind.DICE));
    public static final RegistryObject<Item> GREEN=ITEMS.register(UpgradeKind.GREEN_REAGENT.path,()->new UpgradeItem(UpgradeKind.GREEN_REAGENT));
    public static final RegistryObject<Item> YELLOW=ITEMS.register(UpgradeKind.YELLOW_REAGENT.path,()->new UpgradeItem(UpgradeKind.YELLOW_REAGENT));
    public static final RegistryObject<Item> ANTI_CRUSH=ITEMS.register(UpgradeKind.ANTI_CRUSH.path,()->new UpgradeItem(UpgradeKind.ANTI_CRUSH));
    public static final RegistryObject<Item> VOID=ITEMS.register(UpgradeKind.VOID.path,()->new UpgradeItem(UpgradeKind.VOID));
    public static final RegistryObject<Item> LETHAL=ITEMS.register(UpgradeKind.LETHAL.path,()->new UpgradeItem(UpgradeKind.LETHAL));
    public static final RegistryObject<Item> INTERDIMENSIONAL_ANCHOR=ITEMS.register(UpgradeKind.INTERDIMENSIONAL_ANCHOR.path,()->new UpgradeItem(UpgradeKind.INTERDIMENSIONAL_ANCHOR));
    public static final RegistryObject<MenuType<UpgradeMenu>> UPGRADE_MENU=MENUS.register("upgrades",()->IForgeMenuType.create(UpgradeMenu::new));
    public static final RegistryObject<Codec<AncientCityModuleLoot>> ANCIENT_LOOT=LOOT.register("ancient_city_module",()->AncientCityModuleLoot.CODEC);
    public static final RegistryObject<Codec<OverloadBookLoot>> OVERLOAD_LOOT=LOOT.register("overload_book",()->OverloadBookLoot.CODEC);
    private UpgradeRegistry(){}
    public static void register(IEventBus bus){ITEMS.register(bus);MENUS.register(bus);LOOT.register(bus);ENCHANTMENTS.register(bus);}
    @net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,bus=net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus.MOD)
    public static final class Events {
        @net.minecraftforge.eventbus.api.SubscribeEvent public static void tab(net.minecraftforge.event.BuildCreativeModeTabContentsEvent event) {
            if(event.getTabKey().location().equals(new net.minecraft.resources.ResourceLocation("rick_technology","main"))) {
                event.accept(GREEN);event.accept(YELLOW);event.accept(ANTI_CRUSH);event.accept(VOID);
                event.accept(CUSTOMS_SEAL);
                event.accept(DICE);event.accept(LETHAL);event.accept(INTERDIMENSIONAL_ANCHOR);
                for(int level=1;level<=OverloadEnchantment.MAX_LEVEL;level++)
                    event.accept(EnchantedBookItem.createForEnchantment(new EnchantmentInstance(OVERLOAD.get(),level)));
            }
        }
    }
}
