package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import cn.zzydd.ricktechnology.addon.inventory.LocalInventories;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.BarrelBlock;
import java.util.*;

/** Linked: ParallelChunkRules.containerReward and LocalInventories. Before FULL publication, inventory queries
 * may re-enter the same unfinished chunk. Inspect saved local Items only, never live capabilities,
 * Container.getItem, machine callbacks or neighboring world state. Unknown/remote storage stays intact. */
final class MirrorInventories {
    record Change(BlockEntity entity,CompoundTag data) {}
    record Plan(List<Change> changes,int preserved,int limitedRoots,long equipmentRemoved,long excessRemoved) {}
    private MirrorInventories() {}

    static Plan plan(ServerLevel level,List<BlockEntity> entities,boolean mirrored,
            UniverseOptions options,boolean base,long salt) {
        return plan(level,entities,mirrored,options,base,salt,null);
    }
    static Plan plan(ServerLevel level,List<BlockEntity> entities,boolean mirrored,
            UniverseOptions options,boolean base,long salt,UniverseCatalog.Entry universe){
        var changes=new ArrayList<Change>();int preserved=0,limitedRoots=0;
        long equipmentRemoved=0,excessRemoved=0;
        for(var entity:entities) {
            if(entity==null)continue;
            if(mirrored && entity instanceof cn.zzydd.mcmod.rick_technology.block.entity.GunCabinetEntity){
                changes.add(new Change(entity,MirrorCabinets.prepare(level,entity,universe)));
                continue;
            }
            try {
                CompoundTag data=entity.saveWithFullMetadata();
                // Explicit addon ruin provenance exempts only its initial generated inventory.
                // PLAYER/NATURAL classification and return-trip snapshot decay are independent.
                if(ParallelRuinLoot.owns(data))continue;
                // Loot functions (notably exploration maps) can load arbitrary terrain.
                // Preserve vanilla's lazy table until first access, after chunk publication.
                if(data.contains("LootTable",Tag.TAG_STRING))continue;
                // Freshly generated chest/barrel Items are just as eligible as mirrored Items.
                // This runs only before the chunk's first publication; saved chunks and later
                // player deposits never re-enter it. Other generated machine storage is unchanged.
                if(!mirrored&&!(entity.getBlockState().getBlock() instanceof ChestBlock)
                        &&!(entity.getBlockState().getBlock() instanceof BarrelBlock))continue;
                // First publication proves a generated chest/barrel is natural. Legacy chunk
                // evidence applies only to mirrored UNKNOWN storage; PLAYER is never downgraded.
                if(!mirrored&&ContainerProvenance.decode(data.getByte(ContainerProvenance.KEY))==ContainerProvenance.Origin.UNKNOWN)
                    data.putByte(ContainerProvenance.KEY,(byte)ContainerProvenance.Origin.NATURAL.ordinal());
                boolean containerBase=ContainerProvenance.base(data,base);
                // MIRROR dimensions also contain freshly generated chunks. Only the actual
                // copied PLAYER (or legacy base) inventory is in scope, never the dimension alone.
                var stock=mirrored&&containerBase&&MirrorStock.supported(entity)?new MirrorStock():null;
                var views=stock==null?LocalInventories.block(data,entity instanceof Container)
                        :LocalInventories.vanillaBox(data);
                if(views.isEmpty()){preserved++;continue;}
                var items=new ArrayList<ItemStack>();
                for(var view:views)items.addAll(view.items());
                var random=new Random(salt^entity.getBlockPos().asLong()^0x41C64E6DL);
                var result=ParallelLoot.reduce(items,options,containerBase,random,
                    ParallelChunkRules.rewardContainer(entity),()->ParallelChunkRules.containerReward(random),stock);
                if(mirrored)for(var item:result.items())ParallelChunkRules.freshMirrorIdentity(item,random);
                int offset=0;
                for(var view:views) {
                    int end=offset+view.items().size();
                    view.write(result.items().subList(offset,end));offset=end;
                }
                data.remove("LootTable");data.remove("LootTableSeed");
                changes.add(new Change(entity,data));
                if(stock!=null){
                    limitedRoots++;
                    equipmentRemoved+=stock.equipmentRemoved();
                    excessRemoved+=stock.excessRemoved();
                }
            } catch(RuntimeException unsupportedInventory) {
                // No live state has been changed. An unsupported serialization or nested item
                // must not turn an otherwise loadable machine into an unavailable chunk.
                preserved++;
            }
        }
        return new Plan(List.copyOf(changes),preserved,limitedRoots,equipmentRemoved,excessRemoved);
    }

}
