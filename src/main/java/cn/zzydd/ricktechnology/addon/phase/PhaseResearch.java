package cn.zzydd.ricktechnology.addon.phase;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.compat.EntityIdentity;
import cn.zzydd.ricktechnology.addon.research.Research;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.player.Player;

/** Research policy only. Every successful entry, including an automatic one, uses VoidPhase.ACTIVE. */
public final class PhaseResearch {
    private static final String KEY = "rick_technology_addon:phase_charge";
    private PhaseResearch() {}

    private static long now(ServerPlayer player) { return player.serverLevel().getServer().overworld().getGameTime(); }

    private static CompoundTag state(Player player, boolean create) {
        CompoundTag root = EntityIdentity.data(player);
        if (root.get(KEY) instanceof CompoundTag tag) return tag;
        if (!create) return null;
        CompoundTag tag = new CompoundTag();
        root.put(KEY, tag);
        return tag;
    }

    public static void prepare(ServerPlayer player) {
        // Login and actual research changes prime the capacitor. Keep the same queued roll if
        // the player or host disables triggering and later turns it back on.
        if (Research.study(player).choice(1) == 1) prepare(player, state(player, true), now(player));
    }

    private static void prepare(ServerPlayer player, CompoundTag data, long time) {
        if (PhaseCharge.needsSample(data, time)) PhaseCharge.prepare(data, player.getRandom().nextDouble());
    }

    static void tick(ServerPlayer player) {
        CompoundTag data = state(player, false);
        if (data == null || !PhaseCharge.pending(data) && !PhaseCharge.hot(data)) return;
        long time = now(player);
        if (PhaseCharge.pending(data)) prepare(player, data, time);
        if (PhaseCharge.hot(data)) PhaseCharge.heatTick(data, time, player.isOnFire() || onHeat(player));
    }

    static void interrupted(Player player) {
        CompoundTag data = state(player, false);
        if (data != null) PhaseCharge.interrupted(data);
    }

    static void clone(Player original, Player player) {
        CompoundTag old = state(original, false);
        if (old == null) return;
        CompoundTag data = old.copy();
        PhaseCharge.interrupted(data);
        EntityIdentity.data(player).put(KEY, data);
    }

    public static int cooldown(ServerPlayer player) {
        CompoundTag data = state(player, false);
        return data == null ? 0 : PhaseCharge.remaining(data, now(player));
    }

    public static boolean busy(ServerPlayer player) {
        return VoidState.active(player) || echoReady(player);
    }

    private static boolean thermal(DamageSource source) {
        return source.is(DamageTypes.LAVA) || source.is(DamageTypes.IN_FIRE)
                || source.is(DamageTypes.ON_FIRE) || source.is(DamageTypes.HOT_FLOOR);
    }

    private static boolean instant(DamageSource source) {
        return source.is(DamageTypes.PLAYER_ATTACK) || source.is(DamageTypes.MOB_ATTACK)
                || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO) || source.is(DamageTypes.STING)
                || source.is(DamageTypeTags.IS_PROJECTILE) || source.is(DamageTypeTags.IS_EXPLOSION)
                || source.is(DamageTypeTags.IS_FALL) || source.is(DamageTypes.LIGHTNING_BOLT)
                || source.is(DamageTypes.CACTUS);
    }

    private static boolean onHeat(ServerPlayer player) {
        return player.isInLava() || new VoidGeometry(player.serverLevel()).touchesHeat(player);
    }

    /**
     * One final positive damage event per actual hit. Shielding, armor and absorption are already
     * settled by Forge. Wait until this point so a blocked hit never consumes a prepared draw.
     */
    static boolean reflect(ServerPlayer player, DamageSource source) {
        if (VoidState.active(player) || !player.isAlive() || player.isRemoved() || player.isSpectator()
                || player.isPassenger() || player.isFallFlying() || player.isSleeping()
                || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY) || source.is(DamageTypes.GENERIC_KILL)
                || !Research.reflex(player)) return false;
        boolean heat = thermal(source);
        if (!heat && !instant(source)) return false;
        CompoundTag data = state(player, false);
        long time = now(player);
        if (data == null || !PhaseCharge.ready(data, time, heat)) return false;

        // Do not poll inventories at rest. Reserve the exact same multi-gun eligibility as a paid entry.
        var first = VoidPhase.freeSource(player);
        if (first == null) return false;
        if (!PhaseCharge.reflect(data, time, heat, Research.reflexChance(), Research.reflexCooldownTicks())) {
            Diagnostics.debug("RESEARCH_REFLEX_MISS", "owner", player.getUUID(), "source", source.getMsgId());
            return false;
        }
        Flash flash = new Flash(source, heat, time);
        if (!VoidPhase.enter(player, false, flash, first)) return false;
        message(player, heat ? "phase_reflex_heat" : "phase_reflex");
        Diagnostics.info("RESEARCH_REFLEX", "owner", player.getUUID(), "source", source.getMsgId(), "ticks", flash.limit);
        return true;
    }

    /** Auto-release timer on the existing session. Never creates separate collision or protection rules. */
    static final class Flash {
        DamageSource hit;
        final long start;
        final int limit;
        final boolean heat;
        private long lastHot;

        Flash(DamageSource source, boolean heat, long start) {
            this.hit = source;
            this.start = this.lastHot = start;
            this.heat = heat;
            this.limit = heat ? Research.reflexHeatTicks() : PhaseCharge.FLASH_TICKS;
        }

        boolean done(ServerPlayer player) {
            long time = now(player);
            if (heat) {
                // The burn counter outlives the actual lava/fire. Only physical contact extends the tail.
                if (onHeat(player)) lastHot = time;
                else if (time - lastHot >= PhaseCharge.HEAT_TAIL) {
                    player.clearFire();
                    return true;
                }
            }
            return time - start >= limit;
        }
    }

    static void offerEcho(ServerPlayer player) {
        if (!Research.echo(player) || !PhaseCharge.offerEcho(state(player, true), now(player))) return;
        message(player, "phase_echo_ready");
        Diagnostics.debug("RESEARCH_ECHO_READY", "owner", player.getUUID());
    }

    static boolean echoReady(ServerPlayer player) {
        CompoundTag data = state(player, false);
        return data != null && PhaseCharge.echoReady(data, now(player)) && Research.echo(player);
    }

    static void useEcho(ServerPlayer player) {
        PhaseCharge.useEcho(state(player, true), now(player));
        message(player, "phase_echo_used");
        Diagnostics.info("RESEARCH_ECHO", "owner", player.getUUID());
    }

    private static void message(ServerPlayer player, String key) {
        player.displayClientMessage(Component.translatable("message.rick_technology_addon." + key)
                .withStyle(ChatFormatting.AQUA), true);
    }
}
