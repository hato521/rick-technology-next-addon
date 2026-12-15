package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.MissingMappingsEvent;

import java.util.Map;

/** 【迁移】 LEGACY_COLORED_MODULES. Remove with the two ModuleStackMixin NBT load hooks. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID)
public final class LegacyModuleMigration {
    private static final Map<String,UpgradeKind> OLD=Map.of(
        "rick_technology_addon:lethal_green_reagent_module",UpgradeKind.LETHAL,
        "rick_technology_addon:lethal_yellow_reagent_module",UpgradeKind.LETHAL,
        "rick_technology_addon:into_the_void_green_upgrade",UpgradeKind.VOID,
        "rick_technology_addon:into_the_void_yellow_upgrade",UpgradeKind.VOID);

    private LegacyModuleMigration() {}

    @SubscribeEvent public static void missingMappings(MissingMappingsEvent event) {
        for(var mapping:event.getMappings(ForgeRegistries.Keys.ITEMS,RickTechnologyAddon.ID)){
            var kind=OLD.get(mapping.getKey().toString());
            if(kind!=null){
                mapping.remap(kind==UpgradeKind.LETHAL?UpgradeRegistry.LETHAL.get():UpgradeRegistry.VOID.get());
                Diagnostics.info("LEGACY_COLORED_MODULES","old",mapping.getKey(),"new",kind.id());
            }
        }
    }

    /** Loose stacks can come from a different world's inventory without its Forge registry snapshot. */
    public static CompoundTag serialized(CompoundTag row) {
        var kind=OLD.get(row.getString("id"));
        if(kind==null)return row;
        var replacement=row.copy();
        replacement.putString("id",kind.id());
        Diagnostics.debug("LEGACY_COLORED_MODULES","storage","stack","old",row.getString("id"),"new",kind.id());
        return replacement;
    }

    /** Gun logic checks serialized IDs before anyone opens the slots. Replace just the four known IDs;
     * writing the menu inventory here would re-run installation, billing and switch transitions. */
    public static void installed(ItemStack gun) {
        var tag=gun.getTag();
        if(tag==null||!tag.contains(ModuleStore.KEY,Tag.TAG_COMPOUND)||!ModuleStore.supported(gun))return;
        var rows=tag.getCompound(ModuleStore.KEY).getList("Items",Tag.TAG_COMPOUND);
        for(int i=0;i<Math.min(ModuleStore.SLOT_COUNT,rows.size());i++){
            var row=rows.getCompound(i);
            var old=row.getString("id");
            var kind=OLD.get(old);
            if(kind!=null){
                row.putString("id",kind.id());
                Diagnostics.debug("LEGACY_COLORED_MODULES","storage","gun","slot",row.getByte("Slot"),"old",old,"new",kind.id());
            }
        }
    }
}
