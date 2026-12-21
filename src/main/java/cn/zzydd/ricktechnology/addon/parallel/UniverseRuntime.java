package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndService;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import cn.zzydd.ricktechnology.addon.server.FailureFeedback;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.storage.LevelResource;
import java.io.IOException;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** One server-thread owner for admission, preparation, references and world lifecycle.
 * Native PortalPairService remains responsible for portal placement, tickets and charging.
 * Linked: UniverseTravel, ParallelPortalMixin, UniverseEvents, UniverseNetwork, WorldMountAdapter. */
public final class UniverseRuntime {
    private static final Map<MinecraftServer, UniverseRuntime> SERVERS = new IdentityHashMap<>();
    private final MinecraftServer server;
    private final UniverseCatalog catalog;
    private final UniverseQuota quota;
    private final UniverseStorage storage;
    private final UniverseReferences references = new UniverseReferences();
    private final UniversePlayerIndex players;
    private final LinkedHashMap<Child, Preparation> queue = new LinkedHashMap<>();
    private final Map<UUID, ChunkPos> entryPoints = new HashMap<>();
    private final Map<UUID, Set<PortalEntity>> portals = new HashMap<>();
    private final Set<UUID> deleting = new HashSet<>();
    private final Map<UUID,Long> deleteRetryAfter=new HashMap<>();
    private Preparation preparing;
    private long ticks;
    private boolean stopping;
    private record Child(UUID id,UniverseDimension dimension) {}
    private record Preparation(UUID id,UniverseDimension dimension,ChunkPos center,CompletableFuture<ServerLevel> result) {
        Child key() { return new Child(id,dimension); }
    }

    private UniverseRuntime(MinecraftServer server) {
        this.server = server; catalog = UniverseCatalog.get(server); quota = UniverseQuota.get(server);
        storage = new UniverseStorage(server, server.getWorldPath(LevelResource.ROOT).resolve("rick_technology_addon_universes"));
        players = new UniversePlayerIndex(server, references);
        players.start(); storage.sample();
    }
    public static UniverseRuntime get(MinecraftServer server) {
        WorldMountAdapter.requireServerThread(server);
        return SERVERS.computeIfAbsent(server, UniverseRuntime::new);
    }
    public static UniverseOptions options() { return AddonConfig.universe(); }
    public static UniverseCatalog.Entry entry(ServerLevel level) {
        UUID id = WorldMountAdapter.id(level);
        return id == null ? null : get(level.getServer()).catalog.get(id);
    }
    public UniverseCatalog catalog() { return catalog; }
    public UniverseStorage storage() { return storage; }
    public ServerLevel level(UUID id,UniverseDimension child) { return server.getLevel(WorldMountAdapter.key(id,child)); }
    public ServerLevel level(UUID id) { return level(id,UniverseDimension.OVERWORLD); }
    public List<ServerLevel> levels(UUID id) { return WorldMountAdapter.levels(server,id); }
    public boolean manager(ServerPlayer player) { return player.hasPermissions(2) || catalog.manager(player.getUUID()); }
    public void entryPoint(UUID id, ChunkPos center) { entryPoints.put(id, center); }
    public UniverseCatalog.Entry create(ServerPlayer player, ResourceLocation intent, UniverseCatalog.Kind kind,
            long seed, UniverseCatalog.Theme theme, int x, int z, boolean yellowRoute) {
        UniverseCatalog.Entry resolved = catalog.discovered(intent);
        boolean existingIntent = resolved != null;
        if (!existingIntent && kind == UniverseCatalog.Kind.DIFFERENT_SEED)
            resolved = catalog.bySeed(seed).orElse(null);
        if (resolved != null) {
            validate(player, resolved.id(), x, z, yellowRoute);
            if (!existingIntent) catalog.discover(player.getUUID(), intent, kind, seed, theme,
                new ChunkPos(x >> 4, z >> 4), options().maxRetained());
            return resolved;
        }
        if (stopping) throw new IllegalStateException("STOPPING");
        // Only a new identity takes this target as its center. Replays and shared seeds already
        // went through validate above and must never drag an existing wall to their own target.
        if (!yellowRoute && !UniverseBorders.nativePosition(x, z)) throw new IllegalArgumentException("BORDER");
        if (!storage.ready()) throw new IllegalStateException(storage.failure() == null ? "WAITING_STORAGE" : storage.failure());
        long peak = (kind == UniverseCatalog.Kind.MIRROR ? UniverseOptions.INITIAL_SNAPSHOT_CHUNKS : 1) * UniverseStorage.CHUNK_PEAK;
        if (!storage.allows(peak, options())) throw new IllegalStateException("DISK_LIMIT");
        ChunkPos center = new ChunkPos(x >> 4, z >> 4);
        var created = catalog.discover(player.getUUID(), intent, kind, seed, theme, center, options().maxRetained(),
            new UniverseBorders.Center(x, z));
        // 探索意图已在 UniverseTravel 按整价预检。结构专用 discoverExact 和旧实例不追收。
        if (UniverseTravel.isDiscovery(intent)) catalog.requireOpening(created.id());
        entryPoints.put(created.id(), center);
        SmithResidence.discovered(server, created);
        cn.zzydd.ricktechnology.addon.network.UniverseNetwork.names(player);
        Diagnostics.info("UNIVERSE_DISCOVERED", "owner", player.getUUID(), "universe", created.id(), "address", created.address(),
            "borderCenter", catalog.borderCenter(created.id()), "radius", UniverseBorders.radius(options()));
        return created;
    }
    /** Server-selected address for structures. Uses the ordinary same-source world and disk limits. */
    public UniverseCatalog.Entry discoverExact(ServerPlayer player, ResourceLocation intent, String address, ChunkPos center) {
        WorldMountAdapter.requireServerThread(server);
        UniverseCatalog.Entry prior = catalog.discovered(intent);
        if (prior != null) return prior;
        if (stopping || !storage.ready()) throw new IllegalStateException("STORAGE_NOT_READY");
        if (!UniverseBorders.inside(center.getMiddleBlockX(), center.getMiddleBlockZ(), options()))
            throw new IllegalArgumentException("BORDER");
        if (!storage.allows(UniverseStorage.CHUNK_PEAK, options())) throw new IllegalStateException("DISK_LIMIT");
        long seed = server.overworld().getSeed();
        var themes = UniverseCatalog.Theme.values();
        var theme = themes[java.util.concurrent.ThreadLocalRandom.current().nextInt(themes.length)];
        var created = catalog.discoverExact(player.getUUID(), intent, seed, theme, center,
            options().maxRetained(), address);
        entryPoints.put(created.id(), center);
        SmithResidence.discovered(server, created);
        cn.zzydd.ricktechnology.addon.network.UniverseNetwork.names(player);
        Diagnostics.info("UNIVERSE_DISCOVERED", "owner", player.getUUID(), "universe", created.id(), "address", address);
        return created;
    }
    public void validate(ServerPlayer player, UUID id, int x, int z) {
        validate(player, id, x, z, false);
    }
    public void validate(ServerPlayer player, UUID id, int x, int z, boolean yellowRoute) {
        validate(player,id,UniverseDimension.OVERWORLD,x,z,yellowRoute);
    }
    public void validate(ServerPlayer player,UUID id,UniverseDimension child,int x,int z,boolean yellowRoute) {
        var entry = catalog.get(id);
        if (entry == null || !entry.exists()) throw new IllegalArgumentException("MISSING");
        ServerLevel mounted = level(id,child);
        if(mounted!=null&&ParallelRecovery.recovering(mounted))throw new IllegalStateException("PREPARATION_FAILED");
        if (catalog.isPrepared(id,child)&&!Files.isRegularFile(WorldMountAdapter.metadata(storage.universe(id),child)))
            throw new IllegalStateException("PREPARATION_FAILED");
        if (stopping || entry.blocked() || entry.state() == UniverseCatalog.State.DRAINING)
            throw new IllegalStateException("BLOCKED");
        if (yellowRoute || UniverseBorders.get(server).has(player.getUUID(), id)) return;
        boolean inside = mounted == null ? coldBounds(id, child).contains(x, z)
            : mounted.getWorldBorder().isWithinBounds(new BlockPos(x, 0, z));
        if (!inside) throw new IllegalArgumentException("BORDER");
    }
    private UniverseBorders.Bounds coldBounds(UUID id, UniverseDimension child) {
        return catalog.borderCenter(id).bounds(child, UniverseBorders.radius(options(), child));
    }
    UniverseBorders.Bounds bounds(UUID id, UniverseDimension child) {
        // Config changes apply on the next mount; an existing world's native wall remains authoritative.
        ServerLevel mounted = level(id, child);
        return mounted == null ? coldBounds(id, child) : UniverseBorders.Bounds.of(mounted.getWorldBorder());
    }
    public CompletableFuture<ServerLevel> prepare(UUID id,ChunkPos center) { return prepare(id,UniverseDimension.OVERWORLD,center); }
    public CompletableFuture<ServerLevel> prepare(UUID id,UniverseDimension child,ChunkPos center) {
        if (stopping) return CompletableFuture.failedFuture(new IllegalStateException("STOPPING"));
        var entry = catalog.get(id);
        if (entry == null || !entry.exists() || entry.blocked() || entry.state() == UniverseCatalog.State.DRAINING
                || catalog.isPrepared(id,child)&&!Files.isRegularFile(WorldMountAdapter.metadata(storage.universe(id),child)))
            return CompletableFuture.failedFuture(new IllegalStateException("MISSING_OR_BLOCKED"));
        ServerLevel mounted = level(id,child);
        if(mounted!=null&&ParallelRecovery.recovering(mounted))
            return CompletableFuture.failedFuture(new IllegalStateException("WORLD_RECOVERING"));
        if (mounted != null && WorldMountAdapter.owns(mounted)) {
            if(child==UniverseDimension.END&&ParallelEndService.bound(mounted))
                return ParallelEndAdmission.prepare(mounted).thenApply(ignored->mounted);
            return CompletableFuture.completedFuture(mounted);
        }
        if (preparing != null && preparing.id().equals(id)&&preparing.dimension()==child) return preparing.result();
        Preparation known = queue.get(new Child(id,child));
        if (known != null) return known.result();
        var pending = new Preparation(id,child,center,new CompletableFuture<>());
        UniverseTravel.preparation(id, "waiting");
        queue.put(pending.key(),pending); pump(); return pending.result();
    }
    public CompletableFuture<ServerLevel> prepare(ResourceLocation dimension) {
        UUID id = WorldMountAdapter.id(dimension);
        return id == null ? CompletableFuture.failedFuture(new IllegalArgumentException("Not a parallel world"))
            : prepare(id,UniverseDimension.of(dimension),entryPoints.getOrDefault(id,catalog.initialCenter(id)));
    }
    private void pump() {
        if (stopping || preparing != null || queue.isEmpty() || !storage.ready()) return;
        // An already-mounted universe may prepare a sibling even when the universe quota is full.
        Preparation task=queue.values().stream().filter(p->WorldMountAdapter.isMounted(server,p.id())
            ||mountedCount()<options().maxMounted()).findFirst().orElse(null);
        if(task==null)return;
        queue.remove(task.key());preparing=task;
        var entry=catalog.get(task.id());
        var child=task.dimension();
        final long prepareStarted = PortalPreparationTrace.startTime();
        if (prepareStarted != 0) Diagnostics.info("UNIVERSE_PREPARE_STAGE", "universe", entry.id(), "dimension", child,
            "stage", "begin", "kind", entry.kind());
        var childRoot=storage.dimension(entry.id(),child);
        boolean create=!Files.isRegularFile(WorldMountAdapter.metadata(storage.universe(entry.id()),child));
        if(create&&catalog.isPrepared(entry.id(),child)) {
            complete(task,null,new IOException("Prepared child data is missing: "+child));return;
        }
        // Old beta5 worlds are deliberately not migrated or silently used as fresh beta6 children.
        if(Files.isRegularFile(storage.universe(entry.id()).resolve("universe-world.dat"))) {
            complete(task,null,new IOException("Legacy single-dimension universe; create a new universe"));return;
        }
        ServerLevel source=server.getLevel(child.nativeKey());
        if(source==null){complete(task,null,new IOException("Native source dimension is unavailable: "+child));return;}
        CompletableFuture<ParallelEndService.Prepared> endPreparation;
        try {
            if(child==UniverseDimension.END) {
                if(reserve(entry.id(),child,ParallelEndService.arenaChunks()))
                    endPreparation=ParallelEndService.prepare(server,entry.id(),entry.kind(),entry.seed(),childRoot);
                else endPreparation=storage.sample(server).thenComposeAsync(ignored->{
                    // No End exists yet to pressure-save. A fresh sample settles already-closed
                    // groups before refusing this initial bounded reservation; never raise limits.
                    if(!reserve(entry.id(),child,ParallelEndService.arenaChunks()))
                        return CompletableFuture.failedFuture(new IllegalStateException("DISK_LIMIT"));
                    return ParallelEndService.prepare(server,entry.id(),entry.kind(),entry.seed(),childRoot);
                },server);
            } else endPreparation=CompletableFuture.completedFuture(null);
        }catch(Exception error){complete(task,null,error);return;}
        endPreparation.whenCompleteAsync((end,failure)->{
            if(failure!=null){complete(task,null,failure);return;}
            preparationStage(entry.id(), child, "child-snapshot-ready", prepareStarted);
            MirrorSourceCapture capture=entry.kind()==UniverseCatalog.Kind.MIRROR?new MirrorSourceCapture(source,childRoot):null;
            if(end!=null&&capture!=null)capture.snapshotHook(new MirrorSourceCapture.SnapshotHook() {
                @Override public CompletableFuture<Optional<CompoundTag>> frozen(ChunkPos pos) {
                    return ParallelEndService.inFrozenArena(pos)?ParallelEndService.frozenArenaChunk(end,pos):null;
                }
                @Override public CompletableFuture<Void> captured(ChunkPos pos,CompletableFuture<Optional<CompoundTag>> terrain,
                        java.util.function.Function<ChunkPos,CompletableFuture<Optional<CompoundTag>>> lookup) {
                    return ParallelEndService.captureChunk(end,source,pos,terrain,lookup);
                }
            });
            ChunkPos center=child==UniverseDimension.END?new ChunkPos(0,0):task.center();
            CompletableFuture<Void> frozen;
            try {
                if(capture!=null&&!capture.initialComplete()) {
                    if(!reserve(entry.id(),child,MirrorSourceCapture.initialChunks(center)))throw new IllegalStateException("DISK_LIMIT");
                    UniverseTravel.preparation(entry.id(),"snapshot");frozen=capture.freezeInitial(center);
                } else frozen=CompletableFuture.completedFuture(null);
            }catch(Exception error){complete(task,null,error);return;}
            frozen.whenCompleteAsync((ignored,freezeFailure)->{
                if(freezeFailure!=null){complete(task,null,freezeFailure);return;}
                preparationStage(entry.id(), child, "mirror-snapshot-ready", prepareStarted);
                if(stopping||catalog.get(entry.id()).state()==UniverseCatalog.State.DRAINING) {
                    complete(task,null,new IllegalStateException("CANCELED"));return;
                }
                try {
                    UniverseTravel.preparation(entry.id(),"world");
                    ServerLevel level=WorldMountAdapter.mount(server,entry.id(),child,entry.seed(),storage.universe(entry.id()),create,
                        target->{
                            UniverseBorders.configure(target,options());
                            MirrorChunkPipeline.attach(target,entry,options(),childRoot,capture,
                                (pos,radius)->reserveChunks(target,List.of(pos),radius));
                            if(end!=null)ParallelEndService.bind(target,end);
                        });
                    UniverseBorders.configure(level,options());catalog.prepared(entry.id(),child);
                    preparationStage(entry.id(), child, "mounted", prepareStarted);
                    CompletableFuture<Void> ready=end==null?CompletableFuture.completedFuture(null):ParallelEndAdmission.prepare(level);
                    ready.whenCompleteAsync((readyIgnored,readyFailure)->{
                        preparationStage(entry.id(), child, readyFailure == null ? "ready" : "failed", prepareStarted);
                        if(readyFailure==null)catalog.state(entry.id(),UniverseCatalog.State.READY);
                        complete(task,level,readyFailure);
                    },server);
                }catch(Exception error){complete(task,null,error);}
            },server);
        },server);
    }
    private static void preparationStage(UUID id, UniverseDimension child, String stage, long started) {
        if (started == 0 || !Diagnostics.isDetailed()) return;
        Diagnostics.info("UNIVERSE_PREPARE_STAGE", "universe", id, "dimension", child,
            "stage", stage, "elapsedMs", (System.nanoTime() - started) / 1_000_000);
    }
    private void complete(Preparation task, ServerLevel level, Throwable failure) {
        if (preparing == task) preparing = null;
        if (failure == null) task.result().complete(level);
        else {
            var entry = catalog.get(task.id());
            if (entry != null && entry.state() == UniverseCatalog.State.PREPARING) catalog.state(task.id(), UniverseCatalog.State.FAILED);
            Diagnostics.error("UNIVERSE_PREPARATION_FAILED", failure, "universe", task.id());
            task.result().completeExceptionally(failure);
        }
        pump();
    }
    /** Admission covers the complete terrain dependency square once, before any child work starts. */
    public static boolean reserveChunks(ServerLevel level, Collection<ChunkPos> requested) {
        return reserveChunks(level,requested,net.minecraft.world.level.chunk.ChunkStatus.maxDistance());
    }
    private static boolean reserveChunks(ServerLevel level, Collection<ChunkPos> requested,int radius) {
        UUID id = WorldMountAdapter.id(level); if (id == null) return true;
        UniverseRuntime runtime = get(level.getServer());
        Set<ChunkPos> dependencies = new HashSet<>();
        for (ChunkPos center : requested) {
            if (runtime.quota.completed(id,UniverseDimension.of(level),center.toLong())) continue;
            for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++)
                dependencies.add(new ChunkPos(center.x + dx, center.z + dz));
        }
        if(dependencies.isEmpty())return true;
        if(!runtime.reserve(id,UniverseDimension.of(level),dependencies))return false;
        // Only requested work advances the write token; the surrounding dependency halo is
        // merely reserved, otherwise an unrelated neighbor could invalidate a clean proto save.
        for(ChunkPos center:requested)if(!runtime.quota.completed(id,UniverseDimension.of(level),center.toLong()))runtime.storage.renew(id,UniverseDimension.of(level),center.toLong());
        return true;
    }
    private boolean reserve(UUID id,UniverseDimension child,Collection<ChunkPos> positions) {
        var entry = catalog.get(id);
        if (entry == null || !entry.exists() || entry.state() == UniverseCatalog.State.DRAINING || stopping) return false;
        Set<Long> added = new HashSet<>();
        for (ChunkPos pos : positions) if (!quota.contains(id,child,pos.toLong())) added.add(pos.toLong());
        Set<Long> pendingDisk=new HashSet<>();
        for(ChunkPos pos:positions)if(!quota.completed(id,child,pos.toLong()))pendingDisk.add(pos.toLong());
        if (!storage.reserve(id,child,pendingDisk,options())) return false;
        // The configured chunk area now defines the ordinary player's wall. Native view-distance
        // terrain and an authorized yellow explorer may extend beyond it; disk reservations remain hard.
        return quota.reserve(id,child,added,Long.MAX_VALUE);
    }
    public static long writeToken(ServerLevel level,ChunkPos pos) {
        var runtime=SERVERS.get(level.getServer());var id=WorldMountAdapter.id(level);
        return runtime==null||id==null?0:runtime.storage.writeToken(id,UniverseDimension.of(level),pos.toLong());
    }
    public static void chunkSaved(ServerLevel level,ChunkPos pos,boolean complete,long token) {
        UUID id=WorldMountAdapter.id(level);UniverseRuntime runtime=SERVERS.get(level.getServer());
        if(id==null||runtime==null)return;
        var entry=runtime.catalog.get(id);if(entry==null||!entry.exists())return;
        // A confirmed proto write also replaces its peak estimate with measured disk bytes.
        // FULL provenance remains separate: partial terrain must never become a completed copy.
        if(complete)runtime.quota.saved(id,UniverseDimension.of(level),pos.toLong());
        runtime.storage.written(id,UniverseDimension.of(level),pos.toLong(),token);
    }
    public static String admissionFailure(ServerLevel level) {
        var runtime=get(level.getServer());var id=WorldMountAdapter.id(level);var entry=runtime.catalog.get(id);
        if(runtime.stopping)return "UNIVERSE_STOPPING";
        if(entry==null||!entry.exists()||entry.state()==UniverseCatalog.State.DRAINING)return "UNIVERSE_NOT_AVAILABLE";
        String reason=runtime.storage.admissionFailure();
        return reason==null?"UNIVERSE_ADMISSION_DENIED":reason;
    }
    public static void observeWrite(ServerLevel level,CompletableFuture<Void> accounted) {
        var runtime=SERVERS.get(level.getServer());var id=WorldMountAdapter.id(level);
        if(runtime!=null&&id!=null)runtime.storage.observeWrite(id,accounted);
    }
    /** A temporary estimate shortage first persists already completed terrain, then retries once.
     * Native saveReadyChunks never waits on unfinished futures or requests additional terrain. */
    public static CompletableFuture<Void> refreshDiskAdmission(ServerLevel level,java.util.concurrent.Executor executor) {
        var runtime=get(level.getServer());var id=WorldMountAdapter.id(level);var entry=runtime.catalog.get(id);
        if(runtime.stopping||entry==null||!entry.exists()||entry.state()==UniverseCatalog.State.DRAINING
                ||runtime.storage.admissionFailure()==null)return CompletableFuture.completedFuture(null);
        try {
            var owner=(ParallelChunkOwner)level.getChunkSource().chunkMap;
            int retired=runtime.storage.retireUnused(id,UniverseDimension.of(level),owner::rtaddon$hasChunkHolder);
            if(retired>0)MirrorChunkPipeline.forgetAdmissionGeometry(level);
            int saved=owner.rtaddon$saveReadyChunks(runtime.storage.pressureSaveLimit(options()));
            Diagnostics.debug("PARALLEL_DISK_PRESSURE_SAVE","universe",id,"chunks",saved,"unusedEstimates",retired,"reserved",runtime.storage.reserved());
            return runtime.storage.writesComplete(id).thenComposeAsync(ignored->runtime.storage.sample(executor),executor);
        } catch(RuntimeException failure){return CompletableFuture.failedFuture(failure);}
    }
    public void entered(ServerPlayer player) {
        UUID id = WorldMountAdapter.id(player.level());
        if (id != null && catalog.get(id) != null) catalog.visited(player.getUUID(),id,UniverseDimension.of(player.level()));
        cn.zzydd.ricktechnology.addon.network.UniverseNetwork.names(player);
        players.live(player, true);
    }
    public void playerChanged(ServerPlayer player, boolean online) { players.live(player, online); }
    public void portalAdded(PortalEntity portal) {
        registerPortal(WorldMountAdapter.id(portal.level()), portal);
        registerPortal(WorldMountAdapter.id(portal.partnerDimension()), portal);
    }
    private void registerPortal(UUID id, PortalEntity portal) {
        if (id != null) portals.computeIfAbsent(id, ignored -> Collections.newSetFromMap(new IdentityHashMap<>())).add(portal);
    }
    public void portalRemoved(PortalEntity portal) {
        for (var iterator = portals.values().iterator(); iterator.hasNext();) {
            Set<PortalEntity> set = iterator.next(); set.remove(portal); if (set.isEmpty()) iterator.remove();
        }
    }
    private boolean hasPortals(UUID id) {
        var set = portals.get(id); if (set == null) return false;
        set.removeIf(PortalEntity::isRemoved); return !set.isEmpty();
    }
    private boolean pending(UUID id) { return queue.keySet().stream().anyMatch(k->k.id().equals(id)) || preparing != null && preparing.id().equals(id); }
    private long mountedCount() { return catalog.all().stream().filter(e -> WorldMountAdapter.isMounted(server, e.id())).count(); }
    public String status(UUID id) {
        return holdReason(id) + " | chunks=" + quota.count(id) + " | references=" + references.retainingPlayers(id);
    }
    private String holdReason(UUID id) {
        List<ServerLevel> children=levels(id);
        if(!references.isReady())return "INDEXING";
        if(pending(id))return "PREPARING";
        if(children.stream().anyMatch(level->!level.players().isEmpty()))return "PLAYERS";
        if(hasPortals(id))return "PORTALS";
        if(children.stream().anyMatch(UniversePortals::busy))return "TRAVEL";
        if(children.stream().anyMatch(level->MirrorChunkPipeline.busy(level)||ParallelEndAdmission.busy(level)||ParallelEndService.busy(level)
                ||SmithResidence.busy(level)))return "CHUNK_WORK";
        if(children.stream().anyMatch(cn.zzydd.ricktechnology.addon.parallel.structure.ParallelLocate::busy))return "LOCATING";
        if(children.stream().anyMatch(WorldMountAdapter::busy))return "TICKETS";
        return children.isEmpty()?"SLEEPING":"LOADED";
    }
    /** Read-only management snapshot: no mount, source load or filesystem scan. */
    public CompoundTag details(UUID id) {
        ServerLevel level = server.getLevel(WorldMountAdapter.key(id));
        CompoundTag result = new CompoundTag();
        result.putInt("players",levels(id).stream().mapToInt(child->child.players().size()).sum());
        result.putLong("bytes", storage.used(id));
        result.putLong("chunks", quota.count(id));
        result.putInt("references", references.retainingPlayers(id));
        String reason = holdReason(id);
        result.putBoolean("holds", !reason.equals("SLEEPING") && !reason.equals("LOADED"));
        result.putLong("graceTicks", references.remaining(id, gcTicks, options().gcGraceMinutes() * 1200L));
        result.putString("reason", reason);
        return result;
    }
    // Independent grace clock: an empty server still drains, sleeps and samples storage normally.
    private long gcTicks;
    public void tick() {
        if (stopping) return;
        ticks++;
        SmithResidence.tick(server, this);
        if (server.getPlayerList().getPlayerCount() > 0) gcTicks++;
        if (ticks % 20 != 0) return;
        for (var entry : catalog.all()) {
            if (!entry.exists()) continue;
            // 首门准备失败仍按原引用、持有和宽限期回收。保留已有世界故障隔离。
            if (entry.state()==UniverseCatalog.State.FAILED && catalog.openingUses(entry.id()) == 1) continue;
            if (entry.state() == UniverseCatalog.State.DRAINING) { drain(entry.id()); continue; }
            List<ServerLevel> children=levels(entry.id());
            String reason=holdReason(entry.id());
            boolean held=!reason.equals("LOADED")&&!reason.equals("SLEEPING");
            if (!children.isEmpty() && !held) {
                try { WorldMountAdapter.close(server, entry.id()); storage.closed(entry.id());catalog.state(entry.id(), UniverseCatalog.State.SLEEPING); }
                catch (IOException error) { Diagnostics.error("UNIVERSE_SLEEP_FAILED", error, "universe", entry.id()); held = true; }
            }
            if (references.collectible(entry.id(), entry.protectedFromCollection() || UniverseLifecycleEvent.retained(server, entry.id()), held, gcTicks, options().gcGraceMinutes() * 1200L)) {
                catalog.manage(entry.id(), entry.revision(), "DELETE");
            }
        }
        if (ticks % 1200 == 0) storage.sample();
        pump();
    }
    public boolean manage(ServerPlayer player, UUID id, long revision, String action) {
        if (!manager(player)) return false;
        boolean accepted = catalog.manage(id, revision, action);
        // A manager may lock an unseen row. Make it known, without recording a visit or a waypoint.
        if (accepted && action.equals("LOCK")) catalog.learn(player.getUUID(), catalog.get(id).address());
        if (accepted && action.equals("DELETE")) drain(id);
        if (accepted) Diagnostics.debug("UNIVERSE_MANAGED", "player", player.getUUID(), "universe", id, "action", action);
        return accepted;
    }
    /** Linked: ParallelRecovery. Preserve this world; a corrected source can be retried later. */
    public void recover(ServerLevel level) {
        UUID id=WorldMountAdapter.id(level);
        if(id==null||levels(id).stream().anyMatch(child->!child.players().isEmpty()))return;
        for(PortalEntity portal:List.copyOf(portals.getOrDefault(id,Set.of())))
            PortalPairService.beginClosing(portal,null);
        if(hasPortals(id)||levels(id).stream().anyMatch(MirrorChunkPipeline::busy))return;
        try {
            WorldMountAdapter.close(server,id);storage.closed(id);
            if(catalog.get(id)!=null)catalog.state(id,UniverseCatalog.State.FAILED);
        } catch(IOException failure){Diagnostics.error("PARALLEL_RECOVERY_SAVE_FAILED",failure,"universe",id);}
    }
    private void drain(UUID id) {
        if (deleting.contains(id)||ticks<deleteRetryAfter.getOrDefault(id,0L)) return;
        SmithResidence.detach(server, id);
        for(var task:List.copyOf(queue.values()))if(task.id().equals(id)) {
            queue.remove(task.key());task.result().completeExceptionally(new IllegalStateException("DELETING"));
        }
        for (PortalEntity portal : List.copyOf(portals.getOrDefault(id, Set.of()))) PortalPairService.beginClosing(portal, null);
        List<ServerLevel> children=levels(id);
        for(ServerLevel level:children)for(ServerPlayer player:List.copyOf(level.players()))NativeReturnPoints.returnNow(player);
        if(!children.isEmpty()) {
            if(hasPortals(id)||children.stream().anyMatch(level->!level.players().isEmpty()
                    ||MirrorChunkPipeline.busy(level)||UniversePortals.busy(level)||WorldMountAdapter.busy(level)))return;
            try { WorldMountAdapter.close(server,id);storage.closed(id); }
            catch(IOException error){Diagnostics.error("UNIVERSE_DRAIN_FAILED",error,"universe",id);return;}
        }
        if (preparing != null && preparing.id().equals(id)) return;
        deleting.add(id);
        storage.delete(id).whenCompleteAsync((ignored, failure) -> {
            deleting.remove(id);
            if (failure != null) {
                deleteRetryAfter.put(id,ticks+1200);
                Diagnostics.error("UNIVERSE_DELETE_FAILED", failure, "universe", id,"retryTicks",1200);return;
            }
            deleteRetryAfter.remove(id);
            catalog.state(id, UniverseCatalog.State.DELETED); quota.removed(id); entryPoints.remove(id);
            SmithResidence.deleted(server, id);
            UniverseBorders.get(server).removed(id);
            for (ServerPlayer online : server.getPlayerList().getPlayers()) {
                removeDeletedWaypoints(online);
                // 删除提交后顺带核对已打开的本体纸条。不会扫描玩家库存或世界中的展示框。
                cn.zzydd.mcmod.rick_technology.network.NoteSession.recheck(online);
            }
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(new UniverseLifecycleEvent.Deleted(server, id));
            cn.zzydd.ricktechnology.addon.network.UniverseNetwork.catalogChanged(server);
            storage.sample();
            Diagnostics.info("UNIVERSE_DELETED", "universe", id);
        }, server);
    }
    /** Offline favorites are pruned on login, avoiding races with the vanilla playerdata writer. */
    public void removeDeletedWaypoints(ServerPlayer player) {
        for (var point : cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypointStore.get(player)) {
            var entry = catalog.forDimension(point.dimension()).orElse(null);
            if (entry != null && entry.state() == UniverseCatalog.State.DELETED)
                cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypointStore.delete(player, point.id());
        }
    }

    public void rejectPrice(ServerPlayer player, ItemStack gun, int uses) {
        if (!(gun.getItem() instanceof cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem item)) return;
        long energy = (long)uses * item.tier().defaultOpenEnergyCost();
        long compensation = (long)uses * cn.zzydd.ricktechnology.addon.upgrade.UpgradePower.configuredFluidCost();
        Diagnostics.debug("UNIVERSE_OPENING_UNAFFORDABLE", "owner", player.getUUID(),
            "uses", uses, "energy", energy, "compensation", compensation);
        notify(player, Component.translatable("message.rick_technology_addon.universe.opening_price",
            uses, energy, compensation), false);
    }
    public void reject(ServerPlayer player, ItemStack gun, String reason) {
        if (FailureFeedback.universeFailure(player, gun, reason))
            notify(player, Component.translatable("message.rick_technology_addon.universe." + reason.toLowerCase(Locale.ROOT)), false);
    }
    public static void notify(ServerPlayer player, Component message, boolean success) {
        cn.zzydd.ricktechnology.addon.network.UniverseNetwork.toast(player, message, success);
    }
    public static void stopping(MinecraftServer server) {
        UniverseRuntime runtime = SERVERS.get(server); if (runtime == null) return;
        runtime.stopping = true;
        ParallelEndAdmission.stopping(server);
        runtime.queue.values().forEach(p -> p.result().completeExceptionally(new IllegalStateException("STOPPING")));
        runtime.queue.clear();
        for (var entry : runtime.catalog.all()) {
            for (ServerLevel level:runtime.levels(entry.id())) {
                try { WorldMountAdapter.saveMetadata(level); }
                catch (IOException error) { Diagnostics.error("UNIVERSE_METADATA_SAVE_FAILED", error, "universe", entry.id()); }
            }
        }
    }
    public static void stopped(MinecraftServer server) {
        SmithResidence.stopped(server);
        ParallelChunkSurvey.stopped(server);
        SERVERS.remove(server);
        WorldMountAdapter.stopped(server);
        ParallelEndService.stopped(server);
        UniverseTravel.clear();
    }
}
