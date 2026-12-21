package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork.OwnerCue;
import cn.zzydd.ricktechnology.addon.sound.AddonSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

/** ClientTargetState receives one private decision. A dimension load may still cover the portal exit. */
final class OwnerSounds {
    private static final int GAP = 7;
    private static LocalPlayer listener;
    private static int remaining, delay;
    private OwnerSounds() {}

    static void receive(OwnerCue cue) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        switch (cue) {
            case REENTRY -> play(mc, AddonSounds.PHASE_READY.get(), 0.708f);
            case RESCUE -> play(mc, AddonSounds.PHASE_READY.get(), 1);
            case REFLEX -> play(mc, AddonSounds.PHASE_REFLEX.get(), 1);
            case FULL_HEAT -> {
                listener = mc.player;
                remaining = 3;
                delay = 0;
            }
        }
    }

    static void clear() {
        listener = null;
        remaining = delay = 0;
    }

    // ClientEvents.END paces the three starts, independent of network jitter and rendered FPS.
    static void tick() {
        if (remaining == 0) return;
        var mc = Minecraft.getInstance();
        if (listener != mc.player || mc.level == null || !listener.isAlive()) {
            clear();
            return;
        }
        if (mc.isPaused() || mc.screen instanceof ReceivingLevelScreen) return;
        if (delay > 0 && --delay > 0) return;
        play(mc, AddonSounds.HEAT_WARNING.get(), 1);
        if (--remaining == 0) clear();
        else delay = GAP;
    }

    private static void play(Minecraft mc, SoundEvent event, float volume) {
        mc.getSoundManager().play(new SimpleSoundInstance(event.getLocation(), SoundSource.PLAYERS,
                volume, 1, mc.level.random, false, 0, SoundInstance.Attenuation.NONE, 0, 0, 0, true));
        Diagnostics.debug("OWNER_SOUND","sound",event.getLocation(),"volume",volume,"tick",mc.player.tickCount);
    }
}
