package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.prime.*;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.UUID;

/** Only the successful server-side right click sends Open. Both buttons share the server-confirmed round. */
public final class PrimeDialogue extends Screen {
    private final PrimeActor actor;
    private Button join, refuse;
    private boolean submitted;
    private int sentRound;
    private PrimeDialogue(PrimeActor actor) { super(Component.literal("prime rick")); this.actor = actor; }
    public static void open(UUID actorId) {
        var actor = PrimePlayback.find(actorId);
        var mc = Minecraft.getInstance();
        if (actor != null && mc.player != null && mc.player.getUUID().equals(actor.owner())) mc.setScreen(new PrimeDialogue(actor));
    }
    @Override protected void init() {
        int half = Math.min(90, (width - 32) / 2);
        int y = Math.max(0, height - 47);
        join = addRenderableWidget(Button.builder(Component.translatable("prime.rick_technology_addon.join"), b -> choose(true))
            .bounds(width / 2 - half - 3, y, half, 20).build());
        refuse = addRenderableWidget(Button.builder(Component.translatable("prime.rick_technology_addon.refuse"), b -> choose(false))
            .bounds(width / 2 + 3, y, half, 20).build());
        refresh();
    }
    private void choose(boolean accept) {
        if (!join.active) return;
        sentRound = actor.step().round();
        submitted = true;
        AddonNetwork.send(new PrimeInvitation.Answer(actor.getUUID(), sentRound, accept));
        refresh();
    }
    private void refresh() {
        var step = actor.step();
        var caption = PrimePlayback.caption(actor);
        if (submitted && step != null && step.round() != sentRound) submitted = false;
        join.active = refuse.active = !submitted && step != null && step.round() != 0 && caption == step;
    }
    @Override public void tick() {
        if (actor.isRemoved() || (actor.step() != null && actor.step().exit() && PrimePlayback.caption(actor) == actor.step())
            || actor.level() != minecraft.level || minecraft.player == null || actor.distanceToSqr(minecraft.player) > 36) {
            onClose(); return;
        }
        refresh();
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        int panelWidth = Math.min(330, width - 12);
        int left = (width - panelWidth) / 2, bottom = height - 20;
        var cue = PrimePlayback.caption(actor);
        var message = Component.translatable(cue == null ? "prime.rick_technology_addon.question" : cue.captionKey());
        var lines = font.split(message, panelWidth - 20);
        int top = bottom - 55 - lines.size() * (font.lineHeight + 1);
        g.fill(left, top, left + panelWidth, bottom, 0xff101010);
        g.fill(left + 2, top + 2, left + panelWidth - 2, bottom - 2, 0xff696566);
        g.fill(left + 3, top + 3, left + panelWidth - 3, bottom - 3, 0xf4212022);
        // The owner alone can open this panel. Use the same audible cue as the subtitle,
        // including while a queued recording finishes after the server has advanced.
        Component speaker = cue != null && cue.playerVoice() && minecraft.player != null
            ? Component.literal(minecraft.player.getGameProfile().getName()) : title;
        g.drawCenteredString(font, speaker, width / 2, top + 7, 0xffffbf4d);
        int y = top + 21;
        for (var line : lines) { g.drawCenteredString(font, line, width / 2, y, 0xffffffff); y += font.lineHeight + 1; }
        super.render(g, mouseX, mouseY, partial);
    }
}
