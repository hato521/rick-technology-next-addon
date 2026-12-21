package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

/** Real persisted NBT boundary; player saves hold inventory and the ledger together. */
public final class ExpeditionRecordTest {
    public static void main(String[] args)throws Exception {
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        CompoundTag data=new CompoundTag();ExpeditionRecord ledger=new ExpeditionRecord(data);
        CompoundTag prepared=ExpeditionRecord.prepare(List.of(new ItemStack(Items.IRON_INGOT,20)),123L);
        assert !ledger.active():"Preparing/failed teleport must not begin an expedition";
        assert ledger.confirm(prepared)&&ledger.active():"Confirm only after actual crossing";
        assert !ledger.confirm(ExpeditionRecord.prepare(List.of(new ItemStack(Items.IRON_INGOT,30)),456L)):"A->B and duplicate confirms cannot replace the native baseline";
        CompoundTag saved=roundTrip(data);ExpeditionRecord restored=new ExpeditionRecord(saved);
        var hit=options(1,.20);var result=restored.plan(List.of(new ItemStack(Items.IRON_INGOT,27)),hit);
        assert !result.skipped()&&result.items().get(0).getCount()==25:"Saved baseline and settlement parameters work after restart";
        assert restored.active():"Plan does not end the record before inventory commit";
        restored.complete();
        assert !restored.active()&&!new ExpeditionRecord(roundTrip(saved)).active():"Completion survives restart and prevents repeat settlement";
        assert restored.plan(List.of(new ItemStack(Items.IRON_INGOT,25)),hit).receipts().isEmpty():"Repeated callback produces no receipt or removal";
        assert restored.confirm(ExpeditionRecord.prepare(List.of(new ItemStack(Items.IRON_INGOT,25)),789L));
        assert restored.plan(List.of(new ItemStack(Items.IRON_INGOT,30)),hit).items().get(0).getCount()==29:"Next native departure protects all 25 already settled items";
        ItemStack broken=new ItemStack(Items.SHULKER_BOX);broken.getOrCreateTagElement("BlockEntityTag").putString("Items","broken");
        var skipped=restored.plan(List.of(broken,new ItemStack(Items.IRON_INGOT,64)),hit);
        assert skipped.skipped()&&skipped.receipts().isEmpty()&&skipped.items().get(1).getCount()==64:"Unreadable box skips all punishment";
        restored.complete();assert !restored.active():"An exceptional return ends the expedition too";
        // A crash restores the whole old player-save image, then computes the same group draw.
        restored.confirm(prepared);CompoundTag image=new CompoundTag();image.put("ForgeData",saved.copy());
        ListTag inventory=new ListTag();inventory.add(new ItemStack(Items.IRON_INGOT,27).save(new CompoundTag()));image.put("Inventory",inventory);
        var first=restored.plan(List.of(new ItemStack(Items.IRON_INGOT,27)),options(.1,.2));
        CompoundTag reboot=roundTrip(image);
        var retry=new ExpeditionRecord(reboot.getCompound("ForgeData")).plan(List.of(ItemStack.of(reboot.getList("Inventory",10).getCompound(0))),options(.1,.2));
        assert first.items().get(0).getCount()==retry.items().get(0).getCount():"A restored uncommitted player save does not re-roll";
        expeditionVisits(prepared);
        rescuePurchase(prepared);
        portalSession();
        indexedSettlement();
        customsSeal();
        declarations();
        System.out.println("PASS expedition ledger: prepare/confirm, restart, single completion, fresh next trip and fail-open return");
    }
    private static void declarations() throws Exception {
        var data=new CompoundTag();
        var record=new ExpeditionRecord(data);
        var hit=options(1,.5);
        var items=new java.util.ArrayList<>(java.util.Collections.nCopies(Inventory.SLOT_OFFHAND+1,ItemStack.EMPTY));
        var scrap=new ItemStack(Items.NETHERITE_SCRAP);
        scrap.getOrCreateTag().putString("type","Aa");
        var other=scrap.copy();other.getOrCreateTag().putString("type","BB");
        assert other.getTag().hashCode()==scrap.getTag().hashCode();
        items.set(0,scrap);items.set(1,new ItemStack(Items.IRON_INGOT,20));
        items.set(Inventory.SLOT_OFFHAND,new ItemStack(Items.SPYGLASS));
        assert record.confirm(ExpeditionRecord.prepare(List.of(),2407));
        var before=data.copy();
        var offer=record.inspect(items,hit,0,null).offer();
        assert offer!=null&&!offer.withdraw()&&before.equals(data);
        items.set(0,other);
        assert record.inspect(items,hit,0,offer).status().equals("expired")&&before.equals(data);
        items.set(0,scrap);
        assert record.inspect(items,hit,-1,offer).status().equals("expired")&&before.equals(data);
        var active=record.inspect(items,hit,0,offer);
        assert active.mode().equals("declared")&&active.offer().withdraw();
        assert record.inspect(items,hit,0,offer).status().equals("expired");
        items.set(0,new ItemStack(Items.IRON_SWORD));
        items.set(2,other);
        var missing=record.plan(items,hit,List.of(),1);
        assert missing.saved()==null&&missing.items().get(1).getCount()==10&&missing.items().get(2).isEmpty();
        assert record.inspect(items,hit,1,null).mode().equals("absent");
        items.set(7,scrap);
        var cloned=new CompoundTag();
        record.copyTo(cloned);
        var loaded=new ExpeditionRecord(roundTrip(cloned));
        assert loaded.inspect(items,hit,0,active.offer()).status().equals("expired");
        var moved=loaded.plan(items,hit,List.of(),0);
        assert moved.saved()!=null&&moved.items().get(Inventory.SLOT_OFFHAND).isEmpty();
        assert moved.items().get(7).getCount()==1&&moved.items().get(1).getCount()==10&&moved.items().get(2).isEmpty();
        assert loaded.plan(items,hit,List.of(),-1).saved()==null;
        assert loaded.inspect(items,hit,-1,null).mode().equals("unarmed");
        assert loaded.plan(items,hit,List.of(scrap),0).saved()==null;
        assert loaded.plan(items,options(0,1),List.of(),0).saved()==null;
        assert loaded.plan(items,options(1,0),List.of(),0).saved()==null;
        var withdrawal=loaded.inspect(items,hit,1,null).offer();
        var unbound=loaded.inspect(items,hit,1,withdrawal);
        assert unbound.mode().equals("ready")&&loaded.plan(items,hit,List.of(),1).items().get(1).getCount()==11;
        assert loaded.inspect(items,hit,1,withdrawal).status().equals("expired");
        loaded.inspect(items,hit,1,unbound.offer());
        assert loaded.plan(items,hit,List.of(),0).items().get(1).getCount()==11;
        loaded.complete();
        assert loaded.confirm(ExpeditionRecord.prepare(List.of(),2407));
        assert loaded.inspect(items,hit,1,unbound.offer()).status().equals("expired");
        assert loaded.plan(items,hit,List.of(),0).saved()==null;
        var huge=new ItemStack(Items.PAPER);huge.getOrCreateTag().putString("big","x".repeat(17000));
        items.set(4,huge);
        assert loaded.inspect(items,hit,4,null).mode().equals("unsupported");
        assert loaded.plan(items,hit,List.of(),4).saved()!=null;
        data.getCompound(ExpeditionRecord.KEY).putString("DeclaredSample","corrupt");
        var bad=record.plan(items,hit,List.of(),1);
        assert !bad.skipped()&&bad.saved()==null&&bad.items().get(1).getCount()==10;
        System.out.println("PASS predeclaration: swap, clone, reload, colliding tags, stale actions, no fallback, opt out");
    }

    /** The vanilla test host does not register mod items. Use a nonstackable stand-in in the
     * real offhand slot after the service's item check. Forge tests exercise that check separately. */
    private static void customsSeal() throws Exception {
        var data=new CompoundTag();
        var record=new ExpeditionRecord(data);
        var iron=new ItemStack(Items.IRON_INGOT,20);
        var rare=new ItemStack(Items.NETHERITE_SCRAP);
        var hand=new java.util.ArrayList<>(java.util.Collections.nCopies(Inventory.SLOT_OFFHAND+1,ItemStack.EMPTY));
        hand.set(0,iron.copyWithCount(27));
        hand.set(5,rare);
        hand.set(Inventory.SLOT_OFFHAND,new ItemStack(Items.SPYGLASS));
        assert record.confirm(ExpeditionRecord.prepare(List.of(iron),101L));
        var snapshot=data.copy();
        var hit=options(1,.5);
        for(int i=0;i<4;i++) {
            var rows=record.manifest(hand,hit,5);
            assert rows.size()==2;
            var warning=rows.get(0);
            assert warning.selected()&&warning.sample().is(Items.NETHERITE_SCRAP)&&warning.added()==1&&warning.loss()==1;
            assert !rows.get(1).selected()&&rows.get(1).added()==7&&rows.get(1).loss()==4;
            warning.sample().getOrCreateTag().putBoolean("modified",true);
        }
        assert !rare.hasTag()&&snapshot.equals(data):"A manifest must not retain a live stack, draw or mutate player data";
        var saved=record.plan(hand,hit,List.of(),5);
        assert !saved.skipped()&&saved.saved()!=null&&saved.items().get(Inventory.SLOT_OFFHAND).isEmpty();
        assert saved.items().get(5).getCount()==1&&saved.items().get(0).getCount()==23;
        assert saved.receipts().size()==1&&saved.receipts().get(0).count()==4;
        assert saved.processed().size()==2&&saved.processed().get(1).is(Items.NETHERITE_SCRAP);
        assert hand.get(Inventory.SLOT_OFFHAND).getCount()==1&&hand.get(0).getCount()==27&&snapshot.equals(data);

        var pair=new CompoundTag();
        var traveller=java.util.UUID.randomUUID();
        PortalDecaySessions.committed(pair,traveller,saved.processed());
        var seen=PortalDecaySessions.exemptions(roundTrip(pair),traveller);
        var sameDoor=record.plan(hand,hit,seen,5);
        assert sameDoor.saved()==null&&sameDoor.items().get(Inventory.SLOT_OFFHAND).getCount()==1;
        assert sameDoor.processed().isEmpty()&&sameDoor.receipts().isEmpty();
        var missed=record.plan(hand,options(0,1),List.of(),5);
        assert missed.saved()==null&&missed.items().get(Inventory.SLOT_OFFHAND).getCount()==1&&missed.processed().size()==2;
        assert record.manifest(hand,options(0,1),5).stream().allMatch(row->row.loss()==0);
        var noLoss=record.plan(hand,options(1,0),List.of(),5);
        assert noLoss.saved()==null&&noLoss.items().get(Inventory.SLOT_OFFHAND).getCount()==1;
        hand.set(0,iron);
        var original=record.plan(hand,hit,List.of(),0);
        assert original.saved()==null&&original.items().get(5).isEmpty()&&original.items().get(Inventory.SLOT_OFFHAND).getCount()==1;
        var rescued=record.plan(hand,hit,List.of(),5);
        assert rescued.receipts().isEmpty()&&rescued.saved()!=null&&rescued.items().get(Inventory.SLOT_OFFHAND).isEmpty();
        assert record.plan(hand,hit,List.of(),-1).items().get(5).isEmpty():"A previous manifest cannot select a sample for return";
        var broken=new ItemStack(Items.SHULKER_BOX);
        broken.getOrCreateTagElement("BlockEntityTag").putString("Items","broken");
        hand.set(3,broken);
        boolean rejected=false;
        try {record.manifest(hand,hit,5);}catch(IllegalArgumentException invalid){rejected=true;}
        assert rejected&&data.equals(snapshot);
        var skipped=record.plan(hand,hit,List.of(),5);
        assert skipped.skipped()&&skipped.saved()==null&&skipped.items().get(Inventory.SLOT_OFFHAND).getCount()==1;
        hand.set(3,ItemStack.EMPTY);
        record.complete();
        assert record.plan(hand,hit,List.of(),5).saved()==null;

        // Preview several times, then change selection. Only a real loss on the final group uses a seal.
        var a=new ItemStack(Items.PAPER,10);
        var b=new ItemStack(Items.PAPER,10);
        a.getOrCreateTag().putString("edition","Aa");
        b.getOrCreateTag().putString("edition","BB");
        assert a.getTag().hashCode()==b.getTag().hashCode();
        hand.set(0,a);hand.set(5,b);
        int hits=0;
        for(int seed=0;seed<64;seed++){
            assert record.confirm(ExpeditionRecord.prepare(List.of(),seed));
            var plain=record.plan(hand,UniverseOptions.DEFAULTS);
            var rows=record.manifest(hand,UniverseOptions.DEFAULTS,0);
            assert rows.get(0).selected()&&!rows.get(1).selected();
            assert rows.get(0).loss()==4&&rows.get(1).loss()==4;
            var retry=new ExpeditionRecord(roundTrip(data)).plan(hand,UniverseOptions.DEFAULTS,List.of(),5);
            boolean drawn=plain.items().get(5).getCount()<10;
            if(drawn)hits++;
            assert (retry.saved()!=null)==drawn&&retry.items().get(Inventory.SLOT_OFFHAND).isEmpty()==drawn;
            assert retry.items().get(0).getCount()==plain.items().get(0).getCount();
            assert retry.items().get(5).getCount()==plain.items().get(5).getCount()+(drawn?1:0);
            record.complete();
        }
        assert hits>0&&hits<64;
        System.out.println("PASS customs seal: read-only manifest, exact one-item rescue, no redraw, same door, failure and retry");
    }
    private static void rescuePurchase(CompoundTag prepared) throws Exception {
        var first = java.util.UUID.randomUUID();
        var second = java.util.UUID.randomUUID();
        var data = new CompoundTag();
        var ledger = new ExpeditionRecord(data);
        assert !ledger.rescueAvailable();
        ledger.confirm(prepared);
        var offer = new CompoundTag();
        offer.putInt("uses", 0);
        ledger.assignRescue(first, offer);
        assert ledger.rescueOffer(second) == null && !ledger.purchaseRescue(second);
        ledger.rescueOffer(first).putInt("uses", 1);
        assert ledger.rescueOffer(first).getInt("uses") == 0 : "Opening a window cannot mutate stock";
        var cloneData = new CompoundTag();
        ledger.copyTo(cloneData);
        cloneData = roundTrip(cloneData);
        ledger = new ExpeditionRecord(cloneData);
        assert ledger.assignedTo(first);
        ledger.assignRescue(second, null);
        assert !ledger.assignedTo(first) && !ledger.assignedTo(second) : "A loan hides the private quote";
        ledger = new ExpeditionRecord(roundTrip(cloneData));
        assert ledger.reassignRescue(second);
        var changed = new CompoundTag();
        changed.putInt("uses", 1);
        ledger.assignRescue(second, changed);
        assert offer.equals(ledger.rescueOffer(second)) : "Replacing the seller cannot reroll a saved quote";
        assert !ledger.purchaseRescue(first) && ledger.purchaseRescue(second);
        cloneData = new CompoundTag();
        ledger.copyTo(cloneData);
        ledger = new ExpeditionRecord(roundTrip(cloneData));
        assert !ledger.confirm(prepared) && !ledger.rescueAvailable() : "A to B retains the trip";
        ledger.assignRescue(second, offer);
        assert ledger.rescueOffer(second) == null && !ledger.purchaseRescue(first);
        ledger.complete();
        ledger.confirm(prepared);
        assert ledger.rescueAvailable() && ledger.rescueOffer(first) == null;
        System.out.println("PASS field rescue ledger: personal quote, copy, NBT restart, one purchase, new trip");
    }

    private static void expeditionVisits(CompoundTag prepared)throws Exception {
        var first=java.util.UUID.randomUUID();
        var second=java.util.UUID.randomUUID();
        var data=new CompoundTag();
        var ledger=new ExpeditionRecord(data);
        assert ledger.surveyProgress(first)==-1&&data.isEmpty();
        assert !ledger.visited(first,UniverseDimension.OVERWORLD)&&data.isEmpty();
        assert ledger.confirm(prepared);
        assert !ledger.visited(first,UniverseDimension.OVERWORLD);
        assert !ledger.visited(second,UniverseDimension.NETHER);
        assert !ledger.visited(first,UniverseDimension.END):"Different universes cannot combine their dimensions";
        assert !ledger.visited(first,UniverseDimension.END):"A repeat is not a visit to a new dimension";
        data=roundTrip(data);
        ledger=new ExpeditionRecord(data);
        assert ledger.surveyProgress(first)==5 && ledger.surveyProgress(second)==2;
        assert ledger.visited(first,UniverseDimension.NETHER):"One trip survives a player save and restart";
        ledger=new ExpeditionRecord(roundTrip(data));
        assert ledger.surveyProgress(second)==7 && ledger.surveyed():"Completed trip, even outside the first universe";
        assert !ledger.visited(first,UniverseDimension.NETHER);
        ledger.complete();
        assert ledger.confirm(prepared);
        assert ledger.surveyProgress(first)==0 && !ledger.surveyed();
        assert !ledger.visited(first,UniverseDimension.NETHER):"Previous expeditions cannot complete the new one";
        System.out.println("PASS advancement expedition visits: active trip, separate universes, repeated arrivals, NBT round-trip and fresh-trip reset");
    }
    private static void portalSession()throws Exception {
        var pair=new CompoundTag();var owner=java.util.UUID.randomUUID();var guest=java.util.UUID.randomUUID();
        var baseline=InventorySnapshot.capture(List.of());
        var first=InventorySnapshot.capture(List.of(new ItemStack(Items.DIAMOND,64))).decay(baseline,1,1,.2,
            PortalDecaySessions.exemptions(pair,guest));
        assert first.items().get(0).getCount()==51;
        PortalDecaySessions.committed(pair,guest,first.processed());
        var repeated=InventorySnapshot.capture(List.of(new ItemStack(Items.DIAMOND,32))).decay(baseline,2,1,.2,
            PortalDecaySessions.exemptions(pair,guest));
        assert repeated.items().get(0).getCount()==32&&repeated.receipts().isEmpty():"Same maintained pair never rerolls a settled group";
        assert !repeated.items().get(0).hasTag():"No per-item tag interferes with normal stacking";
        var separate=InventorySnapshot.capture(List.of(new ItemStack(Items.DIAMOND,32))).decay(baseline,2,1,.2,
            PortalDecaySessions.exemptions(pair,owner));
        assert separate.items().get(0).getCount()==25:"Every traveller has an independent ledger, not only the shooter";
        var missed=InventorySnapshot.capture(List.of(new ItemStack(Items.IRON_INGOT,32))).decay(baseline,3,0,.2);
        PortalDecaySessions.committed(pair,guest,missed.processed());
        assert InventorySnapshot.capture(List.of(new ItemStack(Items.IRON_INGOT,64))).decay(baseline,4,1,.2,
            PortalDecaySessions.exemptions(pair,guest)).items().get(0).getCount()==64:"A missed draw is still a draw and cannot be retried";
        assert PortalDecaySessions.exemptions(roundTrip(pair),guest).size()==2:"Maintained portal save/reload retains both draw results";
        assert PortalDecaySessions.exemptions(new CompoundTag(),guest).isEmpty():"A newly opened pair has no previous exemptions";
        PortalDecaySessions.clear();
    }
    /** Equal hashes must not share an allowance, a receipt or a same-door exemption. */
    private static void indexedSettlement()throws Exception {
        var a=new ItemStack(Items.PAPER,4);
        var b=new ItemStack(Items.PAPER,5);
        a.getOrCreateTag().putString("chart","Aa");
        b.getOrCreateTag().putString("chart","BB");
        assert a.getTag().hashCode()==b.getTag().hashCode()&&!ItemStack.isSameItemSameTags(a,b);
        var current=List.of(a.copyWithCount(3),b,a.copyWithCount(7),new ItemStack(Items.STONE,3));
        var baseline=InventorySnapshot.capture(List.of(a));
        var snapshot=InventorySnapshot.capture(current);
        var initial=snapshot.save();
        var record=new ExpeditionRecord(new CompoundTag());
        assert record.confirm(ExpeditionRecord.prepare(List.of(a),29L));

        var first=record.plan(current,options(1,.5));
        assert !first.skipped()&&first.processed().size()==3;
        assert ItemStack.isSameItemSameTags(first.processed().get(0),a);
        assert ItemStack.isSameItemSameTags(first.processed().get(1),b);
        assert first.processed().get(2).is(Items.STONE);
        assert first.receipts().stream().map(InventorySnapshot.Receipt::count).toList().equals(List.of(3L,3L,2L));
        assert first.items().stream().map(ItemStack::getCount).toList().equals(List.of(3,2,4,1));
        first.items().get(0).shrink(3);
        assert InventorySnapshot.capture(current).save().equals(initial):"A plan must own its working slots";

        var pair=new CompoundTag();
        var traveller=java.util.UUID.randomUUID();
        PortalDecaySessions.committed(pair,traveller,List.of(b,b.copyWithCount(2)));
        var seen=PortalDecaySessions.exemptions(roundTrip(pair),traveller);
        assert seen.size()==1&&seen.get(0).getCount()==1;
        var retry=record.plan(current,options(1,.5),seen);
        assert retry.items().stream().map(ItemStack::getCount).toList().equals(List.of(3,5,4,1));
        PortalDecaySessions.committed(pair,traveller,retry.processed());
        var all=PortalDecaySessions.exemptions(roundTrip(pair),traveller);
        assert all.size()==3&&ItemStack.isSameItemSameTags(all.get(0),b)
            &&ItemStack.isSameItemSameTags(all.get(1),a)&&all.get(2).is(Items.STONE);
        assert record.plan(current,options(1,1),all).processed().isEmpty();
        var publicResult=snapshot.decay(baseline,29L,1,.5,seen);
        assert publicResult.receipts().equals(retry.receipts());
        publicResult.items().get(1).shrink(5);
        assert snapshot.save().equals(initial)&&snapshot.decay(baseline,29L,1,.5,seen).items().get(1).getCount()==5;
        System.out.println("PASS expedition index: colliding tags, ordered slots, retries and independent exemptions");
    }
    private static CompoundTag roundTrip(CompoundTag tag)throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();NbtIo.writeCompressed(tag,out);
        return NbtIo.readCompressed(new ByteArrayInputStream(out.toByteArray()));
    }
    private static UniverseOptions options(double chance,double loss) {
        var d=UniverseOptions.DEFAULTS;
        return new UniverseOptions(d.maxRetained(),d.maxMounted(),d.maxChunks(),d.borderRadius(),d.maxDiskGiB(),d.minimumFreeGiB(),d.gcGraceMinutes(),d.mirrorChance(),d.ordinaryRetention(),d.baseRetention(),d.greenGunChance(),d.extraOres(),d.ordinaryRuinChance(),d.baseRuinChance(),chance,loss,d.capture());
    }
}
