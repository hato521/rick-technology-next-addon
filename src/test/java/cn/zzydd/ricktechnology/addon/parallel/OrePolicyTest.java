package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.core.BlockPos;
import java.util.ArrayList;
import java.util.Random;
import cn.zzydd.ricktechnology.addon.config.UniverseOptions;

public final class OrePolicyTest {
    public static void main(String[] args){
        net.minecraft.SharedConstants.tryDetectVersion();net.minecraft.server.Bootstrap.bootStrap();
        var ores=new ArrayList<BlockPos>();
        for(int x=0;x<8;x++)ores.add(new BlockPos(x,0,0));
        var options=UniverseOptions.DEFAULTS;
        var mirror=UniverseCatalog.Kind.MIRROR;
        assert OrePolicy.retention(mirror,options)==.30;
        assert OrePolicy.retention(UniverseCatalog.Kind.SAME_SEED_FRESH,options)==.50;
        assert OrePolicy.retention(UniverseCatalog.Kind.DIFFERENT_SEED,options)==.65;
        assert OrePolicy.removals(ores,mirror,options,new Random(1)).isEmpty():"Eight ore blocks do not trigger";
        ores.add(new BlockPos(0,1,0));
        assert OrePolicy.removals(ores,mirror,options,constant(.5)).size()==9;
        assert OrePolicy.removals(ores,mirror,options,constant(.70)).isEmpty():"70 percent mirror removal is exclusive";
        assert OrePolicy.removals(ores,UniverseCatalog.Kind.SAME_SEED_FRESH,options,constant(.5)).isEmpty();
        assert OrePolicy.removals(ores,UniverseCatalog.Kind.DIFFERENT_SEED,options,constant(.35)).isEmpty();
        assert OrePolicy.removals(ores,mirror,options,new Random(314)).equals(OrePolicy.removals(ores,mirror,options,new Random(314)));
        var grid=new ArrayList<BlockPos>();
        for(int x=-16;x<16;x++)for(int y=0;y<16;y++)for(int z=0;z<16;z++)grid.add(new BlockPos(x,y,z));
        var a=OrePolicy.removals(grid,mirror,options,new Random(42));
        var b=OrePolicy.removals(grid,UniverseCatalog.Kind.SAME_SEED_FRESH,options,new Random(42));
        var c=OrePolicy.removals(grid,UniverseCatalog.Kind.DIFFERENT_SEED,options,new Random(42));
        assert a.size()>b.size()&&b.size()>c.size()&&a.containsAll(b)&&b.containsAll(c):"Same draws produce nested origin-specific removal sets";
        ores.clear();
        for(int x=0;x<8;x++)ores.add(new BlockPos(x,0,0));
        ores.add(new BlockPos(-1,0,0));ores.add(new BlockPos(8,0,0));
        assert OrePolicy.removals(ores,mirror,options,new Random(1)).isEmpty():"Fixed non-overlapping cells include correct negative division";
        ores.add(new BlockPos(0,8,0));ores.add(new BlockPos(0,0,8));
        assert OrePolicy.removals(ores,mirror,options,new Random(1)).isEmpty():"Y and Z cell borders are independent";
        System.out.println("PASS ore rules: origin-only 30/50/65% retention, threshold 8, deterministic nested removal sets, fixed 8-cubes");
    }
    private static Random constant(double value){return new Random(1){@Override public double nextDouble(){return value;}};}
}
