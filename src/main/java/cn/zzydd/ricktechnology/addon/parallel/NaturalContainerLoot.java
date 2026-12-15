/** 联动入口：ParallelContainerLootMixin、ParallelChunkState、ParallelLoot、ParallelChunkRules.containerReward。
 * 【主附属】方块容器和自然箱式矿车首次填表结算副本。
 * Unopened block loot stays lazy; exploration maps must never search terrain during FULL publication. */
package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.item.ItemStack;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.random.RandomGenerator;

/** Only the actual first loot-table fill calls this adapter. Later inventory reads stay vanilla. */
public final class NaturalContainerLoot {
    private NaturalContainerLoot(){}
    public static void fill(Container container,Consumer<Container> original){
        if(container instanceof net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity ruin
                &&ParallelRuinLoot.owns(ruin)&&ruin.getLevel() instanceof ServerLevel level&&WorldMountAdapter.owns(level)){
            // Exact unopened beta3 addon tables enter the same generator as new ruins.
            // Vanilla cleared its table before reaching us; source seed/completion live in ForgeData.
            ParallelRuinLoot.materialize(ruin);ruin.setChanged();return;
        }
        // Record provenance in the native world too, before vanilla clears the lazy table.
        // Filling itself is not a player deposit, and never overrides actual PLAYER evidence.
        ContainerProvenance.naturalContainer(container);
        if(container instanceof net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity block) {
            fillBlock(block,container,original);return;
        }
        if(!(container instanceof MinecartChest cart)||!(cart.level() instanceof ServerLevel level)
                ||!WorldMountAdapter.owns(level)) {original.accept(container);return;}
        var entry=UniverseCatalog.get(level.getServer()).get(WorldMountAdapter.id(level));
        if(entry==null){original.accept(container);return;}
        var state=cn.zzydd.ricktechnology.addon.compat.EntityIdentity.data(cart).getCompound(ParallelChunkRules.LOOT_DONE);
        if(state.getBoolean("complete")){original.accept(container);return;}
        var pos=cart.chunkPosition();var chunk=level.getChunkSource().getChunkNow(pos.x,pos.z);
        if(chunk==null||!ParallelChunkState.state(chunk).getBoolean("complete"))
            {original.accept(container);return;}
        boolean base=ContainerProvenance.baseContainer(cart,ParallelChunkState.state(chunk).getBoolean("base"));
        var staged=new SimpleContainer(cart.getContainerSize());
        original.accept(staged);
        var slots=new ArrayList<ItemStack>(cart.getContainerSize());
        for(int i=0;i<cart.getContainerSize();i++)slots.add(staged.getItem(i));
        long salt=entry.id().getMostSignificantBits()^entry.id().getLeastSignificantBits()
            ^cart.getUUID().getMostSignificantBits()^cart.getUUID().getLeastSignificantBits();
        var random=new Random(salt);
        try{settle(slots,state,AddonConfig.universe(),base,random,()->ParallelChunkRules.containerReward(random));}
        catch(ParallelLoot.IncompleteInventoryException unreadable) {
            state.putBoolean("complete",true);
            Diagnostics.warn("PARALLEL_LOOT_PRESERVED","universe",entry.id(),"entity",cart.getUUID(),"reason",unreadable.getMessage());
        }
        for(int i=0;i<slots.size();i++)cart.getItemStacks().set(i,slots.get(i));
        cn.zzydd.ricktechnology.addon.compat.EntityIdentity.data(cart).put(ParallelChunkRules.LOOT_DONE,state);
        Diagnostics.info("PARALLEL_NATURAL_LOOT","universe",entry.address(),"entity",cart.getUUID(),"base",base);
    }
    private static void fillBlock(net.minecraft.world.level.block.entity.BlockEntity block,
            Container container,Consumer<Container> original) {
        if(!(block.getLevel() instanceof ServerLevel level)||!WorldMountAdapter.owns(level)) {
            original.accept(container);return;
        }
        var pos=block.getBlockPos();var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if(chunk==null||!ParallelChunkState.state(chunk).getBoolean("complete")) {
            original.accept(container);return;
        }
        var staged=new SimpleContainer(container.getContainerSize());original.accept(staged);
        var slots=new ArrayList<ItemStack>(container.getContainerSize());
        for(int slot=0;slot<container.getContainerSize();slot++)slots.add(staged.getItem(slot));
        var id=WorldMountAdapter.id(level);
        var random=new Random(id.getMostSignificantBits()^id.getLeastSignificantBits()^pos.asLong()^0x41C64E6DL);
        try {
            var result=ParallelLoot.reduce(slots,AddonConfig.universe(),ContainerProvenance.base(block,ParallelChunkState.state(chunk).getBoolean("base")),
                random,ParallelChunkRules.rewardContainer(block),()->ParallelChunkRules.containerReward(random));
            slots=new ArrayList<>(result.items());
        } catch(ParallelLoot.IncompleteInventoryException unreadable) {
            Diagnostics.warn("PARALLEL_LOOT_PRESERVED","universe",id,"position",pos,"reason",unreadable.getMessage());
        }
        // Vanilla has cleared LootTable before fill. Its normal saved NBT is the once-only
        // marker; later player stock never calls this method and is never reduced again.
        for(int slot=0;slot<slots.size();slot++)container.setItem(slot,slots.get(slot));
        container.setChanged();
    }
    /** Compute on copies, then commit slots and their completion marker in the same entity save. */
    public static boolean settle(List<ItemStack> slots,CompoundTag state,UniverseOptions options,
            boolean base,RandomGenerator random,Supplier<ItemStack> rewardFactory){
        if(state.getBoolean("complete"))return false;
        var result=ParallelLoot.reduce(slots,options,base,random,true,rewardFactory);
        for(int i=0;i<slots.size();i++)slots.set(i,result.items().get(i));
        state.putInt("version",ParallelChunkRules.VERSION);state.putBoolean("base",base);state.putBoolean("complete",true);
        return true;
    }
}
