package cn.zzydd.ricktechnology.addon.compat;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.server.ServerRuntime;
import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.ModList;

/** BTC is optional. Negotiate its pin lifecycle once; older BTC packages retain their original behavior. */
public final class BtcEmergencyBridge {
    private static Method hold;
    private static Method release;

    private BtcEmergencyBridge() {}

    public static void register() {
        if (!ModList.get().isLoaded("rick_technology_btc")) return;
        try {
            Class<?> type = Class.forName("cn.zzydd.mcmod.rick_technology_btc.api.BtcEmergencyEvents");
            BiConsumer<ServerPlayer, ResourceLocation> clear = (player, target) ->
                    ServerRuntime.get(player.server).emergency.clearExternalPin(player, target);
            Consumer<ServerPlayer> rescued = player -> {
                ServerRuntime.get(player.server).selections.newIntent(player, "btc_rescue");
                var item = player.getMainHandItem().getItem();
                if (item instanceof PortalGunItem && player.getCooldowns().isOnCooldown(item))
                    ((CooldownAccess)player.getCooldowns()).rtaddon$markBtc(item);
            };
            hold = type.getMethod("hold", ServerPlayer.class, ResourceLocation.class);
            release = type.getMethod("release", MinecraftServer.class, UUID.class);
            type.getMethod("bind", BiConsumer.class, Consumer.class).invoke(null, clear, rescued);
        } catch (ClassNotFoundException olderBtc) {
            // 0.0.1 and 0.0.2beta1 only support integrated saves.
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("BTC emergency pin contract failed", failure);
        }
    }

    /** An integrated server can also ask BTC to warm a pinned save. Expedition routing keeps its dedicated-server contract. */
    public static boolean supportsPins() { return hold != null; }

    public static boolean available(MinecraftServer server) {
        return hold != null && server.isDedicatedServer();
    }

    public static void hold(ServerPlayer owner, ResourceLocation dimension) {
        try {
            var ready = (CompletableFuture<?>)hold.invoke(null, owner, dimension);
            ready.whenComplete((ok, error) -> {
                if (error != null) Diagnostics.warn("BTC_PIN_PREPARE_FAILED", error, "owner", owner.getUUID(), "dimension", dimension);
                else Diagnostics.info("BTC_PIN_PREPARED", "owner", owner.getUUID(), "dimension", dimension, "held", ok);
            });
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Could not reserve BTC emergency destination", failure);
        }
    }

    public static void release(MinecraftServer server, UUID owner) {
        try { release.invoke(null, server, owner); }
        catch (ReflectiveOperationException failure) { throw new IllegalStateException("Could not release BTC emergency destination", failure); }
        Diagnostics.info("BTC_PIN_RELEASED", "owner", owner);
    }
}
