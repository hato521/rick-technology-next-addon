package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.block.entity.SubAetherEmitterBlockEntity;
import cn.zzydd.mcmod.rick_technology.registry.ModBlocks;
import cn.zzydd.mcmod.rick_technology.world.SubAetherInterference;
import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;

/** Broad native-load fixture, deliberately containing unknown keys that must survive verbatim. */
public final class ModCompatibilityRuntimeProbe {
    private static final UUID ID=UUID.fromString(System.getProperty("parallel.compatibilityId","4300d8e0-0c63-4b16-ac49-55f856e2d790"));
    private static final ChunkPos CHUNK=new ChunkPos(24,20);
    private static final BlockPos CONTAINER=new BlockPos(386,150,322),HANDLER=new BlockPos(388,150,322),
        PRIVATE=new BlockPos(390,150,322),EMITTER=new BlockPos(392,150,322);
    private ModCompatibilityRuntimeProbe() {}

    public static CompletableFuture<Void> run(MinecraftServer server)throws Exception {
        Path result=root(server).resolve("compatibility-result.dat");
        if(Files.exists(result))return reopen(server,NbtIo.readCompressed(result.toFile()),"PROCESS_RESTART");
        ServerLevel source=server.overworld();setupSource(source);
        var original=newEntity(source,11);require(source.addFreshEntity(original),"source mod entity added normally");
        CompoundTag expected=new CompoundTag();expected.putUUID("SourceEntity",original.getUUID());
        var capture=new MirrorSourceCapture(source,root(server));
        var frozen=capture.freezeInitial(CHUNK);
        container(source).setItem(0,new ItemStack(Items.DIAMOND,7));
        handler(source).items.setStackInSlot(0,new ItemStack(Items.DIAMOND,7));
        hidden(source).privateVault.putInt("Count",19);hidden(source).setChanged();
        return frozen.thenComposeAsync(ignored->{
            try {return load(mount(server,capture,true));}
            catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        },server).thenComposeAsync(chunk->checkFirst(server,chunk,expected),server).thenComposeAsync(ignored->{
            try {
                NbtIo.writeCompressed(expected,result.toFile());
                return reopen(server,expected,"REMOUNT");
            }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
        },server);
    }
    private static void setupSource(ServerLevel source) {
        source.setBlock(CONTAINER,ModCompatibilityFixtures.CONTAINER_BLOCK.get().defaultBlockState(),3);
        source.setBlock(HANDLER,ModCompatibilityFixtures.HANDLER_BLOCK.get().defaultBlockState(),3);
        source.setBlock(PRIVATE,ModCompatibilityFixtures.PRIVATE_BLOCK.get().defaultBlockState(),3);
        source.setBlock(EMITTER,ModBlocks.SUB_AETHER_EMITTER.get().defaultBlockState(),3);
        container(source).setItem(0,new ItemStack(Items.DIAMOND,64));
        handler(source).items.setStackInSlot(0,new ItemStack(Items.DIAMOND,64));
        ContainerProvenance.player(container(source));ContainerProvenance.player(handler(source));
        hidden(source).privateVault=payload(64);
        for(BlockPos pos:new BlockPos[]{CONTAINER,HANDLER,PRIVATE}) {
            var machine=(ModCompatibilityFixtures.Machine)source.getBlockEntity(pos);
            machine.payload=payload(73);ModCompatibilityFixtures.capability(machine).data=payload(83);machine.setChanged();
        }
        var chunk=source.getChunkAt(CONTAINER);
        ModCompatibilityFixtures.capability(chunk).data=payload(97);chunk.setUnsaved(true);
        CompoundTag inactive=new CompoundTag();inactive.putInt("Radius",8);inactive.putInt("RedstoneMode",0);
        source.getBlockEntity(EMITTER).load(inactive);
    }
    private static CompletableFuture<Void> checkFirst(MinecraftServer server,LevelChunk chunk,CompoundTag expected) {
        ServerLevel level=(ServerLevel)chunk.getLevel(),source=server.overworld();
        require(ParallelChunkState.state(chunk).getBoolean("complete"),"registered mod machines publish complete chunks");
        int containerCount=container(level).getItem(0).getCount(),handlerCount=handler(level).items.getStackInSlot(0).getCount();
        require(containerCount==19||containerCount==20,"standard PLAYER Container uses current 30% retention on first import");
        require(handlerCount==19||handlerCount==20,"standard PLAYER ItemStackHandler uses current 30% retention on first import");
        require(hidden(level).privateVault.equals(payload(64)),"unknown private inventory preserved verbatim");
        require(container(source).getItem(0).getCount()==7&&handler(source).items.getStackInSlot(0).getCount()==7,
            "source exposed inventories are untouched");
        require(hidden(source).privateVault.getInt("Count")==19,"source private inventory is untouched");
        checkNativeData(level,false);
        require(level.getEntity(expected.getUUID("SourceEntity"))==null,"existing source entity was not cloned");
        var entity=newEntity(level,101);require(level.addFreshEntity(entity),"mod entity can spawn in mirror");
        expected.putUUID("TargetEntity",entity.getUUID());
        level.setChunkForced(CHUNK.x,CHUNK.z,true);
        return await(server,()->container(level).loads>0&&container(level).runtimeTicks>0&&entity.persistedTicks>0,
            "normal block entity onLoad and machine/entity ticks").whenComplete((ignored,failure)->{
                if(failure!=null)System.out.println("MOD_COMPATIBILITY_TICK_STATE loads="+container(level).loads+" machineTicks="+container(level).runtimeTicks+" entityTicks="+entity.persistedTicks);
            }).thenRunAsync(()->{
                require(entity.joins>0,"native EntityJoinLevelEvent delivered");
                require(entity.payload.equals(payload(101)),"mod entity custom state survives normal ticking");
                require(ModCompatibilityFixtures.capability(entity).data.equals(payload(113)),"entity capability intact during ticking");
                emitterIsolation(level,source);
                container(level).setItem(0,new ItemStack(Items.DIAMOND,23));
                handler(level).items.setStackInSlot(0,new ItemStack(Items.DIAMOND,29));
                hidden(level).privateVault.putInt("Count",31);hidden(level).setChanged();
                for(BlockPos pos:new BlockPos[]{CONTAINER,HANDLER,PRIVATE}) {
                    var machine=(ModCompatibilityFixtures.Machine)level.getBlockEntity(pos);
                    machine.payload.putBoolean("PlayerEdit",true);machine.setChanged();
                }
                expected.putInt("EntityTicks",entity.persistedTicks);
                close(server,level);
                System.out.println("MOD_COMPATIBILITY_IMPORT_TICK_PASS");
            },server);
    }
    private static CompletableFuture<Void> reopen(MinecraftServer server,CompoundTag expected,String label) {
        try {
            return load(mount(server,new MirrorSourceCapture(server.overworld(),root(server)),false)).thenComposeAsync(chunk->{
                var level=(ServerLevel)chunk.getLevel();level.setChunkForced(CHUNK.x,CHUNK.z,true);
                return await(server,()->level.getEntity(expected.getUUID("TargetEntity")) instanceof ModCompatibilityFixtures.FixtureEntity,
                    "saved mod entity loads from independent entity region").thenRunAsync(()->{
                    require(container(level).getItem(0).getCount()==23,"Container player edits never reduced again");
                    require(handler(level).items.getStackInSlot(0).getCount()==29,"handler player edits never reduced again");
                    require(hidden(level).privateVault.getInt("Count")==31,"private inventory player edits saved");
                    require(level.getBlockState(EMITTER).isAir(),"removed emitter stays removed");
                    checkNativeData(level,true);
                    var entity=(ModCompatibilityFixtures.FixtureEntity)level.getEntity(expected.getUUID("TargetEntity"));
                    require(entity.payload.equals(payload(101)),"entity custom NBT reloads");
                    require(entity.persistedTicks>=expected.getInt("EntityTicks"),"entity tick state reloads");
                    require(entity.joins>0,"entity reload uses the normal join lifecycle");
                    require(ModCompatibilityFixtures.capability(entity).data.equals(payload(113)),"entity ForgeCaps reloads");
                    close(server,level);System.out.println("MOD_COMPATIBILITY_"+label+"_PASS");
                },server);
            },server);
        }catch(Exception failure){return CompletableFuture.failedFuture(failure);}
    }
    private static void checkNativeData(ServerLevel level,boolean edited) {
        CompoundTag wanted=payload(73);if(edited)wanted.putBoolean("PlayerEdit",true);
        for(BlockPos pos:new BlockPos[]{CONTAINER,HANDLER,PRIVATE}) {
            var machine=(ModCompatibilityFixtures.Machine)level.getBlockEntity(pos);
            require(machine.payload.equals(wanted),"unknown owner/network/dimension machine NBT preserved at "+pos);
            require(ModCompatibilityFixtures.capability(machine).data.equals(payload(83)),"block entity ForgeCaps preserved at "+pos);
            require(machine.saveWithFullMetadata().getCompound("ForgeCaps").contains(ModCompatibilityFixtures.CAP_ID.toString()),
                "capability participates in native block entity serialization");
        }
        require(ModCompatibilityFixtures.capability(level.getChunkAt(CONTAINER)).data.equals(payload(97)),"chunk ForgeCaps preserved");
    }
    private static void emitterIsolation(ServerLevel target,ServerLevel source) {
        var emitter=(SubAetherEmitterBlockEntity)target.getBlockEntity(EMITTER);
        CompoundTag data=emitter.saveWithFullMetadata();data.putInt("Energy",100000);data.putInt("Radius",8);data.putInt("RedstoneMode",0);
        emitter.load(data);SubAetherEmitterBlockEntity.serverTick(target,EMITTER,emitter.getBlockState(),emitter);
        var point=EMITTER.getCenter();
        require(SubAetherInterference.strengthAt(target,point.x,point.y,point.z)==SubAetherInterference.Strength.SUB_AETHER,
            "mirrored core emitter registers and works in its own level");
        require(SubAetherInterference.strengthAt(source,point.x,point.y,point.z)==SubAetherInterference.Strength.NONE,
            "mirrored emitter never interferes with source level");
        target.setBlock(EMITTER,Blocks.AIR.defaultBlockState(),3);
        require(SubAetherInterference.strengthAt(target,point.x,point.y,point.z)==SubAetherInterference.Strength.NONE,
            "native removal unregisters the core emitter");
    }
    private static ModCompatibilityFixtures.FixtureEntity newEntity(ServerLevel level,int value) {
        var entity=new ModCompatibilityFixtures.FixtureEntity(ModCompatibilityFixtures.ENTITY.get(),level);
        entity.setPos(CONTAINER.getX()+.5,CONTAINER.getY()+2,CONTAINER.getZ()+.5);entity.payload=payload(value);
        ModCompatibilityFixtures.capability(entity).data=payload(113);return entity;
    }
    private static CompoundTag payload(int value) {
        var data=new CompoundTag();data.putInt("Count",value);data.putInt("Energy",value*100);
        data.putUUID("Owner",UUID.fromString("7ef21e60-91a8-4c14-8c6d-b9ebc53d87c2"));
        data.putString("Network","private-network-kept-by-native-loader");data.putString("Dimension","minecraft:overworld");
        var nested=new CompoundTag();nested.putLongArray("OpaqueBytes",new long[]{19,-4,Long.MAX_VALUE});data.put("Nested",nested);return data;
    }
    private static ServerLevel mount(MinecraftServer server,MirrorSourceCapture capture,boolean create)throws Exception {
        var entry=new UniverseCatalog.Entry(ID,"COMPATIBILITY",ID,UniverseCatalog.Kind.MIRROR,server.overworld().getSeed(),
            UniverseCatalog.Theme.PRISTINE,UniverseCatalog.State.READY,false,false,0);
        return WorldMountAdapter.mount(server,ID,entry.seed(),root(server),create,
            level->MirrorChunkPipeline.attach(level,entry,UniverseOptions.DEFAULTS,root(server),capture,(pos,radius)->true));
    }
    private static CompletableFuture<LevelChunk> load(ServerLevel level) {
        return level.getChunkSource().getChunkFuture(CHUNK.x,CHUNK.z,ChunkStatus.FULL,true)
            .thenApply(value->(LevelChunk)value.left().orElseThrow(()->new AssertionError(value.right().orElseThrow().toString())));
    }
    private static CompletableFuture<Void> await(MinecraftServer server,BooleanSupplier ready,String description) {
        var result=new CompletableFuture<Void>();
        Consumer<TickEvent.ServerTickEvent> listener=new Consumer<>() {
            private int ticks;
            @Override public void accept(TickEvent.ServerTickEvent event) {
                if(event.phase!=TickEvent.Phase.END||event.getServer()!=server)return;
                try {
                    if(ready.getAsBoolean()){MinecraftForge.EVENT_BUS.unregister(this);result.complete(null);return;}
                    if(++ticks<600)return;
                    throw new AssertionError("Timed out: "+description);
                }catch(Throwable failure){MinecraftForge.EVENT_BUS.unregister(this);result.completeExceptionally(failure);}
            }
        };
        MinecraftForge.EVENT_BUS.addListener(listener);return result;
    }
    private static void close(MinecraftServer server,ServerLevel level) {
        level.setChunkForced(CHUNK.x,CHUNK.z,false);
        try{WorldMountAdapter.close(server,ID);}catch(Exception failure){throw new RuntimeException(failure);}
    }
    private static ModCompatibilityFixtures.ContainerMachine container(ServerLevel level) {
        return (ModCompatibilityFixtures.ContainerMachine)level.getBlockEntity(CONTAINER);
    }
    private static ModCompatibilityFixtures.HandlerMachine handler(ServerLevel level) {
        return (ModCompatibilityFixtures.HandlerMachine)level.getBlockEntity(HANDLER);
    }
    private static ModCompatibilityFixtures.PrivateMachine hidden(ServerLevel level) {
        return (ModCompatibilityFixtures.PrivateMachine)level.getBlockEntity(PRIVATE);
    }
    private static Path root(MinecraftServer server) {return server.getWorldPath(LevelResource.ROOT).resolve("compatibility-probe").resolve(ID.toString());}
    private static void require(boolean condition,String message) {if(!condition)throw new AssertionError(message);}
}
