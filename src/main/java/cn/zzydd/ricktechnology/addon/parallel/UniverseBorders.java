package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.mcmod.rick_technology.portal.PortalStyle;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import cn.zzydd.ricktechnology.addon.portal.PortalHooks;
import net.minecraft.nbt.*;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/** Linked: UniverseRuntime configures the physical wall; PortalHooks captures the server route;
 * NativePortalEvents grants only after TELEPORTED. ParallelBorder* Mixins reuse native packets,
 * collision and the core yellow-pass damage/interaction policy without changing other players. */
public final class UniverseBorders extends SavedData {
    public static final String ROUTE = "parallelBorderCoordinateRoute";
    private static final int NATIVE_RADIUS = 29_999_984;
    private final Map<UUID, Set<UUID>> passes = new HashMap<>();

    public static UniverseBorders get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(UniverseBorders::load,
            UniverseBorders::new, "rick_technology_addon_border_passes");
    }
    /** The saved center is always in overworld block coordinates. The End arena stays at zero. */
    record Center(int x, int z) {
        static final Center ORIGIN = new Center(0, 0);

        Center {
            // A permitted extreme yellow shot must not put the entire ordinary wall outside Minecraft.
            x = Math.max(-NATIVE_RADIUS, Math.min(NATIVE_RADIUS - 1, x));
            z = Math.max(-NATIVE_RADIUS, Math.min(NATIVE_RADIUS - 1, z));
        }

        Center forChild(UniverseDimension child) { return child == UniverseDimension.END ? ORIGIN : this; }

        Bounds bounds(UniverseDimension child, double radius) {
            var center = forChild(child);
            double scale = UniversePortals.coordinateScale(UniverseDimension.OVERWORLD, child);
            double cx = center.x * scale, cz = center.z * scale;
            return new Bounds(Math.max(-NATIVE_RADIUS, cx - radius), Math.max(-NATIVE_RADIUS, cz - radius),
                Math.min(NATIVE_RADIUS, cx + radius), Math.min(NATIVE_RADIUS, cz + radius));
        }
    }
    record Bounds(double minX, double minZ, double maxX, double maxZ) {
        static Bounds of(WorldBorder border) {
            return new Bounds(border.getMinX(), border.getMinZ(), border.getMaxX(), border.getMaxZ());
        }
        // Match WorldBorder.isWithinBounds(BlockPos) even for a fractional Nether center.
        boolean contains(int x, int z) {
            return x + 1D > minX && x < maxX && z + 1D > minZ && z < maxZ;
        }
    }
    static boolean nativePosition(int x, int z) {
        return x >= -NATIVE_RADIUS && x < NATIVE_RADIUS && z >= -NATIVE_RADIUS && z < NATIVE_RADIUS;
    }
    /** Square area equivalent to N chunks. Terrain outside still loads normally. */
    public static double radius(UniverseOptions options) {
        double chunks = options.hasChunkLimit() ? 8D * Math.floor(Math.sqrt(options.maxChunks())) : NATIVE_RADIUS;
        return Math.min(NATIVE_RADIUS, Math.min(options.borderRadius(), chunks));
    }
    /** Nether keeps the overworld's numerical radius; End is not limited by overworld area. */
    public static double radius(UniverseOptions options, UniverseDimension dimension, long endRadius) {
        if (dimension != UniverseDimension.END) return radius(options);
        return Math.min(NATIVE_RADIUS, endRadius > 0 ? endRadius : 4096L);
    }
    public static double radius(UniverseOptions options, UniverseDimension dimension) {
        return radius(options, dimension, cn.zzydd.ricktechnology.addon.config.AddonConfig.multiverse().endBorderRadius());
    }
    public static boolean inside(int x, int z, UniverseOptions options) {
        return Center.ORIGIN.bounds(UniverseDimension.OVERWORLD, radius(options)).contains(x, z);
    }
    public static boolean inside(int x, int z, UniverseOptions options, UniverseDimension dimension, long endRadius) {
        return Center.ORIGIN.bounds(dimension, radius(options, dimension, endRadius)).contains(x, z);
    }
    public static boolean inside(int x, int z, UniverseOptions options, UniverseDimension dimension) {
        return inside(x, z, options, dimension, cn.zzydd.ricktechnology.addon.config.AddonConfig.multiverse().endBorderRadius());
    }
    public static void configure(ServerLevel level, UniverseOptions options) {
        configure(level, options, cn.zzydd.ricktechnology.addon.config.AddonConfig.multiverse().endBorderRadius());
    }
    public static void configure(ServerLevel level, UniverseOptions options, long endRadius) {
        WorldBorder border = level.getWorldBorder();
        var child = UniverseDimension.of(level);
        var center = UniverseCatalog.get(level.getServer()).borderCenter(WorldMountAdapter.id(level)).forChild(child);
        // Level's scaled WorldBorder divides its raw center by coordinateScale on reads.
        border.setCenter(center.x(), center.z());
        border.setSize(radius(options, child, endRadius) * 2);
        border.setWarningBlocks(0); border.setWarningTime(0);
        border.setDamagePerBlock(.2D); border.setDamageSafeZone(5D);
    }
    /** Ordinary portals never use a player's yellow-gun exemption. Leave room for the frame. */
    public static double portalCoordinate(double value, double min, double max) {
        double inset = Math.min(16D, Math.max(0D, (max - min) / 2D - 1D));
        return Math.max(min + inset, Math.min(Math.nextDown(max - inset), value));
    }
    public static boolean yellow(ItemStack stack) {
        return stack.getItem() instanceof PortalGunItem gun && gun.tier() == PortalGunTier.EVIL_MORTY
            && ServerConfig.evilMortyBypassesWorldBorder();
    }
    public boolean has(UUID player, UUID universe) {
        return passes.getOrDefault(universe, Set.of()).contains(player);
    }
    public boolean grant(UUID player, UUID universe) {
        boolean added = passes.computeIfAbsent(universe, ignored -> new HashSet<>()).add(player);
        if (added) setDirty();
        return added;
    }
    public void removed(UUID universe) { if (passes.remove(universe) != null) setDirty(); }
    public static boolean exempt(Entity entity) {
        if (entity == null || !(entity.level() instanceof ServerLevel level) || !WorldMountAdapter.owns(level)) return false;
        UniverseBorders permissions = get(level.getServer());
        UUID universe = WorldMountAdapter.id(level);
        if (entity instanceof ServerPlayer player) return permissions.has(player.getUUID(), universe);
        if (!(entity.getControllingPassenger() instanceof ServerPlayer driver)
                || !permissions.has(driver.getUUID(), universe)) return false;
        // Every player carried by a vehicle must already own this universe's permission.
        for (Entity passenger : entity.getIndirectPassengers()) {
            if (passenger instanceof ServerPlayer player && !permissions.has(player.getUUID(), universe)) return false;
        }
        return true;
    }
    public static void traversed(Entity entity, PortalEntity source, PortalEntity target) {
        if (!(entity instanceof ServerPlayer player) || source.style() != PortalStyle.YELLOW || target == null
                || !PortalHooks.data(source).getBoolean(ROUTE) || !PortalHooks.data(target).getBoolean(ROUTE)) return;
        ServerLevel level = player.serverLevel();
        if (!WorldMountAdapter.owns(level) || level.getWorldBorder().isWithinBounds(player.getBoundingBox())) return;
        UUID universe = WorldMountAdapter.id(level);
        if (get(player.server).grant(player.getUUID(), universe)) {
            Diagnostics.info("UNIVERSE_BORDER_PASS", "player", player.getUUID(), "universe", universe, "pair", source.pairId());
        }
        sync(player, level);
    }
    public static void sync(ServerPlayer player, ServerLevel level) {
        if (WorldMountAdapter.owns(level)) player.connection.send(packet(player, level));
        cn.zzydd.ricktechnology.addon.network.UniverseNetwork.border(player,
            WorldMountAdapter.owns(level) && !get(level.getServer()).has(player.getUUID(), WorldMountAdapter.id(level))
                ? net.minecraft.network.chat.Component.translatable("hud.rick_technology_addon.universe.border")
                : net.minecraft.network.chat.Component.empty());
    }
    private static ClientboundInitializeBorderPacket packet(ServerPlayer player, ServerLevel level) {
        WorldBorder border = level.getWorldBorder();
        if (get(level.getServer()).has(player.getUUID(), WorldMountAdapter.id(level))) {
            border = new WorldBorder();
            border.setAbsoluteMaxSize(Integer.MAX_VALUE); border.setSize(2D * Integer.MAX_VALUE);
            border.setWarningBlocks(0); border.setWarningTime(0);
        } else if (level.dimensionType().coordinateScale() != 1D) {
            // The receiving Level applies its own scale. Send the raw center, like vanilla's
            // overworld packet, without ever moving the server's physical wall.
            var copy = new WorldBorder();
            copy.applySettings(border.createSettings());
            double scale = level.dimensionType().coordinateScale();
            copy.setCenter(border.getCenterX() * scale, border.getCenterZ() * scale);
            border = copy;
        }
        return new ClientboundInitializeBorderPacket(border);
    }
    /** Vanilla broadcasts overworld border edits globally; preserve each parallel player's view. */
    public static Packet<?> broadcast(ServerPlayer player, Packet<?> packet) {
        if (packet instanceof ClientboundInitializeBorderPacket || packet instanceof ClientboundSetBorderCenterPacket
                || packet instanceof ClientboundSetBorderLerpSizePacket || packet instanceof ClientboundSetBorderSizePacket
                || packet instanceof ClientboundSetBorderWarningDelayPacket || packet instanceof ClientboundSetBorderWarningDistancePacket) {
            if (!WorldMountAdapter.owns(player.serverLevel())) return packet;
            return packet(player, player.serverLevel());
        }
        return packet;
    }
    @Override public CompoundTag save(CompoundTag root) {
        ListTag rows = new ListTag();
        passes.forEach((universe, players) -> {
            CompoundTag row = new CompoundTag(); row.putUUID("universe", universe);
            ListTag people = new ListTag();
            for (UUID player : players) people.add(NbtUtils.createUUID(player));
            row.put("players", people); rows.add(row);
        });
        root.put("passes", rows); return root;
    }
    public static UniverseBorders load(CompoundTag root) {
        UniverseBorders result = new UniverseBorders();
        for (Tag value : root.getList("passes", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag)value;
            Set<UUID> players = new HashSet<>();
            for (Tag player : row.getList("players", Tag.TAG_INT_ARRAY)) players.add(NbtUtils.loadUUID(player));
            result.passes.put(row.getUUID("universe"), players);
        }
        return result;
    }
}
