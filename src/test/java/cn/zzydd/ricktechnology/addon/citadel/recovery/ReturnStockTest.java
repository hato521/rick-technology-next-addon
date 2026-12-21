package cn.zzydd.ricktechnology.addon.citadel.recovery;

public final class ReturnStockTest {
    public static void main(String[] args) {
        expect(0, 0, 0, 49, 0, 64, 49, 49);
        expect(0, 0, 49, 49, 0, 64, 0, 49);
        expect(0, 0, 49, 57, 14, 50, 8, 57);
        expect(0, 0, 49, 57, 56, 8, 1, 57);
        expect(0, 0, 57, 42, 0, 64, 0, 57);
        expect(0, 0, 57, 57, 0, 64, 0, 57);
        expect(0, 4, 57, 42, 20, 44, 22, 42);
        expect(0, 4, 57, 42, 54, 10, 0, 42);
        expect(4, 4, 42, 57, 0, 15, 15, 57);
        expect(4, 4, 42, 57, 0, 14, -1, -1);
        expect(5, 4, 42, 57, 0, 64, -1, -1);
        expect(0, 0, 0, Integer.MAX_VALUE, 0, 27 * 64, -1, -1);
        expect(0, 0, 0, 0, 0, 64, -1, -1);
        expect(0, 0, 0, 1, 0, 1, 1, 1);
        // Arbitrary sequences of withdrawals, reloads and price changes cannot mint a second fare.
        var random = new java.util.Random(61217);
        int maximum = 0, granted = 0, items = 0;
        for (int n = 0; n < 100_000; n++) {
            int price = 1 + random.nextInt(64);
            items -= random.nextInt(items + 1);
            var step = ReturnStock.plan(3, 3, maximum, price, items, 64 - items);
            if (step == null) throw new AssertionError("valid fare did not fit");
            granted += step.add();
            items += step.add();
            maximum = Math.max(price, maximum);
            if (step.funded() != maximum || granted != maximum || items > maximum) {
                throw new AssertionError("double funding at " + n);
            }
        }
        // A move or reload carries both the grant epoch and the highest funded fare, even
        // while the next epoch has no free space. An interrupted delivery must not spend twice.
        expect(12, 12, 49, 57, 17, 8, 8, 57);
        expect(12, 13, 57, 49, 17, 31, -1, -1);
        expect(12, 13, 57, 49, 17, 32, 32, 49);
        expect(13, 13, 49, 49, 0, 64, 0, 49);
        expect(13, 14, 49, 42, 64, 0, 0, 42);
        expect(14, 14, 42, 57, 0, 15, 15, 57);
        System.out.println("PASS ReturnStockTest edges=20 steps=100000");
    }

    private static void expect(long previous, long reset, int funded, int price, int present, int space,
                               int add, int ceiling) {
        var result = ReturnStock.plan(previous, reset, funded, price, present, space);
        if (add < 0 ? result != null : !new ReturnStock(add, ceiling).equals(result)) {
            throw new AssertionError("expected " + add + "/" + ceiling + ", got " + result);
        }
    }
}
