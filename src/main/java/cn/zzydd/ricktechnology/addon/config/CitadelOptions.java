package cn.zzydd.ricktechnology.addon.config;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record CitadelOptions(int capPerDome, double maxHealth, double rangedChance, double escapeChance,
                            double phaseAmongEscapersChance, double rareTradeChance, double tradePriceMultiplier) {
    private static final String CAP = "citadelRickCapPerDome";
    private static final String HEALTH = "citadelRickMaxHealth";
    private static final String RANGED = "citadelRickRangedChance";
    private static final String ESCAPE = "citadelRickEscapeChance";
    private static final String PHASE = "citadelRickPhaseAmongEscapersChance";
    private static final String RARE = "citadelRareTradeChance";
    private static final String PRICE = "citadelTradePriceMultiplier";
    public static final CitadelOptions DEFAULTS = new CitadelOptions(10, 30, .30, .25, .25, .20, 1);
    public static final int MINIMUM_RESIDENTS = 3;

    static CitadelOptions parse(UnmodifiableConfig config, String source, List<String> invalid) {
        return new CitadelOptions(
            Math.max(MINIMUM_RESIDENTS, ConfigValues.integer(CAP, config.get(CAP), source, DEFAULTS.capPerDome, 1, 10, invalid)),
            ConfigValues.decimal(HEALTH, config.get(HEALTH), source, DEFAULTS.maxHealth, 1, 200, invalid),
            ConfigValues.decimal(RANGED, config.get(RANGED), source, DEFAULTS.rangedChance, 0, 1, invalid),
            ConfigValues.decimal(ESCAPE, config.get(ESCAPE), source, DEFAULTS.escapeChance, 0, 1, invalid),
            ConfigValues.decimal(PHASE, config.get(PHASE), source, DEFAULTS.phaseAmongEscapersChance, 0, 1, invalid),
            ConfigValues.decimal(RARE, config.get(RARE), source, DEFAULTS.rareTradeChance, 0, 1, invalid),
            ConfigValues.decimal(PRICE, config.get(PRICE), source, DEFAULTS.tradePriceMultiplier, .50, 1.50, invalid));
    }

    static Map<String, String> templates() {
        Map<String, String> result = new LinkedHashMap<>();
        add(result, CAP, "每座穹顶所有玩家共享的瑞克上限（3～10，旧值1、2按3生效，退场中也计入）", "10");
        add(result, HEALTH, "新个体的生命上限（1～200）", "30.0");
        add(result, RANGED, "新个体成为枪手的概率（0～1）", "0.30");
        add(result, ESCAPE, "新个体具备濒死逃跑能力的概率（0～1）", "0.25");
        add(result, PHASE, "有逃跑能力的个体改为濒死相位的条件概率（0～1）", "0.25");
        add(result, RARE, "新个体获得额外稀有交易的概率（0～1）", "0.20");
        add(result, PRICE, "新个体生成交易的全局价格倍率（0.50～1.50）", "1.00");
        return result;
    }

    private static void add(Map<String, String> templates, String key, String note, String value) {
        templates.put(key, "# " + note + "；默认／非法值 " + value + "。\n" + key + " = " + value + "\n");
    }
}
