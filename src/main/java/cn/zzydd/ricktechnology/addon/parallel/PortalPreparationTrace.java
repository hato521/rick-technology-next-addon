package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import net.minecraft.server.level.ServerLevel;
import java.lang.management.ManagementFactory;

/** Request/area-scoped samples only. No GC requests, heap dumps, world scans or per-tick log output. */
final class PortalPreparationTrace {
    private static final PortalPreparationTrace DISABLED = new PortalPreparationTrace();
    private record Memory(long used, long max, long collections, long millis) {
        static Memory read() {
            Runtime vm = Runtime.getRuntime();
            long count = 0, time = 0;
            for (var gc : ManagementFactory.getGarbageCollectorMXBeans()) {
                count += Math.max(0, gc.getCollectionCount());
                time += Math.max(0, gc.getCollectionTime());
            }
            return new Memory(vm.totalMemory() - vm.freeMemory(), vm.maxMemory(), count, time);
        }
    }
    private final long id, start;
    private final Memory initial;
    private long last;
    private PortalPreparationTrace() { id = start = 0; initial = null; }
    private PortalPreparationTrace(long id) {
        this.id = id;
        start = last = System.nanoTime();
        initial = Memory.read();
    }
    static long startTime() { return Diagnostics.isDetailed() ? System.nanoTime() : 0; }
    static PortalPreparationTrace begin(long id) {
        return Diagnostics.isDetailed() ? new PortalPreparationTrace(id) : DISABLED;
    }
    static PortalPreparationTrace begin() {
        return Diagnostics.isDetailed() ? new PortalPreparationTrace(Diagnostics.nextTrace()) : DISABLED;
    }
    void stage(String stage, ServerLevel level, Object... detail) {
        if (initial == null || !Diagnostics.isDetailed()) return;
        Memory current = Memory.read();
        Diagnostics.info("UNIVERSE_PORTAL_PREPARATION", "request", id, "stage", stage,
            "elapsedMs", (System.nanoTime() - start) / 1_000_000,
            "dimension", level.dimension().location(), "loadedChunks", level.getChunkSource().getLoadedChunksCount(),
            "heapUsedMiB", current.used / (1024 * 1024), "heapMaxMiB", current.max / (1024 * 1024),
            "gcCountDelta", current.collections - initial.collections, "gcMsDelta", current.millis - initial.millis,
            "detail", java.util.Arrays.toString(detail));
        last = System.nanoTime();
    }
    void progress(String stage, ServerLevel level, int admitted, int pending, int total) {
        if (initial == null || !Diagnostics.isDetailed()) return;
        if (System.nanoTime() - last >= 10_000_000_000L)
            stage(stage, level, "admitted", admitted, "pending", pending, "total", total);
    }
}
