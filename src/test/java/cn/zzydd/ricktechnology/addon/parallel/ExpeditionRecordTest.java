package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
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
        System.out.println("PASS expedition ledger: prepare/confirm, restart, single completion, fresh next trip and fail-open return");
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
        assert ledger.rescueOffer(first) != null && ledger.purchaseRescue(first);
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
        assert !ledger.visited(first,UniverseDimension.OVERWORLD)&&data.isEmpty();
        assert ledger.confirm(prepared);
        assert !ledger.visited(first,UniverseDimension.OVERWORLD);
        assert !ledger.visited(second,UniverseDimension.NETHER);
        assert !ledger.visited(first,UniverseDimension.END):"Different universes cannot combine their dimensions";
        assert !ledger.visited(first,UniverseDimension.END):"A repeat is not a visit to a new dimension";
        ledger=new ExpeditionRecord(roundTrip(data));
        assert ledger.visited(first,UniverseDimension.NETHER):"One trip survives a player save and restart";
        assert !ledger.visited(first,UniverseDimension.NETHER);
        ledger.complete();
        assert ledger.confirm(prepared);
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
    private static CompoundTag roundTrip(CompoundTag tag)throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();NbtIo.writeCompressed(tag,out);
        return NbtIo.readCompressed(new ByteArrayInputStream(out.toByteArray()));
    }
    private static UniverseOptions options(double chance,double loss) {
        var d=UniverseOptions.DEFAULTS;
        return new UniverseOptions(d.maxRetained(),d.maxMounted(),d.maxChunks(),d.borderRadius(),d.maxDiskGiB(),d.minimumFreeGiB(),d.gcGraceMinutes(),d.mirrorChance(),d.ordinaryRetention(),d.baseRetention(),d.greenGunChance(),d.extraOres(),d.ordinaryRuinChance(),d.baseRuinChance(),chance,loss,d.capture());
    }
}
