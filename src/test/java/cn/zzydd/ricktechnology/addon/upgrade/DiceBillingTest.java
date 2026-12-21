package cn.zzydd.ricktechnology.addon.upgrade;

import java.util.Arrays;

/** Exhaust all 216 equally likely sequences without changing the production random source. */
public final class DiceBillingTest {
    private DiceBillingTest() {}

    public static void main(String[] args) {
        verify();
        System.out.println("PASS dice billing: 216 sequences, 144/36/18/12/5/1, net 125.5");
    }

    public static void verify() {
        int[] counts = new int[DiceBilling.Prize.values().length];
        double net = 0;
        for (int i = 0; i < 216; i++) {
            int[] sequence = {1 + i / 36, 1 + i / 6 % 6, 1 + i % 6};
            int[] used = {0};
            var prize = DiceBilling.draw(() -> sequence[used[0]++]);
            counts[prize.ordinal()]++;
            assert used[0] == (sequence[0] < 6 ? 1 : sequence[1] < 6 ? 2 : 3);
            if (sequence[0] <= 4) assert prize == DiceBilling.Prize.PAY;
            if (sequence[0] == 5) assert prize == DiceBilling.Prize.FREE;
            if (sequence[0] == 6) assert prize.bonus > 0;
            net += prize == DiceBilling.Prize.PAY ? 1 : -prize.bonus;
        }
        assert Arrays.equals(counts, new int[]{144, 36, 18, 12, 5, 1});
        assert net == 125.5;
    }
}
