package cn.zzydd.ricktechnology.addon.holiday.decoy;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.phase.PhaseTargeting;
import cn.zzydd.ricktechnology.addon.phase.VoidState;
import cn.zzydd.ricktechnology.addon.weapon.WeaponDamage;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.behavior.PositionTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.monster.piglin.PiglinAi;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;

/** Only active pursuits are redirected. The seven-block sphere is an acquisition range, not a leash. */
public final class DecoyTargeting {
    private static final int MAX_LOCKS_PER_DECOY = 128;
    private static final Map<Mob, Pursuit> LOCKS = new IdentityHashMap<>();
    private static final Map<Brain<?>, Pursuit> BRAINS = new IdentityHashMap<>();
    private static volatile Thread gameThread;

    private record Pursuit(Decoy decoy, LivingEntity original, Brain<?> brain) {
        boolean valid(Mob mob) {
            return mob.isAlive() && !mob.isRemoved() && decoy.isAlive()
                    && !decoy.isRemoved() && mob.level() == decoy.level();
        }
    }

    private DecoyTargeting() {}

    static void tick(List<Decoy> live, long now) {
        if (!LOCKS.isEmpty()) {
            for (Mob mob : new ArrayList<>(LOCKS.keySet())) {
                Pursuit pursuit = LOCKS.get(mob);
                if (pursuit == null) continue;
                if (!pursuit.valid(mob)) unlock(mob, pursuit);
                else ensure(mob, pursuit);
            }
        }
        if (live.isEmpty() || ((now & 3) != 0 && live.stream().noneMatch(d -> d.age(0) < 1))) return;
        Map<Mob, Decoy> nearest = new IdentityHashMap<>();
        Map<Decoy, Integer> counts = new IdentityHashMap<>();
        for (Pursuit p : LOCKS.values()) counts.merge(p.decoy, 1, Integer::sum);
        // Choose once across ALL overlapping spheres, independently of the order in which players fired.
        for (Decoy decoy : live) {
            if (!DecoyService.nearbyQuerySafe(decoy.position())) continue;
            double diameter = 2 * Decoy.RADIUS;
            AABB box = AABB.ofSize(decoy.position(), diameter, diameter, diameter).inflate(.001);
            for (Mob mob : decoy.level().getEntitiesOfClass(Mob.class, box)) {
                if (LOCKS.containsKey(mob) || mob.distanceToSqr(decoy) > Decoy.RADIUS * Decoy.RADIUS) continue;
                if (!eligible(mob, decoy)) continue;
                Decoy previous = nearest.get(mob);
                int comparison = previous == null ? -1 : Double.compare(mob.distanceToSqr(decoy), mob.distanceToSqr(previous));
                if (comparison < 0 || comparison == 0 && decoy.getId() < previous.getId()) nearest.put(mob, decoy);
            }
        }
        for (var entry : nearest.entrySet()) {
            Mob mob = entry.getKey();
            Decoy decoy = entry.getValue();
            if (!decoy.isAlive() || counts.getOrDefault(decoy, 0) >= MAX_LOCKS_PER_DECOY) continue;
            if (lock(mob, decoy)) counts.merge(decoy, 1, Integer::sum);
        }
    }

    private static boolean eligible(Mob mob, Decoy decoy) {
        if (!mob.isAlive() || mob == decoy || mob instanceof Decoy || mob.isNoAi()
                || mob instanceof Warden || mob instanceof WitherBoss || mob instanceof EnderDragon
                || mob instanceof TamableAnimal tame && tame.isTame() || VoidState.active(mob)) return false;
        if (mob instanceof NeutralMob neutral) {
            // Let vanilla establish anger before intervening. Unrecognized implementations own their own timers.
            if (!(mob instanceof net.minecraft.world.entity.monster.EnderMan
                    || mob instanceof net.minecraft.world.entity.monster.ZombifiedPiglin
                    || mob instanceof net.minecraft.world.entity.animal.Bee
                    || mob instanceof net.minecraft.world.entity.animal.Wolf
                    || mob instanceof net.minecraft.world.entity.animal.PolarBear
                    || mob instanceof net.minecraft.world.entity.animal.IronGolem)) return false;
            if (!neutral.isAngry() || !(mob.getTarget() instanceof Player)
                    && !(neutral.getPersistentAngerTarget() != null
                    && ((ServerLevel)mob.level()).getEntity(neutral.getPersistentAngerTarget()) instanceof Player)) return false;
        } else if (!(mob instanceof Enemy)) return false;
        Entity owner = ((ServerLevel)mob.level()).getEntity(decoy.shooter());
        if (!(owner instanceof Player player) || mob.isAlliedTo(player) || WeaponDamage.boss(mob)) return false;
        // A gold-wearing player must not provoke an idle piglin simply by deploying a lure.
        if (mob instanceof Piglin piglin && (piglin.isBaby() || mob.getTarget() == null && PiglinAi.isWearingGold(player)))
            return false;
        return mob.canAttack(decoy);
    }

    private static boolean lock(Mob mob, Decoy decoy) {
        Brain<?> brain = mob.getBrain();
        boolean usesMemory = brain.checkMemory(MemoryModuleType.ATTACK_TARGET, MemoryStatus.REGISTERED);
        LivingEntity original = usesMemory ? memory(brain, MemoryModuleType.ATTACK_TARGET) : null;
        if (original == null) original = mob.getTarget();
        if (original == null && mob instanceof NeutralMob neutral) {
            UUID angry = neutral.getPersistentAngerTarget();
            if (angry != null && ((ServerLevel)mob.level()).getEntity(angry) instanceof LivingEntity target) original = target;
        }
        if (original instanceof Decoy) return false;
        Pursuit pursuit = new Pursuit(decoy, original, usesMemory ? brain : null);
        gameThread = Thread.currentThread();
        LOCKS.put(mob, pursuit);
        if (usesMemory) BRAINS.put(brain, pursuit);
        clearPath(mob, original);
        ensure(mob, pursuit);
        if (mob.getTarget() != decoy && (!usesMemory || memory(brain, MemoryModuleType.ATTACK_TARGET) != decoy)) {
            unlock(mob, pursuit);
            return false;
        }
        return true;
    }

    private static void ensure(Mob mob, Pursuit pursuit) {
        if (pursuit.brain != null && memory(pursuit.brain, MemoryModuleType.ATTACK_TARGET) != pursuit.decoy)
            pursuit.brain.setMemory(MemoryModuleType.ATTACK_TARGET, pursuit.decoy);
        if (mob.getTarget() != pursuit.decoy) mob.setTarget(pursuit.decoy);
    }

    static void targetChanged(LivingChangeTargetEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel)) return;
        Pursuit pursuit = LOCKS.get(mob);
        if (pursuit != null && pursuit.valid(mob)) {
            if (event.getNewTarget() != pursuit.decoy) event.setNewTarget(pursuit.decoy);
        } else if (event.getNewTarget() instanceof Decoy) {
            // Includes vanilla group-alert propagation to neutral mobs outside the sphere.
            event.setCanceled(true);
        }
    }

    /** DecoyBrainMixin covers direct attack-memory replacements that bypass the Forge target event. */
    public static boolean refuseMemory(Brain<?> brain, Object proposed) {
        if (Thread.currentThread() != gameThread) return false;
        Pursuit pursuit = BRAINS.get(brain);
        if (pursuit == null) return proposed instanceof Decoy;
        return pursuit.decoy.isAlive() && proposed != pursuit.decoy;
    }

    /** DecoyAngerMixin only filters the UUID write and matching timer reset for this mob's own target. */
    public static boolean temporaryTarget(Mob mob, UUID id) {
        if (Thread.currentThread() != gameThread) return false;
        Pursuit pursuit = LOCKS.get(mob);
        return pursuit != null && pursuit.decoy.getUUID().equals(id);
    }

    static void release(Decoy decoy) {
        int released = 0;
        for (Mob mob : new ArrayList<>(LOCKS.keySet())) {
            Pursuit pursuit = LOCKS.get(mob);
            if (pursuit != null && pursuit.decoy == decoy) {
                unlock(mob, pursuit);
                released++;
            }
        }
        if (released != 0) Diagnostics.debug("DECOY_RELEASED", "owner", decoy.shooter(), "pursuits", released);
    }

    private static void unlock(Mob mob, Pursuit pursuit) {
        if (!LOCKS.remove(mob, pursuit)) return;
        if (pursuit.brain != null) BRAINS.remove(pursuit.brain);
        if (LOCKS.isEmpty()) gameThread = null;
        if (mob.isRemoved() || !mob.isAlive()) return;
        // Never carry a stale walk/look tracker across a transfer to another target.
        boolean goal = mob.getTarget() == pursuit.decoy;
        boolean brain = pursuit.brain != null && memory(pursuit.brain, MemoryModuleType.ATTACK_TARGET) == pursuit.decoy;
        clearPath(mob, pursuit.decoy);
        LivingEntity target = resume(mob, pursuit);
        if (brain) {
            if (target == null) pursuit.brain.eraseMemory(MemoryModuleType.ATTACK_TARGET);
            else pursuit.brain.setMemory(MemoryModuleType.ATTACK_TARGET, target);
        }
        if (goal && mob.getTarget() == pursuit.decoy) mob.setTarget(target);
    }

    private static LivingEntity resume(Mob mob, Pursuit pursuit) {
        if (mob.level() != pursuit.decoy.level()) return null;
        LivingEntity target = pursuit.original;
        if (target == null && ((ServerLevel)mob.level()).getEntity(pursuit.decoy.shooter()) instanceof Player owner)
            target = owner;
        if (target == null || !target.isAlive() || target.isRemoved() || target.level() != mob.level()
                || target.isSpectator() || target instanceof Player player && player.isCreative()
                || PhaseTargeting.hidden(target) || !mob.canAttack(target) || mob.isAlliedTo(target)) return null;
        if (mob instanceof NeutralMob neutral && !neutral.isAngryAt(target)) return null;
        return target;
    }

    private static void clearPath(Mob mob, LivingEntity target) {
        if (target == null) return;
        Brain<?> brain = mob.getBrain();
        var walk = memory(brain, MemoryModuleType.WALK_TARGET);
        if (walk != null && tracks(walk.getTarget(), target)) brain.eraseMemory(MemoryModuleType.WALK_TARGET);
        if (tracks(memory(brain, MemoryModuleType.LOOK_TARGET), target)) brain.eraseMemory(MemoryModuleType.LOOK_TARGET);
        mob.getNavigation().stop();
    }

    private static boolean tracks(PositionTracker tracker, LivingEntity target) {
        return tracker instanceof EntityTracker entity && entity.getEntity() == target;
    }

    private static <T> T memory(Brain<?> brain, MemoryModuleType<T> key) {
        var value = brain.getMemoryInternal(key);
        return value == null ? null : value.orElse(null);
    }

    static void stop() {
        for (var entry : new ArrayList<>(LOCKS.entrySet())) unlock(entry.getKey(), entry.getValue());
        BRAINS.clear();
        gameThread = null;
    }
}
