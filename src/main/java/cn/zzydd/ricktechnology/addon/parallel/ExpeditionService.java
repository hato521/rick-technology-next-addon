/** 联动入口：跨界成功/复活事件 → 本服务 → ExpeditionRecord、InventorySnapshot；服务器线程唯一修改库存。 */
package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.compat.CarriedEquipment;
import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleClock;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Inventory and active state are changed together on the server thread and saved in one player NBT. */
public final class ExpeditionService {
    private ExpeditionService() {}
    public record Prepared(UUID player,CompoundTag state) {
        public Prepared {state=state.copy();}
        @Override public CompoundTag state() {return state.copy();}
    }
    public record Settlement(List<InventorySnapshot.Receipt> receipts,boolean skipped) {
        public Settlement {receipts=List.copyOf(receipts);}
    }

    /** Take immediately before a native->parallel attempt; failed attempts simply discard this object. */
    public static Prepared prepare(ServerPlayer player) {
        requireThread(player);
        return new Prepared(player.getUUID(),ExpeditionRecord.prepare(read(player).items(),player.getRandom().nextLong()));
    }
    /** May receive a replacement player after teleport, but never a different player's prepared snapshot. */
    public static boolean confirm(ServerPlayer player,Prepared prepared) {
        requireThread(player);
        if(prepared==null||!player.getUUID().equals(prepared.player()))return false;
        boolean changed=record(player).confirm(prepared.state());
        if(changed)Diagnostics.debug("EXPEDITION_STARTED","player",player.getUUID());
        return changed;
    }
    public static boolean active(ServerPlayer player) {return record(player).active();}
    public static void abandon(ServerPlayer player) { requireThread(player); record(player).complete(); returnCarried(player); }

    /** Linked to UniverseTransitions: count visits during this active expedition, not catalog history. */
    static void visited(ServerPlayer player,java.util.UUID universe,UniverseDimension dimension) {
        var progress=cn.zzydd.ricktechnology.addon.advancement.AddonAdvancement.CHANNELS;
        // Record this journey even if the chat achievement was earned on another trip.
        if(record(player).visited(universe,dimension) && progress.pending(player))progress.award(player);
    }

    /** Actual native return only; repeating this after completion is a no-op. */
    public static Settlement settle(ServerPlayer player,UniverseOptions options) {
        requireThread(player);ExpeditionRecord record=record(player);
        if(!record.active())return new Settlement(List.of(),false);
        Carried current=read(player);ExpeditionRecord.Plan plan=record.plan(current.items(),options,PortalDecaySessions.exemptions(player));
        if(plan.skipped()) {
            returnCarried(player);
            record.complete();Diagnostics.warn("EXPEDITION_DECAY_SKIPPED","player",player.getUUID(),"reason",plan.reason());
            return new Settlement(List.of(),true);
        }
        // Vanilla setters below do not yield. No player save can observe only half this transaction.
        // A crash before the next player save restores both old inventory and this same stable seed.
        apply(player,current,plan.items());
        // Vanilla dimension changes do not close menus, and the cursor is absent from playerdata.
        // Settle it before vanilla returns it to inventory (or drops it if the inventory is full).
        returnCarried(player);record.complete();
        PortalDecaySessions.committed(player,plan.processed());
        if(!plan.receipts().isEmpty()) {
            player.getInventory().setChanged();
            player.inventoryMenu.broadcastChanges();
            if(player.containerMenu!=player.inventoryMenu)player.containerMenu.broadcastChanges();
        }
        Diagnostics.debug("EXPEDITION_SETTLED","player",player.getUUID(),"groups",plan.receipts().size());
        return new Settlement(plan.receipts(),false);
    }

    /** Forge Clone: transfer only our persistent record; vanilla owns keepInventory and actual item loss. */
    public static void copyOnClone(ServerPlayer original,ServerPlayer replacement) {
        requireThread(replacement);
        if(!original.getUUID().equals(replacement.getUUID()))throw new IllegalArgumentException("Expedition clone identity mismatch");
        record(original).copyTo(EntityIdentity.data(replacement));
    }
    /** Resident rescue offers use the same player-owned record as settlement and clone. */
    public static ExpeditionRecord record(ServerPlayer player) {return new ExpeditionRecord(EntityIdentity.data(player));}
    private record Carried(List<ItemStack> items,List<CarriedEquipment.Slot> equipment) {}
    /** Linked: CarriedEquipment and ModuleClock. Ender storage is not physically carried.
     * Snapshot active nested timers before a replacement root is computed, not after it is committed. */
    private static Carried read(ServerPlayer player) {
        var inventory=player.getInventory();var equipment=CarriedEquipment.slots(player);
        List<ItemStack> items=new ArrayList<>(inventory.getContainerSize()+equipment.size()+1);
        for(int i=0;i<inventory.getContainerSize();i++)items.add(ModuleClock.forSave(inventory.getItem(i)));
        for(var slot:equipment)items.add(ModuleClock.forSave(slot.get()));
        items.add(ModuleClock.forSave(player.containerMenu.getCarried()));return new Carried(items,equipment);
    }
    private static void apply(ServerPlayer player,Carried before,List<ItemStack> after) {
        int at=0;var inventory=player.getInventory();
        for(int i=0;i<inventory.getContainerSize();i++,at++)if(!ItemStack.matches(before.items().get(at),after.get(at)))inventory.setItem(i,after.get(at));
        for(var slot:before.equipment()) {
            if(!ItemStack.matches(before.items().get(at),after.get(at))) {
                ModuleClock.beforeTransfer(slot.get());slot.set(after.get(at));
            }
            at++;
        }
        if(!ItemStack.matches(before.items().get(at),after.get(at)))player.containerMenu.setCarried(after.get(at));
    }
    private static void returnCarried(ServerPlayer player) {
        if(player.containerMenu!=player.inventoryMenu||!player.containerMenu.getCarried().isEmpty())player.closeContainer();
    }
    private static void requireThread(ServerPlayer player) {
        if(player.getServer()==null||!player.getServer().isSameThread())throw new IllegalStateException("Expedition inventory requires server thread");
    }
}
