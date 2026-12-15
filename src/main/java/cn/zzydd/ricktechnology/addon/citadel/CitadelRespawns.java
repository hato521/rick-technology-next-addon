package cn.zzydd.ricktechnology.addon.citadel;

import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypointStore;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.citadel.map.CitadelMap;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.parallel.UniversePortals;
import cn.zzydd.ricktechnology.addon.parallel.UniverseRespawns.Destination;
import cn.zzydd.ricktechnology.addon.parallel.UniverseRespawns.Point;
import cn.zzydd.ricktechnology.addon.parallel.UniverseRespawns.Spawn;
import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import cn.zzydd.ricktechnology.addon.server.PortalLedger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.DismountHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** 联动：UniverseRespawns、UniverseLogin、CitadelAccess；独立记录瑞城床，不覆盖原生或平行床。 */
public final class CitadelRespawns {
    private static final String KEY = "rick_technology_addon_citadel_respawns";
    private static final String CITADEL_BED = "CitadelBed", OVERWORLD_BED = "OverworldBed";
    private static final int SPAWN_RADIUS = 4;

    private CitadelRespawns() {}

    public static Spawn bed(CompoundTag data) { return read(data, CITADEL_BED, CitadelAccess.KEY); }

    public static void bindCitadel(ServerPlayer player, Spawn accepted) {
        CompoundTag data = EntityIdentity.data(player);
        if (accepted == null) write(data, CITADEL_BED, null);
        else if (isBed(player.server.getLevel(CitadelAccess.KEY), accepted)) write(data, CITADEL_BED, accepted);
    }

    public static void rememberOverworld(ServerPlayer player, Spawn accepted) {
        if (overworldBed(accepted) && isBed(player.server.overworld(), accepted))
            write(EntityIdentity.data(player), OVERWORLD_BED, accepted);
    }

    public static void seedOverworld(CompoundTag data, Spawn existing, Spawn nativeSpawn) {
        if (data.getCompound(KEY).contains(OVERWORLD_BED)) return;
        if (overworldBed(existing)) write(data, OVERWORLD_BED, existing);
        else if (overworldBed(nativeSpawn)) write(data, OVERWORLD_BED, nativeSpawn);
    }

    public static void copyTo(CompoundTag from, CompoundTag to) {
        if (from.contains(KEY, Tag.TAG_COMPOUND)) to.put(KEY, from.getCompound(KEY).copy());
    }

    public static CompletableFuture<Destination> prepare(ServerPlayer player, boolean allowCitadel, BooleanSupplier active) {
        CompoundTag data = EntityIdentity.data(player);
        var server = player.server;
        BooleanSupplier valid = () -> server.isRunning() && active.getAsBoolean();
        CompletableFuture<Destination> first = allowCitadel && CitadelAccess.open(server)
            ? prepareBed(player, server.getLevel(CitadelAccess.KEY), bed(data),
                () -> valid.getAsBoolean() && CitadelAccess.open(server))
            : CompletableFuture.completedFuture(null);
        return first.thenCompose(destination -> destination != null ? CompletableFuture.completedFuture(destination)
            : prepareBed(player, server.overworld(), read(data, OVERWORLD_BED, Level.OVERWORLD), valid))
            .thenCompose(destination -> destination != null ? CompletableFuture.completedFuture(destination)
                : prepareEmergency(player, valid))
            .thenApply(destination -> destination != null ? destination : new Destination(player, null, null, null, null));
    }

    public static boolean stillUsable(Destination destination) {
        if (destination.sharedSpawn()) return true;
        ServerPlayer player = destination.player();
        ServerLevel level = destination.level();
        if (player.server.getLevel(level.dimension()) != level) return false;
        if (CitadelAccess.isCitadel(level.dimension()) && !CitadelAccess.open(player.server)) return false;
        Spawn bed = destination.spawn();
        if (bed != null) {
            CompoundTag data = EntityIdentity.data(player);
            Spawn current = CitadelAccess.isCitadel(level.dimension()) ? bed(data) : read(data, OVERWORLD_BED, Level.OVERWORLD);
            return bed.equals(current) && bedPosition(level, bed).filter(destination.point().position()::equals).isPresent();
        }
        var pinned = emergency(player);
        return pinned != null && level.dimension().location().equals(pinned.dimension())
            && destination.point().position().equals(emergencyPosition(level, pinned.block()));
    }

    public static Point initialLoginSpawn(ServerPlayer player) {
        return point(player.server.overworld(), player.position(), player.getYRot(), player.getXRot());
    }

    public static void redirectLogin(ServerPlayer player, CompoundTag saved, Destination destination, Point initialSpawn) {
        Point target = destination.sharedSpawn() ? initialSpawn : destination.point();
        saved.putString("Dimension", target.dimension().toString());
        ListTag position = new ListTag();
        position.add(DoubleTag.valueOf(target.x()));
        position.add(DoubleTag.valueOf(target.y()));
        position.add(DoubleTag.valueOf(target.z()));
        saved.put("Pos", position);
        ListTag rotation = new ListTag();
        rotation.add(FloatTag.valueOf(target.yaw()));
        rotation.add(FloatTag.valueOf(target.pitch()));
        saved.put("Rotation", rotation);
        saved.remove("RootVehicle");
        player.moveTo(target.x(), target.y(), target.z(), target.yaw(), target.pitch());
        player.setDeltaMovement(Vec3.ZERO);
        player.setOnGround(false);
        player.fallDistance = 0;
        Diagnostics.info("CITADEL_LOGIN_REDIRECTED", "player", player.getUUID(), "dimension", target.dimension(),
            "fallback", kind(destination));
    }

    public static String kind(Destination destination) {
        if (destination.sharedSpawn()) return "world_spawn";
        if (destination.fallback()) return "emergency";
        return CitadelAccess.isCitadel(destination.level().dimension()) ? "citadel_bed" : "overworld_bed";
    }

    private static CompletableFuture<Destination> prepareBed(ServerPlayer player, ServerLevel level, Spawn bed, BooleanSupplier active) {
        if (bed == null) return CompletableFuture.completedFuture(null);
        return prepareArea(level, bed.pos(), active, area -> bedPosition(level, bed)
            .map(position -> new Destination(player, null, point(level, position, bed.angle(), 0), bed, area)).orElse(null));
    }

    private static Optional<Vec3> bedPosition(ServerLevel level, Spawn bed) {
        if (!isBed(level, bed)) return Optional.empty();
        return Player.findRespawnPositionAndUseSpawnBlock(level, bed.pos(), bed.angle(), false, true)
            .filter(position -> validBlock(level, BlockPos.containing(position)));
    }

    private static boolean isBed(ServerLevel level, Spawn spawn) {
        if (spawn.forced() || !validBlock(level, spawn.pos())) return false;
        var chunk = level.getChunkSource().getChunkNow(spawn.pos().getX() >> 4, spawn.pos().getZ() >> 4);
        return chunk != null && chunk.getBlockState(spawn.pos()).getBlock() instanceof BedBlock;
    }

    private static CompletableFuture<Destination> prepareEmergency(ServerPlayer player, BooleanSupplier active) {
        if (!active.getAsBoolean()) return CompletableFuture.completedFuture(null);
        Point pinned = emergency(player);
        if (pinned == null) return CompletableFuture.completedFuture(null);
        ServerLevel level = player.server.getLevel(ResourceKey.create(Registries.DIMENSION, pinned.dimension()));
        return prepareArea(level, pinned.block(), active, area -> {
            Vec3 position = emergencyPosition(level, pinned.block());
            return position == null ? null : new Destination(player, null, point(level, position, pinned.yaw(), pinned.pitch()), null, area);
        });
    }

    private static Point emergency(ServerPlayer player) {
        var pin = PortalLedger.get(player.server).pin(player.getUUID());
        if (pin == null) return null;
        return PortalWaypointStore.get(player).stream().filter(waypoint -> pin.equals(waypoint.id()))
            .filter(waypoint -> !CitadelAccess.isCitadel(waypoint.dimension()) && WorldMountAdapter.id(waypoint.dimension()) == null)
            .findFirst().map(waypoint -> new Point(waypoint.dimension(), waypoint.x() + .5, waypoint.y(), waypoint.z() + .5,
                player.getYRot(), 0)).orElse(null);
    }

    private static Vec3 emergencyPosition(ServerLevel level, BlockPos block) {
        if (!validBlock(level, block)) return null;
        Vec3 position = DismountHelper.findSafeDismountLocation(EntityType.PLAYER, level, block, true);
        return position != null && level.getFluidState(BlockPos.containing(position)).isEmpty() ? position : null;
    }

    private static CompletableFuture<Destination> prepareArea(ServerLevel level, BlockPos center, BooleanSupplier active,
            Function<UniversePortals.Area, Destination> find) {
        if (!active.getAsBoolean() || !validBlock(level, center)) return CompletableFuture.completedFuture(null);
        return UniversePortals.load(level, center, SPAWN_RADIUS, active).handle((area, failure) -> {
            if (failure != null) {
                if ("STOPPING".equals(failure.getMessage())) return null;
                if (active.getAsBoolean()) Diagnostics.debug("CITADEL_RESPAWN_AREA_UNAVAILABLE", "dimension", level.dimension().location(),
                    "position", center, "reason", failure.getMessage());
                return null;
            }
            Destination result = null;
            try {
                if (active.getAsBoolean()) result = find.apply(area);
                return result;
            } finally {
                if (result == null) area.close();
            }
        });
    }

    private static boolean validBlock(ServerLevel level, BlockPos pos) {
        return level != null && level.isInWorldBounds(pos) && level.getWorldBorder().isWithinBounds(pos)
            && (!CitadelAccess.isCitadel(level.dimension()) || CitadelMap.contains(pos));
    }

    private static Point point(ServerLevel level, Vec3 position, float yaw, float pitch) {
        return new Point(level.dimension().location(), position.x, position.y, position.z, yaw, pitch);
    }

    private static boolean overworldBed(Spawn spawn) {
        return spawn != null && !spawn.forced() && Level.OVERWORLD.location().equals(spawn.dimension());
    }

    private static Spawn read(CompoundTag data, String name, ResourceKey<Level> dimension) {
        CompoundTag bed = data.getCompound(KEY).getCompound(name);
        if (!bed.contains("Pos", Tag.TAG_LONG) || !bed.contains("Angle", Tag.TAG_FLOAT)) return null;
        float angle = bed.getFloat("Angle");
        return Float.isFinite(angle) ? new Spawn(dimension.location(), BlockPos.of(bed.getLong("Pos")), angle, false) : null;
    }

    private static void write(CompoundTag data, String name, Spawn spawn) {
        CompoundTag root = data.getCompound(KEY);
        if (spawn == null) root.remove(name);
        else {
            CompoundTag saved = new CompoundTag();
            saved.putLong("Pos", spawn.pos().asLong());
            saved.putFloat("Angle", spawn.angle());
            root.put(name, saved);
        }
        if (root.isEmpty()) data.remove(KEY);
        else data.put(KEY, root);
    }
}
