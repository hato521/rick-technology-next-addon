package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndAccess;
import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndCity;
import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndPlan;
import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.structures.EndCityPieces;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static cn.zzydd.ricktechnology.addon.parallel.ParallelEndProbeSupport.*;

/**
 * Separate Forge probe; register run(server) in ParallelProbeMod and add this root-package file to
 * prepare_parallel_probe.py. Requires parallel.endDisposable=true and no real players.
 *
 * A NEW UUID-owned real End holds minimal attachment fixtures at vanilla ship template markers.
 * Frozen city records and an already-complete, killed arena are explicit fixture inputs: capture and
 * dragon bootstrap are tested elsewhere. This probe tests the production materialize/tick/journal,
 * real Forge entity admission, removal, and a save/close/remount revisit. It never edits native End,
 * existing XP-suite checkpoints, source snapshots, or production code.
 */
public final class ParallelEndEntitiesRuntimeProbe {
    private ParallelEndEntitiesRuntimeProbe() {}

    public static CompletableFuture<Void> run(MinecraftServer server) {
        try {
            WorldMountAdapter.requireServerThread(server);
            require(Boolean.getBoolean("parallel.endDisposable"), "entity probe requires -Dparallel.endDisposable=true");
            require(server.getPlayerList().getPlayerCount() == 0, "entity probe requires no real players");
            return new Fixture(server).run();
        } catch (Throwable failure) { return CompletableFuture.failedFuture(failure); }
    }

    private record ObjectSpec(String type, BlockPos position, Direction facing, UUID id, boolean skipped) {
        ChunkPos chunk() { return new ChunkPos(position); }
    }

    private static final class Fixture {
        final MinecraftServer server;
        final UUID id = UUID.randomUUID();
        final long seed;
        final Path root;
        final ParallelEndService.Prepared prepared;
        final List<ObjectSpec> objects = new ArrayList<>();
        final Map<ChunkPos, CompoundTag> committed = new LinkedHashMap<>();
        final ItemStack elytra = new ItemStack(Items.ELYTRA);
        final Observer observer;
        ServerLevel level;
        Tickets tickets;
        List<ChunkPos> heldChunks;
        Set<ChunkPos> objectChunks;
        Shulker sentry;
        ItemFrame frame;

        Fixture(MinecraftServer server) throws Exception {
            this.server = server;
            seed = server.overworld().getSeed();
            root = server.getWorldPath(LevelResource.ROOT).resolve("end-entities-probe").resolve(id.toString())
                .toAbsolutePath().normalize();
            require(!Files.exists(root), "fresh isolated entity fixture identity");
            var data = new EndDragonFight.Data(false, true, true, false, Optional.empty(),
                Optional.of(PORTAL), Optional.of(ParallelEndPlan.initialGateways(seed)));
            var plan = ParallelEndPlan.normalize(UniverseCatalog.Kind.MIRROR, seed, data, false, false);
            prepared = new ParallelEndService.Prepared(id, UniverseCatalog.Kind.MIRROR, seed,
                root.resolve("end"), 0, plan);
            CompoundTag state = new CompoundTag();
            state.putInt("Schema", 1);
            state.putUUID("Universe", id);
            state.putLong("Seed", seed);
            state.putBoolean("ArenaComplete", true);
            state.put("Fight", ParallelEndPlan.encode(plan.fight()));
            write(local(prepared), state);
            elytra.setDamageValue(37);
            elytra.getOrCreateTag().putString("EndEntityProbe", "preserved-elytra-nbt");
            observer = new Observer(this);
        }

        CompletableFuture<Void> run() {
            MinecraftForge.EVENT_BUS.register(observer);
            CompletableFuture<Void> work;
            try {
                mount(true);
                selectMarkers(new BlockPos(1024, 160, 1024), false);
                selectMarkers(new BlockPos(1152, 160, 1024), true);
                objectChunks = new LinkedHashSet<>();
                Set<ChunkPos> neighbors = new LinkedHashSet<>();
                for (ObjectSpec spec : objects) {
                    objectChunks.add(spec.chunk());
                    for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++)
                        neighbors.add(new ChunkPos(spec.chunk().x + x, spec.chunk().z + z));
                }
                heldChunks = List.copyOf(neighbors);
                require(heldChunks.size() <= 36, "bounded target-only entity fixture");
                work = tickets.load(heldChunks)
                    .thenRunAsync(() -> checked(this::arrange), server)
                    .thenComposeAsync(ignored -> materialize(), server)
                    .thenRunAsync(() -> checked(this::verifyFirstEntry), server)
                    .thenComposeAsync(ignored -> removeAndRevisit(), server)
                    .thenComposeAsync(ignored -> closeTarget(), server)
                    .thenComposeAsync(ignored -> {
                        try {
                            mount(false); // real native region/entity-store reload, same local journals
                            return tickets.load(heldChunks);
                        } catch (Throwable error) { return CompletableFuture.failedFuture(error); }
                    }, server)
                    .thenComposeAsync(ignored -> materialize(), server)
                    .thenComposeAsync(ignored -> ticks(server, 20), server)
                    .thenRunAsync(() -> checked(() -> verifyNoReplenishment(true)), server);
            } catch (Throwable error) { work = CompletableFuture.failedFuture(error); }
            // Complete only after closing the fixture. No timeout wrapper that leaves upstream work running.
            return work.handleAsync((ignored, failure) ->
                closeTarget().handleAsync((closed, closeFailure) -> {
                    MinecraftForge.EVENT_BUS.unregister(observer);
                    if (failure != null) {
                        if (closeFailure != null && closeFailure != failure) failure.addSuppressed(closeFailure);
                        throw new CompletionException(failure);
                    }
                    if (closeFailure != null) throw new CompletionException(closeFailure);
                    observer.verify();
                    System.out.println("BETA6_END_ENTITIES_PASS sentry=1 frame=1 skipped=2 revisit=save-close-remount");
                    return (Void)null;
                }, server), server).thenCompose(future -> future);
        }

        void mount(boolean create) throws Exception {
            level = WorldMountAdapter.mount(server, id, UniverseDimension.END, seed, root, create,
                target -> ParallelEndService.bind(target, prepared));
            require(ParallelEndService.bound(level), "entity target uses real End service binding");
            tickets = new Tickets(level);
        }

        void selectMarkers(BlockPos origin, boolean skipped) {
            var piece = new EndCityPieces.EndCityPiece(level.getStructureManager(), "ship", origin, Rotation.NONE, true);
            CompoundTag start = new CompoundTag();
            start.putString("id", "minecraft:end_city");
            ListTag children = new ListTag();
            children.add(piece.createTag(StructurePieceSerializationContext.fromLevel(level)));
            start.put("Children", children);
            var bounds = piece.getBoundingBox();
            List<ParallelEndCity.Marker> markers = new ArrayList<>();
            for (int x = bounds.minX() >> 4; x <= bounds.maxX() >> 4; x++)
                for (int z = bounds.minZ() >> 4; z <= bounds.maxZ() >> 4; z++)
                    markers.addAll(ParallelEndCity.markers(level.getStructureManager(), List.of(start), new ChunkPos(x, z)));
            var frameMarker = markers.stream().filter(marker -> marker.type().equals("frame")).findFirst().orElseThrow();
            var sentryMarker = markers.stream().filter(marker -> marker.type().equals("sentry")
                && marker.position().distSqr(frameMarker.position()) > 36).findFirst().orElseThrow();
            for (var marker : List.of(frameMarker, sentryMarker)) {
                require(!ParallelEndService.inFrozenArena(new ChunkPos(marker.position())), "real ship marker outside arena");
                objects.add(new ObjectSpec(marker.type(), marker.position(), marker.facing(), UUID.randomUUID(), skipped));
            }
        }

        void arrange() throws Exception {
            for (ObjectSpec spec : objects) {
                // Minimal copied-terrain fixture; no synthetic entity is added here.
                for (BlockPos pos : BlockPos.betweenClosed(spec.position().offset(-2, -2, -2),
                        spec.position().offset(2, 2, 2))) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
                if (!spec.skipped()) attach(spec);
                require(attachable(spec) != spec.skipped(), "fixture has intended attachment validity: " + spec);
                require(level.getEntity(spec.id()) == null, "no local entity before materialization");
            }
            for (ChunkPos chunk : objectChunks) {
                CompoundTag record = new CompoundTag();
                record.putInt("Schema", 1);
                record.putUUID("Universe", id);
                record.putLong("Chunk", chunk.toLong());
                record.putBoolean("Empty", false);
                ListTag entries = new ListTag();
                for (ObjectSpec spec : objects) if (spec.chunk().equals(chunk)) {
                    CompoundTag entry = new CompoundTag();
                    entry.putString("Type", spec.type());
                    entry.putLong("Position", spec.position().asLong());
                    entry.putUUID("LocalUUID", spec.id());
                    if (spec.type().equals("frame")) {
                        entry.putByte("Facing", (byte)spec.facing().get3DDataValue());
                        entry.put("Item", elytra.save(new CompoundTag()));
                        entry.putByte("ItemRotation", (byte)3);
                    }
                    entries.add(entry);
                }
                record.put("Objects", entries);
                write(recordPath("city", chunk), record);
            }
        }

        void attach(ObjectSpec spec) {
            BlockPos support = spec.type().equals("sentry") ? spec.position().below()
                : spec.position().relative(spec.facing().getOpposite());
            level.setBlock(support, Blocks.PURPUR_BLOCK.defaultBlockState(), 2);
        }

        boolean attachable(ObjectSpec spec) {
            if (spec.type().equals("frame")) return new ItemFrame(level, spec.position(), spec.facing()).survives();
            Shulker candidate = EntityType.SHULKER.create(level);
            require(candidate != null && (Object)candidate instanceof ParallelEndAccess.Sentry, "real Shulker Mixin installed");
            candidate.setPos(spec.position().getX() + .5, spec.position().getY(), spec.position().getZ() + .5);
            var access = (ParallelEndAccess.Sentry)(Object)candidate;
            for (Direction face : Direction.values()) if (access.rtaddon$endCanStay(spec.position(), face)) return true;
            return false;
        }

        CompletableFuture<Void> materialize() {
            try {
                for (ChunkPos pos : objectChunks) {
                    LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
                    require(chunk != null, "real loaded target chunk " + pos);
                    ParallelEndService.materialize(chunk);
                }
                return until(server, "actual End entity journals complete", 200, () -> {
                    ParallelEndService.tick(level);
                    observer.verify();
                    for (ChunkPos pos : objectChunks)
                        if (!Files.isRegularFile(recordPath("city-materialized", pos))
                            || !read(recordPath("city-materialized", pos)).getBoolean("Complete")) return false;
                    return true;
                });
            } catch (Throwable failure) { return CompletableFuture.failedFuture(failure); }
        }

        void verifyFirstEntry() throws Exception {
            observer.verify();
            for (ObjectSpec spec : objects) {
                CompoundTag entry = journalObject(spec);
                require(entry.getBoolean("Claimed"), "every object has durable claim");
                require(entry.getBoolean("Skipped") == spec.skipped(), "damaged attachment gets terminal skip");
                Entity entity = level.getEntity(spec.id());
                if (spec.skipped()) {
                    require(entity == null && observer.joins.getOrDefault(spec.id(), 0) == 0, "skipped object never entered target");
                } else {
                    require(observer.joins.getOrDefault(spec.id(), 0) == 1, "one actual Forge entity admission");
                    require(entity != null && entity.blockPosition().equals(spec.position()), "local UUID and native marker position");
                    if (spec.type().equals("sentry")) {
                        require(entity instanceof Shulker, "actual target Sentry");
                        sentry = (Shulker)entity;
                    } else {
                        require(entity instanceof ItemFrame, "actual target frame");
                        frame = (ItemFrame)entity;
                        require(frame.getItem().save(new CompoundTag()).equals(elytra.save(new CompoundTag())), "full elytra NBT");
                        require(frame.getRotation() == 3 && frame.survives(), "native frame orientation/attachment");
                    }
                }
            }
            require(sentry != null && frame != null, "both native entity types materialized");
            for (ChunkPos pos : objectChunks) committed.put(pos, read(recordPath("city-materialized", pos)));
            System.out.println("BETA6_END_ENTITIES_CHECK actual-sentry-frame-entry-and-invalid-attachment-skip");
        }

        CompletableFuture<Void> removeAndRevisit() {
            // Native kill, not a rewritten journal. Removing the elytra first also tests an empty surviving frame.
            sentry.kill();
            frame.setItem(ItemStack.EMPTY);
            for (ObjectSpec spec : objects) if (spec.skipped()) {
                attach(spec);
                require(attachable(spec), "repair makes skipped attachment valid, without clearing its journal");
            }
            return until(server, "killed sentry removed", 100, () -> sentry.isRemoved())
                .thenComposeAsync(ignored -> materialize(), server)
                .thenComposeAsync(ignored -> ticks(server, 20), server)
                .thenRunAsync(() -> checked(() -> {
                    verifyNoReplenishment(false);
                    frame.kill();
                }), server)
                .thenComposeAsync(ignored -> until(server, "taken-down frame removed", 100, () -> frame.isRemoved()), server);
        }

        void verifyNoReplenishment(boolean frameRemoved) throws Exception {
            observer.verify();
            for (ObjectSpec spec : objects) {
                Entity entity = level.getEntity(spec.id());
                if (!spec.skipped() && spec.type().equals("frame") && !frameRemoved)
                    require(entity instanceof ItemFrame surviving && surviving.getItem().isEmpty(), "taken elytra not replenished");
                else require(entity == null || entity.isRemoved(), "killed/removed/skipped entity not respawned " + spec);
                require(observer.joins.getOrDefault(spec.id(), 0) == (spec.skipped() ? 0 : 1),
                    "no duplicate or respawn admission event");
            }
            for (ChunkPos pos : objectChunks)
                require(read(recordPath("city-materialized", pos)).equals(committed.get(pos)), "completed journal never rewritten");
            System.out.println("BETA6_END_ENTITIES_CHECK no-replenishment frameRemoved=" + frameRemoved);
        }

        CompoundTag journalObject(ObjectSpec spec) throws Exception {
            CompoundTag record = read(recordPath("city-materialized", spec.chunk()));
            for (Tag raw : record.getList("Objects", Tag.TAG_COMPOUND)) {
                CompoundTag entry = (CompoundTag)raw;
                if (entry.hasUUID("LocalUUID") && entry.getUUID("LocalUUID").equals(spec.id())) return entry;
            }
            throw new AssertionError("BETA6_END missing journal identity " + spec.id());
        }

        Path recordPath(String directory, ChunkPos chunk) {
            return prepared.endRoot().resolve("parallel-end").resolve(directory).resolve(chunk.x + "." + chunk.z + ".dat");
        }

        CompletableFuture<Void> closeTarget() {
            if (level == null) return CompletableFuture.completedFuture(null);
            if (tickets != null) { tickets.close(); tickets = null; }
            return until(server, "entity target drain before close", 1200,
                () -> level.players().isEmpty() && !MirrorChunkPipeline.busy(level)
                    && !ParallelEndAdmission.busy(level) && !ParallelEndService.busy(level) && !UniversePortals.busy(level))
                .thenRunAsync(() -> checked(() -> {
                    CompoundTag host = fight(server.getWorldData().endDragonFightData());
                    WorldMountAdapter.close(server, id);
                    UniverseRuntime.get(server).storage().closed(id);
                    level = null;
                    require(fight(server.getWorldData().endDragonFightData()).equals(host), "fixture close preserves host fight");
                }), server);
        }
    }

    /** Confirms the production journal is claimed BEFORE addFreshEntity exposes the entity to Forge. */
    public static final class Observer {
        private final Fixture fixture;
        final Map<UUID, Integer> joins = new LinkedHashMap<>();
        Throwable failure;
        private Observer(Fixture fixture) { this.fixture = fixture; }
        @SubscribeEvent public void joined(EntityJoinLevelEvent event) {
            if (event.getLevel() != fixture.level) return;
            ObjectSpec spec = fixture.objects.stream().filter(object -> object.id().equals(event.getEntity().getUUID()))
                .findFirst().orElse(null);
            if (spec == null) return;
            try {
                require(!spec.skipped(), "invalid attachment admitted an entity");
                CompoundTag entry = fixture.journalObject(spec);
                require(entry.getBoolean("Claimed") && !entry.getBoolean("Skipped"), "durable claim precedes Forge admission");
                joins.merge(spec.id(), 1, Integer::sum);
                if (event.getEntity() instanceof Shulker shulker) {
                    shulker.setNoAi(true); // Keep the controlled actor at its marker; production created it.
                    shulker.setPersistenceRequired();
                }
            } catch (Throwable error) { failure = error; }
        }
        void verify() {
            if (failure != null) throw new AssertionError("BETA6_END entity admission witness failed", failure);
        }
    }

    @FunctionalInterface private interface Checked { void run() throws Exception; }
    private static void checked(Checked action) {
        try { action.run(); }
        catch (Exception error) { throw new CompletionException(error); }
    }
}
