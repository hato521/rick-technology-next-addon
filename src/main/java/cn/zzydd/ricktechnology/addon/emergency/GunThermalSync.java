package cn.zzydd.ricktechnology.addon.emergency;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.ricktechnology.addon.core.EmergencyHeatMeter;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import java.util.*;

/** Owner-only display snapshots for the two actual hands. Cooling alone predicts the same debt and
 * produces no traffic. Hotbar changes, transfers, reconfiguration and new heat rebuild the snapshot. */
final class GunThermalSync {
    private record Sent(UUID gun,ResourceKey<Level> world,EmergencyHeatMeter meter,long penalty){}
    private static final Map<ServerPlayer,Sent[]> SENT=new WeakHashMap<>();
    private GunThermalSync(){}
    static void update(ServerPlayer player,ItemStack stack,UUID id,HeatLedger.State state,EmergencyHeatMeter meter,long now){
        if(!(stack.getItem() instanceof PortalGunItem gun)||gun.tier()!=PortalGunTier.RICK||player.connection==null)return;
        int hand=player.getMainHandItem()==stack?0:player.getOffhandItem()==stack?1:-1;
        if(hand<0)return;
        Sent[] hands=SENT.get(player);Sent last=hands==null?null:hands[hand];
        if(id==null||state==null||state.empty()){
            if(last!=null){
                hands[hand]=null;
                if(hands[1-hand]==null)SENT.remove(player);
                AddonNetwork.send(player,new AddonNetwork.GunThermal(last.gun,hand,player.level().getGameTime(),0,1,1,0));
            }
            return;
        }
        var world=player.level().dimension();
        if(last!=null&&last.gun.equals(id)&&last.world.equals(world)&&last.penalty==state.penalty()
                &&last.meter.period()==meter.period()&&last.meter.capacity()==meter.capacity()
                &&last.meter.cooling()==meter.cooling()&&last.meter.at(now).debt()==meter.debt())return;
        if(hands==null){hands=new Sent[2];SENT.put(player,hands);}
        hands[hand]=new Sent(id,world,meter,state.penalty());
        // World time is also sent by vanilla: receiving a delayed packet must not start a fresh penalty clock.
        AddonNetwork.send(player,new AddonNetwork.GunThermal(id,hand,player.level().getGameTime(),meter.debt(),meter.period(),meter.capacity(),Math.max(0,state.penalty()-now),meter.cooling()));
    }
}
