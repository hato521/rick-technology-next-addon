package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.citadel.CitadelAdmin;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import net.minecraft.client.Minecraft;
import net.minecraft.world.inventory.AbstractContainerMenu;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeMenu;

public final class ClientCitadel {
    private static boolean open;
    private static AbstractContainerMenu menu;
    private static CitadelAdmin.Status status;

    private ClientCitadel() {}

    public static boolean open() { return open; }
    static CitadelAdmin.Status status(AbstractContainerMenu current) { return current == menu ? status : null; }

    static void receive(Object packet) {
        if (packet instanceof AddonNetwork.CitadelAvailability availability) open = availability.open();
        if (packet instanceof CitadelAdmin.Status update) {
            var player = Minecraft.getInstance().player;
            if (player != null && (player.containerMenu instanceof PortalGunMenu || player.containerMenu instanceof UpgradeMenu)
                    && player.containerMenu.containerId == update.menu()) {
                menu = player.containerMenu;
                status = update;
            }
        }
    }

    static void clear() { open = false; menu = null; status = null; }
}
