package cn.zzydd.ricktechnology.addon.citadel.trade;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.random.RandomGenerator;

import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeCatalog.Entry;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeCatalog.Pool;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradePolicy.Roll;

public final class CitadelTradePolicyTest {
    public static void main(String[] args) {
        List<Entry> entries = CitadelTradeCatalog.entries();
        require(entries.size() == 30, "catalog size");
        require(new HashSet<>(entries.stream().map(Entry::itemId).toList()).size() == 28, "two universal modules retain two quotes each");
        require(entries.stream().filter(entry -> entry.pool() == Pool.NORMAL).count() == 11, "11 ordinary entries");
        require(entries.stream().filter(entry -> entry.pool() == Pool.RARE).count() == 19, "19 rare entries");
        require(entries.get(0).scrapThirtySeconds() == 64, "aether anchor: exactly two scraps");
        for (Entry entry : entries) {
            require(entry.maxUses() == (entry.id().matches("N0[1-3]") ? 3 : 1), "stock: " + entry.id());
            var neutral = CitadelTradePolicy.price(entry, 1.0, 0, id -> 64);
            var high = CitadelTradePolicy.price(entry, 1.5, 20, id -> 64);
            require(neutral.primaryCount() == entry.primary().count(), "base A price unchanged");
            require(neutral.secondaryCount() == (entry.secondary() == null ? 0 : entry.secondary().count()), "base B price unchanged");
            require(high.primaryCount() == Math.round(entry.primary().count() * 1.8), "max multiplier without A clipping");
            require(high.secondaryCount() == Math.round(neutral.secondaryCount() * 1.8), "max multiplier without B clipping");
        }

        Entry dual = entries.get(2);
        var half = CitadelTradePolicy.price(dual, 0.5, 0, id -> 64);
        require(half.primaryCount() == 1 && half.secondaryCount() == 2, "two independent half-up payment slots");
        require(CitadelTradePolicy.price(dual, 0.5, -20, id -> 64).primaryCount() == 1, "minimum one");
        require(CitadelTradePolicy.price(dual, 1.5, 20, id -> 3).secondaryCount() == 3, "scaled clip to real stack limit");
        try {
            CitadelTradePolicy.price(dual, 1.0, 0, id -> 2);
            throw new AssertionError("unexpressible base price must fail rather than clip");
        } catch (IllegalArgumentException expected) {
            require(expected.getMessage().contains("base payment"), "base price failure reason");
        }

        Roll rare = roll(0, 20, 0, 0, 0, 19, 18);
        require(rare.percent() == -20, "discount endpoint");
        require(rare.offers().stream().map(offer -> offer.entry().id()).toList().equals(List.of("N01", "N02", "N03", "R19")),
            "draw without replacement; gate 19 includes one weighted rare offer");
        require(rare.offers().get(2).secondaryCount() == 2, "same individual percent on every offer and slot");
        Roll common = roll(1, 4, 0, 0, 20);
        require(common.percent() == 0 && common.offers().size() == 3 && common.offers().get(0).entry().id().equals("N02"),
            "baseline band, weighted boundary, gate 20 excludes rare");
        require(roll(2, 20, 0, 0, 0, 99).percent() == 20, "markup endpoint");
        require(rollAt(0.0, 1, 0, 0, 0, 0).offers().size() == 3, "C6 zero excludes a zero gate draw");
        require(rollAt(1.0, 1, 0, 0, 0, 99, 0).offers().size() == 4, "C6 one admits every gate draw");
        require(rollAt(0.371, 1, 0, 0, 0, 37, 0).offers().size() == 4, "fractional C6 precision");
        require(rollAt(0.37, 1, 0, 0, 0, 37).offers().size() == 3, "C6 test uses strict less-than");
        System.out.println("PASS CitadelTradePolicyTest");
    }

    private static Roll roll(Integer... draws) {
        return rollAt(CitadelTradePolicy.DEFAULT_RARE_CHANCE, draws);
    }

    private static Roll rollAt(double rareChance, Integer... draws) {
        var iterator = Arrays.asList(draws).iterator();
        RandomGenerator random = new RandomGenerator() {
            @Override public long nextLong() { throw new AssertionError("unexpected nextLong"); }
            @Override public double nextDouble() { return nextInt(100) / 100.0; }
            @Override public int nextInt(int bound) { return nextInt(0, bound); }
            @Override public int nextInt(int origin, int bound) {
                int value = iterator.next();
                require(origin <= value && value < bound, "scripted value outside RNG bounds");
                return value;
            }
        };
        Roll roll = CitadelTradePolicy.roll(random, 1.0, rareChance, id -> 64);
        require(!iterator.hasNext(), "no unexpected roll draws");
        return roll;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
