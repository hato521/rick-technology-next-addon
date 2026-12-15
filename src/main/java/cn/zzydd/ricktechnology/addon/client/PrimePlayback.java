package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.prime.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.IdentityHashMap;
import java.util.Map;

/** Active tracked pictures only. Panel open/close never starts or stops playback. */
@Mod.EventBusSubscriber(modid = RickTechnologyAddon.ID, value = Dist.CLIENT)
public final class PrimePlayback {
    private static final Map<PrimeActor, PrimePlayback> ACTIVE = new IdentityHashMap<>();
    private record Pending(PrimeScript cue, int offset) {}
    private final java.util.ArrayDeque<Pending> pending = new java.util.ArrayDeque<>();
    private PrimeScript observed;
    private PrimeVoice voice;
    @SubscribeEvent public static void join(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ClientLevel && event.getEntity() instanceof PrimeActor actor) ACTIVE.put(actor, new PrimePlayback());
    }
    @SubscribeEvent public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ClientLevel && event.getEntity() instanceof PrimeActor actor) {
            var old = ACTIVE.remove(actor);
            if (old != null && old.voice != null) Minecraft.getInstance().getSoundManager().stop(old.voice);
        }
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || Minecraft.getInstance().isPaused()) return;
        ACTIVE.forEach((actor, playback) -> playback.update(actor));
    }
    private void update(PrimeActor actor) {
        if (actor.step() == null || actor.owner() == null) return;
        var sounds = Minecraft.getInstance().getSoundManager();
        var next = actor.step();
        if (next != observed) {
            int offset = observed == null ? actor.elapsed() : 0;
            observed = next;
            if (next.sound != null && offset < next.ticks) pending.addLast(new Pending(next, offset));
        }
        if (voice != null && sounds.isActive(voice)) return;
        voice = null;
        var line = pending.pollFirst();
        if (line != null) {
            voice = new PrimeVoice(actor, line.cue(), line.offset());
            sounds.play(voice);
        }
    }
    static PrimeActor find(java.util.UUID id) {
        for (var actor : ACTIVE.keySet()) if (id.equals(actor.getUUID())) return actor;
        return null;
    }
    static PrimeScript caption(PrimeActor actor) {
        var playback = ACTIVE.get(actor);
        return playback != null && playback.voice != null ? playback.voice.cue : actor.step();
    }
}
