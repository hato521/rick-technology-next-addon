package cn.zzydd.ricktechnology.addon.portal;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Timing excludes native preparation, I/O, entity movement, and other game work. */
public final class HeightColumnBenchmark {
    public static void main(String[] args)throws Exception {
        NativeHeightFixture.bootstrap();
        var out=new StringBuilder("Native LevelChunk + standing exit grid, microseconds per request, 300 warmup / 1000 samples\n");
        for(int depth:new int[]{0,2,70,256,300}){
            var fixture=NativeHeightFixture.of(-64,384,Blocks.STONE.defaultBlockState());
            for(int y=depth;y<depth+5;y++)HeightColumnTest.layer(fixture,y,Blocks.AIR.defaultBlockState());
            var times=new long[1000];
            for(int i=-300;i<times.length;i++){
                long start=System.nanoTime();
                var r=HeightColumnTest.search(fixture,Direction.NORTH,0,256);
                if(i>=0)times[i]=System.nanoTime()-start;
                assert depth>256?r.rejected():r.y()==depth&&r.matched():r;
            }
            Arrays.sort(times);
            out.append("depth=").append(depth).append(" median=").append(times[500]/1000.)
               .append(" p95=").append(times[949]/1000.).append(" p99=").append(times[989]/1000.).append('\n');
        }
        Files.writeString(Path.of("build/benchmark-height-column.result.txt"),out);
        System.out.print(out);
    }
}
