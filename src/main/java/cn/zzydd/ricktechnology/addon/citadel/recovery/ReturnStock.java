package cn.zzydd.ricktechnology.addon.citadel.recovery;

/** A city reset starts one shared fare. Deposits count towards it, withdrawals never undo a grant. */
record ReturnStock(int add, int funded) {
    static ReturnStock plan(long previousReset, long reset, int funded, int price, int present, int space) {
        if (previousReset < 0 || previousReset > reset || funded < 0 || price < 1 || present < 0 || space < 0) {
            return null;
        }
        int already = previousReset == reset ? funded : 0;
        int add = Math.max(0, price - Math.max(already, present));
        return add > space ? null : new ReturnStock(add, Math.max(already, price));
    }
}
