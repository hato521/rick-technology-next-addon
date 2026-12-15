package cn.zzydd.ricktechnology.addon.citadel;

import cn.zzydd.ricktechnology.addon.citadel.recovery.CitadelRecovery;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeMenu;
import net.minecraft.world.inventory.AbstractContainerMenu;

import java.util.UUID;

/** 联动：PortalGunMenu、PortalGunScreen、AddonNetwork 与 CitadelRecovery。 */
public final class CitadelAdmin {
    private CitadelAdmin() {}

    private static final java.util.Map<AbstractContainerMenu, Session> SESSIONS = new java.util.WeakHashMap<>();
    public static Session session(AbstractContainerMenu menu) { return SESSIONS.computeIfAbsent(menu, ignored -> new Session()); }

    public record Status(int menu, UUID session, long revision, String state, int percent, boolean resettable) {
        public void write(FriendlyByteBuf buffer) {
            buffer.writeVarInt(menu).writeUUID(session).writeLong(revision);
            buffer.writeUtf(state, 24).writeByte(percent).writeBoolean(resettable);
        }
        public static Status read(FriendlyByteBuf buffer) {
            return new Status(buffer.readVarInt(), buffer.readUUID(), buffer.readLong(), buffer.readUtf(24),
                buffer.readUnsignedByte(), buffer.readBoolean());
        }
    }

    public record Reset(int menu, UUID session, long revision, boolean confirm) {
        public void write(FriendlyByteBuf buffer) {
            buffer.writeVarInt(menu).writeUUID(session).writeLong(revision).writeBoolean(confirm);
        }
        public static Reset read(FriendlyByteBuf buffer) {
            return new Reset(buffer.readVarInt(), buffer.readUUID(), buffer.readLong(), buffer.readBoolean());
        }
    }

    public static final class Session {
        private final UUID token = UUID.randomUUID();
        private Status sent;
        private Long armed;

        public void synchronize(ServerPlayer player, AbstractContainerMenu menu) {
            if (!valid(player, menu)) { armed = null; return; }
            Status current = current(player, menu);
            if (!current.resettable() || armed != null && armed != current.revision()) armed = null;
            if (!current.equals(sent)) {
                AddonNetwork.send(player, current);
                sent = current;
            }
        }

        public void request(ServerPlayer player, AbstractContainerMenu menu, Reset reset) {
            if (!(menu instanceof UpgradeMenu) || !valid(player, menu) || !player.hasPermissions(2) || menu.containerId != reset.menu() || !token.equals(reset.session())) return;
            Status current = current(player, menu);
            if (!current.resettable() || current.revision() != reset.revision()) { armed = null; return; }
            if (!reset.confirm()) { armed = current.revision(); return; }
            Long previous = armed;
            armed = null;
            if (previous != null && previous == current.revision()) CitadelRecovery.get(player.server).requestManual();
            synchronize(player, menu);
        }

        private Status current(ServerPlayer player, AbstractContainerMenu menu) {
            var status = CitadelRecovery.get(player.server).status();
            return new Status(menu.containerId, token, status.revision(), status.state().toString(),
                status.percent(), player.hasPermissions(2) && status.mayReset());
        }

        private static boolean valid(ServerPlayer player, AbstractContainerMenu menu) {
            if (player.containerMenu != menu || !menu.stillValid(player)) return false;
            boolean held = menu instanceof UpgradeMenu upgrades ? player.getItemInHand(upgrades.hand()) == upgrades.gun()
                    : menu instanceof PortalGunMenu panel && panel.tier().crossDimensional() && player.getItemInHand(panel.hand()) == panel.gun();
            if (!held) return false;
            var online = player.server.getPlayerList();
            return online != null && online.getPlayer(player.getUUID()) == player;
        }
    }

    public static void request(Reset reset, ServerPlayer player) {
        if (player.containerMenu instanceof UpgradeMenu menu) session(menu).request(player, menu, reset);
    }
}
