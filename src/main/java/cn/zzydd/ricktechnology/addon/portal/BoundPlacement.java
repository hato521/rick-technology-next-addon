package cn.zzydd.ricktechnology.addon.portal;

import cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.portal.PortalFootprint;
import cn.zzydd.mcmod.rick_technology.portal.PortalPlacementService;
import cn.zzydd.mcmod.rick_technology.world.SubAetherInterference;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import net.minecraft.core.*;
import net.minecraft.server.level.*;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;
import java.util.*;

/** Samples an already loaded neighbourhood once, while the bound entity and firing pose are current. */
public final class BoundPlacement {
    private record Offset(int side,int forward) {
        int distance(){return side*side+forward*forward;}
    }
    private enum Ground { BLOCKED, OPEN, SAFE }
    private static final List<Offset> WALL=offsets(2), FLOOR=offsets(3);
    private static final int[] HEIGHTS={0,1,-1}, SIDES={1,-1};

    private static List<Offset> offsets(int radius) {
        List<Offset> offsets=new ArrayList<>();
        for(int s=-radius;s<=radius;s++)for(int f=-radius;f<=radius;f++) {
            var offset=new Offset(s,f);
            if(offset.distance()>0 && offset.distance()<=radius*radius)offsets.add(offset);
        }
        offsets.sort(Comparator.comparingInt(Offset::distance).reversed()
            .thenComparingInt(o->o.forward==0?0:o.forward<0?1:2));
        return List.copyOf(offsets);
    }

    public static PortalGunData.Target choose(ServerPlayer owner, Entity target, PortalGunTier tier,
                                              PortalGunData.Target original) {
        ServerLevel level=(ServerLevel)target.level();
        var view=LoadedBlockView.loaded(level,8192);
        Direction forward=target.getDirection(), side=forward.getClockWise();
        boolean yellow=tier==PortalGunTier.EVIL_MORTY;
        boolean border=!(yellow && ServerConfig.evilMortyBypassesWorldBorder());
        boolean extreme=yellow && RickTechnologyApi.extremeCoordinatesEnabled();
        PortalGunData.Target open=null;
        try {
            for(var offset:original.horizontal()?FLOOR:WALL) {
                var column=target.blockPosition().relative(side,offset.side).relative(forward,offset.forward);
                for(int dy:HEIGHTS) {
                    BlockPos feet=column.above(dy);
                    if(feet.getY()<level.getMinBuildHeight()-63 || !extreme && !Level.isInSpawnableBounds(feet)
                            || border && !level.getWorldBorder().isWithinBounds(feet))continue;
                    var candidate=new PortalGunData.Target(feet.getX(),feet.getY(),feet.getZ(),original.dimension(),original.horizontal());
                    var placement=PortalPlacementService.terminal(owner,candidate);
                    var center=placement.center();
                    if(PortalFootprint.intersects(placement.normal(),center,1,target.getBoundingBox(),PortalFootprint.WALL_HALF_THICKNESS))continue;
                    Ground result=footing(view,feet,placement,owner);
                    if(result==Ground.BLOCKED || result==Ground.OPEN && open!=null)continue;
                    if(SubAetherInterference.blocks(level,center.x,center.y,center.z,tier.bypassesInterference()))continue;
                    if(result==Ground.SAFE)return selected(candidate,target,"ground");
                    if(open==null)open=candidate;
                }
            }
        } catch(LoadedBlockView.ReadLimit exhausted) {
            // A modded collision shape can read many neighbours. Only use a candidate already verified.
        }
        return open!=null?selected(open,target,"open"):selected(original,target,"overlap");
    }

    private static PortalGunData.Target selected(PortalGunData.Target result, Entity target, String reason) {
        Diagnostics.debug("BOUND_PLACEMENT","entity",target.getUUID(),"kind",reason,"target",result);
        return result;
    }

    private static Ground footing(LoadedBlockView view,BlockPos feet,PortalPlacementService.Placement portal,ServerPlayer owner) {
        // Check a continuous player-sized passage from the centre to a real exit side. Other
        // entities are deliberately absent from this read-only terrain view; native travel rechecks the exit.
        Vec3 start=Vec3.atBottomCenterOf(feet);
        double width=owner.getBbWidth(), height=Math.max(1.8,owner.getBbHeight());
        AABB body=new AABB(start.x-width/2,start.y+.001,start.z-width/2,start.x+width/2,start.y+height,start.z+width/2);
        if(portal.normal()==Direction.UP) {
            return passage(view,body.expandTowards(0,.32,0),body);
        }
        Vec3 step=Vec3.atLowerCornerOf(portal.normal().getNormal()).scale(width/2+.28);
        Ground best=Ground.BLOCKED;
        for(int sign:SIDES) {
            Vec3 travel=step.scale(sign);
            // A walker can settle onto the floor in a two-block-high corridor. Both passable sides
            // need footing before preferring this location over another patch of flat ground.
            Ground result=passage(view,body.expandTowards(travel),body.move(travel));
            if(result==Ground.OPEN)return Ground.OPEN;
            if(result==Ground.SAFE)best=result;
        }
        return best;
    }

    private static Ground passage(LoadedBlockView view,AABB corridor,AABB exit) {
        var volume=Shapes.create(corridor);
        boolean dry=true;
        for(BlockPos pos:BlockPos.betweenClosed(BlockPos.containing(corridor.minX,corridor.minY,corridor.minZ),
                BlockPos.containing(corridor.maxX,corridor.maxY-.00001,corridor.maxZ))) {
            var state=view.stateIfKnown(pos);
            if(state==null)return Ground.BLOCKED;
            var shape=state.getCollisionShape(view,pos);
            if(!shape.isEmpty() && Shapes.joinIsNotEmpty(shape.move(pos.getX(),pos.getY(),pos.getZ()),volume,BooleanOp.AND))
                return Ground.BLOCKED;
            if(!state.getFluidState().isEmpty() || state.is(BlockTags.FIRE) || state.is(Blocks.POWDER_SNOW)
                    || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.WITHER_ROSE))dry=false;
        }
        if(!dry)return Ground.OPEN;
        var ground=BlockPos.containing(exit.getCenter().x,exit.minY-.01,exit.getCenter().z);
        var support=view.stateIfKnown(ground);
        if(support==null || !support.getFluidState().isEmpty() || support.is(Blocks.MAGMA_BLOCK)
                || support.is(Blocks.CACTUS) || support.is(Blocks.CAMPFIRE) || support.is(Blocks.SOUL_CAMPFIRE))return Ground.OPEN;
        // Test support beneath the actual exit, including upper/lower slabs and stairs.
        var sole=new AABB(exit.minX,exit.minY-.55,exit.minZ,exit.maxX,exit.minY,exit.maxZ);
        var shape=support.getCollisionShape(view,ground).move(ground.getX(),ground.getY(),ground.getZ());
        return Shapes.joinIsNotEmpty(shape,Shapes.create(sole),BooleanOp.AND)?Ground.SAFE:Ground.OPEN;
    }
    private BoundPlacement(){}
}
