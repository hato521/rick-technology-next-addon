package cn.zzydd.ricktechnology.addon;

import cn.zzydd.mcmod.rick_technology.api.PortalFire.Reason;
import cn.zzydd.ricktechnology.addon.core.FailureWindow;
import cn.zzydd.ricktechnology.addon.core.FireOutcome;
import java.util.EnumSet;

public final class FireOutcomeTest {
    public static void main(String[] args) {
        // Eligibility precedes the per-gun BTC, tier and actual-price checks.
        var candidates = EnumSet.of(Reason.COOLDOWN, Reason.NO_TARGET, Reason.INTERFERENCE,
            Reason.EXTERNAL_REQUIRES_YELLOW, Reason.DENIED, Reason.PREPARATION_FAILED, Reason.FAILED);
        for (Reason reason : Reason.values()) {
            assert FireOutcome.permitsFeedback(reason, false) == candidates.contains(reason) : reason;
            assert !FireOutcome.permitsFeedback(reason, true) : "Already handled: " + reason;
        }

        var window = new FailureWindow();
        assert accept(window, 20, Reason.DENIED, false);
        assert !accept(window, 39, Reason.INTERFERENCE, false);
        assert !accept(window, 40, Reason.STALE, false);
        assert !accept(window, 40, Reason.CANCELLED, false);
        assert !accept(window, 40, Reason.FAILED, true) : "Late callback after an extension veto must stay silent";
        assert accept(window, 40, Reason.PREPARATION_FAILED, false) : "No extension or muted result may occupy the next window";
        assert !accept(window, 40, Reason.FAILED, false);
        assert accept(new FailureWindow(), 40, Reason.FAILED, false) : "Independent owners do not share a window";
        System.out.println("PASS firing outcomes: all terminal reasons, handled vetoes, stale and cancelled replies, independent 20-tick windows");
    }

    private static boolean accept(FailureWindow window, long now, Reason reason, boolean handled) {
        return FireOutcome.permitsFeedback(reason, handled) && window.begin(now);
    }
}
