package cn.zzydd.ricktechnology.addon.holiday.christmas;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

/** Shelf tests independent of player inventories. Real server events and rendering require the Forge fixture. */
public final class ChristmasPostTest {
    private ChristmasPostTest() {}

    public static void run() {
        UUID sender = new UUID(1, 2);
        UUID drop = new UUID(3, 4);
        GiftLabel first = new GiftLabel(17, sender, "A", -1);
        GiftLabel second = new GiftLabel(17, new UUID(2, 3), "B", -1);
        GiftLabel gift = first.wrap(drop);
        GiftLabel other = second.wrap(new UUID(4, 5));
        assert !first.wrapped() && gift.wrapped() && gift.wrap(new UUID(6, 7)) == gift;
        assert GiftLabel.merge(gift, first.wrap(new UUID(7, 8))) == gift;
        assert GiftLabel.merge(first, first) == first;
        assert GiftLabel.merge(first, null) == null && GiftLabel.merge(null, first) == null;
        var before = GiftLabel.merge(first, second);
        assert !before.wrapped() && before.wrap(drop).sender() == null;
        for (GiftLabel mixed : new GiftLabel[]{GiftLabel.merge(gift, other), GiftLabel.merge(other, gift),
                GiftLabel.merge(gift, null), GiftLabel.merge(null, gift), GiftLabel.merge(first, gift)}) {
            assert mixed.wrapped() && mixed.sender() == null && mixed.name().isEmpty();
            assert GiftLabel.merge(gift, mixed).sender() == null;
        }
        int[] counts = new int[5];
        for (int i = -100; i < 100; i++) counts[GiftLabel.paperFor(i)]++;
        assert counts[4] == 2;
        for (int paper = 0; paper < counts.length; paper++) {
            assert counts[paper] > 0;
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                var packet = new GiftPacket(304, drop, Long.MAX_VALUE, paper, GiftPacket.tier(18));
                GiftPacket.encode(packet, buffer);
                assert GiftPacket.decode(buffer).equals(packet);
                assert !buffer.isReadable();
            } finally {
                buffer.release();
            }
        }
    }

    public static void main(String[] args) {
        run();
        System.out.println("PASS Christmas parcel labels, anonymous mergers and paper size packet round trip");
    }
}
