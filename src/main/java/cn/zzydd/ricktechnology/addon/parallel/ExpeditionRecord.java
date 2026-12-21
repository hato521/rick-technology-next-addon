/** 联动入口：ExpeditionService、InventorySnapshot；记录与玩家库存同属 playerdata 保存事务。 */
package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import java.util.List;
import java.util.UUID;

/** One departure baseline and deterministic settlement; portal exemptions never label live items. */
public final class ExpeditionRecord {
    static final String KEY="rick_technology_addon_expedition";
    private static final int VERSION=1;
    // Optional, belongs to this departure only. complete() retires it with the baseline.
    private static final String DECLARED="DeclaredSample";
    private static final int SAMPLE_BUDGET=16384;

    /** Server-only permission for one explicit action. A view cannot follow a clone or
     * be replayed on a later trip, even when the next departure has the same contents. */
    public static final class Offer {
        private final java.lang.ref.WeakReference<CompoundTag> trip;
        private final CompoundTag sample;
        private Offer(CompoundTag state,CompoundTag sample){
            this.trip=new java.lang.ref.WeakReference<>(state);
            this.sample=sample; // null offers withdrawal
        }
        public boolean withdraw(){return sample==null;}
    }
    private final CompoundTag playerData;
    public record Plan(List<ItemStack> items,List<InventorySnapshot.Receipt> receipts,boolean skipped,String reason,
                       List<ItemStack> processed,Component saved) {
        public Plan {items=List.copyOf(items);receipts=List.copyOf(receipts);processed=List.copyOf(processed);}
        public Plan(List<ItemStack> items,List<InventorySnapshot.Receipt> receipts,boolean skipped,String reason,List<ItemStack> processed) {
            this(items,receipts,skipped,reason,processed,null);
        }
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
        // A replacement resident adopts the exact old offer. A temporary loan can hide
        // this expedition's quote but cannot erase it or draw a new price.
        if (offer == null) {
            state.remove("RescueResident");
            return;
        }
        state.putUUID("RescueResident", resident);
        if (!state.contains("RescueOffer", Tag.TAG_COMPOUND)) state.put("RescueOffer", offer.copy());
    }

    public boolean reassignRescue(UUID resident) {
        var state = playerData.getCompound(KEY);
        if (!rescueAvailable() || !state.contains("RescueOffer", Tag.TAG_COMPOUND)) return false;
        state.putUUID("RescueResident", resident);
        return true;
    }

    /** Check the assignment without copying the entire offer each server tick. */
    public boolean assignedTo(UUID resident) {
        var state = playerData.getCompound(KEY);
        return rescueAvailable() && state.contains("RescueOffer", Tag.TAG_COMPOUND)
                && state.hasUUID("RescueResident") && resident.equals(state.getUUID("RescueResident"));
    }

    /** Any field merchant in this journey can sell the one-way service once this
     * buyer qualified. Only the assigned resident may sell the saved whole gun. */
    public boolean eligibleForPassage() {
        var state=playerData.getCompound(KEY);
        return rescueAvailable() && state.contains("RescueOffer",Tag.TAG_COMPOUND) && state.hasUUID("RescueResident");
    }

    public CompoundTag rescueOffer(UUID resident) {
        var state = playerData.getCompound(KEY);
        if (!assignedTo(resident)) return null;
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

    /** 本次远征在当前宇宙的三维到访。已集齐则跨宇宙保留待交状态，不合并不同宇宙的零散到访。 */
    public int surveyProgress(UUID current){
        if(!playerData.contains(KEY,Tag.TAG_COMPOUND))return -1;
        if(surveyed())return 7;
        return playerData.getCompound(KEY).getCompound("AdvancementVisits").getByte(current.toString())&7;
    }

    public Plan plan(List<ItemStack> current,UniverseOptions options) {
        return plan(current,options,List.of());
    }
    public Plan plan(List<ItemStack> current,UniverseOptions options,List<ItemStack> exempt) {
        return plan(current,options,exempt,-1);
    }
    private static String invalid(CompoundTag state) {
        if(state.getInt("Version")==VERSION&&state.contains("Seed",Tag.TAG_LONG)&&state.contains("Baseline",Tag.TAG_COMPOUND))
            return null;
        return state.contains("Failure")?state.getString("Failure"):"Missing or unreadable expedition baseline";
    }
    List<ExpeditionService.Row> manifest(List<ItemStack> current,UniverseOptions options,int sealedSlot) {
        return inspect(current,options,sealedSlot,null).rows();
    }
    // Invalid custom data disables the declaration only. It must not skip ordinary decay.
    private static ItemStack declared(CompoundTag state){
        if(!state.contains(DECLARED))return null;
        var tag=state.getCompound(DECLARED);
        if(tag.isEmpty()||tag.sizeInBytes()>SAMPLE_BUDGET)return ItemStack.EMPTY;
        try {
            var stack=ItemStack.of(tag.copy());
            return stack.getCount()==1&&stack.isStackable()?stack:ItemStack.EMPTY;
        } catch(RuntimeException badSample){return ItemStack.EMPTY;}
    }
    private static CompoundTag encode(ItemStack sample){
        try {
            var tag=sample.save(new CompoundTag());
            if(tag.sizeInBytes()<=SAMPLE_BUDGET&&ItemStack.isSameItemSameTags(sample,ItemStack.of(tag.copy())))return tag;
        } catch(RuntimeException unsupported){ /* A non-round-trippable stack can still be held normally. */ }
        return null;
    }
    ExpeditionService.Manifest inspect(List<ItemStack> current,UniverseOptions options,int slot,Offer change) {
        CompoundTag state=playerData.getCompound(KEY);
        String error=invalid(state);
        if(error!=null)throw new IllegalArgumentException(error);
        InventorySnapshot baseline=InventorySnapshot.load(state.getCompound("Baseline"));
        InventorySnapshot carried=InventorySnapshot.capture(current);
        ItemStack chosen=declared(state);
        ItemStack main=chosen==null||(change!=null&&change.withdraw())
                ?carried.candidate(baseline,slot):ItemStack.EMPTY;
        CompoundTag sample=main.isEmpty()?null:encode(main);
        if(change!=null){
            // Validate against this fresh inventory, not the old row number or display name.
            if(change.trip.get()!=state || change.withdraw()!=(chosen!=null)
                    || (!change.withdraw()&&!change.sample.equals(sample)))
                return new ExpeditionService.Manifest("expired",0,0,List.of());
            chosen=change.withdraw()?null:main;
        }
        var rows=carried.manifest(baseline,options,slot,chosen);
        String mode;
        Offer next;
        if(chosen!=null){
            next=new Offer(state,null);
            if(!carried.hasSeal(slot))mode="unarmed";
            else mode=rows.stream().anyMatch(ExpeditionService.Row::selected)?"declared":"absent";
        }else{
            next=sample==null?null:new Offer(state,sample);
            if(slot<0)mode="offhand";
            else if(main.isEmpty())mode="hold";
            else mode=sample==null?"unsupported":"ready";
        }
        var result=new ExpeditionService.Manifest("ok",options.decayChance(),options.decayLoss(),rows,
                mode,chosen==null?main:chosen,next);
        if(change!=null){
            if(change.withdraw())state.remove(DECLARED);
            else state.put(DECLARED,sample);
        }
        return result;
    }
    Plan plan(List<ItemStack> current,UniverseOptions options,List<ItemStack> exempt,int sealedSlot) {
        if(!active())return new Plan(current,List.of(),false,"");
        try {
            CompoundTag state=playerData.getCompound(KEY);
            String error=invalid(state);
            if(error!=null)return new Plan(current,List.of(),true,error);
            InventorySnapshot baseline=InventorySnapshot.load(state.getCompound("Baseline"));
            var result=InventorySnapshot.decayCopy(current,baseline,state.getLong("Seed"),options.decayChance(),options.decayLoss(),exempt,sealedSlot,declared(state));
            return new Plan(result.items(),result.receipts(),false,"",result.processed(),result.saved());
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
