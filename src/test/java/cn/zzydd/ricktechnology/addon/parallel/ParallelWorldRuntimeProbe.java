package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import java.nio.file.Path;
import java.util.UUID;

/** Real Forge server probe. The caller runs each step on the server thread, never with Unsafe fixtures. */
public final class ParallelWorldRuntimeProbe {
    public static final UUID ID=UUID.fromString("bf38eaf7-6a17-4fd3-b10a-18cc62bc674f");
    public static ServerLevel create(MinecraftServer server)throws Exception {
        Path root=root(server);
        ServerLevel level=WorldMountAdapter.mount(server,ID,842156L,root,true);
        require(level.getSeed()==842156L,"independent seed");
        require(level.getSharedSpawnPos().equals(server.overworld().getSharedSpawnPos()),"identical spawn coordinates");
        require(level.getLevelData()!=server.overworld().getLevelData(),"separate level data");
        return level;
    }
    public static void saveAndClose(MinecraftServer server,ServerLevel level)throws Exception {
        long hostTime=server.overworld().getDayTime();
        level.setDayTime(73123L);
        level.setWeatherParameters(0,9123,true,true);
        level.setBlock(new BlockPos(1,100,1),Blocks.DIAMOND_BLOCK.defaultBlockState(),3);
        require(server.overworld().getDayTime()==hostTime,"host time unchanged");
        WorldMountAdapter.close(server,ID);
        require(server.getLevel(WorldMountAdapter.key(ID))==null,"removed from world map");
        require(!WorldMountAdapter.isMounted(server,ID),"released adapter references");
    }
    public static ServerLevel reopen(MinecraftServer server)throws Exception {
        ServerLevel reopened=WorldMountAdapter.mount(server,ID,842156L,root(server),false);
        require(reopened.getSeed()==842156L,"seed preserved on reload");
        require(reopened.getDayTime()==73123L,"time preserved on reload");
        require(reopened.isRaining()&&reopened.isThundering(),"weather preserved on reload");
        return reopened;
    }
    public static void checkChunk(ServerLevel reopened) {
        require(reopened.getBlockState(new BlockPos(1,100,1)).is(Blocks.DIAMOND_BLOCK),"saved chunk reloaded");
    }
    private static Path root(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("rick_technology_addon/universes").resolve(ID.toString());
    }
    private static void require(boolean condition,String message) {
        if(!condition)throw new AssertionError(message);
    }
}
