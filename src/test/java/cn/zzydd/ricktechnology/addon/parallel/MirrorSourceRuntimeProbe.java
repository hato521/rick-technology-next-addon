package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/** Real source reads, pending saves and process restart; no synthetic world fixtures. */
public final class MirrorSourceRuntimeProbe {
    private static final BlockPos CHEST=new BlockPos(2,150,2),REMOTE=new BlockPos(6402,150,6402);
    public static String batch(){
        String value=System.getProperty("parallel.captureId","mirror-capture-probe");
        if(!value.matches("[a-zA-Z0-9_-]{1,64}"))throw new IllegalArgumentException("Invalid capture probe batch");
        return value;
    }
    private static Path root(MinecraftServer server){return server.getWorldPath(LevelResource.ROOT).resolve(batch());}
    public static CompletableFuture<Void> first(MinecraftServer server)throws Exception {
        var source=server.overworld();
        source.setBlock(CHEST,Blocks.CHEST.defaultBlockState(),3);
        var chest=(ChestBlockEntity)source.getBlockEntity(CHEST);
        chest.setItem(0,new ItemStack(Items.DIAMOND,37));
        var capture=new MirrorSourceCapture(source,root(server));
        var sourceChunk=source.getChunkSource().getChunkNow(0,0);
        var type=net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING;
        long[] frozenHeight=sourceChunk.getOrCreateHeightmapUnprimed(type).getRawData().clone();
        var initial=capture.freezeInitial(new ChunkPos(0,0));
        chest.setItem(0,new ItemStack(Items.DIAMOND,3));
        BlockPos high=new BlockPos(7,source.getMaxBuildHeight()-2,7);
        var oldHigh=source.getBlockState(high);source.setBlock(high,Blocks.GOLD_BLOCK.defaultBlockState(),3);
        return initial.thenComposeAsync(ignored->{
            require(capture.initialComplete(),"Entry snapshot manifest complete");
            try(var files=Files.list(root(server).resolve("mirror-source"))){require(files.count()==3,"Only the entry snapshot plus manifest and start marker");}
            catch(Exception failure){throw new RuntimeException(failure);}
            return capture.capture(new ChunkPos(0,0));
        },server).thenComposeAsync(frozen->{
            require(count(frozen.orElseThrow(),CHEST)==37,"T0 preserves unsaved chest state");
            require(java.util.Arrays.equals(frozenHeight,frozen.orElseThrow().getCompound("Heightmaps").getLongArray(type.getSerializationKey())),
                "T0 owns heightmap arrays before asynchronous disk write; later source updates cannot alter them");
            source.setBlock(high,oldHigh,3);
            System.out.println("MIRROR_T0_HEIGHTMAP_ARRAY_ISOLATION_PASS");
            require(chest.getItem(0).getCount()==3,"capture never mutates source inventory");
            frozen.get().getList("block_entities",Tag.TAG_COMPOUND).clear();
            return capture.capture(new ChunkPos(0,0));
        },server).thenComposeAsync(frozen->{
            require(count(frozen.orElseThrow(),CHEST)==37,"callers cannot mutate frozen record");
            source.setBlock(REMOTE,Blocks.CHEST.defaultBlockState(),3);
            ((ChestBlockEntity)source.getBlockEntity(REMOTE)).setItem(0,new ItemStack(Items.EMERALD,23));
            source.save(null,true,false);
            var absent=new ChunkPos(29000,29000);
            require(source.getChunkSource().getChunkNow(absent.x,absent.z)==null,"absent fixture not loaded");
            return capture.capture(absent).thenApply(value->{
                require(value.isEmpty(),"absent source remains missing");return null;
            });
        },server);
    }
    public static CompletableFuture<Void> restart(MinecraftServer server) {
        var source=server.overworld();var pos=new ChunkPos(REMOTE);
        require(source.getChunkSource().getChunkNow(pos.x,pos.z)==null,"remote source remains unloaded after restart");
        var capture=new MirrorSourceCapture(source,root(server));
        return capture.capture(pos).thenAcceptAsync(frozen->{
            require(count(frozen.orElseThrow(),REMOTE)==23,"unloaded disk source captured at Tc");
            require(source.getChunkSource().getChunkNow(pos.x,pos.z)==null,"source disk read never loads source chunk");
        },server);
    }
    private static int count(CompoundTag chunk,BlockPos pos){
        for(Tag tag:chunk.getList("block_entities",Tag.TAG_COMPOUND)){
            CompoundTag be=(CompoundTag)tag;
            if(be.getInt("x")==pos.getX()&&be.getInt("y")==pos.getY()&&be.getInt("z")==pos.getZ())
                return be.getList("Items",Tag.TAG_COMPOUND).getCompound(0).getByte("Count");
        }return -1;
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
