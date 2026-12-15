package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.config.MirrorCaptureOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.Util;

/** Captures source state, never source tickets. Live chunks are serialized on the server thread;
 * unloaded reads pass through the source IOWorker, including its pending writes.
 * Persisted frozen records survive unloading; original source NBT is never reduced in place.
 */
public final class MirrorSourceCapture {
    public static final int INITIAL_COUNT=1;
    private static final int LEGACY_INITIAL_COUNT=128;
    private static final Executor IO=Util.ioPool();
    private final ServerLevel source;
    private final Path directory;
    private final MirrorCaptureOptions limits;
    private final MirrorCaptureQueue<Optional<CompoundTag>> queue;
    private final Map<Long,CompletableFuture<Optional<CompoundTag>>> pending=new java.util.concurrent.ConcurrentHashMap<>();
    private Set<Long> initialPositions;
    private boolean freezing;
    private volatile SnapshotMetrics metrics;
    /** Linked: ParallelEndService coordinates central terrain and allowed-entity snapshots.
     * The optional hook runs in the same server turn as the terrain read, never on the I/O executor. */
    public interface SnapshotHook {
        default CompletableFuture<Optional<CompoundTag>> frozen(ChunkPos pos) { return null; }
        CompletableFuture<Void> captured(ChunkPos pos,CompletableFuture<Optional<CompoundTag>> terrain,
            java.util.function.Function<ChunkPos,CompletableFuture<Optional<CompoundTag>>> lookup);
    }
    private SnapshotHook hook;
    public void snapshotHook(SnapshotHook value) {
        WorldMountAdapter.requireServerThread(source.getServer());
        if(hook!=null||freezing||!pending.isEmpty())throw new IllegalStateException("Snapshot hook must be installed before capture");
        hook=Objects.requireNonNull(value);
    }
    public record SnapshotMetrics(long freezeMicros,long estimatedBytes,long storedBytes,long totalMillis) {}
    private static final class SnapshotWork {
        final long started=System.nanoTime();
        final AtomicLong bytes=new AtomicLong(),stored=new AtomicLong();
    }
    public MirrorSourceCapture(ServerLevel source,Path universeRoot) {
        this(source,universeRoot,AddonConfig.universe().capture());
    }
    public MirrorSourceCapture(ServerLevel source,Path universeRoot,MirrorCaptureOptions limits) {
        this.source=source;this.directory=universeRoot.resolve("mirror-source");
        this.limits=limits;this.queue=new MirrorCaptureQueue<>(limits.concurrent(),limits.waiting());
    }
    public SnapshotMetrics metrics(){return metrics;}
    /** Freeze only the entry chunk. Native portal/terrain dependencies request other chunks
     * on demand through this same capture pipeline, without additional source load tickets. */
    public static List<ChunkPos> initialChunks(ChunkPos center) {
        return List.of(center);
    }
    /** All live chunks freeze in this one server-thread call. Disk reads are submitted in that
     * same barrier; later source saves queue after those reads. No world ticking waits for disk. */
    public CompletableFuture<Void> freezeInitial(ChunkPos center) {
        WorldMountAdapter.requireServerThread(source.getServer());
        if(initialComplete())return CompletableFuture.completedFuture(null);
        // A partially persisted T0 cannot be completed using today's source state after a crash.
        // Keep the failed snapshot for diagnosis; this identity must not silently mix two times.
        try {
            Files.createDirectories(directory);
            Files.createFile(directory.resolve("initial.started"));
        } catch(IOException failure) {
            return CompletableFuture.failedFuture(new IOException("Initial mirror snapshot was interrupted or cannot start",failure));
        }
        freezing=true;
        SnapshotWork work=new SnapshotWork();
        long tick=source.getGameTime();
        List<ChunkPos> positions=initialChunks(center);
        List<CompletableFuture<Optional<CompoundTag>>> copies=new ArrayList<>();
        for(ChunkPos pos:positions) {
            if(System.nanoTime()-work.started>limits.snapshotMillis()*1_000_000L) {
                copies.add(CompletableFuture.failedFuture(new IOException("Initial mirror capture exceeded its time budget")));
                break;
            }
            try{copies.add(capture(pos,tick,work));}
            catch(RuntimeException failure){copies.add(CompletableFuture.failedFuture(failure));break;}
        }
        long freezeNanos=System.nanoTime()-work.started;
        if(freezeNanos>limits.snapshotMillis()*1_000_000L)
            copies.add(CompletableFuture.failedFuture(new IOException("Initial mirror capture exceeded its time budget")));
        return CompletableFuture.allOf(copies.toArray(CompletableFuture[]::new)).thenRunAsync(()->{
            CompoundTag header=new CompoundTag();header.putInt("Schema",1);header.putLong("Tick",tick);
            header.putLongArray("Chunks",positions.stream().mapToLong(ChunkPos::toLong).toArray());
            try { WorldMountAdapter.atomicWrite(directory.resolve("initial.dat"),header); }
            catch(IOException failure){throw new UncheckedIOException(failure);}
            metrics=new SnapshotMetrics(freezeNanos/1000,work.bytes.get(),work.stored.get(),(System.nanoTime()-work.started)/1_000_000);
            Diagnostics.info("MIRROR_INITIAL_FROZEN","chunks",INITIAL_COUNT,"freezeMicros",metrics.freezeMicros(),
                "estimatedBytes",metrics.estimatedBytes(),"storedBytes",metrics.storedBytes(),"totalMillis",metrics.totalMillis());
        },IO).whenCompleteAsync((ignored,failure)->freezing=false,source.getServer());
    }
    /** Existing records are read, never recaptured. Concurrent requests share their first source choice. */
    public CompletableFuture<Optional<CompoundTag>> capture(ChunkPos pos) {
        return capture(pos,source.getServer());
    }
    public CompletableFuture<Optional<CompoundTag>> capture(ChunkPos pos,Executor chunkExecutor) {
        WorldMountAdapter.requireServerThread(source.getServer());
        return copyResult(queue.submit(pos.toLong(),chunkExecutor,()->capture(pos,source.getGameTime(),null)));
    }
    /** Recovery of an old pre-save claim may use only the original persisted snapshot. */
    public CompletableFuture<Optional<CompoundTag>> persisted(ChunkPos pos) {
        return CompletableFuture.supplyAsync(()->readRecord(record(pos),pos),IO);
    }
    private CompletableFuture<Optional<CompoundTag>> capture(ChunkPos pos,long tick,SnapshotWork work) {
        WorldMountAdapter.requireServerThread(source.getServer());
        var existing=pending.get(pos.toLong());if(existing!=null)return copyResult(existing);
        Path file=record(pos);
        CompletableFuture<Optional<CompoundTag>> operation;
        if(Files.isRegularFile(file))operation=CompletableFuture.supplyAsync(()->account(readRecord(file,pos),work),IO);
        else {
            try {
                if(isFrozenPosition(pos))return CompletableFuture.failedFuture(new IOException("Missing initial source record "+pos));
                if(!freezing&&initialPositions==null&&Files.exists(directory.resolve("initial.started"))&&!initialComplete())
                    return CompletableFuture.failedFuture(new IOException("Initial mirror snapshot is incomplete"));
            } catch(UncheckedIOException failure) { return CompletableFuture.failedFuture(failure.getCause()); }
            CompletableFuture<Optional<CompoundTag>> chosen=hook==null?null:hook.frozen(pos);
            if(chosen==null) {
                LevelChunk live=source.getChunkSource().getChunkNow(pos.x,pos.z);
                // ChunkSerializer may reuse heightmap long arrays; freeze them before the next
                // source tick, not later on the disk executor.
                chosen=live!=null?CompletableFuture.completedFuture(Optional.of(ChunkSerializer.write(source,live).copy())):
                    source.getChunkSource().chunkMap.read(pos).thenApply(value->value.map(CompoundTag::copy));
            }
            CompletableFuture<Optional<CompoundTag>> frozen=chosen.thenApply(value->account(value,work));
            CompletableFuture<Void> extras=hook==null?CompletableFuture.completedFuture(null):
                hook.captured(pos,copyResult(frozen),this::capture);
            operation=frozen.thenApplyAsync(value->{
                Optional<CompoundTag> complete=value.filter(tag->ChunkStatus.byName(tag.getString("Status"))==ChunkStatus.FULL);
                CompoundTag record=new CompoundTag();record.putInt("Schema",1);record.putLong("Chunk",pos.toLong());
                record.putLong("Tick",tick);record.putBoolean("Present",complete.isPresent());
                complete.ifPresent(tag->record.put("Data",tag));
                try {
                    Files.createDirectories(directory);WorldMountAdapter.atomicWrite(file,record);
                    if(work!=null)work.stored.addAndGet(Files.size(file));
                }
                catch(IOException failure){throw new UncheckedIOException(failure);}
                return complete;
            },IO).thenCombine(extras,(value,ignored)->value);
        }
        pending.put(pos.toLong(),operation);
        // Cleanup retains no world state and need not wait for a server tick during synchronous loading.
        operation.whenComplete((value,error)->pending.remove(pos.toLong(),operation));
        return copyResult(operation);
    }
    private Optional<CompoundTag> account(Optional<CompoundTag> value,SnapshotWork work) {
        Optional<CompoundTag> complete=value.filter(tag->ChunkStatus.byName(tag.getString("Status"))==ChunkStatus.FULL);
        if(complete.isEmpty())return complete;
        long bytes=complete.get().sizeInBytes();
        if(bytes>limits.chunkBytes())throw new IllegalStateException("Mirror chunk exceeds its NBT work budget");
        if(work!=null&&work.bytes.addAndGet(bytes)>limits.snapshotBytes())
            throw new IllegalStateException("Initial mirror snapshot exceeds its NBT work budget");
        return complete;
    }
    private static CompletableFuture<Optional<CompoundTag>> copyResult(CompletableFuture<Optional<CompoundTag>> result) {
        return result.thenApply(value->value.map(CompoundTag::copy));
    }
    private Optional<CompoundTag> readRecord(Path path,ChunkPos pos) {
        try {
            CompoundTag record=NbtIo.readCompressed(path.toFile());
            if(record==null||record.getInt("Schema")!=1||record.getLong("Chunk")!=pos.toLong()
                    ||!record.contains("Present",Tag.TAG_BYTE)||!record.contains("Tick",Tag.TAG_LONG))
                throw new IOException("Invalid source record "+pos);
            if(!record.getBoolean("Present"))return Optional.empty();
            if(!record.contains("Data",Tag.TAG_COMPOUND))throw new IOException("Missing frozen chunk "+pos);
            return Optional.of(record.getCompound("Data"));
        } catch(IOException failure){throw new UncheckedIOException(failure);}
    }
    private Path record(ChunkPos pos){return directory.resolve(pos.x+"."+pos.z+".dat");}
    public boolean initialComplete() {
        Path manifest=directory.resolve("initial.dat");if(!Files.isRegularFile(manifest))return false;
        try {
            CompoundTag header=NbtIo.readCompressed(manifest.toFile());
            int count=header==null?0:header.getLongArray("Chunks").length;
            if(header==null||header.getInt("Schema")!=1||(count!=INITIAL_COUNT&&count!=LEGACY_INITIAL_COUNT))
                throw new IOException("Invalid initial mirror manifest");
            Set<Long> positions=new HashSet<>();
            for(long key:header.getLongArray("Chunks")) {
                if(!positions.add(key)||!Files.isRegularFile(record(new ChunkPos(key))))
                    throw new IOException("Incomplete initial mirror snapshot: "+new ChunkPos(key));
            }
            initialPositions=Set.copyOf(positions);return true;
        } catch(IOException failure) { throw new UncheckedIOException(failure); }
    }
    private boolean isFrozenPosition(ChunkPos pos) {
        if(initialPositions==null&&!initialComplete())return false;
        return initialPositions.contains(pos.toLong());
    }
}
