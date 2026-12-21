package cn.zzydd.ricktechnology.addon.network;

import cn.zzydd.ricktechnology.addon.citadel.resident.CitadelMerchantMenu;
import cn.zzydd.ricktechnology.addon.parallel.UniverseDimension;
import net.minecraft.network.chat.Component;
import cn.zzydd.ricktechnology.addon.citadel.trade.PassagePrices;
import net.minecraftforge.network.NetworkDirection;

import java.util.function.Consumer;

/** Server quotes the active menu. The reply carries neither a price nor an address. */
public final class FieldPassagePackets {
    private FieldPassagePackets() {}

    public enum State { AVAILABLE, ASSIGNMENT, CARRIED, NO_ROUTE, BUSY }
    public record Quote(int menu, long nonce, UniverseDimension child, String destination, boolean city,
                        State state, PassagePrices.Fare fare) {}
    public record Request(int menu, long nonce) {}

    public static Component describe(UniverseDimension child, int count) {
        return Component.translatable("message.rt.passage.fee", count, PassagePrices.base(child).getHoverName());
    }

    static void register(Consumer<Object> client) {
        AddonNetwork.register(53, Quote.class, (q, b) -> {
            b.writeVarInt(q.menu); b.writeLong(q.nonce); b.writeEnum(q.child); b.writeUtf(q.destination, 128);
            b.writeBoolean(q.city); b.writeEnum(q.state); b.writeDouble(q.fare.multiplier());
            b.writeVarInt(q.fare.percent()); b.writeVarInt(q.fare.adjustment()); b.writeVarInt(q.fare.count());
        }, b -> new Quote(b.readVarInt(), b.readLong(), b.readEnum(UniverseDimension.class), b.readUtf(128),
                        b.readBoolean(), b.readEnum(State.class),
                        new PassagePrices.Fare(b.readDouble(), b.readVarInt(), b.readVarInt(), b.readVarInt())),
                NetworkDirection.PLAY_TO_CLIENT, (q, p) -> client.accept(q));
        AddonNetwork.register(54, Request.class, (q, b) -> {
            b.writeVarInt(q.menu); b.writeLong(q.nonce);
        }, b -> new Request(b.readVarInt(), b.readLong()), NetworkDirection.PLAY_TO_SERVER, (q, p) -> {
            if (p.containerMenu instanceof CitadelMerchantMenu m && m.containerId == q.menu && q.nonce != 0)
                m.requestPassage(p, q.nonce);
        });
    }
}

