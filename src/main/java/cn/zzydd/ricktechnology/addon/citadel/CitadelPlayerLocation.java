package cn.zzydd.ricktechnology.addon.citadel;

import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.citadel.map.CitadelMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public final class CitadelPlayerLocation {
    private static final String OUTSIDE = "rick_technology_addon_city_overworld";
    private static final String INSIDE = "rick_technology_addon_city_login";
    private CitadelPlayerLocation() {}

    public static void remember(ServerPlayer player) {
        if (player.level().dimension() == Level.OVERWORLD && player.onGround() && !player.isInWaterOrBubble()
            && !player.isInLava() && player.level().getWorldBorder().isWithinBounds(player.blockPosition())) {
            EntityIdentity.data(player).put(OUTSIDE, position(player.position()));
        }
    }

    public static void save(ServerPlayer player, CompoundTag tag) {
        if (!CitadelAccess.isCitadel(player.level().dimension())) return;
        var overworld = player.server.overworld();
        var outside = read(EntityIdentity.data(player), OUTSIDE);
        if (outside == null || !overworld.isInWorldBounds(BlockPos.containing(outside))
            || !overworld.getWorldBorder().isWithinBounds(BlockPos.containing(outside))) {
            outside = Vec3.atBottomCenterOf(overworld.getSharedSpawnPos());
        }
        tag.put(INSIDE, position(player.position()));
        tag.putString("Dimension", Level.OVERWORLD.location().toString());
        tag.put("Pos", position(outside));
        tag.put("Motion", position(Vec3.ZERO));
        tag.putFloat("FallDistance", 0);
        tag.remove("RootVehicle");
    }

    public static void restore(ServerPlayer player, CompoundTag tag) {
        if (!Level.OVERWORLD.location().toString().equals(tag.getString("Dimension"))) return;
        var inside = read(tag, INSIDE);
        tag.remove(INSIDE);
        if (inside == null) return;
        if (!CitadelMap.contains(BlockPos.containing(inside))) inside = CitadelAccess.homePosition();
        tag.putString("Dimension", CitadelAccess.ID.toString());
        tag.put("Pos", position(inside));
        player.moveTo(inside.x, inside.y, inside.z, player.getYRot(), player.getXRot());
    }

    private static ListTag position(Vec3 point) {
        var list = new ListTag();
        list.add(DoubleTag.valueOf(point.x));
        list.add(DoubleTag.valueOf(point.y));
        list.add(DoubleTag.valueOf(point.z));
        return list;
    }

    private static Vec3 read(CompoundTag tag, String key) {
        var list = tag.getList(key, Tag.TAG_DOUBLE);
        if (list.size() != 3) return null;
        var point = new Vec3(list.getDouble(0), list.getDouble(1), list.getDouble(2));
        return Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z) ? point : null;
    }
}
