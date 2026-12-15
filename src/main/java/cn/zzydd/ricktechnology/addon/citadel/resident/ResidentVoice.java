package cn.zzydd.ricktechnology.addon.citadel.resident;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.sound.AddonSounds;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;

/** Owned by one resident. CitadelMerchantMenu owns the separate per-buyer browse timer. */
final class ResidentVoice {
    static final int BROWSE_DELAY = 240;
    private static final int MIN_GAP = 40;

    private final RandomSource random = RandomSource.create();
    private final long[] nextCue = new long[ResidentVoiceCue.values().length];
    private long nextVoice;
    private ResidentVoiceCue activity;
    private long nextActivity;

    void activity(CitadelResident resident, ServerLevel level, ResidentVoiceCue cue) {
        long now = level.getGameTime();
        if (activity != cue) {
            activity = cue;
            if (cue != null) nextActivity = now + cue.cooldown;
            return;
        }
        if (cue != null && now >= nextActivity) {
            nextActivity = now + cue.cooldown;
            say(resident, level, cue);
        }
    }

    void pauseActivity() { activity = null; }

    void alert(CitadelResident resident, ServerLevel level) {
        nextCue[ResidentVoiceCue.HOSTILE.ordinal()] = level.getGameTime() + ResidentVoiceCue.HOSTILE.cooldown;
        say(resident, level, ResidentVoiceCue.COMBAT_ALERT);
    }

    void say(CitadelResident resident, ServerLevel level, ResidentVoiceCue cue) {
        say(resident, level, cue, cue.chance);
    }

    long readyAt() { return nextVoice; }

    boolean roll(int chance) { return chance >= 100 || random.nextInt(100) < chance; }

    void browse(CitadelResident resident, ServerLevel level) {
        say(resident, level, ResidentVoiceCue.BROWSE_NO_BUY, 100);
    }

    private void say(CitadelResident resident, ServerLevel level, ResidentVoiceCue cue, int chance) {
        if (resident.isSilent() || resident.isRemoved() || (CitadelResidents.inCity(level) && !CitadelResidents.open(level))) return;
        long now = level.getGameTime();
        if (now < nextCue[cue.ordinal()] || (!cue.urgent && now < nextVoice)) return;
        nextCue[cue.ordinal()] = now + Math.max(1, cue.cooldown);
        if (!roll(chance)) return;

        int variant = random.nextInt(cue.variants());
        nextVoice = now + MIN_GAP;
        level.playSound(null, resident.getX(), resident.getEyeY(), resident.getZ(),
            AddonSounds.residentVoice(cue, variant), cue.source, .85F, 1F);
        if (Diagnostics.isDetailed()) {
            Diagnostics.debug("CITADEL_RESIDENT_VOICE", "resident", resident.getUUID(),
                "sound", cue.soundKey(variant), "at", resident.blockPosition());
        }
    }
}
