package cn.zzydd.ricktechnology.addon.upgrade;

import com.google.common.collect.MapMaker;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.concurrent.ConcurrentMap;

/** One second is twenty paid firing ticks on this physical gun, across trigger pulls.
 * Running ticks stay out of live NBT. Release, real transfers and save copies retain the tail. */
public final class DiceLaser {
    private static final String TAIL="rick_technology_addon:dice_laser";
    private static final ConcurrentMap<ItemStack,Tail> LIVE=new MapMaker().weakKeys().makeMap();
    private static final class Tail {
        int ticks;
        double cost;
        Tail(ItemStack gun) {
            CompoundTag tag=gun.getTagElement(TAIL);
            if (tag==null) return;
            int count=tag.getInt("ticks");
            double paid=tag.getDouble("cost");
            if (count>0 && count<20 && Double.isFinite(paid) && paid>=0) { ticks=count; cost=paid; }
        }
        void save(ItemStack target) {
            if (ticks==0) { target.removeTagKey(TAIL); return; }
            var tag=target.getOrCreateTagElement(TAIL);
            tag.putInt("ticks",ticks);
            tag.putDouble("cost",cost);
        }
    }
    public static void paidTick(ServerPlayer player,ItemStack gun,double cost) {
        if (!ModuleStore.dice(gun)) return;
        Tail tail=LIVE.computeIfAbsent(gun,Tail::new);
        tail.cost+=cost;
        if (++tail.ticks<20) return;
        double price=tail.cost;
        tail.cost=0;
        tail.ticks=0;
        if (price>0) DiceBilling.prepaid(player,gun,price,DiceBilling.roll());
    }
    public static void finish(ItemStack gun) {
        Tail tail=LIVE.remove(gun);
        if (tail!=null) tail.save(gun);
    }
    public static ItemStack forSave(ItemStack gun,ItemStack snapshot) {
        Tail tail=LIVE.get(gun);
        if (tail==null) return snapshot;
        ItemStack copy=snapshot==gun ? gun.copy() : snapshot;
        tail.save(copy);
        return copy;
    }
    private DiceLaser() {}
}
