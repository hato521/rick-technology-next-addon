package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeKind;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;

/** One unpublished physical inventory, including its supported portable contents. Never persisted. */
final class MirrorStock {
    private final Map<Item,Integer> retained=new IdentityHashMap<>();
    private long equipmentRemoved,excessRemoved;

    static boolean supported(BlockEntity entity) {
        // A machine may reuse a chest class or save a Size/Items template. Neither proves its
        // own storage is an ordinary box. A double chest has two independent saved entities.
        var type=entity.getType();
        return (type==BlockEntityType.CHEST||type==BlockEntityType.TRAPPED_CHEST
                ||type==BlockEntityType.BARREL||type==BlockEntityType.SHULKER_BOX)
                &&type.isValid(entity.getBlockState())&&ParallelChunkRules.rewardContainer(entity);
    }

    /** Input has already passed normal presence, retention and rounding. All variants of
     * the same registered item share the quota, even when their tags or capabilities differ. */
    int keep(Item item,int count) {
        int limit=limit(item);
        if(limit<0)return count;
        if(limit==0) {
            equipmentRemoved+=count;
            return 0;
        }
        int used=retained.getOrDefault(item,0);
        int kept=Math.min(limit-used,count);
        retained.put(item,used+kept);
        excessRemoved+=count-kept;
        return kept;
    }

    private static int limit(Item item) {
        if(item==Items.DIAMOND||item==Items.NETHERITE_INGOT||item==Items.NETHER_STAR)return 8;
        if(item==Items.DIAMOND_BLOCK||item==Items.NETHERITE_BLOCK)return 1;
        var id=BuiltInRegistries.ITEM.getKey(item);
        if(id.getNamespace().equals("rick_technology")) {
            if(id.equals(ModItems.SUPER_AETHER_CRYSTAL.getId()))return 8;
            // The whole physical gun, including its installed modules, stays at the source.
            if(id.equals(ModItems.PROTOTYPE_PORTAL_GUN.getId())||id.equals(ModItems.RICK_PORTAL_GUN.getId())
                    ||id.equals(ModItems.EVIL_MORTY_PORTAL_GUN.getId()))return 0;
        }
        if(id.getNamespace().equals("rick_technology_addon")&&UpgradeKind.byId(id.toString())!=null)return 0;
        return -1;
    }

    long equipmentRemoved(){return equipmentRemoved;}
    long excessRemoved(){return excessRemoved;}
}
