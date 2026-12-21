package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.item.PortalFluidItem;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.upgrade.FullBottleRecipe;
import cn.zzydd.ricktechnology.addon.upgrade.FullBottleRecipe.BottleIssue;
import cn.zzydd.ricktechnology.addon.upgrade.GunUpgradeCheck;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ContainerScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** 【原版工作台】黄枪升级与无尽模块共用结果格下方的提醒，不接收输入，不改物品。 */
@Mod.EventBusSubscriber(modid = RickTechnologyAddon.ID, value = Dist.CLIENT)
public final class GunUpgradeWarning {
    private static final ResourceLocation RECIPE = new ResourceLocation("rick_technology", "evil_morty_portal_gun");
    private static final int LOW = 0xff990d0d, HIGH = 0xff692396;
    // 诊断只保留上一条提示的值，不持有界面、玩家或物品栈，不参与绘制判断。
    private record Report(int menu, ResourceLocation recipe, BottleIssue issue) {}
    private static Report lastReport;

    @SubscribeEvent
    public static void draw(ContainerScreenEvent.Render.Foreground event) {
        if (!(event.getContainerScreen() instanceof CraftingScreen screen)) return;
        var menu = screen.getMenu();
        var output = menu.getSlot(menu.getResultSlotIndex());
        var center = menu.getSlot(5);
        var mc = Minecraft.getInstance();
        if (mc.level == null || output.hasItem() || !center.hasItem() || !(center.container instanceof CraftingContainer grid)) {
            lastReport = null;
            return;
        }
        // Forge 前景坐标已相对工作台，随配方书一起移动。
        int x = output.x + 8, y = output.y + 25;
        if (center.getItem().getItem() instanceof PortalFluidItem fluid) {
            bottles(event.getGuiGraphics(), mc, screen, grid, fluid, x, y);
            return;
        }
        lastReport = null;
        if (!center.getItem().is(ModItems.RICK_PORTAL_GUN.get())
                || !(mc.level.getRecipeManager().byKey(RECIPE).orElse(null) instanceof GunUpgradeCheck check)) return;
        int count = check.rtaddon$checkUpgrade(grid, mc.level);
        if (count <= 0) return;

        line(event.getGuiGraphics(), mc.font, x, y, LOW, Component.translatable("gui.rt.upgrade.installed", count));
        line(event.getGuiGraphics(), mc.font, x, y + 11, LOW, Component.translatable("gui.rt.upgrade.remove_first"));
    }

    private static void bottles(GuiGraphics graphics, Minecraft mc, CraftingScreen screen, CraftingContainer grid,
                                PortalFluidItem fluid, int x, int y) {
        var module = fluid == ModItems.GREEN_PORTAL_REAGENT.get() ? UpgradeRegistry.GREEN
                : fluid == ModItems.YELLOW_PORTAL_REAGENT.get() ? UpgradeRegistry.YELLOW : null;
        BottleIssue issue = module != null && mc.level.getRecipeManager().byKey(module.getId()).orElse(null) instanceof FullBottleRecipe recipe
                && recipe.getResultItem(mc.level.registryAccess()).is(module.get())
                ? recipe.workbenchIssue(grid, mc.level, fluid) : null;
        if (issue != null && Diagnostics.isDetailed()) {
            var report = new Report(screen.getMenu().containerId, module.getId(), issue);
            if (!report.equals(lastReport)) {
                Diagnostics.debug("MODULE_BOTTLE_HINT", "recipe", report.recipe(), "lowSlots", issue.lowSlots(),
                        "highSlots", issue.highSlots(), "missing", issue.missingUses());
                lastReport = report;
            }
        } else lastReport = null;
        if (issue == null) return;

        // 工作台槽 0 为结果，1～9 对应输入。只描格角，避开图标和堆数。
        for (int i = 0; i < 9; i++) {
            int bit = 1 << i;
            if (((issue.lowSlots() | issue.highSlots()) & bit) == 0) continue;
            var slot = screen.getMenu().getSlot(i + 1);
            int color = (issue.lowSlots() & bit) != 0 ? LOW : HIGH;
            corners(graphics, slot.x - 1, slot.y - 1, color);
        }
        int low = Integer.bitCount(issue.lowSlots()), high = Integer.bitCount(issue.highSlots());
        line(graphics, mc.font, x, y, high == 0 ? LOW : HIGH, high == 0
                ? Component.translatable("gui.rt.bottles.low", low)
                : Component.translatable("gui.rt.bottles.high", high));
        line(graphics, mc.font, x, y + 11, low == 0 ? HIGH : LOW, low == 0
                ? Component.translatable("gui.rt.bottles.replace")
                : Component.translatable("gui.rt.bottles.missing", issue.missingUses()));
    }

    private static void corners(GuiGraphics g, int x, int y, int color) {
        for (int dx = 0; dx <= 17; dx += 17) {
            for (int dy = 0; dy <= 17; dy += 17) {
                int u = x + dx, v = y + dy;
                int left = dx == 0 ? u : u - 3, top = dy == 0 ? v : v - 3;
                g.fill(left, v, left + 4, v + 1, color);
                g.fill(u, top, u + 1, top + 4, color);
            }
        }
    }

    private static void line(GuiGraphics graphics, Font font, int x, int y, int color, Component text) {
        graphics.drawString(font, text, x - font.width(text) / 2, y, color, false);
    }
}
