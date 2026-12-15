package cn.zzydd.ricktechnology.addon.parallel;

import com.mojang.datafixers.util.Either;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;

/** Regression for beta5's UNIVERSE_NOT_AVAILABLE escaping as an exceptional chunk future. */
public final class ParallelChunkFailureTest {
    public static void main(String[] args) {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        completedLocateFailures();
        ChunkPos pos=new ChunkPos(23,-31);
        for(String reason:new String[]{"UNIVERSE_NOT_AVAILABLE","UNIVERSE_STOPPING","DISK_ADMISSION_DENIED"}) {
            var value=MirrorChunkPipeline.denied(pos,reason);
            assert value.left().isEmpty();
            Object denied=value.right().orElseThrow();
            assert denied instanceof ParallelChunkDenied&&!(denied instanceof Throwable);
            var unwind=ParallelChunkUnavailable.rejected(null,pos,reason);
            var failed=CompletableFuture.<Either<ChunkAccess,ChunkHolder.ChunkLoadingFailure>>failedFuture(
                new CompletionException(new CompletionException(unwind)));
            var recovered=MirrorChunkPipeline.scheduled(null,pos,failed,Runnable::run);
            assert recovered.isDone()&&!recovered.isCompletedExceptionally();
            assert recovered.join().right().orElseThrow() instanceof ParallelChunkDenied;
            assert ParallelRecovery.failure(null)==null&&!ParallelRecovery.recovering(null):
                "ordinary refusal must not poison the world recovery registry";
        }
        RuntimeException unrelated=new IllegalStateException("Unrelated generator failure");
        var untouched=MirrorChunkPipeline.scheduled(null,pos,
            CompletableFuture.failedFuture(unrelated),Runnable::run);
        assert untouched.isCompletedExceptionally();
        try {untouched.join();throw new AssertionError("Unrelated error was swallowed");}
        catch(CompletionException expected){assert expected.getCause()==unrelated;}
        var a=new IllegalStateException("cycle a");var b=new IllegalStateException("cycle b",a);a.initCause(b);
        assert ParallelChunkUnavailable.find(a,null)==null;
        System.out.println("PASS parallel refusal: ordinary Either.right, nested future normalization, no false world recovery, unrelated errors retained");
    }
    private static void completedLocateFailures() {
        var pending=new CompletableFuture<Either<ChunkAccess,ChunkHolder.ChunkLoadingFailure>>();
        assert ParallelChunkOwner.completedFailure(pending)==null&&!pending.isDone() : "Never wait for pending locate terrain";
        assert ParallelChunkOwner.completedFailure(ChunkHolder.UNLOADED_CHUNK_FUTURE)==null : "Unscheduled is not rejected";
        var denied=new ParallelChunkDenied(new ChunkPos(7,9),"DISK_LIMIT");
        pending.complete(Either.right(denied));
        assert ParallelChunkOwner.completedFailure(pending)==denied : "Observe a terminal locate refusal immediately";
        var error=new IllegalArgumentException("unrelated");
        var broken=CompletableFuture.<Either<ChunkAccess,ChunkHolder.ChunkLoadingFailure>>failedFuture(error);
        try { ParallelChunkOwner.completedFailure(broken);throw new AssertionError("Must not suppress unrelated errors"); }
        catch(CompletionException expected){assert expected.getCause()==error;}
    }
}
