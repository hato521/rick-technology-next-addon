package cn.zzydd.ricktechnology.addon.citadel.recovery;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

@Mod.EventBusSubscriber(modid = RickTechnologyAddon.ID)
public final class CitadelRecovery {
    public interface Baseline {
        String version();
        void validate();
        Template chunk(ChunkPos chunk);
    }

    @FunctionalInterface
    public interface Template {
        BlockState state(int localX, int blockY, int localZ);
        default boolean hasSection(int sectionY) { return true; }
    }

    public record Status(RecoveryCycle.State state, int percent, long revision, boolean mayReset,
                         String failure, int failures) {}

    public static final class Reset extends Event {
        private final MinecraftServer server;

        private Reset(MinecraftServer server) { this.server = server; }
        public MinecraftServer server() { return server; }
    }

    private record SelfWrite(long position, BlockState before, BlockState after) {}

    public static final ResourceKey<Level> DIMENSION = ResourceKey.create(Registries.DIMENSION,
        new ResourceLocation(RickTechnologyAddon.ID, "citadel"));
    private static final ResourceLocation GRAVE = new ResourceLocation("gravestone", "gravestone");
    private static final Map<MinecraftServer, CitadelRecovery> SERVERS = Collections.synchronizedMap(new IdentityHashMap<>());
    private static volatile Baseline baseline = new BundledRecoveryBaseline();

    private final MinecraftServer server;
    private final ReturnBarrel returnBarrel = new ReturnBarrel();
    private RecoveryData data;
    private RecoveryOwners owners;
    private RecoveryWork work;
    private RecoveryResidue residue;
    private CompletableFuture<Void> validation;
    private volatile boolean ready;
    private boolean initialized;
    private boolean stopping;
    private SelfWrite selfWrite;

    private CitadelRecovery(MinecraftServer server) { this.server = server; }

    @SubscribeEvent public static void starting(ServerAboutToStartEvent event) {
        get(event.getServer()).validate(baseline);
    }

    @SubscribeEvent public static void started(ServerStartedEvent event) {
        CitadelRecovery recovery = get(event.getServer());
        recovery.readData();
        recovery.initialize(baseline, event.getServer().getLevel(DIMENSION), true);
    }

    private void validate(Baseline source) {
        if (validation == null) validation = CompletableFuture.runAsync(source::validate, Util.ioPool());
    }

    public static CitadelRecovery get(MinecraftServer server) {
        return SERVERS.computeIfAbsent(server, CitadelRecovery::new);
    }

    public static void installBaseline(Baseline source) {
        baseline = Objects.requireNonNull(source);
    }

    public static boolean open(MinecraftServer server) { return get(server).open(); }

    public boolean open() { return ready && data.cycle.open(); }

    public boolean allowsInspection() { return ready && data.cycle.repairing() && !data.cycle.fast(); }

    public Status status() {
        if (data == null) return new Status(RecoveryCycle.State.UNAVAILABLE, 0, 0, false, "", 0);
        boolean occupied = occupied();
        if (data.cycle.recordOccupied(occupied)) data.setDirty();
        RecoveryCycle.State state = !ready && data.cycle.open() ? RecoveryCycle.State.UNAVAILABLE : data.cycle.state();
        boolean reset = initialized && !occupied && !(data.cycle.repairing() && data.cycle.fast());
        int percent = switch (state) {
            case OPEN -> data.dirty.isEmpty() ? 100 : 0;
            case REPAIRING -> percent();
            default -> 0;
        };
        return new Status(state, percent, data.cycle.revision(), reset, data.cycle.failure(), data.cycle.failures());
    }

    public boolean requestManual() {
        if (!server.isSameThread() || !status().mayReset() || stopping) return false;
        var source = baseline;
        if (source == null) return false;
        if (!ready) {
            initialized = false;
            validation = null;
        }
        begin(source, RecoveryCycle.Mode.MANUAL);
        return true;
    }

    public static void blockChanged(Level level, BlockPos position, BlockState before, BlockState after) {
        if (before == after || !(level instanceof ServerLevel city) || !isCity(city)) return;
        var recovery = get(city.getServer());
        if (!city.getServer().isSameThread() || recovery.stopping || city.getServer().overworld() == null) return;
        recovery.readData();
        if (grave(before)) recovery.data.grave(position, false);
        if (grave(after)) recovery.data.grave(position, true);
        var write = recovery.selfWrite;
        if (write != null && write.position() == position.asLong() && write.before() == before && write.after() == after) {
            recovery.selfWrite = null;
            return;
        }
        // The vanilla barrel toggles OPEN for viewers. Treating that as damage would schedule a refill.
        if (recovery.returnBarrel.lidChanged(city, position, before, after)) return;
        recovery.data.block(ChunkPos.asLong(position), cell(city, position));
        if (recovery.work != null) recovery.work.mutated(position);
        if (recovery.data.cycle.repairing() && !city.players().isEmpty()) recovery.data.adminTail = true;
    }

    /** Also used by CitadelBoundaryPatch for updates to the bundled baseline. */
    public boolean replace(ServerLevel city, BlockPos position, BlockState before, BlockState expected, int flags) {
        SelfWrite previous = selfWrite;
        selfWrite = new SelfWrite(position.asLong(), before, expected);
        try {
            return city.setBlock(position, expected, flags);
        } finally {
            selfWrite = previous;
        }
    }

    static int cell(ServerLevel city, BlockPos position) {
        return ((position.getY() - city.getMinBuildHeight()) << 8) | ((position.getZ() & 15) << 4) | (position.getX() & 15);
    }

    static boolean grave(BlockState state) { return GRAVE.equals(ForgeRegistries.BLOCKS.getKey(state.getBlock())); }

    static boolean isCity(ServerLevel level) { return DIMENSION.equals(level.dimension()); }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void serverTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) get(event.getServer()).tick();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void entered(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel city && isCity(city)) observeEntity(city, event.getEntity(), false);
    }

    @SubscribeEvent public static void moved(EntityEvent.EnteringSection event) {
        if (event.didChunkChange() && event.getEntity().level() instanceof ServerLevel city && isCity(city)) {
            observeEntity(city, event.getEntity(), false);
        }
    }

    @SubscribeEvent public static void left(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel city && isCity(city)) {
            observeEntity(city, event.getEntity(), true);
        }
    }

    @SubscribeEvent public static void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getTo().equals(DIMENSION) && event.getEntity() instanceof ServerPlayer player) {
            CitadelRecovery recovery = get(player.server);
            if (recovery.owners != null) recovery.owners.remember(player);
        }
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            CitadelRecovery recovery = get(player.server);
            if (recovery.owners != null) recovery.owners.remember(player);
        }
    }

    @SubscribeEvent public static void stopping(ServerStoppingEvent event) {
        var recovery = SERVERS.get(event.getServer());
        if (recovery != null) {
            recovery.stopping = true;
            recovery.release();
        }
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { SERVERS.remove(event.getServer()); }

    private static void observeEntity(ServerLevel city, Entity entity, boolean leaving) {
        if (entity instanceof Player || !city.getServer().isSameThread() || city.getServer().overworld() == null) return;
        CitadelRecovery recovery = get(city.getServer());
        recovery.readData();
        var id = entity.getUUID();
        if (leaving && (!entity.getType().canSerialize() || entity.getRemovalReason() != Entity.RemovalReason.UNLOADED_TO_CHUNK)) {
            recovery.data.forget(id);
        } else {
            recovery.data.entity(id, entity.chunkPosition().toLong(), entity instanceof ItemEntity);
            if (recovery.data.cycle.repairing() && !city.players().isEmpty()) {
                recovery.data.adminTail = true;
                recovery.data.setDirty();
            }
        }
    }

    private void readData() {
        if (data != null) return;
        data = RecoveryData.get(server);
        owners = new RecoveryOwners(server, data);
    }

    private void tick() {
        if (stopping || server.overworld() == null) return;
        var source = baseline;
        if (source == null) return;
        readData();
        ServerLevel city = server.getLevel(DIMENSION);
        if (!initialize(source, city, false) || city == null) return;
        boolean occupied = !city.players().isEmpty();
        if (data.cycle.recordOccupied(occupied)) data.setDirty();
        boolean effective = false;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            owners.sample(player);
            effective |= player.isAlive() && !player.isSpectator();
        }
        if (data.cycle.repairing()) {
            if (!effective || data.cycle.fast() && occupied) release();
            else repair(source, city);
        } else if (data.cycle.open()) {
            returnBarrel.tick(this, city, data);
            waiting(source, city, effective, occupied);
        }
    }

    private boolean initialize(Baseline source, ServerLevel city, boolean beforeLogin) {
        if (initialized) return ready;
        validate(source);
        if (!beforeLogin && !validation.isDone()) return false;
        initialized = true;
        try {
            validation.join();
            if (source.version().isBlank()) throw new IllegalStateException("Citadel map version is empty");
        } catch (RuntimeException problem) {
            fail(source, "template", problem, false);
            return false;
        }
        if (city == null) {
            fail(source, "dimension", new IllegalStateException("Citadel level was not registered"), false);
            return false;
        }
        ready = true;
        if (data.cycle.repairing() && !source.version().equals(data.targetVersion)) {
            begin(source, RecoveryCycle.Mode.UPGRADE);
        } else if (data.cycle.open() && !source.version().equals(data.version)) {
            if (!data.version.isEmpty()) begin(source, RecoveryCycle.Mode.UPGRADE);
            else {
                data.version = source.version();
                data.setDirty();
            }
        }
        if (data.cycle.state() == RecoveryCycle.State.FAILED && data.cycle.failure().equals("state-data")) {
            announce("瑞城重置失败：保存的恢复状态无法读取");
        }
        return true;
    }

    private void waiting(Baseline source, ServerLevel city, boolean effective, boolean occupied) {
        if (effective && !occupied && data.cycle.state() == RecoveryCycle.State.PROTECTION) {
            if (residue == null) residue = new RecoveryResidue(city, data);
            residue.tick();
        } else stopWaiting();
        boolean blocks = !data.dirty.isEmpty();
        var before = data.cycle.state();
        var signal = data.cycle.waitTick(effective, occupied, blocks, !data.itemChunks.isEmpty() || !data.graves.isEmpty());
        if (before != data.cycle.state() || effective && data.cycle.remaining() > 0) data.setDirty();
        switch (signal) {
            case GRACE_WARNING -> announce(blocks ? "瑞城即将封锁重置" : "瑞城即将清理遗留掉落物");
            case PROTECTION_STARTED -> announce("瑞城因存在掉落物或墓碑额外延长最多15分钟重置时间");
            case START -> {
                stopWaiting();
                returnBarrel.pause();
                data.changed = false;
                data.beginBatch(source.version(), false);
                Diagnostics.info("CITADEL_REPAIR_STARTED", "mode", data.cycle.mode(), "work", data.remainingWork());
            }
            default -> { }
        }
    }

    private void begin(Baseline source, RecoveryCycle.Mode mode) {
        release();
        data.cycle.begin(mode);
        data.changed = false;
        data.beginBatch(source.version(), true);
        Diagnostics.info("CITADEL_REPAIR_STARTED", "mode", mode, "work", data.remainingWork());
    }

    private void repair(Baseline source, ServerLevel city) {
        data.cycle.workTick();
        data.setDirty();
        try {
            if (work == null) work = new RecoveryWork(this, city, data, owners, source);
            if (work.tick()) {
                boolean reset = data.changed || data.cycle.full();
                if (reset) MinecraftForge.EVENT_BUS.post(new Reset(server));
                work.report();
                release();
                data.cycle.complete();
                // Occupancy changes the admin revision too. Count successful structural resets
                // only, so replaying a saved in-progress recovery produces the same fare epoch.
                if (reset) data.barrelReset = Math.incrementExact(data.barrelReset);
                returnBarrel.repaired(reset);
                data.version = source.version();
                data.targetVersion = "";
                data.changed = false;
                if (reset) announce("瑞城已重置");
            } else if (data.cycle.deadlineReached()) {
                fail(source, "timeout", new IllegalStateException("Initial recovery exceeded " + data.cycle.attemptTicks() + " active ticks: " + work.progress()), true);
            }
        } catch (RuntimeException | LinkageError problem) {
            fail(source, work == null ? "prepare" : work.stage(), problem, true);
        }
    }

    private void fail(Baseline source, String stage, Throwable problem, boolean usableTemplate) {
        release();
        Throwable reason = problem instanceof CompletionException && problem.getCause() != null ? problem.getCause() : problem;
        boolean retry = data.cycle.fail(stage, usableTemplate);
        data.setDirty();
        if (retry) {
            Diagnostics.error("CITADEL_REPAIR_FAILED_RETRYING", reason, "stage", stage, "attempts", data.cycle.failures());
            data.beginBatch(source.version(), true);
        } else {
            Diagnostics.fatal("CITADEL_REPAIR_LOCKED", reason, "stage", stage, "attempts", data.cycle.failures());
        }
        announce("瑞城重置失败：" + switch (stage) {
            case "template" -> "地图模板不可用";
            case "dimension" -> "维度未就绪";
            case "timeout" -> "启动批次超过" + data.cycle.attemptTicks() / 1200 + "分钟";
            case "prepare" -> "准备失败";
            case "save" -> "保存失败";
            case "entities" -> "遗留物或实体送还失败";
            default -> "地图恢复或校验失败";
        } + (retry ? "；将执行全量重试" : "；瑞城保持封锁"));
    }

    private void release() {
        stopWaiting();
        returnBarrel.pause();
        if (work != null) {
            work.close();
            work = null;
        }
    }

    private void stopWaiting() {
        if (residue != null) {
            residue.close();
            residue = null;
        }
    }

    private boolean occupied() {
        ServerLevel city = server.getLevel(DIMENSION);
        return city != null && !city.players().isEmpty();
    }

    private int percent() {
        long total = (long) data.completed + data.remainingWork();
        return total == 0 ? 0 : (int) Math.min(99, data.completed * 100L / total);
    }

    private void announce(String message) {
        server.getPlayerList().broadcastSystemMessage(Component.literal(message), false);
    }
}
