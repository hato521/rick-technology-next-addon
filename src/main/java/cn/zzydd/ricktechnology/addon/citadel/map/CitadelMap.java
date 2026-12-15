package cn.zzydd.ricktechnology.addon.citadel.map;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;

public final class CitadelMap {
    public static final String VERSION = "V1.0.2";
    public static final BlockPos RETURN_BLOCK = new BlockPos(0, 199, 54);
    public static final Vec3 RETURN_POS = Vec3.atBottomCenterOf(RETURN_BLOCK);
    public static final float RETURN_YAW = 180;
    private static final ChunkPos RETURN_CHUNK = new ChunkPos(RETURN_BLOCK);
    private static final TicketType<ChunkPos> RETURN_TICKET = TicketType.create("rtaddon_citadel_return",
        Comparator.comparingLong(ChunkPos::toLong), 20);
    private static final int RETURN_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    private static final Template VOID_CHUNK = new Template(null);

    private CitadelMap() {}

    public static boolean contains(int x, int y, int z) {
        if (!CitadelBlueprint.inHeight(y)) return false;
        try {
            CitadelBlueprint.Template template = CitadelBlueprint.bundled().chunk(x >> 4, z >> 4);
            return template != null && template.contains(x, y, z);
        } catch (CitadelBlueprint.Unavailable unavailable) {
            return false;
        }
    }

    public static boolean contains(BlockPos pos) {
        return contains(pos.getX(), pos.getY(), pos.getZ());
    }

    /** Physical recall includes the wall itself. Destinations and search paths use contains. */
    public static boolean withinBoundary(BlockPos pos) {
        if (!CitadelBlueprint.inHeight(pos.getY())) return false;
        try {
            var template = CitadelBlueprint.bundled().chunk(pos.getX() >> 4, pos.getZ() >> 4);
            return template != null && (template.contains(pos.getX(), pos.getY(), pos.getZ())
                || template.state(pos.getX(), pos.getY(), pos.getZ()).is(Blocks.BARRIER));
        } catch (CitadelBlueprint.Unavailable unavailable) {
            return false;
        }
    }

    public static BlockState baseline(BlockPos pos) {
        if (!CitadelBlueprint.inHeight(pos.getY())) return Blocks.AIR.defaultBlockState();
        CitadelBlueprint.Template template = CitadelBlueprint.bundled().chunk(pos.getX() >> 4, pos.getZ() >> 4);
        return template == null ? Blocks.AIR.defaultBlockState() : template.state(pos.getX(), pos.getY(), pos.getZ());
    }

    public static int district(BlockPos pos) {
        return contains(pos) ? CitadelBlueprint.bundled().district(pos.getX(), pos.getZ()) : -1;
    }

    public static List<ChunkPos> chunkPositions() {
        return CitadelBlueprint.bundled().chunkPositions();
    }

    public static Template chunk(ChunkPos pos) {
        CitadelBlueprint.Template template = CitadelBlueprint.bundled().chunk(pos.x, pos.z);
        return template == null ? VOID_CHUNK : new Template(template);
    }

    public static final class Template {
        private final CitadelBlueprint.Template blueprint;

        private Template(CitadelBlueprint.Template blueprint) {
            this.blueprint = blueprint;
        }

        public BlockState state(int localX, int blockY, int localZ) {
            return blueprint == null || !CitadelBlueprint.inHeight(blockY) ? Blocks.AIR.defaultBlockState()
                : blueprint.state(localX, blockY, localZ);
        }

        public boolean hasSection(int sectionY) {
            return blueprint != null && blueprint.hasSection(sectionY);
        }
    }

    public static void requireBlueprint() {
        var blueprint = CitadelBlueprint.bundled();
        for (ChunkPos position : blueprint.chunkPositions()) blueprint.chunk(position.x, position.z);
    }

    public static boolean ensureHome(ServerLevel level) {
        if (!CitadelDimension.KEY.equals(level.dimension()) || !level.getServer().isSameThread()) return false;
        CitadelBlueprint.Template template;
        try {
            template = CitadelBlueprint.bundled().chunk(RETURN_CHUNK.x, RETURN_CHUNK.z);
        } catch (CitadelBlueprint.Unavailable unavailable) {
            return false;
        }
        if (template == null || !template.contains(RETURN_BLOCK.getX(), RETURN_BLOCK.getY(), RETURN_BLOCK.getZ())) return false;
        var source = level.getChunkSource();
        var chunk = source.getChunkNow(RETURN_CHUNK.x, RETURN_CHUNK.z);
        if (chunk == null) {
            source.addRegionTicket(RETURN_TICKET, RETURN_CHUNK, 1, RETURN_CHUNK);
            return false;
        }
        for (int offset = -1; offset <= 1; offset++) {
            BlockPos pos = RETURN_BLOCK.offset(0, offset, 0);
            BlockState current = chunk.getBlockState(pos), wanted = template.state(pos.getX(), pos.getY(), pos.getZ());
            if (current == wanted) continue;
            if (current.hasBlockEntity()) level.removeBlockEntity(pos);
            if (!level.setBlock(pos, wanted, RETURN_FLAGS)) return false;
        }
        return true;
    }
}
