/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code Diagnostics.java}、{@code server/ServerRuntime.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code server/PingService.java}、{@code RickTechnologyAddon.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.compat;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.server.ServerRuntime;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.event.EventNetworkChannel;
import java.util.UUID;

/** Read-only listener on Ping-Wheel's own C2S channel. No replacement packet, raycast or Ping mixin. */
public final class PingWheelCompatibility {
    public record Message(Vec3 position,UUID entity,int sequence,int dimensionHash) {}
    private static boolean registered;
    private PingWheelCompatibility() {}
    public static void register() {
        if(registered)return;
        var mod=ModList.get().getModContainerById("pingwheel");
        if(mod.isEmpty()){Diagnostics.info("PING_ADAPTER_UNAVAILABLE","reason","not_installed");return;}
        String version=mod.get().getModInfo().getVersion().toString();
        if(!version.equals("1.12.1")) {
            Diagnostics.warn("PING_ADAPTER_UNAVAILABLE","reason","unverified_version","version",version);return;
        }
        try {
            Class<?> main=Class.forName("nx.pingwheel.forge.ForgeMain");
            EventNetworkChannel channel=(EventNetworkChannel)main.getField("PING_LOCATION_CHANNEL_C2S").get(null);
            channel.addListener(PingWheelCompatibility::observe);
            registered=true;
            Diagnostics.info("PING_ADAPTER_READY","version",version,"source","authenticated_C2S","readOnly",true);
        } catch(ReflectiveOperationException|LinkageError|RuntimeException error) {
            Diagnostics.warn("PING_ADAPTER_UNAVAILABLE",error,"reason","channel_unavailable");
        }
    }
    public static Message decode(FriendlyByteBuf payload) {
        // The original listener may already have consumed its indices. Never move those indices,
        // retain/release its storage, set handled/cancelled, or hand a ByteBuf to the game thread.
        if(payload.writerIndex()>1024)throw new IllegalArgumentException("oversized ping");
        FriendlyByteBuf view=new FriendlyByteBuf(payload.asReadOnly());view.readerIndex(0);
        view.readUtf(128); // The channel is Ping-Wheel's concern, not a destination owner.
        Vec3 position=new Vec3(view.readDouble(),view.readDouble(),view.readDouble());
        UUID entity=view.readBoolean()?view.readUUID():null;
        int sequence=view.readInt(),dimension=view.readInt();
        if(view.isReadable()||!finite(position))throw new IllegalArgumentException("invalid ping coordinates or payload");
        return new Message(position,entity,sequence,dimension);
    }
    public static boolean finite(Vec3 point) {
        // Match the integer coordinate representation used by the base target, with geometry margin.
        double limit=Integer.MAX_VALUE-32.0;
        return Double.isFinite(point.x)&&Double.isFinite(point.y)&&Double.isFinite(point.z)
            &&Math.abs(point.x)<=limit&&Math.abs(point.y)<=limit&&Math.abs(point.z)<=limit;
    }
    private static void observe(NetworkEvent event) {
        var context=event.getSource().get();
        if(context.getDirection()!=NetworkDirection.PLAY_TO_SERVER||context.getSender()==null||event.getPayload()==null)return;
        var sender=context.getSender();
        try {
            Message message=decode(event.getPayload());
            long received=System.nanoTime();
            context.enqueueWork(()->{
                if(sender.server.getPlayerList().getPlayer(sender.getUUID())==sender)
                    ServerRuntime.get(sender.server).pings.receive(sender,message,received);
            });
        } catch(RuntimeException error) {
            // Malformed third-party packets remain entirely the original channel's responsibility.
            Diagnostics.warn("PING_PACKET_IGNORED","owner",sender.getUUID(),"reason",error.getClass().getSimpleName());
        }
    }
}
