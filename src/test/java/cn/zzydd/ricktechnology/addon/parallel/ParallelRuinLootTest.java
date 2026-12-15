package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Item;
import java.util.Set;
import java.util.HashSet;

/** Offline rules; real registries, ForgeData and lazy first-open are covered by the Forge probe. */
public final class ParallelRuinLootTest {
    public static void main(String[] args)throws Exception{
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        ResearchResidenceTest.run();
        expandedPools();
        profiles();
        var seen=new HashSet<String>();
        for(long seed=0;seed<256;seed++){
            var first=ParallelRuinLoot.contents(27,RandomSource.create(seed),false);
            var same=ParallelRuinLoot.contents(27,RandomSource.create(seed),false);
            long occupied=first.stream().filter(stack->!stack.isEmpty()).count();
            assert occupied>=23&&occupied<=27:"A standard ruin box is nearly full";
            for(int slot=0;slot<first.size();slot++){
                var stack=first.get(slot);assert ItemStack.matches(stack,same.get(slot)):"Per-box seed is reproducible";
                if(stack.isEmpty())continue;
                assert stack.getCount()>0&&stack.getCount()<=45&&stack.getCount()<=stack.getMaxStackSize();
                seen.add(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            }
        }
        assert seen.containsAll(java.util.Set.of("minecraft:rotten_flesh","minecraft:bone","minecraft:bone_meal",
            "minecraft:gunpowder","minecraft:glass_bottle","minecraft:glowstone_dust","minecraft:clay_ball",
            "minecraft:ender_pearl","minecraft:amethyst_shard","minecraft:warped_fungus"));
        for(String table:java.util.List.of("war_supplies","war_supplies_common")){
            var data=new CompoundTag();data.putString("LootTable","rick_technology_addon:chests/"+table);data.putLong("LootTableSeed",42);
            var other=new CompoundTag();other.putString("unrelated","preserved");data.put("ForgeData",other);
            ParallelRuinLoot.restoreLegacy(data);assert ParallelRuinLoot.owns(data);
            assert data.getCompound("ForgeData").getString("unrelated").equals("preserved");
            assert data.getCompound("ForgeData").getCompound(ParallelRuinLoot.KEY).getLong("seed")==42;
            var once=data.copy();ParallelRuinLoot.restoreLegacy(data);assert data.equals(once):"Source restoration is idempotent";
        }
        for(String table:java.util.List.of("minecraft:chests/simple_dungeon","othermod:chests/war_supplies","")){
            var data=new CompoundTag();data.putString("LootTable",table);ParallelRuinLoot.restoreLegacy(data);
            assert !ParallelRuinLoot.owns(data):"Only exact unopened addon source tables qualify";
        }
        assert !ParallelRuinLoot.owns(new CompoundTag()):"Already-open old boxes are not refilled by guessing contents";
        System.out.println("PASS ruin loot: 23-27 slots, common/native stack caps, seed determinism, exact legacy-source boundary");
    }
    private static void expandedPools()throws Exception{
        var outpost=ParallelRuinLootProfile.WAR_OUTPOST;
        for(Item item:java.util.List.of(Items.WHEAT,Items.POTATO,Items.BEEF,Items.PORKCHOP,Items.CHICKEN,Items.MUTTON,Items.RABBIT))
            range(outpost,item,1,5);
        range(ParallelRuinLootProfile.WAR_ARTILLERY,Items.TNT,2,4);
        for(var profile:ParallelRuinLootProfile.values())if(profile.nether()){
            range(profile,Items.QUARTZ,5,9);
            range(profile,Items.BLAZE_ROD,1,5);
        }
        for(var profile:ParallelRuinLootProfile.values())if(profile!=ParallelRuinLootProfile.LEGACY){
            for(var supply:profile.common()){
                if(supply.item()==Items.WHEAT||supply.item()==Items.POTATO)assert supply.min()==1&&supply.max()==5;
                if(supply.item()==Items.NETHER_WART)assert supply.min()==2&&supply.max()==6;
            }
        }
        rareRange(ParallelRuinLootProfile.DERELICT_ARCHIVE,"EXPERIENCE_BOTTLE",3,8);
        rareRange(ParallelRuinLootProfile.DERELICT_GREENHOUSE,"EMERALD",2,6);
        rareRange(ParallelRuinLootProfile.DERELICT_LABORATORY,"LAPIS",5,10);
        rareRange(ParallelRuinLootProfile.WAR_GRAVE,"WITHER_ROSE",1,1);
        rareRange(ParallelRuinLootProfile.NETHER_ENERGY_STATION,"FIRE_RESISTANCE",1,1);
        range(ParallelRuinLootProfile.LEGACY,Items.WHEAT,6,24);
        assert ParallelRuinLootProfile.LEGACY.rare().size()==7:"Legacy tables remain exact";
        String obsolete="# 旧合法值保留：例如0.20现在表示100%出现×20%数量；新建默认30%。";
        assert !cn.zzydd.ricktechnology.addon.config.UniverseOptions.templates().get("parallelBaseRetention").contains(obsolete);
        var folder=java.nio.file.Files.createTempDirectory("beta10-loot-config-");var file=folder.resolve("common.toml");
        java.nio.file.Files.writeString(file,obsolete+"\nparallelBaseRetention = 0.20 # 保留我的倍率\nparallelGreenGunChance = 0.002\n");
        var parsed=cn.zzydd.ricktechnology.addon.config.AddonConfigFile.read(file);
        assert parsed.failure()==null&&parsed.settings().universe().baseRetention()==.2&&parsed.settings().universe().greenGunChance()==.002;
        String rewritten=java.nio.file.Files.readString(file);
        assert !rewritten.contains(obsolete)&&rewritten.contains("parallelBaseRetention = 0.20 # 保留我的倍率");
        cn.zzydd.ricktechnology.addon.config.AddonConfigFile.read(file);
        assert rewritten.equals(java.nio.file.Files.readString(file));
        java.nio.file.Files.delete(file);java.nio.file.Files.delete(folder);
    }
    private static void range(ParallelRuinLootProfile profile,Item item,int min,int max){
        var matching=profile.common().stream().filter(s->s.item()==item).toList();
        assert matching.size()==1:profile+" must contain exactly one entry for "+item;
        assert matching.get(0).min()==min&&matching.get(0).max()==max:profile+" has the wrong quantity for "+item;
    }
    private static void rareRange(ParallelRuinLootProfile profile,String reward,int min,int max){
        var matching=profile.rare().stream().filter(s->s.reward().name().equals(reward)).toList();
        assert matching.size()==1:profile+" must contain "+reward;
        assert matching.get(0).min()==min&&matching.get(0).max()==max;
    }
    private static void profiles(){
        var trench=ParallelRuinLootProfile.WAR_TRENCH;
        var artillery=ParallelRuinLootProfile.WAR_ARTILLERY;
        var lab=ParallelRuinLootProfile.DERELICT_LABORATORY;
        var garden=ParallelRuinLootProfile.DERELICT_GREENHOUSE;
        var archive=ParallelRuinLootProfile.DERELICT_ARCHIVE;
        assert share(trench,Items.ARROW,Items.BREAD,Items.COAL,Items.IRON_NUGGET)>.6;
        assert share(artillery,Items.IRON_INGOT,Items.GUNPOWDER,Items.REDSTONE,Items.COAL)>.65;
        assert share(lab,Items.REDSTONE,Items.AMETHYST_SHARD,Items.GLASS_BOTTLE,Items.NETHER_WART,
            Items.MAGMA_CREAM,Items.BLAZE_ROD,Items.SPIDER_EYE,Items.FERMENTED_SPIDER_EYE)>.5;
        assert share(garden,Items.BREAD,Items.CARROT,Items.POTATO,Items.BONE_MEAL,Items.WHEAT_SEEDS,
            Items.PUMPKIN_SEEDS,Items.MELON_SEEDS,Items.BROWN_MUSHROOM,Items.RED_MUSHROOM,Items.WHEAT,Items.SUGAR_CANE,
            Items.BEETROOT,Items.COCOA_BEANS,Items.SWEET_BERRIES)>.9;
        assert share(archive,Items.BOOK,Items.PAPER,Items.LEATHER)>.55;
        assert share(archive,Items.ARROW,Items.GUNPOWDER)==0;
        assert rareShare(lab,ParallelRuinLootProfile.Reward.AETHER,ParallelRuinLootProfile.Reward.SUB_AETHER,
            ParallelRuinLootProfile.Reward.SUPER_AETHER)>rareShare(ParallelRuinLootProfile.WAR_OUTPOST,
            ParallelRuinLootProfile.Reward.AETHER,ParallelRuinLootProfile.Reward.SUB_AETHER,ParallelRuinLootProfile.Reward.SUPER_AETHER);
        assert rareShare(archive,ParallelRuinLootProfile.Reward.OVERLOAD_BOOK,ParallelRuinLootProfile.Reward.ENCHANTED_BOOK,
            ParallelRuinLootProfile.Reward.DISC,ParallelRuinLootProfile.Reward.EXPERIENCE_BOTTLE,ParallelRuinLootProfile.Reward.LAPIS)>.55;
        assert rareShare(trench,ParallelRuinLootProfile.Reward.IRON)>.7;
        assert rareShare(ParallelRuinLootProfile.WAR_GRAVE,ParallelRuinLootProfile.Reward.IRON)>.9;
        assert ParallelRuinLootProfile.fromId("")==ParallelRuinLootProfile.LEGACY;
        assert ParallelRuinLootProfile.fromId("unknown_future_profile")==ParallelRuinLootProfile.LEGACY;
        for(var profile:ParallelRuinLootProfile.values()){
            assert ParallelRuinLootProfile.fromId(profile.id())==profile;
            for(var supply:profile.common())assert supply.weight()>0&&supply.min()>0&&supply.max()>=supply.min()&&supply.max()<=45;
            for(var supply:profile.rare())assert supply.weight()>0&&supply.min()>0&&supply.max()>=supply.min()&&supply.max()<=25;
            for(long seed:new long[]{0,17,803,-1}){
                var first=ParallelRuinLoot.contents(27,RandomSource.create(seed),false,profile);
                var same=ParallelRuinLoot.contents(27,RandomSource.create(seed),false,profile);
                long count=first.stream().filter(s->!s.isEmpty()).count();assert count>=23&&count<=27;
                for(int slot=0;slot<first.size();slot++){
                    var stack=first.get(slot);assert ItemStack.matches(stack,same.get(slot));
                    assert stack.getCount()<=45&&stack.getCount()<=stack.getMaxStackSize();
                    assert stack.getTag()==null:"Ruin goods carry no return-exemption tag";
                }
            }
        }
        var a=ParallelRuinLoot.contents(27,RandomSource.create(803),false,trench);
        var b=ParallelRuinLoot.contents(27,RandomSource.create(803),false,archive);
        assert !a.toString().equals(b.toString()):"Same seed, different profile changes the reward composition";
        System.out.println("PASS ruin profiles: deterministic data weights, military/research/plants/archive priorities, low-value graves, shared slot budget and legacy fallback");
    }
    private static double share(ParallelRuinLootProfile profile,Item... items){
        var selected=Set.of(items);
        return profile.common().stream().filter(s->selected.contains(s.item())).mapToInt(s->s.weight()).sum()
            /(double)profile.common().stream().mapToInt(s->s.weight()).sum();
    }
    private static double rareShare(ParallelRuinLootProfile profile,ParallelRuinLootProfile.Reward... rewards){
        var selected=Set.of(rewards);
        return profile.rare().stream().filter(s->selected.contains(s.reward())).mapToInt(s->s.weight()).sum()
            /(double)profile.rare().stream().mapToInt(s->s.weight()).sum();
    }
}
