package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Separate real-Forge fixture: actual registries, the existing three reward adapters and persisted completion.
 * Controlled gate inputs are not an empirical drop-rate or full-modpack acceptance claim. */
public final class Beta10LootRuntimeProbe {
    private static Method contents;
    private Beta10LootRuntimeProbe(){}
    public static CompletableFuture<Void> run(MinecraftServer server)throws Exception{
        require(server.getPlayerList().getPlayers().isEmpty(),"Disposable probe requires no real players");
        require(AddonConfig.universe().greenGunChance()==.002,"Fixture expects the unchanged 0.2% setting");
        contents=ParallelRuinLoot.class.getDeclaredMethod("contents",int.class,RandomSource.class,boolean.class,
            ParallelRuinLootProfile.class,ItemStack.class,boolean.class);
        contents.setAccessible(true);
        rewards();
        mirrorRewards();
        expandedSupplies();
        persistedCompletion(server);
        return PortableContainersRuntimeProbe.resources(server);
    }
    private static Item expected(int choice){
        return switch(choice){
            case 0->ModItems.RICK_PORTAL_GUN.get();
            case 1->UpgradeRegistry.ANTI_CRUSH.get();
            default->ModItems.GREEN_PORTAL_REAGENT.get();
        };
    }
    private static final class Draw extends Random {
        final int choice;final double gate;
        Draw(int choice,double gate){super(19);this.choice=choice;this.gate=gate;}
        @Override public int nextInt(int bound){return bound==3?choice:0;}
        @Override public double nextDouble(){return gate;}
    }
    private static void rewards(){
        for(int choice=0;choice<3;choice++){
            var item=ParallelChunkRules.containerReward(new Draw(choice,0));
            require(item.is(expected(choice))&&item.getCount()==1,"Each fixed equal-weight branch returns one correct item");
            if(choice==0)require(PortalGunData.fluid(item)>=1&&PortalGunData.fluid(item)<=20,"Green gun retains native worn-resource policy");
            if(choice==1)require(!item.isEnchanted(),"The reward is a plain anti-crush module");
            for(double gate:new double[]{.001999,.002}){
                var slots=new ArrayList<ItemStack>(Collections.nCopies(27,ItemStack.EMPTY));
                var state=new CompoundTag();var random=new Draw(choice,gate);int[] factories={0};
                require(NaturalContainerLoot.settle(slots,state,UniverseOptions.DEFAULTS,false,random,()->{
                    factories[0]++;return ParallelChunkRules.containerReward(random);
                }),"First ordinary settlement commits");
                boolean hit=gate<.002;
                require(factories[0]==(hit?1:0),"One unchanged 0.2% gate, not one gate per candidate");
                require(slots.stream().filter(s->!s.isEmpty()).count()==(hit?1:0),"A hit adds only one shared reward");
                if(hit)require(count(slots,expected(choice))==1,"Ordinary settlement uses the same candidate pool");
                slots.set(0,new ItemStack(Items.GOLD_INGOT,23));
                require(!NaturalContainerLoot.settle(slots,state,UniverseOptions.DEFAULTS,false,random,()->{
                    throw new AssertionError("Completed ordinary container rerolled");
                }),"Completed ordinary inventory is not touched");
                require(slots.get(0).getCount()==23,"Later player stock remains unchanged");
            }
        }
        Set<Integer> ruinBranches=new HashSet<>();
        for(long seed=0;seed<100000&&ruinBranches.size()<3;seed++){
            var random=new Random(seed^0x475245454E47554EL);
            if(random.nextDouble()>=.002)continue;
            int choice=random.nextInt(3);if(!ruinBranches.add(choice))continue;
            var box=barrel();ParallelRuinLoot.prepare(box,seed,ParallelRuinLootProfile.WAR_OUTPOST);
            require(ParallelRuinLoot.materialize(box,0),"Real ruin materialization succeeds");
            require(count(items(box),expected(choice))==1,"Actual ruin adapter uses the same independent three-way reward");
        }
        require(ruinBranches.size()==3,"All three ruin reward branches exercised at the real configured gate");
        System.out.println("BETA10_SHARED_REWARD_PASS gate=0.002 equal-branches=3 ordinary-and-ruin once-only=true");
    }
    private static void mirrorRewards()throws Exception{
        var plan=Class.forName("cn.zzydd.ricktechnology.addon.parallel.MirrorInventories").getDeclaredMethod(
            "plan",net.minecraft.server.level.ServerLevel.class,List.class,boolean.class,UniverseOptions.class,boolean.class,long.class);
        plan.setAccessible(true);Set<Integer> covered=new HashSet<>();
        for(long salt=0;salt<100000&&covered.size()<3;salt++){
            var random=new Random(salt^0x41C64E6DL);random.nextDouble(); // Existing ordinary whole-box presence gate.
            if(random.nextDouble()>=.002)continue;
            int choice=random.nextInt(3);if(!covered.add(choice))continue;
            var box=barrel();var before=box.saveWithFullMetadata();
            Object result=plan.invoke(null,null,List.of(box),true,UniverseOptions.DEFAULTS,false,salt);
            var changes=(List<?>)access(result,"changes");
            require(changes.size()==1,"Serialized first-publication mirror produced a change");
            var encoded=(CompoundTag)access(changes.get(0),"data");
            var slots=NonNullList.withSize(27,ItemStack.EMPTY);ContainerHelper.loadAllItems(encoded,slots);
            require(count(slots,expected(choice))==1,"Mirror adapter selects the same single reward");
            require(before.equals(box.saveWithFullMetadata()),"Mirror planning never mutates the source container");
        }
        require(covered.size()==3,"All three serialized mirror reward branches exercised");
        System.out.println("BETA10_MIRROR_SHARED_REWARD_PASS branches=3 source-unchanged=true");
    }
    private static void expandedSupplies()throws Exception{
        Set<Item> seen=new HashSet<>();boolean roseWithOtherRewards=false;
        for(var profile:ParallelRuinLootProfile.values()){
            for(int seed=0;seed<256;seed++){
                var stock=generate(profile,seed,true,ItemStack.EMPTY,false);
                require(stock.stream().filter(s->!s.isEmpty()).count()>=23,"Existing occupied-slot contract survives");
                require(count(stock,Items.WITHER_ROSE)<=1,"At most one wither rose in the entire box");
                for(var stack:stock){
                    if(stack.isEmpty())continue;
                    seen.add(stack.getItem());
                    require(stack.getCount()<=stack.getMaxStackSize(),"Native stack cap");
                    if(profile==ParallelRuinLootProfile.LEGACY)continue;
                    if(Set.of(Items.WHEAT,Items.POTATO,Items.BEEF,Items.PORKCHOP,Items.CHICKEN,Items.MUTTON,
                            Items.RABBIT,Items.COD,Items.SALMON,Items.BLAZE_ROD).contains(stack.getItem()))range(stack,1,5);
                    if(stack.is(Items.EXPERIENCE_BOTTLE))range(stack,3,8);
                    if(stack.is(Items.EMERALD))range(stack,2,6);
                    if(stack.is(Items.LAPIS_LAZULI))range(stack,5,10);
                    if(stack.is(Items.NETHER_WART))range(stack,2,6);
                    if(stack.is(Items.QUARTZ))range(stack,5,9);
                    if(stack.is(Items.MAGMA_CREAM))range(stack,1,3);
                    if(stack.is(Items.TNT))range(stack,2,4);
                    if(stack.is(Items.POTION)){
                        require(stack.getCount()==1&&PotionUtils.getPotion(stack)==Potions.FIRE_RESISTANCE,"Normal three-minute fire-resistance potion");
                        require(PotionUtils.getMobEffects(stack).stream().anyMatch(e->e.getDuration()==3600),"Fire resistance lasts exactly 3600 ticks");
                    }
                }
                if(profile==ParallelRuinLootProfile.NETHER_FUNGAL_LAB&&count(stock,Items.WITHER_ROSE)==1){
                    var combined=generate(profile,seed,true,new ItemStack(UpgradeRegistry.ANTI_CRUSH.get()),true);
                    require(count(combined,Items.WITHER_ROSE)==1&&count(combined,Items.NETHERITE_SCRAP)==1
                        &&count(combined,UpgradeRegistry.ANTI_CRUSH.get())==1,"Rose coexists with rare/common stock, shared reward and structure scrap");
                    roseWithOtherRewards=true;
                }
            }
        }
        require(roseWithOtherRewards,"Rose coexistence path exercised");
        require(seen.containsAll(Set.of(Items.EXPERIENCE_BOTTLE,Items.EMERALD,Items.LAPIS_LAZULI,Items.WITHER_ROSE,Items.POTION,
            Items.BEEF,Items.PORKCHOP,Items.CHICKEN,Items.MUTTON,Items.RABBIT,Items.NETHER_WART,Items.QUARTZ,Items.MAGMA_CREAM,Items.BLAZE_ROD,
            Items.TNT,Items.BEETROOT,Items.COCOA_BEANS,Items.SWEET_BERRIES,Items.SPIDER_EYE,Items.FERMENTED_SPIDER_EYE,
            Items.FIRE_CHARGE,Items.COD,Items.SALMON,Items.COMPASS,Items.GOLDEN_APPLE)),"All requested and additional vanilla supplies are reachable");
        System.out.println("BETA10_EXPANDED_RUIN_LOOT_PASS profiles=12 seeds=256 rose-cap=1 potion-ticks=3600 reward-coexistence=true");
    }
    private static void persistedCompletion(MinecraftServer server)throws Exception{
        var path=server.getWorldPath(LevelResource.ROOT).resolve("beta10-loot-preserved.dat");
        if(Files.exists(path)){
            var restored=barrel();restored.load(NbtIo.readCompressed(path.toFile()));
            var before=restored.saveWithFullMetadata();
            require(!ParallelRuinLoot.materialize(restored,1)&&before.equals(restored.saveWithFullMetadata()),"A new JVM never refills a completed old box");
            require(restored.getItem(0).is(Items.GOLD_INGOT)&&restored.getItem(0).getCount()==23,"Player stock persists across a process restart");
            System.out.println("BETA10_LOOT_PROCESS_RESTART_PASS");
        }else{
            var box=barrel();ParallelRuinLoot.prepare(box,113L,ParallelRuinLootProfile.DERELICT_GREENHOUSE);
            require(ParallelRuinLoot.materialize(box,1),"New profiled box fills");
            box.clearContent();box.setItem(0,new ItemStack(Items.GOLD_INGOT,23));
            var before=box.saveWithFullMetadata();
            require(!ParallelRuinLoot.materialize(box,0)&&before.equals(box.saveWithFullMetadata()),"Changing pools or probability cannot refresh a completed box");
            NbtIo.writeCompressed(before,path.toFile());
            System.out.println("BETA10_LOOT_INITIAL_SAVE_PASS");
        }
    }
    @SuppressWarnings("unchecked")
    private static List<ItemStack> generate(ParallelRuinLootProfile profile,long seed,boolean rare,ItemStack reward,boolean scrap)throws Exception{
        return (List<ItemStack>)contents.invoke(null,27,RandomSource.create(seed),rare,profile,reward,scrap);
    }
    private static Object access(Object object,String method)throws Exception{
        var accessor=object.getClass().getDeclaredMethod(method);accessor.setAccessible(true);return accessor.invoke(object);
    }
    private static BarrelBlockEntity barrel(){return new BarrelBlockEntity(BlockPos.ZERO,Blocks.BARREL.defaultBlockState());}
    private static List<ItemStack> items(BarrelBlockEntity box){
        var result=new ArrayList<ItemStack>();for(int i=0;i<box.getContainerSize();i++)result.add(box.getItem(i));return result;
    }
    private static int count(List<ItemStack> stock,Item item){return stock.stream().filter(s->s.is(item)).mapToInt(ItemStack::getCount).sum();}
    private static void range(ItemStack stack,int min,int max){require(stack.getCount()>=min&&stack.getCount()<=max,"Quantity out of range: "+stack);}
    private static void require(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
