package cn.zzydd.ricktechnology.addon.citadel.trade;

import java.util.List;

import static cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeCatalog.Currency.*;
import static cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeCatalog.ResultKind.*;

public final class CitadelTradeCatalog {
    public enum Pool { NORMAL, RARE }
    public enum ResultKind { PLAIN, INVISIBILITY, PORTAL_GUN }

    public enum Currency {
        IRON("iron_ingot", 1), GOLD("gold_ingot", 4), DIAMOND("diamond", 16), NETHERITE("netherite_ingot", 144);

        private final String itemId;
        private final int scrapThirtySeconds;

        Currency(String path, int scrapThirtySeconds) {
            this.itemId = "minecraft:" + path;
            this.scrapThirtySeconds = scrapThirtySeconds;
        }

        public String itemId() { return itemId; }
        public int scrapThirtySeconds() { return scrapThirtySeconds; }
    }

    public record Payment(Currency currency, int count) {
        public String itemId() { return currency.itemId(); }
        public int scrapThirtySeconds() { return currency.scrapThirtySeconds() * count; }
    }

    public record Entry(String id, String name, Pool pool, String itemId, int count, int maxUses, int weight,
                        ResultKind resultKind, Payment primary, Payment secondary, String basis) {
        public int scrapThirtySeconds() {
            return primary.scrapThirtySeconds() + (secondary == null ? 0 : secondary.scrapThirtySeconds());
        }
    }

    private static final String BASE = "rick_technology:";
    private static final String ADDON = "rick_technology_addon:";
    private static final String MC = "minecraft:";

    private static final List<Entry> ENTRIES = List.of(
        normal("N01", "以太晶体", BASE + "aether_crystal", 1, 3, 4, PLAIN, pay(DIAMOND, 4), null,
            "原矿烧炼；1晶体＝2下界合金碎片等值的定价锚"),
        normal("N02", "亚以太晶体", BASE + "sub_aether_crystal", 1, 3, 3, PLAIN, pay(DIAMOND, 6), null,
            "原矿烧炼较慢；制亚以太，供黄液、黄枪和发射器"),
        normal("N03", "超以太晶体", BASE + "super_aether_crystal", 1, 3, 2, PLAIN, pay(NETHERITE, 1), pay(DIAMOND, 3),
            "原矿更稀有且生成高度带更窄；制超以太，供上位设备与锚定模块"),
        normal("N04", "蓝门传送液", BASE + "blue_portal_reagent", 1, 1, 2, PLAIN, pay(GOLD, 6), null,
            "以太、钻石、青金石和水瓶每次产4份；也是绿液原料"),
        normal("N05", "回响碎片", MC + "echo_shard", 2, 1, 1, PLAIN, pay(DIAMOND, 5), null,
            "古城箱战利品；两份用于传送核心、锚定或杀伤模块"),
        normal("N06", "哭泣的黑曜石", MC + "crying_obsidian", 4, 1, 1, PLAIN, pay(GOLD, 6), null,
            "猪灵以物易物或搜刮；空间稳定器和杀伤模块原料"),
        normal("N07", "末地水晶", MC + "end_crystal", 1, 1, 1, PLAIN, pay(GOLD, 5), null,
            "玻璃、末影之眼及恶魂之泪合成；杀伤模块原料"),
        normal("N08", "隐身药水", MC + "potion", 1, 1, 1, INVISIBILITY, pay(IRON, 12), null,
            "夜视药水加发酵蛛眼；相位配方接受的普通饮用型"),
        normal("N09", "下界之星", MC + "nether_star", 1, 1, 1, PLAIN, pay(NETHERITE, 1), null,
            "凋灵掉落；定位芯片及多种模块的瓶颈"),
        normal("N10", "不死图腾", MC + "totem_of_undying", 1, 1, 1, PLAIN, pay(DIAMOND, 5), null,
            "唤魔者掉落；一次性保命，同时是相位模块原料"),
        normal("N11", "附魔金苹果", MC + "enchanted_golden_apple", 1, 1, 1, PLAIN, pay(NETHERITE, 1), pay(DIAMOND, 3),
            "结构战利品，无合成；消耗品及相位模块原料"),
        rare("R01", "能量转换器", BASE + "energy_converter", PLAIN, pay(DIAMOND, 5), pay(IRON, 24),
            "2钻石、2铁块、红石块、青金石块和绿宝石；基础件"),
        rare("R02", "量子定位芯片", BASE + "quantum_locator_chip", PLAIN, pay(NETHERITE, 3), pay(DIAMOND, 4),
            "下界之星、2追溯指针、2以太、2钻石和2末影之眼"),
        rare("R03", "空间稳定器", BASE + "space_stabilizer", PLAIN, pay(NETHERITE, 7), pay(DIAMOND, 6),
            "2信标、2合金锭、定位芯片、2以太和2哭泣的黑曜石"),
        rare("R04", "传送核心", BASE + "portal_core", PLAIN, pay(NETHERITE, 16), pay(DIAMOND, 8),
            "2定位芯片、稳定器、转换器、海洋之心、2合金锭和2回响碎片"),
        rare("R05", "绿门传送液", BASE + "green_portal_reagent", PLAIN, pay(GOLD, 14), null,
            "以太、蓝液、钻石和绿宝石每次产2份"),
        rare("R06", "黄门传送液", BASE + "yellow_portal_reagent", PLAIN, pay(NETHERITE, 2), pay(DIAMOND, 6),
            "亚以太、绿液、绿宝石及金锭只产1份"),
        rare("R07", "瑞克绿枪", BASE + "green_portal_gun", PORTAL_GUN, pay(NETHERITE, 31), pay(DIAMOND, 24),
            "原型枪、2芯片、2稳定器、2核心及2转换器；多层高成本配方，双槽折价"),
        rare("R08", "邪恶莫蒂黄枪", BASE + "yellow_portal_gun", PORTAL_GUN, pay(NETHERITE, 35), pay(DIAMOND, 32),
            "绿枪、2芯片、稳定器、核心与4亚以太；双槽折价，较绿枪加价"),
        rare("R09", "绿门无尽模块", ADDON + "infinite_green_reagent_module", PLAIN, pay(NETHERITE, 3), pay(DIAMOND, 6),
            "9绿液合成，持续补液"),
        rare("R10", "黄门无尽模块", ADDON + "infinite_yellow_reagent_module", PLAIN, pay(NETHERITE, 23), pay(DIAMOND, 9),
            "9黄液合成，持续补液"),
        rare("R11", "防夹模块", ADDON + "anti_crush_module", PLAIN, pay(NETHERITE, 4), pay(DIAMOND, 4),
            "无合成；古城附属掉落及既有极低概率容器奖励；保护普通门关闭时的伤害"),
        // Merchants draw at most one rare offer. Preserve both historical quotes and their weights.
        rare("R12", "虚空相位升级", ADDON + "into_the_void_upgrade", PLAIN, pay(NETHERITE, 7), pay(DIAMOND, 4),
            "2合金锭、下界之星、2以太、图腾、隐身药水、附魔金苹果和追溯指针"),
        rare("R13", "虚空相位升级", ADDON + "into_the_void_upgrade", PLAIN, pay(NETHERITE, 9), pay(DIAMOND, 7),
            "同一通用相位升级的第二档报价"),
        rare("R14", "传送液杀伤模块", ADDON + "lethal_reagent_module", PLAIN, pay(NETHERITE, 4), pay(DIAMOND, 5),
            "2回响碎片、末地水晶、以太晶体、下界之星、能量转换器、2哭泣的黑曜石和合金锭"),
        rare("R15", "传送液杀伤模块", ADDON + "lethal_reagent_module", PLAIN, pay(NETHERITE, 9), pay(DIAMOND, 4),
            "同一通用杀伤模块的第二档报价"),
        rare("R16", "跨维锚定模块", ADDON + "interdimensional_anchor_upgrade", PLAIN, pay(NETHERITE, 34), pay(DIAMOND, 28),
            "2芯片、稳定器、2超以太、核心、2回响碎片和下界之星；双槽折价"),
        rare("R17", "亚以太发射器", BASE + "sub_aether_emitter", PLAIN, pay(NETHERITE, 32), pay(DIAMOND, 24),
            "核心、2稳定器、2芯片和4亚以太；双槽折价"),
        rare("R18", "超以太发射器", BASE + "super_aether_emitter", PLAIN, pay(NETHERITE, 35), pay(DIAMOND, 35),
            "亚以太发射器、核心、2稳定器、芯片和4超以太；双槽折价，维持上位设备价差"),
        rare("R19", "以太晶体发电机", BASE + "aether_crystal_generator", PLAIN, pay(NETHERITE, 5), pay(DIAMOND, 6),
            "7转换器、高炉和附魔台；供电设备，不是干扰器")
    );

    /** Same R07 entry for field rescue and the ordinary rare pool. */
    public static final Entry RESCUE_GUN = ENTRIES.stream().filter(entry -> entry.id().equals("R07")).findFirst().orElseThrow();

    private CitadelTradeCatalog() {}

    public static List<Entry> entries() { return ENTRIES; }

    private static Payment pay(Currency currency, int count) {
        return new Payment(currency, count);
    }

    private static Entry normal(String id, String name, String itemId, int count, int uses, int weight,
                                ResultKind resultKind, Payment primary, Payment secondary, String basis) {
        return new Entry(id, name, Pool.NORMAL, itemId, count, uses, weight, resultKind, primary, secondary, basis);
    }

    private static Entry rare(String id, String name, String itemId, ResultKind resultKind,
                              Payment primary, Payment secondary, String basis) {
        return new Entry(id, name, Pool.RARE, itemId, 1, 1, 1, resultKind, primary, secondary, basis);
    }
}
