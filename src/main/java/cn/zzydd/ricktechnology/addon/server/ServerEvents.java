/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 外部入口：Forge 事件订阅；维护事件优先级和注册位置时一并核对以下服务调用。
 * 本类直接引用：
 * {@code portal/EmergencyOpening.java}、{@code server/HeightFeedback.java}、{@code upgrade/ModuleClock.java}
 * {@code logging/PerformanceTracker.java}、{@code RickTechnologyAddon.java}
 * {@code server/ServerRuntime.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.logging.PerformanceTracker;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class ServerEvents {
    // Forge has already constructed dependencies and loaded this world's server configuration.
    @SubscribeEvent public static void started(ServerStartedEvent event) {
        cn.zzydd.ricktechnology.addon.portal.EmergencyOpening.serverStarted();
        cn.zzydd.ricktechnology.addon.portal.HeightCorrection.serverStarted();
    }
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event) {
        var runtime=ServerRuntime.get(event.getServer());
        if(event.phase==TickEvent.Phase.START){runtime.performance.tickStarted();return;}
        cn.zzydd.ricktechnology.addon.network.CustomsPackets.tick(event.getServer());
        long started=PerformanceTracker.begin();
        try{runtime.tick();HeightFeedback.flush();cn.zzydd.ricktechnology.addon.upgrade.ModuleClock.serverTick(event.getServer());}finally{
            runtime.performance.end(PerformanceTracker.Task.RUNTIME_TICK,started);runtime.performance.tickFinished();
        }
    }
    @SubscribeEvent public static void carriedEquipment(TickEvent.PlayerTickEvent event) {
        if(event.phase==TickEvent.Phase.END&&event.player instanceof ServerPlayer player) {
            if (player.tickCount % 20 == 0)
                cn.zzydd.ricktechnology.addon.citadel.resident.FieldFare.retry(player);
            try {cn.zzydd.ricktechnology.addon.upgrade.CarriedContainers.observeEquipment(player);}
            catch(RuntimeException failure){cn.zzydd.ricktechnology.addon.compat.CarriedEquipment.report(failure);}
        }
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void joined(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level) ServerRuntime.get(level.getServer()).queueObservation(event.getEntity());
    }
    @SubscribeEvent public static void moved(EntityEvent.EnteringSection event) {
        if (event.didChunkChange() && event.getEntity().level() instanceof ServerLevel level)
            ServerRuntime.get(level.getServer()).queueMovement(event.getEntity());
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void death(LivingDeathEvent event) {
        if (event.getEntity().level() instanceof ServerLevel level) ServerRuntime.get(level.getServer()).queueDeath(event.getEntity());
    }
    @SubscribeEvent public static void left(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level) ServerRuntime.get(level.getServer()).queueRemoval(event.getEntity());
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ServerRuntime.get(player.server).loggedIn(player);
            cn.zzydd.ricktechnology.addon.citadel.resident.FieldFare.retry(player);
        }
    }
    @SubscribeEvent public static void copyReturnFare(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer original && event.getEntity() instanceof ServerPlayer copy)
            cn.zzydd.ricktechnology.addon.citadel.resident.FieldFare.copy(original, copy);
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            cn.zzydd.ricktechnology.addon.network.CustomsPackets.clear(player);
            cn.zzydd.ricktechnology.addon.upgrade.ModuleClock.loggedOut(player);
            ServerRuntime.get(player.server).loggedOut(player);
        }
    }
    @SubscribeEvent public static void customsTravel(PlayerEvent.PlayerChangedDimensionEvent event) {
        if(event.getEntity() instanceof ServerPlayer player)
            cn.zzydd.ricktechnology.addon.network.CustomsPackets.clear(player);
    }
    @SubscribeEvent public static void stopping(ServerStoppingEvent event) {ServerRuntime.prepareStop(event.getServer());}
    @SubscribeEvent public static void unloading(LevelEvent.Unload event) {
        if(event.getLevel() instanceof ServerLevel level)ServerRuntime.unload(level);
    }
    @SubscribeEvent public static void stop(ServerStoppedEvent event) { ServerRuntime.stop(event.getServer());HeightFeedback.clear();cn.zzydd.ricktechnology.addon.network.CustomsPackets.stop(); }
}
