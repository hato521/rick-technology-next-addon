/** 【本体】在枪面板添加升级入口，六槽物品和装卸校验归主附属 UpgradeMenu。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code network/AddonNetwork.java}、{@code Diagnostics.java}、{@code client/GunPanel.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code client/ClientEvents.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.screen.PortalGunScreen;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

public final class UpgradeControls {
    private UpgradeControls(){}
    public static void attach(PortalGunScreen screen) {
        screen.addNavigation(100,Component.translatable("gui.rick_technology_addon.upgrades"),ConsoleIcons.MODULES, () -> {
            if (WeaponPanelLocks.locked(screen) || screen.captureDraft()) {
                UniverseClient.remember(screen);
                AddonNetwork.send(new AddonNetwork.OpenUpgrades(screen.getMenu().containerId, screen.hand().ordinal()));
            }
        });
    }
}
