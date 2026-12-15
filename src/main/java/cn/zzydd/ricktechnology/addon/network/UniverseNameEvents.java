package cn.zzydd.ricktechnology.addon.network;

import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeMenu;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Address labels are sent at connection/menu boundaries, never scanned each tick. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID)
public final class UniverseNameEvents {
    private UniverseNameEvents() {}
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if(event.getEntity() instanceof ServerPlayer player)UniverseNetwork.names(player);
    }
    @SubscribeEvent public static void menu(PlayerContainerEvent.Open event) {
        if(event.getEntity() instanceof ServerPlayer player
                &&(event.getContainer() instanceof PortalGunMenu||event.getContainer() instanceof UpgradeMenu))
            UniverseNetwork.names(player);
    }
}
