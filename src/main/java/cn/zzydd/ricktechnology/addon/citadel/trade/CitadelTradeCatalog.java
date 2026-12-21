package cn.zzydd.ricktechnology.addon.citadel.trade;

import java.util.List;

import static cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeCatalog.Currency.*;
import static cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeCatalog.ResultKind.*;

public final class CitadelTradeCatalog {
    public enum Pool { NORMAL, RARE }
    public enum ResultKind { PLAIN, INVISIBILITY, PORTAL_GUN }

    private static final String BASE = "rick_technology:";
    private static final String ADDON = "rick_technology_addon:";
    private static final String MC = "minecraft:";

    // Existing registered materials only. A quote has two independent item counts, no exchange rate.
    public enum Currency {
        IRON(MC + "iron_ingot"), GOLD(MC + "gold_ingot"), DIAMOND(MC + "diamond"), NETHERITE(MC + "netherite_ingot"),
        DRAGON_BREATH(MC + "dragon_breath"), AMETHYST_SHARD(MC + "amethyst_shard"),
        WITHER_SKULL(MC + "wither_skeleton_skull"), EMERALD(MC + "emerald"), GOLD_BLOCK(MC + "gold_block"),
        ECHO_SHARD(MC + "echo_shard"), HEART_OF_THE_SEA(MC + "heart_of_the_sea"),
        TOTEM(MC + "totem_of_undying"), ENCHANTED_APPLE(MC + "enchanted_golden_apple"),
        NETHER_STAR(MC + "nether_star"), IRON_BLOCK(MC + "iron_block"),
        AETHER_CRYSTAL(BASE + "aether_crystal"), SUB_AETHER_CRYSTAL(BASE + "sub_aether_crystal"),
        SUPER_AETHER_CRYSTAL(BASE + "super_aether_crystal");

        private final String itemId;

        Currency(String itemId) { this.itemId = itemId; }

        public String itemId() { return itemId; }
    }

    public record Payment(Currency currency, int count) {
        public String itemId() { return currency.itemId(); }
    }

    public record Entry(String id, String name, Pool pool, String itemId, int count, int maxUses, int weight,
                        ResultKind resultKind, Payment primary, Payment secondary, String basis) {}

    private static final List<Entry> ENTRIES = List.of(
        normal("N01", "以太晶体", BASE + "aether_crystal", 1, 3, 4, PLAIN, pay(DIAMOND, 4), null,
            "原矿烧炼；基础制液和科技材料"),
        normal("N02", "亚以太晶体", BASE + "sub_aether_crystal", 1, 3, 3, PLAIN, pay(DIAMOND, 6), null,
            "原矿烧炼较慢；制亚以太，供黄液、黄枪和发射器"),
        normal("N03", "超以太晶体", BASE + "super_aether_crystal", 1, 3, 2, PLAIN, pay(DIAMOND, 12), pay(DRAGON_BREATH, 2),
            "原矿更稀有且生成高度带更窄；制超以太，供上位设备与锚定模块"),
        normal("N04", "蓝门传送液", BASE + "blue_portal_reagent", 1, 1, 2, PLAIN, pay(GOLD, 6), null,
            "以太、钻石、青金石和水瓶每次产4份；也是绿液原料"),
        normal("N05", "回响碎片", MC + "echo_shard", 2, 1, 1, PLAIN, pay(DIAMOND, 6), pay(AMETHYST_SHARD, 2),
            "古城箱战利品；两份用于传送核心、锚定或杀伤模块"),
        normal("N06", "哭泣的黑曜石", MC + "crying_obsidian", 4, 1, 1, PLAIN, pay(GOLD, 6), null,
            "猪灵以物易物或搜刮；空间稳定器和杀伤模块原料"),
        normal("N07", "末地水晶", MC + "end_crystal", 1, 1, 1, PLAIN, pay(GOLD, 5), null,
            "玻璃、末影之眼及恶魂之泪合成；杀伤模块原料"),
        normal("N08", "隐身药水", MC + "potion", 1, 1, 1, INVISIBILITY, pay(IRON, 12), null,
            "夜视药水加发酵蛛眼；相位配方接受的普通饮用型"),
        normal("N09", "下界之星", MC + "nether_star", 1, 1, 1, PLAIN, pay(DIAMOND, 12), pay(WITHER_SKULL, 1),
            "凋灵掉落；定位芯片及多种模块的瓶颈"),
        normal("N10", "不死图腾", MC + "totem_of_undying", 1, 1, 1, PLAIN, pay(DIAMOND, 8), pay(EMERALD, 4),
            "唤魔者掉落；一次性保命，同时是相位模块原料"),
        normal("N11", "附魔金苹果", MC + "enchanted_golden_apple", 1, 1, 1, PLAIN, pay(DIAMOND, 16), pay(GOLD_BLOCK, 2),
            "结构战利品，无合成；消耗品及相位模块原料"),
        rare("R01", "能量转换器", BASE + "energy_converter", 1, PLAIN, pay(DIAMOND, 5), pay(IRON, 24),
            "2钻石、2铁块、红石块、青金石块和绿宝石；基础件"),
        rare("R02", "量子定位芯片", BASE + "quantum_locator_chip", 1, PLAIN, pay(DIAMOND, 12), pay(ECHO_SHARD, 4),
            "下界之星、2追溯指针、2以太、2钻石和2末影之眼"),
        rare("R03", "空间稳定器", BASE + "space_stabilizer", 1, PLAIN, pay(DIAMOND, 16), pay(SUB_AETHER_CRYSTAL, 2),
            "2信标、2合金锭、定位芯片、2以太和2哭泣的黑曜石"),
        rare("R04", "传送核心", BASE + "portal_core", 1, PLAIN, pay(DIAMOND, 24), pay(HEART_OF_THE_SEA, 1),
            "2定位芯片、稳定器、转换器、海洋之心、2合金锭和2回响碎片"),
        rare("R05", "绿门传送液", BASE + "green_portal_reagent", 1, PLAIN, pay(GOLD, 14), null,
            "以太、蓝液、钻石和绿宝石每次产2份"),
        rare("R06", "黄门传送液", BASE + "yellow_portal_reagent", 1, PLAIN, pay(DIAMOND, 8), pay(SUB_AETHER_CRYSTAL, 1),
            "亚以太、绿液、绿宝石及金锭只产1份"),
        rare("R07", "瑞克绿枪", BASE + "green_portal_gun", 1, PORTAL_GUN, pay(NETHERITE, 20), pay(HEART_OF_THE_SEA, 1),
            "整枪仍需合金和海洋探索；野外个人新报价共用本条"),
        rare("R08", "邪恶莫蒂黄枪", BASE + "yellow_portal_gun", 1, PORTAL_GUN, pay(NETHERITE, 28), pay(SUPER_AETHER_CRYSTAL, 4),
            "绿枪升级路线的替代；保留大量合金和超以太晶体门槛"),
        rare("R09", "绿门无尽模块", ADDON + "infinite_green_reagent_module", 1, PLAIN, pay(DIAMOND, 16), pay(AETHER_CRYSTAL, 4),
            "9绿液合成，持续补液"),
        rare("R10", "黄门无尽模块", ADDON + "infinite_yellow_reagent_module", 1, PLAIN, pay(NETHERITE, 7), pay(SUB_AETHER_CRYSTAL, 4),
            "9黄液合成，持续补液"),
        rare("R11", "防夹模块", ADDON + "anti_crush_module", 1, PLAIN, pay(DIAMOND, 10), pay(ECHO_SHARD, 4),
            "无合成；古城附属掉落及既有极低概率容器奖励；保护普通门关闭时的伤害"),
        // One rare draw. Each universal module has two distinct payment routes for the same output.
        rare("R12", "虚空相位升级", ADDON + "into_the_void_upgrade", 1, PLAIN, pay(DIAMOND, 20), pay(TOTEM, 1),
            "2合金锭、下界之星、2以太、图腾、隐身药水、附魔金苹果和追溯指针"),
        rare("R13", "虚空相位升级", ADDON + "into_the_void_upgrade", 1, PLAIN, pay(DIAMOND, 12), pay(ENCHANTED_APPLE, 1),
            "同一通用相位升级的第二档报价"),
        rare("R14", "传送液杀伤模块", ADDON + "lethal_reagent_module", 1, PLAIN, pay(DIAMOND, 12), pay(NETHER_STAR, 1),
            "2回响碎片、末地水晶、以太晶体、下界之星、能量转换器、2哭泣的黑曜石和合金锭"),
        rare("R15", "传送液杀伤模块", ADDON + "lethal_reagent_module", 1, PLAIN, pay(DIAMOND, 20), pay(DRAGON_BREATH, 8),
            "同一通用杀伤模块的第二档报价"),
        rare("R16", "跨维锚定模块", ADDON + "interdimensional_anchor_upgrade", 3, PLAIN, pay(DIAMOND, 24), pay(SUPER_AETHER_CRYSTAL, 2),
            "保留与合成相同的两颗超以太晶体；权重提高，仍只占一个稀有条目"),
        rare("R17", "亚以太发射器", BASE + "sub_aether_emitter", 1, PLAIN, pay(NETHERITE, 8), pay(SUB_AETHER_CRYSTAL, 6),
            "多人基地防护；保留合金和亚以太晶体需求"),
        rare("R18", "超以太发射器", BASE + "super_aether_emitter", 1, PLAIN, pay(NETHERITE, 16), pay(SUPER_AETHER_CRYSTAL, 4),
            "上位发射器；保留合金和超以太晶体的成本差"),
        rare("R19", "以太晶体发电机", BASE + "aether_crystal_generator", 1, PLAIN, pay(DIAMOND, 16), pay(IRON_BLOCK, 24),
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

    private static Entry rare(String id, String name, String itemId, int weight, ResultKind resultKind,
                              Payment primary, Payment secondary, String basis) {
        return new Entry(id, name, Pool.RARE, itemId, 1, 1, weight, resultKind, primary, secondary, basis);
    }
}
