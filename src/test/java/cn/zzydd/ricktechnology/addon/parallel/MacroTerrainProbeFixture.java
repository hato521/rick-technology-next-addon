package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.block.entity.AetherCrystalGeneratorBlockEntity;
import cn.zzydd.mcmod.rick_technology.registry.ModBlocks;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.ricktechnology.addon.parallel.terrain.MacroChunkAccess;
import cn.zzydd.ricktechnology.addon.parallel.terrain.MacroShape;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.ChunkSkyLightSources;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.SavedTick;
import net.minecraft.world.ticks.TickPriority;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.util.LazyOptional;

import static cn.zzydd.ricktechnology.addon.parallel.MacroTerrainRuntimeProbe.require;

/** Real registries, native palettes/tick containers/POI and Forge capabilities; no test doubles.
 * All writes are to a single, unpublished synthetic target in a new disposable mount.
 * Never call a live inventory setter after setBlockEntity: setChanged can recurse into getChunk.
 */
final class MacroTerrainProbeFixture {
    final ServerLevel level;
    final LevelChunk chunk;
    final UniverseTraits.Macro macro;
    final boolean fungal;
    final int height;
    final BlockPos sample;
    final MacroShape.Column profile;
    final List<BlockEntity> removed = new ArrayList<>();
    final List<LazyOptional<?>> capabilities = new ArrayList<>();
    final List<BlockPos> erased = new ArrayList<>();
    final int keptY;

    MacroTerrainProbeFixture(ServerLevel level, ChunkPos position, UniverseTraits.Macro macro,
            boolean fungal, int height, BlockPos sample, MacroShape.Column profile) {
        this.level = level; this.macro = macro; this.fungal = fungal; this.height = height; this.sample = sample;
        this.profile = profile;
        keptY = level.getMinBuildHeight() + 9;
        // Include genuinely packed tick lists, not only already-unpacked ScheduledTicks.
        var blocks = macro == UniverseTraits.Macro.CUT ? new LevelChunkTicks<>(List.of(
            new SavedTick<>(Blocks.CHEST, at(position, 2, 64, 2), 12000, TickPriority.NORMAL),
            new SavedTick<>(Blocks.STONE, at(position, 11, keptY, 11), 12000, TickPriority.NORMAL)))
            : new LevelChunkTicks<net.minecraft.world.level.block.Block>();
        var fluids = macro == UniverseTraits.Macro.CUT ? new LevelChunkTicks<Fluid>(List.of(
            new SavedTick<>(Fluids.WATER, at(position, 8, 64, 8), 12000, TickPriority.NORMAL),
            new SavedTick<>(Fluids.WATER, at(position, 12, keptY, 12), 12000, TickPriority.NORMAL)))
            : new LevelChunkTicks<Fluid>();
        chunk = new LevelChunk(level, position, UpgradeData.EMPTY, blocks, fluids, 0, null, null, null);
        require(chunk instanceof MacroChunkAccess, "real pending-NBT mixin installed");
        for (int section = 0; section < chunk.getSectionsCount(); section++) {
            var data = chunk.getSection(section);
            int bottom = chunk.getSectionYFromSectionIndex(section) * 16;
            data.acquire();
            try {
                for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    int worldY = bottom + y;
                    data.setBlockState(x, y, z, (worldY < level.getMinBuildHeight() + 5 ? Blocks.BEDROCK
                        : worldY <= 64 ? Blocks.STONE : Blocks.AIR).defaultBlockState(), false);
                }
            } finally { data.release(); }
        }
        if (macro == UniverseTraits.Macro.CUT) destructive();
        if (macro == UniverseTraits.Macro.FLOOD)
            for (int y = 30; y < 45; y++) set(6, y, 6, Blocks.AIR.defaultBlockState());
        refresh();
    }

    BlockPos pos(int x, int y, int z) { return at(chunk.getPos(), x, y, z); }
    private static BlockPos at(ChunkPos chunk, int x, int y, int z) {
        return new BlockPos(chunk.getMinBlockX() + x, y, chunk.getMinBlockZ() + z);
    }
    void set(int x, int y, int z, BlockState block) {
        chunk.getSection(chunk.getSectionIndex(y)).setBlockState(x, y & 15, z, block);
    }
    void refresh() {
        Heightmap.primeHeightmaps(chunk, EnumSet.allOf(Heightmap.Types.class));
        chunk.initializeLightSources();
    }
    void smallHouse() {
        // Closed stone room and two independent waterloggable roofs, all below H.
        for (int x = 1; x <= 3; x++) for (int z = 1; z <= 3; z++)
            for (int y = 65; y <= 68; y++)
                if (x == 1 || x == 3 || z == 1 || z == 3 || y == 68) set(x, y, z, Blocks.STONE.defaultBlockState());
        set(4, 67, 4, Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true));
        set(5, 67, 5, Blocks.OAK_STAIRS.defaultBlockState());
        set(9, 110, 9, Blocks.STONE.defaultBlockState()); // amplified-like peak above every tested H
        refresh();
    }
    private void destructive() {
        var chest = new ChestBlockEntity(pos(2, 64, 2), Blocks.CHEST.defaultBlockState());
        chest.setItem(0, new ItemStack(Items.DIAMOND, 23));
        live(chest, 2, 64, 2, Blocks.CHEST.defaultBlockState(), true);
        capabilities.add(((ICapabilityProvider)(Object)chest).getCapability(ForgeCapabilities.ITEM_HANDLER));
        var machineState = ModBlocks.AETHER_CRYSTAL_GENERATOR.get().defaultBlockState();
        var generator = new AetherCrystalGeneratorBlockEntity(pos(3, 64, 3), machineState);
        generator.restoreStoredState(1234, 17);
        generator.items().setStackInSlot(0, new ItemStack(ModItems.AETHER_CRYSTAL.get(), 19));
        live(generator, 3, 64, 3, machineState, true);
        // Rick's core mints new ENERGY LazyOptionals per lookup. The target must become
        // unreachable; invalidation of independently minted old core handles is not promised.
        require(generator.getCapability(ForgeCapabilities.ENERGY, null).isPresent(), "real Rick machine FE exists");
        var handlerState = ModCompatibilityFixtures.HANDLER_BLOCK.get().defaultBlockState();
        var handler = new ModCompatibilityFixtures.HandlerMachine(pos(4, 64, 4), handlerState);
        handler.items.setStackInSlot(0, new ItemStack(Items.EMERALD, 29));
        live(handler, 4, 64, 4, handlerState, true);
        capabilities.add(handler.getCapability(ForgeCapabilities.ITEM_HANDLER, null));
        var privateState = ModCompatibilityFixtures.PRIVATE_BLOCK.get().defaultBlockState();
        var opaque = new ModCompatibilityFixtures.PrivateMachine(pos(5, 64, 5), privateState);
        opaque.privateVault.putInt("InventoryCount", 37);
        ModCompatibilityFixtures.capability(opaque).data.putInt("Energy", 4567);
        live(opaque, 5, 64, 5, privateState, true);
        capabilities.add(((ICapabilityProvider)(Object)opaque).getCapability(ForgeCapabilities.ENERGY));
        for (var cap : capabilities) require(cap.isPresent(), "real live capability exists before macro");
        var pending = new AetherCrystalGeneratorBlockEntity(pos(13, 64, 13), machineState);
        pending.items().setStackInSlot(0, new ItemStack(ModItems.AETHER_CRYSTAL.get(), 41));
        set(13, 64, 13, machineState);
        CompoundTag tag = pending.saveWithFullMetadata();
        tag.putBoolean("keepPacked", true);
        chunk.setBlockEntityNbt(tag);
        erased.add(pending.getBlockPos());
        require(chunk.getBlockEntityNbt(pending.getBlockPos()) != null, "packed machine input exists");
        set(6, 64, 6, Blocks.COMPOSTER.defaultBlockState());
        set(7, 64, 7, Blocks.GLOWSTONE.defaultBlockState());
        set(8, 64, 8, Blocks.WATER.defaultBlockState());
        var keep = new ChestBlockEntity(pos(9, keptY, 9), Blocks.CHEST.defaultBlockState());
        keep.setItem(0, new ItemStack(Items.GOLD_INGOT, 11));
        live(keep, 9, keptY, 9, Blocks.CHEST.defaultBlockState(), false);
        set(10, keptY, 10, Blocks.COMPOSTER.defaultBlockState());
        set(12, keptY, 12, Blocks.WATER.defaultBlockState());
        seedPoi();
    }
    private void live(BlockEntity be, int x, int y, int z, BlockState state, boolean destroy) {
        set(x, y, z, state);
        chunk.setBlockEntity(be);
        if (destroy) { removed.add(be); erased.add(be.getBlockPos()); }
    }
    void seedPoi() {
        if (macro != UniverseTraits.Macro.CUT) return;
        var type = PoiTypes.forState(Blocks.COMPOSTER.defaultBlockState()).orElseThrow();
        level.getPoiManager().add(pos(6, 64, 6), type);
        level.getPoiManager().add(pos(10, keptY, 10), type);
        require(level.getPoiManager().getType(pos(6, 64, 6)).isPresent(), "native POI input exists");
    }
    void checkData(LevelChunk actual, boolean direct) {
        if (macro == UniverseTraits.Macro.FLOOD) {
            require(actual.getBlockState(pos(0, height - 1, 0)).is(Blocks.WATER)
                && actual.getBlockState(pos(0, height, 0)).isAir(), "highest full water is exactly H-1");
            require(actual.getBlockState(pos(0, 65, 0)).is(Blocks.WATER), "open surface flooded");
            require(actual.getBlockState(pos(2, 67, 2)).isAir()
                && actual.getBlockState(pos(2, 68, 2)).is(Blocks.STONE)
                && actual.getBlockState(pos(2, 69, 2)).is(Blocks.WATER), "house stays intact and sealed air survives");
            require(actual.getBlockState(pos(4, 66, 4)).isAir(), "pre-waterlogged roof still seals");
            var stairs = actual.getBlockState(pos(5, 67, 5));
            require(stairs.is(Blocks.OAK_STAIRS) && stairs.getValue(BlockStateProperties.WATERLOGGED)
                && actual.getBlockState(pos(5, 66, 5)).isAir(), "new waterlogging preserves shape/interior");
            require(actual.getBlockState(pos(6, 40, 6)).isAir(), "sealed underground cave retains air");
            require(actual.getBlockState(pos(9, 110, 9)).is(Blocks.STONE)
                && actual.getBlockState(pos(9, height - 1, 9)).isAir(), "high roof/peak not erased or raised");
            require(actual.getFluidTicks().count() > 0 && actual.getFluidTicks().count() <= 80,
                "real fluid container has a bounded nonempty seed set");
        } else checkShape(actual);
        checkMetadata(actual, direct);
        heights(actual);
    }
    void checkShape(LevelChunk actual) {
        if (macro == UniverseTraits.Macro.CANOPY) {
            require(actual.getBlockState(sample.atY(80)).is(fungal ? Blocks.MUSHROOM_STEM : Blocks.OAK_LOG),
                "actual giant trunk material, not only a geometric hit");
            boolean crown = false;
            for (int y = 104; y <= 128; y++) {
                var state = actual.getBlockState(sample.atY(y));
                if (state.is(fungal ? Blocks.RED_MUSHROOM_BLOCK : Blocks.OAK_LEAVES)) {
                    crown = true;
                    if (!fungal) require(state.getValue(BlockStateProperties.PERSISTENT), "persistent giant leaves");
                }
            }
            require(crown, "actual crown 40..64 above the original 64 ground");
        } else {
            require(actual.getBlockState(sample).isAir() && actual.getBlockState(sample.atY(50)).isAir(),
                macro + " creates a concrete >=16-deep opening");
        }
        require(actual.getBlockState(sample.atY(level.getMinBuildHeight())).is(Blocks.BEDROCK),
            "macro never opens the bottom to void");
        BlockPos deep = sample.atY(keptY);
        BlockState deepState = actual.getBlockState(deep);
        require(deepState.is(Blocks.STONE), "deep untouched terrain survives: phase="
            + (actual == chunk ? "DIRECT" : "NATIVE") + " macro=" + macro + " pos=" + deep
            + " expected=minecraft:stone actual=" + BuiltInRegistries.BLOCK.getKey(deepState.getBlock())
            + " state=" + deepState + " originalGround=64 expectedExcavation=" + profile.excavation()
            + " expectedFloor=" + (64 - profile.excavation()));
    }
    void checkMetadata(LevelChunk actual, boolean direct) {
        if (macro != UniverseTraits.Macro.CUT) return;
        for (var pos : erased) {
            require(actual.getBlockState(pos).isAir(), "destroyed machine/container block removed " + pos);
            require(!actual.getBlockEntities().containsKey(pos) && actual.getBlockEntityNbt(pos) == null
                && !actual.getBlockEntitiesPos().contains(pos) && actual.getBlockEntityNbtForSaving(pos) == null,
                "no live or serialized BE residue " + pos);
            require(actual.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK) == null,
                "removed capability provider cannot be accessed through chunk " + pos);
        }
        if (direct) {
            for (var be : removed) require(be.isRemoved(), "live BE lifecycle removed");
            for (var cap : capabilities) require(!cap.isPresent(), "previously resolved standard/attached capability invalidated");
        }
        var owner = (ServerLevel)actual.getLevel();
        require(owner.getPoiManager().getType(pos(6, 64, 6)).isEmpty(), "real destroyed POI removed");
        require(owner.getPoiManager().getType(pos(10, keptY, 10)).isPresent(), "unaffected POI retained");
        require(!actual.getBlockTicks().hasScheduledTick(pos(2, 64, 2), Blocks.CHEST)
            && actual.getBlockTicks().hasScheduledTick(pos(11, keptY, 11), Blocks.STONE), "packed block ticks filtered precisely");
        require(!actual.getFluidTicks().hasScheduledTick(pos(8, 64, 8), Fluids.WATER)
            && actual.getFluidTicks().hasScheduledTick(pos(12, keptY, 12), Fluids.WATER), "packed fluid ticks filtered precisely");
        require(actual.getBlockEntity(pos(9, keptY, 9)) instanceof ChestBlockEntity, "unaffected container retained");
        // Native serialization must contain no destroyed inventories or schedules either.
        var ticks = actual.getTicksForSerialization();
        String saved = ticks.blocks().save(owner.getGameTime(), b -> BuiltInRegistries.BLOCK.getKey(b).toString()).toString();
        require(!saved.contains("minecraft:chest"), "removed planned tick not serialized");
    }
    private static void heights(LevelChunk actual) {
        var sky = new ChunkSkyLightSources(actual);
        sky.fillFrom(actual); // independent native whole-column reference, outside the measured path
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            for (var map : actual.getHeightmaps()) {
                int expected = actual.getMinBuildHeight() - 1;
                for (int y = actual.getMaxBuildHeight() - 1; y >= actual.getMinBuildHeight(); y--)
                    if (map.getKey().isOpaque().test(actual.getBlockState(at(actual.getPos(), x, y, z)))) {
                        expected = y; break;
                    }
                require(actual.getHeight(map.getKey(), x, z) == expected, "native " + map.getKey() + " height column " + x + "," + z);
            }
            require(actual.getSkyLightSources().getLowestSourceY(x, z) == sky.getLowestSourceY(x, z),
                "native skylight source column " + x + "," + z);
        }
    }
}
