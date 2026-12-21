package cn.zzydd.ricktechnology.addon.phase;

import cn.zzydd.mcmod.rick_technology.api.GunDisplay;
import cn.zzydd.ricktechnology.addon.server.AddonGunDisplay;
import cn.zzydd.ricktechnology.addon.server.RefundService;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Private receipts alongside the player's PhaseCharge clocks. VoidPhase records successful
 * debits. AddonGunDisplay asks only about the stack sampled by the base. */
public enum PhaseReadout {
    EXIT("exitPayers"), RESCUE("rescuePayers");

    private static final String RESCUE_EXIT="rescueExit";
    private static final int OPEN=60, FINAL=100;
    private final String key;
    // Disambiguate coexisting creative copies with the same gun UUID. Never retain a player
    // or a gun for the sake of a readout. Only the player's save copy needs a slot hint.
    private final Map<ServerPlayer,Map<ItemStack,UUID>> live=new WeakHashMap<>();

    PhaseReadout(String key) { this.key=key; }

    /** GunStatus uses the same limits as PhaseCharge. A slightly late client clock must
     * never turn the first frame into 3.1s or 3:01. Round positive fractions up until expiry. */
    public String time(int ticks) {
        if(ticks<=0)return "";
        if(this==EXIT) {
            int tenths=1+(Math.min(ticks,PhaseCharge.REENTRY_TICKS)-1)/2;
            return tenths/10+"."+tenths%10+"s";
        }
        int seconds=1+(Math.min(ticks,PhaseCharge.RESCUE_TICKS)-1)/20;
        return seconds/60+":"+(seconds%60<10?"0":"")+seconds%60;
    }

    void record(ServerPlayer player,CompoundTag state,Map<ItemStack,UUID> payers) {
        save(state,payers.values());
        if(payers.isEmpty())live.remove(player);
        else live.put(player,new WeakHashMap<>(payers));
    }

    void save(CompoundTag state,Collection<UUID> payers) {
        if(payers.isEmpty()) {
            state.remove(key);
            return;
        }
        var receipt=new CompoundTag();
        for(UUID id:payers)receipt.putBoolean(id.toString(),true);
        state.put(key,receipt);
    }

    boolean paid(CompoundTag state,UUID id) {
        return state.getCompound(key).getBoolean(id.toString());
    }

    // A plain UUID cannot distinguish two copies in the same save. Bind the actual contributors
    // to their vanilla inventory positions only when saving, then resume tracking by stack.
    // Each bit belongs to a slot 0..35 or 40. Never put a rescue marker on a shared item.
    static void snapshot(ServerPlayer player,CompoundTag data,long now,Map<ItemStack,UUID> active) {
        if(PhaseCharge.reentryRemaining(data,now)>0)
            EXIT.saveSlots(player,data,active==null?EXIT.live.get(player):active);
        if(PhaseCharge.rescueRemaining(data,now)>0)
            RESCUE.saveSlots(player,data,RESCUE.live.get(player));
    }

    private void saveSlots(ServerPlayer player,CompoundTag data,Map<ItemStack,UUID> sources) {
        if(sources==null || sources.isEmpty())return;
        var inventory=player.getInventory();
        long mask=0;
        for(int slot=0;slot<=40;slot++) {
            if(slot>=36 && slot<40)continue;
            var gun=inventory.getItem(slot);
            if(sources.containsKey(gun))mask|=1L<<slot;
        }
        if(mask!=0)data.getCompound(key).putLong("slots",mask);
    }

    static void restore(ServerPlayer player,CompoundTag data) {
        for(var type:values()) {
            type.live.remove(player);
            var receipt=data.getCompound(type.key);
            long mask=receipt.getLong("slots") & ((1L<<36)-1 | 1L<<40);
            receipt.remove("slots");
            while(mask!=0) {
                int slot=Long.numberOfTrailingZeros(mask);
                mask&=mask-1;
                var gun=player.getInventory().getItem(slot);
                var tag=gun.getTag();
                if(tag==null || !tag.hasUUID(RefundService.GUN_ID))continue;
                var id=tag.getUUID(RefundService.GUN_ID);
                if(type.paid(data,id))type.live.computeIfAbsent(player,p->new WeakHashMap<>()).put(gun,id);
            }
        }
    }

    boolean matches(GunDisplay event,CompoundTag state,UUID id) {
        if(!paid(state,id))return false;
        var sources=live.get(event.player);
        if(sources==null || id.equals(sources.get(event.gun)))return true;
        // The normal path is O(1). Only a same-ID replacement needs to distinguish a real
        // container transfer from an unpaid copy alongside the original.
        var inventory=event.player.getInventory();
        for(var entry:sources.entrySet()){
            var gun=entry.getKey();
            if(gun!=null && !gun.isEmpty() && id.equals(entry.getValue())
                    && (inventory.items.contains(gun) || inventory.offhand.contains(gun)))return false;
        }
        // A native transfer may have replaced the old object. Bind the replacement once.
        sources.put(event.gun,id);
        return true;
    }

    static void refresh(ServerPlayer player) {
        GunDisplay.refresh(player,player.getMainHandItem());
        GunDisplay.refresh(player,player.getOffhandItem());
    }

    static void previewAfterExit(CompoundTag state,boolean rescued) {
        if(rescued)state.putBoolean(RESCUE_EXIT,true);
        else state.remove(RESCUE_EXIT);
    }

    // During rescue the configured phase silhouette can hide the entire gun. Give its payers
    // one readable window after the short timer. Re-equipping never restarts either window.
    static int focusTicks(CompoundTag state,long now,int remaining) {
        if(remaining<=FINAL)return remaining;
        if(remaining>PhaseCharge.RESCUE_TICKS-OPEN)return remaining-(PhaseCharge.RESCUE_TICKS-OPEN);
        if(state.getBoolean(RESCUE_EXIT)){
            long rest=PhaseCharge.rest(state,now);
            if(rest>=PhaseCharge.REENTRY_TICKS && rest<PhaseCharge.REENTRY_TICKS+OPEN)
                return (int)(PhaseCharge.REENTRY_TICKS+OPEN-rest);
        }
        return 0;
    }

    static void collect(GunDisplay event,CompoundTag state,long now) {
        int reentry=PhaseCharge.reentryRemaining(state,now);
        int rescue=PhaseCharge.rescueRemaining(state,now);
        if(reentry==0 && rescue==0)return;
        var tag=event.gun.getTag();
        if(tag==null || !tag.hasUUID(RefundService.GUN_ID) || !ModuleStore.voidPhase(event.gun))return;
        UUID id=tag.getUUID(RefundService.GUN_ID);
        // Save time uses overworld ticks. The client clock belongs to the holder's current level.
        long local=event.player.level().getGameTime();
        if(reentry>0 && !VoidState.active(event.player) && EXIT.matches(event,state,id)
                && !PhaseResearch.echoReady(event.player)) {
            event.ownerTimer(AddonGunDisplay.REENTRY,id,local+reentry,local+reentry,true);
            return;
        }
        if(rescue<=0 || !RESCUE.matches(event,state,id))return;
        int focus=focusTicks(state,now,rescue);
        long next=focus>0?local+focus:local+rescue-FINAL;
        event.ownerTimer(AddonGunDisplay.RESCUE,id,local+rescue,next,focus>0);
    }
}
