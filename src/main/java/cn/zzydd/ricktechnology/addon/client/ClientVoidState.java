/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 外部入口：Forge 事件订阅；维护事件优先级和注册位置时一并核对以下服务调用。
 * 本类直接引用：
 * {@code network/AddonNetwork.java}、{@code RickTechnologyAddon.java}、{@code phase/VoidAccess.java}
 * {@code phase/VoidState.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code client/ClientTargetState.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.client;

import java.util.*;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.phase.*;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderBlockScreenEffectEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,bus=Mod.EventBusSubscriber.Bus.FORGE,value=Dist.CLIENT)
public final class ClientVoidState {
    private static final Map<UUID,AddonNetwork.VoidSync> MODES=new HashMap<>();
    private static PhaseSpeedSample ownerSpeed;
    public static void speed(PhaseSpeedSample sample){
        // Packet 16 precedes 56. A late speed sample may never enter phase or reset the wall anchor.
        var state=MODES.get(sample.player());
        if(state==null||state.mode()==VoidState.OFF)return;
        ownerSpeed=sample;
        Player p=Minecraft.getInstance().player;
        if(p!=null&&sample.player().equals(p.getUUID()))((VoidAccess)p).rtaddon$voidSpeed(sample);
    }
    public static void receive(AddonNetwork.VoidSync packet){
        if(packet.mode()==VoidState.OFF&&ownerSpeed!=null&&ownerSpeed.player().equals(packet.player()))ownerSpeed=null;
        var world=Minecraft.getInstance().level;
        Player p=world==null?null:world.getPlayerByUUID(packet.player());
        if(packet.mode()!=0 || (p==null && packet.edgeTick()>=0 && (world==null||world.getGameTime()<packet.edgeTick()+12)))
            MODES.put(packet.player(),packet);
        else MODES.remove(packet.player());
        if(p!=null)apply(p,packet);
    }
    private static void apply(Player p,AddonNetwork.VoidSync packet){
        PhaseAppearance.sync(p,new PhaseBlend(packet.edgeTick(),packet.from(),packet.mode()!=VoidState.OFF));
        VoidAccess a=(VoidAccess)p;a.rtaddon$voidMode(packet.mode());a.rtaddon$voidDepth(packet.depth());a.rtaddon$voidBreaking(packet.breaking());
        if(ownerSpeed!=null&&ownerSpeed.player().equals(packet.player()))a.rtaddon$voidSpeed(ownerSpeed);
        a.rtaddon$voidOrigin(packet.mode()!=0?p.position():null);a.rtaddon$voidWall(false);p.resetFallDistance();
    }
    @SubscribeEvent public static void joined(EntityJoinLevelEvent e){
        if(e.getLevel().isClientSide()&&e.getEntity() instanceof Player p){
            var state=MODES.get(p.getUUID());if(state!=null){apply(p,state);if(state.mode()==0)MODES.remove(p.getUUID());}
        }
    }
    @SubscribeEvent public static void overlay(RenderBlockScreenEffectEvent e){if(VoidState.active(e.getPlayer()))e.setCanceled(true);}
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e){ownerSpeed=null;MODES.clear();PhaseAppearance.clear();}
}
