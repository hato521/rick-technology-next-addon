package cn.zzydd.ricktechnology.addon.network;

import io.netty.buffer.Unpooled;
import java.util.Collections;
import net.minecraft.SharedConstants;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class CustomsPacketTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        noticeSize();
        ItemStack sample=new ItemStack(Items.PAPER);
        sample.setHoverName(Component.literal("样".repeat(200)));
        sample.getOrCreateTag().putString("private","private".repeat(10000));
        var row=new CustomsPackets.Row(sample,51_539_607_504L,31_234_567_890L,true);
        var last=new CustomsPackets.Page("ok",1,.6,127,4096,Collections.nCopies(32,row),
                new CustomsPackets.Control("declared",sample,12345));
        var buf=new FriendlyByteBuf(Unpooled.buffer());
        try {
            CustomsPackets.write(last,buf);
            int bytes=buf.readableBytes();
            assert bytes<11000;
            var copy=CustomsPackets.read(buf);
            assert copy.total()==4096&&copy.page()==127&&copy.chance()==1&&copy.loss()==.6;
            for(var decoded:copy.rows()){
                assert decoded.sample().is(Items.PAPER)&&!decoded.sample().getTag().contains("private");
                assert decoded.sample().getHoverName().getString().length()==96;
                assert decoded.added()==row.added()&&decoded.loss()==row.loss()&&decoded.selected();
            }
            assert copy.control().declared()&&copy.control().ticket()==12345;
            assert copy.control().sample().getHoverName().getString().length()==96;
            assert !copy.control().sample().getTag().contains("private");
            assert !buf.isReadable();
            buf.clear();
            buf.writeUtf("ok");buf.writeDouble(1);buf.writeDouble(1);
            buf.writeVarInt(0);buf.writeVarInt(33);buf.writeVarInt(33);
            try {CustomsPackets.read(buf);throw new AssertionError("oversized page");}
            catch(IllegalArgumentException expected) {}
            System.out.println("PASS customs manifest: final page, bounded labels, no NBT, large counts, bytes="+bytes);
        } finally {buf.release();}
    }
    private static void noticeSize() {
        var wire=new FriendlyByteBuf(Unpooled.buffer());
        try {
            ItemStack named=new ItemStack(Items.PAPER);
            named.setHoverName(Component.literal("Field sample"));
            named.getOrCreateTag().putString("lab","x".repeat(8192));
            Component old=named.getDisplayName();
            var receipt=new cn.zzydd.ricktechnology.addon.parallel.InventorySnapshot.Receipt(old,7L);
            var row=UniverseNetwork.Decay.fromReceipts(java.util.List.of(receipt)).items().get(0);
            assert row.count()==7 && old.getStyle().getHoverEvent()!=null && row.group().getStyle().getHoverEvent()==null;
            assert old.getString().equals(row.group().getString());
            wire.writeComponent(old);int before=wire.readableBytes();wire.clear();
            wire.writeComponent(row.group());int after=wire.readableBytes();
            assert after<512 && before>8192 && wire.readComponent().getString().equals(old.getString());
            System.out.println("PASS actionbar label bytes before="+before+" after="+after);
        } finally { wire.release(); }
    }
}
