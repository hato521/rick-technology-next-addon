package cn.zzydd.ricktechnology.addon.holiday.christmas;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.item.ItemEntity;
import java.util.UUID;

/** Appearance only. Names, stack data and delivery receipts never go to bystanders. */
public record GiftPacket(int id, UUID uuid, long window, int paper, int sizeTier) {
    static int tier(int count) {
        return count < 2 ? 0 : count < 16 ? 1 : count < 48 ? 2 : 3;
    }

    static GiftPacket forItem(ItemEntity item, long window, int paper) {
        return new GiftPacket(item.getId(), item.getUUID(), window, paper, tier(item.getItem().getCount()));
    }

    public static void encode(GiftPacket gift, FriendlyByteBuf b) {
        b.writeVarInt(gift.id);
        b.writeUUID(gift.uuid);
        b.writeLong(gift.window);
        b.writeByte(gift.paper);
        b.writeByte(gift.sizeTier);
    }

    public static GiftPacket decode(FriendlyByteBuf b) {
        return new GiftPacket(b.readVarInt(), b.readUUID(), b.readLong(), b.readUnsignedByte(), b.readUnsignedByte());
    }
}
