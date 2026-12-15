package cn.zzydd.ricktechnology.addon.mixin;

import cn.zzydd.ricktechnology.addon.parallel.MirrorChunkPipeline;
import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import com.mojang.datafixers.util.Either;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.thread.BlockableEventLoop;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import cn.zzydd.ricktechnology.addon.parallel.ParallelChunkOwner;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=ChunkMap.class,remap=false)
public abstract class ParallelChunkMapMixin implements ParallelChunkOwner {
    @Shadow @Final private ServerLevel f_140133_;
    @Shadow @Final private BlockableEventLoop<Runnable> f_140135_;
    @Shadow protected abstract Iterable<ChunkHolder> m_140416_();
    @Shadow protected abstract ChunkHolder m_140174_(long position);
    @Shadow protected abstract ChunkHolder m_140327_(long position);
    @Shadow @Final private it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<ChunkHolder> f_140131_;
    @Shadow private boolean m_140258_(ChunkAccess chunk){throw new AssertionError("Mixin shadow");}
    public ServerLevel rtaddon$chunkLevel(){return f_140133_;}
    public java.util.concurrent.Executor rtaddon$chunkExecutor(){return f_140135_;}
    public boolean rtaddon$hasChunkHolder(long position) {
        return m_140174_(position)!=null||m_140327_(position)!=null||f_140131_.containsKey(position);
    }
    public ChunkHolder.ChunkLoadingFailure rtaddon$fullFailure(ChunkPos position) {
        ChunkHolder holder=m_140174_(position.toLong());
        return holder==null?null:ParallelChunkOwner.completedFailure(holder.getFutureIfPresent(ChunkStatus.FULL));
    }
    public CompletableFuture<ChunkAccess> rtaddon$frozenTerrain(ChunkPos position) {
        // Ticket propagation schedules work but never waits for terrain. The FULL parent
        // includes neighboring feature writes and lighting, yet is still below publication:
        // a whole-footprint survey cannot recursively wait for its own FULL conversion.
        ((ParallelChunkOwner.Tickets)f_140133_.getChunkSource()).rtaddon$flushTickets();
        ChunkHolder holder=m_140174_(position.toLong());
        if(holder==null)return CompletableFuture.failedFuture(new IllegalStateException("Missing admitted terrain holder "+position));
        return holder.getOrScheduleFuture(ChunkStatus.FULL.getParent(),(ChunkMap)(Object)this).thenApplyAsync(result->
            result.left().orElseThrow(()->new IllegalStateException("Unavailable terrain survey "+result.right())),f_140135_);
    }
    public int rtaddon$saveReadyChunks(int maximum) {
        var storage=cn.zzydd.ricktechnology.addon.parallel.UniverseRuntime.get(f_140133_.getServer()).storage();
        var id=WorldMountAdapter.id(f_140133_);int saved=0,attempted=0;
        for(ChunkHolder holder:m_140416_()) {
            if(attempted>=maximum)break;
            var ready=holder.getChunkToSave();if(ready.isCompletedExceptionally())continue;
            ChunkAccess chunk=ready.getNow(null);
            if(chunk==null||chunk.getStatus()==ChunkStatus.EMPTY
                    ||!storage.needsWrite(id,cn.zzydd.ricktechnology.addon.parallel.UniverseDimension.of(f_140133_),chunk.getPos().toLong()))continue;
            attempted++;
            // A clean persisted proto may be reserved again by a later dependency halo.
            // Confirm it with a real bounded save, rather than treating a read or a clean bit
            // as proof that its current reservation has reached physical storage.
            boolean clean=!chunk.isUnsaved();if(clean)chunk.setUnsaved(true);
            if(m_140258_(chunk))saved++;
            else if(clean)chunk.setUnsaved(false);
        }
        return saved;
    }
    @WrapMethod(method="m_140292_",remap=false)
    private CompletableFuture<Either<ChunkAccess,ChunkHolder.ChunkLoadingFailure>> rtaddon$admit(
            ChunkHolder holder,ChunkStatus status,
            Operation<CompletableFuture<Either<ChunkAccess,ChunkHolder.ChunkLoadingFailure>>> original) {
        if(!WorldMountAdapter.owns(f_140133_)||status==ChunkStatus.EMPTY)return original.call(holder,status);
        // Read the target first: a stored FULL chunk may be loaded even with no generation budget.
        // Await only on the chunk executor; vanilla synchronous requests pump this same executor.
        var scheduled=holder.getOrScheduleFuture(status.getParent(),(ChunkMap)(Object)this).thenComposeAsync(parent->{
            if(parent.right().isPresent())return CompletableFuture.completedFuture(parent);
            if(parent.left().orElseThrow().getStatus().isOrAfter(status)
                    ||MirrorChunkPipeline.admit(f_140133_,holder.getPos(),status))
                return rtaddon$prepared(holder,status,parent.left().orElseThrow(),original);
            return MirrorChunkPipeline.refreshAdmission(f_140133_,f_140135_).handleAsync((ignored,failure)->{
                if(failure!=null)return CompletableFuture.completedFuture(MirrorChunkPipeline.failure(f_140133_,holder.getPos(),failure));
                if(MirrorChunkPipeline.admit(f_140133_,holder.getPos(),status))
                    return rtaddon$prepared(holder,status,parent.left().orElseThrow(),original);
                return CompletableFuture.completedFuture(MirrorChunkPipeline.denied(holder.getPos(),
                    cn.zzydd.ricktechnology.addon.parallel.UniverseRuntime.admissionFailure(f_140133_)));
            },f_140135_).thenCompose(future->future);
        },f_140135_);
        return MirrorChunkPipeline.scheduled(f_140133_,holder.getPos(),scheduled,f_140135_);
    }
    private CompletableFuture<Either<ChunkAccess,ChunkHolder.ChunkLoadingFailure>> rtaddon$prepared(
            ChunkHolder holder,ChunkStatus status,ChunkAccess parent,
            Operation<CompletableFuture<Either<ChunkAccess,ChunkHolder.ChunkLoadingFailure>>> original) {
        if(status!=ChunkStatus.FULL)return original.call(holder,status);
        return MirrorChunkPipeline.beforeFull(f_140133_,parent,f_140135_)
            .thenComposeAsync(ignored->MirrorChunkPipeline.prepareFull(f_140133_,parent,f_140135_),f_140135_)
            .thenComposeAsync(prepared->{
                if(prepared instanceof net.minecraft.world.level.chunk.ImposterProtoChunk full)holder.replaceProtoChunk(full);
                return original.call(holder,status);
            },f_140135_);
    }
    @Inject(method="m_140258_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$noPartialSave(ChunkAccess chunk,CallbackInfoReturnable<Boolean> cir) {
        if(cn.zzydd.ricktechnology.addon.parallel.ParallelChunkPreparation.suppressSave(f_140133_,chunk.getPos()))
            cir.setReturnValue(false);
    }
    @Inject(method="m_214963_",at=@At("RETURN"),cancellable=true,remap=false)
    private void rtaddon$source(ChunkPos pos,CallbackInfoReturnable<CompletableFuture<Optional<CompoundTag>>> cir) {
        cir.setReturnValue(MirrorChunkPipeline.read(f_140133_,pos,cir.getReturnValue(),f_140135_));
    }
    @Inject(method="m_214901_",at=@At("HEAD"),cancellable=true,remap=false)
    private void rtaddon$readFailure(Throwable failure,ChunkPos pos,CallbackInfoReturnable<Either<ChunkAccess,ChunkHolder.ChunkLoadingFailure>> cir) {
        if(WorldMountAdapter.owns(f_140133_))cir.setReturnValue(MirrorChunkPipeline.failure(f_140133_,pos,failure));
    }
}
