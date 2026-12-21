/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/AddonConfig.java}、{@code Diagnostics.java}、{@code server/EntityResolver.java}
 * {@code logging/PerformanceTracker.java}、{@code core/PingMemory.java}、{@code portal/PingPlacement.java}
 * {@code compat/PingWheelCompatibility.java}、{@code server/ServerRuntime.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code portal/PortalHooks.java}、{@code server/SelectionService.java}、{@code server/ServerRuntime.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.compat.PingWheelCompatibility.Message;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.core.PingMemory;
import cn.zzydd.ricktechnology.addon.logging.PerformanceTracker;
import cn.zzydd.ricktechnology.addon.portal.PingPlacement;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import java.util.UUID;

/** Only transient owner-scoped marks. Never bind entities, write gun targets, or warm chunks for pings. */
public final class PingService {
    public record Mark(ResourceLocation dimension,UUID entity,PingPlacement.Seed seed,long trace,long sequence) {}
    private final ServerRuntime runtime;
    private final PingMemory<Mark> marks=new PingMemory<>();
    private long skippedWithoutGun;
    public PingService(ServerRuntime runtime){this.runtime=runtime;}
    public void receive(ServerPlayer player,Message packet,long receivedNanos) {
        long started=0;
        try {
            if(!EntityResolver.hasSupportedGun(player.getInventory())) {
                clear(player.getUUID(),"no_supported_gun");
                if(Diagnostics.isDetailed())skippedWithoutGun++;
                return; // No preview, policy resolution, world read, new mark or performance clock sample.
            }
            started=PerformanceTracker.begin();
            long sequence=runtime.selections.beginChoice(player,"ping");
            if(sequence==0)return; // A newer selection occurred inside native cancellation.
            var dimension=player.level().dimension().location();
            if(packet.dimensionHash()!=dimension.hashCode()) {
                Diagnostics.info("PING_REJECTED","owner",player.getUUID(),"reason","dimension_changed");return;
            }
            long trace=Diagnostics.nextTrace();
            var seed=new PingPlacement.Seed(packet.position(),player.getEyePosition(),player.getDirection().getOpposite());
            // Capture immutable coordinates only. Even already-loaded target blocks are not read
            // here; geometry belongs exclusively to the post-preparation firing hook.
            Mark mark=new Mark(dimension,packet.entity(),seed,trace,sequence);
            int seconds=cn.zzydd.ricktechnology.addon.network.GearSettings.ping(player);
            marks.put(player.getUUID(),mark,seconds,receivedNanos);
            cn.zzydd.mcmod.rick_technology.api.GunDisplay.operated(player,player.getMainHandItem(),AddonGunDisplay.PING);
            hint(player,(int)Math.min(Integer.MAX_VALUE,Math.max(0,seconds*1000L-(System.nanoTime()-receivedNanos)/1_000_000L)));
            Diagnostics.info("PING_RECEIVED","trace",trace,"owner",player.getUUID(),"sequence",packet.sequence(),
                "entity",packet.entity(),"position",packet.position(),"dimension",dimension,
                "seconds",seconds,"kind",packet.entity()==null?"point":"entity","timer","latest_received_real_seconds",
                "worldReads",0,"preview",false,"chunkRequested",false,"expiresWithVisualMarker",false);
        } catch(RuntimeException error) {
            clear(player.getUUID(),"capture_error");
            Diagnostics.error("PING_CAPTURE_FAILED",error,"owner",player.getUUID());
        } finally {runtime.performance.end(PerformanceTracker.Task.PING_CAPTURE,started);}
    }
    public boolean active(ServerPlayer player) { return marks.active(player.getUUID(),System.nanoTime()); }
    public Mark take(ServerPlayer player) {
        var entry=marks.take(player.getUUID());if(entry==null)return null;
        hint(player,0);
        long now=System.nanoTime();
        if(entry.expired(now)) {
            Diagnostics.info("PING_EXPIRED","trace",entry.value().trace(),"owner",player.getUUID());return null;
        }
        Diagnostics.info("PING_CONSUMED","trace",entry.value().trace(),"owner",player.getUUID(),"entity",entry.value().entity(),
            "ageMs",(now-entry.received())/1_000_000L,"durationSeconds",entry.duration()/1_000_000_000L);
        return entry.value();
    }
    public void tick() {
        if(!Diagnostics.isDetailed())skippedWithoutGun=0;
        else if(runtime.tick%200==0)flushSkipped();
        if(runtime.tick%20==0&&!marks.isEmpty())marks.expire(System.nanoTime(),(owner,mark)->
            Diagnostics.info("PING_EXPIRED","trace",mark.trace(),"owner",owner));
    }
    public void clear(UUID owner,String reason) {
        var old=marks.take(owner);
        if(old!=null){
            hint(runtime.server.getPlayerList().getPlayer(owner),0);
            Diagnostics.info("PING_CANCELED","trace",old.value().trace(),"owner",owner,"reason",reason);
        }
    }
    private static void hint(ServerPlayer owner,int ms){
        if(owner!=null)cn.zzydd.ricktechnology.addon.network.AddonNetwork.send(owner,new cn.zzydd.ricktechnology.addon.network.AddonNetwork.GunPingHint(ms));
    }
    private void flushSkipped() {
        if(skippedWithoutGun==0)return;
        Diagnostics.info("PING_SKIPPED","reason","no_supported_gun","count",skippedWithoutGun,
            "worldReads",0,"preview",false,"scope","server_window");
        skippedWithoutGun=0;
    }
    public void clear(){marks.clear();flushSkipped();}
    public static void failed(ServerPlayer player,long trace,String reason) {
        Diagnostics.warn("PING_FAILED","trace",trace,"owner",player.getUUID(),"reason",reason);
        player.displayClientMessage(Component.translatable("message.rick_technology_addon.ping_"+reason)
            .withStyle(ChatFormatting.RED),true);
        Diagnostics.info("PING_FEEDBACK","trace",trace,"owner",player.getUUID(),"reason",reason,
            "channel","actionbar","failureSource","addon_veto","toast",false);
    }
}
