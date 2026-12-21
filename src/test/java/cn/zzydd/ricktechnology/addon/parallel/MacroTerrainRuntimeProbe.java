package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.MultiverseOptions;
import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import cn.zzydd.ricktechnology.addon.parallel.terrain.MacroPlanner;
import cn.zzydd.ricktechnology.addon.parallel.terrain.MacroSectionLight;
import cn.zzydd.ricktechnology.addon.parallel.terrain.MacroShape;
import cn.zzydd.ricktechnology.addon.parallel.terrain.MacroTerrain;
import cn.zzydd.ricktechnology.addon.parallel.terrain.MacroTerrainTask;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.level.ChunkEvent;

/**
 * Disposable Forge-only integration probe. Parent runner calls run(server) and awaits its future.
 * prepare_parallel_probe.py must relocate THIS file and MacroTerrainProbeFixture (root parallel).
 * No bootstrap main, Unsafe world, fake light engine, natural-terrain search, or user-world edits.
 *
 * Each case uses one explicitly selected chunk in a fresh UUID mount. A SnapshotHook supplies a
 * real serialized FULL fixture and a neutral FULL template for the bounded dependency halo;
 * the template is cloned on demand, NEVER by loading/generating/scanning the host's terrain.
 * Empty neighbor records would run natural FEATURES, which can write tuff/ores across the edge
 * into the controlled target before FULL. Native ChunkMap still performs import/postLoad/preparation/
 * lighting/publication. Directed PRISTINE + macro traits isolate macro behavior from random small
 * themes; the controlled house is inserted between the measured BEFORE and AFTER phases.
 *
 * Data-slice CPU/counters and native FULL wall time are separate observations, NOT TPS estimates.
 * Success covers same-process save/remount, not cross-JVM recovery, FCL, modpacks or client visuals.
 */
public final class MacroTerrainRuntimeProbe {
    private static final long PLAN_SEED = 3;
    private MacroTerrainRuntimeProbe() {}

    public static CompletableFuture<Void> run(MinecraftServer server) {
        if (!server.isSameThread()) return CompletableFuture.failedFuture(
            new IllegalStateException("Macro probe must start on the server thread"));
        // Explicit consent prevents an accidentally selected probe from touching a real save.
        if (!Boolean.getBoolean("parallel.macroProbeDisposable") || !server.getPlayerList().getPlayers().isEmpty())
            return CompletableFuture.failedFuture(new IllegalStateException(
                "Use an empty disposable Forge server and -Dparallel.macroProbeDisposable=true"));
        CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
        for (var macro : List.of(UniverseTraits.Macro.CRATER, UniverseTraits.Macro.RIFT,
                UniverseTraits.Macro.CANOPY, UniverseTraits.Macro.CUT, UniverseTraits.Macro.COLLAPSE)) {
            chain = chain.thenComposeAsync(ignored -> scenario(server, macro, false, 80), server);
        }
        chain = chain.thenComposeAsync(ignored -> scenario(server, UniverseTraits.Macro.CANOPY, true, 80), server);
        for (int height : new int[] {70, 80, 98}) {
            chain = chain.thenComposeAsync(ignored -> scenario(server, UniverseTraits.Macro.FLOOD, false, height), server);
        }
        return chain.thenRunAsync(() -> System.out.println(
            "BETA6_MACRO_FORGE_PASS cases=9 native_FULL=9 remounts=9 synchronous_cold_FULL=1 "
            + "live_and_pending_BE/caps/ticks/POI/no_drops/shapes/flood/native_light/complete "
            + "controlled_fixtures_only; NOT_TPS_or_cross_JVM_or_gameplay"), server);
    }

    private static CompletableFuture<Void> scenario(MinecraftServer server, UniverseTraits.Macro macro,
            boolean fungal, int height) {
        UUID id = UUID.randomUUID();
        // Vary only the mount identity; keep the actual planner seed deterministic.
        long seed = PLAN_SEED ^ id.getMostSignificantBits() ^ id.getLeastSignificantBits();
        var traits = new UniverseTraits(true, macro, UniverseTraits.Preset.DEFAULT, height, fungal,
            UniverseTraits.Time.NORMAL, UniverseTraits.Weather.NORMAL, UniverseTraits.Visual.NONE,
            UniverseTraits.Moon.NATURAL, UniverseTraits.Gravity.NORMAL, MultiverseOptions.DEFAULTS);
        var entry = new UniverseCatalog.Entry(id, "MACRO-PROBE", id, UniverseCatalog.Kind.MIRROR, seed,
            UniverseCatalog.Theme.PRISTINE, UniverseCatalog.State.READY, true, false, 0, traits);
        Path root = server.getWorldPath(LevelResource.ROOT).resolve("beta6-macro-probe").resolve(id.toString());
        ServerLevel level;
        try {
            require(!Files.exists(root), "fresh probe mount, never reuse a user's universe");
            level = WorldMountAdapter.mount(server, id, seed, root, true, mounted -> {
                mounted.getWorldBorder().setSize(2); // deterministic bounded fallback, no terrain scan
                mounted.getChunkSource().setSpawnSettings(false, false);
            });
        } catch (Exception error) { return CompletableFuture.failedFuture(error); }
        var audit = new Audit(level);
        CompletableFuture<Void> work;
        try {
            var planner = MacroTerrain.planner(level, entry);
            BlockPos sample = sample(planner, macro);
            var profile = planner.fallback().map(site -> MacroShape.column(site, sample.getX(), sample.getZ()))
                .orElse(MacroShape.Column.NONE);
            var fixture = new MacroTerrainProbeFixture(level, new ChunkPos(sample), macro, fungal, height, sample, profile);
            audit.position = fixture.chunk.getPos();
            require(level.getChunkSource().getLightEngine() instanceof MacroSectionLight,
                "actual ParallelMacroLightMixin must be installed");
            int loadedBefore = level.getChunkSource().getLoadedChunksCount();
            // Native serialization can retain Heightmap/LightLayer backing arrays. Freeze NOW,
            // before measure mutates them; copying later would freeze already-modified heights.
            CompoundTag input = macro == UniverseTraits.Macro.FLOOD ? null : ChunkSerializer.write(level, fixture.chunk).copy();
            CompoundTag originalHeights = input == null ? null : input.getCompound("Heightmaps").copy();
            var before = MacroTerrain.begin(fixture.chunk, entry, ParallelChunkState.state(fixture.chunk),
                MacroTerrain.Phase.BEFORE_RUINS);
            require((before == null) == (macro == UniverseTraits.Macro.FLOOD), "only local terrain before ruins");
            Cost first = before == null ? null : measure(before, fixture.chunk);
            if (macro == UniverseTraits.Macro.FLOOD) {
                require(fixture.chunk.getBlockState(fixture.pos(0, height - 1, 0)).isAir(),
                    "BEFORE must not raise water");
                fixture.smallHouse(); // controlled resource/small-ruin writer between phases
                input = ChunkSerializer.write(level, fixture.chunk).copy();
                originalHeights = input.getCompound("Heightmaps").copy();
            } else fixture.checkShape(fixture.chunk);
            var after = MacroTerrain.begin(fixture.chunk, entry, ParallelChunkState.state(fixture.chunk),
                MacroTerrain.Phase.AFTER_RUINS);
            require((after == null) != (before == null), "one active terrain job per fixture");
            Cost second = after == null ? null : measure(after, fixture.chunk);
            if (second != null) require(second.counters().steps() == fixture.chunk.getSectionsCount() + 17,
                "flood only scans sections, repairs heights and cleans metadata");
            fixture.checkData(fixture.chunk, true);
            require(input.getCompound("Heightmaps").equals(originalHeights),
                "frozen source heightmaps must not alias the subsequently edited fixture");
            require(!ParallelChunkState.state(fixture.chunk).getBoolean("complete"),
                "data-ready does not publish or set complete");
            require(level.getChunkSource().getLoadedChunksCount() == loadedBefore,
                "measured macro data/metadata work must not load any chunk");
            require(audit.drops == 0, "no item entity even during unpublished destruction");
            System.out.println("BETA6_MACRO_DATA_COST kind=" + macro + " fungal=" + fungal + " H=" + height
                + " before=" + first + " after=" + second
                + " native_metadata=true detached_data_only=true no_TPS_claim=true");
            // Recreate POI input for the independent native run after direct-data cleanup.
            fixture.seedPoi();
            var encoded = input.copy();
            var frozen = input.copy();
            // One neutral native serialization, not one generated world/chunk per halo position.
            // Returning empty records here allowed neighboring vanilla FEATURES to overwrite the
            // target (observed: original stone at [0,-55,-64] became tuff in the RIFT fixture).
            var neutral = new MacroTerrainProbeFixture(level, fixture.chunk.getPos(), UniverseTraits.Macro.NONE,
                false, height, sample, MacroShape.Column.NONE);
            var haloTemplate = ChunkSerializer.write(level, neutral.chunk).copy();
            var capture = new MirrorSourceCapture(level, root);
            capture.snapshotHook(new MirrorSourceCapture.SnapshotHook() {
                @Override public CompletableFuture<Optional<CompoundTag>> frozen(ChunkPos pos) {
                    if (!withinFixtureHalo(fixture.chunk.getPos(), pos)) return CompletableFuture.failedFuture(
                        new AssertionError("Macro fixture snapshot outside bounded halo: " + pos));
                    CompoundTag copy = pos.equals(fixture.chunk.getPos()) ? encoded.copy() : haloTemplate.copy();
                    copy.putInt("xPos", pos.x); copy.putInt("zPos", pos.z);
                    return CompletableFuture.completedFuture(Optional.of(copy));
                }
                @Override public CompletableFuture<Void> captured(ChunkPos pos,
                        CompletableFuture<Optional<CompoundTag>> terrain,
                        java.util.function.Function<ChunkPos, CompletableFuture<Optional<CompoundTag>>> lookup) {
                    return CompletableFuture.completedFuture(null);
                }
            });
            work = capture.freezeInitial(fixture.chunk.getPos()).thenComposeAsync(ignored -> {
                try {
                    attach(level, entry, root, capture, fixture.chunk.getPos());
                    long start = System.nanoTime();
                    CompletableFuture<LevelChunk> requested;
                    if (macro == UniverseTraits.Macro.CUT) {
                        // Deliberately cold and synchronous: native managedBlock must pump the
                        // chunk executor through the REAL lighting future, not next server tick.
                        require(level.getChunkSource().getChunkNow(audit.position.x, audit.position.z) == null,
                            "synchronous regression must start cold");
                        requested = CompletableFuture.completedFuture(level.getChunk(audit.position.x, audit.position.z));
                    } else requested = load(level, audit.position);
                    return requested.thenComposeAsync(chunk -> {
                        audit.check();
                        require(audit.publications == 1, "one native FULL load event");
                        verifyPublished(level, chunk, fixture, entry);
                        require(frozen.equals(encoded), "synthetic frozen source NBT is unchanged");
                        System.out.println("BETA6_MACRO_NATIVE_FULL_PASS kind=" + macro + " H=" + height
                            + " coldSync=" + (macro == UniverseTraits.Macro.CUT)
                            + " wallNanos=" + (System.nanoTime() - start));
                        return revisit(server, level, chunk, fixture, entry, root, capture, audit);
                    }, server);
                } catch (Throwable error) { return CompletableFuture.failedFuture(error); }
            }, server);
        } catch (Throwable error) { work = CompletableFuture.failedFuture(error); }
        // No world reads off thread. This detects a hung async chain; the parent launch MUST
        // still have a process timeout for a regression that wedges synchronous getChunk itself.
        return work.orTimeout(90, TimeUnit.SECONDS).whenCompleteAsync((ignored, error) -> {
            audit.close();
            try {
                if (WorldMountAdapter.isMounted(server, id)) {
                    if (error != null) MirrorChunkPipeline.detach(level);
                    WorldMountAdapter.close(server, id);
                }
            } catch (Exception close) {
                if (error != null) error.addSuppressed(close);
                else throw new CompletionException(close);
            }
        }, server);
    }

    private static void attach(ServerLevel level, UniverseCatalog.Entry entry, Path root,
            MirrorSourceCapture capture, ChunkPos center) throws java.io.IOException {
        MirrorChunkPipeline.attach(level, entry, UniverseOptions.DEFAULTS, root, capture,
            // A native FULL request also needs its bounded terrain/light dependency halo.
            // Refusing every neighbor tested admission failure, not the macro publication path.
            (pos, radius) -> withinFixtureHalo(center, pos));
    }

    /** Identical on first mount AND remount. Only this fixture's native dependency square is
     * admitted; this is not an unlimited callback or a change to production admission. */
    static boolean withinFixtureHalo(ChunkPos center, ChunkPos pos) {
        int bound = ChunkStatus.maxDistance() + 2;
        return Math.abs((long)pos.x - center.x) <= bound && Math.abs((long)pos.z - center.z) <= bound;
    }

    private static CompletableFuture<LevelChunk> load(ServerLevel level, ChunkPos pos) {
        return level.getChunkSource().getChunkFuture(pos.x, pos.z, ChunkStatus.FULL, true)
            .thenApply(result -> (LevelChunk)result.left().orElseThrow(
                () -> new AssertionError("Native FULL refused: " + result.right())));
    }

    private static void verifyPublished(ServerLevel level, LevelChunk chunk, MacroTerrainProbeFixture fixture,
            UniverseCatalog.Entry entry) {
        var state = ParallelChunkState.state(chunk);
        require(state.getBoolean("complete") && state.getBoolean("mirrored"), "native publication after complete/import");
        require(state.getBoolean("oresChecked") && state.getInt("version") == ParallelChunkRules.VERSION,
            "actual resource stage ran, not only geometry");
        var phase = entry.traits().macro() == UniverseTraits.Macro.FLOOD
            ? MacroTerrain.Phase.AFTER_RUINS : MacroTerrain.Phase.BEFORE_RUINS;
        require(state.getBoolean(MacroTerrainTask.marker(phase)), "active macro phase finished");
        require(state.getBoolean("macro_before_v1") != state.getBoolean("macro_flood_v1"), "only the active phase stamped");
        require(chunk.isLightCorrect(), "FULL publication waited for native lighting");
        require(!ParallelChunkPreparation.busy(level)
            && !ParallelChunkPreparation.suppressSave(level, chunk.getPos()), "no unfinished preparation/save hold");
        fixture.checkData(chunk, false);
        var light = level.getChunkSource().getLightEngine();
        if (entry.traits().macro() == UniverseTraits.Macro.CUT) {
            require(light.getLayerListener(LightLayer.BLOCK).getLightValue(fixture.pos(7, 64, 7)) == 0,
                "destroyed glowstone has no native block-light residue");
            int sky = light.getLayerListener(LightLayer.SKY).getLightValue(fixture.pos(7, 64, 7));
            require(sky == 15, "excavated shaft receives actual native skylight: expected=15 actual=" + sky
                + " lowestSourceY=" + chunk.getSkyLightSources().getLowestSourceY(7, 7));
        }
        if (entry.traits().macro() == UniverseTraits.Macro.FLOOD) {
            require(light.getLayerListener(LightLayer.SKY).getLightValue(fixture.pos(6, 40, 6)) == 0,
                "sealed cave is dark in actual native light storage");
            require(light.getLayerListener(LightLayer.SKY).getLightValue(fixture.pos(0, entry.traits().floodHeight(), 0)) == 15,
                "above-water skylight is 15, not an uninitialized light array");
        }
    }

    private static CompletableFuture<Void> revisit(MinecraftServer server, ServerLevel level, LevelChunk chunk,
            MacroTerrainProbeFixture fixture, UniverseCatalog.Entry entry, Path root, MirrorSourceCapture capture, Audit audit) {
        try {
            BlockPos repair = fixture.sample.atY(65);
            // Normal player-like repair at a location the active macro would change again.
            level.setBlock(repair, Blocks.GOLD_BLOCK.defaultBlockState(), 2);
            var marker = ParallelChunkState.state(chunk).copy();
            for (var phase : MacroTerrain.Phase.values()) {
                var skipped = MacroTerrain.begin(chunk, entry, ParallelChunkState.state(chunk), phase);
                require(skipped == null, "complete guard skips macro");
            }
            var unchanged = ParallelChunkPreparation.prepare(level, chunk, entry, UniverseOptions.DEFAULTS,
                ((ParallelChunkOwner)level.getChunkSource().chunkMap).rtaddon$chunkExecutor());
            require(unchanged.isDone() && unchanged.getNow(null) == chunk, "complete preparation returns original chunk");
            require(marker.equals(ParallelChunkState.state(chunk)) && chunk.getBlockState(repair).is(Blocks.GOLD_BLOCK),
                "completed revisit leaves content/markers unchanged");
            WorldMountAdapter.close(server, entry.id());
            audit.close();
            ServerLevel reopened = WorldMountAdapter.mount(server, entry.id(), entry.seed(), root, false,
                mounted -> {
                    mounted.getChunkSource().setSpawnSettings(false, false);
                    // Reloading an already complete FULL chunk still schedules native neighbors.
                    // Keep the exact same bounded policy rather than narrowing it to the center.
                    attach(mounted, entry, root, capture, chunk.getPos());
                });
            System.out.println("BETA6_MACRO_REMOUNT_BEGIN kind=" + entry.traits().macro()
                + " chunk=" + chunk.getPos() + " halo=" + (ChunkStatus.maxDistance() + 2));
            return load(reopened, chunk.getPos()).thenAcceptAsync(loaded -> {
                require(loaded.getBlockState(repair).is(Blocks.GOLD_BLOCK), "save/remount preserves repair");
                require(marker.equals(ParallelChunkState.state(loaded)), "save/remount does not rerun stages");
                fixture.checkMetadata(loaded, false);
                try { WorldMountAdapter.close(server, entry.id()); }
                catch (Exception error) { throw new CompletionException(error); }
                System.out.println("BETA6_MACRO_REMOUNT_PASS kind=" + entry.traits().macro());
            }, server);
        } catch (Exception error) { return CompletableFuture.failedFuture(error); }
    }

    private static BlockPos sample(MacroPlanner planner, UniverseTraits.Macro macro) {
        if (macro == UniverseTraits.Macro.FLOOD) return new BlockPos(0, 64, 0);
        var site = planner.fallback().orElseThrow(() -> new AssertionError("expected radius-one fallback"));
        // Pure geometry only: bounded 129x129 integer candidates, never a world/chunk read.
        // Rifts bend away from their centre; do not load terrain searching for a lucky shape.
        for (int z = -64; z <= 64; z++) for (int x = -64; x <= 64; x++) {
            if (macro != UniverseTraits.Macro.RIFT && (x != 0 || z != 0)) continue;
            var column = MacroShape.column(site, site.x() + x, site.z() + z);
            if (macro == UniverseTraits.Macro.CANOPY ? column.trunk() : column.excavation() >= 16)
                return new BlockPos((int)site.x() + x, 64, (int)site.z() + z);
        }
        throw new AssertionError("No bounded macro fixture coordinate " + macro);
    }

    private record Cost(MacroTerrainTask.Stats counters, long maxSliceNanos, long wallNanos) {}
    private static Cost measure(MacroTerrainTask task, LevelChunk chunk) {
        long start = System.nanoTime(), maximum = 0;
        int steps = 0;
        while (!task.dataReady()) {
            long previous = task.stats().cellVisits(), slice = System.nanoTime();
            task.stepData();
            maximum = Math.max(maximum, System.nanoTime() - slice);
            require(task.stats().cellVisits() - previous <= 4096, "at most one section per work unit");
            require(++steps <= chunk.getSectionsCount() + 34, "finite native data task work");
        }
        require(task.stats().waterSeeds() <= 80, "bounded initial fluid tick seeds");
        require(task.stats().cellVisits() <= (long)chunk.getHeight() * 256, "one column/section volume pass");
        boolean refused = false;
        try { task.finish(); } catch (IllegalStateException expected) { refused = true; }
        require(refused, "cannot finish data-only job before native lighting submission");
        return new Cost(task.stats(), maximum, System.nanoTime() - start);
    }

    static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }

    private static final class Audit {
        final ServerLevel level;
        ChunkPos position;
        int publications, drops;
        Throwable failure;
        final Consumer<ChunkEvent.Load> loadListener = this::published;
        final Consumer<EntityJoinLevelEvent> itemListener = this::joined;
        Audit(ServerLevel level) {
            this.level = level;
            MinecraftForge.EVENT_BUS.addListener(loadListener);
            MinecraftForge.EVENT_BUS.addListener(itemListener);
        }
        void published(ChunkEvent.Load event) {
            if (event.getLevel() != level || !event.getChunk().getPos().equals(position)) return;
            publications++;
            try {
                require(ParallelChunkState.state(event.getChunk()).getBoolean("complete"),
                    "native ChunkEvent.Load cannot precede complete");
                require(event.getChunk().isLightCorrect(), "native ChunkEvent.Load cannot precede light barrier");
            } catch (Throwable error) { failure = error; }
        }
        void joined(EntityJoinLevelEvent event) {
            if (event.getLevel() == level && event.getEntity() instanceof ItemEntity) drops++;
        }
        void check() {
            if (failure != null) throw new AssertionError("native publication ordering", failure);
            require(drops == 0, "destroyed inventory never spawned an item");
        }
        void close() {
            MinecraftForge.EVENT_BUS.unregister(loadListener);
            MinecraftForge.EVENT_BUS.unregister(itemListener);
        }
    }
}
