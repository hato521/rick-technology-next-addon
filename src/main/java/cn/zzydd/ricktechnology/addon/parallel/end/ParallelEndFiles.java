package cn.zzydd.ricktechnology.addon.parallel.end;

import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;

/** One ordered, daemon I/O lane. Only immutable NBT crosses this boundary, never a live world/entity. */
final class ParallelEndFiles {
    static final ExecutorService IO = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "rick-parallel-end-io");
        thread.setDaemon(true);
        return thread;
    });
    static final long MAX_RECORD_BYTES = 16L * 1024 * 1024;
    private ParallelEndFiles() {}
    static Path directory(Path endRoot) { return endRoot.resolve("parallel-end"); }
    static CompoundTag read(Path path) throws IOException {
        if (!Files.isRegularFile(path) || Files.size(path) > MAX_RECORD_BYTES)
            throw new IOException("Missing or oversized parallel End record: " + path);
        try (var input = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(path))))) {
            return NbtIo.read(input, new NbtAccounter(MAX_RECORD_BYTES));
        } catch (RuntimeException error) {
            throw new IOException("Corrupt parallel End record: " + path, error);
        }
    }
    static CompoundTag readUnchecked(Path path) {
        try { return read(path); } catch (IOException error) { throw new UncheckedIOException(error); }
    }
    static void write(Path path, CompoundTag tag) throws IOException {
        if (tag.sizeInBytes() > MAX_RECORD_BYTES) throw new IOException("Parallel End NBT budget exceeded");
        Files.createDirectories(path.getParent());
        WorldMountAdapter.atomicWrite(path, tag);
    }
    static void writeUnchecked(Path path, CompoundTag tag) {
        try { write(path, tag); } catch (IOException error) { throw new UncheckedIOException(error); }
    }
    /** A persisted intent without its result must NEVER cause a later source sample. */
    static void claim(Path path) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, "first-sample\n", java.nio.file.StandardOpenOption.CREATE_NEW);
    }
}
