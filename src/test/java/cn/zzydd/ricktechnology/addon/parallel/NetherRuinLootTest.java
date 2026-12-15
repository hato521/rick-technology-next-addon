package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import java.util.List;

/** Standalone deterministic checks; the separate Forge probe covers registered mod rewards. */
public final class NetherRuinLootTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion(); Bootstrap.bootStrap();
        var profiles = List.of(ParallelRuinLootProfile.NETHER_ARTILLERY, ParallelRuinLootProfile.NETHER_SUPPLY_BRIDGE,
            ParallelRuinLootProfile.NETHER_ENERGY_STATION, ParallelRuinLootProfile.NETHER_FUNGAL_LAB);
        // Independently transcribed legacy rows plus the confirmed beta10 additions; zero excludes an entry.
        var items = List.of(Items.QUARTZ, Items.GOLD_NUGGET, Items.IRON_NUGGET, Items.COAL, Items.REDSTONE,
            Items.GUNPOWDER, Items.ARROW, Items.OBSIDIAN, Items.GLOWSTONE_DUST, Items.MAGMA_CREAM,
            Items.GLASS_BOTTLE, Items.BONE_MEAL, Items.WARPED_FUNGUS, Items.CRIMSON_FUNGUS,
            Items.NETHER_WART, Items.PAPER, Items.BAKED_POTATO, Items.WHEAT, Items.POTATO,
            Items.BEEF, Items.PORKCHOP, Items.CHICKEN, Items.MUTTON, Items.RABBIT, Items.COD, Items.SALMON,
            Items.BLAZE_ROD, Items.TNT, Items.FIRE_CHARGE, Items.SPIDER_EYE, Items.FERMENTED_SPIDER_EYE);
        int[][] weights = {{8,6,10,6,12,12,6,4,3,1,0,0,0,0,0,0,0, 0,0,0,0,0,0,0,0,0,2,3,2,0,0},
            {6,10,6,6,4,4,10,3,3,1,0,0,0,0,1,0,8, 1,1,1,1,1,1,1,1,1,1,1,0,0,0},
            {12,6,4,4,10,0,0,5,8,6,5,0,0,0,1,0,0, 0,0,0,0,0,0,0,0,0,2,1,2,0,0},
            {6,3,2,2,8,0,0,2,8,2,10,6,8,8,2,8,0, 0,0,0,0,0,0,0,0,0,1,0,0,2,1}};
        int[][] ranges = {{5,9},{6,18},{6,18},{2,6},{3,10},{2,6},{4,12},{1,3},{2,6},
            {1,3},{2,6},{3,8},{1,3},{1,3},{2,6},{2,6},{2,5}, {1,5},{1,5},
            {1,5},{1,5},{1,5},{1,5},{1,5},{1,5},{1,5},{1,5},{2,4},{1,3},{1,3},{1,2}};
        var rewards = List.of(ParallelRuinLootProfile.Reward.GOLD, ParallelRuinLootProfile.Reward.CRYING_OBSIDIAN,
            ParallelRuinLootProfile.Reward.DIAMOND, ParallelRuinLootProfile.Reward.AETHER,
            ParallelRuinLootProfile.Reward.SUB_AETHER, ParallelRuinLootProfile.Reward.SUPER_AETHER,
            ParallelRuinLootProfile.Reward.OVERLOAD_BOOK, ParallelRuinLootProfile.Reward.ENCHANTED_BOOK,
            ParallelRuinLootProfile.Reward.DISC, ParallelRuinLootProfile.Reward.EXPERIENCE_BOTTLE,
            ParallelRuinLootProfile.Reward.EMERALD, ParallelRuinLootProfile.Reward.LAPIS, ParallelRuinLootProfile.Reward.WITHER_ROSE,
            ParallelRuinLootProfile.Reward.FIRE_RESISTANCE, ParallelRuinLootProfile.Reward.GOLDEN_APPLE);
        int[][] rareWeights = {{24,10,6,8,3,1,2,1,1, 1,0,1,0,2,0},{28,6,6,4,2,1,1,1,2, 1,2,0,0,2,1},
            {18,14,6,12,5,2,2,2,1, 1,0,2,0,3,0},{12,6,6,10,4,2,4,8,2, 2,1,2,1,2,0}};
        int[][] rareRanges = {{2,5},{1,2},{1,2},{1,3},{1,2},{1,1},{1,1},{1,1},{1,1}, {3,8},{2,6},{5,10},{1,1},{1,1},{1,1}};
        for (int p=0;p<profiles.size();p++) {
            var profile=profiles.get(p);
            assert profile.common().size()==java.util.Arrays.stream(weights[p]).filter(n->n>0).count();
            for(int i=0;i<items.size();i++) {
                var item=items.get(i);var selected=profile.common().stream().filter(s->s.item()==item).toList();
                assert selected.size()==(weights[p][i]==0?0:1);
                if(selected.isEmpty())continue;
                var row=selected.get(0);
                assert row.weight()==weights[p][i]&&row.min()==ranges[i][0]&&row.max()==ranges[i][1]:profile+" "+item;
            }
            assert profile.rare().size()==java.util.Arrays.stream(rareWeights[p]).filter(n->n>0).count();
            for(int i=0;i<rewards.size();i++) {
                var reward=rewards.get(i);var matching=profile.rare().stream().filter(s->s.reward()==reward).toList();
                assert matching.size()==(rareWeights[p][i]==0?0:1);
                if(matching.isEmpty())continue;
                var row=matching.get(0);
                assert row.weight()==rareWeights[p][i]
                    &&row.min()==rareRanges[i][0]&&row.max()==rareRanges[i][1]:profile+" "+row;
            }
            for(long seed=0;seed<512;seed++) {
                var normal=ParallelRuinLoot.contents(27,RandomSource.create(seed),false,profile);
                var both=ParallelRuinLoot.contents(27,RandomSource.create(seed),false,profile,
                    new ItemStack(Items.STICK),true);
                int changed=0,gun=0,scrap=0;
                for(int i=0;i<27;i++){
                    if(!ItemStack.matches(normal.get(i),both.get(i)))changed++;
                    if(both.get(i).is(Items.STICK))gun++;
                    if(both.get(i).is(Items.NETHERITE_SCRAP)){scrap++;assert both.get(i).getCount()==1;}
                }
                assert changed==2&&gun==1&&scrap==1:"Distinct ordinary slots, no extra random calls";
                assert both.stream().filter(s->!s.isEmpty()).count()==normal.stream().filter(s->!s.isEmpty()).count();
            }
        }
        int hits=0,first=0;
        for(long seed=0;seed<100000;seed++) {
            int winner=ParallelRuinLoot.scrapContainer(seed,.30);
            assert winner>=-1&&winner<2;
            assert winner==ParallelRuinLoot.scrapContainer(seed,.30);
            if(winner>=0)hits++;
            if(winner==0)first++;
            assert ParallelRuinLoot.scrapContainer(seed,0)==-1;
            assert ParallelRuinLoot.scrapContainer(seed,1)>=0;
        }
        assert hits>29200&&hits<30800:"Independent structural 30%: "+hits;
        assert first>14300&&first<15700:"Uniform container ordinal: "+first;
        System.out.println("PASS nether loot: exact 31/15 candidate rows, four profiles, independent 30%/two ordinals, disjoint replacement; hits="+hits);
    }
}
