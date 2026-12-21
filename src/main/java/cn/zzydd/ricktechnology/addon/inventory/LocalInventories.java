package cn.zzydd.ricktechnology.addon.inventory;

import net.minecraft.nbt.*;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.ICapabilitySerializable;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Linked: MirrorInventories, InventorySnapshot, ParallelLoot and CarriedContainers.
 * Reads only serialized local Items, never a block entity capability or a remote inventory.
 * Recognized formats: vanilla indexed Items, bundle Items and standard Size/Items handlers.
 */
public final class LocalInventories {
    public static final int MAX_ITEMS=4096,MAX_DEPTH=8;
    private static final Set<String> STACK_KEYS=Set.of("id","Count","BigCount","tag","ForgeCaps","Slot");
    private static final Pattern COLORED_SHULKER=Pattern.compile("minecraft:[a-z_]+_shulker_box");
    private LocalInventories() {}

    // BiggerStacks keeps a saturated byte for vanilla and writes the real count separately.
    // Older saves can use an int Count. Only trust formats the installed ItemStack can read.
    private static int encodedCount(CompoundTag entry) {
        if(entry.contains("BigCount")) {
            if(!entry.contains("BigCount",Tag.TAG_INT)||entry.getInt("BigCount")<=Byte.MAX_VALUE
                    ||!entry.contains("Count",Tag.TAG_BYTE)||entry.getByte("Count")!=Byte.MAX_VALUE)
                throw new IllegalArgumentException("Inconsistent BigCount for "+entry.getString("id"));
            return entry.getInt("BigCount");
        }
        if(!entry.contains("Count",Tag.TAG_BYTE)&&!entry.contains("Count",Tag.TAG_INT))
            throw new IllegalArgumentException("Unsupported Count type for "+entry.getString("id"));
        return entry.getInt("Count");
    }

    /** Also used for the expedition's top-level baseline, which may outlive an optional mod. */
    public static ItemStack readStack(CompoundTag entry) {
        int count=encodedCount(entry);
        ItemStack item=ItemStack.of(entry.copy());
        if(item.getCount()!=count||item.isEmpty()&&!entry.getString("id").equals("minecraft:air"))
            throw new IllegalArgumentException("Unreadable stack "+entry.getString("id")+" expected="+count+" decoded="+item.getCount());
        return item;
    }

    public static CompoundTag saveStack(ItemStack item) {
        // A new tag is essential when a reduction crosses 128 -> 127: a stale BigCount wins on load.
        CompoundTag entry=item.save(new CompoundTag());
        int count=item.getCount();
        if(encodedCount(entry)!=count||count>Byte.MAX_VALUE&&ItemStack.of(entry.copy()).getCount()!=count)
            throw new IllegalArgumentException("Cannot persist stack "+entry.getString("id")+" count="+count);
        return entry;
    }
    /** Structural notifications without reading item slots: observe inventory-node/list replacements,
     * not a recursive NBT equality/hash calculation every tick. Handler-only storage has its own hook. */
    public static final class Token {
        private record Node(CompoundTag parent,String key,Tag value,int size) {
            boolean changed() {
                Tag now=parent.get(key);
                return now!=value||(now instanceof CompoundTag compound?compound.getAllKeys().size():
                    now instanceof ListTag list?list.size():0)!=size;
            }
        }
        private final CompoundTag root;
        private final int keys;
        private final List<Node> nodes=new ArrayList<>();
        public Token(ItemStack stack) {this(stack,true);}
        private Token(ItemStack stack,boolean deep) {
            root=stack.getTag();keys=root==null?0:root.getAllKeys().size();
            if(deep&&root!=null)capture(root,0,new int[]{MAX_ITEMS});
        }
        public static Token shallow(ItemStack stack) {return new Token(stack,false);}
        private void capture(CompoundTag data,int depth,int[] budget) {
            if(depth>MAX_DEPTH||--budget[0]<0)throw new IllegalArgumentException("Local structure budget exceeded");
            for(String key:data.getAllKeys()) {
                Tag value=data.get(key);
                if(value instanceof CompoundTag compound) {
                    nodes.add(new Node(data,key,value,compound.getAllKeys().size()));capture(compound,depth+1,budget);
                } else if(value instanceof ListTag list)nodes.add(new Node(data,key,value,list.size()));
            }
        }
        public boolean changed(ItemStack stack) {
            if(stack.getTag()!=root||(root!=null&&root.getAllKeys().size()!=keys))return true;
            for(Node node:nodes)if(node.changed())return true;
            return false;
        }
    }

    public static final class View {
        private final CompoundTag data;
        private final boolean indexed,wideSlot,dense;
        private final List<CompoundTag> entries;
        private final List<ItemStack> original,items;
        private View(CompoundTag data,int size,boolean indexed,boolean wideSlot) {
            if(size<0||size>MAX_ITEMS)throw new IllegalArgumentException("Local inventory size exceeds budget");
            this.data=data;this.indexed=indexed;this.wideSlot=wideSlot;
            items=new ArrayList<>(Collections.nCopies(size,ItemStack.EMPTY));
            entries=new ArrayList<>(Collections.nCopies(size,null));
            boolean contiguous=wideSlot;
            if(data.contains("LootTable"))throw new IllegalArgumentException("Unresolved local loot table");
            if(data.contains("Items")) {
                if(!(data.get("Items") instanceof ListTag list)||(!list.isEmpty()&&list.getElementType()!=Tag.TAG_COMPOUND)
                        ||list.size()>MAX_ITEMS)throw new IllegalArgumentException("Unreadable local Items");
                for(int i=0;i<list.size();i++) {
                    CompoundTag entry=list.getCompound(i);
                    int slot=indexed?(wideSlot?entry.getInt("Slot"):entry.getByte("Slot")&255):i;
                    if(indexed&&!entry.contains("Slot",wideSlot?Tag.TAG_INT:Tag.TAG_BYTE)
                            ||slot<0||slot>=size||entries.get(slot)!=null)
                        throw new IllegalArgumentException("Unresolved or duplicate local item slot "+slot);
                    contiguous &= slot==i;
                    for(String key:entry.getAllKeys())
                        if(!STACK_KEYS.contains(key))
                            throw new IllegalArgumentException("Unsupported local item encoding: slot="+slot+" item="+entry.getString("id")+" key="+key);
                    try {items.set(slot,readStack(entry));}
                    catch(IllegalArgumentException invalid) {
                        throw new IllegalArgumentException("slot="+slot+" "+invalid.getMessage(),invalid);
                    }
                    entries.set(slot,entry);
                }
            }
            // Traveler's Backpack updates its list by index. Removing even one empty row
            // would send a subsequent write to the wrong slot or beyond the end of the list.
            dense=contiguous&&!entries.contains(null);
            original=items.stream().map(ItemStack::copy).toList();
        }
        public List<ItemStack> items() {return items;}
        public void write(List<ItemStack> changed) {
            if(changed.size()!=items.size())throw new IllegalArgumentException("Local slot count changed");
            boolean different=false;
            for(int i=0;i<changed.size();i++)if(!ItemStack.matches(original.get(i),changed.get(i))){different=true;break;}
            if(!different)return;
            ListTag list=new ListTag();
            for(int i=0;i<changed.size();i++) {
                ItemStack stack=changed.get(i);
                if(!dense&&stack.isEmpty())continue;
                if(entries.get(i)!=null&&ItemStack.matches(original.get(i),stack)) {
                    list.add(entries.get(i).copy());
                    continue;
                }
                CompoundTag entry=saveStack(stack.isEmpty()?ItemStack.EMPTY:stack);
                if(indexed) {
                    if(wideSlot)entry.putInt("Slot",i);else entry.putByte("Slot",(byte)i);
                }
                list.add(entry);
            }
            data.put("Items",list);
        }
        public void write() {write(items);}
    }

    /** A detached encoding; write only after all nested calculations have succeeded. */
    public static final class Edit {
        private final ItemStack stack;
        private final CompoundTag before,encoded;
        private final List<View> views;
        private final List<List<String>> paths;
        private CompoundTag guard;
        private Edit(ItemStack stack,CompoundTag encoded,List<View> views) {
            this.stack=stack;this.encoded=encoded;before=encoded.copy();this.views=List.copyOf(views);
            guard=before;paths=new ArrayList<>();
            for(View view:views) {
                var path=findPath(encoded,view.data,0);
                if(path==null)throw new IllegalArgumentException("Local inventory is not part of its saved item");
                paths.add(path);
            }
        }
        public List<View> views() {return views;}
        public ItemStack stack() {return stack;}
        public void write() {
            for(View view:views)view.write();
            if(before.equals(encoded))return;
            restore(stack,encoded);
        }
        /** Other mods may update unrelated item metadata while its inventory stays unchanged.
         * Guard only the owned local inventory, then merge Items into the latest saved copy. */
        public void rebase(CompoundTag current) {guard=current;}
        public boolean matches(CompoundTag current) {
            if(!guard.getString("id").equals(current.getString("id"))
                    ||!Objects.equals(guard.get("Count"),current.get("Count"))
                    ||!Objects.equals(guard.get("BigCount"),current.get("BigCount")))return false;
            for(var path:paths) {
                CompoundTag expected=at(guard,path,false),actual=at(current,path,false);
                if(actual!=null&&actual.contains("LootTable"))return false;
                if(!Objects.equals(expected==null?null:expected.get("Items"),actual==null?null:actual.get("Items"))
                    ||!Objects.equals(expected==null?null:expected.get("Size"),actual==null?null:actual.get("Size")))return false;
            }
            return true;
        }
        public CompoundTag merge(CompoundTag latest,CompoundTag updated) {
            if(!matches(latest))throw new IllegalArgumentException("Local inventory changed before commit");
            CompoundTag result=latest.copy();
            for(var path:paths) {
                CompoundTag replacement=at(updated,path,false),current=at(result,path,false);
                Tag items=replacement==null?null:replacement.get("Items");
                if(Objects.equals(items,current==null?null:current.get("Items")))continue;
                CompoundTag target=at(result,path,true);
                if(items==null)target.remove("Items");else target.put("Items",items.copy());
            }
            return result;
        }
    }
    private static List<String> findPath(CompoundTag root,CompoundTag wanted,int depth) {
        if(root==wanted)return List.of();
        if(depth>MAX_DEPTH)return null;
        for(String key:root.getAllKeys())if(root.get(key) instanceof CompoundTag child) {
            var suffix=findPath(child,wanted,depth+1);
            if(suffix!=null){var path=new ArrayList<String>();path.add(key);path.addAll(suffix);return List.copyOf(path);}
        }
        return null;
    }
    private static CompoundTag at(CompoundTag root,List<String> path,boolean create) {
        CompoundTag current=root;
        for(String key:path) {
            if(current.get(key) instanceof CompoundTag child)current=child;
            else {
                if(!create)return null;
                CompoundTag child=new CompoundTag();current.put(key,child);current=child;
            }
        }
        return current;
    }

    public static boolean remote(ItemStack stack) {
        return stack.is(net.minecraft.world.item.Items.ENDER_CHEST);
    }
    public static Edit item(ItemStack stack) {
        if(stack.isEmpty()||remote(stack))return null;
        CompoundTag encoded=stack.save(new CompoundTag());List<View> views=new ArrayList<>();
        try {scanItem(encoded,views,0,new int[]{MAX_ITEMS});}
        catch(IllegalArgumentException invalid) {
            throw new IllegalArgumentException("container="+encoded.getString("id")+" "+invalid.getMessage(),invalid);
        }
        if(views.isEmpty())return null;
        if(stack.getCount()!=1)throw new IllegalArgumentException("Stacked portable inventories are ambiguous");
        return new Edit(stack,encoded,views);
    }
    /** For an identified vanilla chest, barrel or shulker, only the physical Items list
     * belongs to this inventory. Mod metadata can contain unrelated templates or remote
     * state with the same keys. Keep the old sparse slot extent for the reward roll. */
    public static List<View> vanillaBox(CompoundTag data) {
        if(!data.contains("Items")||data.contains("Size"))return List.of();
        var view=indexed(data,0,false);
        if(view.items().size()>27)throw new IllegalArgumentException("Invalid local box slot");
        return List.of(view);
    }
    public static List<View> block(CompoundTag data,boolean standardRoot) {
        List<View> views=new ArrayList<>();int[] budget={MAX_ITEMS};
        if(standardRoot&&data.contains("Items")&&!data.contains("Size"))
            add(views,indexed(data,0,false),budget);
        scan(data,views,0,budget);
        return views;
    }
    private static void add(List<View> views,View view,int[] budget) {
        budget[0]-=Math.max(1,view.items.size());
        if(budget[0]<0)throw new IllegalArgumentException("Local inventory item budget exceeded");
        views.add(view);
    }
    private static View indexed(CompoundTag data,int fixedSize,boolean wideSlot) {
        int size=fixedSize;
        if(size==0) {
            size=1;
            if(data.get("Items") instanceof ListTag list)for(int i=0;i<list.size();i++) {
                var entry=list.getCompound(i);
                int slot=wideSlot?entry.getInt("Slot"):entry.getByte("Slot")&255;
                size=Math.max(size,slot+1);
            }
        }
        return new View(data,size,true,wideSlot);
    }
    private static void scanItem(CompoundTag encoded,List<View> views,int depth,int[] budget) {
        String id=encoded.getString("id");
        if(id.equals("minecraft:ender_chest"))return;
        // Most visited stacks are ordinary items. Avoid compiling or running a pattern per slot
        // without extending the vanilla storage rules to another mod's similarly named item.
        if(id.equals("minecraft:shulker_box") || (id.endsWith("_shulker_box") && COLORED_SHULKER.matcher(id).matches())) {
            if(encoded.contains("tag")&&!encoded.contains("tag",Tag.TAG_COMPOUND))
                throw new IllegalArgumentException("Unreadable portable item tag");
            CompoundTag tag=encoded.getCompound("tag");
            if(tag.contains("BlockEntityTag")&&!tag.contains("BlockEntityTag",Tag.TAG_COMPOUND))
                throw new IllegalArgumentException("Unreadable shulker block entity tag");
            CompoundTag contents=tag.getCompound("BlockEntityTag");
            add(views,indexed(contents,27,false),budget);
            // Keep an empty shell's original NBT unchanged until an actual edit is committed.
            if(!tag.contains("BlockEntityTag"))tag.put("BlockEntityTag",contents);
            if(!encoded.contains("tag"))encoded.put("tag",tag);
            return;
        }
        if(id.equals("minecraft:bundle")) {
            CompoundTag tag=encoded.getCompound("tag");
            if(tag.contains("Items")&&!(tag.get("Items") instanceof ListTag))
                throw new IllegalArgumentException("Unreadable bundle Items");
            int size=tag.getList("Items",Tag.TAG_COMPOUND).size();
            add(views,new View(tag,size,false,false),budget);
            if(!encoded.contains("tag"))encoded.put("tag",tag);
            return;
        }
        int start=views.size();
        scan(encoded,views,depth,budget);
        if(views.size()==start)return;
        var candidates=new ArrayList<>(views.subList(start,views.size()));
        views.subList(start,views.size()).clear();
        // A mod item needs an actual inventory capability agreeing with exactly one saved
        // local payload. An arbitrary Items tag, filter template or network pointer is not a bag.
        // This provider belongs to a detached ITEM copy, never to the unpublished block entity.
        // ItemStack.of retains its tag tree. Capability initialization may normalize that tree;
        // keep it separate from the serialized nodes which the edit's views will commit.
        ItemStack detached=ItemStack.of(encoded.copy());
        if(!((Object)detached instanceof ICapabilityProvider provider))return;
        var handler=provider.getCapability(ForgeCapabilities.ITEM_HANDLER).orElse(null);
        if(handler==null||handler.getSlots()>MAX_ITEMS)return;
        View matched=null;
        for(View candidate:candidates) {
            if(candidate.items().size()!=handler.getSlots())continue;
            boolean equal=true;
            for(int slot=0;slot<handler.getSlots();slot++)
                if(!candidate.items().get(slot).save(new CompoundTag())
                        .equals(handler.getStackInSlot(slot).save(new CompoundTag()))){equal=false;break;}
            if(equal) {if(matched!=null)return;matched=candidate;}
        }
        if(matched!=null)views.add(matched);
    }
    private static void scan(CompoundTag data,List<View> views,int depth,int[] budget) {
        if(depth>MAX_DEPTH||--budget[0]<0)throw new IllegalArgumentException("Local inventory traversal budget exceeded");
        if(data.contains("Size",Tag.TAG_INT)&&data.contains("Items")) {
            add(views,new View(data,data.getInt("Size"),true,true),budget);return;
        }
        // Lists are item payloads or opaque mod state. The caller recurses supported contents
        // once; blindly descending lists here would double-process portable inventories.
        for(String key:data.getAllKeys())if(data.get(key) instanceof CompoundTag child) {
            if(child.contains("id",Tag.TAG_STRING)&&(child.contains("Count",Tag.TAG_BYTE)||child.contains("Count",Tag.TAG_INT)))
                scanItem(child,views,depth+1,budget);
            else scan(child,views,depth+1,budget);
        }
    }
    @SuppressWarnings("unchecked")
    public static void restore(ItemStack stack,CompoundTag encoded) {
        if(encoded.contains("ForgeCaps")) {
            if(!((Object)stack instanceof ICapabilitySerializable<?> capabilities))
                throw new IllegalArgumentException("Forge inventory cannot be restored outside Forge");
            ((ICapabilitySerializable<CompoundTag>)capabilities).deserializeNBT(encoded.copy());
        } else stack.setTag(encoded.contains("tag")?encoded.getCompound("tag").copy():null);
    }
}
