package cn.zzydd.ricktechnology.addon.portal;

import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import java.util.*;

/** Each destination owns its own temporary protection. Native post-travel exit locks remain independent. */
public final class BoundArrival {
    public static void ready(PortalEntity destination,UUID selected) {
        if(selected==null)return;
        Entity entity=((ServerLevel)destination.level()).getEntity(selected);
        if(entity==null || !entity.isAlive() || !destination.holdsExitLock(entity))return;
        ((PortalAccess)(Object)destination).rtaddon$boundArrival(selected);
        Diagnostics.debug("BOUND_ARRIVAL_ARMED","pair",destination.pairId(),"entity",selected);
    }

    public static List<PortalEntity> passableFor(List<PortalEntity> nearby,Entity traveller) {
        List<PortalEntity> filtered=null;
        for(int i=0;i<nearby.size();i++) {
            var portal=nearby.get(i);
            var access=(PortalAccess)(Object)portal;
            if(traveller.getUUID().equals(access.rtaddon$boundArrival())) {
                // Skip the outward sweep itself, just as the base does with its native exit lock.
                if(!portal.holdsExitLock(traveller))release(portal,access,traveller.getUUID());
                if(portal.transmissionEnabled() && !portal.blocksMovement(traveller)) {
                    if(filtered==null)filtered=new ArrayList<>(nearby.subList(0,i));
                    continue;
                }
            }
            if(filtered!=null)filtered.add(portal);
        }
        return filtered!=null?filtered:nearby;
    }

    public static void afterMovement(PortalEntity portal,PortalAccess access,UUID selected) {
        // Server tick END follows level movement. A teleport away can miss the normal nearby-door sweep.
        Entity entity=((ServerLevel)portal.level()).getEntity(selected);
        if(entity!=null && (!entity.isAlive() || !portal.holdsExitLock(entity)))release(portal,access,selected);
    }

    private static void release(PortalEntity portal,PortalAccess access,UUID selected) {
        access.rtaddon$boundArrival(null);
        Diagnostics.debug("BOUND_ARRIVAL_RELEASED","pair",portal.pairId(),"entity",selected);
    }
    private BoundArrival(){}
}
