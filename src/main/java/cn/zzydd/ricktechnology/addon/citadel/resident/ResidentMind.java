package cn.zzydd.ricktechnology.addon.citadel.resident;

import cn.zzydd.ricktechnology.addon.phase.VoidState;
import cn.zzydd.ricktechnology.addon.phase.PhaseTargeting;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

final class ResidentMind {
    private static final double RANGE_SQUARED = ResidentSecurity.PURSUIT_RANGE * ResidentSecurity.PURSUIT_RANGE;
    private final ResidentCombat combat = new ResidentCombat();
    private LivingEntity target;
    private long nextScan;
    private long nextPath;
    private long nextWander;
    private Vec3 movementAnchor;
    private BlockPos wanderGoal;
    private boolean wantsToWander;
    private int blockedTicks;
    private boolean pursuing;

    void retaliate(CitadelResident resident, ServerLevel level, LivingEntity attacker) {
        long now = ResidentSecurity.now(level);
        if (!validTarget(resident, attacker, now)) return;
        resident.closeTrade();
        target = attacker;
        nextScan = now + 12;
        nextPath = now;
    }

    boolean losePhasedTarget(CitadelResident resident, ServerPlayer player) {
        if (target != player) return false;
        target = null;
        pursuing = false;
        pauseMovement(resident);
        combat.rest(resident);
        // ResidentSecurity owns the original attack timestamp. The next scan uses that same anger.
        return true;
    }

    boolean tick(CitadelResident resident, ServerLevel level) {
        long now = ResidentSecurity.now(level);
        if (level.getDifficulty() == Difficulty.PEACEFUL && (!resident.isFieldResident() || target == null
            || target instanceof ServerPlayer)) target = null;
        else if (!validTarget(resident, target, now) || now >= nextScan) {
            if (now >= nextScan) {
                target = select(resident, level, now);
                nextScan = now + 12;
            } else target = null;
        }
        if (target != null) {
            resident.voice.activity(resident, level, target instanceof ServerPlayer ? ResidentVoiceCue.HOSTILE : null);
            resident.gear.resume(resident);
            wantsToWander = false;
            wanderGoal = null;
            pursuing = true;
            fight(resident, level, now);
            return true;
        }
        if (pursuing) { pursuing = false; pauseMovement(resident); }
        combat.rest(resident);
        wander(resident, level, now);
        boolean hostile = level.getDifficulty() != Difficulty.PEACEFUL && resident.security.angry(now);
        if (resident.journey.busy()) resident.voice.pauseActivity();
        else resident.voice.activity(resident, level, hostile ? ResidentVoiceCue.HOSTILE : ResidentVoiceCue.IDLE);
        return resident.journey.busy();
    }

    private void fight(CitadelResident resident, ServerLevel level, long now) {
        LivingEntity opponent = target;
        if (opponent instanceof ServerPlayer player) resident.security.propagate(resident, level, player, now);
        if (ResidentTrace.visible(resident, opponent) && combat.ranged(resident, level, opponent, now)) {
            pauseMovement(resident);
            return;
        }
        if (target != opponent) return; // A synchronous lethal rescue can hide the opponent during the attack.
        combat.rest(resident);
        if (!resident.gear.ranged() && resident.distanceToSqr(opponent) < 5 && ResidentTrace.visible(resident, opponent)
            && combat.melee(resident, opponent, now)) {
            pauseMovement(resident);
            return;
        }
        if (now >= nextPath) {
            nextPath = now + 12;
            Path path = ResidentFooting.path(level, resident, opponent.blockPosition(), 1);
            if (ResidentFooting.legalPath(level, path, CitadelResidents.district(level, resident.blockPosition()))) {
                resident.getNavigation().moveTo(path, .375 / .28);
            } else resident.getNavigation().stop();
        }
        moving(resident, level);
    }

    private LivingEntity select(CitadelResident resident, ServerLevel level, long now) {
        double best = RANGE_SQUARED;
        LivingEntity selected = null;
        for (ServerPlayer player : level.players()) {
            double distance = resident.distanceToSqr(player);
            if (distance < best && validTarget(resident, player, now)) {
                best = distance;
                selected = player;
            }
        }
        if (selected != null) return selected;
        if (target != null && !(target instanceof ServerPlayer) && validTarget(resident, target, now)) return target;
        if (resident.isFieldResident()) return null;
        for (LivingEntity enemy : level.getEntitiesOfClass(LivingEntity.class, resident.getBoundingBox().inflate(16, 8, 16),
            candidate -> candidate instanceof Enemy && validTarget(resident, candidate, now))) {
            double distance = resident.distanceToSqr(enemy);
            if (distance < best && ResidentTrace.visible(resident, enemy)) {
                best = distance;
                selected = enemy;
            }
        }
        return selected;
    }

    private static boolean validTarget(CitadelResident resident, LivingEntity candidate, long now) {
        if (candidate == null || candidate == resident || !candidate.isAlive() || candidate.level() != resident.level()
            || resident.distanceToSqr(candidate) > RANGE_SQUARED || candidate.isSpectator()
            || !resident.canAttack(candidate) || resident.isAlliedTo(candidate)) return false;
        if (candidate instanceof ServerPlayer player) {
            return !PhaseTargeting.hidden(player) && resident.level().getDifficulty() != Difficulty.PEACEFUL && !player.isCreative()
                && resident.security.hostileTo(player.getUUID(), now);
        }
        return !VoidState.active(candidate) && (resident.isFieldResident() || candidate instanceof Enemy);
    }

    private void wander(CitadelResident resident, ServerLevel level, long now) {
        if (!resident.getNavigation().isDone()) {
            moving(resident, level);
            return;
        }
        if (wanderGoal != null && resident.blockPosition().closerThan(wanderGoal, 1.5)) {
            wantsToWander = false;
            wanderGoal = null;
            movementAnchor = null;
            blockedTicks = 0;
        }
        if (now >= nextWander) {
            var random = resident.getRandom();
            nextWander = now + 25 + random.nextInt(46);
            BlockPos origin = resident.blockPosition();
            int district = CitadelResidents.district(level, origin);
            if (!ResidentFooting.pathAreaLoaded(level, origin, resident.getAttributeValue(Attributes.FOLLOW_RANGE))) {
                pauseMovement(resident);
                wantsToWander = false;
                wanderGoal = null;
                return;
            }
            wantsToWander = true;
            wanderGoal = null;
            for (int attempt = 0; attempt < 5; attempt++) {
                BlockPos goal = origin.offset(random.nextInt(13) - 6, random.nextInt(3) - 1, random.nextInt(13) - 6);
                if (origin.distSqr(goal) < 3 || CitadelResidents.district(level, goal) != district
                    || !ResidentFooting.standable(level, goal)) continue;
                Path path = ResidentFooting.path(level, resident, goal, 0);
                if (!ResidentFooting.legalPath(level, path, district)) continue;
                if (!resident.getNavigation().moveTo(path, .8)) continue;
                wanderGoal = goal;
                nextWander = now + 45 + random.nextInt(81);
                break;
            }
        }
        if (wantsToWander) moving(resident, level);
    }

    private void moving(CitadelResident resident, ServerLevel level) {
        if (movementAnchor == null || resident.position().subtract(movementAnchor).horizontalDistanceSqr() >= .45 * .45) {
            movementAnchor = resident.position();
            blockedTicks = 0;
        } else if (++blockedTicks >= 100) {
            Diagnostics.debug("CITADEL_RESIDENT_STUCK", "resident", resident.getUUID(),
                "at", resident.blockPosition(), "intent", pursuing ? "pursuit" : "wander", "ticks", blockedTicks);
            stop(resident);
            resident.journey.retire(resident, ResidentJourney.Departure.STUCK);
        }
    }

    private void pauseMovement(CitadelResident resident) {
        resident.getNavigation().stop();
        movementAnchor = null;
        blockedTicks = 0;
    }

    void stop(CitadelResident resident) {
        pauseMovement(resident);
        wantsToWander = false;
        wanderGoal = null;
        pursuing = false;
        target = null;
        combat.rest(resident);
    }
}
