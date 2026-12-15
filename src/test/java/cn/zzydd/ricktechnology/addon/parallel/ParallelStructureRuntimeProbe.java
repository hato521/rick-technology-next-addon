package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import cn.zzydd.ricktechnology.addon.parallel.structure.*;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Disposable Forge 47.4.27 probe: native registry/dispatcher, all nine real local placements,
 * then unmodified natural terrain through async /locate and a fresh-JVM saved-start check. */
public final class ParallelStructureRuntimeProbe {
    private ParallelStructureRuntimeProbe(){}
    public static CompletableFuture<Void> run(MinecraftServer server)throws Exception{
        String campaign=System.getProperty("parallel.themeId","beta4-locate-release");
        Path marker=server.getWorldPath(LevelResource.ROOT).resolve(campaign+"-locate.dat");
        if(Files.isRegularFile(marker))return reopen(server,NbtIo.readCompressed(marker.toFile()));
        var registry=server.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for(var kind:ParallelStructureKind.values())require(registry.containsKey(kind.id()),"native structure registry "+kind);
        var dispatcher=server.getCommands().getDispatcher();
        var completions=dispatcher.getCompletionSuggestions(dispatcher.parse("locate structure rick_technology_addon:",server.createCommandSourceStack())).join();
        require(completions.getList().stream().filter(s->s.getText().startsWith("rick_technology_addon:")).count()==9,"native completion includes nine ids");
        var denied=new Capture();
        dispatcher.execute("locate structure rick_technology_addon:war_trench",server.createCommandSourceStack().withSource(denied));
        require(denied.keys.contains("message.rick_technology_addon.locate.world"),"source world rejected without search");
        var vanilla=new Capture();
        dispatcher.execute("locate structure minecraft:stronghold",server.createCommandSourceStack().withSource(vanilla));
        require(vanilla.keys.contains("commands.locate.structure.success"),"vanilla stronghold command still returns synchronously");
        System.out.println("STRUCTURE_NATIVE_REGISTRY_COMPLETION_VANILLA_PASS");
        var expected=new CompoundTag();
        CompletableFuture<Void> chain=CompletableFuture.completedFuture(null);
        for(var theme:List.of(UniverseCatalog.Theme.WAR,UniverseCatalog.Theme.DERELICT)){
            UUID id=UUID.nameUUIDFromBytes((campaign+theme).getBytes(StandardCharsets.UTF_8));
            var entry=entry(id,theme);var level=mount(server,entry,true);
            controlled(level,entry);
            var mismatch=new Capture();
            String other=theme==UniverseCatalog.Theme.WAR?"derelict_archive":"war_outpost";
            dispatcher.execute("locate structure rick_technology_addon:"+other,source(server,level,mismatch));
            require(mismatch.keys.contains("message.rick_technology_addon.locate.theme"),"wrong theme rejected");
            chain=chain.thenComposeAsync(ignored->{
                try{
                    int before=level.getChunkSource().getLoadedChunksCount();
                    require(before==0,"natural universe begins with no loaded chunks");
                    var capture=new Capture();
                    dispatcher.execute("locate structure #rick_technology_addon:"+(theme==UniverseCatalog.Theme.WAR?"war_ruins":"derelict_ruins"),source(server,level,capture));
                    require(!capture.result.isDone(),"native command returns before candidate FULL generation");
                    return capture.result.thenComposeAsync(pos->{
                        var at=new ChunkPos(pos);
                        return level.getChunkSource().getChunkFuture(at.x,at.z,ChunkStatus.FULL,true).thenAcceptAsync(value->{
                            var chunk=(LevelChunk)value.left().orElseThrow();
                            checkNatural(chunk,pos);
                            var row=new CompoundTag();row.putUUID("Id",id);row.putString("Theme",theme.name());row.putLong("Pos",pos.asLong());
                            expected.put(theme.name(),row);
                            System.out.println("STRUCTURE_NATURAL_LOCATE_PASS "+theme+" pos="+pos+" chunks="+level.getChunkSource().getLoadedChunksCount());
                        },server);
                    },server);
                }catch(Exception e){return CompletableFuture.failedFuture(e);}
            },server);
        }
        return chain.thenComposeAsync(ignored->{
            try{
                for(var theme:List.of(UniverseCatalog.Theme.WAR,UniverseCatalog.Theme.DERELICT))WorldMountAdapter.close(server,expected.getCompound(theme.name()).getUUID("Id"));
                NbtIo.writeCompressed(expected,marker.toFile());return reopen(server,expected);
            }catch(Exception e){return CompletableFuture.failedFuture(e);}
        },server);
    }
    private static void controlled(ServerLevel level,UniverseCatalog.Entry entry){
        for(var kind:ParallelStructureKind.values()){
            if(kind.theme()!=entry.theme())continue;
            var candidates=ParallelStructureCandidates.nearby(entry,new BlockPos(-127,80,-65),Set.of(kind));
            require(!candidates.isEmpty(),"candidate set "+kind);
            boolean found=false;
            for(var candidate:candidates.subList(0,Math.min(32,candidates.size()))){
                var chunk=new LevelChunk(level,candidate.chunk());flat(chunk);
                var state=ParallelChunkState.state(chunk);
                ParallelChunkRules.initialize(chunk,entry,UniverseOptions.DEFAULTS,false,state);
                var structure=level.registryAccess().registryOrThrow(Registries.STRUCTURE).getOrThrow(ResourceKey.create(Registries.STRUCTURE,kind.id()));
                var start=chunk.getStartForStructure(structure);
                if(start==null||!start.isValid())continue;
                require(start.getPieces().size()==1,"actual piece "+kind);
                var context=StructurePieceSerializationContext.fromLevel(level);
                var restored=StructureStart.loadStaticStart(context,start.createTag(context,chunk.getPos()),entry.seed());
                require(restored!=null&&restored.isValid()&&restored.getPieces().get(0).getLocatorPosition().equals(start.getPieces().get(0).getLocatorPosition()),"native piece codec round trip "+kind);
                if(!kind.grave())require(chunk.getBlockEntities().values().stream().filter(ParallelRuinLoot::owns).count()>=1,"building has actual loot "+kind);
                var old=new LevelChunk(level,candidate.chunk());flat(old);var complete=ParallelChunkState.state(old);complete.putBoolean("complete",true);
                require(ParallelChunkRules.initialize(old,entry,UniverseOptions.DEFAULTS,false,complete).alreadyDone()&&old.getStartForStructure(structure)==null,"old complete chunks are not regenerated or invented");
                System.out.println("STRUCTURE_PLACEMENT_CODEC_PASS "+kind+" pos="+start.getPieces().get(0).getLocatorPosition());found=true;break;
            }
            require(found,"flat local placement "+kind);
        }
    }
    private static CompletableFuture<Void> reopen(MinecraftServer server,CompoundTag expected){
        CompletableFuture<Void> chain=CompletableFuture.completedFuture(null);
        for(var theme:List.of(UniverseCatalog.Theme.WAR,UniverseCatalog.Theme.DERELICT))chain=chain.thenComposeAsync(ignored->{
            try{
                var row=expected.getCompound(theme.name());var id=row.getUUID("Id");var level=mount(server,entry(id,theme),false);var pos=BlockPos.of(row.getLong("Pos"));var at=new ChunkPos(pos);
                return level.getChunkSource().getChunkFuture(at.x,at.z,ChunkStatus.FULL,true).thenComposeAsync(value->{
                    checkNatural((LevelChunk)value.left().orElseThrow(),pos);
                    var capture=new Capture();
                    try{server.getCommands().getDispatcher().execute("locate structure #rick_technology_addon:"+
                        (theme==UniverseCatalog.Theme.WAR?"war_ruins":"derelict_ruins"),source(server,level,capture));}
                    catch(Exception e){return CompletableFuture.<Void>failedFuture(e);}
                    return capture.result.thenAcceptAsync(located->{
                        require(located.equals(pos),"reopened native command returns the saved structure");
                        try{WorldMountAdapter.close(server,id);}catch(Exception e){throw new RuntimeException(e);}
                        System.out.println("STRUCTURE_SAVED_START_REOPEN_PASS "+theme+" pos="+pos+" nativeCommand=true");
                    },server);
                },server);
            }catch(Exception e){return CompletableFuture.failedFuture(e);}
        },server);
        return chain;
    }
    private static void checkNatural(LevelChunk chunk,BlockPos pos){
        require(ParallelChunkState.state(chunk).getBoolean("complete"),"real FULL initialization");
        require(chunk.getAllStarts().entrySet().stream().anyMatch(e->e.getKey() instanceof ParallelStructures.Ruin&&e.getValue().isValid()&&e.getValue().getPieces().get(0).getLocatorPosition().equals(pos)),"returned position belongs to a real native start");
        long loot=chunk.getBlockEntities().values().stream().filter(ParallelRuinLoot::owns).count();require(loot>=1&&loot<=9,"real natural building has 1-9 containers");
        require(chunk.getBlockState(pos.below()).is(Blocks.BARREL)||chunk.getBlockState(pos.below()).is(Blocks.TRAPPED_CHEST)||!chunk.getBlockState(pos.below()).isAir(),"returned point has actual constructed support");
    }
    private static CommandSourceStack source(MinecraftServer server,ServerLevel level,Capture capture){return server.createCommandSourceStack().withSource(capture).withLevel(level).withPosition(new Vec3(0,100,0));}
    private static UniverseCatalog.Entry entry(UUID id,UniverseCatalog.Theme theme){return new UniverseCatalog.Entry(id,"LOCATE-PROBE",id,UniverseCatalog.Kind.DIFFERENT_SEED,842156L,theme,UniverseCatalog.State.READY,false,false,0);}
    private static ServerLevel mount(MinecraftServer server,UniverseCatalog.Entry entry,boolean create)throws Exception{
        var root=server.getWorldPath(LevelResource.ROOT).resolve("locate-probe").resolve(entry.id().toString());
        return WorldMountAdapter.mount(server,entry.id(),entry.seed(),root,create,level->MirrorChunkPipeline.attach(level,entry,UniverseOptions.DEFAULTS,root,null,(pos,radius)->true));
    }
    private static void flat(LevelChunk chunk){
        for(int y=94;y<=100;y++)for(int x=0;x<16;x++)for(int z=0;z<16;z++)
            chunk.getSection(chunk.getSectionIndex(y)).setBlockState(x,y&15,z,(y==100?Blocks.GRASS_BLOCK:Blocks.DIRT).defaultBlockState());
        Heightmap.primeHeightmaps(chunk,EnumSet.allOf(Heightmap.Types.class));
    }
    private static final class Capture implements CommandSource {
        final List<String> keys=new ArrayList<>();final CompletableFuture<BlockPos> result=new CompletableFuture<>();
        public boolean acceptsSuccess(){return true;}public boolean acceptsFailure(){return true;}public boolean shouldInformAdmins(){return false;}
        public void sendSystemMessage(Component message){
            for(var sibling:message.getSiblings())sendSystemMessage(sibling);
            if(!(message.getContents() instanceof TranslatableContents t))return;
            keys.add(t.getKey());System.out.println("STRUCTURE_COMMAND_MESSAGE "+message);
            if(t.getKey().equals("commands.locate.structure.success")){
                var coordinate=(Component)t.getArgs()[1];String[] parts=coordinate.getStyle().getClickEvent().getValue().split(" ");
                if(parts[3].equals("~"))return; // The untouched vanilla stronghold command omits Y.
                result.complete(new BlockPos(Integer.parseInt(parts[2]),Integer.parseInt(parts[3]),Integer.parseInt(parts[4])));
            }else if(t.getKey().startsWith("message.rick_technology_addon.locate.")&&!t.getKey().endsWith(".searching"))result.completeExceptionally(new AssertionError(message.getString()));
        }
    }
    private static void require(boolean passed,String message){if(!passed)throw new AssertionError(message);}
}
