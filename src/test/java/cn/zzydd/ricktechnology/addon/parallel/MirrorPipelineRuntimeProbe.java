package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.block.entity.AetherCrystalGeneratorBlockEntity;
import cn.zzydd.mcmod.rick_technology.registry.ModBlocks;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Real Forge pre-publication/import/persistence test with the real ore and container rules. */
public final class MirrorPipelineRuntimeProbe {
    public static final UUID ID=UUID.fromString(System.getProperty("parallel.pipelineId","7192ff6f-d572-4f81-8cab-ab0459b604a2"));
    private static final BlockPos PLAYER_CHEST=new BlockPos(6,150,2);
    private static final BlockPos CHEST=new BlockPos(2,150,2),BUILD=new BlockPos(3,155,3);
    public static CompletableFuture<Void> run(MinecraftServer server)throws Exception {
        Path root=root(server),result=root.resolve("probe-result.dat");
        var capture=new MirrorSourceCapture(server.overworld(),root);
        if(Files.exists(result))return reopen(server,capture,NbtIo.readCompressed(result.toFile()),"PROCESS_RESTART");
        var source=server.overworld();source.setBlock(CHEST,Blocks.CHEST.defaultBlockState(),3);
        ((ChestBlockEntity)source.getBlockEntity(CHEST)).setItem(0,new ItemStack(Items.DIAMOND,64));
        source.setBlock(PLAYER_CHEST,Blocks.CHEST.defaultBlockState(),3);
        var playerChest=(ChestBlockEntity)source.getBlockEntity(PLAYER_CHEST);
        ContainerProvenance.player(playerChest);
        playerChest.setItem(0,new ItemStack(Items.DIAMOND,64));
        for(int x=0;x<8;x++)for(int z=0;z<8;z++)source.setBlock(new BlockPos(x,140,z),Blocks.DIAMOND_ORE.defaultBlockState(),3);
        var frozen=capture.freezeInitial(new ChunkPos(0,0));
        ((ChestBlockEntity)source.getBlockEntity(CHEST)).setItem(0,new ItemStack(Items.DIAMOND,7));
        return frozen.thenComposeAsync(ignored->{
            try{return load(mount(server,capture,true));}catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        },server).thenComposeAsync(chunk->{
            var level=(ServerLevel)chunk.getLevel();
            require(ParallelChunkState.state(chunk).getBoolean("complete"),"initialized before FULL delivery");
            require(ParallelChunkState.state(chunk).getBoolean("mirrored"),"source provenance retained");
            int ore=ores(chunk);require(ore<20&&ore>0,"dense ores reduced once");
            require(ores(source.getChunkAt(CHEST))==64,"source ore blocks unchanged");
            var chest=(ChestBlockEntity)chunk.getBlockEntity(CHEST);
            checkOrdinary64(ID,CHEST,chest.getItem(0),Items.DIAMOND);
            int quantity=chest.getItem(0).getCount();
            var limited=((ChestBlockEntity)chunk.getBlockEntity(PLAYER_CHEST)).getItem(0);
            require(limited.is(Items.DIAMOND)&&limited.getCount()==8&&playerChest.getItem(0).getCount()==64,
                "player stock capped independently, source intact");
            System.out.println("MIRROR_STOCK_PASS ordinary="+quantity+" player="+limited.getCount());
            require(((ChestBlockEntity)source.getBlockEntity(CHEST)).getItem(0).getCount()==7,"source inventory untouched");
            var remote=new ChunkPos(100,100);
            require(source.getChunkSource().getChunkNow(remote.x,remote.z)==null,"Far source starts unloaded");
            var far=level.getChunk(remote.x,remote.z);
            require(ParallelChunkState.state(far).getBoolean("complete"),"Synchronous far-Tc generation completes through the bounded capture queue");
            require(source.getChunkSource().getChunkNow(remote.x,remote.z)==null,"Far Tc never loads the source world");
            level.setBlock(BUILD,Blocks.GOLD_BLOCK.defaultBlockState(),3);
            CompoundTag expected=new CompoundTag();expected.putInt("Ore",ore);expected.putInt("Quantity",quantity);
            try {
                WorldMountAdapter.close(server,ID);WorldMountAdapter.atomicWrite(result,expected);
                return reopen(server,new MirrorSourceCapture(source,root),expected,"REMOUNT");
            }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        },server);
    }
    private static CompletableFuture<Void> reopen(MinecraftServer server,MirrorSourceCapture capture,CompoundTag expected,String label) {
        try {
            return load(mount(server,capture,false)).thenAcceptAsync(chunk->{
                require(chunk.getBlockState(BUILD).is(Blocks.GOLD_BLOCK),"target player construction preserved");
                require(ParallelChunkState.state(chunk).getBoolean("complete"),"completion marker reloaded");
                require(ores(chunk)==expected.getInt("Ore"),"no second ore reduction");
                require(((ChestBlockEntity)chunk.getBlockEntity(CHEST)).getItem(0).getCount()==expected.getInt("Quantity"),"no copied or rerolled inventory");
                require(((ChestBlockEntity)chunk.getBlockEntity(PLAYER_CHEST)).getItem(0).getCount()==8,"no second player stock reduction");
                try{WorldMountAdapter.close(server,ID);}catch(Exception failure){throw new RuntimeException(failure);}
                System.out.println("MIRROR_PIPELINE_"+label+"_PASS");
            },server);
        }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
    }
    private static ServerLevel mount(MinecraftServer server,MirrorSourceCapture capture,boolean create)throws Exception {
        var entry=new UniverseCatalog.Entry(ID,"TEST-7192",ID,UniverseCatalog.Kind.MIRROR,server.overworld().getSeed(),
            UniverseCatalog.Theme.PRISTINE,UniverseCatalog.State.READY,false,false,0);
        return WorldMountAdapter.mount(server,ID,entry.seed(),root(server),create,
            level->MirrorChunkPipeline.attach(level,entry,UniverseOptions.DEFAULTS,root(server),capture,(pos,radius)->true));
    }
    private static CompletableFuture<LevelChunk> load(ServerLevel level){
        return level.getChunkSource().getChunkFuture(0,0,ChunkStatus.FULL,true).thenApply(value->(LevelChunk)value.left().orElseThrow(()->new AssertionError(value.right().orElseThrow().toString())));
    }
    private static int ores(LevelChunk chunk){int n=0;for(int x=0;x<8;x++)for(int z=0;z<8;z++)if(chunk.getBlockState(new BlockPos(x,140,z)).is(Blocks.DIAMOND_ORE))n++;return n;}
    private static Path root(MinecraftServer server){return server.getWorldPath(LevelResource.ROOT).resolve("rick_technology_addon/universes").resolve(ID.toString());}
    // 普通容器先按固定种子决定整箱是否出现。64 件按 80% 保留后必触顶，玩家箱另验 8 件限额。
    static void checkOrdinary64(UUID id, BlockPos pos, ItemStack stack, net.minecraft.world.item.Item item) {
        long salt=id.getMostSignificantBits()^id.getLeastSignificantBits()^new ChunkPos(pos).toLong();
        boolean kept=new java.util.Random(salt^pos.asLong()^0x41C64E6DL).nextDouble()<UniverseOptions.DEFAULTS.ordinaryContainerChance();
        int expected=kept?UniverseOptions.DEFAULTS.ordinaryItemCap():0;
        int actual=stack.is(item)?stack.getCount():0;
        require(actual==expected,"ordinary 64 import at "+pos+" expected="+expected+" actual="+actual);
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}

    /** Actual private-core machine, through the same serialized source and FULL publication path as gameplay. */
    public static CompletableFuture<Void> runMachine(MinecraftServer server)throws Exception {
        return Machine.run(server);
    }

    public static CompletableFuture<Void> runMachineTick(MinecraftServer server)throws Exception {
        return Machine.tick(server);
    }

    private static final class Machine {
        private static final UUID ID=UUID.fromString(System.getProperty("parallel.machineId","2fae4b80-a490-4671-9af2-875d9f515a29"));
        private static final BlockPos POS=new BlockPos(50,150,18),BUILD=new BlockPos(52,155,20);
        private static final ChunkPos CHUNK=new ChunkPos(POS);

        private static CompletableFuture<Void> tick(MinecraftServer server)throws Exception {
            var source=server.overworld();
            source.setBlock(POS,ModBlocks.AETHER_CRYSTAL_GENERATOR.get().defaultBlockState(),3);
            var capture=new MirrorSourceCapture(source,root(server));
            return capture.freezeInitial(CHUNK).thenAcceptAsync(ignored->{
                try {
                    var level=mount(server,capture,true);
                    var player=new net.minecraftforge.common.util.FakePlayer(source,
                        new com.mojang.authlib.GameProfile(UUID.randomUUID(),"MachineTick"));
                    player.setServerLevel(level);
                    player.setPos(POS.getX()+.5,POS.getY()+1,POS.getZ()+.5);
                    player.doTick();
                    require(player.serverLevel()==level,"supported machine must allow the normal player tick");
                    var zombie=new net.minecraft.world.entity.monster.Zombie(level);
                    zombie.setNoAi(true);
                    zombie.setPos(POS.getX()+.5,POS.getY()+1,POS.getZ()+.5);
                    level.tickNonPassenger(zombie);
                    require(generator(level.getChunkAt(POS))!=null,"player and entity ticks load real machine terrain");
                    WorldMountAdapter.close(server,ID);
                    System.out.println("MIRROR_MACHINE_PLAYER_ENTITY_TICK_PASS");
                } catch(Exception failure){throw new RuntimeException(failure);}
            },server);
        }

        private static CompletableFuture<Void> run(MinecraftServer server)throws Exception {
            Path directory=root(server),result=directory.resolve("machine-result.dat");
            if(Files.exists(result))return reopen(server,NbtIo.readCompressed(result.toFile()),"PROCESS_RESTART");
            var source=server.overworld();
            source.setBlock(POS,ModBlocks.AETHER_CRYSTAL_GENERATOR.get().defaultBlockState(),3);
            var original=generator(source.getChunkAt(POS));
            original.restoreStoredState(AetherCrystalGeneratorBlockEntity.capacity(),AetherCrystalGeneratorBlockEntity.maxFuelEnergy());
            original.items().setStackInSlot(0,new ItemStack(ModItems.AETHER_CRYSTAL.get(),64));
            var capture=new MirrorSourceCapture(source,directory);
            var frozen=capture.freezeInitial(CHUNK);
            // The immutable snapshot must retain 64; the live source deliberately changes after T0.
            original.items().setStackInSlot(0,new ItemStack(ModItems.AETHER_CRYSTAL.get(),7));
            CompoundTag sourceExpected=original.saveWithFullMetadata();
            return frozen.thenComposeAsync(ignored->{
                try{return load(mount(server,capture,true));}
                catch(Exception failure){return CompletableFuture.failedFuture(failure);}
            },server).thenComposeAsync(chunk->{
                var target=generator(chunk);
                require(ParallelChunkState.state(chunk).getBoolean("complete"),"machine chunk is initialized before FULL publication");
                require(ParallelChunkState.state(chunk).getBoolean("mirrored"),"machine chunk retains mirror provenance");
                require(target.getEnergyStored()==sourceExpected.getInt("Energy"),"generator FE buffer is preserved");
                require(target.burnTimeRemaining()==sourceExpected.getInt("FuelEnergy"),"generator active fuel energy is preserved");
                checkOrdinary64(ID,POS,target.items().getStackInSlot(0),ModItems.AETHER_CRYSTAL.get());
                require(sourceExpected.equals(original.saveWithFullMetadata()),"mirroring leaves source machine and inventory unchanged");
                int imported=target.items().getStackInSlot(0).getCount();
                // A normal edit after publication must survive remount/restart without a second reduction.
                target.items().setStackInSlot(0,new ItemStack(ModItems.AETHER_CRYSTAL.get(),23));
                var level=(ServerLevel)chunk.getLevel();
                level.setBlock(BUILD,Blocks.GOLD_BLOCK.defaultBlockState(),3);
                CompoundTag expected=target.saveWithFullMetadata();expected.putInt("ImportedFuelCount",imported);
                try {
                    WorldMountAdapter.close(server,ID);Files.createDirectories(directory);
                    NbtIo.writeCompressed(expected,result.toFile());
                    return reopen(server,expected,"REMOUNT");
                }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
            },server);
        }

        private static CompletableFuture<Void> reopen(MinecraftServer server,CompoundTag expected,String label) {
            try {
                return load(mount(server,new MirrorSourceCapture(server.overworld(),root(server)),false)).thenAcceptAsync(chunk->{
                    var target=generator(chunk);
                    require(chunk.getBlockState(BUILD).is(Blocks.GOLD_BLOCK),"machine world keeps player construction");
                    require(target.items().getStackInSlot(0).getCount()==23,"post-import machine inventory is neither refilled nor reduced again");
                    require(target.getEnergyStored()==expected.getInt("Energy"),"machine FE survives reload");
                    require(target.burnTimeRemaining()==expected.getInt("FuelEnergy"),"machine fuel energy survives reload");
                    require(ParallelChunkState.state(chunk).getBoolean("complete"),"machine completion marker survives reload");
                    try{WorldMountAdapter.close(server,ID);}catch(Exception failure){throw new RuntimeException(failure);}
                    System.out.println("MIRROR_MACHINE_"+label+"_PASS importedFuel="+expected.getInt("ImportedFuelCount"));
                },server);
            }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        }

        private static ServerLevel mount(MinecraftServer server,MirrorSourceCapture capture,boolean create)throws Exception {
            var entry=new UniverseCatalog.Entry(ID,"MACHINE",ID,UniverseCatalog.Kind.MIRROR,server.overworld().getSeed(),
                UniverseCatalog.Theme.PRISTINE,UniverseCatalog.State.READY,false,false,0);
            boolean fresh=create&&!Files.exists(WorldMountAdapter.metadata(root(server),UniverseDimension.OVERWORLD));
            return WorldMountAdapter.mount(server,ID,entry.seed(),root(server),fresh,
                level->MirrorChunkPipeline.attach(level,entry,UniverseOptions.DEFAULTS,root(server),capture,(pos,radius)->true));
        }
        private static CompletableFuture<LevelChunk> load(ServerLevel level) {
            return level.getChunkSource().getChunkFuture(CHUNK.x,CHUNK.z,ChunkStatus.FULL,true)
                .thenApply(value->(LevelChunk)value.left().orElseThrow(()->new AssertionError(value.right().orElseThrow().toString())));
        }
        private static AetherCrystalGeneratorBlockEntity generator(LevelChunk chunk) {
            var entity=chunk.getBlockEntity(POS);
            require(entity instanceof AetherCrystalGeneratorBlockEntity,"real Rick Technology generator survives source import");
            return (AetherCrystalGeneratorBlockEntity)entity;
        }
        private static Path root(MinecraftServer server) {
            return server.getWorldPath(LevelResource.ROOT).resolve("machine-probe").resolve(ID.toString());
        }
    }
}
