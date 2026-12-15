package cn.zzydd.ricktechnology.probe.citadel;

import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.registry.ModSoundEvents;
import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.PlayLevelSoundEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public final class CitadelDoorProbe {
    private final ServerLevel city;
    private final List<Long> opening = new ArrayList<>(), closing = new ArrayList<>();
    private Entity door;
    private long arrived;

    private CitadelDoorProbe(ServerLevel city) { this.city = city; }

    public static CompletableFuture<Void> run(MinecraftServer server) {
        var probe = new CitadelDoorProbe(server.getLevel(CitadelAccess.KEY));
        return probe.start();
    }

    @SubscribeEvent public void sound(PlayLevelSoundEvent.AtPosition event) {
        if (event.getLevel() != city || event.getSource() != SoundSource.BLOCKS || event.getOriginalVolume() != 1 || event.getOriginalPitch() != 1) return;
        if (event.getSound().value() == ModSoundEvents.PORTAL_OPEN.get()) opening.add(city.getGameTime());
        if (event.getSound().value() == ModSoundEvents.PORTAL_CLOSE.get()) closing.add(city.getGameTime());
    }

    private CompletableFuture<Void> start() {
        var pos = CitadelAccess.HOME;
        MinecraftForge.EVENT_BUS.register(this);
        city.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, true);
        return poll(() -> city.isPositionEntityTicking(pos), 200)
            .thenCompose(ignored -> {
                try {
                    var type = Class.forName("cn.zzydd.ricktechnology.addon.citadel.resident.ResidentDoor");
                    var open = type.getDeclaredMethod("open", ServerLevel.class, Vec3.class, float.class, boolean.class);
                    open.setAccessible(true);
                    door = (Entity)open.invoke(null, city, Vec3.atCenterOf(pos), 0f, false);
                    if (door == null || door.isPickable() || door.canBeCollidedWith() || opening.size() != 1)
                        throw new AssertionError("Door must be non-colliding with one native opening sound");
                    return poll(() -> city.getGameTime() >= opening.get(0) + ServerConfig.portalOpenTicks(), 240);
                } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
            }).thenCompose(ignored -> {
                try {
                    var completed = door.getClass().getDeclaredMethod("arrivalComplete");
                    completed.setAccessible(true);
                    arrived = city.getGameTime();
                    completed.invoke(door);
                    if (!closing.isEmpty()) throw new AssertionError("Premature close");
                } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
                return poll(() -> !closing.isEmpty(), 30);
            }).thenCompose(ignored -> {
                if (closing.size() != 1 || closing.get(0) != arrived + 10 || door.isRemoved())
                    throw new AssertionError("Close animation/sound did not start at arrival + 10");
                return poll(door::isRemoved, 240);
            }).thenRun(() -> {
                if (closing.size() != 1 || city.getGameTime() < closing.get(0) + ServerConfig.portalCloseTicks())
                    throw new AssertionError("Native close duration was truncated");
                System.out.println("CITADEL_DOOR_PASS no collision, native open/close sound x1, hold=10, open=" + ServerConfig.portalOpenTicks()
                    + " close=" + ServerConfig.portalCloseTicks());
            }).whenComplete((ignored, failure) -> {
                if (door != null && !door.isRemoved()) door.discard();
                city.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, false);
                MinecraftForge.EVENT_BUS.unregister(this);
            });
    }

    private CompletableFuture<Void> poll(java.util.function.BooleanSupplier condition, int remaining) {
        if (condition.getAsBoolean()) return CompletableFuture.completedFuture(null);
        if (remaining == 0) return CompletableFuture.failedFuture(new AssertionError("Timed out waiting for resident door"));
        return CompletableFuture.completedFuture(null).thenComposeAsync(ignored -> poll(condition, remaining - 1),
            CompletableFuture.delayedExecutor(50, TimeUnit.MILLISECONDS, city.getServer()));
    }
}
