package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.SharedConstants;
import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import java.util.Random;

public final class ParallelChunkRulesTest {
    // Explicit historical policy keeps this existing behavior fixture independent of changed defaults.
    private static final UniverseOptions POLICY=new UniverseOptions(16,2,32768,4096,20,2,30,.5,
        .50,.10,.002,java.util.Set.of(),.005,.025,.10,.20,cn.zzydd.ricktechnology.addon.config.MirrorCaptureOptions.DEFAULTS);
    private static final Random ZERO=new Random(){@Override public double nextDouble(){return 0;}};
    public static void main(String[] args){
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        assert !ParallelChunkRules.powered(Blocks.FURNACE.defaultBlockState().setValue(BlockStateProperties.LIT,true));
        assert !ParallelChunkRules.powered(Blocks.REDSTONE_WIRE.defaultBlockState());
        assert ParallelChunkRules.powered(Blocks.REDSTONE_WIRE.defaultBlockState().setValue(BlockStateProperties.POWER,1));
        assert ParallelChunkRules.powered(Blocks.REDSTONE_BLOCK.defaultBlockState());
        assert ParallelChunkRules.baseContainer(Blocks.ENDER_CHEST.defaultBlockState());
        assert !ParallelChunkRules.baseContainer(Blocks.HOPPER.defaultBlockState());
        assert !ParallelChunkRules.buildingMaterial(Blocks.STONE.defaultBlockState());
        assert !ParallelChunkRules.buildingMaterial(Blocks.OAK_LOG.defaultBlockState());
        assert !ParallelChunkRules.buildingMaterial(Blocks.CHEST.defaultBlockState());
        assert ParallelChunkRules.buildingMaterial(Blocks.OAK_PLANKS.defaultBlockState());
        assert ParallelChunkRules.buildingMaterial(Blocks.STONE_BRICKS.defaultBlockState());
        assert ParallelChunkRules.ruin(Blocks.STONE_BRICKS.defaultBlockState(),UniverseCatalog.Theme.PRISTINE,1,ZERO).is(Blocks.STONE_BRICKS);
        assert ParallelChunkRules.ruin(Blocks.STONE_BRICKS.defaultBlockState(),UniverseCatalog.Theme.WAR,0,ZERO).is(Blocks.STONE_BRICKS);
        assert ParallelChunkRules.ruin(Blocks.STONE_BRICKS.defaultBlockState(),UniverseCatalog.Theme.WAR,1,ZERO).isAir();
        var stairs=Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED,true);
        assert ParallelChunkRules.weather(stairs).is(Blocks.MOSSY_STONE_BRICK_STAIRS);
        assert ParallelChunkRules.weather(stairs).getValue(BlockStateProperties.WATERLOGGED):"Weathering preserves compatible state";
        plainInventories();
        System.out.println("PASS chunk rules: static base evidence, natural terrain excluded, single ruin gate and state-preserving weathering");
    }
    private static void plainInventories(){
        for(BlockEntity entity:java.util.List.of(new ChestBlockEntity(BlockPos.ZERO,Blocks.CHEST.defaultBlockState()),
                new BarrelBlockEntity(BlockPos.ZERO,Blocks.BARREL.defaultBlockState()))){
            var container=(Container)entity;container.setItem(0,new ItemStack(Items.DIAMOND,18));
            // Both branches exercise real serialized vanilla inventories with no LootTable.
            // A generated container is natural even beside three containers or powered redstone.
            for(boolean chunkBase:new boolean[]{true,false}){
            boolean absent=false,survived=false;
            for(long salt=0;salt<100000&&!(absent&&survived);salt+=1009){
                var plan=MirrorInventories.plan(null,java.util.List.of(entity),false,POLICY,chunkBase,salt);
                assert plan.changes().size()==1:"Plain generated chest/barrel participates without a loot table or base";
                var saved=plan.changes().get(0).data();
                var items=saved.getList("Items",10);
                int count=0;
                for(int index=0;index<items.size();index++){
                    ItemStack stack=ItemStack.of(items.getCompound(index));
                    if(stack.is(Items.DIAMOND))count+=stack.getCount();
                }
                assert count==0||count==9:"Ordinary serialized inventory has a 90% appearance gate and this fixture's custom 50% quantity";
                assert ContainerProvenance.decode(saved.getByte(ContainerProvenance.KEY))==ContainerProvenance.Origin.NATURAL:
                    "Unpublished generation supplies natural provenance, independent of legacy chunk evidence";
                absent|=count==0;survived|=count==9;
                assert container.getItem(0).getCount()==18:"Planning never changes source inventory";
            }
            assert absent&&survived:"Deterministic fixtures cover both survival outcomes";
            }
        }
        var lazy=new ChestBlockEntity(BlockPos.ZERO,Blocks.CHEST.defaultBlockState());
        lazy.setLootTable(new ResourceLocation("minecraft","chests/shipwreck_map"),17);
        assert MirrorInventories.plan(null,java.util.List.of(lazy),false,POLICY,false,0).changes().isEmpty();
        assert lazy.saveWithFullMetadata().contains("LootTable"):"Unopened exploration loot remains deferred";
    }
}
