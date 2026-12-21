package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.AddonConfigFile;
import cn.zzydd.ricktechnology.addon.config.MultiverseOptions;
import com.electronwill.nightconfig.toml.TomlParser;
import java.nio.file.*;
import java.util.*;

public final class MultiverseOptionsTest {
    public static void main(String[] args) throws Exception {
        var d = MultiverseOptions.DEFAULTS;
        builtInSizesAndComments();
        assert d.macroRegionSize() == 1536 && d.macroChance() == .35;
        assert Math.abs(d.localMacroChance() - .385) < 1e-12;
        assert Math.abs(cn.zzydd.ricktechnology.addon.parallel.terrain.MacroTerrain.parameters(d).chance() - .385) < 1e-12;
        var oldSnapshot = d.save();
        oldSnapshot.remove("parallelLocalMacroDensityMultiplier");
        assert MultiverseOptions.load(oldSnapshot).localMacroChance() == .35 : "Existing generation never shifts";
        assert d.floodHeightMin() == 70 && d.floodHeightMax() == 98 && d.macroWeight("DERELICT", "FLOOD") == 1;
        var saturated = d.save(); saturated.putDouble("parallelMacroChance", .95);
        assert MultiverseOptions.load(saturated).localMacroChance() == 1;
        var disabled = d.save(); disabled.putDouble("parallelMacroChance", 0);
        assert MultiverseOptions.load(disabled).localMacroChance() == 0;
        assert d.craterDiameterMin() == 256 && d.craterDiameterMax() == 384;
        assert d.riftLengthMin() == 512 && d.riftLengthMax() == 896;
        assert d.netherRuinRegionSize() == 1024 && d.netherRuinChance() == .25 && d.netherScrapChance() == .30;
        assert Math.abs(d.netherRuinAttemptChance() - .2875) < 1e-12;
        var oldNether = d.save(); oldNether.remove("parallelNetherRuinDensityMultiplier");
        oldNether.remove("parallelNetherRuinFoundationDepth");
        assert MultiverseOptions.load(oldNether).netherRuinAttemptChance() == .25;
        assert d.netherRuinFoundationDepth()==24 && MultiverseOptions.load(oldNether).netherRuinFoundationDepth()==4;
        assert d.endBorderRadius() == 4096 && d.visualStrength() == 1;
        assert d.equals(MultiverseOptions.load(d.save()));
        String template = String.join("\n", MultiverseOptions.templates().values());
        var invalid = new ArrayList<String>();
        assert d.equals(MultiverseOptions.parse(new TomlParser().parse(template), template, invalid));
        assert invalid.isEmpty() : invalid;
        String bad = """
            parallelMacroRegionSize = 99999999999999999999999999
            parallelMacroChance = nan
            parallelFloodHeightMin = 100
            parallelFloodHeightMax = 80
            parallelNetherScrapChance = 1.00000000000000000001
            parallelEndBorderRadius = 3.0
            parallelVisualStrength = "1"
            parallelGravityLowWeight = 0
            parallelGravityDoubleWeight = 0
            parallelCategoryGravityWeight = 0
            """;
        var fallback = MultiverseOptions.parse(new TomlParser().parse(bad), bad, invalid);
        assert fallback.equals(d) : fallback;
        assert invalid.contains("parallelFloodHeightMin/parallelFloodHeightMax");
        assert invalid.contains("parallelGravityWeights");
        String good = """
            parallelCraterDiameterMin = 512
            parallelCraterDiameterMax = 768
            parallelAlternativePresetChance = 1
            parallelNightThunderChance = 0
            parallelGravityLowWeight = 0
            parallelGravityDoubleWeight = 7
            parallelCategoryGravityWeight = 0.01
            parallelNetherScrapChance = 0
            parallelVisualStrength = 0
            """;
        invalid.clear();
        var options = MultiverseOptions.parse(new TomlParser().parse(good), good, invalid);
        assert invalid.isEmpty();
        assert options.craterDiameterMin() == 512 && options.gravityWeight("DOUBLE") == 7;
        assert options.netherRuinWeight("WAR_ARTILLERY") == 1;
        assert options.equals(MultiverseOptions.load(options.save()));
        Path folder = Files.createTempDirectory("multiverse-options-");
        Path file = folder.resolve("common.toml");
        String preserved = "parallelOrdinaryRetention = 0.7 # 我的数量\nparallelMacroChance = 0.42 # 自定义地貌\n";
        Files.writeString(file, preserved);
        var result = AddonConfigFile.read(file);
        assert result.failure() == null && result.invalidKeys().isEmpty() : result;
        assert result.settings().universe().ordinaryRetention() == .7;
        assert result.settings().multiverse().macroChance() == .42;
        String rewritten = Files.readString(file);
        assert rewritten.contains("parallelOrdinaryRetention = 0.7 # 我的数量");
        assert rewritten.contains("parallelMacroChance = 0.42 # 自定义地貌");
        assert rewritten.indexOf("parallelMacroRegionSize =") < rewritten.indexOf("parallelMacroChance =");
        assert rewritten.indexOf("parallelMacroChance =") < rewritten.indexOf("parallelLocalMacroDensityMultiplier =");
        assert rewritten.indexOf("parallelLocalMacroDensityMultiplier =") < rewritten.indexOf("parallelCraterDiameterMin =");
        assert rewritten.indexOf("parallelNetherRuinRegionSize =") < rewritten.indexOf("parallelNetherScrapChance =");
        assert rewritten.indexOf("parallelNetherRuinChance =") < rewritten.indexOf("parallelNetherRuinDensityMultiplier =");
        assert rewritten.indexOf("parallelNetherRuinDensityMultiplier =") < rewritten.indexOf("parallelNetherScrapChance =");
        assert rewritten.indexOf("parallelNetherRuinDensityMultiplier =") < rewritten.indexOf("parallelNetherRuinFoundationDepth =");
        assert rewritten.indexOf("parallelNetherRuinFoundationDepth =") < rewritten.indexOf("parallelNetherScrapChance =");
        assert rewritten.indexOf("parallelVisualStrength =") < rewritten.indexOf("parallelDecayChance =");
        AddonConfigFile.read(file);
        assert rewritten.equals(Files.readString(file)) : "Regrouping must be idempotent";
        Files.delete(file); Files.delete(folder);
        System.out.println("PASS MultiverseOptions: defaults, strict type/range/overflow, coupled fallback, immutable NBT, Chinese grouping and exact user assignments");
    }

    private static void builtInSizesAndComments() throws Exception {
        String suffix = "仅新建宇宙生效，已有宇宙未生成区域也沿用创建快照";
        var templates = MultiverseOptions.templates();
        StringBuilder old = new StringBuilder("# 我的自定义说明\nparallelMacroChance = 0.42 # 保留数值\n\n");
        for (String kind : List.of("Artillery", "Bridge", "Energy", "Laboratory")) {
            for (String axis : List.of("Width", "Length", "Height")) {
                String key = "parallelNether" + kind + axis;
                assert !templates.containsKey(key) : "Built-in geometry must not be configurable: " + key;
                old.append("# 下界旧尺寸注释；").append(suffix).append("。\n")
                    .append(key).append(" = 64\n\n");
            }
        }
        var invalid = new ArrayList<String>();
        var parsed = MultiverseOptions.parse(new TomlParser().parse(old.toString()), old.toString(), invalid);
        assert parsed.netherArtilleryWidth() == 32 && parsed.netherArtilleryLength() == 32 && parsed.netherArtilleryHeight() == 20;
        assert parsed.netherBridgeWidth() == 48 && parsed.netherBridgeLength() == 24 && parsed.netherBridgeHeight() == 16;
        assert parsed.netherEnergyWidth() == 40 && parsed.netherEnergyLength() == 32 && parsed.netherEnergyHeight() == 24;
        assert parsed.netherLaboratoryWidth() == 32 && parsed.netherLaboratoryLength() == 32 && parsed.netherLaboratoryHeight() == 20;
        assert invalid.isEmpty() : "Retired settings are ignored, not invalid live options";
        var snapshot = MultiverseOptions.DEFAULTS.save();
        snapshot.putInt("parallelNetherArtilleryWidth", 64);
        assert MultiverseOptions.load(snapshot).netherArtilleryWidth() == 64 : "Existing universe snapshots remain authoritative";
        assert templates.get("parallelMacroRegionSize").contains(suffix);
        assert !templates.get("parallelMacroChance").contains(suffix);
        assert !templates.get("parallelCollapseDepthMax").contains(suffix);
        assert templates.get("parallelCategoryTimeWeight").contains(suffix);
        assert templates.get("parallelCategoryGravityWeight").startsWith("# 通用类别相对权重：本项GRAVITY\n");
        assert templates.get("parallelGravityLowWeight").contains("Double 高重力（1.2倍）");
        old.append("# 我的重力说明\n# 重力子项相对权重：Low半重力、Double双倍重力，不覆盖实体基础属性；本项LOW，0禁用；同组全0则整组恢复默认；数值 0.0～10000.0，默认/非法值 1.0；")
            .append(suffix).append("。\nparallelGravityLowWeight = 0.20\n\n")
            .append("# 重力子项相对权重：本项DOUBLE\nparallelGravityDoubleWeight = 7.00 # 原有权重\n\n");
        assert templates.get("parallelTimeNightWeight").startsWith("# 时间子项相对权重：本项NIGHT\n");
        assert templates.get("parallelVisualLilacWeight").startsWith("# 视觉子项相对权重：本项LILAC\n");
        old.append("# 时间子项相对权重：Day永昼、Night永夜、Long四倍昼夜；本项NIGHT，0禁用；同组全0则整组恢复默认；数值 0.0～10000.0，默认/非法值 1.0；")
            .append(suffix).append("。\nparallelTimeNightWeight = 2.0 # 我的权重\n\n")
            .append("# 普通／基地容器：出现率与数量各保留此比例，0～1；每ID上限10；附属专有遗迹的箱内生成豁免。\n")
            .append("# 箱子／木桶无战利品表也只处理一次，后放物品不再削减。\nparallelOrdinaryRetention = 0.70\n");
        Path folder = Files.createTempDirectory("multiverse-built-in-");
        Path file = folder.resolve("common.toml");
        Files.writeString(file, old.toString());
        var result = AddonConfigFile.read(file);
        assert result.failure() == null;
        String rewritten = Files.readString(file);
        assert !rewritten.contains("parallelNetherArtilleryWidth") && !rewritten.contains("下界旧尺寸注释");
        assert !rewritten.contains("parallelNetherLaboratoryHeight");
        assert rewritten.contains("# 我的自定义说明") && rewritten.contains("parallelMacroChance = 0.42 # 保留数值");
        assert rewritten.contains("# 时间子项相对权重：本项NIGHT\nparallelTimeNightWeight = 2.0 # 我的权重");
        assert !rewritten.contains("Double双倍重力") && rewritten.contains("Double 高重力（1.2倍）");
        assert rewritten.contains("# 我的重力说明") && rewritten.contains("parallelGravityLowWeight = 0.20");
        assert rewritten.contains("parallelGravityDoubleWeight = 7.00 # 原有权重");
        assert result.settings().multiverse().gravityWeight("DOUBLE") == 7;
        assert !rewritten.contains("出现率与数量各保留此比例");
        assert rewritten.contains("parallelOrdinaryRetention = 0.70");
        AddonConfigFile.read(file);
        assert rewritten.equals(Files.readString(file)) : "Retirement and comment refresh are idempotent";
        Files.delete(file); Files.delete(folder);
    }
}
