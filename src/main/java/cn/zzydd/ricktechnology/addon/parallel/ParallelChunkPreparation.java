package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import cn.zzydd.ricktechnology.addon.parallel.terrain.MacroTerrain;
import cn.zzydd.ricktechnology.addon.parallel.terrain.MacroTerrainTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** Owns the unpublished FULL candidate from native post-load through batched edits and lighting.
 * Linked: ChunkMap FULL future, MirrorChunkPipeline and its runPostLoad hook. Every continuation
 * uses the native chunk executor (also pumped by native synchronous callers), never a worker world read.
 * Vanilla alone registers entities/tick containers and publishes after this future completes. */
public final class ParallelChunkPreparation {
    private static final Map<ServerLevel,Map<Long,CompletableFuture<ChunkAccess>>> JOBS=new IdentityHashMap<>();
    private static final Map<ServerLevel,Set<Long>> FAILED=new IdentityHashMap<>();
    private static final ThreadLocal<LevelChunk> POST_LOADING=new ThreadLocal<>();
    private ParallelChunkPreparation(){}
    public static boolean restoring(LevelChunk chunk){return POST_LOADING.get()==chunk;}
    public static boolean busy(ServerLevel level){var jobs=JOBS.get(level);return jobs!=null&&!jobs.isEmpty();}
    public static boolean suppressSave(ServerLevel level,ChunkPos position) {
        var jobs=JOBS.get(level);
        return jobs!=null&&jobs.containsKey(position.toLong())||FAILED.getOrDefault(level,Set.of()).contains(position.toLong());
    }
    public static CompletableFuture<ChunkAccess> prepare(ServerLevel level,ChunkAccess parent,
            UniverseCatalog.Entry entry,UniverseOptions options,Executor executor) {
        if(ParallelChunkState.state(parent).getBoolean("complete"))return CompletableFuture.completedFuture(parent);
        var jobs=JOBS.computeIfAbsent(level,ignored->new HashMap<>());
        long position=parent.getPos().toLong();
        var known=jobs.get(position);if(known!=null)return known;
        var result=new CompletableFuture<ChunkAccess>();jobs.put(position,result);
        try {
            LevelChunk chunk;
            if(parent instanceof ImposterProtoChunk wrapper)chunk=wrapper.getWrapped();
            else if(parent instanceof LevelChunk full)chunk=full;
            else {
                ProtoChunk proto=(ProtoChunk)parent;
                chunk=new LevelChunk(level,proto,loaded->level.addWorldGenChunkEntities(
                    EntityType.loadEntitiesRecursive(proto.getEntities(),level)));
                ParallelChunkState.copy(proto,chunk);
            }
            LevelChunk previous=POST_LOADING.get();POST_LOADING.set(chunk);
            try {chunk.runPostLoad();}
            finally {if(previous==null)POST_LOADING.remove();else POST_LOADING.set(previous);}
            var state=ParallelChunkState.state(chunk);
            var before=MacroTerrain.begin(chunk,entry,state,MacroTerrain.Phase.BEFORE_RUINS);
            steps(before,executor).thenComposeAsync(ignored->{
                ParallelChunkRules.resources(chunk,entry,options,state.getBoolean("mirrored"),state);
                // 前后两种地貌互斥。小遗迹永远处理一次，最后由唯一的写入任务提交照明。
                if (before != null) return light(before, executor);
                var flood = MacroTerrain.begin(chunk, entry, state, MacroTerrain.Phase.AFTER_RUINS);
                if (flood == null) return CompletableFuture.completedFuture(null);
                return steps(flood, executor).thenComposeAsync(ready -> light(flood, executor), executor);
            },executor).whenCompleteAsync((ignored,error)->{
                if(error!=null){failed(level,parent,result,error);return;}
                state.putBoolean("complete",true);chunk.setUnsaved(true);
                jobs.remove(position);if(jobs.isEmpty())JOBS.remove(level,jobs);
                result.complete(new ImposterProtoChunk(chunk,false));
            },executor);
        }catch(Throwable error){failed(level,parent,result,error);}
        return result;
    }
    private static CompletableFuture<Void> light(MacroTerrainTask task, Executor executor) {
        return task.submitLighting().thenRunAsync(task::finish, executor);
    }
    private static CompletableFuture<Void> steps(MacroTerrainTask task,Executor executor) {
        if (task == null) return CompletableFuture.completedFuture(null);
        var done=new CompletableFuture<Void>();
        class Slice implements Runnable {
            @Override public void run() {
                try {
                    task.stepData();
                    if(task.dataReady())done.complete(null);else executor.execute(this);
                }catch(Throwable failure){done.completeExceptionally(failure);}
            }
        }
        executor.execute(new Slice());
        return done;
    }
    private static void failed(ServerLevel level,ChunkAccess parent,CompletableFuture<ChunkAccess> result,Throwable error) {
        long position=parent.getPos().toLong();
        // Sections can be shared with the native proto. Keep failed data excluded from autosaves
        // until this world is closed; retry then reconstructs from immutable source/new generation.
        FAILED.computeIfAbsent(level,ignored->new HashSet<>()).add(position);
        var jobs=JOBS.get(level);if(jobs!=null){jobs.remove(position);if(jobs.isEmpty())JOBS.remove(level);}
        result.completeExceptionally(ParallelRecovery.fail(level,parent.getPos(),error));
    }
    public static void detach(ServerLevel level) {
        var jobs=JOBS.remove(level);
        if(jobs!=null)jobs.values().forEach(future->future.completeExceptionally(new IllegalStateException("World closed during preparation")));
        FAILED.remove(level);
    }
}
