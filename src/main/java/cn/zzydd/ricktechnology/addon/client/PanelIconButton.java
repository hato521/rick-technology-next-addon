package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.screen.GlassControls;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** The shared console supplies the button surface. Each addon action retains its own icon and narration. */
abstract class PanelIconButton extends Button {
    private final GlassControls.Hover hover = new GlassControls.Hover();

    PanelIconButton(int x, int y, int width, int height, Component label, OnPress press) {
        super(x, y, width, height, label, press, DEFAULT_NARRATION);
    }

    @Override protected void renderWidget(GuiGraphics g, int x, int y, float partial) {
        if (!cn.zzydd.mcmod.rick_technology.client.screen.ConsoleAppearance.glass()) {
            super.renderWidget(g, x, y, partial);
            return;
        }
        var client = Minecraft.getInstance();
        boolean highlighted = isHovered() || isFocused() && client.getLastInputType().isKeyboard();
        hover.draw(g, getX(), getY(), getWidth(), getHeight(), highlighted, active, 0xffa7d3dc);
        renderString(g, client.font, active ? 0xffeef8fa : 0xffacbcc0);
    }
}
