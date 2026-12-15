/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code network/AddonNetwork.java}、{@code client/ClientNotices.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code client/ClientTargetState.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import java.util.Locale;

/** One native red actionbar line, shared with all addon notices. */
final class BindingNotices {
    private BindingNotices() {}
    static void show(AddonNetwork.BindingRejected rejected) {
        Minecraft mc=Minecraft.getInstance();
        if (mc.player==null) return;
        var title=Component.translatable("message.rick_technology_addon.reject."
            +rejected.reason().name().toLowerCase(Locale.ROOT),rejected.limit()).withStyle(ChatFormatting.RED);
        ClientNotices.show(title);
    }
}
