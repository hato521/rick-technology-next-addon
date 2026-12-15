package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.chunk.storage.ChunkStorage;
import net.minecraft.world.level.chunk.storage.IOWorker;
import net.minecraftforge.common.util.FakePlayer;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/** Disposable Forge probe: actual serialized proto writes, observed IOWorker futures, disk samples,
 * renewed cached admissions, and genuine generated terrain beyond the default 1448-block wall.
 * The 6144 controlled positions are storage fixtures, not a claimed 6144-chunk generation benchmark. */
public final class UniverseDiskRuntimeProbe {
    private static final int BATCH=2048,BATCHES=3;
    private static final TicketType<ChunkPos> PROTO_TICKET=TicketType.create("rtaddon_disk_probe",
        Comparator.comparingLong(ChunkPos::toLong));
    private static final Method RESERVE=reserveMethod();
    private static final Field WORKER=workerField();
    private UniverseDiskRuntimeProbe() {}

    public static CompletableFuture<Void> run(MinecraftServer server) {
        var runtime=UniverseRuntime.get(server);
        require(UniverseOptions.DEFAULTS.maxDiskGiB()==20,"controlled reservation test uses the production 20-GiB default");
        require(UniverseBorders.radius(UniverseOptions.DEFAULTS)==1448,"real exploration fixture uses the ordinary default wall");
        return freshSample(server,runtime.storage(),runtime.storage().reserved()).thenComposeAsync(ignored->{
            var entry=runtime.catalog().create(UUID.randomUUID(),UniverseCatalog.Kind.SAME_SEED_FRESH,
                server.overworld().getSeed(),UniverseCatalog.Theme.PRISTINE,10000);
            try {
                var calls=new AtomicInteger();
                var level=WorldMountAdapter.mount(server,entry.id(),entry.seed(),runtime.storage().universe(entry.id()),true,target->
                    MirrorChunkPipeline.attach(target,entry,UniverseOptions.DEFAULTS,runtime.storage().universe(entry.id()),null,
                        (pos,radius)->{calls.incrementAndGet();return reserve(target,List.of(pos),radius);}));
                runtime.catalog().state(entry.id(),UniverseCatalog.State.READY);
                UniverseBorders.configure(level,UniverseOptions.DEFAULTS);
                var resident=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"DiskProbe"));
                // Retain this fixture without adding a player's view-distance tickets: the
                // storage pressure below must come from the explicitly controlled positions.
                resident.setPos(8,240,8);level.players().add(resident);
                long baseline=runtime.storage().reserved();
                var first=position(0);
                require(MirrorChunkPipeline.admit(level,first,ChunkStatus.EMPTY),"initial low-status admission reserves its position");
                require(runtime.storage().reserved()>=baseline+UniverseStorage.CHUNK_PEAK,"initial admission has a real peak reservation");
                var result=batch(server,runtime,level,entry.id(),0,baseline).thenComposeAsync(value->{
                    require(!UniverseQuota.get(server).completed(entry.id(),first.toLong()),"persisted proto never becomes FULL provenance");
                    int before=calls.get();long beforeReserved=runtime.storage().reserved();
                    require(!runtime.storage().needsWrite(entry.id(),first.toLong()),"settled proto write is no longer awaiting persistence");
                    require(MirrorChunkPipeline.admit(level,first,ChunkStatus.EMPTY),"same-status cached admission remains usable");
                    require(calls.get()>before,"cached geometry still executes fresh disk admission");
                    long afterReserved=runtime.storage().reserved();
                    require(runtime.storage().needsWrite(entry.id(),first.toLong()),"cached admission marks this proto as needing a new write");
                    require(afterReserved==beforeReserved+UniverseStorage.CHUNK_PEAK,
                        "cached admission renews its released proto peak: before="+beforeReserved+" after="+afterReserved+" historicalBaseline="+baseline);
                    write(level,first,template(level));
                    return settledWrites(level).thenComposeAsync(done->freshSample(server,runtime.storage(),baseline),server);
                },server);
                for(int batch=1;batch<BATCHES;batch++){
                    int index=batch;
                    result=result.thenComposeAsync(value->batch(server,runtime,level,entry.id(),index,baseline),server);
                }
                result=result.thenComposeAsync(value->pressure(server,runtime,level,entry.id()),server);
                return result.thenComposeAsync(value->{
                    require(UniverseQuota.get(server).count(entry.id())>=BATCH*BATCHES,"more than 20 GiB worth of historical 4-MiB positions were exercised");
                    require(runtime.storage().used(entry.id())<128L*1024*1024,"measured proto storage remains small rather than its cumulative peak estimate");
                    System.out.println("UNIVERSE_DISK_PROTO_BATCH_PASS positions="+(BATCH*BATCHES)
                        +" measuredBytes="+runtime.storage().used(entry.id())+" reserved="+runtime.storage().reserved());
                    var outside=new ChunkPos(100,0);
                    require(outside.getMinBlockX()>1448,"actual generated destination lies beyond the default wall");
                    return level.getChunkSource().getChunkFuture(outside.x,outside.z,ChunkStatus.FULL,true);
                },server).thenAcceptAsync(value->{
                    var chunk=(LevelChunk)value.left().orElseThrow(()->new AssertionError(value.right().orElseThrow().toString()));
                    require(chunk.getStatus()==ChunkStatus.FULL&&ParallelChunkState.state(chunk).getBoolean("complete"),"real outside chunk reaches published FULL");
                    require(Arrays.stream(chunk.getSections()).anyMatch(section->!section.hasOnlyAir()),"outside chunk contains genuine generated terrain");
                    require(ParallelRecovery.failure(level)==null&&!ParallelRecovery.recovering(level),"continued exploration does not enter failure migration");
                    System.out.println("UNIVERSE_DISK_BEYOND_DEFAULT_BORDER_PASS x="+chunk.getPos().getMinBlockX()+" wall=1448");
                },server).whenCompleteAsync((value,error)->{
                    level.players().remove(resident);runtime.playerChanged(resident,false);
                    for(int z=0;z<32;z++)for(int x=0;x<32;x++){
                        var pos=new ChunkPos(20000+x,20000+z);
                        level.getChunkSource().chunkMap.getDistanceManager().removeTicket(PROTO_TICKET,pos,
                            ChunkLevel.byStatus(ChunkStatus.STRUCTURE_STARTS),pos);
                    }
                    try {
                        WorldMountAdapter.close(server,entry.id());runtime.storage().closed(entry.id());
                        runtime.catalog().state(entry.id(),UniverseCatalog.State.SLEEPING);
                    }catch(Exception close){if(error!=null)error.addSuppressed(close);else throw new RuntimeException(close);}
                },server);
            }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        },server);
    }

    /** First persist real ready proto holders to obtain genuinely clean chunks, then renew
     * their dependency reservations. Only the final cold FULL request must finish in one tick;
     * the explicit native-save/IO/sample preparation is allowed to progress asynchronously. */
    private static CompletableFuture<Void> pressure(MinecraftServer server,UniverseRuntime runtime,ServerLevel level,UUID universe) {
        require(UniverseRuntime.options().maxDiskGiB()==20,"pressure fixture requires the real 20-GiB test-server setting");
        var ready=new ArrayList<net.minecraft.world.level.chunk.ChunkAccess>();
        for(int z=0;z<32;z++)for(int x=0;x<32;x++){
            var pos=new ChunkPos(20000+x,20000+z);
            // Keep only the required proto status resident across the asynchronous save;
            // a normal region ticket would request FULL terrain and contaminate this case.
            level.getChunkSource().chunkMap.getDistanceManager().addTicket(PROTO_TICKET,pos,
                ChunkLevel.byStatus(ChunkStatus.STRUCTURE_STARTS),pos);
            var chunk=level.getChunk(pos.x,pos.z,ChunkStatus.STRUCTURE_STARTS,true);
            require(chunk!=null&&chunk.getStatus().isOrAfter(ChunkStatus.STRUCTURE_STARTS),"controlled actual proto holder is ready");
            require(!UniverseQuota.get(server).completed(universe,chunk.getPos().toLong()),"controlled proto is not FULL provenance");
            ready.add(chunk);
        }
        require(ready.stream().filter(chunk->chunk.isUnsaved()).count()>=512,"preparation has genuinely dirty completed proto holders");
        int saved=((ParallelChunkOwner)level.getChunkSource().chunkMap).rtaddon$saveReadyChunks(1024);
        require(saved>0,"preparation actually starts native proto saves");
        // Native status tickets also admit an EMPTY dependency halo. Those positions have
        // not been written, so only the explicitly saved proto positions may be released.
        return settledWrites(level).thenComposeAsync(ignored->runtime.storage().sample(server),server)
            .thenComposeAsync(ignored->{
                require(runtime.storage().ready(),"explicit preparation disk sample completed successfully");
                require(ready.stream().allMatch(chunk->!chunk.isUnsaved()),"native save plus physical IO produced clean ready proto holders");
                require(ready.stream().allMatch(chunk->runtime.storage().writeToken(universe,chunk.getPos().toLong())==0),
                    "fresh sample released every explicitly saved proto reservation while retaining any unwritten dependency halo");
                var first=ready.get(0).getPos();
                return level.getChunkSource().chunkMap.read(first).thenAcceptAsync(encoded->{
                    require(encoded.isPresent()&&ChunkStatus.byName(encoded.orElseThrow().getString("Status"))==ChunkStatus.STRUCTURE_STARTS,
                        "the clean-ready fixture was physically persisted as proto before pressure");
                    var positions=ready.stream().map(chunk->chunk.getPos()).toList();
                    require(reserve(level,positions,0),"a later dependency halo renews the clean-ready proto reservations");
                    require(ready.stream().allMatch(chunk->!chunk.isUnsaved()&&runtime.storage().needsWrite(universe,chunk.getPos().toLong())),
                        "clean-ready holders now have renewed peaks while their actual dirty bits remain clean");
                    pressureRequest(server,runtime,level,universe,ready);
                },server);
            },server);
    }

    /** This request is deliberately cold even at EMPTY, with less than one 4-MiB slot free.
     * A retry completion that depends on a later server tick will deadlock this sync call. */
    private static void pressureRequest(MinecraftServer server,UniverseRuntime runtime,ServerLevel level,UUID universe,
            List<net.minecraft.world.level.chunk.ChunkAccess> ready) {
        var storage=runtime.storage();
        int leave=0;
        long maximum=20L*(1L<<30),free=(maximum-storage.used()-storage.reserved())/UniverseStorage.CHUNK_PEAK;
        int phantom=(int)Math.max(0,free-leave);
        require(phantom>0&&phantom<6000,"bounded phantom admission fixture fills only the controlled estimate budget");
        var positions=new ArrayList<Long>(phantom);
        for(int i=0;i<phantom;i++)positions.add(ChunkPos.asLong(40000+i%64,40000+i/64));
        require(storage.reserve(universe,positions,UniverseOptions.DEFAULTS),"controlled never-written estimates fit just below the default budget");
        require(UniverseQuota.get(server).reserve(universe,positions,Long.MAX_VALUE),"phantom estimates are explicitly admitted but not falsely marked written");
        require(!storage.allows(UniverseStorage.CHUNK_PEAK,UniverseOptions.DEFAULTS),"even the cold EMPTY read cannot admit one 4-MiB position before pressure recovery");
        require(level.getChunkSource().getChunkNow(100,0)==null,"pressure destination begins cold");
        int tick=server.getTickCount();long sample=storage.sampledAtMillis(),started=System.nanoTime();
        var full=level.getChunk(100,0);
        require(server.getTickCount()==tick,"sync pressure save, IO accounting and sample complete without advancing the server tick");
        require(full.getStatus()==ChunkStatus.FULL&&ParallelChunkState.state(full).getBoolean("complete"),"single pressure retry publishes real FULL terrain");
        require(storage.sampledAtMillis()>sample,"the pressured sync request waited for a fresh physical disk sample");
        long confirmed=ready.stream().filter(chunk->!storage.needsWrite(universe,chunk.getPos().toLong())).count();
        require(confirmed>0,"pressure path physically rewrites and samples clean-ready proto holders with renewed peaks");
        require(ready.stream().allMatch(chunk->!chunk.isUnsaved()),"confirmed clean-ready holders finish clean after pressure rewriting");
        require(ready.stream().noneMatch(chunk->UniverseQuota.get(server).completed(universe,chunk.getPos().toLong())),"pressure-saving proto holders never grants FULL provenance");
        require(ParallelRecovery.failure(level)==null,"temporary estimate pressure does not become a recovery failure");
        System.out.println("UNIVERSE_DISK_SYNC_PRESSURE_PASS cleanReady="+ready.size()+" confirmed="+confirmed+" phantom="+phantom
            +" elapsedMs="+((System.nanoTime()-started)/1_000_000)+" tick="+tick);
    }

    private static CompletableFuture<Void> batch(MinecraftServer server,UniverseRuntime runtime,ServerLevel level,
            UUID universe,int index,long baseline) {
        var positions=new ArrayList<Long>(BATCH);
        for(int i=0;i<BATCH;i++)positions.add(position(index*BATCH+i).toLong());
        long beforeReserved=runtime.storage().reserved();
        long additional=positions.stream().filter(pos->runtime.storage().writeToken(universe,pos)==0).count();
        require(runtime.storage().reserve(universe,positions,UniverseOptions.DEFAULTS),"each bounded proto batch fits the default disk budget");
        require(UniverseQuota.get(server).reserve(universe,positions,Long.MAX_VALUE),"controlled positions enter the real quota ledger");
        require(runtime.storage().reserved()==beforeReserved+additional*UniverseStorage.CHUNK_PEAK,
            "new proto peaks remain reserved before write completion, measured against this batch's current ledger");
        CompoundTag template=template(level);
        for(int i=0;i<BATCH;i++)write(level,position(index*BATCH+i),template);
        return settledWrites(level).thenComposeAsync(ignored->{
            require(positions.stream().noneMatch(pos->UniverseQuota.get(server).completed(universe,pos)),"proto future completion never marks any position FULL");
            var first=position(index*BATCH);
            return level.getChunkSource().chunkMap.read(first).thenComposeAsync(encoded->{
                require(encoded.isPresent()&&ChunkStatus.byName(encoded.orElseThrow().getString("Status"))==ChunkStatus.STRUCTURE_STARTS,
                    "real region IOWorker reads back the serialized proto status");
                return freshSample(server,runtime.storage(),baseline);
            },server);
        },server).thenRun(()->{
            require(positions.stream().allMatch(pos->runtime.storage().writeToken(universe,pos)==0),
                "every confirmed proto peak in this batch was released by its explicit fresh sample");
            System.out.println("UNIVERSE_DISK_PROTO_BATCH_RELEASED batch="+index+" count="+BATCH);
        });
    }
    private static CompoundTag template(ServerLevel level) {
        var proto=new ProtoChunk(position(0),UpgradeData.EMPTY,level,
            level.registryAccess().registryOrThrow(Registries.BIOME),null);
        proto.setStatus(ChunkStatus.STRUCTURE_STARTS);
        return ChunkSerializer.write(level,proto);
    }
    private static void write(ServerLevel level,ChunkPos pos,CompoundTag template) {
        CompoundTag data=template.copy();data.putInt("xPos",pos.x);data.putInt("zPos",pos.z);
        // This exact ChunkStorage.write executes the release JAR's actual save Mixin.
        level.getChunkSource().chunkMap.write(pos,data);
    }
    private static CompletableFuture<Void> settledWrites(ServerLevel level) {
        try {
            var worker=(IOWorker)WORKER.get(level.getChunkSource().chunkMap);
            // Physical store completion and game-thread accounting are distinct futures.
            // Await both explicitly before capturing the filesystem sample's write boundary.
            return worker.synchronize(true).thenComposeAsync(ignored->UniverseRuntime.get(level.getServer()).storage()
                .writesComplete(WorldMountAdapter.id(level)),level.getServer());
        }catch(IllegalAccessException failure){return CompletableFuture.failedFuture(failure);}
    }
    private static CompletableFuture<Void> freshSample(MinecraftServer server,UniverseStorage storage,long maximumReserved) {
        // Called after writesComplete: its boundary now includes every accounted write in
        // this batch, rather than inferring freshness from a wall-clock timestamp/poll.
        return storage.sample(server).thenRun(()->require(storage.ready()&&storage.reserved()<=maximumReserved,
            "Fresh disk sample did not release confirmed proto writes: reserved="+storage.reserved()+" expected<="+maximumReserved));
    }
    private static ChunkPos position(int index){return new ChunkPos(10000+(index%64),10000+(index/64));}
    private static boolean reserve(ServerLevel level,Collection<ChunkPos> positions,int radius) {
        try{return (boolean)RESERVE.invoke(null,level,positions,radius);}
        catch(ReflectiveOperationException failure){throw new RuntimeException(failure);}
    }
    private static Method reserveMethod() {
        try {var method=UniverseRuntime.class.getDeclaredMethod("reserveChunks",ServerLevel.class,Collection.class,int.class);method.setAccessible(true);return method;}
        catch(ReflectiveOperationException failure){throw new ExceptionInInitializerError(failure);}
    }
    private static Field workerField() {
        try {var field=Arrays.stream(ChunkStorage.class.getDeclaredFields()).filter(candidate->candidate.getType()==IOWorker.class).findFirst().orElseThrow();field.setAccessible(true);return field;}
        catch(RuntimeException failure){throw new ExceptionInInitializerError(failure);}
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
