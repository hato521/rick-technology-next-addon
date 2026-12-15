package cn.zzydd.ricktechnology.addon.parallel;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Real Forge mount/region/POI/persistence and FakePlayer migration, not a client or modpack test. */
public final class MultiverseCoreRuntimeProbe {
    private static final BlockPos POS=new BlockPos(5,90,5);
    private MultiverseCoreRuntimeProbe() {}
    public static CompletableFuture<Void> run(MinecraftServer server)throws Exception {
        String batch=System.getProperty("parallel.beta6Id","beta6-core");
        if(!batch.matches("[a-zA-Z0-9_-]{1,64}"))throw new IllegalArgumentException("Invalid probe batch");
        Path marker=server.getWorldPath(LevelResource.ROOT).resolve(batch+"-core.dat");
        UniverseRuntime runtime=UniverseRuntime.get(server);
        long baselineHeap=Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory();
        long started=System.nanoTime();
        int baselineLevels=server.getAllLevels().spliterator().getExactSizeIfKnown()<0
            ?(int)java.util.stream.StreamSupport.stream(server.getAllLevels().spliterator(),false).count()
            :(int)server.getAllLevels().spliterator().getExactSizeIfKnown();
        boolean restart=Files.isRegularFile(marker);
        CompoundTag expected=restart?NbtIo.readCompressed(marker.toFile()):new CompoundTag();
        UniverseCatalog.Entry entry;
        if(restart)entry=Objects.requireNonNull(runtime.catalog().get(expected.getUUID("Universe")));
        else {
            UUID owner=UUID.randomUUID();
            entry=runtime.catalog().discover(owner,new ResourceLocation("rick_technology_addon","probe/"+owner),
                UniverseCatalog.Kind.SAME_SEED_FRESH,server.overworld().getSeed(),UniverseCatalog.Theme.PRISTINE,
                new ChunkPos(0,0),100);
            runtime.catalog().manage(entry.id(),entry.revision(),"LOCK");
            expected.putUUID("Universe",entry.id());expected.put("Traits",entry.traits().save());
        }
        UUID id=entry.id();
        // Queue all children before awaiting any of them; the quota counts their shared universe once.
        var futures=Arrays.stream(UniverseDimension.values())
            .map(child->runtime.prepare(id,child,new ChunkPos(0,0))).toList();
        return CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).thenComposeAsync(ignored->{
            try {
                List<ServerLevel> levels=runtime.levels(id);
                long residentHeap=Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory();
                System.out.println("BETA6_CORE_RESIDENCY_SAMPLE baselineLevels="+baselineLevels+" parallelChildren="+levels.size()
                    +" beforeHeapBytes="+baselineHeap+" afterHeapBytes="+residentHeap
                    +" prepareMillis="+(System.nanoTime()-started)/1_000_000
                    +" restart="+restart+" JVM_heap_sample_without_forced_GC_NOT_retained_size_or_TPS");
                require(levels.size()==3,"three real child levels");
                require(runtime.catalog().get(id).traits().save().equals(expected.getCompound("Traits")),"persisted traits unchanged");
                Set<Object> data=Collections.newSetFromMap(new IdentityHashMap<>());
                Set<Path> folders=new HashSet<>();
                for(UniverseDimension child:UniverseDimension.values()) {
                    ServerLevel level=runtime.level(id,child),source=server.getLevel(child.nativeKey());
                    require(WorldMountAdapter.id(level).equals(id),"same universe identity");
                    require(level.dimensionTypeRegistration().is(source.dimensionTypeRegistration().unwrapKey().orElseThrow()),
                        "native child DimensionType "+child);
                    require(data.add(level.getLevelData()),"independent child level data");
                    require(folders.add(runtime.storage().dimension(id,child)),"separate child filesystem");
                    require(Files.isRegularFile(WorldMountAdapter.metadata(runtime.storage().universe(id),child)),"child metadata "+child);
                    long begin=System.nanoTime();
                    // Probe-only managed wait. Production admission and portals remain asynchronous.
                    level.getChunkSource().getChunkFuture(0,0,ChunkStatus.FULL,true).join().left().orElseThrow();
                    System.out.println("BETA6_CORE_CHUNK "+child+" elapsedMicros="+(System.nanoTime()-begin)/1000);
                    if(restart) {
                        require(level.getBlockState(POS).is(Blocks.CHEST),"persistent same-X/Z chest "+child);
                        ChestBlockEntity chest=(ChestBlockEntity)level.getBlockEntity(POS);
                        require(chest.getItem(0).is(Items.GOLD_INGOT)&&chest.getItem(0).getCount()==23+child.ordinal(),
                            "independent inventories survive without reprocessing "+child);
                        require(level.getBlockState(POS.east()).is(switch(child) {
                            case OVERWORLD -> Blocks.DIAMOND_BLOCK;
                            case NETHER -> Blocks.EMERALD_BLOCK;
                            case END -> Blocks.GOLD_BLOCK;
                        }),"same-X/Z block isolation "+child);
                    } else {
                        var before=source.getChunkSource().getChunkNow(0,0);
                        var sourceBlock=before==null?null:before.getBlockState(POS);
                        level.setBlock(POS,Blocks.CHEST.defaultBlockState(),3);
                        ((ChestBlockEntity)level.getBlockEntity(POS)).setItem(0,new ItemStack(Items.GOLD_INGOT,23+child.ordinal()));
                        level.setBlock(POS.east(),switch(child) {
                            case OVERWORLD -> Blocks.DIAMOND_BLOCK.defaultBlockState();
                            case NETHER -> Blocks.EMERALD_BLOCK.defaultBlockState();
                            case END -> Blocks.GOLD_BLOCK.defaultBlockState();
                        },3);
                        require(before==null||before.getBlockState(POS)==sourceBlock,"source terrain untouched");
                    }
                }
                var player=new FakePlayer(server.overworld(),new GameProfile(UUID.randomUUID(),"Beta6Resident"));
                player.moveTo(2,100,2,33,4);
                player.getInventory().setItem(0,new ItemStack(Items.DIAMOND,31));
                for(UniverseDimension child:UniverseDimension.values()) {
                    player.teleportTo(runtime.level(id,child),2,100,2,33,4);
                    require(player.level()==runtime.level(id,child),"actual migration "+child);
                    require(ExpeditionService.active(player),"intra-universe migration keeps expedition "+child);
                    require(runtime.catalog().hasVisited(player.getUUID(),id,child),"actual visit authorization "+child);
                    require(player.getInventory().getItem(0).getCount()==31,"no child-transition decay "+child);
                }
                player.teleportTo(runtime.level(id,UniverseDimension.NETHER),2,100,2,33,4);
                try {
                    WorldMountAdapter.close(server,id);
                    throw new AssertionError("A Nether resident must prevent group close");
                } catch(java.io.IOException wanted) {
                    require(runtime.levels(id).size()==3,"failed close does not partially close siblings");
                }
                return finish(server,runtime,id,player,marker,expected,restart);
            }catch(Throwable failure){return CompletableFuture.failedFuture(failure);}
        },server);
    }
    private static CompletableFuture<Void> finish(MinecraftServer server,UniverseRuntime runtime,UUID id,
            FakePlayer player,Path marker,CompoundTag expected,boolean restart) {
        CompletableFuture<Void> done=new CompletableFuture<>();
        Consumer<TickEvent.ServerTickEvent> listener=new Consumer<>() {
            int ticks;
            @Override public void accept(TickEvent.ServerTickEvent event) {
                if(event.getServer()!=server||event.phase!=TickEvent.Phase.END||++ticks<25)return;
                try {
                    require(runtime.levels(id).size()==3,"Nether player holds the group through lifecycle ticks");
                    require(NativeReturnPoints.returnNow(player),"native return retained");
                    require(!ExpeditionService.active(player),"real native return settles expedition");
                    require(player.level()==server.overworld(),"exact native destination dimension");
                    require(player.getInventory().getItem(0).getCount()==31,"baseline inventory not decayed");
                    ((ServerLevel)player.level()).removePlayerImmediately(player,Entity.RemovalReason.DISCARDED);
                    runtime.playerChanged(player,false);
                    for(ServerLevel child:runtime.levels(id)){child.save(null,true,false);WorldMountAdapter.saveMetadata(child);}
                    NbtIo.writeCompressed(expected,marker.toFile());
                    server.overworld().getDataStorage().save();
                    System.out.println(restart?"BETA6_CORE_RESTART_PASS":"BETA6_CORE_INITIAL_PASS");
                    done.complete(null);
                } catch(Throwable failure){done.completeExceptionally(failure);}
                finally {MinecraftForge.EVENT_BUS.unregister(this);}
            }
        };
        MinecraftForge.EVENT_BUS.addListener(listener);
        return done;
    }
    private static void require(boolean value,String text){if(!value)throw new AssertionError(text);}
}
