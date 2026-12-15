package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.parallel.nether.RuinEnchantmentBooks;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentCategory;
import net.minecraft.world.item.enchantment.Enchantments;
import java.util.LinkedHashMap;
import java.util.List;

/** Pure restriction/sort regression. Forge's actual added method and loaded registry
 * are separately asserted by NetherRuinRuntimeProbe, never faked by this fixture. */
public final class NetherRuinBooksTest {
    public static void main(String[] args){
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        var normal=new TestEnchant(true,false,false,1,4);
        var treasure=new TestEnchant(true,true,false,1,3);
        var curse=new TestEnchant(true,true,true,1,1);
        var hidden=new TestEnchant(false,false,false,1,1);
        var noBooks=new TestEnchant(true,false,false,1,2);
        var min2=new TestEnchant(true,false,false,2,3);
        var max0=new TestEnchant(true,false,false,0,0);
        var entries=new LinkedHashMap<ResourceLocation,Enchantment>();
        entries.put(new ResourceLocation("test:z_normal"),normal);
        entries.put(new ResourceLocation("test:b_treasure"),treasure);
        entries.put(new ResourceLocation("test:a_curse"),curse);
        entries.put(new ResourceLocation("test:c_hidden"),hidden);
        entries.put(new ResourceLocation("test:d_no_books"),noBooks);
        entries.put(new ResourceLocation("test:e_min_2"),min2);
        entries.put(new ResourceLocation("test:f_max_0"),max0);
        assert RuinEnchantmentBooks.candidates(entries,e->e!=noBooks).equals(List.of(curse,treasure,normal));
        var reversed=new LinkedHashMap<ResourceLocation,Enchantment>();
        var rows=new java.util.ArrayList<>(entries.entrySet());java.util.Collections.reverse(rows);
        rows.forEach(row->reversed.put(row.getKey(),row.getValue()));
        assert RuinEnchantmentBooks.candidates(reversed,e->e!=noBooks).equals(List.of(curse,treasure,normal));
        assert RuinEnchantmentBooks.candidates(java.util.Map.of(
            new ResourceLocation("minecraft:mending"),Enchantments.MENDING,
            new ResourceLocation("minecraft:binding_curse"),Enchantments.BINDING_CURSE),e->true).size()==2;
        for(var profile:ParallelRuinLootProfile.values()){
            long books=profile.rare().stream().filter(s->s.reward()==ParallelRuinLootProfile.Reward.ENCHANTED_BOOK).count();
            assert books==(profile.nether()||profile==ParallelRuinLootProfile.DERELICT_ARCHIVE?1:0):"No new weight on book-less old profiles";
        }
        System.out.println("PASS generic books: registered-ID order, discoverability, book veto, legal I, treasure/curse, mod entries, unchanged profile weights");
    }
    private static final class TestEnchant extends Enchantment {
        final boolean discoverable,treasure,curse;final int min,max;
        TestEnchant(boolean discoverable,boolean treasure,boolean curse,int min,int max){
            super(Rarity.COMMON,EnchantmentCategory.BREAKABLE,new EquipmentSlot[]{EquipmentSlot.MAINHAND});
            this.discoverable=discoverable;this.treasure=treasure;this.curse=curse;this.min=min;this.max=max;
        }
        @Override public boolean isDiscoverable(){return discoverable;}
        @Override public boolean isTreasureOnly(){return treasure;}
        @Override public boolean isCurse(){return curse;}
        @Override public boolean isTradeable(){return false;} // MUST NOT filter by villager eligibility
        @Override public int getMinLevel(){return min;}
        @Override public int getMaxLevel(){return max;}
    }
}
