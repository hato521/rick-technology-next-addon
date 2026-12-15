package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.common.Mod;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.Supplier;

/** Evidence belongs to a physical container, never a whole chunk. Only actual deposit actions
 * inspect bounded, known vanilla inventories; private mod storage is not decoded or scanned.
 * A read/open/withdrawal cannot promote NATURAL to PLAYER. No legacy-source inference. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID)
public final class ContainerProvenance {
    public static final String KEY="rick_technology_addon:container_origin";
    private static final int MAX_OBSERVED_SLOTS=108;
    public enum Origin { UNKNOWN,NATURAL,PLAYER }
    private record Physical(Container container,int slot){}
    private record Observed(Container container,int slot,ItemStack reference,int beforeCount){}
    private ContainerProvenance(){}

    public static Origin decode(byte value){return value==1?Origin.NATURAL:value==2?Origin.PLAYER:Origin.UNKNOWN;}
    public static Origin origin(BlockEntity entity){
        return entity instanceof ContainerProvenanceAccess access?decode(access.rtaddon$containerOrigin()):Origin.UNKNOWN;
    }
    public static Origin originContainer(Container container){
        if(container instanceof BlockEntity entity)return origin(entity);
        if(container instanceof MinecartChest cart&&cart.getType()==EntityType.CHEST_MINECART)return decode(EntityIdentity.data(cart).getByte(KEY));
        return Origin.UNKNOWN;
    }
    public static boolean base(BlockEntity entity,boolean fallback){return base(origin(entity),fallback);}
    public static boolean baseContainer(Container container,boolean fallback){return base(originContainer(container),fallback);}
    public static boolean base(CompoundTag saved,boolean fallback){return base(decode(saved.getByte(KEY)),fallback);}
    public static boolean base(Origin origin,boolean fallback){return origin==Origin.PLAYER||origin==Origin.UNKNOWN&&fallback;}
    public static void natural(BlockEntity entity){mark(entity,Origin.NATURAL);}
    public static void player(BlockEntity entity){mark(entity,Origin.PLAYER);}
    public static void naturalContainer(Container container){
        if(container instanceof BlockEntity entity)natural(entity);
        else if(container instanceof MinecartChest cart&&cart.getType()==EntityType.CHEST_MINECART)markCart(cart,Origin.NATURAL);
    }
    public static void playerContainer(Container container){
        if(container instanceof BlockEntity entity)player(entity);
        else if(container instanceof MinecartChest cart&&cart.getType()==EntityType.CHEST_MINECART)markCart(cart,Origin.PLAYER);
    }
    private static void mark(BlockEntity entity,Origin wanted){
        if(!(entity instanceof ContainerProvenanceAccess access))return;
        Origin previous=origin(entity);
        if(previous==Origin.PLAYER||previous==wanted)return;
        access.rtaddon$containerOrigin((byte)wanted.ordinal());
        if(entity.getLevel() instanceof ServerLevel level&&level.getServer().isSameThread()){
            // setChanged() asks Level for the chunk and can recurse into an unpublished FULL.
            // Mark a ready local chunk only; generation/loading already owns its unsaved data.
            var chunk=level.getChunkSource().getChunkNow(entity.getBlockPos().getX()>>4,entity.getBlockPos().getZ()>>4);
            if(chunk!=null)chunk.setUnsaved(true);
            Diagnostics.debug("CONTAINER_ORIGIN","dimension",level.dimension().location(),"position",entity.getBlockPos(),"origin",wanted);
        }
    }
    private static void markCart(MinecartChest cart,Origin wanted){
        Origin previous=originContainer(cart);
        if(previous==Origin.PLAYER||previous==wanted)return;
        EntityIdentity.data(cart).putByte(KEY,(byte)wanted.ordinal());
        Diagnostics.debug("CONTAINER_ORIGIN","entity",cart.getUUID(),"origin",wanted);
    }
    /** Real placement is stronger evidence than BlockEntityTag carried by the item. */
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void placed(BlockEvent.EntityPlaceEvent event){
        if(event.getEntity() instanceof ServerPlayer&&event.getLevel() instanceof ServerLevel level){
            var entity=level.getBlockEntity(event.getPos());if(entity!=null)player(entity);
        }
    }
    public static void placedCart(Entity entity){if(entity instanceof MinecartChest cart&&cart.getType()==EntityType.CHEST_MINECART)markCart(cart,Origin.PLAYER);}
    private static boolean observable(Container container){
        if(originContainer(container)==Origin.PLAYER)return false;
        if(container instanceof BlockEntity entity)return entity.getLevel() instanceof ServerLevel level
            &&level.getServer().isSameThread()&&BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(entity.getType()).getNamespace().equals("minecraft")
            &&BuiltInRegistries.BLOCK.getKey(entity.getBlockState().getBlock()).getNamespace().equals("minecraft");
        return container instanceof MinecartChest cart&&cart.getType()==EntityType.CHEST_MINECART
            &&cart.level() instanceof ServerLevel level&&level.getServer().isSameThread();
    }
    private static Physical physical(Container logical,int slot){
        for(int depth=0;depth<3&&logical instanceof ContainerParts parts;depth++){
            Container first=parts.rtaddon$firstContainer();
            if(slot<first.getContainerSize())logical=first;
            else{slot-=first.getContainerSize();logical=parts.rtaddon$secondContainer();}
        }
        return observable(logical)&&slot>=0&&slot<logical.getContainerSize()?new Physical(logical,slot):null;
    }
    private static void capture(List<Observed> result,IdentityHashMap<Container,BitSet> seen,Container logical,int slot){
        if(result.size()>=MAX_OBSERVED_SLOTS)return;
        Physical physical=physical(logical,slot);if(physical==null)return;
        BitSet indices=seen.computeIfAbsent(physical.container(),ignored->new BitSet());
        if(indices.get(physical.slot()))return;
        indices.set(physical.slot());ItemStack current=physical.container().getItem(physical.slot());
        result.add(new Observed(physical.container(),physical.slot(),current,current.getCount()));
    }
    private static List<Observed> snapshot(Container container){
        if(!(container instanceof ContainerParts)&&!observable(container))return List.of();
        var result=new ArrayList<Observed>();var seen=new IdentityHashMap<Container,BitSet>();
        for(int slot=0;slot<Math.min(MAX_OBSERVED_SLOTS,container.getContainerSize());slot++)capture(result,seen,container,slot);
        return result;
    }
    private static void finish(List<Observed> observed){
        for(var entry:observed){
            if(originContainer(entry.container())==Origin.PLAYER)continue;
            ItemStack after=entry.container().getItem(entry.slot());
            if(deposited(entry.reference(),entry.beforeCount(),after))playerContainer(entry.container());
        }
    }
    /** Count growth includes in-place native merge, where no Container.setItem call occurs. */
    public static boolean deposited(ItemStack original,int beforeCount,ItemStack after){
        // A hotbar swap may deposit an identical or smaller stack. Conversely, changing
        // tags on the same resident object without adding any item is not a deposit.
        return !after.isEmpty()&&(after!=original||after.getCount()>beforeCount);
    }
    public static void observeMenu(AbstractContainerMenu menu,Runnable original){
        var observed=new ArrayList<Observed>();var seen=new IdentityHashMap<Container,BitSet>();
        for(var slot:menu.slots)capture(observed,seen,slot.container,slot.getContainerSlot());
        original.run();finish(observed);
    }
    public static <T> T observeTransfer(Container destination,Supplier<T> original){
        List<Observed> observed=snapshot(destination);T result=original.get();finish(observed);return result;
    }
    public static <T> T observeSlot(Container destination,int slot,boolean simulate,Supplier<T> original){
        if(simulate)return original.get();
        var observed=new ArrayList<Observed>(1);
        capture(observed,new IdentityHashMap<>(),destination,slot);
        T result=original.get();finish(observed);return result;
    }
}
