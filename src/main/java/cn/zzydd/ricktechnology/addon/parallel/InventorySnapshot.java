/** 联动入口：parallel/ExpeditionService；只操作物品副本，不读取世界或替换末影箱。 */
package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import cn.zzydd.ricktechnology.addon.inventory.LocalInventories;
import cn.zzydd.ricktechnology.addon.upgrade.CustomsSeal;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackLinkedSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

/** A single global inventory view; grouping delegates to Forge's normal stack/capability equality. */
public final class InventorySnapshot {
    public record Receipt(Component group,long count) {}
    public record Result(List<ItemStack> items,List<Receipt> receipts,List<ItemStack> processed,Component saved) {
        public Result {items=List.copyOf(items);receipts=List.copyOf(receipts);processed=List.copyOf(processed);}
        public Result(List<ItemStack> items,List<Receipt> receipts,List<ItemStack> processed) {
            this(items,receipts,processed,null);
        }
    }
    // Item and tag narrow the lookup only. Forge still checks capabilities, including
    // when distinct tags have equal hashes. Never store a shrinking inventory slot as a key.
    private record StackKey(ItemStack sample) {
        @Override public int hashCode() {
            return 31 * System.identityHashCode(sample.getItem()) + Objects.hashCode(sample.getTag());
        }
        @Override public boolean equals(Object other) {
            return other instanceof StackKey key && ItemStack.isSameItemSameTags(sample,key.sample);
        }
    }
    private static final class Group {
        final List<ItemStack> stacks=new ArrayList<>();
        // One valid BiggerStacks slot can hold 2^30 - 1. Aggregate before rounding, even
        // when three or more full slots span both wearable and vanilla inventories.
        long total;
        void add(ItemStack stack) {stacks.add(stack);total=Math.addExact(total,stack.getCount());}
    }
    private final List<ItemStack> roots;
    // Insertion order fixes receipt and portal-ledger order. Each group's slot order
    // remains independent of the index, since reductions consume from the last slot.
    private final Map<StackKey,Group> groups=new LinkedHashMap<>();
    private final List<LocalInventories.Edit> boxes=new ArrayList<>();
    // Keep references to the detached slots, never to a live inventory. Multiple seals
    // are interchangeable payment sources for ONE declaration, not additional selections.
    private ItemStack looseSeal=ItemStack.EMPTY, packedSeal=ItemStack.EMPTY;

    /** Both factories hand over fully detached stacks. No player slot or saved NBT is owned here. */
    private InventorySnapshot(List<ItemStack> detached) {
        roots=detached;
        int[] budget={4096};
        for(int i=0;i<roots.size();i++){
            ItemStack root=roots.get(i);
            if(i<Inventory.INVENTORY_SIZE&&looseSeal.isEmpty()&&root.getItem() instanceof CustomsSeal)looseSeal=root;
            parse(root,0,budget);
        }
    }

    public static InventorySnapshot capture(List<ItemStack> source) {
        if(source.size()>256)throw new IllegalArgumentException("Too many expedition inventory roots");
        List<ItemStack> roots=new ArrayList<>(source.size());
        for(ItemStack item:source)roots.add(item.copy());
        return new InventorySnapshot(roots);
    }
    private void parse(ItemStack copy,int depth,int[] budget) {
        if(depth>8||--budget[0]<0)throw new IllegalArgumentException("Expedition container nesting budget exceeded");
        if(copy.isEmpty()||LocalInventories.remote(copy))return;
        if(copy.getItem() instanceof CustomsSeal){
            if(depth>0&&packedSeal.isEmpty())packedSeal=copy;
            return;
        }
        var contents=LocalInventories.item(copy);
        if(contents!=null) {
            for(var view:contents.views())for(ItemStack child:view.items())parse(child,depth+1,budget);
            // Postorder commits nested containers before serializing their parent.
            boxes.add(contents);
        } else if(copy.isStackable()&&!ResidenceLoot.isKeepsake(copy)) {
            // One grouping path for old baselines, manifest, seal selection and settlement.
            // Neither the one-use fee nor a plain Smith souvenir consumes a draw or a seal.
            Group group=groups.get(new StackKey(copy));
            if(group==null) {
                group=new Group();
                groups.put(new StackKey(copy.copyWithCount(1)),group);
            }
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
        // readStack already decodes a private copy of every root, including its nested tags.
        List<ItemStack> roots=new ArrayList<>(list.size());
        for(int i=0;i<list.size();i++)roots.add(LocalInventories.readStack(list.getCompound(i)));
        return new InventorySnapshot(roots);
    }

    public Result decay(InventorySnapshot baseline,long seed,double chance,double loss) {
        return decay(baseline,seed,chance,loss,List.of());
    }
    public Result decay(InventorySnapshot baseline,long seed,double chance,double loss,List<ItemStack> exempt) {
        return decayCopy(roots,baseline,seed,chance,loss,exempt,-1,null);
    }
    // Compare the same groups and apply the same rounding in the read-only manifest and on return.
    private long added(StackKey key,Group group) {
        Group previous=groups.get(key);
        return Math.max(0L,group.total-(previous==null?0L:previous.total));
    }
    private static long lost(long added,double loss) {
        return added-(long)Math.floor(added*(1-loss));
    }
    // ExpeditionService validates the offhand before providing a main-hand slot.
    // Only a declaration authorizes payment from inventory or a readable local bag.
    private ItemStack payment(int sealedSlot,boolean declared) {
        if(sealedSlot>=0&&roots.size()>Inventory.SLOT_OFFHAND&&!roots.get(Inventory.SLOT_OFFHAND).isEmpty())
            return roots.get(Inventory.SLOT_OFFHAND);
        if(!declared)return ItemStack.EMPTY;
        return looseSeal.isEmpty()?packedSeal:looseSeal;
    }
    boolean hasSeal(int sealedSlot){return !payment(sealedSlot,true).isEmpty();}
    private Group held(int sealedSlot) {
        if(payment(sealedSlot,false).isEmpty())return null;
        ItemStack main=roots.get(sealedSlot);
        if(main.isEmpty()||!main.isStackable())return null;
        Group group=groups.get(new StackKey(main));
        return group!=null&&group.stacks.contains(main)?group:null;
    }
    // A missing or invalid declaration must not silently switch to the current hand.
    private Group selected(int sealedSlot,ItemStack declared) {
        if(declared==null)return held(sealedSlot);
        return declared.isEmpty()||!hasSeal(sealedSlot)?null:groups.get(new StackKey(declared));
    }
    ItemStack candidate(InventorySnapshot baseline,int sealedSlot) {
        Group group=held(sealedSlot);
        if(group==null)return ItemStack.EMPTY;
        ItemStack main=roots.get(sealedSlot);
        return baseline.added(new StackKey(main),group)>0?main.copyWithCount(1):ItemStack.EMPTY;
    }
    List<ExpeditionService.Row> manifest(InventorySnapshot baseline,UniverseOptions options,int sealedSlot,ItemStack declared) {
        Group selected=selected(sealedSlot,declared);
        List<ExpeditionService.Row> rows=new ArrayList<>();
        for(var entry:groups.entrySet()) {
            long added=baseline.added(entry.getKey(),entry.getValue());
            if(added==0)continue;
            long loss=options.decayChance()==0?0:lost(added,options.decayLoss());
            rows.add(new ExpeditionService.Row(entry.getKey().sample(),added,loss,entry.getValue()==selected));
        }
        // Stable order keeps equal risks in slot order, even across adjacent pages.
        rows.sort(java.util.Comparator.comparing(row->row.loss()<row.added()));
        return rows;
    }
    /** ExpeditionRecord supplies live roots. Only this fresh, detached capture may be edited.
     * Public snapshots above remain reusable for retries and comparisons. */
    static Result decayCopy(List<ItemStack> current,InventorySnapshot baseline,long seed,double chance,double loss,
                             List<ItemStack> exempt,int sealedSlot,ItemStack declared) {
        if(!UniverseOptions.probability(chance)||!UniverseOptions.probability(loss))
            throw new IllegalArgumentException("Invalid decay probability");
        InventorySnapshot output=capture(current);
        Group selected=output.selected(sealedSlot,declared);
        Component saved=null;
        List<Receipt> receipts=new ArrayList<>();
        List<ItemStack> processed=new ArrayList<>();
        Set<ItemStack> protectedItems=exemptionIndex(exempt);
        for(var entry:output.groups.entrySet()) {
            ItemStack sample=entry.getKey().sample();
            Group group=entry.getValue();
            long added=baseline.added(entry.getKey(),group);
            if(added==0||protectedItems.contains(sample))continue;
            processed.add(sample.copy());
            CompoundTag signature=sample.save(new CompoundTag());
            long salt=signature.hashCode();
            if(new Random(mix(seed^salt)).nextDouble()>=chance)continue;
            long removed=lost(added,loss);
            // The draw still counts for this pair, even when the seal cancels the entire loss.
            // Commit payment on the detached copy only. An invalid nested write discards both changes.
            if(group==selected&&removed>0) {
                output.payment(sealedSlot,declared!=null).shrink(1);
                saved=sample.getDisplayName();
                removed--;
            }
            long remaining=removed;
            for(int index=group.stacks.size()-1;index>=0&&remaining>0;index--) {
                ItemStack stack=group.stacks.get(index);int take=(int)Math.min(remaining,stack.getCount());
                stack.shrink(take);remaining-=take;
            }
            if(removed>0)receipts.add(new Receipt(sample.getDisplayName(),removed));
        }
        for(var box:output.boxes)box.write();
        return new Result(output.roots,receipts,processed,saved);
    }
    private static Set<ItemStack> exemptionIndex(List<ItemStack> exempt) {
        if(exempt.isEmpty())return Set.of();
        var index=ItemStackLinkedSet.createTypeAndTagSet();
        index.addAll(exempt);
        return index;
    }
    private static long mix(long value) {
        value=(value^(value>>>30))*0xbf58476d1ce4e5b9L;
        value=(value^(value>>>27))*0x94d049bb133111ebL;return value^(value>>>31);
    }
}
