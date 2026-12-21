package cn.zzydd.ricktechnology.addon.citadel;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.ricktechnology.addon.citadel.map.CitadelDimension;
import cn.zzydd.ricktechnology.addon.citadel.map.CitadelMap;
import cn.zzydd.ricktechnology.addon.citadel.recovery.CitadelRecovery;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** 准入链：CitadelRecovery、CitadelEvents、ModNetworkingMixin、NativePortalEvents、ParallelPlayerTransitionMixin。 */
public final class CitadelAccess {
    public static final ResourceLocation ID = CitadelDimension.ID;
    public static final ResourceKey<Level> KEY = CitadelDimension.KEY;
    public static final BlockPos HOME = CitadelMap.RETURN_BLOCK;

    private CitadelAccess() {}

    public static boolean isCitadel(ResourceKey<Level> dimension) { return KEY.equals(dimension); }
    public static boolean isCitadel(ResourceLocation dimension) { return ID.equals(dimension); }
    public static boolean open(MinecraftServer server) {
        return server.getLevel(KEY) != null && CitadelRecovery.get(server).open();
    }

    public static boolean admits(Entity traveller, ResourceKey<Level> target) {
        if (!isCitadel(target) || !(traveller.level() instanceof ServerLevel level)) return true;
        MinecraftServer server = level.getServer();
        return open(server) || traveller instanceof ServerPlayer player && player.hasPermissions(2)
            && AddonConfig.settings().moreDebugInfo() && CitadelRecovery.get(server).allowsInspection();
    }

    public static boolean allowsPortal(Entity traveller, PortalEntity source) {
        return !isCitadel(source.partnerDimension()) || admits(traveller, KEY);
    }

    public static boolean checkPortal(ServerPlayer player, ResourceKey<Level> target) {
        if (admits(player, target)) return true;
        player.displayClientMessage(Component.translatable("message.rick_technology_addon.citadel.closed"), true);
        return false;
    }

    public static boolean readyPortal(ServerPlayer player, ServerLevel target, PortalGunData.Target position) {
        if (!isCitadel(target.dimension())) return true;
        if (!checkPortal(player, target.dimension())) return false;
        return !HOME.equals(new BlockPos(position.x(), position.y(), position.z())) || CitadelMap.ensureHome(target);
    }

    public static PortalGunData.Target redirect(PortalGunData.Target target) {
        if (!isCitadel(target.dimension()) || CitadelMap.contains(target.x(), target.y(), target.z())) return target;
        return new PortalGunData.Target(HOME.getX(), HOME.getY(), HOME.getZ(), ID, false);
    }

    public static Vec3 bound(ResourceKey<Level> target, double x, double y, double z) {
        return isCitadel(target) && !CitadelMap.contains(BlockPos.containing(x, y, z))
            ? homePosition() : new Vec3(x, y, z);
    }

    public static Vec3 homePosition() { return CitadelMap.RETURN_POS; }

    public static void recallIfOutside(ServerLevel level, Entity entity) {
        if (!isCitadel(level.dimension()) || entity.level() != level || !entity.isAlive()
            || CitadelMap.withinBoundary(entity.blockPosition())) return;
        if (!CitadelMap.ensureHome(level)) return;
        BlockPos from = entity.blockPosition();
        Vec3 home = homePosition();
        entity.stopRiding();
        if (entity instanceof ServerPlayer player) {
            player.teleportTo(level, home.x, home.y, home.z, player.getYRot(), player.getXRot());
        } else {
            if (entity instanceof Mob mob) mob.getNavigation().stop();
            entity.teleportTo(home.x, home.y, home.z);
        }
        entity.setDeltaMovement(Vec3.ZERO);
        entity.fallDistance = 0;
        if (Diagnostics.isDetailed()) {
            Diagnostics.debug("CITADEL_BOUNDARY_RECALL", "entity", entity.getUUID(), "from", from);
        }
    }
}
