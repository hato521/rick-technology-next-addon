package cn.zzydd.ricktechnology.addon.parallel.terrain;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.parallel.MirrorChunkPipeline;
import cn.zzydd.ricktechnology.addon.parallel.UniverseDimension;
import cn.zzydd.ricktechnology.addon.parallel.UniverseTraits;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;

/** OP-only planning query. Not /locate, not a StructureStart, no chunk/region requests.
 * Register once from the server command event. No periodic jobs, tickets or cancellation state. */
public final class MacroLocate {
    private MacroLocate() {}
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("rick_macro").requires(source -> source.hasPermission(2))
            .then(Commands.literal("nearest").executes(context -> nearest(context.getSource()))));
    }
    public static int nearest(CommandSourceStack source) {
        if (!source.hasPermission(2)) {
            source.sendFailure(Component.literal("仅 OP 可以查询大型地貌规划。")); return 0;
        }
        var level = source.getLevel();
        var entry = MirrorChunkPipeline.entry(level);
        if (entry == null || UniverseDimension.of(level) != UniverseDimension.OVERWORLD) {
            source.sendFailure(Component.literal("请在平行宇宙主世界查询大型地貌规划。")); return 0;
        }
        if (!entry.traits().initialized() || entry.traits().macro() == UniverseTraits.Macro.NONE) {
            source.sendFailure(Component.literal("这个宇宙没有局部大型地貌规划。")); return 0;
        }
        if (entry.traits().macro() == UniverseTraits.Macro.FLOOD) {
            source.sendSuccess(() -> Component.literal("全局淹没：水位 H=" + entry.traits().floodHeight()
                + "，最高完整水方块 Y=" + (entry.traits().floodHeight() - 1) + "；没有局部规划中心。"), false);
            return entry.traits().floodHeight();
        }
        var nearest = MacroTerrain.planner(level, entry).nearest((long)Math.floor(source.getPosition().x),
            (long)Math.floor(source.getPosition().z)).orElseThrow();
        var site = nearest.site();
        var position = Component.literal("[" + site.x() + ", ~, " + site.z() + "]").withStyle(style -> style
            .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/tp @s " + site.x() + " ~ " + site.z()))
            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                Component.literal("仅填入指令，不会执行传送或加载；此处未验证可见地貌或安全落脚点。"))));
        source.sendSuccess(() -> Component.literal("最近规划中心（" + label(entry.traits().macro()) + "）")
            .append(position).append("，水平距离约 " + Math.round(Math.sqrt(nearest.distanceSquared()))
                + " 格。只是确定性规划，可能被地形遮掩；未加载或生成任何区块。"), false);
        Diagnostics.debug("PARALLEL_MACRO_LOCATE", "universe", entry.id(), "macro", entry.traits().macro(),
            "x", site.x(), "z", site.z(), "checked", nearest.candidatesChecked());
        return 1;
    }
    private static String label(UniverseTraits.Macro macro) {
        return switch (macro) {
            case CRATER -> "陨石坑"; case RIFT -> "裂谷"; case CANOPY -> "巨型林冠／菌林";
            case CUT -> "几何切割"; case COLLAPSE -> "塌陷／地下天窗"; default -> macro.name();
        };
    }
}
