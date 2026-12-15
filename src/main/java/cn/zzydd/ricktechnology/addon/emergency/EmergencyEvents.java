/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 外部入口：Forge 事件订阅；维护事件优先级和注册位置时一并核对以下服务调用。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code emergency/AftermathEffects.java}
 * {@code emergency/EmergencyHeat.java}、{@code emergency/HeatLedger.java}、{@code RickTechnologyAddon.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */

package cn.zzydd.ricktechnology.addon.emergency;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Forge adapters for HeatLedger and AftermathEffects; no chunks loaded for stored guns. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class EmergencyEvents {
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event){
        if(event.phase==TickEvent.Phase.END)HeatLedger.get(event.getServer()).tick(event.getServer().overworld().getGameTime(),AddonConfig.settings().emergencyAftermath());
    }
    @SubscribeEvent public static void menu(TickEvent.PlayerTickEvent event){
        if(event.phase!=TickEvent.Phase.END||!(event.player instanceof ServerPlayer player)||player.tickCount%20!=0
                ||player.containerMenu==player.inventoryMenu)return;
        // Loaded open container only; never recursively enumerate inventories or worlds.
        var slots=player.containerMenu.slots;
        for(int i=0;i<Math.min(512,slots.size());i++)EmergencyHeat.refresh(player,slots.get(i).getItem());
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event){if(event.getEntity() instanceof ServerPlayer p)AftermathEffects.sync(p);}
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event){if(event.getEntity() instanceof ServerPlayer p)AftermathEffects.sync(p);}
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent event){if(event.getEntity() instanceof ServerPlayer p)AftermathEffects.sync(p);}
}
