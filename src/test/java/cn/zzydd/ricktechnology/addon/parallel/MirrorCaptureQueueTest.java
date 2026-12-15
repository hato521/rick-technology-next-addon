package cn.zzydd.ricktechnology.addon.parallel;

import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

public final class MirrorCaptureQueueTest {
    public static void main(String[] args) {
        var queue = new MirrorCaptureQueue<String>(1, 1);
        var callbacks = new ArrayDeque<Runnable>();
        var firstWork = new CompletableFuture<String>();
        var secondWork = new CompletableFuture<String>();
        var started = new AtomicInteger();
        var first = queue.submit(1, callbacks::add, () -> { started.incrementAndGet(); return firstWork; });
        var duplicate = queue.submit(1, callbacks::add, () -> { throw new AssertionError("Duplicate captured twice"); });
        var second = queue.submit(2, callbacks::add, () -> { started.incrementAndGet(); return secondWork; });
        var overflow = queue.submit(3, callbacks::add, () -> { throw new AssertionError("Overflow started"); });
        require(started.get() == 1 && !second.isDone(), "Only the admitted source may be captured");
        require(overflow.isCompletedExceptionally(), "A full queue rejects without allocating source data");
        firstWork.complete("first");
        while (!callbacks.isEmpty()) callbacks.remove().run();
        require(first.join().equals("first") && duplicate.join().equals("first"), "Duplicate shares its first choice");
        require(started.get() == 2, "Completion releases a slot on the chunk executor");
        secondWork.completeExceptionally(new IllegalStateException("disk failure"));
        while (!callbacks.isEmpty()) callbacks.remove().run();
        require(second.isCompletedExceptionally(), "Failure reaches the request");
        var retried = queue.submit(3, callbacks::add, () -> CompletableFuture.completedFuture("retry"));
        while (!callbacks.isEmpty()) callbacks.remove().run();
        require(retried.join().equals("retry"), "Failure releases queue capacity");
        var thrown = queue.submit(4, callbacks::add, () -> { throw new IllegalStateException("capture failure"); });
        while (!callbacks.isEmpty()) callbacks.remove().run();
        require(thrown.isCompletedExceptionally(), "Synchronous capture failure also settles");
        System.out.println("PASS mirror capture queue: bounded source work, deduplication, failure release and retry");
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
