package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndPlan;
import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndService;
import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndSource;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Probe-only fixtures and bounded real chunk admission; never included in the production JAR. */
final class ParallelEndProbeSupport {
    static final BlockPos PORTAL = new BlockPos(0, 64, 0);
    private static final TicketType<ChunkPos> TICKET =
        TicketType.create("rtaddon_end_probe", Comparator.comparingLong(ChunkPos::toLong));
    private ParallelEndProbeSupport() {}

    @FunctionalInterface interface Check { boolean get() throws Exception; }

    static void require(boolean condition, String detail) {
        if (!condition) throw new AssertionError("BETA6_END: " + detail);
    }

    static CompoundTag read(Path path) throws Exception {
        require(Files.isRegularFile(path), "missing persisted record " + path);
        return NbtIo.readCompressed(path.toFile());
    }

    static void write(Path path, CompoundTag tag) throws Exception {
        Files.createDirectories(path.getParent());
        WorldMountAdapter.atomicWrite(path, tag);
    }

    static Path local(ParallelEndService.Prepared prepared) {
        return prepared.endRoot().resolve("parallel-end/local-fight.dat");
    }

    static CompoundTag fight(EndDragonFight.Data data) {
        return (CompoundTag)ParallelEndPlan.encode(data);
    }

    static CompletableFuture<Void> until(MinecraftServer server, String label, int limit, Check condition) {
        CompletableFuture<Void> result = new CompletableFuture<>();
        Consumer<TickEvent.ServerTickEvent> listener = new Consumer<>() {
            int ticks;
            @Override public void accept(TickEvent.ServerTickEvent event) {
                if (event.getServer() != server || event.phase != TickEvent.Phase.END) return;
                try {
                    if (condition.get()) result.complete(null);
                    else if (++ticks >= limit)
                        result.completeExceptionally(new AssertionError("BETA6_END timeout: " + label + " (" + ticks + " ticks)"));
                } catch (Throwable error) { result.completeExceptionally(error); }
            }
        };
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.ServerTickEvent.class, listener);
        result.whenComplete((value, error) -> MinecraftForge.EVENT_BUS.unregister(listener));
        return result;
    }

    static CompletableFuture<Void> ticks(MinecraftServer server, int count) {
        int[] elapsed = {0};
        return until(server, "settle " + count, count + 1, () -> ++elapsed[0] >= count);
    }

    static List<Entity> entities(ServerLevel level) {
        List<Entity> result = new ArrayList<>();
        level.getAllEntities().forEach(entity -> { if (!entity.isRemoved()) result.add(entity); });
        return result;
    }

    static int xp(ServerLevel level) {
        int result = 0;
        for (Entity entity : entities(level)) if (entity instanceof ExperienceOrb orb) {
            CompoundTag tag = orb.saveWithoutId(new CompoundTag());
            result += orb.getValue() * Math.max(1, tag.getInt("Count"));
        }
        return result;
    }

    /** Held across asynchronous continuations, released by the owning scenario's finally. */
    static final class Tickets implements AutoCloseable {
        final ServerLevel level;
        final List<ChunkPos> held = new ArrayList<>();
        Tickets(ServerLevel level) { this.level = level; }
        CompletableFuture<Void> load(List<ChunkPos> positions) {
            CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
            for (ChunkPos pos : positions) chain = chain.thenComposeAsync(ignored -> {
                if (!held.contains(pos)) {
                    level.getChunkSource().addRegionTicket(TICKET, pos, 2, pos);
                    held.add(pos);
                }
                // Explicit test loading only. No synchronous join and no production admission change.
                return level.getChunkSource().getChunkFuture(pos.x, pos.z, ChunkStatus.FULL, true)
                    .thenAccept(either -> require(either.left().isPresent(), "FULL denied " + pos + ": " + either));
            }, level.getServer());
            return chain.thenComposeAsync(ignored -> until(level.getServer(), "entity sections " + level.dimension().location(),
                1200, () -> {
                    for (ChunkPos pos : positions)
                        if (level.getChunkSource().getChunkNow(pos.x, pos.z) == null
                                || !ParallelEndSource.entities(level).areEntitiesLoaded(pos.toLong())) return false;
                    return true;
                }), level.getServer());
        }
        @Override public void close() {
            for (ChunkPos pos : held) level.getChunkSource().removeRegionTicket(TICKET, pos, 2, pos);
            held.clear();
        }
    }

    /**
     * Only the EXPLICIT disposable native source is substituted. The target always has the production
     * ManagedFight and a real native EnderDragon. The source fixture cannot advance while T0 is read.
     */
    static final class Source implements AutoCloseable {
        final MinecraftServer server;
        final ServerLevel level;
        final EndDragonFight original;
        final EndDragonFight.Data host;
        final Tickets tickets;
        EnderDragon dragon;
        Source(MinecraftServer server) {
            this.server = server;
            level = server.getLevel(Level.END);
            require(level != null, "native End exists");
            original = level.getDragonFight();
            host = server.getWorldData().endDragonFightData();
            tickets = new Tickets(level);
        }
        CompletableFuture<Void> load() { return tickets.load(List.of(new ChunkPos(0, 0))); }
        UUID install(boolean previous, boolean active) {
            if (dragon != null) { dragon.discard(); dragon = null; }
            UUID id = UUID.randomUUID();
            EndDragonFight.Data data = new EndDragonFight.Data(false, !active, previous, false,
                active ? Optional.of(id) : Optional.empty(), Optional.of(PORTAL),
                Optional.of(ParallelEndPlan.initialGateways(level.getSeed())));
            level.setDragonFight(new EndDragonFight(level, level.getSeed(), data) {
                @Override public void tick() { /* frozen SOURCE fixture, never the target manager */ }
            });
            if (active) {
                dragon = new EnderDragon(EntityType.ENDER_DRAGON, level);
                dragon.setUUID(id);
                dragon.setDragonFight(level.getDragonFight());
                dragon.moveTo(6, 110, 6, 123, 0);
                dragon.setHealth(7);
                dragon.setNoAi(true);
                dragon.setInvulnerable(true);
                dragon.getPhaseManager().setPhase(EnderDragonPhase.HOVERING);
                require(level.addFreshEntity(dragon), "source weak active dragon accepted by Forge");
            }
            // Deliberately distinguish host data from target data to expose a missing save redirect.
            server.getWorldData().setEndDragonFightData(data);
            return id;
        }
        @Override public void close() {
            if (dragon != null) { dragon.discard(); dragon = null; }
            level.setDragonFight(original);
            server.getWorldData().setEndDragonFightData(host);
            tickets.close();
        }
    }
}
