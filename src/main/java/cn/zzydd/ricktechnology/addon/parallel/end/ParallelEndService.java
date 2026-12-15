package cn.zzydd.ricktechnology.addon.parallel.end;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog.Kind;
import cn.zzydd.ricktechnology.addon.parallel.UniverseDimension;
import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * Integration boundary for UniverseRuntime, WorldMountAdapter and MirrorChunkPipeline.
 * prepare BEFORE ordinary snapshot; route central mirror reads through frozenArenaChunk;
 * bind in mounted setup BEFORE publication; warm arenaChunks asynchronously in the target,
 * then initializeArena until true BEFORE admitting a player. No method here loads source chunks.
 * captureChunk is paired with the first source-terrain capture, not delayed until target FULL.
 */
public final class ParallelEndService {
    public record Prepared(UUID universeId, Kind kind, long seed, Path endRoot, long sourceTick, ParallelEndPlan plan) {
        public Prepared { endRoot = endRoot.toAbsolutePath().normalize(); }
    }
    private static final Map<ServerLevel, Context> LEVELS = new IdentityHashMap<>();
    static final class Context {
        final Prepared prepared;
        final CompoundTag state;
        final CompletableFuture<Void> ready = new CompletableFuture<>();
        EndDragonFight fight;
        boolean failed;
        boolean arenaMutating;
        Context(Prepared prepared, CompoundTag state) { this.prepared = prepared; this.state = state; }
        Path file() { return ParallelEndFiles.directory(prepared.endRoot()).resolve("local-fight.dat"); }
    }
    /** Vanilla owns combat/tickets. Linked: ParallelEndArenaReadMixin makes its readiness read nonblocking
     * after ticket release/unload/remount; ArenaComplete records initialization, not loaded chunk state. */
    private static final class ManagedFight extends EndDragonFight {
        private final Context context;
        ManagedFight(ServerLevel level, Context context, Data data) {
            super(level, context.prepared.seed(), data);
            this.context = context;
        }
        @Override public void tick() {
            if (context.state.getBoolean("ArenaComplete") && !context.failed) super.tick();
        }
    }
    private ParallelEndService() {}

    public static CompletableFuture<Prepared> prepare(MinecraftServer server, UUID universeId, Kind kind,
                                                       long seed, Path endRoot) {
        return ParallelEndPreparation.prepare(server, universeId, kind, seed, endRoot);
    }
    public static List<ChunkPos> arenaChunks() { return ParallelEndPreparation.ARENA; }
    public static boolean inFrozenArena(ChunkPos pos) { return ParallelEndPreparation.inArena(pos); }

    /** Caller MUST check inFrozenArena; Optional.empty means explicitly absent at T0, not "fall through to live". */
    public static CompletableFuture<Optional<CompoundTag>> frozenArenaChunk(Prepared prepared, ChunkPos pos) {
        if (prepared.kind() != Kind.MIRROR || !inFrozenArena(pos))
            return CompletableFuture.failedFuture(new IllegalArgumentException("Not a mirrored frozen arena chunk"));
        return CompletableFuture.supplyAsync(() -> ParallelEndSource.terrainFromRecord(
            ParallelEndFiles.readUnchecked(ParallelEndPreparation.arenaFile(prepared.endRoot(), pos)), pos), ParallelEndFiles.IO);
    }

    public static void bind(ServerLevel level, Prepared prepared) throws IOException {
        WorldMountAdapter.requireServerThread(level.getServer());
        if (!WorldMountAdapter.owns(level) || !level.dimension().equals(UniverseDimension.END.key(prepared.universeId())))
            throw new IllegalArgumentException("End manager can only bind the owned matching parallel End");
        if (LEVELS.containsKey(level)) {
            if (!LEVELS.get(level).prepared.equals(prepared)) throw new IllegalStateException("End already bound differently");
            return;
        }
        if (level.getDragonFight() != null) throw new IllegalStateException("Existing dragon manager must not be overwritten");
        Path file = ParallelEndFiles.directory(prepared.endRoot()).resolve("local-fight.dat");
        CompoundTag state;
        if (Files.exists(file)) {
            state = ParallelEndFiles.read(file);
            if (state.getInt("Schema") != 1 || !state.hasUUID("Universe")
                    || !state.getUUID("Universe").equals(prepared.universeId())
                    || state.getLong("Seed") != prepared.seed() || !state.contains("ArenaComplete", Tag.TAG_BYTE))
                throw new IOException("Invalid local End fight identity or initialization state");
            if (state.contains("ArenaMutationPending"))
                throw new IOException("Interrupted End arena mutation: inspect/repair before retry; source will not be resampled");
        } else {
            state = new CompoundTag();
            state.putInt("Schema", 1); state.putUUID("Universe", prepared.universeId()); state.putLong("Seed", prepared.seed());
            state.putBoolean("ArenaComplete", false);
            state.put("Fight", ParallelEndPlan.encode(prepared.plan().fight()));
            ParallelEndFiles.write(file, state);
        }
        Context context = new Context(prepared, state);
        context.fight = new ManagedFight(level, context, ParallelEndPlan.decode(state.getCompound("Fight")));
        LEVELS.put(level, context);
        level.setDragonFight(context.fight);
        if (state.getBoolean("ArenaComplete")) context.ready.complete(null);
        Diagnostics.info("PARALLEL_END_BOUND", "universe", prepared.universeId(), "restored", state.getBoolean("ArenaComplete"));
    }

    /** Nonblocking. Caller loads ONLY target chunks with its existing bounded preparation tickets. */
    public static boolean initializeArena(ServerLevel level) throws IOException {
        WorldMountAdapter.requireServerThread(level.getServer());
        Context context = required(level);
        if (context.failed) throw new IOException("Parallel End initialization previously failed");
        if (context.state.getBoolean("ArenaComplete")) return true;
        try {
            if (!ParallelEndArena.advance(level, context)) return false;
            context.state.putBoolean("ArenaComplete", true);
            save(level);
            context.ready.complete(null);
            Diagnostics.info("PARALLEL_END_ARENA_READY", "universe", context.prepared.universeId());
            return true;
        } catch (Exception error) {
            context.failed = true;
            context.ready.completeExceptionally(error);
            if (error instanceof IOException io) throw io;
            throw new IOException("Parallel End arena initialization failed", error);
        }
    }
    public static CompletableFuture<Void> ready(ServerLevel level) { return required(level).ready; }
    public static boolean bound(ServerLevel level) { return LEVELS.containsKey(level); }
    public static Prepared prepared(ServerLevel level) { return required(level).prepared; }
    public static boolean busy(ServerLevel level) {
        Context context = LEVELS.get(level);
        return context != null && (!context.ready.isDone() || ParallelEndEntities.busy(level));
    }

    /** Runtime autosave/unmount; NEVER calls server.getWorldData().setEndDragonFightData. */
    public static void save(ServerLevel level) throws IOException {
        WorldMountAdapter.requireServerThread(level.getServer());
        Context context = LEVELS.get(level);
        if (context == null) return;
        EndDragonFight.Data data = context.fight.saveData();
        boolean respawning = ((ParallelEndAccess.Fight)(Object)context.fight).rtaddon$endRespawnStage() != null;
        context.state.put("Fight", ParallelEndPlan.encode(new EndDragonFight.Data(data.needsStateScanning(), data.dragonKilled(),
            data.previouslyKilled(), respawning, data.dragonUUID(), data.exitPortalLocation(), data.gateways())));
        ParallelEndFiles.write(context.file(), context.state);
    }

    /** Save redirection fails closed for an owned End without its binding; native and all other dimensions are untouched. */
    public static boolean interceptVanillaSave(ServerLevel level) {
        if (!WorldMountAdapter.owns(level) || UniverseDimension.of(level) != UniverseDimension.END) return false;
        if (!bound(level)) throw new IllegalStateException("Unbound parallel End cannot write host dragon data");
        try { save(level); } catch (IOException error) { throw new UncheckedIOException(error); }
        return true;
    }
    public static void detach(ServerLevel level) throws IOException {
        if (!bound(level)) return;
        save(level);
        LEVELS.remove(level);
        ParallelEndEntities.detach(level);
        level.setDragonFight(null);
    }
    /** Cleanup after the normal server save/close path, without accessing a closed entity store. */
    public static void stopped(MinecraftServer server) {
        LEVELS.keySet().removeIf(level -> {
            if (level.getServer() != server) return false;
            ParallelEndEntities.detach(level);
            return true;
        });
    }

    public static CompletableFuture<Void> captureChunk(Prepared prepared, ServerLevel source, ChunkPos pos,
            CompletableFuture<Optional<CompoundTag>> frozenTerrain,
            Function<ChunkPos, CompletableFuture<Optional<CompoundTag>>> frozenSourceLookup) {
        return ParallelEndCity.capture(prepared, source, pos, frozenTerrain, frozenSourceLookup);
    }
    /** Queue once at first FULL or on reload. Journal presence decides replay, not vanilla mob population. */
    public static void materialize(LevelChunk chunk) throws IOException {
        if (chunk.getLevel() instanceof ServerLevel level && bound(level))
            ParallelEndEntities.enqueue(level, chunk);
    }
    /** Called by the local ServerLevel hook; <=4 queued entity chunks per tick, never source/whole-world scans. */
    public static void tick(ServerLevel level) {
        Context context = LEVELS.get(level);
        if (context == null || context.failed) return;
        try { ParallelEndEntities.tick(level); }
        catch (Exception error) {
            context.failed = true;
            context.ready.completeExceptionally(error);
            Diagnostics.error("PARALLEL_END_MATERIALIZE_FAILED", error, "universe", context.prepared.universeId());
        }
    }
    static Context required(ServerLevel level) {
        Context context = LEVELS.get(level);
        if (context == null) throw new IllegalStateException("Parallel End is not bound");
        return context;
    }
}
