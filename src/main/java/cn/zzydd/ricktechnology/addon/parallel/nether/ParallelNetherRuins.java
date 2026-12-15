package cn.zzydd.ricktechnology.addon.parallel.nether;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.parallel.ParallelRuinLoot;
import cn.zzydd.ricktechnology.addon.parallel.ParallelChunkState;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import cn.zzydd.ricktechnology.addon.parallel.UniverseDimension;
import cn.zzydd.ricktechnology.addon.parallel.structure.ParallelStructures;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;

/** Integration seam for MirrorChunkPipeline / ParallelChunkRules. Preparation must finish
 * BEFORE the FULL initialization barrier; it does not request chunks itself. The supplied
 * source must return frozen mirrored or final generated PRE-publication terrain, never a
 * blocking Level.getChunk or an already modified player chunk. It may generate only targets,
 * never source chunks. The owning pipeline retains its admission/ticket/failure policy. */
public final class ParallelNetherRuins {
    public static final String SLICE_DONE="nether_ruin_slice";
    private static final Map<ServerLevel,Map<Long,CompletableFuture<NetherRuinSurvey.Decision>>> PENDING=new IdentityHashMap<>();
    private ParallelNetherRuins(){}
    public static boolean busy(ServerLevel level){var jobs=PENDING.get(level);return jobs!=null&&!jobs.isEmpty();}
    public static void detach(ServerLevel level){
        var jobs=PENDING.remove(level);
        if(jobs!=null)jobs.values().forEach(future->future.completeExceptionally(new IllegalStateException("Nether ruin world detached")));
    }
    public static CompletableFuture<NetherRuinSurvey.Decision> prepare(ServerLevel level,UniverseCatalog.Entry entry,ChunkPos chunk,
            Function<ChunkPos,CompletableFuture<ChunkAccess>> frozenTerrain,Executor serverExecutor){
        requireOwner(level,entry);
        var candidate=NetherRuinPlanner.forChunk(entry,chunk);
        if(candidate==null)return CompletableFuture.completedFuture(null);
        var ledger=NetherRuinLedger.get(level);var survey=ledger.survey(candidate);
        if(survey.ready())return CompletableFuture.completedFuture(survey.decision());
        long key=ChunkPos.asLong(candidate.regionX(),candidate.regionZ());
        var jobs=PENDING.computeIfAbsent(level,ignored->new HashMap<>());
        var active=jobs.get(key);if(active!=null)return active;
        var result=new CompletableFuture<NetherRuinSurvey.Decision>();jobs.put(key,result);
        CompletableFuture<Void> chain=CompletableFuture.completedFuture(null);
        // Bounded sequential capture: one immutable chunk sample at a time, at most 49.
        for(var at:candidate.chunks())if(!survey.sampled(at))chain=chain.thenComposeAsync(ignored->{
            requireOwner(level,entry);
            if(result.isDone())return CompletableFuture.failedFuture(new IllegalStateException("Ruin preparation cancelled"));
            if(survey.ready())return CompletableFuture.completedFuture(null);
            return frozenTerrain.apply(at).thenAcceptAsync(terrain->{
                requireOwner(level,entry);
                if(result.isDone())throw new IllegalStateException("Ruin preparation cancelled");
                if(terrain==null||!terrain.getPos().equals(at))throw new IllegalStateException("Missing/wrong frozen ruin chunk "+at);
                // ParallelChunkState unwraps an ImposterProtoChunk without touching the level.
                var state=ParallelChunkState.state(terrain);
                if(state.getBoolean("complete")){
                    if(state.contains(SLICE_DONE)){
                        var proof=state.getCompound(SLICE_DONE);
                        if(proof.getLong("seed")!=candidate.seed()||!proof.getString("kind").equals(candidate.kind().id().toString()))
                            throw new IllegalStateException("Saved Nether slice identity mismatch "+at);
                        survey.committed(at,proof.getInt("floor"));ledger.setDirty();
                    }else if(survey.submit(at,new java.util.BitSet()))ledger.setDirty(); // Never retrofit old completed chunks.
                }else if(survey.submit(at,NetherRuinPlanner.sample(candidate,terrain)))ledger.setDirty();
            },serverExecutor);
        },serverExecutor);
        chain.whenCompleteAsync((ignored,error)->{
            jobs.remove(key,result);if(jobs.isEmpty())PENDING.remove(level,jobs);
            if(error!=null){result.completeExceptionally(error);return;}
            var decision=survey.decision();
            Diagnostics.debug("PARALLEL_NETHER_RUIN_SURVEY","kind",candidate.kind(),"anchor",candidate.anchor(),
                "chunks",candidate.chunks().size(),"accepted",decision.accepted(),"floor",decision.floorY());
            result.complete(decision);
        },serverExecutor);
        return result;
    }
    /** Synchronous lookup only AFTER prepare's future has completed; missing preflight is an
     * integration error, not permission to skip one slice and leave half of a building. */
    public static NetherRuinSurvey.Decision prepared(ServerLevel level,UniverseCatalog.Entry entry,ChunkPos chunk){
        requireOwner(level,entry);var site=NetherRuinPlanner.forChunk(entry,chunk);
        if(site==null)return null;
        var survey=NetherRuinLedger.get(level).existing(site);
        if(survey==null||!survey.ready())throw new IllegalStateException("Nether ruin preflight must finish before FULL: "+chunk);
        return survey.decision();
    }
    /** The parent initializes ordinary resource policy first, then invokes this only for new
     * Nether chunks, before setting its complete flag. Chunk state and inventory save together. */
    public static int commit(LevelChunk chunk,UniverseCatalog.Entry entry,CompoundTag state,
            NetherRuinSurvey.Decision decision,double rareChance){
        if(!(chunk.getLevel() instanceof ServerLevel level))throw new IllegalStateException("Server chunk required");
        requireOwner(level,entry);
        if(state.getBoolean("complete")||state.contains(SLICE_DONE)||decision==null||!decision.accepted())return 0;
        var site=decision.site();
        if(!site.equals(NetherRuinPlanner.forChunk(entry,chunk.getPos())))
            throw new IllegalArgumentException("Wrong Nether ruin decision for chunk");
        var slice=NetherRuinBlueprint.slice(site,decision.floorY(),chunk.getPos());
        var light=level.getChunkSource().getLightEngine();
        for(var change:slice.blocks()){
            var pos=change.pos();var before=chunk.getBlockState(pos);var after=change.state();
            if(before.equals(after))continue;
            // The whole-footprint survey excluded inventories; encountering one here means
            // the caller passed mutable/post-publication terrain and must discard the target.
            if(before.hasBlockEntity())throw new IllegalStateException("Ruin preflight terrain changed: "+pos);
            var section=chunk.getSection(chunk.getSectionIndex(pos.getY()));boolean wasEmpty=section.hasOnlyAir();
            section.setBlockState(pos.getX()&15,pos.getY()&15,pos.getZ()&15,after);
            for(var height:chunk.getHeightmaps())height.getValue().update(pos.getX()&15,pos.getY(),pos.getZ()&15,after);
            if(wasEmpty!=section.hasOnlyAir())light.updateSectionStatus(SectionPos.of(pos),section.hasOnlyAir());
            light.checkBlock(pos);
            level.onBlockStateChange(pos,before,after); // native local POI bookkeeping, no chunk request
        }
        for(var supply:slice.supplies()){
            var container=new BarrelBlockEntity(supply.pos(),chunk.getBlockState(supply.pos()));
            ParallelRuinLoot.prepareNether(container,supply.seed(),site.kind().profile(),site.seed(),supply.ordinal(),site.scrapContainer());
            ParallelRuinLoot.materialize(container,rareChance);
            chunk.setBlockEntity(container);
        }
        ParallelStructures.commitNether(chunk,site,decision.floorY());
        var mark=new CompoundTag();mark.putLong("seed",site.seed());mark.putInt("floor",decision.floorY());
        mark.putString("kind",site.kind().id().toString());state.put(SLICE_DONE,mark);chunk.setUnsaved(true);
        Diagnostics.debug("PARALLEL_NETHER_RUIN_SLICE","kind",site.kind(),"chunk",chunk.getPos(),"blocks",slice.blocks().size(),
            "containers",slice.supplies().size());
        return slice.blocks().size();
    }
    private static void requireOwner(ServerLevel level,UniverseCatalog.Entry entry){
        if(!level.getServer().isSameThread()||!level.dimension().location().equals(entry.dimension(UniverseDimension.NETHER)))
            throw new IllegalStateException("Nether ruin access requires its owning server-thread dimension");
    }
}
