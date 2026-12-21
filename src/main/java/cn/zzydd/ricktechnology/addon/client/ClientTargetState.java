/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code network/AddonNetwork.java}、{@code client/BindingNotices.java}、{@code client/ClientAftermath.java}
 * {@code client/ClientEmergencyState.java}、{@code client/ClientVoidState.java}、{@code Diagnostics.java}
 * {@code network/TargetRow.java}、{@code client/FailureSmoke.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code client/ClientEvents.java}、{@code client/TargetScreen.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */

package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.network.TargetRow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.InteractionHand;
import java.util.List;
import java.util.UUID;

/** Render-thread cache only. No client code decides whether a teleport is valid. */
public final class ClientTargetState {
    private static List<TargetRow> rows=List.of();
    private static int revision;
    private static Object connection;
    private static long sequence;
    private static Request request;
    private static Screen closeNextTick;
    private record Request(long id, InteractionHand hand, UUID binding, Screen screen, long started) {}
    private ClientTargetState() {}
    public static List<TargetRow> rows() { return rows; }
    public static int revision() { return revision; }
    public static boolean waiting(Screen screen) { return request!=null && request.screen()==screen; }

    public static void receive(Object message) {
        if(message instanceof AddonNetwork.OwnerCue cue){OwnerSounds.receive(cue);return;}
        if (message instanceof cn.zzydd.ricktechnology.addon.network.FieldPassagePackets.Quote quote) {
            PassageRow.receive(quote);
            return;
        }
        if(message instanceof cn.zzydd.ricktechnology.addon.network.CustomsPackets.Page page){
            ManifestScreen.receive(page);return;
        }
        if(message instanceof cn.zzydd.ricktechnology.addon.network.ResearchPackets.View view){
            ResearchScreen.receive(view);return;
        }
        if(message instanceof cn.zzydd.ricktechnology.addon.holiday.Holidays.Window window){
            if(cn.zzydd.ricktechnology.addon.holiday.Holidays.receive(window)){
                WeaponInput.holidayChanged();
                cn.zzydd.ricktechnology.addon.client.holiday.ParallelSelves.clear();
            }
            return;
        }
        if(message instanceof cn.zzydd.ricktechnology.addon.holiday.christmas.GiftPacket gift){
            cn.zzydd.ricktechnology.addon.client.holiday.GiftRenderer.receive(gift);return;
        }
        if(message instanceof cn.zzydd.ricktechnology.addon.holiday.halloween.VisitFrame frame){
            cn.zzydd.ricktechnology.addon.client.holiday.ParallelSelves.receive(frame);return;
        }
        if(message instanceof cn.zzydd.ricktechnology.addon.holiday.halloween.VisitFrame.Glimpse cue){
            cn.zzydd.ricktechnology.addon.client.holiday.ParallelSelves.enter(cue);return;
        }
        if(message instanceof cn.zzydd.ricktechnology.addon.weapon.SpringRecoil.Payload spring){WeaponInput.spring(spring);return;}
        if(message instanceof cn.zzydd.ricktechnology.addon.network.WheelPackets.Data data){cn.zzydd.ricktechnology.addon.client.wheel.WheelInput.receive(data);return;}
        if(message instanceof cn.zzydd.ricktechnology.addon.network.GearSettings.Reply result){
            var mc=net.minecraft.client.Minecraft.getInstance();
            if(mc.screen instanceof UpgradeScreen screen&&screen.getMenu().containerId==result.menu())screen.receive(result);
        }
        if(message instanceof AddonNetwork.PhaseOpacity opacity)PhaseAppearance.opacity(opacity.percent());
        if(message instanceof AddonNetwork.GunThermal heat)GunStatus.receive(heat);
        if(message instanceof AddonNetwork.GunPingHint hint)GunStatus.ping(hint.milliseconds());
        if(message instanceof AddonNetwork.Reply status)GunStatus.reply(status);
        ClientCitadel.receive(message);
        ClientWeaponFeedback.receive(message);
        ClientEmergencyState.receive(message);
        if(message instanceof cn.zzydd.ricktechnology.addon.prime.PrimeInvitation.Open open) PrimeDialogue.open(open.actor());
        if(message instanceof AddonNetwork.AftermathSync aftermath)ClientAftermath.receive(aftermath);
        if(message instanceof cn.zzydd.ricktechnology.addon.phase.PhaseSpeedSample sample)ClientVoidState.speed(sample);
        if(message instanceof AddonNetwork.VoidSync phase)ClientVoidState.receive(phase);
        if(message instanceof AddonNetwork.WeaponBeam beam)WeaponVisuals.receive(beam);
        if(message instanceof AddonNetwork.PortalFailure failure)FailureSmoke.receive(failure);
        if (message instanceof AddonNetwork.Snapshot snapshot) {
            if (!rows.equals(snapshot.rows())) { rows=snapshot.rows();revision++; }
        } else if (message instanceof AddonNetwork.BindingRejected rejected) {
            BindingNotices.show(rejected);
        } else if (message instanceof AddonNetwork.Reply reply) {
            Diagnostics.debug("CLIENT_REPLY","request",reply.requestId(),"state",reply.state(),"reason",reply.reason());
            if (request==null || request.id()!=reply.requestId() || request.hand().ordinal()!=reply.hand()) return;
            if (reply.state().equals("ARMED")) {
                if (Minecraft.getInstance().screen==request.screen()) closeNextTick=request.screen();
                request=null;
            } else if (!reply.state().equals("RESOLVING")) request=null;
        }
    }
    public static void select(UUID id, InteractionHand hand, Screen screen) {
        closeNextTick=null; // A newer click must also supersede a queued close from an older reply.
        cancelPending();
        request=new Request(++sequence,hand,id,screen,System.nanoTime());
        AddonNetwork.send(new AddonNetwork.Select(id,hand.ordinal(),sequence));
        Diagnostics.info("CLIENT_SELECT","request",sequence,"binding",id,"hand",hand);
    }
    public static void cancelFor(Screen screen) {
        if (request!=null && request.screen()==screen) cancelPending();
    }
    private static void cancelPending() {
        if (request!=null) {
            AddonNetwork.send(new AddonNetwork.Cancel(request.hand().ordinal(),request.id()));
            request=null;
        }
    }
    public static void tick() {
        Minecraft mc=Minecraft.getInstance(); Object current=mc.getConnection();
        if(mc.level!=null)cn.zzydd.ricktechnology.addon.citadel.map.CitadelDimension.clearWeather(mc.level);
        if (current==null) {
            if (connection!=null || !rows.isEmpty()) { rows=List.of();revision++; }
            request=null;closeNextTick=null;connection=null;ClientEmergencyState.clear();ClientAftermath.clear();GunStatus.clear();
            ClientCitadel.clear();
            return;
        }
        connection=current;
        if (request!=null && System.nanoTime()-request.started()>8_000_000_000L) {
            Diagnostics.warn("CLIENT_SELECT_TIMEOUT","request",request.id()); cancelPending();
        }
        if (closeNextTick!=null) {
            Screen expected=closeNextTick;closeNextTick=null;
            if (mc.screen==expected && mc.player!=null) mc.player.closeContainer();
        }
    }
}
