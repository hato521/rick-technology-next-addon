/** UniverseTransitions 按旅客记录本次出发地，登录恢复仍只读原生下线点和首次出发点。 */
package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import java.util.Optional;

/** Saved recovery coordinates are exact positions, never safe-spawn or ground-height estimates. */
public final class NativeReturnPoints {
    private static final String KEY="rick_technology_addon_native_return";
    private NativeReturnPoints() {}
    public record Point(ResourceLocation dimension,double x,double y,double z,float yaw,float pitch) {
        public Point {
            if(dimension==null||!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)||!Float.isFinite(yaw)||!Float.isFinite(pitch))
                throw new IllegalArgumentException("Invalid native return position");
        }
    }
    public static boolean nativeDimension(ResourceLocation dimension) {
        return dimension!=null&&dimension.getNamespace().equals("minecraft")&&switch(dimension.getPath()) {
            case "overworld","the_nether","the_end"->true;
            default->false;
        };
    }
    /** Only the block address travels to the owner's panel. Keep the exact external
     * departure in its existing slot for NativePortalEvents.request and older saves. */
    public record Origin(ResourceLocation dimension, BlockPos pos) {
        private static Origin of(Point p) {
            return new Origin(p.dimension(), BlockPos.containing(p.x(), p.y(), p.z()));
        }
        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putString("Dimension", dimension.toString());
            tag.putIntArray("XYZ", new int[]{pos.getX(), pos.getY(), pos.getZ()});
            return tag;
        }
        public static Optional<Origin> read(CompoundTag tag) {
            int[] xyz = tag.getIntArray("XYZ");
            if (xyz.length != 3) return Optional.empty();
            ResourceLocation id = ResourceLocation.tryParse(tag.getString("Dimension"));
            if (id == null || id.getPath().isEmpty()) return Optional.empty();
            return Optional.of(new Origin(id, new BlockPos(xyz[0], xyz[1], xyz[2])));
        }
    }

    // Called only after a real entry confirms a new expedition. Internal hops keep this
    // same record. Settlement, abandonment and cloning follow ExpeditionRecord's lifetime.
    public static void expedition(CompoundTag persistent, Point departure, boolean external) {
        CompoundTag points = persistent.getCompound(KEY);
        if (external) points.put("ExternalDeparture", save(departure));
        else {
            points.remove("ExternalDeparture");
            persistent.getCompound(ExpeditionRecord.KEY).put("Origin", Origin.of(departure).save());
        }
        persistent.put(KEY, points);
    }
    public static Optional<Origin> origin(CompoundTag persistent) {
        if (!persistent.contains(ExpeditionRecord.KEY, Tag.TAG_COMPOUND)) return Optional.empty();
        // Never substitute an old login recovery point for an unrecorded journey.
        var trip = persistent.getCompound(ExpeditionRecord.KEY);
        if (trip.contains("Origin")) return Origin.read(trip.getCompound("Origin"))
                .filter(o -> nativeDimension(o.dimension()) ||
                        cn.zzydd.ricktechnology.addon.citadel.CitadelAccess.isCitadel(o.dimension()));
        return externalDeparture(persistent).map(Origin::of);
    }
    public static Optional<Point> externalDeparture(CompoundTag persistent) {
        var data = persistent.getCompound(KEY).getCompound("ExternalDeparture");
        var dimension = ResourceLocation.tryParse(data.getString("Dimension"));
        if (dimension == null || !cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi.isExternalDimension(dimension))
            return Optional.empty();
        return readCoordinates(data, dimension);
    }

    public static void departed(CompoundTag persistent,Point point) {
        if(!nativeDimension(point.dimension()))return;
        CompoundTag points=persistent.getCompound(KEY);
        if(!points.contains("FirstDeparture")){points.put("FirstDeparture",save(point));persistent.put(KEY,points);}
    }
    public static void loggedOut(CompoundTag persistent,Point point) {
        if(!nativeDimension(point.dimension()))return;
        CompoundTag points=persistent.getCompound(KEY);points.put("LastLogout",save(point));persistent.put(KEY,points);
    }
    public static Optional<Point> recovery(CompoundTag persistent) {
        CompoundTag points=persistent.getCompound(KEY);
        // A recorded but unreadable logout is not evidence that the player never logged out here.
        return read(points.getCompound(points.contains("LastLogout")?"LastLogout":"FirstDeparture"));
    }
    public static boolean returnNow(net.minecraft.server.level.ServerPlayer player) {
        Optional<Point> point = recovery(cn.zzydd.ricktechnology.addon.compat.EntityIdentity.data(player));
        if (point.isEmpty()) return false;
        Point target = point.get();
        var key = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, target.dimension());
        var level = player.server.getLevel(key);
        if (level == null) return false;
        player.teleportTo(level, target.x(), target.y(), target.z(), target.yaw(), target.pitch());
        return player.serverLevel() == level;
    }
    public static void copyTo(CompoundTag from,CompoundTag to) {
        if(from.contains(KEY,Tag.TAG_COMPOUND))to.put(KEY,from.getCompound(KEY).copy());
    }
    /** Call only after confirming that the saved parallel world is MISSING, before vanilla login. */
    public static boolean applyToPlayerData(CompoundTag saved) {
        Optional<Point> recovery=recovery(saved.getCompound("ForgeData"));
        if(recovery.isEmpty())return false;
        Point point=recovery.get();saved.putString("Dimension",point.dimension().toString());
        ListTag position=new ListTag();position.add(DoubleTag.valueOf(point.x()));position.add(DoubleTag.valueOf(point.y()));position.add(DoubleTag.valueOf(point.z()));
        ListTag rotation=new ListTag();rotation.add(FloatTag.valueOf(point.yaw()));rotation.add(FloatTag.valueOf(point.pitch()));
        saved.put("Pos",position);saved.put("Rotation",rotation);return true;
    }
    private static CompoundTag save(Point point) {
        CompoundTag out=new CompoundTag();out.putString("Dimension",point.dimension().toString());
        out.putDouble("X",point.x());out.putDouble("Y",point.y());out.putDouble("Z",point.z());out.putFloat("Yaw",point.yaw());out.putFloat("Pitch",point.pitch());return out;
    }
    private static Optional<Point> read(CompoundTag value) {
        ResourceLocation dimension=ResourceLocation.tryParse(value.getString("Dimension"));
        return nativeDimension(dimension) ? readCoordinates(value, dimension) : Optional.empty();
    }
    private static Optional<Point> readCoordinates(CompoundTag value, ResourceLocation dimension) {
        if(!value.contains("X",Tag.TAG_DOUBLE)||!value.contains("Y",Tag.TAG_DOUBLE)||!value.contains("Z",Tag.TAG_DOUBLE)
                ||!value.contains("Yaw",Tag.TAG_FLOAT)||!value.contains("Pitch",Tag.TAG_FLOAT))return Optional.empty();
        try{return Optional.of(new Point(dimension,value.getDouble("X"),value.getDouble("Y"),value.getDouble("Z"),value.getFloat("Yaw"),value.getFloat("Pitch")));}
        catch(IllegalArgumentException failure){return Optional.empty();}
    }
}
