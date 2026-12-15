package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.api.HuntWorlds.Availability;
import cn.zzydd.ricktechnology.addon.api.HuntWorlds.Residence;
import cn.zzydd.ricktechnology.addon.api.HuntWorlds.ResidenceSearch;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.saveddata.SavedData;

/** At most one native parcel per newly discovered parallel universe. No draw for older worlds. */
public final class SmithResidence {
    private static final String FILE = "rick_technology_addon_smith_residences";
    private static final String BUILT_SLICE = "smith_residence_slice";
    private static final ResourceLocation TEMPLATE = new ResourceLocation(RickTechnologyAddon.ID, "smith_residence");
    private static final BlockPos SIZE = new BlockPos(64, 28, 90);
    private static final BlockPos GARAGE = new BlockPos(18, 9, 56);
    private static final int SURFACE_OFFSET = 8;
    private static final int VERSION = 1;
    private static final int MAX_SITES = 12;
    private static final int SLOPE = 5;
    private static final int WAIT_LIMIT = 1200;
    private static final TicketType<ChunkPos> TICKET = TicketType.create("rtaddon_smith_residence",
        java.util.Comparator.comparingLong(ChunkPos::toLong));
    private static final Map<MinecraftServer, Job> ACTIVE = new WeakHashMap<>();
    private static final Map<MinecraftServer, Integer> NEXT = new WeakHashMap<>();

    private SmithResidence() {}

    static void discovered(MinecraftServer server, UniverseCatalog.Entry entry) {
        Data data = data(server);
        if (data.rows.containsKey(entry.id())) return;
        int roll = new Random(entry.id().getMostSignificantBits() ^ entry.id().getLeastSignificantBits()).nextInt(10);
        var plan = new Plan(roll == 0 ? State.SKIPPED : State.SURVEY);
        data.rows.put(entry.id(), plan);
        data.setDirty();
        Diagnostics.debug("SMITH_RESIDENCE_DRAW", "universe", entry.id(), "kind", entry.kind(), "placedCandidate", roll != 0);
    }

    public static Optional<Residence> residence(ServerLevel level) {
        var id = WorldMountAdapter.mountedId(level);
        if (id == null || UniverseDimension.of(level) != UniverseDimension.OVERWORLD) return Optional.empty();
        WorldMountAdapter.requireServerThread(level.getServer());
        return locate(level.getServer(), id).placed();
    }

    static boolean legacyLab(MinecraftServer server, UUID id) {
        var plan = data(server).rows.get(id);
        return plan != null && plan.state == State.PLACED && !plan.research;
    }

    // Query the published plan by universe UUID, including from its Nether or End.
    public static ResidenceSearch locate(MinecraftServer server, UUID id) {
        WorldMountAdapter.requireServerThread(server);
        Plan plan = data(server).rows.get(id);
        if (plan == null || plan.state != State.PLACED)
            return new ResidenceSearch(plan != null && plan.state != State.SKIPPED, Optional.empty());
        return new ResidenceSearch(false, Optional.of(new Residence(id, plan.version, plan.origin, plan.rotation,
            transform(GARAGE, plan.rotation).offset(plan.origin))));
    }

    public static boolean reserved(ServerLevel level, ChunkPos chunk) {
        var id = WorldMountAdapter.mountedId(level);
        if (id == null || UniverseDimension.of(level) != UniverseDimension.OVERWORLD) return false;
        WorldMountAdapter.requireServerThread(level.getServer());
        var runtime = UniverseRuntime.get(level.getServer());
        var plan = data(level.getServer()).rows.get(id);
        if (plan == null || plan.state == State.SKIPPED) return false;
        return parcel(runtime, id, plan).map(area -> area.chunks().contains(chunk)).orElse(false);
    }

    static boolean busy(ServerLevel level) {
        var job = ACTIVE.get(level.getServer());
        return job != null && job.level == level;
    }

    static void tick(MinecraftServer server, UniverseRuntime runtime) {
        int tick = server.getTickCount();
        Job active = ACTIVE.get(server);
        if (active != null) {
            var entry = runtime.catalog().get(active.id);
            if (entry == null || !entry.exists() || entry.state() == UniverseCatalog.State.DRAINING || entry.blocked()) {
                stop(server, active);
            } else {
                try {
                    if (advance(server, active, tick)) stop(server, active);
                } catch (RuntimeException failure) {
                    Diagnostics.error("SMITH_RESIDENCE_JOB_FAILED", failure, "universe", active.id, "state", active.plan.state);
                    if (active.plan.state != State.PLACING) retry(server, active.id, active.plan, "placement_error");
                    NEXT.put(server, tick + 600);
                    stop(server, active);
                }
            }
            return;
        }
        if (tick % 10 != 0 || tick < NEXT.getOrDefault(server, 0)) return;
        for (ServerLevel level : server.getAllLevels()) {
            UUID id = WorldMountAdapter.mountedId(level);
            if (id == null || UniverseDimension.of(level) != UniverseDimension.OVERWORLD) continue;
            var plan = data(server).rows.get(id);
            var entry = runtime.catalog().get(id);
            // Trial homes built with the original open LAB hatch get one check when their chunk is loaded.
            // A player's later manual changes always survive a revisit or a restart.
            if (plan != null && plan.state == State.PLACED && plan.research && !plan.hatchChecked
                    && entry!=null && entry.state()==UniverseCatalog.State.READY && !entry.blocked()
                    && ResearchResidence.closeOriginalHatch(level,plan.origin,plan.rotation)) {
                plan.hatchChecked=true;
                data(server).setDirty();
            }
            if (plan == null || plan.state == State.SKIPPED || plan.state == State.PLACED || entry == null
                    || entry.state() != UniverseCatalog.State.READY || entry.blocked()) continue;
            var plot = parcel(runtime, id, plan);
            if (plot.isEmpty()) {
                retry(server, id, plan, "border");
                continue;
            }
            var edge = plot.get().bounds();
            var border = level.getWorldBorder();
            if (!border.isWithinBounds(new BlockPos(edge.minX(), 64, edge.minZ()))
                    || !border.isWithinBounds(new BlockPos(edge.maxX(), 64, edge.maxZ()))) {
                if (plan.state != State.PLACING) retry(server, id, plan, "changed_border");
                continue;
            }
            ACTIVE.put(server, new Job(level, id, plan, plot.get(), tick,entry.theme()));
            return;
        }
    }

    private static boolean advance(MinecraftServer server, Job job, int tick) {
        var plan = job.plan;
        if (tick - job.started > WAIT_LIMIT) {
            if (plan.state != State.PLACING) retry(server, job.id, plan, "chunk_timeout");
            else NEXT.put(server, tick + 100);
            return true;
        }
        if (plan.state == State.SURVEY) {
            boolean pending = false;
            for (ChunkPos pos : job.plot.chunks()) {
                var availability = ParallelChunkSurvey.inspect(server, job.id, pos);
                if (availability == Availability.OCCUPIED) {
                    retry(server, job.id, plan, "preexisting_chunk");
                    return true;
                }
                pending |= availability == Availability.UNKNOWN;
            }
            if (pending) return false;
        }
        if (!job.admitted) {
            if (job.pressure != null && !job.pressure.isDone()) return false;
            if (job.pressure != null) job.pressure.getNow(null);
            if (!UniverseRuntime.reserveChunks(job.level, job.plot.chunks())) {
                if (job.pressure == null) {
                    // Same bounded save/sample retry as the other generation paths. No synchronous
                    // wait, reservation bypass, or new draw while pressure is being resolved.
                    job.pressure = MirrorChunkPipeline.refreshAdmission(job.level,
                            ((ParallelChunkOwner)job.level.getChunkSource().chunkMap).rtaddon$chunkExecutor());
                    return false;
                }
                NEXT.put(server, tick + 600);
                Diagnostics.debug("SMITH_RESIDENCE_ADMISSION_WAIT", "universe", job.id, "reason", UniverseRuntime.admissionFailure(job.level));
                return true;
            }
            job.admitted = true;
            if (plan.state == State.SURVEY) {
                plan.state = State.LOADING;
                plan.origin = job.plot.origin();
                plan.rotation = job.plot.rotation();
                plan.slope = job.plot.slope();
                data(server).setDirty();
            }
        }
        if (job.tickets.size() < job.plot.chunks().size()) {
            for (int work = 0; work < 3 && job.tickets.size() < job.plot.chunks().size(); work++) {
                ChunkPos pos = job.plot.chunks().get(job.tickets.size());
                job.level.getChunkSource().addRegionTicket(TICKET, pos, 0, pos);
                job.tickets.add(pos);
            }
            return false;
        }
        if (job.checkedAt < job.plot.chunks().size()) {
            ChunkPos pos = job.plot.chunks().get(job.checkedAt);
            LevelChunk chunk = job.level.getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk == null) {
                try {
                    ParallelChunkOwner.checkFullFailure(job.level, pos);
                } catch (ParallelChunkUnavailable failure) {
                    NEXT.put(server, tick + 600);
                    return true;
                }
                return false;
            }
            if (plan.state != State.PLACING) job.grade.sample(chunk);
            job.checkedAt++;
            return false;
        }
        if (plan.state != State.PLACING) {
            if (job.protectedAt == 0) {
                if (!SIZE.equals(job.level.getStructureManager().getOrCreate(TEMPLATE).getSize())) {
                    throw new IllegalStateException("Missing or incompatible Smith residence template");
                }
                job.surface = job.grade.surface(job.level);
            }
            if (job.protectedAt < job.plot.chunks().size()) {
                ChunkPos pos = job.plot.chunks().get(job.protectedAt);
                LevelChunk chunk = job.level.getChunkSource().getChunkNow(pos.x,pos.z);
                if (chunk == null) return false;
                String conflict = job.grade.conflict(chunk,job.surface);
                if (conflict != null) {
                    retry(server,job.id,plan,conflict);
                    return true;
                }
                job.protectedAt++;
                return false;
            }
            if (job.grade.visitor(job.level)) {
                retry(server,job.id,plan,"occupied_during_survey");
                return true;
            }
            plan.origin = job.plot.origin().atY(job.surface - SURFACE_OFFSET);
            // Freeze the furnishing policy before the first slice. A partially built legacy
            // residence resumes unchanged, even if the lab's chunk has not been written yet.
            plan.research = true;
            plan.hatchChecked = true;
            plan.state = State.PLACING;
            data(server).setDirty();
            Diagnostics.debug("SMITH_RESIDENCE_TERRAIN","universe",job.id,"attempt",plan.attempt+1,
                    "range",job.grade.range(),"water",job.grade.water(),"surface",job.surface);
        }
        if (job.placedAt < job.plot.chunks().size()) {
            ChunkPos pos = job.plot.chunks().get(job.placedAt);
            LevelChunk chunk = job.level.getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk == null || job.grade.visitor(job.level)) return false;
            if (place(job, chunk)) job.placedAt++;
            return false;
        }
        BlockPos garage = transform(GARAGE, plan.rotation).offset(plan.origin);
        if (!job.level.getBlockState(garage.below()).is(Blocks.SMOOTH_STONE)
                || !job.level.getBlockState(garage).isAir() || !job.level.getBlockState(garage.above()).isAir()) {
            Diagnostics.error("SMITH_RESIDENCE_GARAGE_INVALID", new IllegalStateException("Unexpected garage floor or headroom"),
                "universe", job.id, "garage", garage);
            plan.state = State.SKIPPED;
        } else {
            plan.state = State.PLACED;
            Diagnostics.info("SMITH_RESIDENCE_PLACED", "universe", job.id, "origin", plan.origin,
                "rotation", plan.rotation, "garage", garage, "template", VERSION,
                "newContainers",job.loot.assigned(),"withItems",job.loot.filled());
        }
        data(server).setDirty();
        return true;
    }

    private static boolean place(Job job, LevelChunk chunk) {
        var checkpoint = ParallelChunkState.state(chunk);
        if (checkpoint.getInt(BUILT_SLICE) == VERSION) return true;
        int surface = job.plan.origin.getY() + SURFACE_OFFSET;
        if (!job.grade.prepare(job.level,chunk,surface)) return false;
        int update = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        var pos = chunk.getPos();
        int minX=pos.getMinBlockX(),maxX=pos.getMaxBlockX(),minZ=pos.getMinBlockZ(),maxZ=pos.getMaxBlockZ();
        var clip = new BoundingBox(minX, job.level.getMinBuildHeight(), minZ, maxX, job.level.getMaxBuildHeight() - 1, maxZ);
        var settings = new StructurePlaceSettings().setRotation(job.plan.rotation).setRotationPivot(BlockPos.ZERO)
            .setIgnoreEntities(true).setKnownShape(true).setBoundingBox(clip);
        var template=job.level.getStructureManager().getOrCreate(TEMPLATE);
        if (template.placeInWorld(job.level, job.plan.origin, job.plan.origin, settings, RandomSource.create(0), update)) {
            // The inventory and the existing slice checkpoint belong to one chunk save. A placed
            // slice, including an old empty house, is never visited just to supply a container.
            if (job.plan.research) ResearchResidence.install(job.level, chunk, job.plan.origin, job.plan.rotation);
            job.loot.supply(template,job.plan.origin,settings,chunk,job.plan.research);
        }
        checkpoint.putInt(BUILT_SLICE, VERSION);
        chunk.setUnsaved(true);
        return true;
    }

    private static Optional<Plot> parcel(UniverseRuntime runtime, UUID id, Plan plan) {
        if (plan.state != State.SURVEY) return Optional.of(plot(plan.origin, plan.rotation, plan.slope));
        var random = new Random(id.getMostSignificantBits() ^ id.getLeastSignificantBits() ^ (0x534D495448L + plan.attempt));
        var rotation = Rotation.values()[random.nextInt(Rotation.values().length)];
        // Clamp the whole rotated property against the same translated wall used for admission.
        var wall = runtime.bounds(id, UniverseDimension.OVERWORLD);
        int margin = 8 + SLOPE;
        int minX = (int)Math.ceil(wall.minX()) + margin, maxX = (int)Math.floor(wall.maxX()) - margin;
        int minZ = (int)Math.ceil(wall.minZ()) + margin, maxZ = (int)Math.floor(wall.maxZ()) - margin;
        BlockPos span = transform(SIZE.offset(-1, -1, -1), rotation);
        int width = Math.abs(span.getX()) + 1, depth = Math.abs(span.getZ()) + 1;
        if (maxX - minX < width + 16 || maxZ - minZ < depth + 16) return Optional.empty();
        ChunkPos center = runtime.catalog().initialCenter(id);
        double angle = random.nextDouble() * Math.PI * 2;
        // A live portal's dependency halo occupied the first several 240-block sites in a
        // normal world. Leave room for the entire rotated property outside that halo.
        int distance = 512 + plan.attempt * 40;
        int x = Math.min(maxX - width, Math.max(minX, center.getMiddleBlockX() + (int)(Math.cos(angle) * distance) - width / 2));
        int z = Math.min(maxZ - depth, Math.max(minZ, center.getMiddleBlockZ() + (int)(Math.sin(angle) * distance) - depth / 2));
        var origin = new BlockPos(x - Math.min(span.getX(), 0), 0, z - Math.min(span.getZ(), 0));
        return Optional.of(plot(origin, rotation, SLOPE));
    }

    private static Plot plot(BlockPos origin, Rotation rotation, int slope) {
        BlockPos opposite = transform(SIZE.offset(-1, -1, -1), rotation).offset(origin);
        BoundingBox bounds = BoundingBox.fromCorners(origin, opposite).inflatedBy(slope);
        List<ChunkPos> chunks = new ArrayList<>();
        for (int x = bounds.minX() >> 4; x <= bounds.maxX() >> 4; x++)
            for (int z = bounds.minZ() >> 4; z <= bounds.maxZ() >> 4; z++) chunks.add(new ChunkPos(x, z));
        return new Plot(origin, rotation, bounds, chunks, slope);
    }

    private static BlockPos transform(BlockPos offset, Rotation rotation) {
        return StructureTemplate.transform(offset, Mirror.NONE, rotation, BlockPos.ZERO);
    }

    private static void retry(MinecraftServer server, UUID id, Plan plan, String reason) {
        plan.state = ++plan.attempt >= MAX_SITES ? State.SKIPPED : State.SURVEY;
        data(server).setDirty();
        Diagnostics.debug("SMITH_RESIDENCE_PLOT_REJECTED", "universe", id, "attempt", plan.attempt,
            "reason", reason, "state", plan.state);
    }

    private static void stop(MinecraftServer server, Job job) {
        for (ChunkPos pos : job.tickets) job.level.getChunkSource().removeRegionTicket(TICKET, pos, 0, pos);
        ACTIVE.remove(server);
    }

    static void deleted(MinecraftServer server, UUID id) {
        Data data = data(server);
        if (data.rows.remove(id) != null) data.setDirty();
    }

    static void detach(MinecraftServer server, UUID id) {
        var job = ACTIVE.get(server);
        if (job != null && id.equals(job.id)) stop(server, job);
    }

    static void stopped(MinecraftServer server) {
        ACTIVE.remove(server);
        NEXT.remove(server);
    }

    private enum State { SKIPPED, SURVEY, LOADING, PLACING, PLACED }
    private static final class Plan {
        State state;
        int attempt;
        int version = VERSION;
        int slope;
        boolean research, hatchChecked;
        BlockPos origin = BlockPos.ZERO;
        Rotation rotation = Rotation.NONE;
        Plan(State state) { this.state = state; }
    }
    private record Plot(BlockPos origin, Rotation rotation, BoundingBox bounds, List<ChunkPos> chunks, int slope) {}
    private static final class Job {
        final ServerLevel level;
        final UUID id;
        final Plan plan;
        final Plot plot;
        final int started;
        final List<ChunkPos> tickets = new ArrayList<>();
        final ResidenceTerrain grade;
        final ResidenceLoot loot;
        CompletableFuture<Void> pressure;
        boolean admitted;
        int checkedAt;
        int protectedAt;
        int surface;
        int placedAt;
        Job(ServerLevel level, UUID id, Plan plan, Plot plot, int started, UniverseCatalog.Theme theme) {
            this.level = level;
            this.id = id;
            this.plan = plan;
            this.plot = plot;
            this.grade = new ResidenceTerrain(plot.bounds(),plot.slope(),SURFACE_OFFSET);
            this.loot = new ResidenceLoot(id,theme);
            this.started = started;
        }
    }

    private static Data data(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(Data::load, Data::new, FILE);
    }
    private static final class Data extends SavedData {
        final Map<UUID, Plan> rows = new HashMap<>();
        @Override public CompoundTag save(CompoundTag tag) {
            var list = new ListTag();
            rows.forEach((id, plan) -> {
                var row = new CompoundTag();
                row.putUUID("id", id);
                row.putString("state", plan.state.name());
                row.putInt("attempt", plan.attempt);
                row.putInt("version", plan.version);
                row.putInt("slope", plan.slope);
                row.putBoolean("research", plan.research);
                row.putBoolean("hatchChecked",plan.hatchChecked);
                row.putLong("origin", plan.origin.asLong());
                row.putString("rotation", plan.rotation.name());
                list.add(row);
            });
            tag.put("worlds", list);
            return tag;
        }
        static Data load(CompoundTag tag) {
            var result = new Data();
            for (Tag value : tag.getList("worlds", Tag.TAG_COMPOUND)) {
                CompoundTag row = (CompoundTag)value;
                if (!row.hasUUID("id")) continue;
                try {
                    var plan = new Plan(State.valueOf(row.getString("state")));
                    plan.attempt = row.getInt("attempt");
                    plan.version = row.getInt("version");
                    plan.research = row.getBoolean("research");
                    plan.hatchChecked=row.getBoolean("hatchChecked");
                    // No skirt on an already reserved legacy parcel. Nothing beyond its
                    // previously surveyed footprint may be touched after a restart.
                    plan.slope = Math.min(SLOPE,Math.max(0,row.getInt("slope")));
                    plan.origin = BlockPos.of(row.getLong("origin"));
                    plan.rotation = Rotation.valueOf(row.getString("rotation"));
                    result.rows.put(row.getUUID("id"), plan);
                } catch (IllegalArgumentException malformed) {
                    Diagnostics.error("SMITH_RESIDENCE_DATA_INVALID", malformed, "universe", row.getUUID("id"));
                }
            }
            return result;
        }
    }
}
