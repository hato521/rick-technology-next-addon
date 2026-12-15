package cn.zzydd.ricktechnology.addon.citadel.recovery;

import cn.zzydd.ricktechnology.addon.citadel.map.CitadelMap;
import net.minecraft.world.level.ChunkPos;

final class BundledRecoveryBaseline implements CitadelRecovery.Baseline {
    @Override public String version() { return CitadelMap.VERSION; }

    @Override public void validate() {
        CitadelMap.requireBlueprint();
        if (CitadelMap.chunkPositions().isEmpty()) throw new IllegalStateException("Citadel blueprint has no chunks");
    }

    @Override public CitadelRecovery.Template chunk(ChunkPos chunk) {
        var template = CitadelMap.chunk(chunk);
        return new CitadelRecovery.Template() {
            @Override public net.minecraft.world.level.block.state.BlockState state(int localX, int y, int localZ) {
                return template.state(localX, y, localZ);
            }
            @Override public boolean hasSection(int sectionY) { return template.hasSection(sectionY); }
        };
    }
}
