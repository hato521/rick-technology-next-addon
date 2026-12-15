package cn.zzydd.ricktechnology.addon.holiday.halloween;

import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.holiday.Holiday;
import cn.zzydd.ricktechnology.addon.holiday.Holidays;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.phase.VoidState;
import cn.zzydd.ricktechnology.addon.portal.PortalHooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.*;

@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID)
public final class Visitors {
    private Visitors() {}
    private static final Map<UUID,Visit> ACTIVE=new LinkedHashMap<>();

    static boolean visible(ServerPlayer p) {
        return p.isAlive() && !p.isRemoved() && !p.isSpectator() && !p.isInvisible()
            && !VoidState.active(p) && !p.isSleeping() && !p.isPassenger();
    }

    // Only the base's committed traversal is eligible. A peek, a scripted door or a projectile isn't a visit.
    @SubscribeEvent public static void crossed(PortalLifecycle.Traversed e) {
        if(!(e.traveller instanceof ServerPlayer p))return;
        int year=Holidays.activeYear(p.server, Holiday.HALLOWEEN);
        if(year==0 || ACTIVE.containsKey(p.getUUID()) || !visible(p) || p.level()!=e.destination.level()
            || PortalHooks.data(e.source).getBoolean("emergency") || PortalHooks.data(e.destination).getBoolean("emergency"))return;
        long last=VisitHistory.forPlayer(p).last(p.getUUID(),year);
        long now=p.server.overworld().getGameTime();
        if(!VisitHistory.selected(last,now,last<0?0:p.getRandom().nextInt(100)))return;
        ACTIVE.put(p.getUUID(),new Visit(p,year,last<0,e.destination.apertureCenter(1)));
    }

    public static void phased(ServerPlayer p,boolean rescue) {
        long window=Holidays.token(p.server,Holiday.HALLOWEEN);
        if(window==0)return;
        leave(p);
        AddonNetwork.send(p,new VisitFrame.Glimpse(window,rescue));
        Diagnostics.debug("HALLOWEEN_PHASE","owner",p.getUUID(),"rescue",rescue);
    }

    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent e) {
        if(e.phase!=TickEvent.Phase.END||ACTIVE.isEmpty())return;
        var it=ACTIVE.entrySet().iterator();
        while(it.hasNext()){
            var entry=it.next();
            ServerPlayer p=e.getServer().getPlayerList().getPlayer(entry.getKey());
            Visit v=entry.getValue();
            if(p!=null && visible(p) && v.advance(p))continue;
            it.remove();
            v.close();
        }
    }

    private static void leave(Object entity) {
        if(!(entity instanceof ServerPlayer p))return;
        Visit v=ACTIVE.remove(p.getUUID());
        if(v!=null)v.close();
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){leave(e.getEntity());}
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent e){leave(e.getEntity());}
    @SubscribeEvent public static void died(LivingDeathEvent e){if(!ACTIVE.isEmpty())leave(e.getEntity());}
    @SubscribeEvent public static void stop(ServerStoppingEvent e){ACTIVE.clear();}
}
