package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.mixin.ParallelPortalEntityAccess;
import cn.zzydd.ricktechnology.addon.network.UniverseNetwork;
import net.minecraft.BlockUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.portal.PortalInfo;
import net.minecraft.world.level.portal.PortalShape;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.ITeleporter;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * Vanilla portal geometry/POIs, preceded by nonblocking FULL tickets. Identity stays real: no
 * global END/NETHER key impersonation. Linked: ParallelNetherPortalMixin, ParallelVanillaPortalMixin,
 * UniverseRespawns and UniverseRuntime's busy check. Only committed transfers grant visits.
 */
@Mod.EventBusSubscriber(modid = RickTechnologyAddon.ID)
public final class UniversePortals {
    private static final int MAX_REQUESTS = 8, TICK_REQUESTS = 8, MAX_RADIUS = 160;
    private static final int MAX_PENDING = 16, TOTAL_PENDING = 32, TICK_HOLDS = 128;
    private static final long TIMEOUT = 12000;
    private static final TicketType<UUID> TICKET = TicketType.create("rick_addon_universe_travel", Comparator.comparing(UUID::toString));
    private static final Map<MinecraftServer, List<Area>> AREAS = new IdentityHashMap<>();
    private static final Map<Entity, Request> REQUESTS = new IdentityHashMap<>();
    private static final Map<Entity, Request> CANCELLED = new IdentityHashMap<>();
    private record Request(ServerLevel from, BlockPos entrance, UniverseDimension to, long started,
                           long id, boolean endPortal, PortalPreparationTrace trace) { }
    private UniversePortals() { }

    /** Linked: ParallelPortalIgnitionMixin; the shared fire helper previously recognized native keys only. */
    public static boolean canIgnite(Level level) {
        UniverseDimension dimension = UniverseDimension.of(level);
        return WorldMountAdapter.id(level) != null
            && (dimension == UniverseDimension.OVERWORLD || dimension == UniverseDimension.NETHER)
            && (level.isClientSide || level instanceof ServerLevel server && WorldMountAdapter.owns(server));
    }

    public static UniverseDimension netherTarget(UniverseDimension from) {
        return from == UniverseDimension.NETHER ? UniverseDimension.OVERWORLD : UniverseDimension.NETHER;
    }
    public static double coordinateScale(UniverseDimension from, UniverseDimension to) {
        return (from == UniverseDimension.NETHER ? 8D : 1D) / (to == UniverseDimension.NETHER ? 8D : 1D);
    }
    /** Used only inside vanilla's portal tick. Its original waiting/cooldown/passenger checks remain. */
    public static ServerLevel netherLookup(Entity entity, MinecraftServer server, net.minecraft.resources.ResourceKey<Level> original) {
        return WorldMountAdapter.id(entity.level()) != null ? (ServerLevel) entity.level() : server.getLevel(original);
    }
    public static void nether(Entity entity) {
        if (!(entity.level() instanceof ServerLevel from) || !WorldMountAdapter.owns(from)) return;
        if (!from.getServer().isNetherEnabled() || entity.isPassenger()) return;
        BlockPos entrance = ((ParallelPortalEntityAccess) entity).rtaddon$portalEntrance();
        if (entrance == null) return;
        start(entity, from, entrance, netherTarget(UniverseDimension.of(from)), false);
    }
    public static void end(Entity entity, BlockPos entrance) {
        if (!(entity.level() instanceof ServerLevel from) || !WorldMountAdapter.owns(from) || !entity.canChangeDimensions()) return;
        if (UniverseDimension.of(from) == UniverseDimension.END && entity instanceof ServerPlayer player) {
            UniverseRespawns.endExit(player);
            return;
        }
        start(entity, from, entrance, UniverseDimension.of(from) == UniverseDimension.END
            ? UniverseDimension.OVERWORLD : UniverseDimension.END, true);
    }
    private static void start(Entity entity, ServerLevel from, BlockPos entrance, UniverseDimension to, boolean endPortal) {
        if (REQUESTS.containsKey(entity) || CANCELLED.containsKey(entity)) return;
        MinecraftServer server = from.getServer();
        if (REQUESTS.keySet().stream().filter(e -> e.getServer() == server).count() >= MAX_REQUESTS) return;
        UUID id = WorldMountAdapter.id(from);
        var entry = UniverseCatalog.get(server).get(id);
        if (entry == null || !entry.exists() || entry.blocked()) return;
        long traceId = Diagnostics.nextTrace();
        Request request = new Request(from, entrance.immutable(), to, server.getTickCount(),
            traceId, endPortal, PortalPreparationTrace.begin(traceId));
        REQUESTS.put(entity, request);
        if (entity instanceof ServerPlayer player) UniverseNetwork.portalWait(player, request.id(), true);
        request.trace().stage("begin", from, "target", to);
        var runtime = UniverseRuntime.get(server);
        var centerBlock = runtime.catalog().borderCenter(id);
        BlockPos estimate = to == UniverseDimension.END ? ServerLevel.END_SPAWN_POINT
            : endPortal ? new BlockPos(centerBlock.x(), 0, centerBlock.z())
            : netherPosition(entity, to, runtime.bounds(id, to));
        BooleanSupplier alive = () -> valid(entity, request, endPortal);
        // Preparation mounts only the requested child; it never synchronously loads a chunk.
        runtime.prepare(id, to, new ChunkPos(estimate)).thenComposeAsync(target -> {
            if (!alive.getAsBoolean()) return CompletableFuture.failedFuture(new IllegalStateException("CANCELLED"));
            request.trace().stage("dimension-ready", target);
            BlockPos center = targetPosition(entity, target, to, endPortal);
            int radius = preparationRadius(to, endPortal);
            return load(target, center, radius, alive).thenComposeAsync(destination -> {
                request.trace().stage("destination-full", target, "radius", radius);
                return load(from, entrance, endPortal ? 0 : 21, alive).handleAsync((source, failure) -> {
                    try (destination; source) {
                        if (failure != null) throw new java.util.concurrent.CompletionException(failure);
                        if (!alive.getAsBoolean()) return (Entity) null;
                        request.trace().stage("transfer-start", target);
                        Entity result = transfer(entity, target, center, endPortal);
                        request.trace().stage("transfer-end", target, "success", result != null);
                        return result;
                    }
                }, server);
            }, server);
        }, server).whenCompleteAsync((arrived, failure) -> {
            finishRequest(entity, request);
            request.trace().stage(failure == null && arrived != null ? "complete" : "cancel-or-fail", from);
            if (failure != null) {
                Throwable cause = failure;
                while (cause instanceof java.util.concurrent.CompletionException && cause.getCause() != null) cause = cause.getCause();
                var rejection = ParallelChunkUnavailable.find(failure, from);
                if (cause instanceof IllegalStateException && Set.of("CANCELLED", "TRAVEL_CANCELLED", "TRAVEL_BUSY", "STOPPING",
                        "MISSING_OR_BLOCKED", "WORLD_RECOVERING").contains(cause.getMessage())
                        || rejection != null && rejection.expected())
                    Diagnostics.debug("UNIVERSE_PORTAL_CANCELLED", "entity", entity.getUUID(), "target", to, "reason", cause.toString());
                else Diagnostics.error("UNIVERSE_PORTAL_FAILED", failure, "entity", entity.getUUID(), "target", to);
            } else if (arrived != null) {
                Diagnostics.info("UNIVERSE_PORTAL_TRAVEL", "entity", arrived.getUUID(), "universe", id, "dimension", to);
            }
        }, server);
    }
    /** Native search: 16 Nether / 128 Overworld; native rectangles extend at most 21 blocks.
     * End uses only its 5x5 platform, not a Nether POI search. Never reduce native search distance. */
    public static int preparationRadius(UniverseDimension to, boolean endPortal) {
        return endPortal ? 16 : (to == UniverseDimension.NETHER ? 16 : 128) + 21;
    }
    private static void finishRequest(Entity entity, Request request) {
        if (REQUESTS.remove(entity, request) && entity instanceof ServerPlayer player)
            UniverseNetwork.portalWait(player, request.id(), false);
    }
    /** Sender authentication comes from UniverseNetwork; clients cannot cancel another entity/request. */
    public static void cancel(ServerPlayer player, long id) {
        Request request = REQUESTS.get(player);
        if (request == null || request.id() != id) return;
        CANCELLED.put(player, request);
        finishRequest(player, request);
    }
    @SubscribeEvent public static void hurt(net.minecraftforge.event.entity.living.LivingHurtEvent event) {
        // Do not leave a loading screen hiding a real attack, and do not grant invulnerability.
        if (event.getEntity() instanceof ServerPlayer player && event.getAmount() > 0) {
            Request request = REQUESTS.get(player);
            if (request != null) cancel(player, request.id());
        }
    }
    private static boolean valid(Entity entity, Request request, boolean endPortal) {
        MinecraftServer server = request.from().getServer();
        if (REQUESTS.get(entity) != request || entity.isRemoved() || !entity.isAlive() || entity.level() != request.from()
                || server.getTickCount() - request.started() > TIMEOUT || entity.isPassenger()
                || endPortal && !entity.canChangeDimensions()) return false;
        var entry = UniverseCatalog.get(server).get(WorldMountAdapter.id(request.from()));
        if (entry == null || !entry.exists() || entry.blocked() || entry.state() == UniverseCatalog.State.DRAINING) return false;
        if (entity instanceof ServerPlayer player && server.getPlayerList().getPlayer(player.getUUID()) != player) return false;
        if (entity.position().distanceToSqr(Vec3.atCenterOf(request.entrance())) > 64) return false;
        var chunk = request.from().getChunkSource().getChunkNow(request.entrance().getX() >> 4, request.entrance().getZ() >> 4);
        return chunk != null && chunk.getBlockState(request.entrance()).is(endPortal ? Blocks.END_PORTAL : Blocks.NETHER_PORTAL);
    }
    public static BlockPos targetPosition(Entity entity, ServerLevel target, UniverseDimension to, boolean endPortal) {
        if (to == UniverseDimension.END) return ServerLevel.END_SPAWN_POINT;
        if (endPortal) {
            // Vanilla queries a heightmap when the inherited spawn is outside our shifted wall.
            // Prepare that column first so a non-player End return never forces a synchronous load.
            var data = target.getLevelData();
            var spawn = new BlockPos(data.getXSpawn(), data.getYSpawn(), data.getZSpawn());
            var wall = target.getWorldBorder();
            return wall.isWithinBounds(spawn) ? spawn : BlockPos.containing(wall.getCenterX(), 0, wall.getCenterZ());
        }
        return netherPosition(entity, to, UniverseBorders.Bounds.of(target.getWorldBorder()));
    }
    private static BlockPos netherPosition(Entity entity, UniverseDimension to, UniverseBorders.Bounds border) {
        double scale = coordinateScale(UniverseDimension.of(entity.level()), to);
        return BlockPos.containing(
            UniverseBorders.portalCoordinate(entity.getX() * scale, border.minX(), border.maxX()),
            entity.getY(),
            UniverseBorders.portalCoordinate(entity.getZ() * scale, border.minZ(), border.maxZ()));
    }
    private static Entity transfer(Entity entity, ServerLevel target, BlockPos center, boolean endPortal) {
        PortalInfo info;
        if (endPortal) {
            boolean enteringEnd = UniverseDimension.of(target) == UniverseDimension.END;
            if (!enteringEnd) center = target.getSharedSpawnPos();
            info = new PortalInfo(new Vec3(center.getX() + .5, center.getY() - (enteringEnd && entity instanceof ServerPlayer ? 1 : 0),
                center.getZ() + .5), enteringEnd ? Vec3.ZERO : entity.getDeltaMovement(),
                enteringEnd ? 90F : entity.getYRot(), enteringEnd ? 0F : entity.getXRot());
        } else {
            var source = entity.level();
            BlockPos entrance = ((ParallelPortalEntityAccess) entity).rtaddon$portalEntrance();
            var state = source.getBlockState(entrance);
            Direction.Axis axis = state.getOptionalValue(NetherPortalBlock.AXIS).orElse(Direction.Axis.X);
            var exit = target.getPortalForcer().findPortalAround(center, UniverseDimension.of(target) == UniverseDimension.NETHER, target.getWorldBorder());
            // Vanilla non-player entities search existing portals; only players create one.
            if (exit.isEmpty() && entity instanceof ServerPlayer) exit = target.getPortalForcer().createPortal(center, axis);
            if (exit.isEmpty()) return null; // Never remove a ServerPlayer for a null PortalInfo.
            Vec3 relative = new Vec3(.5, 0, 0);
            if (state.hasProperty(BlockStateProperties.HORIZONTAL_AXIS)) {
                var sourceRectangle = BlockUtil.getLargestRectangleAround(entrance, axis, 21, Direction.Axis.Y, 21,
                    pos -> source.getBlockState(pos) == state);
                relative = PortalShape.getRelativePosition(sourceRectangle, axis, entity.position(), entity.getDimensions(entity.getPose()));
            }
            info = PortalShape.createPortalInfo(target, exit.get(), axis, relative, entity,
                entity.getDeltaMovement(), entity.getYRot(), entity.getXRot());
        }
        return ((ParallelPortalEntityAccess) entity).rtaddon$changeDimension(target,
            fixed(info, endPortal && UniverseDimension.of(target) == UniverseDimension.END));
    }
    /** Concrete info avoids Forge's vanilla native-key branches, while its travel event/movement stay intact. */
    public static ITeleporter fixed(PortalInfo info, boolean endPlatform) {
        return new ITeleporter() {
            @Override public PortalInfo getPortalInfo(Entity entity, ServerLevel destination, Function<ServerLevel, PortalInfo> vanilla) { return info; }
            @Override public Entity placeEntity(Entity entity, ServerLevel current, ServerLevel destination, float yaw, Function<Boolean, Entity> reposition) {
                if (endPlatform) ServerLevel.makeObsidianPlatform(destination);
                return reposition.apply(false);
            }
            @Override public boolean isVanilla() { return false; }
        };
    }
    /**
     * FULL publication wait shared with respawn. Callers retain and close the lease through placement.
     * Eight cold tickets/tick globally; <=16 incomplete per area / 32 total, 128 hot holds/tick.
     * Bounded square, deadline, cancellation, no getChunkFuture/join.
     */
    public static CompletableFuture<Area> load(ServerLevel level, BlockPos center, int radius, BooleanSupplier valid) {
        WorldMountAdapter.requireServerThread(level.getServer());
        if (radius < 0 || radius > MAX_RADIUS) throw new IllegalArgumentException("Travel area exceeds bound");
        List<Area> areas = AREAS.computeIfAbsent(level.getServer(), ignored -> new ArrayList<>());
        if (areas.size() >= MAX_REQUESTS * 2) return CompletableFuture.failedFuture(new IllegalStateException("TRAVEL_BUSY"));
        Area area = new Area(level, center, radius, valid);
        areas.add(area);
        return area.ready;
    }
    public static boolean busy(ServerLevel level) {
        return AREAS.getOrDefault(level.getServer(), List.of()).stream().anyMatch(a -> !a.closed && a.level == level)
            || REQUESTS.values().stream().anyMatch(r -> r.from() == level) || UniverseRespawns.busy(level);
    }
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        // Queued mount waits have no Area yet. Do not let a departed entity retain its source forever.
        // Snapshot keys, not IdentityHashMap's live entry views: completion removes/reorders entries.
        for (Entity entity : List.copyOf(REQUESTS.keySet())) {
            Request request = REQUESTS.get(entity);
            if (request == null || request.from().getServer() != event.getServer()) continue;
            if (!valid(entity, request, request.endPortal())) finishRequest(entity, request);
            else request.trace().progress("preparing", request.from(), 0, 0, 0);
        }
        CANCELLED.entrySet().removeIf(row -> row.getValue().from().getServer() == event.getServer()
            && (row.getKey().isRemoved() || !row.getKey().isAlive() || row.getKey().level() != row.getValue().from()
                || row.getKey().position().distanceToSqr(Vec3.atCenterOf(row.getValue().entrance())) > 64
                || row.getKey() instanceof ServerPlayer p && event.getServer().getPlayerList().getPlayer(p.getUUID()) != p));
        var areas = AREAS.get(event.getServer());
        if (areas == null) return;
        int budget = TICK_REQUESTS, holds = TICK_HOLDS;
        int totalPending = areas.stream().mapToInt(a -> a.pending.size()).sum();
        for (Area area : List.copyOf(areas)) {
            if (area.closed) continue;
            if (event.getServer().getTickCount() - area.started > TIMEOUT || !area.valid.getAsBoolean()
                    || event.getServer().getLevel(area.level.dimension()) != area.level || ParallelRecovery.recovering(area.level)) {
                area.fail(new IllegalStateException("TRAVEL_CANCELLED")); continue;
            }
            try {
                int before = area.pending.size();
                area.pending.removeIf(pos -> area.level.getChunkSource().getChunkNow(pos.x, pos.z) != null);
                totalPending -= before - area.pending.size();
                while (holds > 0 && area.requested < area.chunks.size()) {
                    ChunkPos pos = area.chunks.get(area.requested);
                    boolean cold = area.level.getChunkSource().getChunkNow(pos.x, pos.z) == null;
                    if (cold && (budget <= 0 || area.pending.size() >= MAX_PENDING || totalPending >= TOTAL_PENDING)) break;
                    area.level.getChunkSource().addRegionTicket(TICKET, pos, 0, area.ticket);
                    area.requested++; holds--;
                    if (cold) { budget--; totalPending++; area.pending.add(pos); }
                }
                if (area.requested == area.chunks.size() && area.pending.isEmpty() && !area.ready.isDone()) {
                    area.trace.stage("area-full", area.level, "chunks", area.chunks.size());
                    area.ready.complete(area);
                }
                if (!area.ready.isDone())
                    area.trace.progress("area-wait", area.level, area.requested, area.pending.size(), area.chunks.size());
            } catch (RuntimeException failure) {
                area.fail(failure);
                // The task owns its ticket cleanup, not unrelated Minecraft/third-party failures.
                if (ParallelChunkUnavailable.find(failure, area.level) == null) throw failure;
            }
        }
        areas.removeIf(a -> a.closed);
        if (areas.isEmpty()) AREAS.remove(event.getServer());
    }
    @SubscribeEvent public static void stopping(ServerStoppingEvent event) { clear(event.getServer()); }
    public static void forget(Entity entity) {
        Request request = REQUESTS.get(entity);
        if (request != null) finishRequest(entity, request);
        CANCELLED.remove(entity);
    }
    public static void clear(MinecraftServer server) {
        var areas = AREAS.remove(server);
        if (areas != null) for (Area area : List.copyOf(areas)) area.fail(new IllegalStateException("STOPPING"));
        for (Entity entity : List.copyOf(REQUESTS.keySet())) {
            Request request = REQUESTS.get(entity);
            if (request != null && request.from().getServer() == server) finishRequest(entity, request);
        }
        CANCELLED.entrySet().removeIf(row -> row.getValue().from().getServer() == server);
        UniverseRespawns.clear(server);
    }
    public static final class Area implements AutoCloseable {
        private final ServerLevel level;
        private final UUID ticket = UUID.randomUUID();
        private final List<ChunkPos> chunks = new ArrayList<>();
        private final Set<ChunkPos> pending = new LinkedHashSet<>();
        private final PortalPreparationTrace trace = PortalPreparationTrace.begin();
        private final BooleanSupplier valid;
        private final long started;
        private final CompletableFuture<Area> ready = new CompletableFuture<>();
        private int requested;
        private boolean closed;
        private Area(ServerLevel level, BlockPos center, int radius, BooleanSupplier valid) {
            this.level = level; this.valid = valid; started = level.getServer().getTickCount();
            for (int x = (center.getX() - radius) >> 4; x <= (center.getX() + radius) >> 4; x++)
                for (int z = (center.getZ() - radius) >> 4; z <= (center.getZ() + radius) >> 4; z++) chunks.add(new ChunkPos(x, z));
            ChunkPos origin = new ChunkPos(center);
            chunks.sort(Comparator.comparingInt(pos -> Math.max(Math.abs(pos.x - origin.x), Math.abs(pos.z - origin.z))));
            trace.stage("area-start", level, "radius", radius, "chunks", chunks.size());
        }
        public ServerLevel level() { return level; }
        private void fail(Throwable failure) { close(); ready.completeExceptionally(failure); }
        @Override public void close() {
            if (closed) return;
            closed = true;
            if (level.getServer().getLevel(level.dimension()) == level)
                for (int i = 0; i < requested; i++) level.getChunkSource().removeRegionTicket(TICKET, chunks.get(i), 0, ticket);
            pending.clear();
        }
    }
}
