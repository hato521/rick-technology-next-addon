package cn.zzydd.ricktechnology.addon.parallel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import com.mojang.datafixers.util.Either;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** Narrow ownership bridge for the shared ChunkStorage write callback. */
public interface ParallelChunkOwner {
    ServerLevel rtaddon$chunkLevel();
    Executor rtaddon$chunkExecutor();
    int rtaddon$saveReadyChunks(int maximum);
    java.util.concurrent.CompletableFuture<net.minecraft.world.level.chunk.ChunkAccess>
        rtaddon$frozenTerrain(net.minecraft.world.level.ChunkPos position);
    ChunkHolder.ChunkLoadingFailure rtaddon$fullFailure(ChunkPos position);
    boolean rtaddon$hasChunkHolder(long position);
    /** Linked: ParallelLocate. Observe scheduled work; never schedule or join here. */
    static ChunkHolder.ChunkLoadingFailure completedFailure(
            CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>> future) {
        if (future == ChunkHolder.UNLOADED_CHUNK_FUTURE) return null; // Ticket has not propagated yet.
        var result = future.getNow(null);
        return result == null ? null : result.right().orElse(null);
    }
    static void checkFullFailure(ServerLevel level, ChunkPos position) {
        var failure = ((ParallelChunkOwner) level.getChunkSource().chunkMap).rtaddon$fullFailure(position);
        if (failure instanceof ParallelChunkUnavailable unavailable) throw unavailable;
        if (failure instanceof ParallelChunkDenied denied)
            throw ParallelChunkUnavailable.rejected(level, position, denied.reason());
        if (failure != null)
            throw new ParallelChunkUnavailable(level, position, new IllegalStateException(failure.toString()));
    }
    interface Tickets { void rtaddon$flushTickets(); }
}
