package cn.zzydd.ricktechnology.addon.phase;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.citadel.resident.CitadelResident;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.behavior.PositionTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;

/** Target visibility is separate from retaliation, persistent anger and phase damage protection. */
public final class PhaseTargeting {
    private static final double IMMEDIATE_RADIUS = 64;

    private PhaseTargeting() {}

    public static boolean hidden(Entity target) {
        return target instanceof ServerPlayer player && VoidState.active(player) && zeroOpacity();
    }

    private static boolean zeroOpacity() {
        return AddonConfig.settings().voidPhase().opacityPercent() == 0;
    }

    static void hideNow(ServerPlayer player) {
        if (!hidden(player)) return;
        // Drop current pursuit at the payment/reload edge. This only visits nearby loaded entities.
        int stopped = 0;
        for (Mob mob : player.serverLevel().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(IMMEDIATE_RADIUS))) {
            boolean dropped = detach(mob, player);
            if (mob instanceof CitadelResident resident) dropped |= resident.losePhasedTarget(player);
            if (dropped) stopped++;
        }
        Diagnostics.debug("VOID_TARGET_HIDDEN", "owner", player.getUUID(), "interrupted", stopped);
    }

    static void beforeMobTick(Mob mob) {
        if (!(mob.level() instanceof ServerLevel) || !zeroOpacity()) return;
        // Also handle an already-set target outside the transition radius or loaded after it.
        LivingEntity target = mob.getTarget();
        if (!hidden(target)) target = memory(mob.getBrain(), MemoryModuleType.ATTACK_TARGET);
        if (hidden(target)) detach(mob, (ServerPlayer) target);
    }

    private static boolean detach(Mob mob, ServerPlayer player) {
        Brain<?> brain = mob.getBrain();
        boolean stopped = false;
        if (memory(brain, MemoryModuleType.ATTACK_TARGET) == player) {
            brain.eraseMemory(MemoryModuleType.ATTACK_TARGET);
            var walk = memory(brain, MemoryModuleType.WALK_TARGET);
            if (walk != null && tracks(walk.getTarget(), player)) brain.eraseMemory(MemoryModuleType.WALK_TARGET);
            if (tracks(memory(brain, MemoryModuleType.LOOK_TARGET), player)) brain.eraseMemory(MemoryModuleType.LOOK_TARGET);
            stopped = true;
        }
        // Brain-based mobs can implement getTarget via ATTACK_TARGET. Check again after erasing it.
        if (mob.getTarget() == player) {
            mob.setTarget(null);
            stopped = true;
        }
        if (stopped && mob.getTarget() == null && memory(brain, MemoryModuleType.ATTACK_TARGET) == null)
            mob.getNavigation().stop();
        return stopped;
    }

    private static boolean tracks(PositionTracker tracker, ServerPlayer player) {
        return tracker instanceof EntityTracker entity && entity.getEntity() == player;
    }

    private static <T> T memory(Brain<?> brain, MemoryModuleType<T> type) {
        var value = brain.getMemoryInternal(type);
        return value == null ? null : value.orElse(null);
    }
}
