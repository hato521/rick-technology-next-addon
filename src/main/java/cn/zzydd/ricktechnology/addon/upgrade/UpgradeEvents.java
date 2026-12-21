/** 【主附属】连接模块装卸、铁砧、库存与枪资源服务。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 外部入口：Forge 事件订阅；维护事件优先级和注册位置时一并核对以下服务调用。
 * 本类直接引用：
 * {@code upgrade/ModuleClock.java}、{@code RickTechnologyAddon.java}、{@code upgrade/UpgradePortals.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class UpgradeEvents {
    @SubscribeEvent public static void joined(EntityJoinLevelEvent event) {
        if(event.getEntity() instanceof PortalEntity portal){
            if (!event.getLevel().isClientSide) importInitialOverlap(portal);
            UpgradePortals.register(portal);
            cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService.joined(portal);
        }
    }

    // 【迁移】LEGACY_BOUND_ARRIVAL: old ForgeData belongs to this addon. Import before world
    // registration, even if the selected player has not logged in. Native save data wins.
    private static void importInitialOverlap(PortalEntity portal) {
        var data = EntityIdentity.data(portal);
        String key = "rick_technology_addon:bound_arrival";
        if (!data.hasUUID(key)) return;
        var selected = data.getUUID(key);
        boolean imported = portal.restoreInitialOverlap(selected);
        data.remove(key);
        Diagnostics.debug("BOUND_ARRIVAL_IMPORT", "pair", portal.pairId(), "entity", selected, "imported", imported);
    }

    @SubscribeEvent public static void left(EntityLeaveLevelEvent event) {
        if(event.getEntity() instanceof PortalEntity portal)UpgradePortals.remove(portal);
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event){UpgradePortals.stop(event.getServer());ModuleClock.clear();}
}
