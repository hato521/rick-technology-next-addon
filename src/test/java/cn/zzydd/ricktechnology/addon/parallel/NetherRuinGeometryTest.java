package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.MultiverseOptions;
import cn.zzydd.ricktechnology.addon.parallel.nether.*;
import cn.zzydd.ricktechnology.addon.parallel.structure.ParallelStructureCandidates;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Offline Minecraft geometry + NBT, not a running Forge world. Run with an optional
 * output directory twice to verify a persisted survey in a genuinely new JVM. */
public final class NetherRuinGeometryTest {
    public static void main(String[] args)throws Exception{
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        for(var kind:NetherRuinKind.values())for(int rotation=0;rotation<4;rotation++)check(kind,rotation);
        naturalGroundAndHeadroom();
        slopedNaturalFoundation();
        frequencyAndCandidates();
        oversized();
        if(args.length>0)restart(Path.of(args[0]));
        System.out.println("PASS nether geometry: four full footprints, rotations, two ordinals, all-chunk veto, reverse order, snapshot/ledger restart, bounded candidates");
    }
    private static void naturalGroundAndHeadroom() {
        var site = site(NetherRuinKind.ARTILLERY, 0);
        for (var surface : List.of(Blocks.NETHER_QUARTZ_ORE, Blocks.NETHER_GOLD_ORE, Blocks.GRAVEL)) {
            var survey = new NetherRuinSurvey(site);
            BlockPos mineral = site.position(1, 62, 1);
            for (var at : site.chunks()) survey.submit(at, NetherRuinPlanner.sample(site, at, 0, 256, (x,y,z) ->
                (x == mineral.getX() && y == 62 && z == mineral.getZ() ? surface
                    : y <= 62 ? Blocks.NETHERRACK : Blocks.AIR).defaultBlockState()));
            assert survey.decision().accepted() : "Natural foundation variation must not reject the whole ruin: " + surface;
        }
        var lowCeiling = new NetherRuinSurvey(site);
        BlockPos overEmptySpace = site.position(5, 73, 5);
        for (var at : site.chunks()) lowCeiling.submit(at, NetherRuinPlanner.sample(site, at, 0, 256, (x,y,z) ->
            (x == overEmptySpace.getX() && y == 73 && z == overEmptySpace.getZ() || y <= 62
                ? Blocks.NETHERRACK : Blocks.AIR).defaultBlockState()));
        assert lowCeiling.decision().accepted() : "A ceiling above usable headroom and outside the building is not an obstruction";
        int floor = lowCeiling.decision().floorY();
        for (var at : site.chunks()) assert NetherRuinBlueprint.slice(site, floor, at).blocks().stream()
            .noneMatch(change -> change.pos().equals(overEmptySpace)) : "Do not excavate the accepted natural ceiling";
        System.out.println("PASS Nether natural foundation variants and actual-column headroom");
    }
    private static NetherRuinPlanner.Site site(NetherRuinKind kind,int rotation){
        var o=MultiverseOptions.DEFAULTS;
        return new NetherRuinPlanner.Site(-2,3,0x1750678FAEL,kind,-512,768,kind.width(o),kind.depth(o),kind.height(o),rotation,1);
    }
    private static void slopedNaturalFoundation() {
        var old=site(NetherRuinKind.ARTILLERY,0);
        var current=new NetherRuinPlanner.Site(old.regionX(),old.regionZ(),old.seed(),old.kind(),old.x(),old.z(),
            old.width(),old.depth(),old.height(),old.rotation(),old.scrapContainer(),MultiverseOptions.DEFAULTS.netherRuinFoundationDepth());
        assert current.foundationDepth()==24;
        for(var candidate:List.of(old,current)){
            var survey=new NetherRuinSurvey(candidate);
            for(var at:candidate.chunks())survey.submit(at,NetherRuinPlanner.sample(candidate,at,0,256,(x,y,z)->
                (y<=40+(x-candidate.x())/2?Blocks.NETHERRACK:Blocks.AIR).defaultBlockState()));
            assert survey.decision().accepted()==(candidate==current) : "Old four-block legs reject normal natural relief";
            if(candidate==current)for(var at:candidate.chunks())for(var change:NetherRuinBlueprint.slice(candidate,survey.decision().floorY(),at).blocks())
                assert candidate.bounds(survey.decision().floorY()).isInside(change.pos());
        }
        var encoded=old.save();encoded.remove("foundation");
        assert NetherRuinPlanner.Site.load(encoded).equals(old) : "Saved old survey keeps its original geometry";
        assert NetherRuinPlanner.Site.load(current.save()).equals(current);
    }
    private static BitSet sample(NetherRuinPlanner.Site site,ChunkPos at){
        int[] reads={0};
        var mask=NetherRuinPlanner.sample(site,at,0,256,(x,y,z)->{
            assert new ChunkPos(x>>4,z>>4).equals(at):"No neighbor access";
            reads[0]++;
            return (y<=62?Blocks.NETHERRACK:Blocks.AIR).defaultBlockState();
        });
        assert reads[0]<=256*128:"Bounded one-slice scan: "+reads[0];
        return mask;
    }
    private static void check(NetherRuinKind kind,int rotation){
        var site=site(kind,rotation);assert site.chunks().size()>=4&&site.chunks().size()<=6;
        var forward=new NetherRuinSurvey(site);
        var backwards=new NetherRuinSurvey(site);
        var order=new ArrayList<>(site.chunks());
        for(var at:order)forward.submit(at,sample(site,at));
        Collections.reverse(order);
        for(var at:order)backwards.submit(at,sample(site,at));
        assert forward.ready()&&forward.decision().accepted();
        assert forward.decision().equals(backwards.decision());
        var restored=NetherRuinSurvey.load(forward.save());
        assert restored.decision().equals(forward.decision());
        int y=forward.decision().floorY();
        var recovered=new NetherRuinSurvey(site);
        recovered.committed(site.anchor(),y);
        assert recovered.decision().equals(forward.decision());
        assert NetherRuinSurvey.load(recovered.save()).decision().equals(forward.decision());
        Map<BlockPos,BlockState> one=new HashMap<>(),two=new HashMap<>();
        Set<Integer> ordinals=new HashSet<>();
        for(var at:site.chunks()){
            var slice=NetherRuinBlueprint.slice(site,y,at);
            for(var change:slice.blocks()){
                assert new ChunkPos(change.pos()).equals(at)&&site.bounds(y).isInside(change.pos());
                assert one.put(change.pos(),change.state())==null:"No repeated cells across chunks";
                assert !change.state().is(Blocks.TNT)&&!change.state().is(Blocks.SPAWNER)&&!change.state().is(Blocks.TRAPPED_CHEST);
                assert !change.state().is(Blocks.GOLD_BLOCK)&&!change.state().is(Blocks.NETHERITE_BLOCK)&&!change.state().is(Blocks.ANCIENT_DEBRIS);
            }
            for(var supply:slice.supplies()){
                assert ordinals.add(supply.ordinal());
                assert supply.pos().equals(site.container(supply.ordinal(),y));
                assert supply.seed()==site.containerSeed(supply.ordinal());
            }
        }
        for(var at:order)for(var change:NetherRuinBlueprint.slice(site,y,at).blocks())two.put(change.pos(),change.state());
        assert one.equals(two)&&ordinals.equals(Set.of(0,1));
        assert one.values().stream().filter(s->s.is(Blocks.BARREL)).count()==2;
        assert one.size()>500:"Not a marker/13x13 placeholder: "+kind+" "+one.size();
        assert one.keySet().stream().mapToInt(BlockPos::getX).max().orElseThrow()-one.keySet().stream().mapToInt(BlockPos::getX).min().orElseThrow()+1==site.spanX();
        assert one.keySet().stream().mapToInt(BlockPos::getZ).max().orElseThrow()-one.keySet().stream().mapToInt(BlockPos::getZ).min().orElseThrow()+1==site.spanZ();
        for(var cell:one.entrySet())if(cell.getValue().is(Blocks.LAVA)){
            assert kind==NetherRuinKind.ENERGY_STATION;
            for(var direction:net.minecraft.core.Direction.values()){
                var near=cell.getKey().relative(direction);
                assert new ChunkPos(near).equals(new ChunkPos(cell.getKey())):"Entire tank in one slice";
                assert one.containsKey(near):"Enclosed finite lava";
            }
        }
        var rejected=new NetherRuinSurvey(site);
        for(var at:site.chunks())rejected.submit(at,at.equals(site.chunks().get(site.chunks().size()-1))
            ?NetherRuinPlanner.sample(site,at,0,256,(x,py,z)->Blocks.NETHERRACK.defaultBlockState()):sample(site,at));
        assert !rejected.decision().accepted():"One obstructed slice vetoes the whole ruin";
        var unsupported=new NetherRuinSurvey(site);
        for(var at:site.chunks())unsupported.submit(at,NetherRuinPlanner.sample(site,at,0,256,(x,py,z)->Blocks.AIR.defaultBlockState()));
        assert !unsupported.decision().accepted():"No floating unsupported structure";
        assert !forward.submit(site.anchor(),new BitSet())&&forward.decision().accepted():"No refresh from later terrain edits";
        System.out.println("PASS "+kind+" r="+rotation+" footprint="+site.spanX()+"x"+site.spanZ()+" blocks="+one.size()+" chunks="+site.chunks().size());
    }
    private static void frequencyAndCandidates(){
        UUID id=UUID.fromString("00112233-4455-6677-8899-aabbccddeeff");
        int planned=0,artillery=0;var options=MultiverseOptions.DEFAULTS;
        for(int i=0;i<20000;i++){
            var site=NetherRuinPlanner.site(id,78521,UniverseCatalog.Theme.WAR,options,i-10000,-7);
            if(site==null)continue;planned++;if(site.kind()==NetherRuinKind.ARTILLERY)artillery++;
            assert site.equals(NetherRuinPlanner.site(id,78521,UniverseCatalog.Theme.WAR,MultiverseOptions.load(options.save()),i-10000,-7));
            assert site.x()>=((long)i-10000)*1024&&site.x()+site.spanX()<=((long)i-9999)*1024;
        }
        assert planned>5450&&planned<6050:planned;
        assert artillery>planned*.47&&artillery<planned*.53:artillery;
        var traits=UniverseTraits.create(id,UniverseCatalog.Kind.DIFFERENT_SEED,UniverseCatalog.Theme.WAR,78521,options);
        var entry=new UniverseCatalog.Entry(id,"TEST",id,UniverseCatalog.Kind.DIFFERENT_SEED,78521,
            UniverseCatalog.Theme.WAR,UniverseCatalog.State.READY,false,false,0,traits);
        Set<net.minecraft.resources.ResourceLocation> kinds=Set.of(NetherRuinKind.ARTILLERY.id(),NetherRuinKind.SUPPLY_BRIDGE.id());
        var candidates=ParallelStructureCandidates.nearby(entry,UniverseDimension.NETHER,new BlockPos(-5,64,-3),kinds);
        assert candidates.size()==128 : "Use the bounded locate budget instead of prematurely exhausting a 4K window";
        for(var candidate:candidates){
            var site=NetherRuinPlanner.forChunk(entry,candidate.chunk());
            assert site!=null&&site.anchor().equals(candidate.chunk())&&site.kind().id().equals(candidate.id());
        }
        assert ParallelStructureCandidates.nearby(entry,UniverseDimension.END,BlockPos.ZERO,kinds).isEmpty();
        assert ParallelStructureCandidates.nearby(entry,UniverseDimension.OVERWORLD,BlockPos.ZERO,kinds).isEmpty();
        assert !ParallelStructureCandidates.matches(NetherRuinKind.ENERGY_STATION.id(),UniverseDimension.NETHER,UniverseCatalog.Theme.WAR);
        var legacy=new UniverseCatalog.Entry(id,"OLD",id,entry.kind(),entry.seed(),entry.theme(),entry.state(),false,false,0);
        assert NetherRuinPlanner.forChunk(legacy,new ChunkPos(0,0))==null;
        System.out.println("PASS one roll per region: "+planned+"/20000, first kind="+artillery);
    }
    private static void oversized(){
        var site=new NetherRuinPlanner.Site(0,0,45,NetherRuinKind.ENERGY_STATION,0,0,96,96,64,3,0);
        assert site.chunks().size()==36;
        var survey=new NetherRuinSurvey(site);
        for(var at:site.chunks())survey.submit(at,sample(site,at));
        assert !survey.decision().accepted():"64-high building does not fit above this test floor below the roof";
        // Non-aligned region sizes must not allocate one chunk to two different sites.
        var config=MultiverseOptions.DEFAULTS.save();config.putInt("parallelNetherRuinRegionSize",129);config.putDouble("parallelNetherRuinChance",1);
        var options=MultiverseOptions.load(config);Set<Long> chunks=new HashSet<>();
        for(int rx=-2;rx<=2;rx++)for(int rz=-2;rz<=2;rz++){
            var planned=NetherRuinPlanner.site(new UUID(1,2),56,UniverseCatalog.Theme.WAR,options,rx,rz);
            for(var chunk:planned.chunks())assert chunks.add(chunk.toLong()):"Single structure per chunk under odd-sized regions";
        }
    }
    private static void restart(Path directory)throws Exception{
        Files.createDirectories(directory);Path file=directory.resolve("nether-survey-restart.dat");
        if(Files.exists(file)){
            var ledger=NetherRuinLedger.load(NbtIo.readCompressed(file.toFile()));
            for(var kind:NetherRuinKind.values()){
                var site=restartSite(kind);var survey=ledger.existing(site);
                assert survey!=null&&survey.ready()&&survey.decision().accepted();
                assert site.scrapContainer()==survey.site().scrapContainer();
            }
            System.out.println("NETHER_SURVEY_FRESH_JVM_RESTART_PASS");return;
        }
        var ledger=new NetherRuinLedger();
        for(var kind:NetherRuinKind.values()){
            var site=restartSite(kind);var survey=ledger.survey(site);
            for(var at:site.chunks())survey.submit(at,sample(site,at));
        }
        NbtIo.writeCompressed(ledger.save(new CompoundTag()),file.toFile());
        System.out.println("NETHER_SURVEY_INITIAL_SAVE_PASS");
    }
    private static NetherRuinPlanner.Site restartSite(NetherRuinKind kind){
        var s=site(kind,kind.ordinal());
        return new NetherRuinPlanner.Site(kind.ordinal(),0,s.seed(),s.kind(),s.x(),s.z(),s.width(),s.depth(),s.height(),s.rotation(),s.scrapContainer());
    }
}
