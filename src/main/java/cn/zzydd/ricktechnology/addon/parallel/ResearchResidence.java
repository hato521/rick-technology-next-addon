package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.api.HuntWorlds.Residence;
import cn.zzydd.ricktechnology.addon.research.Research;
import cn.zzydd.ricktechnology.addon.research.ResearchItems;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** The original LAB hatch and seven ladders already connect the garage to this counter. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID, bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class ResearchResidence {
    private static final BlockPos HATCH = new BlockPos(13, 8, 38);
    private static final BlockPos TERMINAL = new BlockPos(15, 2, 45);

    private ResearchResidence() {}

    public static BlockPos position(Residence house) {
        return house.origin().offset(TERMINAL.rotate(house.rotation()));
    }

    public static BlockPos hatch(Residence house) {
        return house.origin().offset(HATCH.rotate(house.rotation()));
    }

    static boolean closeOriginalHatch(ServerLevel level,BlockPos origin,Rotation rotation){
        var pos=origin.offset(HATCH.rotate(rotation));
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if(chunk==null)return false;
        var state=chunk.getBlockState(pos);
        if(!state.is(Blocks.SPRUCE_TRAPDOOR)||!state.getValue(TrapDoorBlock.OPEN)
                ||state.getValue(TrapDoorBlock.POWERED)||state.getValue(TrapDoorBlock.WATERLOGGED)
                ||state.getValue(TrapDoorBlock.HALF)!=Half.TOP
                ||state.getValue(TrapDoorBlock.FACING)!=rotation.rotate(Direction.EAST)
                ||!chunk.getBlockState(pos.below()).is(Blocks.LADDER))return true;
        if(!level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,new net.minecraft.world.phys.AABB(pos)).isEmpty())return false;
        boolean updated=level.setBlock(pos,state.setValue(TrapDoorBlock.OPEN,false),Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
        if(updated)Diagnostics.info("RESEARCH_HATCH_CLOSED","level",level.dimension().location(),"pos",pos);
        return updated;
    }

    // Called only while placing the original template, in the same slice as the middle barrel.
    static void install(ServerLevel level, LevelChunk chunk, BlockPos origin, Rotation rotation) {
        var pos = origin.offset(TERMINAL.rotate(rotation));
        if (!chunk.getPos().equals(new ChunkPos(pos))) return;
        if (!chunk.getBlockState(pos).isAir() || !chunk.getBlockState(pos.below()).is(Blocks.BARREL)) {
            Diagnostics.warn("RESEARCH_COUNTER_OBSTRUCTED", "dimension", level.dimension().location(), "pos", pos);
            return;
        }
        var state = ResearchItems.terminal(rotation.rotate(Direction.NORTH));
        level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        Diagnostics.debug("RESEARCH_TERMINAL_PLACED", "dimension", level.dimension().location(), "pos", pos);
    }

    /** Rechecked both on interaction and at download completion. A relocated block grants no access. */
    public static UUID identify(ServerLevel level, BlockPos pos) {
        var house = SmithResidence.residence(level).orElse(null);
        if (house == null || !position(house).equals(pos)) return null;
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return null;
        var state = chunk.getBlockState(pos);
        if (state.is(ResearchItems.terminal(Direction.NORTH).getBlock())) return house.id();
        if (state.isAir() && chunk.getBlockState(pos.below()).is(Blocks.BARREL)
                && SmithResidence.legacyLab(level.getServer(), house.id())) return house.id();
        return null;
    }

    /** Existing homes stay untouched. The original barrel still opens normally without crouching. */
    @SubscribeEvent
    public static void olderLab(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !event.getItemStack().isEmpty()
                || !(event.getEntity() instanceof ServerPlayer player) || !player.isShiftKeyDown()
                || player.isSpectator()) return;
        var level = player.serverLevel();
        if (!WorldMountAdapter.owns(level)) return;
        var pos = event.getPos().above();
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null || !chunk.getBlockState(pos).isAir() || identify(level, pos) == null) return;
        event.setCancellationResult(InteractionResult.CONSUME);
        event.setCanceled(true);
        Research.terminal(player, pos);
    }
}
