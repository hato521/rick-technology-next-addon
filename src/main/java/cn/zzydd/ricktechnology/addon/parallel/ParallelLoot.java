/** 联动入口：ParallelLootPolicy、MirrorInventories、NaturalContainerLoot；以源物品副本计算结果，调用者提交后标记完成。 */
package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import cn.zzydd.ricktechnology.addon.inventory.LocalInventories;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.random.RandomGenerator;

/** Side-effect-free container result, shared by mirrored Items and first natural loot fills. */
public final class ParallelLoot {
    private ParallelLoot(){}
    public record Result(List<ItemStack> items,boolean rewardAdded){
        public Result{items=List.copyOf(items);}
    }
    public static Result reduce(List<ItemStack> source,UniverseOptions options,boolean base,
            RandomGenerator random,boolean allowReward,Supplier<ItemStack> rewardFactory){
        return reduce(source,options,base,random,allowReward,rewardFactory,null);
    }
    // Only MirrorInventories can attach a stock budget. Ordinary and lazy natural fills
    // keep the same reducer, even when the original provenance fallback calls them a base.
    static Result reduce(List<ItemStack> source,UniverseOptions options,boolean base,
            RandomGenerator random,boolean allowReward,Supplier<ItemStack> rewardFactory,MirrorStock stock){
        return reduce(parse(source,0,new int[]{LocalInventories.MAX_ITEMS}),options,base,random,allowReward,rewardFactory,stock);
    }
    private static Result reduce(Inventory inventory,UniverseOptions options,boolean base,
            RandomGenerator random,boolean allowReward,Supplier<ItemStack> rewardFactory,MirrorStock stock){
        List<ItemStack> source=inventory.stacks();
        var result=new ArrayList<ItemStack>(source.size());
        for(int i=0;i<source.size();i++)result.add(ItemStack.EMPTY);
        var policy=ParallelLootPolicy.forContainer(options,base);
        if(policy.presenceChance()==1.0||random.nextDouble()<policy.presenceChance()){
            Map<Item,Long> totals=new LinkedHashMap<>();
            Map<Item,Integer> shells=new LinkedHashMap<>();
            for(int slot=0;slot<source.size();slot++){
                ItemStack stack=source.get(slot);
                if(!stack.isEmpty()&&!inventory.boxes().containsKey(slot))totals.merge(stack.getItem(),(long)stack.getCount(),Math::addExact);
            }
            // Normal player retention has no natural cap. Keep long totals even if the
            // later mirror-only policy will limit a particular material.
            long cap=base?Long.MAX_VALUE:policy.itemCap();
            totals.replaceAll((item,total)->Math.min(cap,round(total*policy.quantityRetention(),random)));
            for(int slot=0;slot<source.size();slot++){
                ItemStack stack=source.get(slot);if(stack.isEmpty())continue;
                Inventory box=inventory.boxes().get(slot);
                if(box!=null){
                    int used=shells.getOrDefault(stack.getItem(),0);
                    if(used>=policy.itemCap())continue;
                    shells.put(stack.getItem(),used+1);
                    if(stock!=null&&stock.keep(stack.getItem(),1)==0)continue;
                    var inner=reduce(box,options,base,random,allowReward,rewardFactory,stock);
                    var edit=inventory.edits().get(slot);int offset=0;
                    for(var view:edit.views()) {
                        for(int index=0;index<view.items().size();index++)
                            view.items().set(index,inner.items().get(offset++));
                    }
                    edit.write();result.set(slot,edit.stack());continue;
                }
                int count=(int)Math.min(stack.getCount(),totals.get(stack.getItem()));
                if(count==0)continue;
                // Spend the ordinary roll first, in original slot order. Descend into a box
                // at its own slot so siblings and ancestors cannot each claim a fresh quota.
                totals.put(stack.getItem(),totals.get(stack.getItem())-count);
                if(stock!=null)count=stock.keep(stack.getItem(),count);
                if(count>0)result.set(slot,stack.copyWithCount(count));
            }
        }
        // This inventory's independent roll only sees the remaining empty slots. A generated
        // gun or module must never be mistaken for copied stock by a later parent pass.
        boolean reward=false;
        if(allowReward&&random.nextDouble()<options.greenGunChance()){
            for(int slot=0;slot<result.size();slot++)if(result.get(slot).isEmpty()){
                result.set(slot,rewardFactory.get());reward=!result.get(slot).isEmpty();break;
            }
        }
        return new Result(result,reward);
    }
    private record Inventory(List<ItemStack> stacks,Map<Integer,Inventory> boxes,Map<Integer,LocalInventories.Edit> edits){}
    /** Preflight all nested inventories before any removal, including a failed outer survival roll. */
    private static Inventory parse(List<ItemStack> source,int depth,int[] budget){
        if(depth>LocalInventories.MAX_DEPTH||source.size()>budget[0])throw new IncompleteInventoryException("Nested container budget exceeded");
        budget[0]-=source.size();Map<Integer,Inventory> boxes=new LinkedHashMap<>();
        Map<Integer,LocalInventories.Edit> edits=new LinkedHashMap<>();
        for(int slot=0;slot<source.size();slot++){
            ItemStack stack=source.get(slot);
            if(stack.isEmpty())continue;
            try {
                var edit=LocalInventories.item(stack.copy());if(edit==null)continue;
                var inside=new ArrayList<ItemStack>();
                for(var view:edit.views())inside.addAll(view.items());
                boxes.put(slot,parse(inside,depth+1,budget));edits.put(slot,edit);
            } catch(IllegalArgumentException unsupported) {
                throw new IncompleteInventoryException(unsupported.getMessage());
            }
        }
        return new Inventory(source,boxes,edits);
    }
    public static final class IncompleteInventoryException extends IllegalArgumentException {
        public IncompleteInventoryException(String message){super(message);}
    }
    private static long round(double quantity,RandomGenerator random){
        long floor=(long)Math.floor(quantity);double fraction=quantity-floor;
        return floor+(fraction>0&&random.nextDouble()<fraction?1:0);
    }
}
