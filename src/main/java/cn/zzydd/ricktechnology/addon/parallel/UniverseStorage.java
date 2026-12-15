package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import net.minecraft.Util;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.chunk.ChunkStatus;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/** Disk samples contain only immutable filesystem metadata, never live world objects.
 * Linked: UniverseRuntime owns admission; necessary existing-world saves are never refused. */
public final class UniverseStorage {
    private static final long GIB = 1L << 30;
    public static final long CHUNK_PEAK = 4L << 20;
    private final MinecraftServer server;
    private final Path root;
    private long used, usable;
    private final DiskReservations reservations=new DiskReservations();
    private long sampledAtMillis;
    private Map<UUID,Long> universeBytes = Map.of();
    private boolean ready, sampling;
    private String failure;
    private String admissionFailure;
    private long deniedPeak,sampleSequence,appliedSample;
    private final Map<UUID,Set<CompletableFuture<Void>>> writes=new HashMap<>();
    public UniverseStorage(MinecraftServer server, Path root) { this.server = server; this.root = root; }
    public boolean ready() { return ready; }
    public String failure() { return failure; }
    /** Snapshot of the failed admission, retained for the immediately following chunk error. */
    public String admissionFailure() { return admissionFailure; }
    public long used() { return used; }
    public long reserved() { return reservations.size()*CHUNK_PEAK; }
    public long usable() { return usable; }
    public long sampledAtMillis() { return sampledAtMillis; }
    public long used(UUID id) { return ready ? universeBytes.getOrDefault(id, 0L) : -1L; }
    public Path root() { return root; }
    public Path universe(UUID id) { return root.resolve(id.toString()); }
    public Path dimension(UUID id,UniverseDimension dimension) { return universe(id).resolve(dimension.suffix()); }
    public boolean allows(long peak, UniverseOptions options) {
        return ready && UniverseQuota.diskAllows(usable, used, reserved(), 0, peak,
            bytes(options.maxDiskGiB()), bytes(options.minimumFreeGiB()));
    }
    public boolean reserve(UUID universe,Collection<Long> chunks,UniverseOptions options) { return reserve(universe,UniverseDimension.OVERWORLD,chunks,options); }
    public boolean reserve(UUID universe,UniverseDimension dimension,Collection<Long> chunks,UniverseOptions options) {
        long peak=reservations.additional(universe,dimension,chunks)*CHUNK_PEAK;
        if (!allows(peak, options)) {
            deniedPeak=peak;
            admissionFailure="DISK_ADMISSION_DENIED ready="+ready+" used="+used+" reserved="+reserved()
                +" additional="+peak+" maximum="+bytes(options.maxDiskGiB())+" usable="+usable
                +" minimumFree="+bytes(options.minimumFreeGiB())+(failure==null?"":" sample="+failure);
            return false;
        }
        admissionFailure=null;
        reservations.reserve(universe,dimension,chunks);return true;
    }
    public void written(UUID universe,long position){reservations.written(universe,position);}
    public void renew(UUID universe,long position){reservations.renew(universe,position);}
    public long writeToken(UUID universe,long position){return reservations.token(universe,position);}
    public void written(UUID universe,long position,long token){reservations.written(universe,position,token);}
    public void renew(UUID universe,UniverseDimension child,long position){reservations.renew(universe,child,position);}
    public long writeToken(UUID universe,UniverseDimension child,long position){return reservations.token(universe,child,position);}
    public void written(UUID universe,UniverseDimension child,long position,long token){reservations.written(universe,child,position,token);}
    public boolean needsWrite(UUID universe,UniverseDimension child,long position){return reservations.needsWrite(universe,child,position);}
    public int retireUnused(UUID universe,UniverseDimension child,java.util.function.LongPredicate hasHolder){
        return reservations.retireUnused(universe,child,hasHolder);
    }
    public void closed(UUID universe){reservations.closed(universe);writes.remove(universe);}
    public boolean needsWrite(UUID universe,long position){return reservations.needsWrite(universe,position);}
    public void observeWrite(UUID universe,CompletableFuture<Void> accounted) {
        var active=writes.computeIfAbsent(universe,ignored->ConcurrentHashMap.newKeySet());
        active.add(accounted);accounted.whenComplete((ignored,failure)->active.remove(accounted));
    }
    public CompletableFuture<Void> writesComplete(UUID universe) {
        var active=writes.get(universe);
        return active==null?CompletableFuture.completedFuture(null):CompletableFuture.allOf(active.toArray(CompletableFuture[]::new));
    }
    public int pressureSaveLimit(UniverseOptions options) {
        long allowance=Math.min(Math.max(0,bytes(options.maxDiskGiB())-used),Math.max(0,usable-bytes(options.minimumFreeGiB())));
        long shortage=Math.max(0,reserved()+deniedPeak-allowance);
        long side=2L*ChunkStatus.maxDistance()+1;
        // Parent/status requests share this refresh and compete for the released room.
        // Cover one complete FULL dependency footprint, rather than only the first failed read.
        return (int)Math.min(1024,Math.max(side*side+32,(shortage+CHUNK_PEAK-1)/CHUNK_PEAK+32));
    }
    /** Only completed writes known before this scan may release their estimated growth.
     * New admissions and reopened work retain their debt across an overlapping disk scan. */
    public void sample() {
        if (sampling) return;
        sample(server);
    }
    /** Pressure retries commit through the caller's chunk executor, which synchronous getChunk pumps. */
    public CompletableFuture<Void> sample(Executor executor) {
        sampling = true;
        long sequence=++sampleSequence;
        var boundary=reservations.sampleBoundary();
        return CompletableFuture.supplyAsync(() -> {
            try {
                Files.createDirectories(root);
                long[] total = {0};
                Map<UUID,Long> sizes = new HashMap<>();
                Files.walkFileTree(root, new SimpleFileVisitor<>() {
                    @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                        // NTFS directory enumeration can report zero for an open, growing .mca.
                        // Query an open read handle on this I/O worker, not the server tick thread.
                        long bytes=attrs.isRegularFile()?liveFileSize(file):attrs.size();
                        total[0] = Math.addExact(total[0], bytes);
                        Path relative = root.relativize(file);
                        if (relative.getNameCount() > 1) {
                            try { sizes.merge(UUID.fromString(relative.getName(0).toString()), bytes, Math::addExact); }
                            catch (IllegalArgumentException ignored) { /* Unrelated metadata still contributes to total. */ }
                        }
                        return FileVisitResult.CONTINUE;
                    }
                });
                return new Sample(total[0], Files.getFileStore(root).getUsableSpace(), Map.copyOf(sizes));
            } catch (IOException error) { throw new java.util.concurrent.CompletionException(error); }
        }, Util.ioPool()).handleAsync((sample, error) -> {
            if(sequence==sampleSequence)sampling = false;
            if (error != null) {
                if(sequence>appliedSample){appliedSample=sequence;ready = false; failure = "DISK_READ_FAILED";}
                Diagnostics.error("UNIVERSE_DISK_SAMPLE_FAILED", error, "path", root);
                throw new java.util.concurrent.CompletionException(error);
            }
            // Each pressure request completes on its own pumped executor. An older issued
            // scan may apply before a newer one finishes; once the newer result is applied,
            // the older result cannot overwrite its metadata but can settle its own boundary.
            if(sequence>appliedSample){
                appliedSample=sequence;
                used = sample.used(); usable = sample.usable(); universeBytes = sample.universes();
                sampledAtMillis = System.currentTimeMillis(); ready = true; failure = null;
            }
            reservations.sampled(boundary);
            return null;
        },executor);
    }
    private record Sample(long used, long usable, Map<UUID,Long> universes) {}
    static long liveFileSize(Path file) throws IOException {
        try(var channel=java.nio.channels.FileChannel.open(file,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)){
            return channel.size();
        }
    }
    /** Invoked only after a catalog-confirmed identity has been drained and its storage closed. */
    public CompletableFuture<Void> delete(UUID id) {
        Path directory = universe(id).toAbsolutePath().normalize();
        Path parent = root.toAbsolutePath().normalize();
        if (!directory.getParent().equals(parent) || !directory.getFileName().toString().equals(id.toString()))
            return CompletableFuture.failedFuture(new IOException("Invalid universe deletion path"));
        return CompletableFuture.runAsync(() -> {
            try {
                if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) return;
                // No FOLLOW_LINKS: a link is removed as a link, never followed into another world.
                Files.walkFileTree(directory, new SimpleFileVisitor<>() {
                    @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                        Files.delete(file); return FileVisitResult.CONTINUE;
                    }
                    @Override public FileVisitResult postVisitDirectory(Path dir, IOException error) throws IOException {
                        if (error != null) throw error;
                        Files.delete(dir); return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException error) { throw new java.util.concurrent.CompletionException(error); }
        }, Util.ioPool());
    }
    private static long bytes(double gib) { return (long)Math.min(Long.MAX_VALUE, gib * GIB); }
}
