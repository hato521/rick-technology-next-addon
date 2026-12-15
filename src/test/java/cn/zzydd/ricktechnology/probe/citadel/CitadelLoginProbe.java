package cn.zzydd.ricktechnology.probe.citadel;

import cn.zzydd.ricktechnology.addon.citadel.CitadelAccess;
import cn.zzydd.ricktechnology.addon.citadel.recovery.CitadelRecovery;
import cn.zzydd.ricktechnology.addon.parallel.LoginAdmission;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.login.ClientboundGameProfilePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class CitadelLoginProbe {
    public static CompletableFuture<Void> run(MinecraftServer server) {
        return CompletableFuture.completedFuture(null).thenComposeAsync(ignored -> check(server),
            CompletableFuture.delayedExecutor(50, java.util.concurrent.TimeUnit.MILLISECONDS, server));
    }

    private static CompletableFuture<Void> check(MinecraftServer server) {
        if (!CitadelAccess.open(server) || !CitadelRecovery.get(server).requestManual()) throw new AssertionError("Expected a clean disposable city");
        var list = server.getPlayerList();
        var profile = new GameProfile(UUID.randomUUID(), "CityLoginProbe");
        var disk = new ServerPlayer(server, server.getLevel(CitadelAccess.KEY), profile);
        disk.moveTo(8.5, 199, 58.5, 0, 0);
        var bed = new CompoundTag();
        bed.putLong("Pos", server.overworld().getSharedSpawnPos().asLong());
        bed.putFloat("Angle", 0);
        var scope = new CompoundTag();
        scope.put("OverworldBed", bed);
        cn.zzydd.ricktechnology.addon.compat.EntityIdentity.data(disk).put("rick_technology_addon_citadel_respawns", scope);
        net.minecraft.nbt.CompoundTag playerData = disk.saveWithoutId(new CompoundTag());
        if (!"minecraft:overworld".equals(playerData.getString("Dimension")) || !playerData.contains("rick_technology_addon_city_login"))
            throw new AssertionError("City logout is not portable to a base-only server");
        var directory = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.PLAYER_DATA_DIR);
        try {
            java.nio.file.Files.createDirectories(directory);
            net.minecraft.nbt.NbtIo.writeCompressed(playerData, directory.resolve(profile.getId() + ".dat").toFile());
        } catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }

        List<Packet<?>> sent = new ArrayList<>();
        var transport = new Connection(PacketFlow.SERVERBOUND) {
            @Override public void send(Packet<?> packet) { sent.add(packet); }
            @Override public void send(Packet<?> packet, PacketSendListener callback) { sent.add(packet); }
        };
        var channel = new EmbeddedChannel(transport);
        var listener = new ServerLoginPacketListenerImpl(server, transport);
        transport.setListener(listener);
        ObfuscationReflectionHelper.setPrivateValue(ServerLoginPacketListenerImpl.class, listener, profile, "f_10021_");
        var result = new CompletableFuture<Void>();
        try {
            listener.handleAcceptedLogin();
            if (!((LoginAdmission)listener).rtaddon$awaitingPlacement() || sent.stream().anyMatch(ClientboundGameProfilePacket.class::isInstance))
                throw new AssertionError("Login advanced while fallback was still preparing");
            await(server, profile, sent, result, server.getTickCount() + 180);
        } catch (Throwable failure) { result.completeExceptionally(failure); }
        return result.whenCompleteAsync((ignored, failure) -> {
            var player = list.getPlayer(profile.getId());
            if (player != null) list.remove(player);
            channel.finishAndReleaseAll();
        }, server);
    }

    private static void await(MinecraftServer server, GameProfile profile, List<Packet<?>> sent, CompletableFuture<Void> result, int deadline) {
        var player = server.getPlayerList().getPlayer(profile.getId());
        if (player != null) {
            int login = -1, play = -1;
            for (int index = 0; index < sent.size(); index++) {
                if (sent.get(index) instanceof ClientboundGameProfilePacket) {
                    if (login >= 0) { result.completeExceptionally(new AssertionError("Duplicate login success")); return; }
                    login = index;
                }
                if (sent.get(index) instanceof ClientboundLoginPacket) play = index;
            }
            if (login < 0 || play <= login || player.serverLevel() != server.overworld())
                result.completeExceptionally(new AssertionError("Bad fallback or login/play packet order: " + login + "/" + play));
            else {
                System.out.println("CITADEL_LOGIN_ORDER_PASS saved city resident, sealed city, pending fallback, native LOGIN before PLAY");
                result.complete(null);
            }
        } else if (server.getTickCount() >= deadline) result.completeExceptionally(new AssertionError("Placement stalled"));
        else CompletableFuture.delayedExecutor(50, java.util.concurrent.TimeUnit.MILLISECONDS, server)
            .execute(() -> await(server, profile, sent, result, deadline));
    }
}
