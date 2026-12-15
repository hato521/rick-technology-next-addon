package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Exploration-map loot must remain unopened throughout chunk publication and save/reload. */
public final class LazyLootRuntimeProbe {
    public static CompletableFuture<Void> run(MinecraftServer server)throws Exception {
        UUID id=UUID.randomUUID();var source=server.overworld();
        var mapPos=new BlockPos(434,150,434);var lootPos=mapPos.east(2);var at=new ChunkPos(mapPos);
        var root=server.getWorldPath(LevelResource.ROOT).resolve("lazy-loot-probe").resolve(id.toString());
        source.setBlock(mapPos,Blocks.CHEST.defaultBlockState(),3);
        source.setBlock(lootPos,Blocks.CHEST.defaultBlockState(),3);
        ((ChestBlockEntity)source.getBlockEntity(mapPos)).setLootTable(new ResourceLocation("minecraft","chests/shipwreck_map"),17);
        ((ChestBlockEntity)source.getBlockEntity(lootPos)).setLootTable(new ResourceLocation("parallel_world_probe","chests/lazy"),17);
        var entry=new UniverseCatalog.Entry(id,"LAZY",id,UniverseCatalog.Kind.MIRROR,source.getSeed(),
            UniverseCatalog.Theme.PRISTINE,UniverseCatalog.State.READY,false,false,0);
        var capture=new MirrorSourceCapture(source,root);
        return capture.freezeInitial(at).thenComposeAsync(ignored->{
            try {
                var target=WorldMountAdapter.mount(server,id,entry.seed(),root,true,level->
                    MirrorChunkPipeline.attach(level,entry,UniverseOptions.DEFAULTS,root,capture,(pos,radius)->true));
                return target.getChunkSource().getChunkFuture(at.x,at.z,ChunkStatus.FULL,true);
            }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        },server).thenComposeAsync(value->{
            var chunk=(LevelChunk)value.left().orElseThrow();
            var map=(ChestBlockEntity)chunk.getBlockEntity(mapPos);
            var chest=(ChestBlockEntity)chunk.getBlockEntity(lootPos);
            require(map.saveWithFullMetadata().contains("LootTable"),"Exploration map lookup must not run during FULL publication");
            require(chest.saveWithFullMetadata().contains("LootTable"),"Unopened ordinary loot remains lazy");
            int count=0;for(int slot=0;slot<chest.getContainerSize();slot++)count+=chest.getItem(slot).getCount();
            require(count<=20,"First normal opening applies the configured loot reduction");
            require(!chest.saveWithFullMetadata().contains("LootTable"),"Native first-access marker is committed");
            chest.clearContent();chest.setItem(0,new ItemStack(Items.DIAMOND,17));
            require(chest.getItem(0).getCount()==17,"Later player stock is not reduced");
            require(((ChestBlockEntity)source.getBlockEntity(lootPos)).saveWithFullMetadata().contains("LootTable"),"Source chest remains unopened");
            try {
                WorldMountAdapter.close(server,id);
                var restored=WorldMountAdapter.mount(server,id,entry.seed(),root,false,level->
                    MirrorChunkPipeline.attach(level,entry,UniverseOptions.DEFAULTS,root,new MirrorSourceCapture(source,root),(pos,radius)->true));
                return restored.getChunkSource().getChunkFuture(at.x,at.z,ChunkStatus.FULL,true);
            }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        },server).thenAcceptAsync(value->{
            var chunk=(LevelChunk)value.left().orElseThrow();
            require(((ChestBlockEntity)chunk.getBlockEntity(mapPos)).saveWithFullMetadata().contains("LootTable"),"Unopened exploration-map chest survives reload");
            require(((ChestBlockEntity)chunk.getBlockEntity(lootPos)).getItem(0).getCount()==17,"Saved player inventory survives reload without another reduction");
            try{WorldMountAdapter.close(server,id);}catch(Exception failure){throw new RuntimeException(failure);}
            System.out.println("PARALLEL_LAZY_LOOT_PASS");
        },server);
    }
    private static void require(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
