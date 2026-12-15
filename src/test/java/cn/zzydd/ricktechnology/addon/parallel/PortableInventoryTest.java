package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.inventory.LocalInventories;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.nbt.*;
import net.minecraftforge.items.ItemStackHandler;
import java.util.List;

/** Real vanilla and standard serialized handler data; not a claim about every mod's private format. */
public final class PortableInventoryTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        ItemStack bundle=new ItemStack(Items.BUNDLE);
        var list=new ListTag();list.add(new ItemStack(Items.IRON_INGOT,27).save(new CompoundTag()));
        bundle.getOrCreateTag().put("Items",list);
        ItemStack bag=new ItemStack(Items.SHULKER_BOX);var handler=new ItemStackHandler(3);
        handler.setStackInSlot(1,bundle);var outer=new ListTag();
        CompoundTag nested=bundle.save(new CompoundTag());nested.putByte("Slot",(byte)1);outer.add(nested);
        bag.getOrCreateTagElement("BlockEntityTag").put("Items",outer);
        bag.getOrCreateTag().putString("PrivateState","unchanged");
        var original=bag.save(new CompoundTag());
        var baseline=InventorySnapshot.capture(List.of(new ItemStack(Items.IRON_INGOT,20)));
        var result=InventorySnapshot.capture(List.of(bag)).decay(baseline,9,1,.20);
        ItemStack changed=result.items().get(0);
        var changedBundle=ItemStack.of(changed.getTagElement("BlockEntityTag").getList("Items",10).getCompound(0));
        assert ItemStack.of(changedBundle.getTag().getList("Items",10).getCompound(0)).getCount()==25;
        assert changed.getTag().getString("PrivateState").equals("unchanged");
        assert bag.save(new CompoundTag()).equals(original):"Container calculations never mutate the source";
        var saved=InventorySnapshot.load(InventorySnapshot.capture(List.of(bag)).save());
        assert InventorySnapshot.capture(List.of(new ItemStack(Items.IRON_INGOT,34))).decay(saved,9,1,.20).items().get(0).getCount()==32;
        ItemStack ender=new ItemStack(Items.ENDER_CHEST,5);ender.setTag(bag.getTag().copy());
        assert InventorySnapshot.capture(List.of(ender)).decay(InventorySnapshot.capture(List.of()),9,1,1).receipts().isEmpty();
        assert LocalInventories.item(ender)==null:"Carrying an ender chest never carries its remote inventory";
        var root=handler.serializeNBT();
        assert LocalInventories.block(root,true).size()==1:"An indexed handler is not discovered twice";
        CompoundTag empty=ItemStack.EMPTY.save(new CompoundTag());empty.putInt("Slot",2);
        root.getList("Items",10).add(empty);
        assert LocalInventories.block(root,true).get(0).items().get(2).isEmpty():"Canonical explicit air/zero slots are valid serialized storage";
        ItemStack notContainer=new ItemStack(Items.LEATHER_CHESTPLATE);
        notContainer.getOrCreateTag().put("Inventory",handler.serializeNBT());
        assert LocalInventories.item(notContainer)==null:"Serialized filter/template data alone does not turn an ordinary item into a container";
        countSafety();
        slotLayout();
        assert MirrorSourceCapture.initialChunks(new net.minecraft.world.level.ChunkPos(10,-8))
            .equals(List.of(new net.minecraft.world.level.ChunkPos(10,-8))):"No unrelated 128-chunk entry prewarm";
        System.out.println("PASS portable inventory: bundle/standard handler nesting, global allowance, remote exclusion, minimal entry snapshot");
    }
    private static void countSafety() {
        // This suite runs without the optional ItemStack mixin. Never accept a silent 195 -> 127.
        var stack=new ItemStack(Items.ENDER_PEARL,127).save(new CompoundTag());
        stack.putInt("BigCount",195);
        var baseline=new CompoundTag();var list=new ListTag();list.add(stack);baseline.put("Items",list);
        reject(()->InventorySnapshot.load(baseline),"expected=195");
        reject(()->LocalInventories.saveStack(new ItemStack(Items.IRON_INGOT,256)),"Cannot persist");
        var box=new ItemStack(Items.SHULKER_BOX);
        stack.putByte("Slot",(byte)8);box.getOrCreateTagElement("BlockEntityTag").put("Items",list);
        var before=box.getTag().copy();
        reject(()->LocalInventories.item(box),"slot=8");
        assert before.equals(box.getTag());
        stack.putString("BigCount","195");
        reject(()->LocalInventories.item(box),"Inconsistent BigCount");
        stack.putInt("BigCount",195);stack.putByte("Count",(byte)1);
        reject(()->LocalInventories.item(box),"Inconsistent BigCount");
        stack.remove("BigCount");stack.putInt("Count",256);
        reject(()->LocalInventories.item(box),"expected=256");
        stack.putByte("Count",(byte)1);stack.putInt("PrivateCount",195);
        reject(()->LocalInventories.item(box),"key=PrivateCount");
    }
    private static void reject(Runnable action,String detail) {
        try {action.run();throw new AssertionError("Expected rejection: "+detail);}
        catch(IllegalArgumentException failure) {assert failure.getMessage().contains(detail):failure;}
    }
    private static void slotLayout() {
        var data=new CompoundTag();data.putInt("Size",3);var rows=new ListTag();
        for(int i=0;i<3;i++) {
            var item=i==1?ItemStack.EMPTY:new ItemStack(Items.STONE,10);
            var row=item.save(new CompoundTag());row.putInt("Slot",i);rows.add(row);
        }
        data.put("Items",rows);
        var view=LocalInventories.block(data,false).get(0);
        view.items().get(0).shrink(10);view.items().get(2).shrink(1);view.write();
        var saved=data.getList("Items",Tag.TAG_COMPOUND);
        assert saved.size()==3&&saved.getCompound(0).getString("id").equals("minecraft:air");
        assert saved.getCompound(2).getInt("Slot")==2&&saved.getCompound(2).getByte("Count")==9;
        saved.remove(1);saved.remove(0);
        view=LocalInventories.block(data,false).get(0);
        view.items().get(2).shrink(1);view.write();
        var sparse=data.getList("Items",Tag.TAG_COMPOUND);
        assert sparse.size()==1&&sparse.getCompound(0).getInt("Slot")==2;
    }
}
