package cn.zzydd.ricktechnology.addon.parallel.nether;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLLoadCompleteEvent;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Linked: ParallelRuinLoot's existing generic-book entry, ParallelStructures.register.
 * Registry work runs after mod registration, never per box. Treasure/curse/tradeable
 * do not override discoverability, the Forge book veto, or the legal level-I range. */
public final class RuinEnchantmentBooks {
    private static volatile List<Enchantment> pool;
    private RuinEnchantmentBooks() {}
    public static void register(IEventBus bus) {
        bus.addListener((FMLLoadCompleteEvent event)->event.enqueueWork(RuinEnchantmentBooks::rebuild));
    }
    public static void rebuild() {
        // Forge adds this public method to Enchantment itself (not IForgeEnchantment).
        // The project's vanilla-derived compile fixture omits that added method. Reflect
        // exactly once here; absence/failure is an error, NEVER permission to bypass it.
        final Method allowed;
        try { allowed=Enchantment.class.getMethod("isAllowedOnBooks"); }
        catch(NoSuchMethodException missing) { throw new IllegalStateException("Forge Enchantment.isAllowedOnBooks is required",missing); }
        var registered=new LinkedHashMap<ResourceLocation,Enchantment>();
        for(var enchantment:BuiltInRegistries.ENCHANTMENT)
            registered.put(BuiltInRegistries.ENCHANTMENT.getKey(enchantment),enchantment);
        pool=candidates(registered,enchantment->{
            try { return (boolean)allowed.invoke(enchantment); }
            catch(IllegalAccessException|InvocationTargetException failure) {
                throw new IllegalStateException("Cannot check Forge book restriction: "+BuiltInRegistries.ENCHANTMENT.getKey(enchantment),failure);
            }
        });
        Diagnostics.info("PARALLEL_RUIN_BOOK_POOL","candidates",pool.size());
    }
    /** Pure eligibility seam also used by the mod-enchantment restriction regression. */
    public static List<Enchantment> candidates(Map<ResourceLocation,Enchantment> registered,Predicate<Enchantment> allowed) {
        return registered.entrySet().stream().sorted(Comparator.comparing(e->e.getKey().toString()))
            .filter(e->e.getValue().isDiscoverable()&&allowed.test(e.getValue())
                &&e.getValue().getMinLevel()<=1&&e.getValue().getMaxLevel()>=1)
            .map(Map.Entry::getValue).toList();
    }
    public static List<Enchantment> pool() {
        var result=pool;
        if(result==null)throw new IllegalStateException("Ruin book registry pool not initialized after registration");
        return result;
    }
    public static ItemStack draw(RandomSource random) {
        var candidates=pool();
        return EnchantedBookItem.createForEnchantment(new EnchantmentInstance(candidates.get(random.nextInt(candidates.size())),1));
    }
}
