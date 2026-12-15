package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Native ForgeData, actual item/enchantment/tag registries and real lazy first access.
 * This probe is shipped only as a disposable test mod, never in the addon. */
public final class ParallelRuinLootRuntimeProbe {
    public static CompletableFuture<Void> run(MinecraftServer server) throws Exception {
        samples();
        String campaign=System.getProperty("parallel.themeId","beta4-release");
        UUID id=UUID.nameUUIDFromBytes((campaign+":loot").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var directory=server.getWorldPath(LevelResource.ROOT).resolve("beta4-loot-probe").resolve(id.toString());
        var snapshot=directory.resolve("loot-fixture.dat");boolean restart=Files.isRegularFile(snapshot);
        var level=WorldMountAdapter.mount(server,id,server.overworld().getSeed(),directory,!restart);
        var closed=new CompletableFuture<Void>();
        try {
            if(restart){
                var data=NbtIo.readCompressed(snapshot.toFile());
                var restored=new BarrelBlockEntity(new BlockPos(8,200,8),Blocks.BARREL.defaultBlockState());restored.setLevel(level);restored.load(data);
                require(!ParallelRuinLoot.materialize(restored),"New JVM retains completion");
                require(restored.getItem(0).is(Items.GOLD_INGOT)&&restored.getItem(0).getCount()==23,"New JVM preserves later player stock");
                System.out.println("BETA4_RUIN_LOOT_RESTART_PASS");
            }else{
                var at=new BlockPos(8,200,8);var chunk=level.getChunkAt(at);
                level.setBlockAndUpdate(at,Blocks.BARREL.defaultBlockState());
                var box=(BarrelBlockEntity)chunk.getBlockEntity(at);ParallelRuinLoot.prepare(box,803L);
                require(ParallelRuinLoot.materialize(box),"New marked box fills once");verify(box);
                var before=box.saveWithFullMetadata();
                require(!ParallelRuinLoot.materialize(box)&&before.equals(box.saveWithFullMetadata()),"Same box never rerolls");
                var entry=new UniverseCatalog.Entry(id,"BETA4-LOOT",id,UniverseCatalog.Kind.MIRROR,1,UniverseCatalog.Theme.PRISTINE,UniverseCatalog.State.READY,false,false,0);
                var o=UniverseOptions.DEFAULTS;
                var zero=new UniverseOptions(o.maxRetained(),o.maxMounted(),o.maxChunks(),o.borderRadius(),o.maxDiskGiB(),o.minimumFreeGiB(),o.gcGraceMinutes(),o.mirrorChance(),0,0,o.greenGunChance(),o.extraOres(),0,0,o.decayChance(),o.decayLoss(),o.capture(),o.ruinRareChance());
                ParallelChunkRules.initialize(chunk,entry,zero,true,new CompoundTag());
                require(before.equals(box.saveWithFullMetadata()),"Exact ruin source bypasses even zero ordinary/base retention");
                for(String old:List.of("war_supplies","war_supplies_common")){
                    var legacy=new BarrelBlockEntity(at,Blocks.BARREL.defaultBlockState());legacy.setLevel(level);
                    var data=new CompoundTag();data.putString("LootTable","rick_technology_addon:chests/"+old);data.putLong("LootTableSeed",701);
                    legacy.load(data);require(ParallelRuinLoot.owns(legacy),"Real BlockEntity.load recognizes exact old unopened table");
                    legacy.getItem(0);verify(legacy);
                    require(!legacy.saveWithFullMetadata().contains("LootTable"),"First vanilla getItem consumes legacy loot only once");
                }
                var ordinary=new BarrelBlockEntity(at,Blocks.BARREL.defaultBlockState());ordinary.setLevel(level);
                ordinary.setLootTable(new ResourceLocation("minecraft:chests/simple_dungeon"),99);
                require(!ParallelRuinLoot.owns(ordinary),"Ordinary lazy table never gets ruin exemption");
                box.clearContent();box.setItem(0,new ItemStack(Items.GOLD_INGOT,23));
                NbtIo.writeCompressed(box.saveWithFullMetadata(),snapshot.toFile());
                System.out.println("BETA4_RUIN_LOOT_INITIAL_PASS");
            }
        }finally{
            // Native setBlockAndUpdate queues POI callbacks on the server. Drain those before
            // closing this disposable world's I/O worker, otherwise the probe can park forever.
            server.tell(new net.minecraft.server.TickTask(server.getTickCount(),()->{
                try{WorldMountAdapter.close(server,id);closed.complete(null);}
                catch(Exception failure){closed.completeExceptionally(failure);}
            }));
        }
        return closed;
    }
    private static void samples() throws Exception {
        var materialize=ParallelRuinLoot.class.getDeclaredMethod("materialize",net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity.class,double.class);
        materialize.setAccessible(true);
        Set<String> seen=new HashSet<>();int gated=0;boolean modDisc=false;
        for(int seed=0;seed<2048;seed++){
            var box=new BarrelBlockEntity(BlockPos.ZERO,Blocks.BARREL.defaultBlockState());ParallelRuinLoot.prepare(box,cn.zzydd.ricktechnology.addon.parallel.theme.ParallelThemeTerrain.mix(seed));
            require((Boolean)materialize.invoke(null,box,.05),"Default sample fill");verify(box);
            if(((net.minecraftforge.common.extensions.IForgeBlockEntity)box).getPersistentData().getCompound(ParallelRuinLoot.KEY).getBoolean("rare"))gated++;
            var rare=new BarrelBlockEntity(BlockPos.ZERO,Blocks.BARREL.defaultBlockState());ParallelRuinLoot.prepare(rare,cn.zzydd.ricktechnology.addon.parallel.theme.ParallelThemeTerrain.mix(seed));
            materialize.invoke(null,rare,1D);verify(rare);
            int discs=0;
            for(int slot=0;slot<rare.getContainerSize();slot++){
                var item=rare.getItem(slot);if(item.isEmpty())continue;
                String key=BuiltInRegistries.ITEM.getKey(item.getItem()).toString();seen.add(key);
                if(item.is(ItemTags.MUSIC_DISCS)){discs++;require(item.getCount()==1,"Disc is a single nonstackable item");if(item.is(ModCompatibilityFixtures.RUIN_DISC.get()))modDisc=true;}
                if(item.is(Items.ENCHANTED_BOOK)){
                    var enchants=EnchantedBookItem.getEnchantments(item);
                    require(enchants.size()==1&&enchants.getCompound(0).getString("id").equals("rick_technology_addon:reagent_overload")
                        &&enchants.getCompound(0).getShort("lvl")==1,"Only fixed overload I book");
                }
                if(item.is(Items.DIAMOND)||item.is(Items.IRON_INGOT)||item.is(ModItems.AETHER_CRYSTAL.get())
                        ||item.is(ModItems.SUB_AETHER_CRYSTAL.get())||item.is(ModItems.SUPER_AETHER_CRYSTAL.get()))
                    require(item.getCount()<=25,"Rare stack cap");
            }
            require(discs<=2,"One shared maximum of two discs per box");
        }
        require(gated>50&&gated<160,"Independent default five-percent sample has both outcomes");
        require(seen.containsAll(Set.of("rick_technology:aether_crystal","rick_technology:sub_aether_crystal",
            "rick_technology:super_aether_crystal","minecraft:enchanted_book")),"Actual three crystals and overload book are reachable");
        require(modDisc,"Loaded music_disc tag includes and rolls the probe mod record");
        System.out.println("BETA4_RUIN_LOOT_REGISTRIES_PASS boxes=2048 rare="+gated+" modDisc="+modDisc);
    }
    private static void verify(BarrelBlockEntity box){
        int occupied=0;for(int slot=0;slot<box.getContainerSize();slot++){
            var item=box.getItem(slot);if(item.isEmpty())continue;occupied++;
            require(item.getCount()<=45&&item.getCount()<=item.getMaxStackSize(),"Common/native stack bounds");
        }
        require(occupied>=23&&occupied<=27,"Ruin box is nearly full");
        require(((net.minecraftforge.common.extensions.IForgeBlockEntity)box).getPersistentData().getCompound(ParallelRuinLoot.KEY).getBoolean("complete"),"Inventory and generation marker commit together");
    }
    private static void require(boolean condition,String text){if(!condition)throw new AssertionError(text);}
}
