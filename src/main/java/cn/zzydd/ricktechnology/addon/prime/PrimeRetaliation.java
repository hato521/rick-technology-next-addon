package cn.zzydd.ricktechnology.addon.prime;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.citadel.resident.ResidentDoor;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import cn.zzydd.ricktechnology.addon.server.EmergencyService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** PrimeInvitation calls start at the completed departure. Only pending owners advance their online clock. */
@Mod.EventBusSubscriber(modid = RickTechnologyAddon.ID)
public final class PrimeRetaliation extends SavedData {
    static final String TNT_MARK = "rick_technology_addon:prime_tnt";
    private static final String FILE = "rick_technology_addon_prime_retaliation";
    private final Map<UUID, Pending> pending = new HashMap<>();
    private final java.util.Set<UUID> admitted = new java.util.HashSet<>();

    private static final class Pending {
        int attempt;
        int remaining = 100;
        boolean hunt;
        String lastDimension = "";
        long lastChunk;
        // The visual is noSave. An interrupted drop stays due in SavedData until it can open a new door.
        ResidentDoor door;

        void closeDoor() {
            if (door != null) door.close();
            door = null;
        }
    }

    private static PrimeRetaliation get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(PrimeRetaliation::load, PrimeRetaliation::new, FILE);
    }

    public static void start(ServerPlayer player) {
        start(player, null);
    }

    /** Hunt incidents use a persisted receipt so a late retry cannot admit the same TNT twice. */
    public static boolean start(ServerPlayer player, UUID incident) {
        if (player.getServer() == null || !player.getServer().isSameThread()) return false;
        PrimeRetaliation data = get(player.server);
        if (incident != null && data.admitted.contains(incident)) return true;
        Pending entry = new Pending();
        entry.hunt = incident != null;
        if (entry.hunt) entry.remaining = 0;
        if (data.pending.putIfAbsent(player.getUUID(), entry) != null) return false;
        if (entry.hunt) data.admitted.add(incident);
        data.setDirty();
        Diagnostics.info("PRIME_RETALIATION_PENDING", "player", player.getUUID(), "hunt", entry.hunt);
        if (entry.hunt) data.advance(player);
        return true;
    }

    // Count before PrimeInvitation can finish a departure in the same END event.
    @SubscribeEvent(priority = EventPriority.HIGH) public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.player instanceof ServerPlayer player) {
            get(player.server).advance(player);
        }
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) { pause(event); }
    @SubscribeEvent public static void changedLevel(PlayerEvent.PlayerChangedDimensionEvent event) { pause(event); }
    @SubscribeEvent public static void clonePlayer(PlayerEvent.Clone event) { pause(event); }

    private static void pause(PlayerEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Pending p = get(player.server).pending.get(player.getUUID());
            if (p != null) p.closeDoor();
        }
    }

    private void advance(ServerPlayer player) {
        Pending entry = pending.get(player.getUUID());
        if (entry == null) return;
        if (!player.isAlive()) {
            entry.closeDoor();
            return;
        }
        if (entry.remaining > 0) {
            --entry.remaining;
            setDirty();
            if (entry.remaining > 0) return;
        }
        if (entry.door != null) {
            release(player, entry);
            return;
        }
        // An expired attempt stays due until the player reaches dry ground.
        if (!onDryGround(player)) return;
        ServerLevel level = player.serverLevel();
        long chunk = player.chunkPosition().toLong();
        String dimension = level.dimension().location().toString();
        if (entry.attempt == 3 && chunk == entry.lastChunk && dimension.equals(entry.lastDimension)) return;
        Vec3 spot = inFront(player);
        if (spot == null && entry.attempt >= 2) spot = free(level, player.position().add(0, 2, 0), null);
        if (spot == null && entry.attempt == 2) {
            var waypoint = EmergencyService.pinned(player);
            if (waypoint != null && WorldMountAdapter.id(waypoint.dimension()) == null) {
                ServerLevel target = player.server.getLevel(ResourceKey.create(Registries.DIMENSION, waypoint.dimension()));
                if (target != null) {
                    Vec3 pin = new Vec3(waypoint.x() + .5, waypoint.y(), waypoint.z() + .5);
                    spot = free(target, pin, null);
                    if (spot != null) level = target;
                }
            }
        }
        if (spot == null) {
            missed(player, entry);
            return;
        }
        entry.door = ResidentDoor.openDrop(level, spot);
        if (entry.door == null) {
            denied(player, entry);
            Diagnostics.debug("PRIME_RETALIATION_DOOR_DENIED", "player", player.getUUID());
        }
    }

    private void missed(ServerPlayer player, Pending entry) {
        entry.attempt = Math.min(3, entry.attempt + 1);
        entry.remaining = entry.attempt == 1 ? 600 : entry.attempt == 2 ? 1200 : 0;
        entry.lastDimension = player.level().dimension().location().toString();
        entry.lastChunk = player.chunkPosition().toLong();
        setDirty();
    }

    private static boolean onDryGround(ServerPlayer player) {
        return player.onGround() && !player.isInWater() && !player.isFallFlying() && !player.getAbilities().flying;
    }

    private void release(ServerPlayer player, Pending entry) {
        ResidentDoor door = entry.door;
        if (door.isRemoved()) {
            entry.closeDoor();
            denied(player, entry);
            return;
        }
        if (!door.openedFor(4)) return;
        if (!onDryGround(player)) {
            entry.closeDoor();
            return;
        }
        ServerLevel level = (ServerLevel)door.level();
        Vec3 spot = door.position();
        if (free(level, spot, null) == null) {
            entry.closeDoor();
            missed(player, entry);
            return;
        }
        PrimedTnt tnt = new PrimedTnt(level, spot.x, spot.y, spot.z, null);
        EntityIdentity.data(tnt).putBoolean(TNT_MARK, true);
        tnt.setFuse(40);
        tnt.setDeltaMovement(Vec3.ZERO);
        boolean spawned;
        try {
            spawned = level.addFreshEntity(tnt);
        } finally {
            entry.closeDoor();
        }
        if (spawned) {
            pending.remove(player.getUUID());
            setDirty();
        } else denied(player, entry);
        Diagnostics.info("PRIME_RETALIATION_DROP", "player", player.getUUID(), "dimension", level.dimension().location(),
            "position", BlockPos.containing(spot), "spawned", spawned);
    }

    private void denied(ServerPlayer player, Pending entry) {
        // The invitation retains its original cancellation semantics. Hunt retries only through the same
        // protected placement code and stays due when a region or entity protection denies the attempt.
        if (entry.hunt) missed(player, entry);
        else {
            pending.remove(player.getUUID());
            setDirty();
        }
    }

    private static Vec3 inFront(ServerPlayer player) {
        Vec3 forward = Vec3.directionFromRotation(0, player.getYRot());
        Vec3 center = player.position().add(forward.scale(2)).add(0, 3, 0);
        Vec3 side = new Vec3(-forward.z, 0, forward.x);
        for (int offset : new int[]{0, -1, 1}) {
            Vec3 found = free(player.serverLevel(), center.add(side.scale(offset)), player);
            if (found != null) return found;
        }
        return null;
    }

    private static Vec3 free(ServerLevel level, Vec3 point, ServerPlayer viewer) {
        AABB box = new AABB(point.x-.49, point.y, point.z-.49, point.x+.49, point.y+.98, point.z+.49);
        if (box.minY < level.getMinBuildHeight() || box.maxY > level.getMaxBuildHeight()
                || !level.getWorldBorder().isWithinBounds(box)) return null;
        // Collision and sight checks only see already present chunks, including the edge of a large block shape.
        AABB reads = (viewer == null ? box : box.expandTowards(viewer.getEyePosition().subtract(point))).inflate(1);
        for (int x = ((int)Math.floor(reads.minX)) >> 4; x <= ((int)Math.floor(reads.maxX)) >> 4; x++)
            for (int z = ((int)Math.floor(reads.minZ)) >> 4; z <= ((int)Math.floor(reads.maxZ)) >> 4; z++)
                if (level.getChunkSource().getChunkNow(x, z) == null) return null;
        if (!level.noCollision(null, box) || level.containsAnyLiquid(box)) return null;
        if (viewer != null && level.clip(new ClipContext(viewer.getEyePosition(), point.add(0,.49,0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, viewer)).getType() != HitResult.Type.MISS) return null;
        return point;
    }

    @Override public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        pending.forEach((id, p) -> {
            CompoundTag row = new CompoundTag();
            row.putUUID("owner", id);
            row.putInt("attempt", p.attempt);
            row.putInt("remaining", p.remaining);
            if (p.hunt) row.putBoolean("hunt", true);
            row.putString("dimension", p.lastDimension);
            row.putLong("chunk", p.lastChunk);
            list.add(row);
        });
        tag.put("pending", list);
        ListTag receipts = new ListTag();
        admitted.forEach(id -> receipts.add(net.minecraft.nbt.NbtUtils.createUUID(id)));
        tag.put("huntAdmitted", receipts);
        return tag;
    }

    private static PrimeRetaliation load(CompoundTag tag) {
        PrimeRetaliation data = new PrimeRetaliation();
        for (Tag item : tag.getList("pending", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag)item;
            if (!row.hasUUID("owner")) continue;
            Pending p = new Pending();
            p.attempt = Math.max(0, Math.min(3, row.getInt("attempt")));
            p.remaining = Math.max(0, Math.min(1200, row.getInt("remaining")));
            p.hunt = row.getBoolean("hunt");
            p.lastDimension = row.getString("dimension");
            p.lastChunk = row.getLong("chunk");
            data.pending.put(row.getUUID("owner"), p);
        }
        for (Tag receipt : tag.getList("huntAdmitted", Tag.TAG_INT_ARRAY)) {
            if (((net.minecraft.nbt.IntArrayTag)receipt).size() == 4)
                data.admitted.add(net.minecraft.nbt.NbtUtils.loadUUID(receipt));
        }
        return data;
    }
}
