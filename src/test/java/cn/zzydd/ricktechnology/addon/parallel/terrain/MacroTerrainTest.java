package cn.zzydd.ricktechnology.addon.parallel.terrain;

import cn.zzydd.ricktechnology.addon.config.MultiverseOptions;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import cn.zzydd.ricktechnology.addon.parallel.UniverseTraits;
import java.util.EnumMap;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.ChunkSkyLightSources;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.ScheduledTick;

/** Not a Forge-runtime or TPS claim. Uses the real mapped native chunk algorithms. */
public final class MacroTerrainTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion(); Bootstrap.bootStrap();
        floodedRoofs(); destructiveMetadata(); allShapes(); completeGuard(); realSectionCost();
        System.out.println("PASS MACRO_NATIVE_DATA_PASS: sections/heights/skylight-sources/BE/ticks/flood; "
            + "POI boundary recorded only; no FML, lighting-worker, save/restart or TPS claim");
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    static UniverseCatalog.Entry entry(UniverseTraits.Macro macro, boolean fungal) {
        var traits = new UniverseTraits(true, macro, UniverseTraits.Preset.DEFAULT, 80, fungal,
            UniverseTraits.Time.NORMAL, UniverseTraits.Weather.NORMAL, UniverseTraits.Visual.NONE,
            UniverseTraits.Moon.NATURAL, UniverseTraits.Gravity.NORMAL, MultiverseOptions.DEFAULTS);
        var id = new UUID(0xB6AACL, 3);
        return new UniverseCatalog.Entry(id, "MACRO-TEST", id, UniverseCatalog.Kind.MIRROR, 3,
            UniverseCatalog.Theme.DERELICT, UniverseCatalog.State.READY, false, false, 0, traits);
    }
    private static MacroTerrainTask task(MacroNativeFixture fixture, UniverseCatalog.Entry entry, CompoundTag state,
            MacroTerrain.Phase phase) {
        fixture.identity(entry);
        var planner = new MacroPlanner(3, MacroPlanner.Kind.valueOf(entry.traits().macro().name()), MacroParameters.DEFAULT, 1);
        return new MacroTerrainTask(fixture.chunk, entry, state, phase, planner.intersecting(fixture.chunk.getPos().x, fixture.chunk.getPos().z));
    }
    private static void runData(MacroTerrainTask task) {
        int slices = 0;
        while (!task.dataReady()) {
            long previous = task.stats().cellVisits();
            task.stepData();
            check(task.stats().cellVisits() - previous <= 4096, "at most one native section per slice");
            check(++slices <= 58, "bounded native-chunk slices");
        }
        check(!task.complete(), "data-ready is not publication-complete");
        boolean rejected = false;
        try { task.finish(); } catch (IllegalStateException expected) { rejected = true; }
        check(rejected, "cannot finish without submitting lighting");
    }
    private static void floodedRoofs() throws Exception {
        var fixture = new MacroNativeFixture(new ChunkPos(0, 0));
        fixture.set(2, 72, 2, Blocks.STONE.defaultBlockState()); // closed room below waterline
        fixture.set(3, 90, 3, Blocks.STONE.defaultBlockState()); // roof above waterline
        fixture.set(4, 70, 4, Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true));
        fixture.set(5, 70, 5, Blocks.OAK_STAIRS.defaultBlockState());
        for (int y = 30; y < 45; y++) fixture.set(6, y, 6, Blocks.AIR.defaultBlockState()); // sealed cave
        fixture.refresh();
        var state = new CompoundTag();
        var task = task(fixture, entry(UniverseTraits.Macro.FLOOD, false), state, MacroTerrain.Phase.AFTER_RUINS);
        runData(task);
        check(task.stats().steps() == fixture.chunk.getSectionsCount() + 17, "flood skips ground planning");
        check(fixture.get(0, 79, 0).is(Blocks.WATER) && fixture.get(0, 80, 0).isAir(), "H-1 highest full water");
        check(fixture.get(0, 65, 0).is(Blocks.WATER) && fixture.get(0, 64, 0).is(Blocks.STONE), "exposed surface fill");
        check(fixture.get(2, 71, 2).isAir() && fixture.get(2, 73, 2).is(Blocks.WATER), "roof protects room, not roof top");
        check(fixture.get(3, 79, 3).isAir(), "high roof protects room");
        check(fixture.get(4, 69, 4).isAir(), "already waterlogged roof still seals interior");
        check(fixture.get(5, 70, 5).getValue(BlockStateProperties.WATERLOGGED), "waterlogging preserved shape");
        check(fixture.get(5, 69, 5).isAir(), "waterlogged stair does not erase interior boundary");
        check(fixture.get(6, 40, 6).isAir(), "sealed underground cave stays dry");
        check(task.stats().waterSeeds() > 0 && task.stats().waterSeeds() <= 80, "bounded staged flow seeds");
        check(!state.getBoolean("complete") && !state.getBoolean(MacroTerrainTask.marker(MacroTerrain.Phase.AFTER_RUINS)),
            "no premature complete or phase marker");
        verifyHeightsAndSky(fixture);
    }
    private static void destructiveMetadata() throws Exception {
        var fixture = new MacroNativeFixture(new ChunkPos(0, 0));
        var livePos = new BlockPos(0, 70, 0);
        fixture.set(0, 70, 0, Blocks.CHEST.defaultBlockState());
        var live = new ChestBlockEntity(livePos, Blocks.CHEST.defaultBlockState());
        live.setItem(0, new ItemStack(Items.DIAMOND, 64));
        fixture.chunk.getBlockEntities().put(livePos, live);
        var pendingPos = new BlockPos(1, 70, 0);
        fixture.set(1, 70, 0, Blocks.CHEST.defaultBlockState());
        var pending = new ChestBlockEntity(pendingPos, Blocks.CHEST.defaultBlockState());
        pending.setItem(0, new ItemStack(Items.EMERALD, 64));
        fixture.chunk.pending(pendingPos, pending.saveWithFullMetadata());
        var poiPos = new BlockPos(2, 70, 0); fixture.set(2, 70, 0, Blocks.BELL.defaultBlockState());
        var preservedPos = new BlockPos(15, -60, 15);
        var ticks = new ListTag();
        for (var pos : new BlockPos[]{livePos, preservedPos}) {
            var tag = new CompoundTag(); tag.putString("i", pos.equals(livePos) ? "minecraft:chest" : "minecraft:bedrock");
            tag.putInt("x", pos.getX()); tag.putInt("y", pos.getY()); tag.putInt("z", pos.getZ());
            tag.putInt("t", 20); tag.putInt("p", 0); ticks.add(tag);
        }
        fixture.blockTicks(LevelChunkTicks.load(ticks, id -> java.util.Optional.of(
            id.equals("minecraft:chest") ? Blocks.CHEST : Blocks.BEDROCK), fixture.chunk.getPos()));
        fixture.chunk.getFluidTicks().schedule(new ScheduledTick<>(net.minecraft.world.level.material.Fluids.LAVA, livePos, 1100, 0));
        fixture.refresh();
        var task = task(fixture, entry(UniverseTraits.Macro.CUT, false), new CompoundTag(), MacroTerrain.Phase.BEFORE_RUINS);
        runData(task);
        check(fixture.get(0, 70, 0).isAir(), "macro is not blocked by base container");
        check(live.isRemoved() && !fixture.chunk.getBlockEntitiesPos().contains(livePos), "loaded BE invalidated and removed");
        check(fixture.chunk.getBlockEntityNbt(pendingPos) == null, "pending inventory NBT removed without promotion");
        check(fixture.poi.removed.contains(poiPos), "destroyed POI removal emitted");
        check(fixture.chunk.getBlockTicks().count() == 1 && fixture.chunk.getBlockTicks().hasScheduledTick(preservedPos, Blocks.BEDROCK),
            "pending tick unpack + destroyed filtering, unaffected schedule retained");
        check(fixture.chunk.getFluidTicks().count() == 0, "destroyed fluid schedule removed");
        check(fixture.get(0, -64, 0).is(Blocks.BEDROCK) && fixture.get(0, -60, 0).is(Blocks.BEDROCK), "bottom bedrock intact");
        verifyHeightsAndSky(fixture);
    }
    private static void allShapes() throws Exception {
        for (var macro : new UniverseTraits.Macro[]{UniverseTraits.Macro.CRATER, UniverseTraits.Macro.RIFT,
                UniverseTraits.Macro.CANOPY, UniverseTraits.Macro.CUT, UniverseTraits.Macro.COLLAPSE}) {
            for (boolean fungal : macro == UniverseTraits.Macro.CANOPY ? new boolean[]{false, true} : new boolean[]{false}) {
                var fixture = new MacroNativeFixture(new ChunkPos(0, 0));
                var task = task(fixture, entry(macro, fungal), new CompoundTag(), MacroTerrain.Phase.BEFORE_RUINS);
                runData(task); check(task.stats().changedBlocks() > 0, "shape writes local chunk: " + macro);
                check(task.stats().cellVisits() == 98_304, "one 24-section volume scan");
                verifyHeightsAndSky(fixture);
                if (macro == UniverseTraits.Macro.CANOPY) {
                    boolean crown = false;
                    for (int y = 90; y < 160; y++) {
                        var state = fixture.get(0, y, 0);
                        if (state.is(Blocks.OAK_LEAVES)) { check(state.getValue(BlockStateProperties.PERSISTENT), "persistent giant leaves"); crown = true; }
                        if (state.is(Blocks.RED_MUSHROOM_BLOCK)) crown = true;
                    }
                    check(crown, "giant crown uses vanilla harvestable blocks");
                }
            }
        }
    }
    private static void completeGuard() throws Exception {
        var fixture = new MacroNativeFixture(new ChunkPos(0, 0)); var entry = entry(UniverseTraits.Macro.CUT, false);
        fixture.identity(entry);
        var state = new CompoundTag(); state.putBoolean("complete", true);
        var task = MacroTerrain.begin(fixture.chunk, entry, state, MacroTerrain.Phase.BEFORE_RUINS);
        check(task == null && fixture.get(0, 64, 0).is(Blocks.STONE), "completed chunk cannot be re-sculpted");
        state.remove("complete");
        state.putBoolean("macro_before_v1", true);
        for (var phase : MacroTerrain.Phase.values())
            check(MacroTerrain.begin(fixture.chunk, entry, state, phase) == null, "already sculpted or wrong phase");
        var none = entry(UniverseTraits.Macro.NONE, false);
        fixture.identity(none);
        for (var phase : MacroTerrain.Phase.values())
            check(MacroTerrain.begin(fixture.chunk, none, new CompoundTag(), phase) == null, "no macro task for NONE");
    }
    private static void verifyHeightsAndSky(MacroNativeFixture fixture) {
        var expected = new ChunkSkyLightSources(LevelHeight());
        expected.fillFrom(fixture.chunk);
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            for (var type : Heightmap.Types.values()) {
                int y = 319;
                while (y >= -64 && !type.isOpaque().test(fixture.get(x, y, z))) y--;
                check(fixture.chunk.getHeight(type, x, z) == y, "rebuilt native height " + type + " @" + x + "," + z);
            }
            check(fixture.chunk.getSkyLightSources().getLowestSourceY(x, z) == expected.getLowestSourceY(x, z),
                "batched native skylight source column @" + x + "," + z);
        }
    }
    private static net.minecraft.world.level.LevelHeightAccessor LevelHeight() {
        return net.minecraft.world.level.LevelHeightAccessor.create(-64, 384);
    }
    private static void realSectionCost() throws Exception {
        for (var macro : new UniverseTraits.Macro[]{UniverseTraits.Macro.CUT, UniverseTraits.Macro.CANOPY, UniverseTraits.Macro.FLOOD}) {
            long nanos = 0, max = 0; int edits = 0;
            for (int i = 0; i < 8; i++) {
                var fixture = new MacroNativeFixture(new ChunkPos(0, 0));
                var task = task(fixture, entry(macro, false), new CompoundTag(),
                    macro == UniverseTraits.Macro.FLOOD ? MacroTerrain.Phase.AFTER_RUINS : MacroTerrain.Phase.BEFORE_RUINS);
                runData(task);
                if (i >= 2) { nanos += task.stats().serverNanos(); max = Math.max(max, task.stats().serverNanos()); edits = task.stats().changedBlocks(); }
            }
            System.out.printf(java.util.Locale.ROOT, "MACRO_SECTION_COST %s n=6 mean_ms=%.3f max_ms=%.3f changed=%d visits=98304 "
                + "(native data-only fixture; excludes worldgen, light worker, disk, networking and TPS)%n",
                macro, nanos / 6e6, max / 1e6, edits);
        }
    }
}
