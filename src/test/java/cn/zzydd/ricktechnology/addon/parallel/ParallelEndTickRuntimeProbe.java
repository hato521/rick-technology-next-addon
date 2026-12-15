package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.parallel.end.ParallelEndService;
import com.mojang.authlib.GameProfile;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraftforge.common.util.FakePlayer;
import java.lang.reflect.InvocationTargetException;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

import static cn.zzydd.ricktechnology.addon.parallel.ParallelEndProbeSupport.*;

/**
 * Actual Forge cold-remount regression; the production manager/pipeline/tickets are never replaced.
 * The probe-only Mixin trips on Level.getChunk BEFORE its managed wait. No stub or wall-time oracle.
 */
public final class ParallelEndTickRuntimeProbe {
    private static Level guarded;
    private static final class BlockingRead extends RuntimeException {
        BlockingRead(int x, int z) { super("BETA8_END_BLOCKING_ARENA_READ " + x + "," + z); }
    }
    private ParallelEndTickRuntimeProbe() {}
    public static void observe(Level level, int x, int z) {
        if (level == guarded) throw new BlockingRead(x, z);
    }
    private static boolean noBlocking(ServerLevel level, BooleanSupplier call) {
        require(guarded == null, "no nested probe guard");
        guarded = level;
        try { return call.getAsBoolean(); }
        finally { guarded = null; }
    }
    private static boolean arena(EndDragonFight fight) {
        try {
            var method = EndDragonFight.class.getDeclaredMethod("m_64106_");
            method.setAccessible(true);
            return (Boolean)method.invoke(fight);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    public static CompletableFuture<Void> run(MinecraftServer server) {
        require(Boolean.getBoolean("parallel.endDisposable"), "explicit disposable save required");
        require(server.getPlayerList().getPlayerCount() == 0, "no real players");
        var runtime = UniverseRuntime.get(server);
        UUID owner = UUID.randomUUID();
        var entry = runtime.catalog().discover(owner, UniverseTravel.discovery(false),
            UniverseCatalog.Kind.DIFFERENT_SEED, server.overworld().getSeed() + 888,
            UniverseCatalog.Theme.PRISTINE, new ChunkPos(0, 0), 100);
        runtime.catalog().manage(entry.id(), entry.revision(), "LOCK");
        final FakePlayer[] participant = {null};
        return runtime.prepare(entry.id(), UniverseDimension.END, new ChunkPos(0, 0))
            .thenComposeAsync(level -> until(server, "initial pipeline settled", 1200,
                () -> !MirrorChunkPipeline.busy(level) && !ParallelEndService.busy(level)), server)
            .thenComposeAsync(ignored -> {
                try { WorldMountAdapter.close(server, entry.id()); }
                catch (Exception error) { return CompletableFuture.failedFuture(error); }
                return runtime.prepare(entry.id(), UniverseDimension.END, new ChunkPos(0, 0));
            }, server)
            .thenComposeAsync(level -> {
                require(ParallelEndService.ready(level).isDone(), "persisted ArenaComplete restored");
                require(level.getChunkSource().getChunkNow(-8, 8) == null, "cold arena edge is not resident");
                ServerLevel nativeEnd = server.getLevel(Level.END);
                try {
                    noBlocking(nativeEnd, () -> arena(nativeEnd.getDragonFight()));
                    throw new AssertionError("Probe hook not installed or native End unexpectedly changed");
                } catch (BlockingRead expected) {
                    System.out.println("BETA8_END_NATIVE_PATH_UNCHANGED_PASS");
                }
                require(!noBlocking(level, () -> arena(level.getDragonFight())),
                    "cold parallel arena reports not-ready without entering Level.getChunk");
                FakePlayer player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "ColdEndProbe"));
                participant[0] = player;
                player.moveTo(0, 90, 0, 0, 0);
                player.setGameMode(GameType.CREATIVE);
                player.setNoGravity(true);
                level.addNewPlayer(player);
                long started = System.nanoTime();
                noBlocking(level, () -> { level.getDragonFight().tick(); return true; });
                System.out.println("BETA8_END_COLD_TICK_PASS elapsedMicros=" + (System.nanoTime() - started) / 1000);
                // No fixture tickets: vanilla fight.tick must request its own DRAGON ticket and recover.
                return until(server, "native dragon tickets warm cold arena", 1600,
                    () -> level.getDragonFight().getDragonUUID() != null
                        && level.getEntity(level.getDragonFight().getDragonUUID()) != null)
                    .thenRunAsync(() -> {
                        require(noBlocking(level, () -> arena(level.getDragonFight())), "warm native BLOCK_TICKING check");
                        require(level.getDragons().size() == 1, "normal local fight resumes once");
                        System.out.println("BETA8_END_NONBLOCKING_PASS cold-remount=true native-ticket-recovery=true local-dragon=1");
                    }, server);
            }, server)
            .whenCompleteAsync((ignored, error) -> {
                guarded = null;
                FakePlayer player = participant[0];
                if (player != null && !player.isRemoved()) {
                    player.serverLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
                }
            }, server);
    }
}
