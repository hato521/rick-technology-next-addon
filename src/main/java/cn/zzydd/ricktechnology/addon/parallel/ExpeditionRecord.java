/** 联动入口：ExpeditionService、InventorySnapshot；记录与玩家库存同属 playerdata 保存事务。 */
package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import java.util.List;
import java.util.UUID;

/** One departure baseline and deterministic settlement; portal exemptions never label live items. */
public final class ExpeditionRecord {
    static final String KEY="rick_technology_addon_expedition";
    private static final int VERSION=1;
    private final CompoundTag playerData;
    public record Plan(List<ItemStack> items,List<InventorySnapshot.Receipt> receipts,boolean skipped,String reason,List<ItemStack> processed) {
        public Plan {items=List.copyOf(items);receipts=List.copyOf(receipts);processed=List.copyOf(processed);}
        public Plan(List<ItemStack> items,List<InventorySnapshot.Receipt> receipts,boolean skipped,String reason) {
            this(items,receipts,skipped,reason,List.of());
        }
    }
    public ExpeditionRecord(CompoundTag playerData) {this.playerData=playerData;}
    public boolean active() {return playerData.contains(KEY);}

    /** RescueTrade takes one carried-inventory snapshot per assigned resident. This state is
     * saved and cleared with the departure baseline, including across player replacement. */
    public boolean rescueAvailable() {
        return active() && !playerData.getCompound(KEY).getBoolean("RescuePurchased");
    }

    public void assignRescue(UUID resident, CompoundTag offer) {
        if (!rescueAvailable()) return;
        var state = playerData.getCompound(KEY);
        state.putUUID("RescueResident", resident);
        if (offer == null) state.remove("RescueOffer");
        else state.put("RescueOffer", offer.copy());
    }

    public CompoundTag rescueOffer(UUID resident) {
        var state = playerData.getCompound(KEY);
        if (!rescueAvailable() || !state.hasUUID("RescueResident") || !resident.equals(state.getUUID("RescueResident"))
            || !state.contains("RescueOffer", Tag.TAG_COMPOUND)) return null;
        return state.getCompound("RescueOffer").copy();
    }

    public boolean purchaseRescue(UUID resident) {
        if (rescueOffer(resident) == null) return false;
        var state = playerData.getCompound(KEY);
        state.putBoolean("RescuePurchased", true);
        state.remove("RescueOffer");
        state.remove("RescueResident");
        return true;
    }

    /** An invalid baseline is persisted as such so a successful trip remains safe to end. */
    public static CompoundTag prepare(List<ItemStack> items,long seed) {
        CompoundTag state=new CompoundTag();state.putInt("Version",VERSION);state.putLong("Seed",seed);
        try {state.put("Baseline",InventorySnapshot.capture(items).save());}
        catch(RuntimeException failure) {state.putString("Failure",failure.getClass().getSimpleName()+": "+failure.getMessage());}
        return state;
    }
    public boolean confirm(CompoundTag prepared) {
        if(active())return false;
        playerData.put(KEY,prepared.copy());return true;
    }
    /** Adventure visits belong to this baseline and end with it, including on same-universe return. */
    boolean visited(UUID universe,UniverseDimension dimension) {
        if(!playerData.contains(KEY,Tag.TAG_COMPOUND))return false;
        var state=playerData.getCompound(KEY);
        var visits=state.getCompound("AdvancementVisits");
        String id=universe.toString();
        int bit=switch(dimension) {case OVERWORLD -> 1; case NETHER -> 2; case END -> 4;};
        int before=visits.getByte(id)&7;
        int after=before|bit;
        if(after==before)return false;
        visits.putByte(id,(byte)after);
        state.put("AdvancementVisits",visits);
        if(after==7)state.putBoolean("SurveyComplete",true);
        return after==7;
    }
    boolean surveyed(){return active() && playerData.getCompound(KEY).getBoolean("SurveyComplete");}
    public Plan plan(List<ItemStack> current,UniverseOptions options) {
        return plan(current,options,List.of());
    }
    public Plan plan(List<ItemStack> current,UniverseOptions options,List<ItemStack> exempt) {
        if(!active())return new Plan(current,List.of(),false,"");
        try {
            CompoundTag state=playerData.getCompound(KEY);
            if(state.getInt("Version")!=VERSION||!state.contains("Seed",Tag.TAG_LONG)||!state.contains("Baseline",Tag.TAG_COMPOUND))
                return new Plan(current,List.of(),true,state.contains("Failure")?state.getString("Failure"):"Missing or unreadable expedition baseline");
            InventorySnapshot baseline=InventorySnapshot.load(state.getCompound("Baseline"));
            var result=InventorySnapshot.capture(current).decay(baseline,state.getLong("Seed"),options.decayChance(),options.decayLoss(),exempt);
            return new Plan(result.items(),result.receipts(),false,"",result.processed());
        } catch(RuntimeException failure) {
            return new Plan(current,List.of(),true,failure.getClass().getSimpleName()+": "+failure.getMessage());
        }
    }
    /** Call only synchronously after inventory commit, or after explicitly skipping an invalid result. */
    public void complete() {playerData.remove(KEY);}
    public void copyTo(CompoundTag destination) {
        if(active())destination.put(KEY,playerData.get(KEY).copy());else destination.remove(KEY);
    }
}
