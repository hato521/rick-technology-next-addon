package cn.zzydd.ricktechnology.addon.compat;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.IItemHandlerModifiable;
import java.lang.reflect.*;
import java.util.*;

/**
 * Linked: ExpeditionService and CarriedContainers. Optional public equipment APIs only.
 * These adapters expose genuinely worn roots; they never resolve an ender/network inventory.
 * No dependency or change to either external mod is included in the production addon.
 */
public final class CarriedEquipment {
    public interface Slot {
        ItemStack get();
        void set(ItemStack stack);
    }
    private record Curios(Method lookup,Method equipped) {}
    private record Backpack(Method wearing,Method capability,Method stack,Method update,Method sync,
                            Method wrapper,Method wornWrapper,Method load,Method wrapperStack,Class<?> menu,Method menuWrapper) {}
    private static final Curios CURIOS=curios();
    private static final Backpack BACKPACK=backpack();
    private static boolean reported;
    private CarriedEquipment() {}

    private static Curios curios() {
        try {
            Class<?> api=Class.forName("top.theillusivec4.curios.api.CuriosApi");
            Class<?> handler=Class.forName("top.theillusivec4.curios.api.type.capability.ICuriosItemHandler");
            return new Curios(api.getMethod("getCuriosInventory",LivingEntity.class),handler.getMethod("getEquippedCurios"));
        } catch(ClassNotFoundException absent) {return null;}
        catch(ReflectiveOperationException incompatible) {report(incompatible);return null;}
    }
    private static Backpack backpack() {
        try {
            Class<?> api=Class.forName("com.tiviacz.travelersbackpack.capability.CapabilityUtils");
            Class<?> attachment=Class.forName("com.tiviacz.travelersbackpack.capability.ITravelersBackpack");
            Class<?> wrapper=Class.forName("com.tiviacz.travelersbackpack.inventory.BackpackWrapper");
            Class<?> menu=Class.forName("com.tiviacz.travelersbackpack.inventory.menu.BackpackBaseMenu");
            return new Backpack(api.getMethod("getWearingBackpack",Player.class),api.getMethod("getCapability",Player.class),
                attachment.getMethod("getBackpack"),attachment.getMethod("updateBackpack",ItemStack.class),
                attachment.getMethod("synchronise"),attachment.getMethod("getWrapper"),api.getMethod("getBackpackWrapper",Player.class),
                wrapper.getMethod("loadHandlers"),
                wrapper.getMethod("getBackpackStack"),menu,menu.getMethod("getWrapper"));
        } catch(ClassNotFoundException absent) {return null;}
        catch(ReflectiveOperationException incompatible) {report(incompatible);return null;}
    }
    public static List<Slot> slots(ServerPlayer player) {
        List<Slot> slots=new ArrayList<>();
        try {
            if(CURIOS!=null) {
                Object attachment=((LazyOptional<?>)CURIOS.lookup().invoke(null,player)).orElse(null);
                if(attachment!=null) {
                    Object equipment=CURIOS.equipped().invoke(attachment);
                    if(!(equipment instanceof IItemHandlerModifiable handler)||handler.getSlots()>128)
                        throw new IllegalStateException("Unsupported Curios equipped inventory");
                    for(int i=0;i<handler.getSlots();i++) {
                        final int index=i;
                        slots.add(new Slot() {
                            public ItemStack get(){return handler.getStackInSlot(index);}
                            public void set(ItemStack stack){handler.setStackInSlot(index,stack);}
                        });
                    }
                }
            }
            if(BACKPACK!=null) {
                ItemStack worn=(ItemStack)BACKPACK.wearing().invoke(null,player);
                if(!worn.isEmpty()&&slots.stream().noneMatch(slot->slot.get()==worn)) {
                    Object attachment=((LazyOptional<?>)BACKPACK.capability().invoke(null,player)).orElse(null);
                    if(attachment==null||BACKPACK.stack().invoke(attachment)!=worn)
                        throw new IllegalStateException("Backpack root is not owned by the equipment attachment");
                    slots.add(new Slot() {
                        public ItemStack get(){return (ItemStack)call(BACKPACK.stack(),attachment);}
                        public void set(ItemStack stack){
                            call(BACKPACK.update(),attachment,stack);
                            Object wrapper=call(BACKPACK.wrapper(),attachment);if(wrapper!=null)call(BACKPACK.load(),wrapper);
                            call(BACKPACK.sync(),attachment);
                        }
                    });
                }
            }
            return List.copyOf(slots);
        } catch(ReflectiveOperationException failure) {throw new IllegalStateException("Cannot read carried equipment",failure);}
    }
    public static boolean contains(ServerPlayer player,ItemStack root) {
        return slots(player).stream().anyMatch(slot->slot.get()==root);
    }
    /** Commit notification, not a recurring tick. Refresh an open/worn wrapper after its own NBT changes. */
    public static void changed(ServerPlayer player,ItemStack root) {
        if(BACKPACK!=null) {
            if(call(BACKPACK.wearing(),null,player)==root) {
                Object wrapper=call(BACKPACK.wornWrapper(),null,player);
                if(wrapper!=null)call(BACKPACK.load(),wrapper);
            }
            Object attachment=((LazyOptional<?>)call(BACKPACK.capability(),null,player)).orElse(null);
            if(attachment!=null&&call(BACKPACK.stack(),attachment)==root) {
                Object wrapper=call(BACKPACK.wrapper(),attachment);
                if(wrapper!=null)call(BACKPACK.load(),wrapper);
                call(BACKPACK.sync(),attachment);
            }
            if(BACKPACK.menu().isInstance(player.containerMenu)) {
                Object wrapper=call(BACKPACK.menuWrapper(),player.containerMenu);
                if(wrapper!=null&&call(BACKPACK.wrapperStack(),wrapper)==root)call(BACKPACK.load(),wrapper);
            }
        }
        for(var slot:slots(player))if(slot.get()==root){slot.set(root);break;}
    }
    private static Object call(Method method,Object owner,Object... arguments) {
        try {return method.invoke(owner,arguments);}
        catch(ReflectiveOperationException failure){throw new IllegalStateException("Carried equipment API failed",failure);}
    }
    public static void report(Throwable failure) {
        if(!reported){reported=true;Diagnostics.error("CARRIED_EQUIPMENT_API_FAILED",failure);}
    }
}
