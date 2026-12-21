package cn.zzydd.ricktechnology.addon.citadel.resident;

import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.config.WeaponOptions;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.weapon.BulletBallistics;
import cn.zzydd.ricktechnology.addon.weapon.MuzzleAim;
import cn.zzydd.ricktechnology.addon.weapon.WeaponDamage;
import cn.zzydd.ricktechnology.addon.weapon.WeaponMode;
import cn.zzydd.ricktechnology.addon.weapon.WeaponPressure;
import cn.zzydd.ricktechnology.addon.weapon.WeaponService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

final class ResidentCombat {
    private final WeaponPressure pressure = new WeaponPressure();
    private long nextRanged;
    private long nextMelee;
    private int laserTick;

    boolean ranged(CitadelResident shooter, ServerLevel level, LivingEntity target, long now) {
        ResidentGear gear = shooter.gear;
        if (!gear.ranged() || shooter.distanceToSqr(target) > WeaponService.LASER_RANGE * WeaponService.LASER_RANGE) return false;
        var options = AddonConfig.weapons();
        pressure.configure(options.laserHitsPerStage(), options.laserMaxStage());
        boolean laser = gear.mode == WeaponMode.LASER;
        boolean blast = gear.mode == WeaponMode.BLAST;
        double cost = laser ? options.laserFluidCostForStage(pressure.stage()) : options.projectileFluidCost(blast);
        if (!gear.canPay(cost, laser)) {
            gear.fallback(shooter);
            return false;
        }
        Vec3 targetCenter = target.getBoundingBox().getCenter();
        face(shooter, targetCenter.subtract(shooter.getEyePosition()));
        Vec3 muzzle = MuzzleAim.muzzle(shooter, InteractionHand.MAIN_HAND);
        if (!ResidentTrace.clear(shooter, shooter.getEyePosition(), muzzle)) return false;
        shooter.aimPose(true);
        if (!laser && now < nextRanged) return true;
        Vec3 sight = aim(shooter, target, muzzle, level.getDifficulty(), laser, blast);
        Vec3 direction = laser ? sight.normalize() : BulletBallistics.aim(sight, blast, shooter.isInWater());
        face(shooter, direction);
        if (laser) {
            boolean eligible = laserEligible(level.getDifficulty(), laserTick);
            laserTick = (laserTick + 1) % 10;
            if (!eligible && intersects(target.getBoundingBox(), muzzle, direction)) {
                pressure.tick(false);
                return true;
            }
        }
        if (!gear.pay(cost, laser)) {
            gear.fallback(shooter);
            return false;
        }
        if (laser) fireLaser(shooter, level, muzzle, direction, now, options);
        else {
            ResidentShot.fire(shooter, level, muzzle, direction, blast);
            shooter.swing(InteractionHand.MAIN_HAND, true);
            nextRanged = now + (blast ? WeaponService.BLAST_COOLDOWN : options.singleIntervalTicks());
            feedback(shooter, level, muzzle);
        }
        return true;
    }

    private Vec3 aim(CitadelResident shooter, LivingEntity target, Vec3 muzzle, Difficulty difficulty,
                     boolean laser, boolean blast) {
        Vec3 delta = target.getBoundingBox().getCenter().subtract(muzzle);
        Vec3 lateral = new Vec3(delta.z, 0, -delta.x).normalize();
        if (lateral.lengthSqr() < 1e-6) lateral = new Vec3(1, 0, 0);
        if (laser && !laserEligible(difficulty, laserTick)) {
            double sign = (laserTick & 1) == 0 ? 1 : -1;
            double offset = Math.max(1.25, delta.length() * .16) + target.getBbWidth();
            return delta.add(lateral.scale(sign * offset)).add(0, .16, 0);
        }
        if (difficulty == Difficulty.HARD) {
            double lead = laser ? 1 : Math.min(8, delta.length() / BulletBallistics.speed(blast));
            delta = delta.add(target.getDeltaMovement().scale(lead));
        }
        double spread = switch (difficulty) { case EASY -> .055; case NORMAL -> .024; default -> .013; };
        var random = shooter.getRandom();
        double variation = Math.max(.09, spread * delta.length());
        return delta.add(lateral.scale((random.nextDouble() * 2 - 1) * variation))
            .add(0, (random.nextDouble() * 2 - 1) * variation * .45, 0);
    }

    static boolean laserEligible(Difficulty difficulty, int tick) {
        return Math.floorMod(tick, 10) < switch (difficulty) {
            case HARD -> 7;
            case NORMAL -> 5;
            case EASY -> 2;
            default -> 0;
        };
    }

    private static boolean intersects(AABB target, Vec3 from, Vec3 direction) {
        AABB hitbox = target.inflate(.02);
        return hitbox.contains(from) || hitbox.clip(from, from.add(direction.scale(WeaponService.LASER_RANGE))).isPresent();
    }

    private void fireLaser(CitadelResident shooter, ServerLevel level, Vec3 muzzle, Vec3 direction, long now, WeaponOptions options) {
        var hit = ResidentTrace.first(level, shooter, muzzle, muzzle.add(direction.scale(WeaponService.LASER_RANGE)), 0);
        LivingEntity target = hit instanceof EntityHitResult entity ? WeaponDamage.living(entity.getEntity()) : null;
        // Use the same snapshot that priced this tick even when the server config reloads during tracing.
        pressure.tick(target != null && WeaponDamage.citadelLaser(shooter, target, pressure.stage(), options));
        Vec3 end = hit.getLocation();
        if (muzzle.distanceToSqr(end) >= 1e-6) {
            var segment = new AddonNetwork.BeamSegment(level.dimension().location(), muzzle, end);
            var beam = new AddonNetwork.WeaponBeam(shooter.getUUID(), List.of(segment), Math.min(6, pressure.stage()), target == null ? 0 : 1);
            for (var viewer : level.players()) if (viewer.distanceToSqr(muzzle) <= 64 * 64) AddonNetwork.send(viewer, beam);
        }
        if (now % 4 == 0) feedback(shooter, level, muzzle);
    }

    private static void feedback(CitadelResident shooter, ServerLevel level, Vec3 muzzle) {
        var packet = new AddonNetwork.WeaponFired(shooter.getUUID(), level.dimension().location(), muzzle,
            shooter.gear.mode.id(), InteractionHand.MAIN_HAND.ordinal(), false);
        for (var viewer : level.players()) if (viewer.distanceToSqr(muzzle) <= 48 * 48) AddonNetwork.send(viewer, packet);
    }

    void rest(CitadelResident shooter) {
        if (shooter.aiming()) shooter.aimPose(false);
        if (shooter.gear != null) shooter.gear.endShotSession();
        if (!pressure.empty()) pressure.tick(false);
    }

    boolean melee(CitadelResident shooter, LivingEntity target, long now) {
        double width = shooter.getBbWidth() * 2;
        if (shooter.distanceToSqr(target) > width * width + target.getBbWidth()) return false;
        face(shooter, target.getBoundingBox().getCenter().subtract(shooter.getEyePosition()));
        if (now >= nextMelee) {
            shooter.swing(InteractionHand.MAIN_HAND, true);
            shooter.doHurtTarget(target);
            nextMelee = now + 20;
        }
        return true;
    }

    private static void face(CitadelResident shooter, Vec3 direction) {
        float pitch = (float) (Mth.atan2(-direction.y, direction.horizontalDistance()) * Mth.RAD_TO_DEG);
        ResidentJourney.face(shooter, ResidentJourney.yaw(direction), pitch);
    }
}
