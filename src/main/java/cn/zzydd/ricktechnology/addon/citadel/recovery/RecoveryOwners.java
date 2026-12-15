package cn.zzydd.ricktechnology.addon.citadel.recovery;

import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

final class RecoveryOwners {
    record Anchor(ResourceKey<Level> dimension, double x, double y, double z) {
        Anchor {
            if (dimension == null || dimension.equals(CitadelRecovery.DIMENSION)
                || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
                throw new IllegalArgumentException("Invalid city-external owner anchor");
            }
        }

        static Anchor of(ServerPlayer player) {
            return new Anchor(player.level().dimension(), player.getX(), player.getY(), player.getZ());
        }

        static Anchor load(CompoundTag tag) {
            if (!tag.contains("x", net.minecraft.nbt.Tag.TAG_DOUBLE) || !tag.contains("y", net.minecraft.nbt.Tag.TAG_DOUBLE)
                || !tag.contains("z", net.minecraft.nbt.Tag.TAG_DOUBLE)) throw new IllegalArgumentException("Incomplete owner anchor");
            return new Anchor(key(tag.getString("dimension")), tag.getDouble("x"), tag.getDouble("y"), tag.getDouble("z"));
        }

        void save(CompoundTag tag) {
            tag.putString("dimension", dimension.location().toString());
            tag.putDouble("x", x);
            tag.putDouble("y", y);
            tag.putDouble("z", z);
        }

        BlockPos position() { return BlockPos.containing(x, y, z); }

        private static ResourceKey<Level> key(String name) {
            var location = ResourceLocation.tryParse(name);
            return location == null ? null : ResourceKey.create(Registries.DIMENSION, location);
        }
    }

    private final MinecraftServer server;
    private final RecoveryData data;
    private final Map<UUID, Anchor> live = new HashMap<>();

    RecoveryOwners(MinecraftServer server, RecoveryData data) {
        this.server = server;
        this.data = data;
    }

    void sample(ServerPlayer player) {
        if (player.isAlive() && !player.level().dimension().equals(CitadelRecovery.DIMENSION)) {
            live.put(player.getUUID(), Anchor.of(player));
        }
    }

    void remember(ServerPlayer player) {
        sample(player);
        Anchor anchor = live.remove(player.getUUID());
        if (anchor != null && !anchor.equals(data.outside.put(player.getUUID(), anchor))) data.setDirty();
    }

    CompletableFuture<Anchor> preferred(UUID owner) {
        var online = server.getPlayerList().getPlayer(owner);
        if (online != null) {
            sample(online);
            return CompletableFuture.completedFuture(live.get(owner));
        }
        Path file = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(owner + ".dat");
        return CompletableFuture.supplyAsync(() -> readOffline(file), Util.ioPool());
    }

    Anchor destination(UUID owner, Anchor preferred) {
        if (available(preferred)) return preferred;
        Anchor previous = data.outside.get(owner);
        if (available(previous)) return previous;
        return spawn();
    }

    Anchor spawn() {
        ServerLevel overworld = server.overworld();
        BlockPos spawn = overworld.getSharedSpawnPos();
        return new Anchor(overworld.dimension(), spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5);
    }

    private boolean available(Anchor anchor) {
        if (anchor == null) return false;
        ServerLevel level = server.getLevel(anchor.dimension());
        return level != null && !level.isOutsideBuildHeight(anchor.position())
            && level.getWorldBorder().isWithinBounds(anchor.position());
    }

    private static Anchor readOffline(Path file) {
        if (Files.notExists(file)) return null;
        try {
            CompoundTag saved = NbtIo.readCompressed(file.toFile());
            var dimension = Anchor.key(saved.getString("Dimension"));
            var position = saved.getList("Pos", Tag.TAG_DOUBLE);
            if (dimension == null || dimension.equals(CitadelRecovery.DIMENSION) || position.size() != 3) return null;
            double x = position.getDouble(0), y = position.getDouble(1), z = position.getDouble(2);
            return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z) ? new Anchor(dimension, x, y, z) : null;
        } catch (IOException problem) {
            throw new CompletionException(problem);
        }
    }
}
