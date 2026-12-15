/** 【主附属】连接模块装卸、铁砧、库存与枪资源服务。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 外部入口：Forge 事件订阅；维护事件优先级和注册位置时一并核对以下服务调用。
 * 本类直接引用：
 * {@code upgrade/ModuleClock.java}、{@code RickTechnologyAddon.java}、{@code upgrade/UpgradePortals.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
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
            UpgradePortals.register(portal);
            cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService.joined(portal);
        }
    }
    @SubscribeEvent public static void left(EntityLeaveLevelEvent event) {
        if(event.getEntity() instanceof PortalEntity portal)UpgradePortals.remove(portal);
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event){UpgradePortals.stop(event.getServer());ModuleClock.clear();}
}
