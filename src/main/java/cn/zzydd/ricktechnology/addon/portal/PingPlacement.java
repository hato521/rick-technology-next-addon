/** 【主附属】PortalHooks 在原生准备后解析标点落点或局部拒绝；不改原生通过门的碰撞。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code portal/LoadedBlockView.java}、{@code portal/PingBlockPolicy.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code server/PingService.java}、{@code portal/PortalHooks.java}、{@code server/SelectionService.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.portal;

import cn.zzydd.mcmod.rick_technology.portal.PortalPlacementService.Placement;
import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Local placement hints only. No chunk requests, entity scans, vertical searches or traversal overrides. */
public final class PingPlacement {
    private static final Direction[] SIDES={Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST};
    private static final double HALF_WIDTH=.3,HALF_HEIGHT=.9,FACE_GAP=.03;
    public static final int MAX_READS=512,MAX_CANDIDATES=17;
    public record Seed(Vec3 point,Vec3 observer,Direction normal) {}
    public record Rejection(String reason,String rule,String block,BlockPos position,String zone) {}
    public record SafeFooting(BlockPos support,double top,int touchingSurfaces,BlockPos marked,double markedTop) {}
    public record Result(Placement placement,boolean usable,String reason,int candidates,int reads,Rejection rejection,SafeFooting safeFooting) {
        private Result(Placement placement,boolean usable,String reason,int candidates,int reads) {
            this(placement,usable,reason,candidates,reads,null,null);
        }
    }
    private record Surface(BlockPos block,Direction face,AABB bounds) {}
    private record Contact(Surface surface,double score) {}
    private PingPlacement() {}

    /** Coordinates for native preparation only. This cannot read blocks or request chunks. */
    public static Placement initial(Seed seed,Placement nativePlacement){return new Placement(seed.point(),nativePlacement.normal());}
    /** Native Target stores feet Y for vertical doors and plane Y for horizontal doors.
     * Only a coordinate snapshot is recorded; fractional placement is retained separately.
     */
    public static PortalGunData.Target target(Vec3 center,ResourceLocation dimension,boolean horizontal) {
        BlockPos pos=BlockPos.containing(center.x,center.y-(horizontal?.035:1.5),center.z);
        return new PortalGunData.Target(pos.getX(),pos.getY(),pos.getZ(),dimension,horizontal);
    }
    /** A bounded lookup after native preparation, through an already-loaded world view. */
    public static Result resolve(View view,Seed seed,Direction terminalNormal,PingBlockPolicy policy) {
        int tested=0;
        try {
            List<Surface> contacts=surfaces(view,seed);
            if(contacts.isEmpty()) {
                Rejection hit=inspect(view,BlockPos.containing(seed.point()),policy,"marked_block");
                if(hit!=null)return rejected(view,0,hit);
                // Fluid/non-colliding hit faces can lie exactly on the next block boundary.
                BlockPos inside=BlockPos.containing(seed.point().subtract(toward(seed).scale(.002)));
                if(!inside.equals(BlockPos.containing(seed.point()))) {
                    hit=inspect(view,inside,policy,"marked_face");if(hit!=null)return rejected(view,0,hit);
                }
                // A real air/water point stays exact, including its fractional Y. Never move it to a floor.
                Placement exact=new Placement(seed.point(),terminalNormal);
                boolean clear=clearExit(view,exact)||clearExit(view,new Placement(seed.point(),terminalNormal.getOpposite()));
                return clear?checked(view,exact,"air_point",1,policy):new Result(exact,false,view.missing?"unloaded":"blocked",1,view.reads);
            }
            // A packet has no block/face ID. At an actual shared edge/corner, try only the
            // touching collision surfaces (at most eight), not arbitrary neighbouring blocks.
            List<Surface> walls=new ArrayList<>();Rejection refusal=null;
            for(Surface surface:contacts) {
                Rejection hit=inspect(view,surface.block(),policy,"marked_block");
                if(hit!=null){if(refusal==null)refusal=hit;continue;}
                // Side hits always use a vertical plane, including a short wall with a usable top.
                // Top/underside hits keep the native terminal mode captured for this fire call.
                Direction topNormal=surface.face().getAxis().isHorizontal()?surface.face():terminalNormal;
                tested++;
                Result standing=standingSurface(view,surface,topNormal,tested,contacts.size(),policy);
                if(standing.usable())return standing;
                if(standing.rejection()!=null) {
                    // A forbidden material in this marked block's standing space is not a
                    // reason to search an unrelated wall. Another true seam contact may qualify.
                    refusal=standing.rejection();
                } else if(terminalNormal.getAxis().isHorizontal()||surface.face().getAxis().isHorizontal())walls.add(surface);
            }
            Placement firstClear=null;
            // Existing wall placement remains the fallback for a surface without a standable
            // top. All seam/top/wall attempts share one 17-candidate and 512-read budget.
            search:for(Surface surface:walls) {
                Direction preferred=surface.face().getAxis().isHorizontal()?surface.face():seed.normal();
                for(int attempt=0;attempt<16;attempt++) {
                    if(tested>=MAX_CANDIDATES)break search;
                    Placement candidate=wallCandidate(surface,seed,preferred,attempt);
                    tested++;
                    if(!clearExit(view,candidate))continue;
                    if(firstClear==null)firstClear=candidate;
                    if(supported(view,candidate))return checked(view,candidate,"wall_supported",tested,policy);
                }
            }
            if(firstClear!=null)return checked(view,firstClear,"wall_clear",tested,policy);
            if(refusal!=null)return rejected(view,tested,refusal);
            return new Result(null,false,view.missing?"unloaded":"blocked",tested,view.reads);
        } catch(LoadedBlockView.ReadLimit ignored) {
            return new Result(null,false,"budget",tested,view.reads);
        }
    }
    /** Same bounded order: preferred side then the other three, four heights for each side. */
    private static Placement wallCandidate(Surface surface,Seed seed,Direction preferred,int attempt) {
        int sideIndex=attempt/4;
        int height=attempt%4;
        Direction side=sideIndex==0?preferred:otherSide(preferred,sideIndex-1);
        double y=height==0?seed.point().y:surface.block().getY()+height-1.1;
        return beside(surface,side,y);
    }
    private static Result rejected(View view,int tested,Rejection rejection) {
        return new Result(null,false,rejection.reason(),tested,view.reads,rejection,null);
    }
    /** Blacklist vetoes the chosen native-shaped location; it does not search around a forbidden material. */
    private static Result checked(View view,Placement placement,String reason,int tested,PingBlockPolicy policy) {
        Rejection rejection=scan(view,portalBounds(placement),policy,"portal");
        if(rejection==null)rejection=scan(view,body(placement),policy,"exit_front");
        if(rejection==null)rejection=scan(view,body(new Placement(placement.center(),placement.normal().getOpposite())),policy,"exit_back");
        return rejection==null?new Result(placement,true,reason,tested,view.reads):rejected(view,tested,rejection);
    }
    /** Prove that a standard player can stand on the actually marked block. Surrounding
     * hazards do not veto that proof; the native portal still owns all final passage checks.
     * This is a fixed local top-space check, never the ordinary iterative Y search.
     */
    private static Result standingSurface(View view,Surface surface,Direction normal,int tested,
            int touchingSurfaces,PingBlockPolicy policy) {
        BlockPos support=surface.block();BlockState state=view.stateIfKnown(support);
        if(state==null)return rejected(view,tested,new Rejection("unloaded",null,null,support,"standing_support"));
        var localShape=state.getCollisionShape(view,support);
        // Selection/visual shapes are not collision shapes (snow: n/8 versus (n-1)/8).
        // A thin non-colliding cover can stand directly on the block below. Full-sized
        // pass-through materials, including powder snow, keep their exact-point path.
        if(localShape.isEmpty()) {
            if(surface.bounds().maxY>=1)return new Result(null,false,"blocked",tested,view.reads);
            support=support.below();state=view.stateIfKnown(support);
            if(state==null)return rejected(view,tested,new Rejection("unloaded",null,null,support,"standing_support"));
            localShape=state.getCollisionShape(view,support);
            if(localShape.isEmpty()||localShape.max(Direction.Axis.Y)<1-.00001)
                return new Result(null,false,"blocked",tested,view.reads);
            Rejection base=inspect(view,support,policy,"standing_support");
            if(base!=null)return rejected(view,tested,base);
        }
        double floor=support.getY()+localShape.max(Direction.Axis.Y);
        Placement placement=above(surface,floor,normal);
        Vec3 c=placement.center();
        // Native standing needs a real collision contact, not full coverage of the whole sole.
        // This admits slabs/stairs while bounding-box-only hollow support cannot pass.
        AABB sole=new AABB(c.x-HALF_WIDTH,floor-.01,c.z-HALF_WIDTH,c.x+HALF_WIDTH,floor-.00001,c.z+HALF_WIDTH);
        var shape=localShape.move(support.getX(),support.getY(),support.getZ());
        if(!Shapes.joinIsNotEmpty(Shapes.create(sole),shape,BooleanOp.AND))return new Result(null,false,"blocked",tested,view.reads);
        AABB standing=new AABB(c.x-HALF_WIDTH,floor+.00001,c.z-HALF_WIDTH,
            c.x+HALF_WIDTH,floor+2*HALF_HEIGHT,c.z+HALF_WIDTH);
        Rejection rejection=scan(view,standing,policy,"standing_space");
        if(rejection!=null)return rejected(view,tested,rejection);
        if(collides(view,standing,true))return new Result(null,false,"blocked",tested,view.reads);
        if(placement.normal().getAxis()==Direction.Axis.Y) {
            // Native horizontal exits offset the body's centre by HALF_HEIGHT + .28,
            // not HALF_WIDTH + .28. Check its central upward exit as well as standing space.
            // Do not scan the horizontal rim: an isolated safe block may be surrounded by lava.
            AABB exit=body(placement);
            rejection=scan(view,exit,policy,"standing_exit");
            if(rejection!=null)return rejected(view,tested,rejection);
            if(collides(view,exit,true))return new Result(null,false,"blocked",tested,view.reads);
        }
        return new Result(placement,true,"standing_surface",tested,view.reads,null,
            new SafeFooting(support,floor,touchingSurfaces,surface.block(),surface.block().getY()+surface.bounds().maxY));
    }
    private static Rejection inspect(View view,BlockPos position,PingBlockPolicy policy,String zone) {
        BlockState state=view.stateIfKnown(position);
        if(state==null)return new Rejection("unloaded",null,null,position,zone);
        String rule=policy.matchedRule(state);
        return rule==null?null:new Rejection("unsafe_block",rule,
            BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(),position,zone);
    }
    private static Rejection scan(View view,AABB box,PingBlockPolicy policy,String zone) {
        BlockPos min=BlockPos.containing(box.minX+.00001,box.minY+.00001,box.minZ+.00001);
        BlockPos max=BlockPos.containing(box.maxX-.00001,box.maxY-.00001,box.maxZ-.00001);
        for(int x=min.getX();x<=max.getX();x++)for(int y=min.getY();y<=max.getY();y++)for(int z=min.getZ();z<=max.getZ();z++) {
            Rejection rejection=inspect(view,new BlockPos(x,y,z),policy,zone);
            if(rejection!=null)return rejection;
        }
        return null;
    }
    private static AABB portalBounds(Placement placement) {
        // Match the verified native PortalEntity bounding box; no entity is created for probing.
        double radius=PortalEntity.OUTER_RADIUS,thickness=.12;Vec3 c=placement.center();
        return switch(placement.normal().getAxis()) {
            case X -> new AABB(c.x-thickness,c.y-radius,c.z-radius,c.x+thickness,c.y+radius,c.z+radius);
            case Y -> new AABB(c.x-radius,c.y-thickness,c.z-radius,c.x+radius,c.y+thickness,c.z+radius);
            case Z -> new AABB(c.x-radius,c.y-radius,c.z-thickness,c.x+radius,c.y+radius,c.z+thickness);
        };
    }
    private static Direction otherSide(Direction preferred,int index) {
        for(Direction side:SIDES)if(side!=preferred&&index--==0)return side;
        throw new AssertionError("side index");
    }
    private static Placement above(Surface surface,double floor,Direction normal) {
        double offset=normal.getAxis()==Direction.Axis.Y?.035:1.5+FACE_GAP;
        return new Placement(new Vec3(surface.block().getX()+.5,
            floor+offset,surface.block().getZ()+.5),normal);
    }
    private static Placement beside(Surface surface,Direction side,double y) {
        BlockPos block=surface.block();AABB bounds=surface.bounds();
        double x=block.getX()+(bounds.minX+bounds.maxX)*.5,z=block.getZ()+(bounds.minZ+bounds.maxZ)*.5;
        if(side==Direction.WEST)x=block.getX()+bounds.minX-FACE_GAP;
        if(side==Direction.EAST)x=block.getX()+bounds.maxX+FACE_GAP;
        if(side==Direction.NORTH)z=block.getZ()+bounds.minZ-FACE_GAP;
        if(side==Direction.SOUTH)z=block.getZ()+bounds.maxZ+FACE_GAP;
        return new Placement(new Vec3(x,y,z),side);
    }
    private static List<Surface> surfaces(View view,Seed seed) {
        Vec3 point=seed.point(),toward=toward(seed);
        Vec3 start=point.add(toward.scale(.04)),end=point.subtract(toward.scale(.04));
        BlockPos min=BlockPos.containing(point.add(-.002,-.002,-.002));
        BlockPos max=BlockPos.containing(point.add(.002,.002,.002));
        List<Contact> contacts=new ArrayList<>(8);
        var contactBox=Shapes.create(new AABB(point.x-.002,point.y-.002,point.z-.002,point.x+.002,point.y+.002,point.z+.002));
        for(int x=min.getX();x<=max.getX();x++)for(int y=min.getY();y<=max.getY();y++)for(int z=min.getZ();z<=max.getZ();z++) {
            BlockPos pos=new BlockPos(x,y,z);BlockState state=view.stateIfKnown(pos);
            if(state==null)continue;
            // Reconstruct the marked surface with the outline used by block selection,
            // then validate actual standing against collision separately. This also
            // handles carpets and other covers without a snow-specific material rule.
            var shape=state.getShape(view,pos);if(shape.isEmpty())continue;
            if(state.getCollisionShape(view,pos).isEmpty()&&shape.max(Direction.Axis.Y)>=1)continue;
            var hit=shape.clip(start,end,pos);Direction face;double distance;
            if(hit!=null&&hit.getLocation().distanceToSqr(point)<=.01) {
                face=hit.getDirection();distance=hit.getLocation().distanceToSqr(point);
            } else {
                // A single short ray may pick only one of two/four coplanar blocks. A tiny
                // contact box includes the other actual surface at the shared edge/corner.
                if(!Shapes.joinIsNotEmpty(shape.move(x,y,z),contactBox,BooleanOp.AND))continue;
                face=contactFace(shape.bounds().move(x,y,z),point,toward);
                if(face==null)continue;
                distance=.002*.002;
            }
            double score=distance-.01*Vec3.atLowerCornerOf(face.getNormal()).dot(toward);
            contacts.add(new Contact(new Surface(pos,face,shape.bounds()),score));
        }
        contacts.sort(Comparator.comparingDouble(Contact::score));
        return contacts.stream().map(Contact::surface).toList();
    }
    private static Direction contactFace(AABB bounds,Vec3 point,Vec3 toward) {
        Direction found=null;double best=Double.POSITIVE_INFINITY;
        for(Direction face:Direction.values()) {
            double gap=switch(face) {
                case DOWN -> Math.abs(point.y-bounds.minY);case UP -> Math.abs(point.y-bounds.maxY);
                case WEST -> Math.abs(point.x-bounds.minX);case EAST -> Math.abs(point.x-bounds.maxX);
                case NORTH -> Math.abs(point.z-bounds.minZ);case SOUTH -> Math.abs(point.z-bounds.maxZ);
            };
            double score=gap-.01*Vec3.atLowerCornerOf(face.getNormal()).dot(toward);
            if(gap<=.00200001&&score<best){found=face;best=score;}
        }
        return found;
    }
    private static Vec3 toward(Seed seed) {
        Vec3 delta=seed.observer().subtract(seed.point());
        return delta.lengthSqr()<1e-8?Vec3.atLowerCornerOf(seed.normal().getNormal()):delta.normalize();
    }
    private static AABB body(Placement placement) {
        double forwardExtent=placement.normal().getAxis()==Direction.Axis.Y?HALF_HEIGHT:HALF_WIDTH;
        Vec3 center=placement.center().add(Vec3.atLowerCornerOf(placement.normal().getNormal()).scale(forwardExtent+.28));
        return new AABB(center.x-HALF_WIDTH,center.y-HALF_HEIGHT,center.z-HALF_WIDTH,
            center.x+HALF_WIDTH,center.y+HALF_HEIGHT,center.z+HALF_WIDTH);
    }
    private static boolean clearExit(View view,Placement placement){return !collides(view,body(placement),true);}
    private static boolean supported(View view,Placement placement) {
        AABB body=body(placement);
        return collides(view,new AABB(body.minX,body.minY-.75,body.minZ,body.maxX,body.minY-.001,body.maxZ),false);
    }
    private static boolean collides(View view,AABB box,boolean hazards) {
        var test=Shapes.create(box);
        BlockPos min=BlockPos.containing(box.minX+.00001,box.minY+.00001,box.minZ+.00001);
        BlockPos max=BlockPos.containing(box.maxX-.00001,box.maxY-.00001,box.maxZ-.00001);
        for(int x=min.getX();x<=max.getX();x++)for(int y=min.getY();y<=max.getY();y++)for(int z=min.getZ();z<=max.getZ();z++) {
            BlockPos pos=new BlockPos(x,y,z);BlockState state=view.stateIfKnown(pos);
            if(state==null){if(hazards)return true;continue;}
            // Material refusal is checked separately, with its precise rule/position and actionbar.
            var shape=state.getCollisionShape(view,pos);
            if(!shape.isEmpty()&&Shapes.joinIsNotEmpty(shape.move(x,y,z),test,BooleanOp.AND))return true;
        }
        return false;
    }
    public static CompoundTag encode(Seed seed) {
        CompoundTag tag=new CompoundTag();putVec(tag,"p",seed.point());putVec(tag,"eye",seed.observer());
        tag.putInt("normal",seed.normal().ordinal());return tag;
    }
    public static Seed decode(CompoundTag tag){return new Seed(vec(tag,"p"),vec(tag,"eye"),Direction.from3DDataValue(tag.getInt("normal")));}
    public static Placement initial(CompoundTag tag,Placement nativePlacement){return initial(decode(tag),nativePlacement);}
    private static void putVec(CompoundTag tag,String key,Vec3 vec){tag.putDouble(key+"X",vec.x);tag.putDouble(key+"Y",vec.y);tag.putDouble(key+"Z",vec.z);}
    private static Vec3 vec(CompoundTag tag,String key){return new Vec3(tag.getDouble(key+"X"),tag.getDouble(key+"Y"),tag.getDouble(key+"Z"));}

    /** Unknown blocks are solid for shape neighbours. This view cannot initiate chunk loading. */
    public abstract static class View extends LoadedBlockView {
        protected View(){super(MAX_READS);}
    }
    public static View loaded(ServerLevel level) {
        return new View() {
            @Override protected BlockState readKnown(BlockPos position) {
                return known(level,position);
            }
            @Override public int getHeight(){return level.getHeight();}
            @Override public int getMinBuildHeight(){return level.getMinBuildHeight();}
            @Override public BlockEntity getBlockEntity(BlockPos position) {
                return knownEntity(level,position);
            }
        };
    }
}
