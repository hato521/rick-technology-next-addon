package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import com.mojang.datafixers.util.Either;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ChunkStatus;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BiPredicate;

/** The only source-choice and pre-publication boundary. Runtime owns admission and lifecycle;
 * this class never loads source chunks and never creates an unregistered universe.
 */
public final class MirrorChunkPipeline {
    private static final net.minecraft.server.level.TicketType<ChunkPos> NETHER_SURVEY=
        net.minecraft.server.level.TicketType.create("rtaddon_nether_survey",Comparator.comparingLong(ChunkPos::toLong));
    private static final Map<ServerLevel,Context> WORLDS=new IdentityHashMap<>();
    private static final class Context {
        final UniverseCatalog.Entry entry;final UniverseOptions options;final Path materialized;
        final MirrorSourceCapture capture;final BiPredicate<ChunkPos,Integer> admission;
        final Map<Long,Integer> admittedRadii=new HashMap<>();
        int pending;
        CompletableFuture<Void> diskRefresh;
        Context(UniverseCatalog.Entry entry,UniverseOptions options,Path root,MirrorSourceCapture capture,BiPredicate<ChunkPos,Integer> admission){
            this.entry=entry;this.options=options;this.materialized=root.resolve("materialized");this.capture=capture;this.admission=admission;
        }
    }
    private MirrorChunkPipeline(){}
    public static void attach(ServerLevel level,UniverseCatalog.Entry entry,UniverseOptions options,Path root,
            MirrorSourceCapture capture,BiPredicate<ChunkPos,Integer> admission)throws IOException {
        WorldMountAdapter.requireServerThread(level.getServer());
        if(!WorldMountAdapter.owns(level)||!level.dimension().location().equals(entry.dimension(UniverseDimension.of(level))))throw new IllegalArgumentException("Unowned target world");
        if((entry.kind()==UniverseCatalog.Kind.MIRROR)!=(capture!=null))throw new IllegalArgumentException("Mirror source mismatch");
        if(capture!=null&&!capture.initialComplete())throw new IOException("Initial mirror snapshot is incomplete");
        Context context=new Context(entry,options,root,capture,admission);Files.createDirectories(context.materialized);
        if(WORLDS.putIfAbsent(level,context)!=null)throw new IllegalStateException("Pipeline already attached");
        cn.zzydd.ricktechnology.addon.parallel.terrain.OceanStructureDensity.attach(level,entry);
    }
    public static UniverseCatalog.Entry entry(ServerLevel level){Context context=WORLDS.get(level);return context==null?null:context.entry;}
    public static boolean attached(ServerLevel level){return WORLDS.containsKey(level);}
    /** A retired unused dependency must be reserved again before a later generation pass. */
    public static void forgetAdmissionGeometry(ServerLevel level){
        Context context=WORLDS.get(level);if(context!=null)context.admittedRadii.clear();
    }
    public static CompletableFuture<Void> refreshAdmission(ServerLevel level,Executor executor) {
        Context context=WORLDS.get(level);if(context==null)return CompletableFuture.completedFuture(null);
        if(context.diskRefresh!=null&&!context.diskRefresh.isDone())return context.diskRefresh;
        context.pending++;
        context.diskRefresh=UniverseRuntime.refreshDiskAdmission(level,executor).whenCompleteAsync((ignored,failure)->context.pending--,executor);
        return context.diskRefresh;
    }
    public static boolean busy(ServerLevel level){Context context=WORLDS.get(level);return context!=null&&
        (context.pending>0||ParallelChunkPreparation.busy(level));}
    public static void detach(ServerLevel level){
        WORLDS.remove(level);ParallelRecovery.detach(level);
        cn.zzydd.ricktechnology.addon.parallel.terrain.OceanStructureDensity.detach(level);
        ParallelChunkPreparation.detach(level);
        cn.zzydd.ricktechnology.addon.parallel.nether.ParallelNetherRuins.detach(level);
    }
    public static CompletableFuture<ChunkAccess> prepareFull(ServerLevel level,ChunkAccess parent,Executor executor) {
        Context context=WORLDS.get(level);
        return context==null?CompletableFuture.completedFuture(parent):
            ParallelChunkPreparation.prepare(level,parent,context.entry,context.options,executor);
    }
    /** Whole-footprint survey precedes every first FULL conversion, including mirrored FULL NBT.
     * The loader requests only the target FULL parent through native holders; no blocking getChunk/Future wait. */
    public static CompletableFuture<Void> beforeFull(ServerLevel level,ChunkAccess parent,Executor executor) {
        Context context=WORLDS.get(level);
        if(context==null||UniverseDimension.of(level)!=UniverseDimension.NETHER
                ||ParallelChunkState.state(parent).getBoolean("complete"))return CompletableFuture.completedFuture(null);
        Set<ChunkPos> held=new LinkedHashSet<>();
        context.pending++;
        CompletableFuture<?> prepared;
        try {
            prepared=cn.zzydd.ricktechnology.addon.parallel.nether.ParallelNetherRuins.prepare(level,context.entry,parent.getPos(),pos->{
                // Survey dependencies need the same bounded pressure-save retry as normal
                // chunk scheduling. Otherwise an estimate shortage leaves FULL permanently denied.
                CompletableFuture<Void> admitted=context.admission.test(pos,ChunkStatus.maxDistance())
                    ?CompletableFuture.completedFuture(null):refreshAdmission(level,executor).thenRunAsync(()->{
                        if(!context.admission.test(pos,ChunkStatus.maxDistance()))
                            throw ParallelChunkUnavailable.rejected(level,pos,UniverseRuntime.admissionFailure(level));
                    },executor);
                return admitted.thenComposeAsync(ignored->{
                    level.getChunkSource().addRegionTicket(NETHER_SURVEY,pos,0,pos);held.add(pos);
                    return ((ParallelChunkOwner)level.getChunkSource().chunkMap).rtaddon$frozenTerrain(pos);
                },executor);
            },executor);
        }catch(Throwable failure){prepared=CompletableFuture.failedFuture(failure);}
        return prepared.handleAsync((ignored,failure)->{
            for(ChunkPos pos:held)level.getChunkSource().removeRegionTicket(NETHER_SURVEY,pos,0,pos);
            context.pending--;
            if(failure!=null)throw ParallelRecovery.fail(level,parent.getPos(),failure);
            return (Void)null;
        },executor);
    }
    /** Reserve the native status dependency radius before schedule recursively requests any parents. */
    public static boolean admit(ServerLevel level,ChunkPos pos,ChunkStatus status) {
        Context context=WORLDS.get(level);if(context==null)return true;
        int radius=Math.max(0,ChunkStatus.maxDistance()-ChunkStatus.getDistance(status));
        // The dependency geometry is cached, but a successful proto write may have released
        // this chunk's old peak after a fresh disk sample. Renew it before further generation.
        if(context.admittedRadii.getOrDefault(pos.toLong(),-1)>=radius)return context.admission.test(pos,0);
        if(!context.admission.test(pos,radius))return false;
        context.admittedRadii.put(pos.toLong(),radius);return true;
    }
    public static CompletableFuture<Optional<CompoundTag>> read(ServerLevel level,ChunkPos pos,
            CompletableFuture<Optional<CompoundTag>> targetRead,Executor chunkExecutor) {
        Context context=WORLDS.get(level);if(context==null)return targetRead;
        context.pending++;
        var result=targetRead.thenComposeAsync(existing->{
            if(existing.isPresent())return CompletableFuture.completedFuture(existing.map(MirrorChunkPipeline::retainExisting));
            if(Files.exists(marker(context,pos)))return readClaimed(level,context,pos,chunkExecutor);
            CompletableFuture<Void> admitted=context.admission.test(pos,0)?CompletableFuture.completedFuture(null)
                :refreshAdmission(level,chunkExecutor).thenRunAsync(()->{
                    if(!context.admission.test(pos,0))throw ParallelChunkUnavailable.rejected(level,pos,
                        UniverseRuntime.admissionFailure(level));
                },chunkExecutor);
            return admitted.thenComposeAsync(ignored->{
                if(context.capture==null)return CompletableFuture.completedFuture(Optional.<CompoundTag>empty());
                return context.capture.capture(pos,chunkExecutor).thenApplyAsync(source->source.map(tag->prepareSource(tag,pos)),chunkExecutor);
            },chunkExecutor);
        },chunkExecutor);
        // Vanilla synchronous chunk requests pump this executor, not MinecraftServer's task queue.
        // Keep all source-world access on the server thread without depending on a later server tick.
        return result.handleAsync((value,failure)->{
            context.pending--;
            if(failure!=null)throw ParallelRecovery.fail(level,pos,failure);
            return value;
        },chunkExecutor);
    }
    private static CompletableFuture<Optional<CompoundTag>> readClaimed(ServerLevel level,Context context,
            ChunkPos pos,Executor executor) {
        // readChunk's original read may predate an in-flight save. Recheck the same native
        // IOWorker (including its queued writes), never infer disk loss from an old empty read.
        return level.getChunkSource().chunkMap.read(pos).thenComposeAsync(stored->{
            if(stored.isPresent())return CompletableFuture.completedFuture(stored.map(MirrorChunkPipeline::retainExisting));
            try {
                if(Files.size(marker(context,pos))>0||UniverseQuota.get(level.getServer()).completed(context.entry.id(),UniverseDimension.of(level),pos.toLong()))
                    return CompletableFuture.failedFuture(new IOException("Saved target chunk is missing "+pos));
            } catch(IOException failure){return CompletableFuture.failedFuture(failure);}
            // 1.5.0's empty claim was written BEFORE initialization/publication/region save.
            // Recover only from its immutable snapshot, using the same deterministic rules.
            Diagnostics.warn("PARALLEL_UNSAVED_CHUNK_RECOVERY","universe",context.entry.id(),"chunk",pos);
            if(context.capture==null)return CompletableFuture.completedFuture(Optional.empty());
            return context.capture.persisted(pos).thenApplyAsync(source->source.map(tag->prepareSource(tag,pos)),executor);
        },executor);
    }
    private static CompoundTag retainExisting(CompoundTag encoded) {
        if(encoded.getCompound(ParallelChunkState.TAG).getBoolean("complete")
                ||ChunkStatus.byName(encoded.getString("Status"))!=ChunkStatus.FULL)return encoded;
        // No provenance means an older completed target, never permission to reduce player stock.
        CompoundTag state=new CompoundTag();state.putBoolean("complete",true);state.putBoolean("skipped",true);
        state.putString("reason","unknown_existing_chunk");encoded.put(ParallelChunkState.TAG,state);
        return encoded;
    }
    private static CompoundTag prepareSource(CompoundTag source,ChunkPos pos) {
        if(source.getInt("xPos")!=pos.x||source.getInt("zPos")!=pos.z)throw new IllegalStateException("Source chunk coordinates mismatch "+pos);
        // Same registry/generator as the source: let native block-entity loading restore mod data.
        // Preserve chunk and machine capabilities; unknown data is not evidence of incompatibility.
        // Existing entities use separate region files and are not cloned by this terrain snapshot.
        source.remove("entities");source.remove("Entities");
        CompoundTag state=new CompoundTag();state.putBoolean("mirrored",true);source.put(ParallelChunkState.TAG,state);
        return source;
    }
    public static void initialize(LevelChunk chunk) {
        if(ParallelChunkPreparation.restoring(chunk))return;
        if(!(chunk.getLevel() instanceof ServerLevel level))return;
        Context context=WORLDS.get(level);if(context==null)return;
        CompoundTag state=ParallelChunkState.state(chunk);
        try { cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndService.materialize(chunk); }
        catch(IOException failure){throw ParallelRecovery.fail(level,chunk.getPos(),failure);}
        // Completion belongs to the same serialized chunk as its contents. A separate disk
        // claim is written only AFTER IOWorker confirms a FULL region write, never here.
        if(state.getBoolean("complete"))return;
        try{ParallelChunkRules.initialize(chunk,context.entry,context.options,state.getBoolean("mirrored"),state);}
        catch(RuntimeException failure){throw ParallelRecovery.fail(level,chunk.getPos(),failure);}
        chunk.setUnsaved(true);
    }
    public static Path savedMarker(ServerLevel level,ChunkPos pos) {
        Context context=WORLDS.get(level);return context==null?null:marker(context,pos);
    }
    public static void saved(Path marker) {
        if(marker==null)return;
        try{if(!Files.exists(marker)||Files.size(marker)==0)Files.writeString(marker,"saved\n");}
        catch(IOException failure){Diagnostics.error("PARALLEL_SAVE_MARKER_FAILED",failure,"path",marker);}
    }
    public static Either<ChunkAccess,ChunkHolder.ChunkLoadingFailure> failure(ServerLevel level,ChunkPos pos,Throwable failure) {
        var typed=ParallelChunkUnavailable.find(failure,level);
        if(typed!=null&&typed.expected())return denied(pos,typed.rejection());
        Throwable cause=failure;
        while((cause instanceof java.util.concurrent.CompletionException||cause instanceof java.util.concurrent.ExecutionException)
                &&cause.getCause()!=null)cause=cause.getCause();
        return Either.right(ParallelRecovery.fail(level,pos,cause));
    }
    public static Either<ChunkAccess,ChunkHolder.ChunkLoadingFailure> denied(ChunkPos pos,String reason) {
        return Either.right(new ParallelChunkDenied(pos,reason));
    }
    /** Keep the native chunk futures in their Either contract. In particular, a refused universe
     * must not leave an exceptional future for MinecraftServer's idle chunk-task polling to observe. */
    public static CompletableFuture<Either<ChunkAccess,ChunkHolder.ChunkLoadingFailure>> scheduled(
            ServerLevel level,ChunkPos pos,CompletableFuture<Either<ChunkAccess,ChunkHolder.ChunkLoadingFailure>> future,
            Executor executor) {
        return future.handleAsync((value,error)->{
            if(error==null)return value;
            if(ParallelChunkUnavailable.find(error,level)!=null)return failure(level,pos,error);
            // Not an addon-generated failure: do not disguise other bugs as ordinary admission refusal.
            throw error instanceof java.util.concurrent.CompletionException wrapped?wrapped:
                new java.util.concurrent.CompletionException(error);
        },executor);
    }
    private static Path marker(Context context,ChunkPos pos){return context.materialized.resolve(pos.x+"."+pos.z);}
}
