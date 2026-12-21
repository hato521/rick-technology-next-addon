/** 联动入口：MirrorChunkPipeline的未公开区块提交边界、MirrorInventories、UniverseOptions、ParallelLoot、OrePolicy。
 * 【主附属】镜像枪重新分配身份，奖励绿枪使用本体当前容量与setter。 */
package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import cn.zzydd.ricktechnology.addon.inventory.LocalInventories;
import cn.zzydd.ricktechnology.addon.server.RefundService;
import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelThemeScan;
import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelThemeTerrain;
import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelRuinSpawners;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import java.util.random.RandomGenerator;

/** No event subscription: caller owns provenance, save atomicity and the pre-publication barrier.
 * Source-only item copies and local chunk sections are read; no neighbor chunk is requested.
 * A failing preflight must discard this unpublished target and retry from its immutable source. */
public final class ParallelChunkRules {
    public static final int VERSION=3;
    public static final String LOOT_DONE="rick_technology_addon:parallel_loot";
    public record Result(boolean alreadyDone,boolean base,int containers,int oreRemoved,int ruined){}
    private ParallelChunkRules(){}

    public static Result initialize(LevelChunk chunk,UniverseCatalog.Entry entry,UniverseOptions options,
            boolean mirrored,CompoundTag state){
        return apply(chunk,entry,options,mirrored,state,true);
    }
    /** Async preparation owns the final completion bit after both macro phases and lighting. */
    static Result resources(LevelChunk chunk,UniverseCatalog.Entry entry,UniverseOptions options,
            boolean mirrored,CompoundTag state) {
        return apply(chunk,entry,options,mirrored,state,false);
    }
    private static Result apply(LevelChunk chunk,UniverseCatalog.Entry entry,UniverseOptions options,
            boolean mirrored,CompoundTag state,boolean complete){
        if(!(chunk.getLevel() instanceof ServerLevel level)||!level.dimension().location().equals(entry.dimension(UniverseDimension.of(level)))
                ||!level.getServer().isSameThread())throw new IllegalStateException("Parallel initialization requires its server-thread unpublished chunk");
        if(state.getBoolean("complete"))return new Result(true,state.getBoolean("base"),0,0,0);
        UniverseDimension child=UniverseDimension.of(level);
        OrePolicy orePolicy=new OrePolicy(options.extraOres());
        List<BlockPos> ores=new ArrayList<>();
        Map<BlockPos,BlockState> copiedSources=new LinkedHashMap<>();
        var sources=mirrored?cn.zzydd.ricktechnology.addon.api.HuntRuinSources.installed():null;
        var themeScan=child!=UniverseDimension.OVERWORLD||entry.theme()==UniverseCatalog.Theme.PRISTINE
            ?null:new ParallelThemeScan(chunk,entry.theme());
        boolean powered=false;int containers=0;
        for(int sectionIndex=0;sectionIndex<chunk.getSectionsCount();sectionIndex++){
            var section=chunk.getSection(sectionIndex);
            if(section.hasOnlyAir()||!section.maybeHas(s->orePolicy.matches(s)||baseContainer(s)||powered(s)
                    ||sources!=null&&sources.mirrorDecoration(s)!=s
                    ||themeScan!=null&&(buildingMaterial(s)||themeScan.acceptsVegetation(s))))continue;
            int bottom=chunk.getSectionYFromSectionIndex(sectionIndex)<<4;
            for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++){
                var block=section.getBlockState(x,y,z);if(block.isAir())continue;
                int worldX=chunk.getPos().getMinBlockX()+x,worldY=bottom+y,worldZ=chunk.getPos().getMinBlockZ()+z;
                if(sources!=null){
                    var decoration=sources.mirrorDecoration(block);
                    if(decoration!=block)copiedSources.put(new BlockPos(worldX,worldY,worldZ),decoration);
                }
                if(orePolicy.matches(block)&&!block.hasBlockEntity())ores.add(new BlockPos(worldX,worldY,worldZ));
                if(!powered&&powered(block))powered=true;
                if(containers<3&&baseContainer(block))containers++;
                if(themeScan!=null)themeScan.accept(worldX,worldY,worldZ,block,buildingMaterial(block));
            }
        }
        boolean base=powered||containers>=3;
        long salt=entry.id().getMostSignificantBits()^entry.id().getLeastSignificantBits()^chunk.getPos().toLong();
        var positions=new ArrayList<>(chunk.getBlockEntitiesPos());positions.sort(Comparator.naturalOrder());
        var entities=new ArrayList<BlockEntity>(positions.size());
        for(var pos:positions)entities.add(chunk.getBlockEntity(pos));
        var plan=MirrorInventories.plan(level,entities,mirrored,options,base,salt,entry);
        var inventory=plan.changes();
        var preparedInventories=new ArrayList<BlockEntity>(inventory.size());
        for(var change:inventory) {
            // Reconstruct while detached, rather than calling load on an already initialized
            // machine whose cached handlers may still point to the unreduced source inventory.
            // No world/capability lookup is needed to construct this local serialized result.
            var prepared=BlockEntity.loadStatic(change.entity().getBlockPos(),change.entity().getBlockState(),change.data());
            if(prepared==null)throw new IllegalStateException("Cannot restore reduced local inventory");
            preparedInventories.add(prepared);
        }
        var removed=OrePolicy.removals(ores,entry.kind(),options,new Random(salt^0x234ACDEL));
        Set<BlockPos> oreRemovals=new HashSet<>(removed);
        Map<BlockPos,BlockState> blocks=new LinkedHashMap<>(copiedSources);
        for(var pos:removed)blocks.put(pos,Blocks.AIR.defaultBlockState());
        int ruined=0;
        for(var pos:themeScan==null?List.<BlockPos>of():themeScan.buildings()){
            if(oreRemovals.contains(pos))continue;
            var before=chunk.getBlockState(pos);
            // Cobblestone can be natural: require an adjacent manufactured wall/roof from this chunk.
            if((before.is(Blocks.COBBLESTONE)||before.is(Blocks.MOSSY_COBBLESTONE))&&!themeScan.nearManufactured(pos))continue;
            long local=salt^pos.asLong()^0x6E624EB7L;
            var after=ruin(before,entry.theme(),options.ruinChance(base),ParallelThemeTerrain.unit(local),ParallelThemeTerrain.unit(local^0x51EAD42BL));
            if(after!=before){blocks.put(pos,after);ruined++;}
        }
        var terrain=ParallelThemeTerrain.plan(themeScan,entry);
        for(var change:terrain.blocks()){
            // A complete tree, grave or supported fire supersedes cosmetic ruin choices.
            // Mineral removal remains final; ordinary aging never fills a ruin hole.
            if(oreRemovals.contains(change.pos()))continue;
            if(change.structural()||change.state().isAir())blocks.put(change.pos(),change.state());
            else blocks.putIfAbsent(change.pos(),change.state());
        }
        // All inventory and block plans exist before destructive writes begin. Serialization of this
        // same chunk includes state.complete; the owner must not persist half an unpublished plan.
        // Install fully initialized local instances. Live setters/load callbacks can read the
        // unfinished world or leave a mod's old cached inventory attached to the new saved NBT.
        for(var prepared:preparedInventories)chunk.setBlockEntity(prepared);
        var light=level.getChunkSource().getLightEngine();
        for(var change:blocks.entrySet()){
            BlockPos pos=change.getKey();BlockState after=change.getValue();int sectionIndex=chunk.getSectionIndex(pos.getY());
            var section=chunk.getSection(sectionIndex);boolean wasEmpty=section.hasOnlyAir();
            section.setBlockState(pos.getX()&15,pos.getY()&15,pos.getZ()&15,after);
            for(var height:chunk.getHeightmaps())height.getValue().update(pos.getX()&15,pos.getY(),pos.getZ()&15,after);
            if(wasEmpty!=section.hasOnlyAir())light.updateSectionStatus(net.minecraft.core.SectionPos.of(pos),section.hasOnlyAir());
            light.checkBlock(pos);
        }
        // These explicitly marked addon supplies use bounded local rolls, never vanilla loot
        // functions that can request terrain. Save their contents/completion with this chunk.
        for(var supply:terrain.supplies()){
            net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity container=supply.trapped()
                ?new net.minecraft.world.level.block.entity.TrappedChestBlockEntity(supply.pos(),supply.state())
                :new BarrelBlockEntity(supply.pos(),supply.state());
            ParallelRuinLoot.prepare(container,supply.seed(),supply.profile());
            ParallelRuinLoot.materializeNew(container,options.ruinRareChance(),supply.featuredCache());
            chunk.setBlockEntity(container);
        }
        for(var fixture:terrain.fixtures())
            chunk.setBlockEntity(ParallelRuinSpawners.create(themeScan,fixture.pos(),fixture.seed()));
        cn.zzydd.ricktechnology.addon.parallel.structure.ParallelStructures.commit(chunk,terrain.structures());
        if(child==UniverseDimension.NETHER) {
            var decision=cn.zzydd.ricktechnology.addon.parallel.nether.ParallelNetherRuins.prepared(level,entry,chunk.getPos());
            cn.zzydd.ricktechnology.addon.parallel.nether.ParallelNetherRuins.commit(chunk,entry,state,decision,options.ruinRareChance());
        }
        state.putInt("version",VERSION);state.putBoolean("base",base);state.putBoolean("oresChecked",true);
        if(complete)state.putBoolean("complete",true);
        chunk.setUnsaved(true);
        Diagnostics.info("PARALLEL_CHUNK_INITIALIZED","universe",entry.address(),"chunk",chunk.getPos(),"base",base,
            "containers",inventory.size(),"preservedModData",plan.preserved(),"oreRemoved",removed.size(),"ruined",ruined,
            "mirrorStockRoots",plan.limitedRoots(),"equipmentRemoved",plan.equipmentRemoved(),"excessRemoved",plan.excessRemoved(),
            "theme",entry.theme(),"themeBlocks",terrain.blocks().size(),"warSite",terrain.sites(),"supplies",terrain.supplies().size(),
            "spawners",terrain.fixtures().size(),"origin",entry.kind(),"oreRetention",OrePolicy.retention(entry.kind(),options));
        return new Result(false,base,inventory.size(),removed.size(),ruined);
    }
    public static boolean baseContainer(BlockState state){
        return state.getBlock() instanceof ChestBlock||state.getBlock() instanceof BarrelBlock
            ||state.getBlock() instanceof ShulkerBoxBlock||state.getBlock() instanceof EnderChestBlock;
    }
    public static boolean powered(BlockState state){
        Block block=state.getBlock();
        if(state.is(Blocks.REDSTONE_BLOCK))return true;
        if(block instanceof RedStoneWireBlock)return state.getValue(BlockStateProperties.POWER)>0;
        if(block instanceof RedstoneTorchBlock)return state.getValue(BlockStateProperties.LIT);
        if(block instanceof DiodeBlock||block instanceof LeverBlock||block instanceof ButtonBlock
                ||block instanceof BasePressurePlateBlock||block instanceof ObserverBlock
                ||block instanceof TripWireHookBlock||block instanceof PoweredRailBlock)
            return state.hasProperty(BlockStateProperties.POWERED)&&state.getValue(BlockStateProperties.POWERED)
                ||state.hasProperty(BlockStateProperties.POWER)&&state.getValue(BlockStateProperties.POWER)>0;
        return false;
    }
    public static boolean buildingMaterial(BlockState state){
        if(state.hasBlockEntity())return false;
        var id=BuiltInRegistries.BLOCK.getKey(state.getBlock());if(!id.getNamespace().equals("minecraft"))return false;
        String name=id.getPath();
        return name.endsWith("_planks")||name.endsWith("_bricks")||state.getBlock() instanceof StairBlock
            ||state.getBlock() instanceof SlabBlock||state.is(Blocks.BRICKS)||state.is(Blocks.COBBLESTONE)
            ||state.is(Blocks.MOSSY_COBBLESTONE)||state.is(Blocks.GLASS)||state.is(Blocks.GLASS_PANE);
    }
    public static BlockState ruin(BlockState source,UniverseCatalog.Theme theme,double chance,RandomGenerator random){
        if(theme==UniverseCatalog.Theme.PRISTINE)return source;
        return ruin(source,theme,chance,random.nextDouble(),random.nextDouble());
    }
    private static BlockState ruin(BlockState source,UniverseCatalog.Theme theme,double chance,double gate,double effect){
        if(theme==UniverseCatalog.Theme.PRISTINE||gate>=chance)return source;
        if(theme==UniverseCatalog.Theme.WAR){
            if(effect<.65)return Blocks.AIR.defaultBlockState();
            return weather(source);
        }
        if(source.is(Blocks.GLASS)||source.is(Blocks.GLASS_PANE))return Blocks.AIR.defaultBlockState();
        if(effect<.5)return Blocks.COBWEB.defaultBlockState();
        if(effect<.75)return ParallelThemeTerrain.overgrown(source);
        return Blocks.AIR.defaultBlockState();
    }
    public static BlockState weather(BlockState source){
        Block replacement=source.is(Blocks.STONE_BRICKS)?Blocks.CRACKED_STONE_BRICKS:
            source.is(Blocks.STONE_BRICK_STAIRS)?Blocks.MOSSY_STONE_BRICK_STAIRS:
            source.is(Blocks.STONE_BRICK_SLAB)?Blocks.MOSSY_STONE_BRICK_SLAB:
            source.is(Blocks.COBBLESTONE)?Blocks.MOSSY_COBBLESTONE:null;
        if(replacement==null)return source;
        BlockState result=replacement.defaultBlockState();
        for(Property<?> property:source.getProperties())if(result.hasProperty(property))result=copyProperty(source,result,property);
        return result;
    }
    private static <T extends Comparable<T>> BlockState copyProperty(BlockState from,BlockState to,Property<T> property){
        return to.setValue(property,from.getValue(property));
    }
    static boolean rewardContainer(BlockEntity entity){
        return entity instanceof ChestBlockEntity||entity instanceof BarrelBlockEntity||entity instanceof ShulkerBoxBlockEntity;
    }
    /** Linked: MirrorInventories, NaturalContainerLoot and ParallelRuinLoot.
     * Their existing single greenGunChance gate is unchanged; the three outcomes have fixed equal weights. */
    public static ItemStack containerReward(RandomGenerator random){
        return switch(random.nextInt(3)){
            case 0->greenGun(random);
            case 1->new ItemStack(cn.zzydd.ricktechnology.addon.upgrade.UpgradeRegistry.ANTI_CRUSH.get());
            default -> {
                var bottle = new ItemStack(ModItems.GREEN_PORTAL_REAGENT.get());
                ModItems.GREEN_PORTAL_REAGENT.get().initializeFull(bottle);
                yield bottle;
            }
        };
    }
    public static ItemStack greenGun(RandomGenerator random){
        var gun=ModItems.RICK_PORTAL_GUN.get();var tier=gun.tier();
        int capacity=tier.defaultEnergyCapacity(),fluid=tier.defaultFuelCapacity();
        if(capacity<1||fluid<1)throw new IllegalStateException("Invalid effective green gun capacity");
        var stack=new ItemStack(gun);
        PortalGunData.setFluid(stack,1+random.nextInt(Math.min(20,fluid)),tier);
        PortalGunData.setEnergy(stack,random.nextInt((capacity-1)/2+1),tier);
        stack.getOrCreateTag().putUUID(RefundService.GUN_ID,new UUID(random.nextLong(),random.nextLong()));
        return stack;
    }
    /** Supported gun state is local to the new physical copy; ordinary item attributes survive. */
    static void freshMirrorIdentity(ItemStack stack,RandomGenerator random){
        freshMirrorIdentity(stack,random,0,new int[]{LocalInventories.MAX_ITEMS});
    }
    private static void freshMirrorIdentity(ItemStack stack,RandomGenerator random,int depth,int[] budget){
        if(depth>LocalInventories.MAX_DEPTH||--budget[0]<0)
            throw new IllegalArgumentException("Mirrored portable inventory identity budget exceeded");
        if(stack.isEmpty())return;
        if(stack.getItem() instanceof PortalGunItem){
            var tag=stack.getOrCreateTag();
            tag.putUUID(RefundService.GUN_ID,new UUID(random.nextLong(),random.nextLong()));
            for(String key:List.copyOf(tag.getAllKeys()))if(key.startsWith("rick_technology:target_")
                ||key.equals("rick_technology_addon:heat"))tag.remove(key);
            var upgrades=tag.getCompound("rick_technology_addon:upgrades");
            upgrades.remove("weaponNextShot");upgrades.remove("weaponCooldown");
        }
        // Linked: LocalInventories uses the same supported container boundary as reduction/decay.
        var edit=LocalInventories.item(stack);if(edit==null)return;
        for(var view:edit.views())for(var item:view.items())freshMirrorIdentity(item,random,depth+1,budget);
        edit.write();
    }
}
