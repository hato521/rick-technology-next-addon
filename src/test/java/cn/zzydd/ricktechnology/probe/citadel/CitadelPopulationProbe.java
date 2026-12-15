package cn.zzydd.ricktechnology.probe.citadel;

import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.citadel.resident.CitadelResident;
import cn.zzydd.ricktechnology.addon.citadel.resident.CitadelResidents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.concurrent.CompletableFuture;

public final class CitadelPopulationProbe {
    private final ServerLevel city;
    private final CompletableFuture<Void> done = new CompletableFuture<>();
    private final ServerPlayer[] players = new ServerPlayer[3];
    private long previous = -1;
    private int ticks, births, maximum;

    private CitadelPopulationProbe(ServerLevel city) { this.city = city; }

    public static CompletableFuture<Void> run(MinecraftServer server) {
        return CompletableFuture.completedFuture(null).thenComposeAsync(ignored -> start(server),
            CompletableFuture.delayedExecutor(50, java.util.concurrent.TimeUnit.MILLISECONDS, server));
    }

    private static CompletableFuture<Void> start(MinecraftServer server) {
        if (!CitadelAccess.open(server)) throw new IllegalStateException("Population fixture needs an open disposable city");
        var probe = new CitadelPopulationProbe(server.getLevel(CitadelAccess.KEY));
        MinecraftForge.EVENT_BUS.register(probe);
        for (int index = 0; index < probe.players.length; index++) {
            var player = new CitadelRuntimeProbe.ProbePlayer(probe.city);
            probe.players[index] = player;
            var home = CitadelAccess.HOME;
            player.moveTo(home.getX() + .5 + index, home.getY(), home.getZ() + .5, 0, 0);
            probe.city.addNewPlayer(player);
        }
        return probe.done.whenCompleteAsync((ignored, failure) -> {
            MinecraftForge.EVENT_BUS.unregister(probe);
            for (var player : probe.players) probe.city.removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
        }, server);
    }

    @SubscribeEvent public void joined(EntityJoinLevelEvent event) {
        if (event.getLevel() != city || !(event.getEntity() instanceof CitadelResident)) return;
        long now = city.getGameTime();
        if (previous >= 0 && now - previous < 100) done.completeExceptionally(new AssertionError("Movement caused spawn burst"));
        previous = now;
        births++;
    }

    @SubscribeEvent public void tick(TickEvent.LevelTickEvent event) {
        if (event.level != city || event.phase != TickEvent.Phase.END || done.isDone()) return;
        ticks++;
        if (ticks % 40 == 0) {
            var home = CitadelAccess.HOME;
            for (int index = 0; index < players.length; index++)
                players[index].moveTo(home.getX() + .5 + index + (ticks / 40 % 2 == 0 ? 3 : -3), home.getY(), home.getZ() + .5, 0, 0);
        }
        int count = city.getEntities(CitadelResidents.RICK.get(), new AABB(CitadelAccess.HOME).inflate(100), Entity::isAlive).size();
        maximum = Math.max(maximum, count);
        if (count > 3) done.completeExceptionally(new AssertionError("Per-dome cap 3 was multiplied by players"));
        else if (ticks >= 700 && births == 3 && maximum == 3 && count == 3) {
            System.out.println("CITADEL_POPULATION_PASS 3 moving shared-dome players, cap=3, births=" + births + ", ticks=" + ticks);
            done.complete(null);
        } else if (ticks >= 1600) done.completeExceptionally(new AssertionError("Minimum never stabilized: births=" + births + " live=" + count));
    }
}
