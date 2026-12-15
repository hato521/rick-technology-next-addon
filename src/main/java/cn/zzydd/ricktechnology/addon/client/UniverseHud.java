package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.network.UniversePackets;
import cn.zzydd.ricktechnology.addon.parallel.UniverseDimension;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import java.util.List;

/** Independent top HUD. Neither actionbar receipt timing nor BTC owns this state.
 * Linked: UniverseClient dispatches network facts; BtcUniverseBoundaryMixin hides only duplicates. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID, value=Dist.CLIENT)
public final class UniverseHud {
    private static final UniverseHudState STATE = new UniverseHudState();
    private static final Wrapped ENTRY = new Wrapped(), BORDER = new Wrapped();
    private static Component entryText = Component.empty();
    private UniverseHud() {}
    public static UniversePackets.Enter current() {
        var level = Minecraft.getInstance().level;
        return level == null ? null : STATE.entry(level.dimension().location());
    }
    public static void enter(UniversePackets.Enter packet) {
        STATE.enter(packet);
        UniverseDimension child = UniverseDimension.of(packet.dimension());
        if (!packet.active() || child == null) { entryText = Component.empty(); return; }
        entryText = packet.title().copy().append("\n")
            .append(Component.translatable("gui.rick_technology_addon.universe.dimension." + child.suffix()))
            .append("\n").append(Component.translatable(child == UniverseDimension.OVERWORLD
                ? "hud.rick_technology_addon.universe.traits" : "hud.rick_technology_addon.universe.overworld_traits",
                packet.description()));
    }
    public static void border(UniversePackets.Border packet) { STATE.border(packet); }
    public static void clear() {
        STATE.clear(); ENTRY.clear(); BORDER.clear(); entryText = Component.empty();
    }
    public static boolean showingBoundary() {
        var mc = Minecraft.getInstance();
        return mc.player != null && mc.level != null && !mc.options.hideGui
            && STATE.outside(mc.level.dimension().location(), mc.player.getX(), mc.player.getZ());
    }
    public static boolean suppressBtcBoundary() {
        var player = Minecraft.getInstance().player;
        return player != null && UniverseHudLayout.suppressBtcBoundary(showingBoundary(),
            magnitude(player.getX(), player.getZ()));
    }
    private static long magnitude(double x, double z) {
        return Math.max(Math.abs((long)Math.floor(x)), Math.abs((long)Math.floor(z)));
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        var mc = Minecraft.getInstance();
        if (event.phase == TickEvent.Phase.END && mc.level != null && !mc.isPaused())
            STATE.tick(mc.level.dimension().location());
    }
    @SubscribeEvent public static void render(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.options.hideGui) return;
        GuiGraphics graphics = event.getGuiGraphics();
        int top = UniverseHudLayout.TOP, width = graphics.guiWidth();
        // Optional BTC's non-duplicate absolute-border/far-land/code-limit warnings keep their row.
        if (ModList.get().isLoaded("rick_technology_btc") && magnitude(mc.player.getX(), mc.player.getZ()) >= 30_000_000L)
            top += 22;
        if (showingBoundary()) {
            var packet = STATE.border(mc.level.dimension().location());
            List<FormattedCharSequence> lines = BORDER.lines(packet.text(), width);
            top = draw(graphics, lines, top, 1, 0) + 5;
        }
        if (current() != null && STATE.alpha(0) > 0)
            draw(graphics, ENTRY.lines(entryText, width), top, STATE.alpha(mc.isPaused() ? 0 : event.getPartialTick()), STATE.age());
    }
    private static int draw(GuiGraphics graphics, List<FormattedCharSequence> lines, int top, float alpha, int age) {
        if (lines.isEmpty() || alpha * 255 < 4) return top;
        var font = Minecraft.getInstance().font;
        int rows = UniverseHudLayout.rowsAvailable(graphics.guiHeight(), top);
        int first = UniverseHudLayout.pageStart(age, lines.size(), rows);
        var page = lines.subList(first, Math.min(lines.size(), first + rows));
        int textWidth = page.stream().mapToInt(font::width).max().orElse(0) * UniverseHudLayout.SCALE;
        int center = graphics.guiWidth() / 2, bottom = UniverseHudLayout.bottom(top, page.size());
        graphics.fill(center - textWidth / 2 - 7, top - 4, center + (textWidth + 1) / 2 + 7, bottom,
            ((int)(120 * alpha)) << 24);
        var pose = graphics.pose();
        pose.pushPose();
        try {
            pose.translate(center, UniverseHudLayout.textY(top), 0);
            pose.scale(2, 2, 1);
            int color = ((int)(255 * alpha) << 24) | 0xFFFFFF;
            for (int row = 0; row < page.size(); row++)
                graphics.drawString(font, page.get(row), -font.width(page.get(row)) / 2, row * 10, color, true);
        } finally { pose.popPose(); }
        return bottom;
    }
    /** Wrap only when text, viewport or language change, never at world-tick scale. */
    private static final class Wrapped {
        private Component text;
        private int width;
        private Object language;
        private List<FormattedCharSequence> lines = List.of();
        List<FormattedCharSequence> lines(Component value, int screenWidth) {
            Object currentLanguage = net.minecraft.locale.Language.getInstance();
            if (text != value || width != screenWidth || language != currentLanguage) {
                text = value; width = screenWidth; language = currentLanguage;
                lines = Minecraft.getInstance().font.split(value, UniverseHudLayout.wrapWidth(width));
            }
            return lines;
        }
        void clear() { text = null; language = null; lines = List.of(); }
    }
}
