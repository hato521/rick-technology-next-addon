/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code core/Availability.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code network/AddonNetwork.java}、{@code client/ClientTargetState.java}、{@code server/ServerRuntime.java}
 * {@code client/TargetScreen.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.network;

import cn.zzydd.ricktechnology.addon.core.Availability;
import net.minecraft.network.chat.Component;
import java.util.UUID;

public record TargetRow(UUID id, UUID entityId, String name, boolean translateName, boolean player,
                        boolean bound, Availability availability, String dimension) {
    public String displayName() {
        return translateName ? Component.translatable(name).getString() : name;
    }
}
