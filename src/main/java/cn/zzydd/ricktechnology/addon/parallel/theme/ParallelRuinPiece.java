package cn.zzydd.ricktechnology.addon.parallel.theme;

import cn.zzydd.ricktechnology.addon.parallel.ParallelRuinLoot;
import cn.zzydd.ricktechnology.addon.parallel.ParallelRuinLootProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.entity.TrappedChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Atomic local piece shared by ruins and graves. ParallelThemeTerrain validates the
 * entire proposal before adding it; ParallelChunkRules later materializes marked loot. */
final class ParallelRuinPiece {
    final Map<BlockPos,BlockState> blocks=new LinkedHashMap<>();
    final List<ParallelThemeTerrain.SupplySite> supplies=new ArrayList<>();
    final List<ParallelThemeTerrain.SpawnerSite> fixtures=new ArrayList<>();
    cn.zzydd.ricktechnology.addon.parallel.structure.ParallelStructures.Site site;

    void identify(cn.zzydd.ricktechnology.addon.parallel.structure.ParallelStructureKind kind,BlockPos locator){
        site=new cn.zzydd.ricktechnology.addon.parallel.structure.ParallelStructures.Site(kind,locator,
            net.minecraft.world.level.levelgen.structure.BoundingBox.encapsulatingPositions(blocks.keySet()).orElseThrow());
    }

    void put(int x,int y,int z,BlockState state){blocks.put(new BlockPos(x,y,z),state);}

    void container(int x,int y,int z,long seed,boolean buried,ParallelRuinLootProfile profile){
        container(x,y,z,seed,buried,profile,false);
    }
    void container(int x,int y,int z,long seed,boolean buried,ParallelRuinLootProfile profile,boolean featuredCache){
        BlockPos pos=new BlockPos(x,y,z);
        boolean trapped=ParallelThemeTerrain.unit(seed^0x5452415043484553L)<.03;
        BlockState state=(trapped?Blocks.TRAPPED_CHEST:Blocks.BARREL).defaultBlockState();
        supplies.add(new ParallelThemeTerrain.SupplySite(pos,trapped,seed,profile,featuredCache));blocks.put(pos,state);
        // The chest weakly powers the TNT directly underneath. Vanilla TNT explosions
        // then prime the surrounding eight blocks; no custom tick/explosion logic.
        if(trapped)for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++)
            put(x+dx,y-1,z+dz,Blocks.TNT.defaultBlockState());
        if(!buried)put(x,y+1,z,Blocks.AIR.defaultBlockState());
    }

    void spawner(int x,int y,int z,long seed){
        BlockPos pos=new BlockPos(x,y,z);
        blocks.put(pos,Blocks.SPAWNER.defaultBlockState());
        fixtures.add(new ParallelThemeTerrain.SpawnerSite(pos,seed));
    }

    List<ParallelThemeTerrain.Change> changes(){
        return blocks.entrySet().stream().map(e->new ParallelThemeTerrain.Change(e.getKey(),e.getValue(),true)).toList();
    }
}
