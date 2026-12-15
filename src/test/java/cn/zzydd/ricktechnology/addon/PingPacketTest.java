package cn.zzydd.ricktechnology.addon;

import cn.zzydd.ricktechnology.addon.compat.PingWheelCompatibility;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import java.util.UUID;

public final class PingPacketTest {
    public static void main(String[] args)throws Exception {
        boolean installed=Boolean.getBoolean("rtaddon.test.ping");
        var uuid=UUID.randomUUID();Vec3 point=new Vec3(-2000.25,85.125,4096.75);
        FriendlyByteBuf buf=new FriendlyByteBuf(Unpooled.buffer());
        try {
            if(installed) {
                Class<?> type=Class.forName("nx.pingwheel.common.network.PingLocationC2SPacket");
                Object packet=type.getConstructor(String.class,Vec3.class,UUID.class,int.class,int.class).newInstance("team",point,uuid,7,12345);
                type.getMethod("write",FriendlyByteBuf.class).invoke(packet,buf);
                // Original decoder first: the observer still reads without changing the consumed index.
                type.getMethod("readSafe",FriendlyByteBuf.class).invoke(null,buf);
                assert buf.readerIndex()==buf.writerIndex();
                ClassNode main=new ClassNode();
                new ClassReader(PingPacketTest.class.getClassLoader().getResourceAsStream("nx/pingwheel/forge/ForgeMain.class")).accept(main,ClassReader.SKIP_CODE);
                assert main.fields.stream().anyMatch(f->f.name.equals("PING_LOCATION_CHANNEL_C2S")&&f.desc.equals("Lnet/minecraftforge/network/event/EventNetworkChannel;"));
            } else {
                buf.writeUtf("team",128);buf.writeDouble(point.x);buf.writeDouble(point.y);buf.writeDouble(point.z);
                buf.writeBoolean(true);buf.writeUUID(uuid);buf.writeInt(7);buf.writeInt(12345);
            }
            int reader=buf.readerIndex(),writer=buf.writerIndex(),references=buf.refCnt();
            var message=PingWheelCompatibility.decode(buf);
            assert message.position().equals(point)&&message.entity().equals(uuid)&&message.sequence()==7&&message.dimensionHash()==12345;
            assert buf.readerIndex()==reader&&buf.writerIndex()==writer&&buf.refCnt()==references;
            if(installed) {
                buf.readerIndex(0);PingWheelCompatibility.decode(buf);assert buf.readerIndex()==0;
                var type=Class.forName("nx.pingwheel.common.network.PingLocationC2SPacket");
                Object packet=type.getMethod("readSafe",FriendlyByteBuf.class).invoke(null,buf);
                assert type.getMethod("pos").invoke(packet).equals(point)&&type.getMethod("entity").invoke(packet).equals(uuid);
            }
            assert !PingWheelCompatibility.finite(new Vec3(Double.NaN,0,0));
            assert !PingWheelCompatibility.finite(new Vec3(Double.POSITIVE_INFINITY,0,0));
            assert !PingWheelCompatibility.finite(new Vec3(Integer.MAX_VALUE,0,0));
            assert PingWheelCompatibility.finite(point); // No native-view-distance restriction.
            buf.clear();buf.writeZero(1025);boolean rejected=false;
            try{PingWheelCompatibility.decode(buf);}catch(IllegalArgumentException expected){rejected=true;}assert rejected;
            System.out.println("PASS ping packet: original codec="+installed+", both listener orders, buffer indices/ref-count unchanged, UUID and distant coordinates, finite/bounded input, optional class isolation");
        } finally {buf.release();}
    }
}
