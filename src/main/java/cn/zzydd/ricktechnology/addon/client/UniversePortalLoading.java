package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.network.UniverseNetwork;
import cn.zzydd.ricktechnology.addon.network.UniversePackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;

/**
 * Linked: UniversePortals request lifetime and UniverseClient packet/logout dispatcher.
 * Reuses vanilla terrain-loading presentation without its 30s auto-close or single-player pause.
 * No fake respawn packet or early client dimension switch: the real transfer still waits for FULL.
 */
public final class UniversePortalLoading {
    private static final PortalWaitState STATE = new PortalWaitState();
    private static WaitingScreen screen;
    private UniversePortalLoading() {}
    public static void accept(UniversePackets.PortalWait packet) {
        if (!STATE.accept(packet.request(), packet.waiting())) return;
        Minecraft mc = Minecraft.getInstance();
        if (packet.waiting() && mc.player != null && mc.level != null) {
            screen = new WaitingScreen(packet.request());
            mc.setScreen(screen);
        } else {
            // Success has already installed vanilla's actual ReceivingLevelScreen. Never close it.
            if (mc.screen == screen) mc.setScreen(null);
            screen = null;
        }
    }
    public static void clear() {
        STATE.clear();
        screen = null;
    }
    private static final class WaitingScreen extends ReceivingLevelScreen {
        private final long request;
        private boolean cancelSent;
        WaitingScreen(long request) { this.request = request; }
        @Override public void tick() {
            // Only the matching server completion can dismiss preparation.
            // Vanilla's normal loading screen takes over after the actual dimension-change packet.
        }
        @Override public boolean shouldCloseOnEsc() { return true; }
        @Override public void onClose() {
            if (!cancelSent) {
                cancelSent = true;
                UniverseNetwork.cancelPortal(request);
            }
        }
    }
}
