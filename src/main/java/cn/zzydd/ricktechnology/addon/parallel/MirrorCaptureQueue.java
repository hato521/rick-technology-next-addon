package cn.zzydd.ricktechnology.addon.parallel;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/** Server-thread source capture admission; continuations use the target chunk executor. */
public final class MirrorCaptureQueue<T> {
    private final int activeLimit;
    private final int waitingLimit;
    private final Map<Long, Job<T>> jobs = new HashMap<>();
    private final ArrayDeque<Job<T>> waiting = new ArrayDeque<>();
    private int active;
    private record Job<T>(long key, Executor executor, Supplier<CompletableFuture<T>> capture,
                          CompletableFuture<T> result) {}

    public MirrorCaptureQueue(int activeLimit, int waitingLimit) {
        if (activeLimit < 1 || waitingLimit < 1) throw new IllegalArgumentException("Invalid capture capacity");
        this.activeLimit = activeLimit;
        this.waitingLimit = waitingLimit;
    }

    public CompletableFuture<T> submit(long key, Executor executor, Supplier<CompletableFuture<T>> capture) {
        Job<T> known = jobs.get(key);
        if (known != null) return known.result();
        if (active >= activeLimit && waiting.size() >= waitingLimit)
            return CompletableFuture.failedFuture(new IllegalStateException("MIRROR_CAPTURE_QUEUE_FULL"));
        Job<T> job = new Job<>(key, executor, capture, new CompletableFuture<>());
        jobs.put(key, job);
        if (active < activeLimit) start(job);
        else waiting.add(job);
        return job.result();
    }

    private void start(Job<T> job) {
        active++;
        CompletableFuture<T> capture;
        try { capture = job.capture().get(); }
        catch (RuntimeException failure) { capture = CompletableFuture.failedFuture(failure); }
        capture.whenCompleteAsync((value, failure) -> finish(job, value, failure), job.executor());
    }

    private void finish(Job<T> job, T value, Throwable failure) {
        active--;
        jobs.remove(job.key(), job);
        // Admit the oldest waiting request before consumers can submit more work.
        Job<T> next = waiting.poll();
        if (next != null) start(next);
        if (failure == null) job.result().complete(value);
        else job.result().completeExceptionally(failure);
    }
}
