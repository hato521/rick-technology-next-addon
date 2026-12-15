package cn.zzydd.ricktechnology.addon.citadel.resident;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;

final class ResidentEscape {
    private static final int PHASE_TICKS = 100;
    private static final double SPEED = .34;
    private long end;
    private int district;
    private Vec3 safe;
    private Vec3 heading;

    boolean begin(CitadelResident resident, ServerLevel level) {
        Vec3 position = resident.position();
        district = CitadelResidents.district(level, resident.blockPosition());
        safe = safe(resident, level, position) ? position : nearbySafe(resident, level, position);
        if (safe == null) return false;
        LivingEntity attacker = resident.getLastHurtByMob();
        Vec3 away = attacker == null ? Vec3.directionFromRotation(0, resident.getYRot()) : position.subtract(attacker.position());
        heading = new Vec3(away.x, 0, away.z).normalize();
        if (heading.lengthSqr() < 1e-6) heading = Vec3.directionFromRotation(0, resident.getYRot());
        resident.getNavigation().stop();
        resident.closeTrade();
        resident.setPhased(true);
        end = level.getGameTime() + PHASE_TICKS;
        Diagnostics.debug("CITADEL_RESIDENT_PHASE_ENTER", "resident", resident.getUUID(), "at", resident.blockPosition());
        return true;
    }

    boolean tick(CitadelResident resident, ServerLevel level) {
        if (!resident.citadelPhased()) return false;
        if (level.getGameTime() >= end) {
            finish(resident, level);
            return true;
        }
        if (resident.isNoAi()) return true;
        Vec3 motion = heading.scale(SPEED);
        if (!allowed(resident, level, motion)) {
            heading = heading.yRot((float) (Math.PI / 2));
            motion = heading.scale(SPEED);
        }
        if (allowed(resident, level, motion)) {
            ResidentJourney.face(resident, ResidentJourney.yaw(heading), 0);
            resident.move(MoverType.SELF, motion);
        }
        if (safe(resident, level, resident.position())) safe = resident.position();
        return true;
    }

    private boolean allowed(CitadelResident resident, ServerLevel level, Vec3 motion) {
        var shifted = resident.getBoundingBox().move(motion);
        return legal(level, resident.position().add(motion)) && ResidentFooting.loaded(level, shifted);
    }

    private boolean legal(ServerLevel level, Vec3 position) {
        BlockPos block = BlockPos.containing(position);
        return !level.isOutsideBuildHeight(block) && level.getWorldBorder().isWithinBounds(block)
            && (district < 0 || CitadelResidents.district(level, block) == district);
    }

    private boolean safe(CitadelResident resident, ServerLevel level, Vec3 position) {
        return legal(level, position) && ResidentFooting.standable(level, position, resident);
    }

    private Vec3 nearbySafe(CitadelResident resident, ServerLevel level, Vec3 position) {
        BlockPos center = BlockPos.containing(position);
        for (BlockPos candidate : BlockPos.withinManhattan(center, 2, 2, 2)) {
            Vec3 point = Vec3.atBottomCenterOf(candidate);
            if (safe(resident, level, point)) return point;
        }
        return null;
    }

    private void finish(CitadelResident resident, ServerLevel level) {
        Vec3 exit = resident.position();
        if (!safe(resident, level, exit)) exit = nearbySafe(resident, level, exit);
        if (exit == null && safe != null) exit = safe(resident, level, safe) ? safe : nearbySafe(resident, level, safe);
        resident.setPhased(false);
        if (exit == null) {
            resident.journey.fail(resident, level, "phase_exit_no_safe_footing");
            return;
        }
        resident.moveTo(exit.x, exit.y, exit.z, resident.getYRot(), 0);
        resident.setOnGround(true);
        Diagnostics.debug("CITADEL_RESIDENT_PHASE_EXIT", "resident", resident.getUUID(), "at", resident.blockPosition());
        resident.journey.retire(resident, ResidentJourney.Departure.ESCAPE);
    }
}
