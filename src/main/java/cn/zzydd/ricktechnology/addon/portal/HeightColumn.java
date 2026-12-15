package cn.zzydd.ricktechnology.addon.portal;

import cn.zzydd.mcmod.rick_technology.portal.PortalExitSpace;
import cn.zzydd.mcmod.rick_technology.portal.PortalPlacementService;
import net.minecraft.core.BlockPos;
import cn.zzydd.mcmod.rick_technology.portal.PortalPlacementService.Placement;
import cn.zzydd.ricktechnology.addon.core.HeightSearch;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import java.util.Set;

/** A per-shot bounded view. No chunk requests, speculative tickets or live-entity searches. */
final class HeightColumn implements HeightSearch.Probe {
    private final LoadedBlockView view;
    private final PortalExitSpace space;
    private final Placement original;
    private final int initial;
    private final int ceiling;
    private Placement candidate;
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private Placement firstOpen;
    private int firstOpenY;

    HeightColumn(LoadedBlockView view, Placement original, int initial, int ceiling, Set<Block> extra) {
        this.view = view;
        this.original = original;
        this.initial = initial;
        this.ceiling = ceiling;
        this.space = new PortalExitSpace(view, state -> {
            var fluid = state.getFluidState();
            if (fluid.is(FluidTags.LAVA)) return true;
            if (extra.contains(state.getBlock())) return false;
            return (!fluid.isEmpty() && !fluid.is(FluidTags.WATER)) || state.is(Blocks.FIRE)
                    || state.is(Blocks.SOUL_FIRE) || state.is(Blocks.POWDER_SNOW);
        });
    }
    @Override public boolean possible(int y) {
        int rise = y - initial;
        if (rise != 0 && original.center().y + rise >= ceiling) return false;
        var opening = space.opening(original, rise);
        if (opening == PortalExitSpace.Opening.POSSIBLE) {
            candidate = PortalHooks.shiftY(original, initial, y);
            return true;
        }
        // Recess a real enclosed shaft only. Avoid allocating placements in every buried row.
        // A solid row through the head already rules out the two-cell shaft.
        if (opening == PortalExitSpace.Opening.SOLID_ROW || original.normal().getAxis().isVertical() || !shaft(y))
            return false;
        var centered = PortalHooks.shiftY(original, initial, y);
        candidate = PortalPlacementService.atInnerWall(centered);
        return candidate != centered && space.mayFit(candidate);
    }

    private boolean shaft(int y) {
        if (y + 1 >= ceiling) return false;
        cursor.set(original.center().x, y, original.center().z);
        int x = cursor.getX(), z = cursor.getZ();
        for (int dy = 0; dy <= 1; dy++) {
            if (full(x,y+dy,z) || !full(x+1,y+dy,z) || !full(x-1,y+dy,z)
                    || !full(x,y+dy,z+1) || !full(x,y+dy,z-1)) return false;
        }
        return !view.missing;
    }

    private boolean full(int x,int y,int z) {
        cursor.set(x,y,z);
        return view.getBlockState(cursor).isCollisionShapeFullBlock(view, cursor);
    }

    Placement placement(int y) {
        // Only the first floating choice can survive a later check for nearby support.
        return firstOpen != null && firstOpenY == y ? firstOpen : candidate;
    }

    @Override public HeightSearch.Fit check(int y) {
        var fit = space.standing(candidate, y, view.getMinBuildHeight(), ceiling, y != initial);
        if (fit == PortalExitSpace.Fit.OPEN && firstOpen == null) {
            firstOpen = candidate;
            firstOpenY = y;
        }
        return switch (fit) {
            case OPEN -> HeightSearch.Fit.OPEN;
            case SUPPORTED -> HeightSearch.Fit.SUPPORTED;
            case BLOCKED -> HeightSearch.Fit.BLOCKED;
        };
    }
    @Override public boolean missing() { return view.missing; }
}
