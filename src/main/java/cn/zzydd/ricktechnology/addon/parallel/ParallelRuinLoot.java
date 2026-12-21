package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.api.CabinetFinds;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.parallel.nether.RuinEnchantmentBooks;
import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelThemeTerrain;
import cn.zzydd.ricktechnology.addon.research.ResearchItems;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeRegistry;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraftforge.common.extensions.IForgeBlockEntity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Linked: ParallelRuinLootProfile, ParallelThemeTerrain, ParallelChunkRules, MirrorInventories, NaturalContainerLoot,
 * ContainerProvenanceMixin. This source applies only to addon ruin generation, never to return
 * settlement or PLAYER/NATURAL classification. Inventory and completion save together.
 * 【主附属】从本体注册表取三类晶体。遗迹奖池、抽取和入箱由主附属结算。 */
public final class ParallelRuinLoot {
    public static final String KEY="rick_technology_addon:ruin_loot";
    private static final String OLD_RARE="rick_technology_addon:chests/war_supplies",
        OLD_COMMON="rick_technology_addon:chests/war_supplies_common";
    public static final int COMMON_CAP=45,RARE_CAP=25,MAX_DISCS=2;
    private ParallelRuinLoot(){}

    /** Pure planning: no registry access, world lookup or live inventory setter. */
    public static void prepare(RandomizableContainerBlockEntity container,long seed){
        prepare(container,seed,ParallelRuinLootProfile.LEGACY);
    }
    public static void prepare(RandomizableContainerBlockEntity container,long seed,ParallelRuinLootProfile profile){
        if(owns(container))return;
        var state=source(seed);
        if(profile!=ParallelRuinLootProfile.LEGACY)state.putString("loot_profile",profile.id());
        ((IForgeBlockEntity)container).getPersistentData().put(KEY,state);
    }
    /** Fixed ordinal and winner are supplied by the accepted, persisted structure plan.
     * Calling again (including with changed configuration) cannot change an existing box. */
    public static void prepareNether(RandomizableContainerBlockEntity container,long seed,ParallelRuinLootProfile profile,
            long structureSeed,int ordinal,int scrapContainer){
        if(!profile.nether()||ordinal<0||ordinal>1||scrapContainer< -1||scrapContainer>1)
            throw new IllegalArgumentException("Invalid Nether ruin reward identity");
        if(owns(container))return;
        prepare(container,seed,profile);
        var state=source(((IForgeBlockEntity)container).getPersistentData());
        state.putLong("structure_seed",structureSeed);
        state.putInt("container_ordinal",ordinal);
        state.putInt("scrap_container",scrapContainer);
        state.putBoolean("scrap",ordinal==scrapContainer);
    }
    /** Separate from ordinary/rare contents and the existing independent green-gun stream. */
    public static int scrapContainer(long structureSeed,double chance){
        if(!Double.isFinite(chance)||chance<0||chance>1)throw new IllegalArgumentException("Invalid scrap chance");
        long mixed=structureSeed^0x4E45544853435250L;
        mixed=(mixed^(mixed>>>30))*0xBF58476D1CE4E5B9L;
        mixed=(mixed^(mixed>>>27))*0x94D049BB133111EBL;
        var random=new java.util.Random(mixed^(mixed>>>31));
        return random.nextDouble()<chance?random.nextInt(2):-1;
    }
    private static CompoundTag source(long seed){
        var source=new CompoundTag();source.putInt("version",1);source.putLong("seed",seed);
        return source;
    }
    public static boolean owns(BlockEntity container){return (Object)container instanceof IForgeBlockEntity forge&&source(forge.getPersistentData()).getInt("version")==1;}
    /** GraveAdvancements checks the registered supply profile, including previously opened boxes. */
    public static boolean graveSupply(BlockEntity container){
        return owns(container)&&source(((IForgeBlockEntity)container).getPersistentData()).getString("loot_profile")
            .equals(ParallelRuinLootProfile.WAR_GRAVE.id());
    }
    static boolean owns(CompoundTag saved){return source(saved.getCompound("ForgeData")).getInt("version")==1;}
    private static CompoundTag source(CompoundTag persistent){return persistent.getCompound(KEY);}

    /** Old unopened addon tables are exact source evidence. Already-open Items never identify a ruin.
     * Called before vanilla reads ForgeData, so the seed survives vanilla clearing its lazy table. */
    public static void restoreLegacy(CompoundTag saved){
        if(owns(saved))return;
        String table=saved.getString("LootTable");
        if(!table.equals(OLD_RARE)&&!table.equals(OLD_COMMON))return;
        var persistent=saved.getCompound("ForgeData");persistent.put(KEY,source(saved.getLong("LootTableSeed")));
        saved.put("ForgeData",persistent);
    }

    /** Initial server-thread publication and legacy lazy first-open use this same once-only entry. */
    public static boolean materialize(RandomizableContainerBlockEntity container){
        return materialize(container,AddonConfig.universe().ruinRareChance());
    }
    public static boolean materialize(RandomizableContainerBlockEntity container,double rareChance){
        return materializeNew(container,rareChance,false);
    }
    static boolean materializeNew(RandomizableContainerBlockEntity container,double rareChance,boolean featuredCache){
        if(!owns(container))return false;
        var state=source(((IForgeBlockEntity)container).getPersistentData());if(state.getBoolean("complete"))return false;
        var profile=ParallelRuinLootProfile.fromId(state.getString("loot_profile"));
        var random=RandomSource.create(state.getLong("seed"));
        // Same independent RandomSource draw semantics as RefillSchedule.draw; no shared state,
        // quota, debt or pity counter. The inventory itself is persisted after this one draw.
        boolean rare=random.nextDouble()<rareChance;
        // Linked: ParallelChunkRules.containerReward shares the ordinary-container gate and equal three-way pool.
        var rewardRandom=new java.util.Random(state.getLong("seed")^0x475245454E47554EL);
        var reward=rewardRandom.nextDouble()<AddonConfig.universe().greenGunChance()
            ?ParallelChunkRules.containerReward(rewardRandom):ItemStack.EMPTY;
        var sources=cn.zzydd.ricktechnology.addon.api.HuntRuinSources.installed();
        ItemStack laboratoryReward=featuredCache&&profile==ParallelRuinLootProfile.DERELICT_LABORATORY&&sources!=null
            ?sources.laboratoryReward().apply(state.getLong("seed")):ItemStack.EMPTY;
        boolean eraser=researchEraser(profile,state.getLong("seed"));
        var inventory=contents(container.getContainerSize(),random,rare,profile,reward,profile.nether()&&state.getBoolean("scrap"),
                laboratoryReward,eraser?ResearchItems.eraser():ItemStack.EMPTY);
        // 只用废弃实验室现成的空位，不覆盖普通物资、研究品或第三方奖励。
        if(profile==ParallelRuinLootProfile.DERELICT_LABORATORY){
            var shell=CabinetFinds.roll(CabinetFinds.Source.LABORATORY,state.getLong("seed")^0x4C41424CL);
            if(!shell.isEmpty())for(int i=0;i<inventory.size();i++)if(inventory.get(i).isEmpty()){inventory.set(i,shell);break;}
        }
        var saved=container.saveWithFullMetadata();saved.remove("LootTable");saved.remove("LootTableSeed");
        ContainerHelper.saveAllItems(saved,inventory);
        var savedState=source(saved.getCompound("ForgeData"));
        savedState.putBoolean("complete",true);savedState.putBoolean("rare",rare);
        container.load(saved);
        Diagnostics.debug("PARALLEL_RUIN_LOOT","position",container.getBlockPos(),"profile",profile.id(),"rare",rare,
            "slots",inventory.stream().filter(stack->!stack.isEmpty()).count(),"scrap",state.getBoolean("scrap"),
            "specialReward",reward.isEmpty()?"none":BuiltInRegistries.ITEM.getKey(reward.getItem()),"eraser",eraser);
        return true;
    }

    static boolean researchEraser(ParallelRuinLootProfile profile,long seed) {
        return profile==ParallelRuinLootProfile.DERELICT_LABORATORY
            && new java.util.Random(ParallelThemeTerrain.mix(seed^0x4552415345524c42L)).nextInt(100)<5;
    }

    static NonNullList<ItemStack> contents(int size,RandomSource random,boolean rare){
        return contents(size,random,rare,ParallelRuinLootProfile.LEGACY);
    }
    static NonNullList<ItemStack> contents(int size,RandomSource random,boolean rare,ParallelRuinLootProfile profile){
        return contents(size,random,rare,profile,ItemStack.EMPTY);
    }
    static NonNullList<ItemStack> contents(int size,RandomSource random,boolean rare,ParallelRuinLootProfile profile,ItemStack commonReward){
        return contents(size,random,rare,profile,commonReward,false);
    }
    static NonNullList<ItemStack> contents(int size,RandomSource random,boolean rare,ParallelRuinLootProfile profile,
            ItemStack commonReward,boolean scrap){
        return contents(size,random,rare,profile,commonReward,scrap,ItemStack.EMPTY,ItemStack.EMPTY);
    }
    static NonNullList<ItemStack> contents(int size,RandomSource random,boolean rare,ParallelRuinLootProfile profile,
            ItemStack commonReward,boolean scrap,ItemStack laboratoryReward,ItemStack eraser){
        var result=NonNullList.withSize(size,ItemStack.EMPTY);if(size==0)return result;
        var positions=new ArrayList<Integer>(size);for(int slot=0;slot<size;slot++)positions.add(slot);
        for(int i=size-1;i>0;i--){int other=random.nextInt(i+1);int value=positions.get(i);positions.set(i,positions.get(other));positions.set(other,value);}
        int occupied=Math.min(size,23+random.nextInt(5));
        int rareSlots=rare?Math.min(occupied,1+random.nextInt(3)):0,discs=0,roses=0,firstCommon=size,secondCommon=size,lastCommon=-1;
        List<Item> records=rare?discs():List.of();var common=profile.common();
        for(int i=0;i<occupied;i++){
            ItemStack stack;
            if(i<rareSlots){
                // One bounded choice pool; disc draws cannot bypass the shared per-box cap.
                var selected=rareSupply(profile,random,discs<MAX_DISCS&&!records.isEmpty(),roses==0);
                stack=rareStack(selected,records,random);
                if(selected.reward()==ParallelRuinLootProfile.Reward.DISC)discs++;
                if(selected.reward()==ParallelRuinLootProfile.Reward.WITHER_ROSE)roses++;
            }else{
                int slot=positions.get(i);
                lastCommon=Math.max(lastCommon,slot);
                if(slot<firstCommon){secondCommon=firstCommon;firstCommon=slot;}
                else secondCommon=Math.min(secondCommon,slot);
                int weight=0;for(var entry:common)weight+=entry.weight();
                int choice=random.nextInt(weight);var selected=common.get(0);
                for(var entry:common){choice-=entry.weight();if(choice<0){selected=entry;break;}}
                stack=stack(selected.item(),selected.min(),selected.max(),COMMON_CAP,random);
            }
            result.set(positions.get(i),stack);
        }
        // Track the generated common slot: iron ingots can belong to either pool.
        if(firstCommon<size&&!commonReward.isEmpty())result.set(firstCommon,commonReward);
        int scrapSlot=commonReward.isEmpty()?firstCommon:secondCommon;
        if(scrap&&scrapSlot<size)result.set(scrapSlot,new ItemStack(Items.NETHERITE_SCRAP));
        if(!laboratoryReward.isEmpty()&&scrapSlot<size)result.set(scrapSlot,laboratoryReward);
        // Only a distinct, preselected common slot may be replaced, never a rare, featured or
        // ordinary special reward. Lab inventories have at least twenty common slots.
        if(!eraser.isEmpty()&&lastCommon>secondCommon)result.set(lastCommon,eraser);
        return result;
    }
    private static ParallelRuinLootProfile.RareSupply rareSupply(ParallelRuinLootProfile profile,RandomSource random,
            boolean discsAllowed,boolean roseAllowed){
        int total=0;
        for(var entry:profile.rare())if(available(entry,discsAllowed,roseAllowed))total+=entry.weight();
        int choice=random.nextInt(total);
        for(var entry:profile.rare()){
            if(!available(entry,discsAllowed,roseAllowed))continue;
            choice-=entry.weight();if(choice<0)return entry;
        }
        throw new IllegalStateException("Empty ruin rare pool");
    }
    private static boolean available(ParallelRuinLootProfile.RareSupply entry,boolean discsAllowed,boolean roseAllowed){
        if(entry.reward()==ParallelRuinLootProfile.Reward.DISC)return discsAllowed;
        if(entry.reward()==ParallelRuinLootProfile.Reward.WITHER_ROSE)return roseAllowed;
        // If a modpack disables every legal book, do not bypass that veto or emit
        // an invalid book; choose among the other rare entries, as with an empty disc tag.
        return entry.reward()!=ParallelRuinLootProfile.Reward.ENCHANTED_BOOK||!RuinEnchantmentBooks.pool().isEmpty();
    }
    private static ItemStack rareStack(ParallelRuinLootProfile.RareSupply supply,List<Item> records,RandomSource random){
        return switch(supply.reward()){
            case IRON->stack(Items.IRON_INGOT,supply.min(),supply.max(),RARE_CAP,random);
            case GOLD->stack(Items.GOLD_INGOT,supply.min(),supply.max(),RARE_CAP,random);
            case CRYING_OBSIDIAN->stack(Items.CRYING_OBSIDIAN,supply.min(),supply.max(),RARE_CAP,random);
            case DIAMOND->stack(Items.DIAMOND,supply.min(),supply.max(),RARE_CAP,random);
            case EXPERIENCE_BOTTLE->stack(Items.EXPERIENCE_BOTTLE,supply.min(),supply.max(),RARE_CAP,random);
            case EMERALD->stack(Items.EMERALD,supply.min(),supply.max(),RARE_CAP,random);
            case LAPIS->stack(Items.LAPIS_LAZULI,supply.min(),supply.max(),RARE_CAP,random);
            case WITHER_ROSE->new ItemStack(Items.WITHER_ROSE);
            case FIRE_RESISTANCE->PotionUtils.setPotion(new ItemStack(Items.POTION),Potions.FIRE_RESISTANCE);
            case GOLDEN_APPLE->new ItemStack(Items.GOLDEN_APPLE);
            case AETHER->stack(ModItems.AETHER_CRYSTAL.get(),supply.min(),supply.max(),RARE_CAP,random);
            case SUB_AETHER->stack(ModItems.SUB_AETHER_CRYSTAL.get(),supply.min(),supply.max(),RARE_CAP,random);
            case SUPER_AETHER->stack(ModItems.SUPER_AETHER_CRYSTAL.get(),supply.min(),supply.max(),RARE_CAP,random);
            case OVERLOAD_BOOK->EnchantedBookItem.createForEnchantment(new EnchantmentInstance(UpgradeRegistry.OVERLOAD.get(),1));
            case ENCHANTED_BOOK->RuinEnchantmentBooks.draw(random);
            case DISC->new ItemStack(records.get(random.nextInt(records.size())));
        };
    }
    private static ItemStack stack(Item item,int min,int max,int cap,RandomSource random){
        var result=new ItemStack(item);int limit=Math.min(cap,result.getMaxStackSize());
        result.setCount(Math.min(limit,min+random.nextInt(max-min+1)));return result;
    }
    /** The loaded tag is authoritative, including compatible mod discs; deterministic order. */
    static List<Item> discs(){
        var result=new ArrayList<Item>();
        for(var holder:BuiltInRegistries.ITEM.getTagOrEmpty(ItemTags.MUSIC_DISCS))if(holder.value()!=Items.AIR)result.add(holder.value());
        result.sort(Comparator.comparing(item->BuiltInRegistries.ITEM.getKey(item).toString()));return result;
    }
}
