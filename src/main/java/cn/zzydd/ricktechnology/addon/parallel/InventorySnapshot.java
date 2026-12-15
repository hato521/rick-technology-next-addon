/** 联动入口：parallel/ExpeditionService；只操作物品副本，不读取世界或替换末影箱。 */
package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import cn.zzydd.ricktechnology.addon.inventory.LocalInventories;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** A single global inventory view; grouping delegates to Forge's normal stack/capability equality. */
public final class InventorySnapshot {
    public record Receipt(Component group,long count) {}
    public record Result(List<ItemStack> items,List<Receipt> receipts,List<ItemStack> processed) {
        public Result {items=List.copyOf(items);receipts=List.copyOf(receipts);processed=List.copyOf(processed);}
    }
    private static final class Group {
        final ItemStack sample;
        final List<ItemStack> stacks=new ArrayList<>();
        // One valid BiggerStacks slot can hold 2^30 - 1. Aggregate before rounding, even
        // when three or more full slots span both wearable and vanilla inventories.
        long total;
        Group(ItemStack sample) {this.sample=sample.copyWithCount(1);}
        void add(ItemStack stack) {stacks.add(stack);total=Math.addExact(total,stack.getCount());}
    }
    private final List<ItemStack> roots;
    private final List<Group> groups;
    private final List<LocalInventories.Edit> boxes;
    private InventorySnapshot(List<ItemStack> roots,List<Group> groups,List<LocalInventories.Edit> boxes) {this.roots=roots;this.groups=groups;this.boxes=boxes;}

    public static InventorySnapshot capture(List<ItemStack> source) {
        if(source.size()>256)throw new IllegalArgumentException("Too many expedition inventory roots");
        List<ItemStack> roots=new ArrayList<>();List<Group> groups=new ArrayList<>();List<LocalInventories.Edit> boxes=new ArrayList<>();
        int[] budget={4096};
        for(ItemStack item:source){ItemStack copy=item.copy();roots.add(copy);parse(copy,groups,boxes,0,budget);}
        return new InventorySnapshot(roots,groups,boxes);
    }
    private static void parse(ItemStack copy,List<Group> groups,List<LocalInventories.Edit> boxes,int depth,int[] budget) {
        if(depth>8||--budget[0]<0)throw new IllegalArgumentException("Expedition container nesting budget exceeded");
        if(copy.isEmpty()||LocalInventories.remote(copy))return;
        var contents=LocalInventories.item(copy);
        if(contents!=null) {
            for(var view:contents.views())for(ItemStack child:view.items())parse(child,groups,boxes,depth+1,budget);
            // Postorder commits nested containers before serializing their parent.
            boxes.add(contents);
        } else if(copy.isStackable()) {
            Group group=find(groups,copy);
            if(group==null) {group=new Group(copy);groups.add(group);}
            group.add(copy);
        }
    }

    /** Full ItemStack.save preserves serialized Forge capabilities; Count is separate from compatibility. */
    public CompoundTag save() {
        CompoundTag out=new CompoundTag();ListTag list=new ListTag();
        for(ItemStack item:roots)list.add(LocalInventories.saveStack(item));
        out.put("Items",list);return out;
    }
    public static InventorySnapshot load(CompoundTag data) {
        if(!(data.get("Items") instanceof ListTag list)||list.size()>256||
                (!list.isEmpty()&&list.getElementType()!=Tag.TAG_COMPOUND))
            throw new IllegalArgumentException("Incomplete expedition baseline");
        List<ItemStack> roots=new ArrayList<>();
        for(int i=0;i<list.size();i++)roots.add(LocalInventories.readStack(list.getCompound(i)));
        return capture(roots);
    }

    public Result decay(InventorySnapshot baseline,long seed,double chance,double loss) {
        return decay(baseline,seed,chance,loss,List.of());
    }
    public Result decay(InventorySnapshot baseline,long seed,double chance,double loss,List<ItemStack> exempt) {
        if(!UniverseOptions.probability(chance)||!UniverseOptions.probability(loss))
            throw new IllegalArgumentException("Invalid decay probability");
        InventorySnapshot output=capture(roots);List<Receipt> receipts=new ArrayList<>();List<ItemStack> processed=new ArrayList<>();
        for(Group group:output.groups) {
            Group previous=find(baseline.groups,group.sample);
            long added=Math.max(0L,group.total-(previous==null?0L:previous.total));
            if(added==0||exempt.stream().anyMatch(item->ItemStack.isSameItemSameTags(item,group.sample)))continue;
            processed.add(group.sample.copy());
            CompoundTag signature=group.sample.save(new CompoundTag());
            long salt=signature.hashCode();
            if(new Random(mix(seed^salt)).nextDouble()>=chance)continue;
            long removed=added-(long)Math.floor(added*(1-loss));long remaining=removed;
            for(int index=group.stacks.size()-1;index>=0&&remaining>0;index--) {
                ItemStack stack=group.stacks.get(index);int take=(int)Math.min(remaining,stack.getCount());
                stack.shrink(take);remaining-=take;
            }
            if(removed>0)receipts.add(new Receipt(group.sample.getDisplayName(),removed));
        }
        for(var box:output.boxes)box.write();
        return new Result(output.roots,receipts,processed);
    }
    private static Group find(List<Group> groups,ItemStack sample) {
        for(Group group:groups)if(ItemStack.isSameItemSameTags(group.sample,sample))return group;
        return null;
    }
    private static long mix(long value) {
        value=(value^(value>>>30))*0xbf58476d1ce4e5b9L;
        value=(value^(value>>>27))*0x94d049bb133111ebL;return value^(value>>>31);
    }
}
