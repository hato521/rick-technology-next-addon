package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.player.Inventory;
import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import java.util.ArrayList;
import java.util.List;

/** Real vanilla ItemStack/NBT checks; no synthetic ServerPlayer or FML claims. */
public final class ExpeditionInventoryTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        for(var profile:ParallelRuinLootProfile.values()){
            if(profile==ParallelRuinLootProfile.LEGACY)continue;
            var goods=ParallelRuinLoot.contents(27,net.minecraft.util.RandomSource.create(803),false,profile);
            var returned=InventorySnapshot.capture(goods).decay(InventorySnapshot.capture(List.of()),9L,1,.20);
            assert !returned.receipts().isEmpty():"New theme rewards are ordinary net additions on return: "+profile;
            assert returned.items().stream().mapToInt(ItemStack::getCount).sum()<goods.stream().mapToInt(ItemStack::getCount).sum();
        }
        InventorySnapshot baseline=InventorySnapshot.capture(List.of(new ItemStack(Items.IRON_INGOT,20)));
        var present=List.of(new ItemStack(Items.IRON_INGOT,20),new ItemStack(Items.IRON_INGOT,7));
        var result=InventorySnapshot.capture(present).decay(baseline,9L,1,.20);
        assert result.items().stream().mapToInt(ItemStack::getCount).sum()==25:"20 -> 27 returns 25 after a hit";
        assert present.get(0).getCount()==20&&present.get(1).getCount()==7:"Planning must not mutate live inventory";
        assert result.receipts().size()==1&&result.receipts().get(0).count()==2:"One global group receipt";
        var fewer=InventorySnapshot.capture(List.of(new ItemStack(Items.IRON_INGOT,12))).decay(baseline,9L,1,.20);
        assert fewer.items().get(0).getCount()==12&&fewer.receipts().isEmpty():"Lost items are never restored";
        ItemStack box=box(new ItemStack(Items.IRON_INGOT,20),new ItemStack(Items.DIAMOND_SWORD));
        var moved=InventorySnapshot.capture(List.of(box,new ItemStack(Items.IRON_INGOT,7))).decay(baseline,9L,1,.20);
        assert moved.items().get(0).getCount()==1&&inside(moved.items().get(0),1).getItem()==Items.DIAMOND_SWORD:"Unstackable shell and equipment survive";
        assert inside(moved.items().get(0),0).getCount()+moved.items().get(1).getCount()==25:"Ender/shulker/carried roots share a single global allowance";
        var seven=new ArrayList<ItemStack>();for(int i=0;i<7;i++)seven.add(new ItemStack(Items.IRON_INGOT));
        var split=InventorySnapshot.capture(seven).decay(InventorySnapshot.capture(List.of()),123L,1,.20);
        assert split.items().stream().mapToInt(ItemStack::getCount).sum()==5:"Seven singleton stacks lose 2 globally, not 7";
        ItemStack named=new ItemStack(Items.IRON_INGOT,7);named.setHoverName(Component.literal("A"));
        var distinct=InventorySnapshot.capture(List.of(named,new ItemStack(Items.IRON_INGOT,20))).decay(baseline,4L,1,.20);
        assert distinct.items().get(0).getCount()==5&&distinct.items().get(1).getCount()==20:"Real NBT attributes define separate groups";
        var reloaded=InventorySnapshot.load(InventorySnapshot.capture(List.of(box)).save());
        assert InventorySnapshot.capture(List.of(new ItemStack(Items.IRON_INGOT,27))).decay(reloaded,9L,1,.20).items().get(0).getCount()==25:"Persisted nested baseline still protects original 20";
        ItemStack broken=box(new ItemStack(Items.IRON_INGOT,3));broken.getTagElement("BlockEntityTag").putString("Items","broken");
        boolean rejected=false;try{InventorySnapshot.capture(List.of(broken));}catch(IllegalArgumentException failure){rejected=true;}
        assert rejected:"Unreadable box invalidates the entire global comparison";
        ItemStack emptyBox=new ItemStack(Items.SHULKER_BOX);
        var noChange=InventorySnapshot.capture(List.of(emptyBox)).decay(InventorySnapshot.capture(List.of()),9L,0,.20);
        assert ItemStack.matches(emptyBox,noChange.items().get(0)):"Zero removals must not add empty NBT to a box";
        ItemStack wrongType=new ItemStack(Items.SHULKER_BOX);wrongType.getOrCreateTag().putString("BlockEntityTag","invalid");
        rejected=false;try{InventorySnapshot.capture(List.of(wrongType));}catch(IllegalArgumentException failure){rejected=true;}
        assert rejected:"An incorrectly typed block entity tag is not an empty readable box";
        var ordered=InventorySnapshot.capture(List.of(new ItemStack(Items.IRON_INGOT,64),new ItemStack(Items.GOLD_INGOT,64)));
        var reversed=InventorySnapshot.capture(List.of(new ItemStack(Items.GOLD_INGOT,64),new ItemStack(Items.IRON_INGOT,64)));
        var emptyBaseline=InventorySnapshot.capture(List.of());
        var a=ordered.decay(emptyBaseline,9234L,.5,.20);var b=reversed.decay(emptyBaseline,9234L,.5,.20);
        assert a.items().get(0).getCount()==b.items().get(1).getCount()&&a.items().get(1).getCount()==b.items().get(0).getCount():"Stable group rolls are independent of slot order";
        // Per-stack counts are legal ints, but the same group's gross, delta and receipt
        // can all exceed Integer.MAX_VALUE. One receipt is split only at the protocol boundary.
        int max=1_073_741_823;
        var goods=new ArrayList<ItemStack>();
        for(int i=0;i<99;i++)goods.add(new ItemStack(Items.STONE,max));
        var huge=InventorySnapshot.capture(goods).decay(InventorySnapshot.capture(goods.subList(0,4)),7L,1,.5);
        long loss=(95L*max+1)/2;
        assert huge.receipts().size()==1&&huge.receipts().get(0).count()==loss;
        assert huge.items().stream().mapToLong(ItemStack::getCount).sum()==99L*max-loss;
        var packet=cn.zzydd.ricktechnology.addon.network.UniverseNetwork.Decay.fromReceipts(huge.receipts());
        assert packet.items().stream().allMatch(row->row.count()>0);
        assert packet.items().stream().mapToLong(row->row.count()).sum()==loss;
        assert goods.stream().allMatch(stack->stack.getCount()==max);
        coloredBoxes();
        customsGroups();
        declaredBox();
        System.out.println("PASS expedition 99 full stacks: one group, exact long total and positive VarInt receipt rows");
        System.out.println("PASS expedition inventory: global net additions and immutable calculation");
    }
    private static UniverseOptions certainHalf() {
        var d=UniverseOptions.DEFAULTS;
        return new UniverseOptions(d.maxRetained(),d.maxMounted(),d.maxChunks(),d.borderRadius(),d.maxDiskGiB(),d.minimumFreeGiB(),
                d.gcGraceMinutes(),d.mirrorChance(),d.ordinaryRetention(),d.baseRetention(),d.greenGunChance(),d.extraOres(),
                d.ordinaryRuinChance(),d.baseRuinChance(),1,.5,d.capture());
    }
    private static void declaredBox() {
        var record=new ExpeditionRecord(new CompoundTag());
        assert record.confirm(ExpeditionRecord.prepare(List.of(),27L));
        var carried=new java.util.ArrayList<>(java.util.Collections.nCopies(Inventory.SLOT_OFFHAND+1,ItemStack.EMPTY));
        var hit=certainHalf();
        var iron=new ItemStack(Items.IRON_INGOT,20);
        carried.set(0,iron);
        carried.set(Inventory.SLOT_OFFHAND,new ItemStack(Items.SPYGLASS));
        var view=record.inspect(carried,hit,0,null);
        assert record.inspect(carried,hit,0,view.offer()).mode().equals("declared");
        carried.set(0,box(iron));
        assert record.manifest(carried,hit,0).get(0).selected();
        var result=record.plan(carried,hit,List.of(),0);
        assert result.saved()!=null&&inside(result.items().get(0),0).getCount()==11;
        assert inside(carried.get(0),0).getCount()==20;
        carried.get(0).getOrCreateTagElement("BlockEntityTag").putString("Items","invalid");
        var skipped=record.plan(carried,hit,List.of(),0);
        assert skipped.skipped()&&skipped.saved()==null&&!skipped.items().get(Inventory.SLOT_OFFHAND).isEmpty();
    }
    private static void customsGroups() {
        var record=new ExpeditionRecord(new CompoundTag());
        assert record.confirm(ExpeditionRecord.prepare(List.of(box(new ItemStack(Items.DIAMOND,3))),57L));
        var carried=new ArrayList<>(java.util.Collections.nCopies(Inventory.SLOT_OFFHAND+1,ItemStack.EMPTY));
        var diamonds=new ItemStack(Items.DIAMOND);
        carried.set(0,diamonds);
        carried.set(1,box(diamonds.copyWithCount(31)));
        carried.set(2,box(diamonds.copyWithCount(36)));
        carried.set(3,new ItemStack(Items.IRON_SWORD));
        carried.set(Inventory.SLOT_OFFHAND,new ItemStack(Items.SPYGLASS));
        var original=InventorySnapshot.capture(carried).save();
        var hit=certainHalf();
        var rows=record.manifest(carried,hit,0);
        assert rows.size()==1&&rows.get(0).selected()&&rows.get(0).added()==65&&rows.get(0).loss()==33;
        var saved=record.plan(carried,hit,List.of(),0);
        assert saved.saved()!=null&&saved.receipts().size()==1&&saved.receipts().get(0).count()==32;
        assert inside(saved.items().get(1),0).getCount()==31&&inside(saved.items().get(2),0).getCount()==4;
        for(int unqualified:new int[]{1,3,4}) {
            assert !record.manifest(carried,hit,unqualified).get(0).selected();
            var failed=record.plan(carried,hit,List.of(),unqualified);
            assert failed.saved()==null&&failed.items().get(Inventory.SLOT_OFFHAND).getCount()==1;
            assert inside(failed.items().get(2),0).getCount()==3;
        }
        assert InventorySnapshot.capture(carried).save().equals(original);
        int max=1_073_741_823;
        for(int i=0;i<4;i++)carried.set(i,new ItemStack(Items.STONE,max));
        var huge=record.manifest(carried,hit,0).get(0);
        assert huge.added()==4L*max&&huge.loss()==2L*max;
        var result=record.plan(carried,hit,List.of(),0);
        assert result.receipts().get(0).count()==huge.loss()-1;
        assert result.items().stream().mapToLong(ItemStack::getCount).sum()==huge.added()-huge.loss()+1;
        System.out.println("PASS customs groups: nested inventory delta, container excluded, reverse order and wide counts");
    }
    private static void coloredBoxes() {
        var carried=new ArrayList<ItemStack>();
        for(var color:net.minecraft.world.item.DyeColor.values()) {
            var dyed=new ItemStack(net.minecraft.world.level.block.ShulkerBoxBlock.getBlockByColor(color));
            dyed.setTag(box(new ItemStack(Items.GOLD_INGOT,3)).getTag());
            carried.add(dyed);
        }
        var encoded=InventorySnapshot.capture(carried).save();
        var original=encoded.copy();
        var restored=InventorySnapshot.load(encoded);
        encoded.getList("Items",10).getCompound(0).getCompound("tag").remove("BlockEntityTag");
        assert restored.save().equals(original):"Decoded inventory must not retain input tags";
        var half=restored.decay(InventorySnapshot.capture(List.of()),23L,1,.5);
        assert half.receipts().size()==1&&half.receipts().get(0).count()==24;
        for(int i=0;i<carried.size();i++) {
            assert inside(half.items().get(i),0).getCount()==(i<8?3:0);
            assert inside(carried.get(i),0).getCount()==3;
        }
        assert restored.save().equals(original):"Planning must preserve the loaded snapshot";
    }
    private static ItemStack box(ItemStack... items) {
        ItemStack box=new ItemStack(Items.SHULKER_BOX);ListTag entries=new ListTag();
        for(int i=0;i<items.length;i++){CompoundTag entry=items[i].save(new CompoundTag());entry.putByte("Slot",(byte)i);entries.add(entry);}
        box.getOrCreateTagElement("BlockEntityTag").put("Items",entries);return box;
    }
    private static ItemStack inside(ItemStack box,int slot) {
        for(var tag:box.getTagElement("BlockEntityTag").getList("Items",10)) {
            CompoundTag entry=(CompoundTag)tag;if((entry.getByte("Slot")&255)==slot)return ItemStack.of(entry);
        }
        return ItemStack.EMPTY;
    }
}
