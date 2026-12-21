package cn.zzydd.ricktechnology.addon.core;

import cn.zzydd.mcmod.rick_technology.api.PortalFire;

/** 本体合并同步返回和延迟回调。附属只判断哪些终局允许 FailureFeedback 再核实枪和报价。 */
public final class FireOutcome {
    private FireOutcome() {}

    public static boolean permitsFeedback(PortalFire.Reason reason, boolean handled) {
        if (handled) return false;
        return switch (reason) {
            case OPENED, CANCELLED, STALE, BUSY, NO_POWER, NO_FLUID, OVERLOAD -> false;
            // 本体先判冷却和准备中，再判无目标。只有 COOLDOWN 需要核对 BTC 类型。
            case COOLDOWN, NO_TARGET, INTERFERENCE, EXTERNAL_REQUIRES_YELLOW, DENIED,
                 PREPARATION_FAILED, FAILED -> true;
        };
    }
}
