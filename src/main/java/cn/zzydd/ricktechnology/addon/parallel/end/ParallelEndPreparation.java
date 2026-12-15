package cn.zzydd.ricktechnology.addon.parallel.end;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog.Kind;
import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

/** Linked: ParallelEndService.prepare; source pipeline MUST use frozenArenaChunk within arenaChunks(). */
final class ParallelEndPreparation {
    private static final Map<Path, CompletableFuture<ParallelEndService.Prepared>> IN_FLIGHT = new HashMap<>();
    private static final long MAX_ARENA_BYTES = 256L * 1024 * 1024;
    static final List<ChunkPos> ARENA = arena();
    private ParallelEndPreparation() {}

    static CompletableFuture<ParallelEndService.Prepared> prepare(MinecraftServer server, UUID id, Kind kind,
                                                                   long seed, Path endRoot) {
        WorldMountAdapter.requireServerThread(server);
        Path root = endRoot.toAbsolutePath().normalize();
        var existing = IN_FLIGHT.get(root);
        if (existing != null) return existing;
        Path directory = ParallelEndFiles.directory(root), sample = directory.resolve("sample.dat");
        try {
            if (Files.exists(sample)) {
                // Never query the live source on retry, even when normalization itself failed last time.
                return CompletableFuture.supplyAsync(() -> finish(root, id, kind, seed), ParallelEndFiles.IO);
            }
            Path claimed = directory.resolve("sample.started");
            if (Files.exists(claimed)) throw new IOException("Incomplete first End sample; refusing to resample " + root);
            ParallelEndFiles.claim(claimed);
            ServerLevel source = kind == Kind.DIFFERENT_SEED ? null : server.getLevel(Level.END);
            EndDragonFight fight = source == null ? null : source.getDragonFight();
            EndDragonFight.Data data = kind == Kind.DIFFERENT_SEED ? EndDragonFight.Data.DEFAULT
                : fight == null ? server.getWorldData().endDragonFightData() : fight.saveData();
            if (source == null && kind != Kind.DIFFERENT_SEED
                    && (data.dragonUUID().isPresent() || data.previouslyKilled() || data.dragonKilled()))
                throw new IOException("Source End unavailable, but fight history exists; cannot sample safely");
            boolean ritual = data.isRespawning();
            if (fight != null) {
                if (!((Object)fight instanceof ParallelEndAccess.Fight bridge))
                    throw new IOException("ParallelEndFightMixin is not installed");
                ritual |= bridge.rtaddon$endRespawnStage() != null;
            }
            CompoundTag raw = new CompoundTag();
            raw.putInt("Schema", 1); raw.putUUID("Universe", id);
            raw.putString("Kind", kind.name()); raw.putLong("Seed", seed);
            raw.put("SourceFight", ParallelEndPlan.encode(data));
            raw.putBoolean("Ritual", ritual); raw.putBoolean("SourceAbsent", source == null);
            long tick = source == null ? 0 : source.getGameTime();
            raw.putLong("Tick", tick);
            if (source != null && data.dragonUUID().isPresent()
                    && source.getEntity(data.dragonUUID().get()) instanceof EnderDragon dragon) {
                raw.putBoolean("DragonObserved", true);
                raw.putBoolean("Dying", dying(dragon.saveWithoutId(new CompoundTag())));
            }
            // Small synchronous write closes the failure/retry window BEFORE starting any terrain read.
            ParallelEndFiles.write(sample, raw);
            AtomicLong bytes = new AtomicLong();
            List<CompletableFuture<Void>> writes = new ArrayList<>();
            for (ChunkPos pos : ARENA) {
                CompletableFuture<Optional<CompoundTag>> terrain = source == null || kind != Kind.MIRROR
                    ? CompletableFuture.completedFuture(Optional.empty()) : ParallelEndSource.terrain(source, pos);
                CompletableFuture<ListTag> entities = source == null
                    ? CompletableFuture.completedFuture(new ListTag()) : ParallelEndSource.specialEntities(source, pos);
                // All 289 live serializations and native I/O requests are initiated in THIS server turn.
                writes.add(terrain.thenCombine(entities, (blocks, special) -> ParallelEndSource.record(pos, tick, blocks, special))
                    .thenAcceptAsync(record -> {
                        if (bytes.addAndGet(record.sizeInBytes()) > MAX_ARENA_BYTES)
                            throw new IllegalStateException("End arena snapshot exceeds 256 MiB");
                        ParallelEndFiles.writeUnchecked(arenaFile(root, pos), record);
                    }, ParallelEndFiles.IO));
            }
            var result = CompletableFuture.allOf(writes.toArray(CompletableFuture[]::new))
                .thenApplyAsync(ignored -> finish(root, id, kind, seed), ParallelEndFiles.IO);
            IN_FLIGHT.put(root, result);
            result.whenCompleteAsync((value, error) -> {
                IN_FLIGHT.remove(root, result);
                if (error != null) Diagnostics.error("PARALLEL_END_PREPARE_FAILED", error, "universe", id);
                else Diagnostics.info("PARALLEL_END_SAMPLED", "universe", id, "kind", kind, "tick", tick);
            }, server);
            return result;
        } catch (Exception error) {
            return CompletableFuture.failedFuture(error);
        }
    }

    static ParallelEndService.Prepared finish(Path root, UUID id, Kind kind, long seed) {
        CompoundTag raw = ParallelEndFiles.readUnchecked(ParallelEndFiles.directory(root).resolve("sample.dat"));
        if (raw.getInt("Schema") != 1 || !raw.hasUUID("Universe") || !raw.getUUID("Universe").equals(id)
                || !raw.getString("Kind").equals(kind.name()) || raw.getLong("Seed") != seed)
            throw new IllegalArgumentException("End sample identity mismatch");
        EndDragonFight.Data data = ParallelEndPlan.decode(raw.getCompound("SourceFight"));
        boolean observed = raw.getBoolean("DragonObserved"), dying = raw.getBoolean("Dying");
        long bytes = 0;
        for (ChunkPos pos : ARENA) {
            // A missing/corrupt frozen record is a failure, NEVER a new Tc read or empty terrain.
            CompoundTag record = ParallelEndFiles.readUnchecked(arenaFile(root, pos));
            ParallelEndSource.terrainFromRecord(record, pos);
            if (record.getLong("Tick") != raw.getLong("Tick")) throw new IllegalArgumentException("End arena T0 mismatch");
            bytes += record.sizeInBytes();
            if (bytes > MAX_ARENA_BYTES) throw new IllegalArgumentException("End arena snapshot too large");
            if (!observed && data.dragonUUID().isPresent()) {
                for (Tag entry : record.getList("SpecialEntities", Tag.TAG_COMPOUND)) {
                    CompoundTag entity = (CompoundTag)entry;
                    if (entity.getString("id").equals("minecraft:ender_dragon") && entity.hasUUID("UUID")
                            && entity.getUUID("UUID").equals(data.dragonUUID().get())) {
                        observed = true; dying = dying(entity); break;
                    }
                }
            }
        }
        if (kind != Kind.DIFFERENT_SEED && !data.dragonKilled() && data.dragonUUID().isPresent()
                && !observed && !raw.getBoolean("Ritual"))
            throw new IllegalStateException("Source dragon outside bounded snapshot; refusing ambiguous death normalization");
        if (data.needsStateScanning() && (data.previouslyKilled() || data.dragonKilled() || data.dragonUUID().isPresent()))
            throw new IllegalStateException("Unresolved legacy source End scan; no guessed fight history");
        Path planFile = ParallelEndFiles.directory(root).resolve("plan.dat");
        ParallelEndPlan plan;
        if (Files.exists(planFile)) plan = ParallelEndPlan.read(ParallelEndFiles.readUnchecked(planFile));
        else {
            plan = ParallelEndPlan.normalize(kind, seed, data, raw.getBoolean("Ritual"), dying);
            ParallelEndFiles.writeUnchecked(planFile, plan.write());
        }
        return new ParallelEndService.Prepared(id, kind, seed, root, raw.getLong("Tick"), plan);
    }

    static boolean dying(CompoundTag tag) {
        return tag.getInt("DragonDeathTime") > 0 || (tag.contains("Health") && tag.getFloat("Health") <= 0)
            || tag.getInt("DragonPhase") == EnderDragonPhase.DYING.getId();
    }
    static Path arenaFile(Path root, ChunkPos pos) {
        return ParallelEndFiles.directory(root).resolve("arena").resolve(pos.x + "." + pos.z + ".dat");
    }
    static boolean inArena(ChunkPos pos) { return Math.abs((long)pos.x) <= 8 && Math.abs((long)pos.z) <= 8; }
    private static List<ChunkPos> arena() {
        List<ChunkPos> result = new ArrayList<>();
        for (int x = -8; x <= 8; x++) for (int z = -8; z <= 8; z++) result.add(new ChunkPos(x, z));
        return List.copyOf(result);
    }
}
