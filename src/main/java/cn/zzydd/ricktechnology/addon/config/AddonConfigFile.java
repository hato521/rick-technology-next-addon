/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code config/ConfigPresentation.java}、{@code config/ConfigValues.java}
 * {@code config/EmergencyAftermathOptions.java}、{@code core/FallPrediction.java}
 * {@code config/FeatureSwitch.java}、{@code config/ModuleOptions.java}、{@code core/OpeningTicks.java}
 * {@code core/PingMemory.java}、{@code core/PreloadMode.java}、{@code config/VoidOptions.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code config/AddonConfig.java}、{@code config/AdministratorOptions.java}、{@code server/BindingStore.java}、{@code config/FeatureSwitch.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.config;

import com.electronwill.nightconfig.toml.TomlParser;
import cn.zzydd.ricktechnology.addon.core.PreloadMode;
import cn.zzydd.ricktechnology.addon.core.PingMemory;
import cn.zzydd.ricktechnology.addon.core.OpeningTicks;
import cn.zzydd.ricktechnology.addon.core.FallPrediction;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** File I/O and TOML parsing are isolated from gameplay and Forge lifecycle callbacks. */
public final class AddonConfigFile {
    public static final int MAX_BINDINGS=256;
    public static final int MAX_HEIGHT_ATTEMPT_EXCESS=15;
    public static final String HEIGHT_PAIR_KEY="ySearchMaxAttempts/ySearchMaxTicks";
    public static final String INTERVAL_MIN_KEY="moduleRefillMinIntervalMinutes",INTERVAL_MAX_KEY="moduleRefillMaxIntervalMinutes";
    public static final String INTERVAL_PAIR_KEY=INTERVAL_MIN_KEY+"/"+INTERVAL_MAX_KEY;
    public record Settings(boolean moreDebugInfo,int maxBindingsPerPlayer,int ySearchMaxAttempts,int ySearchMaxTicks,Set<String> ySafeBlocks,PreloadMode emergencyChunkLoading,int pingTeleportSeconds,Set<String> pingBlockedBlocks,int emergencyOpenTicks,int emergencyFallMinHeight,ModuleOptions modules,boolean ySearchEnabled,boolean moduleOverloadRefund,VoidOptions voidPhase,EmergencyAftermathOptions emergencyAftermath,WeaponOptions weapons,UniverseOptions universe,MultiverseOptions multiverse,CitadelOptions citadel,boolean primeTntDamagesTerrain,int ySearchMaxDistance) {
        /** Keep existing gameplay/test callers source-compatible; the new policy is a separate snapshot. */
        public Settings(boolean moreDebugInfo,int limit,int attempts,int ticks,Set<String> safe,PreloadMode preload,int ping,Set<String> blocked,int open,int fall,ModuleOptions modules,boolean yEnabled,boolean refund,VoidOptions voidPhase,EmergencyAftermathOptions aftermath,WeaponOptions weapons,UniverseOptions universe) {
            this(moreDebugInfo,limit,attempts,ticks,safe,preload,ping,blocked,open,fall,modules,yEnabled,refund,voidPhase,aftermath,weapons,universe,MultiverseOptions.DEFAULTS,CitadelOptions.DEFAULTS,true,256);
        }
        public Settings(boolean moreDebugInfo,int limit,int attempts,int ticks,Set<String> safe,PreloadMode preload,int ping,Set<String> blocked,int open,int fall,ModuleOptions modules,boolean yEnabled,boolean refund,VoidOptions voidPhase,EmergencyAftermathOptions aftermath,WeaponOptions weapons) {
            this(moreDebugInfo,limit,attempts,ticks,safe,preload,ping,blocked,open,fall,modules,yEnabled,refund,voidPhase,aftermath,weapons,UniverseOptions.DEFAULTS);
        }
        public Settings(boolean moreDebugInfo,int limit,int attempts,int ticks,Set<String> safe,PreloadMode preload,int ping,Set<String> blocked,int open,int fall,ModuleOptions modules,boolean yEnabled,boolean refund,VoidOptions voidPhase,EmergencyAftermathOptions aftermath) {
            this(moreDebugInfo,limit,attempts,ticks,safe,preload,ping,blocked,open,fall,modules,yEnabled,refund,voidPhase,aftermath,WeaponOptions.DEFAULTS);
        }
        public Settings(boolean moreDebugInfo,int limit,int attempts,int ticks,Set<String> safe,PreloadMode preload,int ping,Set<String> blocked,int open,int fall,ModuleOptions modules,boolean yEnabled,boolean refund,VoidOptions voidPhase) {
            this(moreDebugInfo,limit,attempts,ticks,safe,preload,ping,blocked,open,fall,modules,yEnabled,refund,voidPhase,EmergencyAftermathOptions.DEFAULTS);
        }
        public Settings(boolean moreDebugInfo,int limit,int attempts,int ticks,Set<String> safe,PreloadMode preload,int ping,Set<String> blocked,int open,int fall,ModuleOptions modules,boolean yEnabled) {
            this(moreDebugInfo,limit,attempts,ticks,safe,preload,ping,blocked,open,fall,modules,yEnabled,false,VoidOptions.DEFAULTS);
        }
        public Settings { ySafeBlocks=Set.copyOf(ySafeBlocks);pingBlockedBlocks=Set.copyOf(pingBlockedBlocks); }
        public Settings(boolean moreDebugInfo,int limit,int attempts,int ticks,Set<String> safe,PreloadMode preload,int ping,Set<String> blocked,int open,int fall,ModuleOptions modules) {
            this(moreDebugInfo,limit,attempts,ticks,safe,preload,ping,blocked,open,fall,modules,true);
        }
        public Settings(boolean moreDebugInfo,int limit,int attempts,int ticks,Set<String> safe,PreloadMode preload,int ping,Set<String> blocked,int open,int fall) {
            this(moreDebugInfo,limit,attempts,ticks,safe,preload,ping,blocked,open,fall,ModuleOptions.DEFAULTS);
        }
    }
    public record Result(Settings settings,List<String> invalidKeys,Exception failure,String rewriteIssue) {
        public Result(Settings settings,List<String> invalidKeys,Exception failure){this(settings,invalidKeys,failure,null);}
    }
    public static final Settings DEFAULTS=new Settings(false,MAX_BINDINGS,15,20,Set.of(),PreloadMode.WEAK,PingMemory.DEFAULT_SECONDS,Set.of(),OpeningTicks.DEFAULT,FallPrediction.DEFAULT_MIN_HEIGHT);
    private static final String REFILL_TOAST_NOTE="#补液成功提示总开关：true/false，默认/非法值 还原true；moreDebugInfo=true时显示补液0次的文本\n";
    private static final Map<String,String> AFTERMATH_OPTIONS=EmergencyAftermathOptions.templates();
    private static final Map<String,String> WEAPON_OPTIONS=WeaponOptions.templates();
    private static final Map<String,String> MODULE_OPTIONS;
    static {
        Map<String,String> options=new LinkedHashMap<>();
        options.put(INTERVAL_MIN_KEY,"""
            # 基础传送液为 0% 时的最小补液周期（分钟，可小数）：默认 0.5。
            # 范围 0.1~10080，最短不得大于最长；冲突时两项回退 0.5、10.0。
            # 百分比 = 基础剩余可用次数/本体总容量，向下取整（非空最低 1%）；不含超载与虚空小数余额。
            # 周期 = 最短 + (最长-最短) × (基础液整数百分比/100)²；端点和结果取最近整数 tick，半 tick 向上。
            # 可在多个升级槽各装一个对应无尽模块；N个模块使同一倒计时按N倍速度推进，周期公式与每次随机补液量不变。
            # 增减模块保留进度，拆下最后一个才清除；只在原生背包/快捷栏/副手计时，不扫描箱子或模组背包。
            # 离开原生物品栏即暂停，取回继续；箱子/末影箱/收纳袋不补液，离线不计时。
            moduleRefillMinIntervalMinutes = 0.5
            """);
        options.put(INTERVAL_MAX_KEY,"""
            # 基础传送液为 100% 时的最大补液周期（分钟，可小数）：默认10.0；上限 10080。
            # 与最短相等时为固定周期随机补液；每轮随机一次，补后继续等本轮结束，不自动充电。
            moduleRefillMaxIntervalMinutes = 10.0
            """);
        options.put("moduleRefillMin","""
            # 每周期随机补充次数下限：整数 0~1000000
            moduleRefillMin = 0
            """);
        options.put("moduleRefillMax","""
            # 每周期随机补充次数上限：整数 0~1000000；默认/非法值 2，不超过枪的实际容量。
            # 独立等概率随机，无保底；下限>上限时两项回退 0、2，相等时固定补充。数量修改从下一轮生效。
            moduleRefillMax = 2
            """);
        options.put("moduleOverloadRefund", "# 超载条是否参与空门失败退款\nmoduleOverloadRefund = false\n");
        options.put("moduleOverloadCapacity","""
            # 附魔无尽传送液模块的基础超载容量：整数 1~10000；默认/非法值 10，以服务器为准。
            # 多个模块取最高有效附魔等级，超载容量不累加。
            # 自动补液先补本体储量，再存入超载；普通灌液不补超载；空门退款由 moduleOverloadRefund 控制，开门优先消耗超载。
            # 仅安装了传送液超载附魔模块的对应绿/黄门枪可用；卸下模块或移除附魔立即清空超载。
            # 调低上限不删除已存次数，但不再补入超出上限的部分。
            moduleOverloadCapacity = 10
            """);
        options.put("moduleOverloadCapacityPerLevel","""
            #每次升级增加x次超载容量
            # 默认 2；范围 0~114514，负数修正为 0，超过上限修正为 114514；小数直接截去，其他非法值回 2。
            # 有效容量 = moduleOverloadCapacity + 附魔等级 × 本项；最高 V 级，默认总容量 20；未附魔不启用超载。
            moduleOverloadCapacityPerLevel = 2
            """);
        options.put("moduleFuelExtraUses","""
            #代偿发射消耗的额外次数;默认发射一次消耗1，填2则计算为1+2=3次。
            # 十进制整数 0~10000；默认/非法值 2，以服务器为准。0 仍消耗基础 1 次。
            # 仅对应无尽模块在电量不足时使用；优先扣超载，再扣原枪次数，该次不享受失败退款。
            moduleFuelExtraUses = 2
            """);
        options.put("moduleRefillToast",REFILL_TOAST_NOTE+"""
            moduleRefillToast = true
            """);
        options.put("antiCrushAncientCityChance","""
            # 每次原版古城箱子战利品生成时，额外出现一个防夹模块的概率，按百分数填写。
            # 允许 0~50（可小数）；默认/非法值 1，表示 1%。0 禁止新增，不移除已有物品。
            antiCrushAncientCityChance = 1
            """);
        options.put("voidBaseUsesPerSecond", "# 虚空升级基础秒费，最低0.01，最多两位小数;每秒消耗。\nvoidBaseUsesPerSecond = 1.0\n");
        options.put("voidWallUsesPerSecond", "# 虚空穿墙额外秒费，可为零。\nvoidWallUsesPerSecond = 1.0\n");
        options.put("voidIncreaseIntervalSeconds", "# 每隔此秒数递增费用，零为关闭。\nvoidIncreaseIntervalSeconds = 10.0\n");
        options.put("voidIncreaseUsesPerSecond", "# 每次递增的秒费，可为零。\nvoidIncreaseUsesPerSecond = 0.5\n");
        options.put("voidBoostPercent", "# 初始加速百分比。20 表示加速 20%，0 使用常速。按个人负荷衰减，关闭涨价不影响移速。整数 0 至 100，默认 20。\nvoidBoostPercent = 20\n");
        options.put("voidBoostSeconds", "# 从初始加速降至常速的秒数。0 跳过加速，立即从常速进入减速段。整数 0 至 3600，默认 5。\nvoidBoostSeconds = 5\n");
        options.put("voidSlowPercent", "# 相位最大减速百分比，填正数。0 保持常速，墙内额外减速单独计算。整数 0 至 100，默认 20。\nvoidSlowPercent = 20\n");
        options.put("voidSlowSeconds", "# 从常速降至最大减速的秒数。0 关闭减速段，加速结束后保持常速。整数 0 至 3600，默认 5。\nvoidSlowSeconds = 5\n");
        options.put("voidWallSlowPercent", "# 在墙内额外扣除的百分点。加速时也扣，离墙立即取消，0 关闭。整数 0 至 100，默认 10。\nvoidWallSlowPercent = 10\n");
        options.put("voidMaxWallDepth", "# 穿墙深度1至30格，默认8格。\nvoidMaxWallDepth = 8\n");
        options.put("voidActivationMode", "# 按下为按住，切换为单击开关。\nvoidActivationMode = \"切换\"\n");
        options.put("voidAllowBlockBreaking", "# 虚空中允许破坏方块，默认否。\nvoidAllowBlockBreaking = false\n");
        options.put("voidPhaseOpacityPercent", "# 服主统一设置玩家与相位居民稳定入相后的可见度。整数 0 至 50，0 完全隐身，1 和 2 保留微弱轮廓，默认 50。\n# 仅为 0 时，成功入相的玩家暂时脱离生物索敌，原仇恨照常计时。\nvoidPhaseOpacityPercent = 50\n");
        options.put("voidReflexPercent", "# 反射相位的有效受伤触发率，整数百分比 0 至 100，默认 15，0 停用。每次合格判定后预抽下次结果。\nvoidReflexPercent = 15\n");
        options.put("voidReflexCooldownSeconds", "# 反射电容冷却（秒），整数 1 至 300，默认 8。每位玩家的所有枪共用。\nvoidReflexCooldownSeconds = 8\n");
        options.put("voidReflexThermalSeconds", "# 火与熔岩触发的反射相位最长持续秒数，整数 1 至 10，默认 3。脱离后可提前结束。\nvoidReflexThermalSeconds = 3\n");
        MODULE_OPTIONS=Collections.unmodifiableMap(options);
    }
    private static final String EXTRA_INFO_OPTION="""
        # 更多调试信息：控制额外游戏提示和瑞城管理员检查条件。布尔值，默认或非法值为 false。
        # 修改后自动重载。详细日志和性能采样由本体 common.toml 的 debug 或手动录制控制。
        moreDebugInfo = false
        """;
    private static final String LIMIT_OPTION="""
        # 每位玩家可新增保存的绑定上限，十进制整数 1~256；非法值或缺失默认 256。
        # 多人游戏以服务器配置为准；调低上限保留旧绑定，满额后拒绝新增，不覆盖旧项。
        maxBindingsPerPlayer = 256
        """;
    private static final String ATTEMPTS_NOTE="#Y 轴修正的额外出口精查次数上限，整数 1~128，默认 15。原坐标和快速排除的封闭层不计。\n";
    private static final String HEIGHT_ENABLED_OPTION="#Y轴搜索总开关\nySearchEnabled = true\n";
    private static final String TICKS_NOTE="#Y 轴修正的最大 tick 预算，整数 1~200，默认 20。另有单次 12 毫秒保护，提前截止回退原坐标。\n";
    private static final String HEIGHT_PAIR_NOTE="""
        # 联动限制：ySearchMaxAttempts 最多比 ySearchMaxTicks 大 15；超出时两项一起回退为 15 次、20 tick。
        """;
    private static final String TICKET_NOTE="# “释放票据”是指撤销本附属维持区块加载的请求。\n";
    private static final String HEIGHT_OPTIONS=ATTEMPTS_NOTE+"""
        ySearchMaxAttempts = 15

        """+TICKS_NOTE+"""
        ySearchMaxTicks = 20

        """+HEIGHT_PAIR_NOTE+"""

        # 额外允许的出口介质方块 ID，用空格分隔，必须放在双引号内。
        # 示例："minecraft:cobblestone modid:block"；cobblestone 自动按 minecraft:cobblestone 处理。
        # 空气（含洞穴/虚空空气）与水已内置锁死，重复填写会忽略。熔岩始终排除。
        # 可额外允许其他流体、火或细雪。方块的真实碰撞仍生效，允许单层雪等不挡人的空间。
        # 非字符串/超过 256 项或 8192 字符回退为空；格式非法项忽略；不存在的方块不会匹配。
        ySafeBlocks = ""
        """;
    private static final String PRELOAD_OPTION="""
        # 紧急点区块预加载："弱加载" / "强加载" / false；默认 "弱加载"。
        # 中文模式必须有引号；也接受 "weak" / "strong" / "false"。其他值回退弱加载。
        # 弱加载只保持地形；强加载还运行实体和方块，开销较高。
        # false：不保持紧急点加载，按键仍自动换枪并调用本体开门/加载逻辑。
        # 每位在线玩家最多保持一个置顶点加载，范围遵循本体门体尺寸。
        # 取消、换点、切换模式、退出时释放旧票据，实际卸载由 Minecraft 正常调度。
        """+TICKET_NOTE+"""
        emergencyChunkLoading = "弱加载"
        """;
    private static final String EMERGENCY_OPEN_OPTION="""
        # 紧急传送开门动画：整数 1~5 tick；默认/非法值 5，仅当比本体时长短时生效。
        emergencyOpenTicks = 5
        """;
    private static final String EMERGENCY_FALL_OPTION="""
        # 高空自救最低离地高度：十进制整数，至少 15 格；默认/非法值为 15。
        # 仅按紧急键时正在自由落体且近似朝正下方才增加入口距离；鞘翅滑翔、飞行、缓降等不启用。
        # 仅此分支允许预测入口越过普通开门距离上限，实际碰撞表面和地面余量仍限制距离；不会自动转头、免伤或直接传送。
        # 只检测按键瞬间快照；无法确认地形时保持普通紧急发射。
        emergencyFallMinHeight = 15
        """;
    private static final String PING_OPTION="""
        # 标点有效期：整数 1~900 秒（最长 15 分钟）；默认/非法值 3，以服务器为准。
        # 自己的最新标点供下一次开火使用；新标点重新计时，新传送意图覆盖旧标点。
        # 图标消失仍记住位置；到期、开火、登出或停服清除。仅标点不加载远方区块。
        # 命中方块时开火后检查附近可站人落点；命中实体则传送到实体，不运行普通 Y 搜索。
        pingTeleportSeconds = 3
        """;
    private static final String PING_FOOTING_NOTE="""
        # 标点以能站人为先：可站立的命中方块允许开门，周围危险方块不单独否决。
        # 命中方块/站立身体空间在黑名单内则拒绝；无可站立顶面时检查门框和两侧出口。
        # 仅在下方红字提示附属拒绝原因；不改变本体碰撞或通行规则。
        """;
    private static final String PING_MATERIAL_NOTE="""
        # minecraft:air 和 minecraft:cave_air 始终允许，加入黑名单也会忽略。
        # minecraft:void_air 默认不禁止；手动加入黑名单后才拒绝命中或检测到的虚空空气。
        """;
    private static final String PING_BLOCKS_OPTION="""
        # 标点方块黑名单：空格分隔完整方块 ID，必须放双引号内；省略命名空间时按 minecraft。
        # 仅作用于方块/空间标点，不影响普通坐标、名单实体、标点实体或紧急传送。
        # 熔岩（含流动熔岩）内置锁死，无法移除；重复填写 minecraft:lava 会忽略。
        # 加入 minecraft:water 时也拒绝流水与含水方块；标水底方块而门落在水中同样拒绝。
        # 示例：pingBlockedBlocks = "minecraft:water minecraft:stone"；空字符串只保留内置熔岩。
        # 错误类型/超过 256 项或 8192 字符回空；非法/未知 ID 忽略并诊断，不阻止启动。
        """+PING_MATERIAL_NOTE+"""
        pingBlockedBlocks = ""
        """+PING_FOOTING_NOTE;
    private static final String HEADER="""
        # Rick Technology Addon - 本地配置
        # 布尔值使用 true/false；文件语法损坏或无法读取时使用默认值。
        # 无效原文件保留供修正。日志在 config/rick_technology/log/。
        """;
    /** One display order drives new files and insertion into existing files; keep related keys together. */
    private static final Map<String,String> OPTIONS=orderedOptions();
    private static Map<String,String> orderedOptions(){
        Map<String,String> options=new LinkedHashMap<>();
        options.put("moreDebugInfo",EXTRA_INFO_OPTION);
        options.put("maxBindingsPerPlayer",LIMIT_OPTION);
        options.put("ySearchEnabled",HEIGHT_ENABLED_OPTION);
        options.put("ySearchMaxDistance","#只向上搜索的最大距离（格），整数 1~1024，默认 256。原坐标能通行时不移动。\nySearchMaxDistance = 256\n");
        options.put("ySearchMaxAttempts",ATTEMPTS_NOTE+"ySearchMaxAttempts = 15\n");
        options.put("ySearchMaxTicks",TICKS_NOTE+"ySearchMaxTicks = 20\n\n"+HEIGHT_PAIR_NOTE);
        options.put("ySafeBlocks",HEIGHT_OPTIONS.substring(HEIGHT_OPTIONS.indexOf("# 额外")));
        options.put("emergencyChunkLoading",PRELOAD_OPTION);
        options.put("emergencyOpenTicks",EMERGENCY_OPEN_OPTION);
        options.put("emergencyFallMinHeight",EMERGENCY_FALL_OPTION);
        options.putAll(AFTERMATH_OPTIONS);
        options.put("pingTeleportSeconds",PING_OPTION);
        options.put("pingBlockedBlocks",PING_BLOCKS_OPTION);
        options.putAll(MODULE_OPTIONS);
        options.putAll(WEAPON_OPTIONS);
        options.putAll(CitadelOptions.templates());
        options.put("primeTntDamagesTerrain", "# 彩蛋TNT是否能造成实际破坏。默认／非法值 true；两档均保护普通箱子和木桶。\nprimeTntDamagesTerrain = true\n");
        // Keep new generation groups inside the parallel feature, before its return-settlement options.
        for (var entry : UniverseOptions.templates().entrySet()) {
            if (entry.getKey().equals("parallelDecayChance")) options.putAll(MultiverseOptions.templates());
            options.put(entry.getKey(), entry.getValue());
        }
        return Collections.unmodifiableMap(options);
    }
    private static final String TEMPLATE=ConfigPresentation.update(HEADER+String.join("\n",OPTIONS.values()),OPTIONS);
    private AddonConfigFile() {}

    public static Result read(Path file) {
        try {
            if (Files.notExists(file)) {
                Files.createDirectories(file.toAbsolutePath().getParent());
                try { Files.writeString(file,TEMPLATE,StandardOpenOption.CREATE_NEW); }
                catch (FileAlreadyExistsException ignored) { /* Editor created it concurrently. */ }
            }
            String originalText=Files.readString(file),text=originalText;
            if (text.startsWith("\ufeff")) text=text.substring(1);
            var parsed=new TomlParser().parse(text);
            List<String> invalid=new ArrayList<>();
            // Legacy addon debug controls only local hints and the existing Citadel inspection gate.
            // Never relay this value to the base logger, including on a hot reload.
            boolean legacyDebug=parsed.contains("debug")&&!parsed.contains("moreDebugInfo");
            String infoKey=legacyDebug?"debug":"moreDebugInfo";
            boolean moreDebugInfo=ConfigValues.bool(infoKey,parsed.get(infoKey),DEFAULTS.moreDebugInfo(),invalid);
            boolean yEnabled=FeatureSwitch.Y_SEARCH.parse(parsed.get(FeatureSwitch.Y_SEARCH.key),invalid);
            int limit=ConfigValues.integer("maxBindingsPerPlayer",parsed.get("maxBindingsPerPlayer"),text,
                DEFAULTS.maxBindingsPerPlayer(),1,MAX_BINDINGS,invalid);
            int distance=ConfigValues.integer("ySearchMaxDistance",parsed.get("ySearchMaxDistance"),text,256,1,cn.zzydd.ricktechnology.addon.core.HeightSearch.MAX_DISTANCE,invalid);
            int attempts=ConfigValues.integer("ySearchMaxAttempts",parsed.get("ySearchMaxAttempts"),text,15,1,128,invalid);
            int ticks=ConfigValues.integer("ySearchMaxTicks",parsed.get("ySearchMaxTicks"),text,20,1,200,invalid);
            // Values have passed individual bounds; excessive work with a tiny budget is one invalid pair.
            if (attempts>ticks+MAX_HEIGHT_ATTEMPT_EXCESS) {
                attempts=DEFAULTS.ySearchMaxAttempts();
                ticks=DEFAULTS.ySearchMaxTicks();
                invalid.add(HEIGHT_PAIR_KEY);
            }
            Set<String> blocks=ConfigValues.blockIds("ySafeBlocks",parsed.get("ySafeBlocks"),invalid);
            PreloadMode preload=ConfigValues.preload("emergencyChunkLoading",parsed.get("emergencyChunkLoading"),invalid);
            int emergencyTicks=ConfigValues.integer("emergencyOpenTicks",parsed.get("emergencyOpenTicks"),text,
                OpeningTicks.DEFAULT,1,OpeningTicks.MAX,invalid);
            int fallHeight=ConfigValues.integer("emergencyFallMinHeight",parsed.get("emergencyFallMinHeight"),text,
                FallPrediction.DEFAULT_MIN_HEIGHT,FallPrediction.DEFAULT_MIN_HEIGHT,Integer.MAX_VALUE,invalid);
            EmergencyAftermathOptions aftermath=EmergencyAftermathOptions.parse(
                parsed.get(EmergencyAftermathOptions.MINUTES_KEY),parsed.get(EmergencyAftermathOptions.USES_KEY),
                parsed.get(EmergencyAftermathOptions.EFFECTS_KEY),parsed.get(EmergencyAftermathOptions.PENALTY_KEY),text,invalid);
            int pingSeconds=ConfigValues.integer("pingTeleportSeconds",parsed.get("pingTeleportSeconds"),text,
                PingMemory.DEFAULT_SECONDS,1,PingMemory.MAX_SECONDS,invalid);
            Set<String> pingBlocks=ConfigValues.blockedBlockIds("pingBlockedBlocks",parsed.get("pingBlockedBlocks"),invalid);
            double migratedMax=parsed.contains(INTERVAL_MAX_KEY)?10:
                ConfigValues.integer("moduleRefillMinutes",parsed.get("moduleRefillMinutes"),text,10,1,10080,invalid);
            double minMinutes=ConfigValues.intervalMinutes(INTERVAL_MIN_KEY,parsed.get(INTERVAL_MIN_KEY),text,.5,invalid);
            double maxMinutes=ConfigValues.intervalMinutes(INTERVAL_MAX_KEY,parsed.get(INTERVAL_MAX_KEY),text,migratedMax,invalid);
            if(minMinutes>maxMinutes){invalid.add(INTERVAL_PAIR_KEY);minMinutes=.5;maxMinutes=10;}
            int refillMin=ConfigValues.integer("moduleRefillMin",parsed.get("moduleRefillMin"),text,0,0,1000000,invalid);
            int refillMax=ConfigValues.integer("moduleRefillMax",parsed.get("moduleRefillMax"),text,2,0,1000000,invalid);
            if(refillMin>refillMax){invalid.add("moduleRefillMin/moduleRefillMax");refillMin=0;refillMax=2;}
            double chance=ConfigValues.decimal("antiCrushAncientCityChance",parsed.get("antiCrushAncientCityChance"),text,ModuleOptions.DEFAULTS.ancientCityChancePercent(),0,50,invalid);
            var modules=new ModuleOptions(minMinutes,maxMinutes,refillMin,refillMax,chance,FeatureSwitch.REFILL_NOTICE.parse(parsed.get(FeatureSwitch.REFILL_NOTICE.key),invalid),
                ConfigValues.integer("moduleOverloadCapacity",parsed.get("moduleOverloadCapacity"),text,10,1,10000,invalid),
                ConfigValues.integer("moduleFuelExtraUses",parsed.get("moduleFuelExtraUses"),text,
                    ModuleOptions.DEFAULT_FUEL_EXTRA_USES,0,ModuleOptions.MAX_FUEL_EXTRA_USES,invalid),
                ConfigValues.clampedInteger("moduleOverloadCapacityPerLevel",parsed.get("moduleOverloadCapacityPerLevel"),text,
                    ModuleOptions.DEFAULT_OVERLOAD_PER_LEVEL,0,ModuleOptions.MAX_OVERLOAD_PER_LEVEL,invalid));
            boolean overloadRefund=FeatureSwitch.OVERLOAD_REFUND.parse(parsed.get(FeatureSwitch.OVERLOAD_REFUND.key),invalid);
            VoidOptions voidPhase=new VoidOptions(
                ConfigValues.hundredths("voidBaseUsesPerSecond",parsed.get("voidBaseUsesPerSecond"),text,1,0.01,10000,invalid),
                ConfigValues.hundredths("voidWallUsesPerSecond",parsed.get("voidWallUsesPerSecond"),text,1,0,10000,invalid),
                ConfigValues.hundredths("voidIncreaseIntervalSeconds",parsed.get("voidIncreaseIntervalSeconds"),text,VoidOptions.DEFAULTS.increaseSeconds(),0,3600,invalid),
                ConfigValues.hundredths("voidIncreaseUsesPerSecond",parsed.get("voidIncreaseUsesPerSecond"),text,VoidOptions.DEFAULTS.increaseUses(),0,10000,invalid),
                ConfigValues.integer("voidMaxWallDepth",parsed.get("voidMaxWallDepth"),text,8,1,30,invalid),
                VoidOptions.toggleMode(parsed.get("voidActivationMode"),invalid),
                FeatureSwitch.VOID_BREAKING.parse(parsed.get("voidAllowBlockBreaking"),invalid),
                ConfigValues.integer("voidPhaseOpacityPercent",parsed.get("voidPhaseOpacityPercent"),text,50,0,50,invalid),
                ConfigValues.integer("voidReflexPercent",parsed.get("voidReflexPercent"),text,15,0,100,invalid),
                ConfigValues.integer("voidReflexCooldownSeconds",parsed.get("voidReflexCooldownSeconds"),text,8,1,300,invalid),
                ConfigValues.integer("voidReflexThermalSeconds",parsed.get("voidReflexThermalSeconds"),text,3,1,10,invalid),
                new PhaseSpeed(
                    ConfigValues.integer("voidBoostPercent",parsed.get("voidBoostPercent"),text,PhaseSpeed.DEFAULTS.boostPercent(),0,100,invalid),
                    ConfigValues.integer("voidBoostSeconds",parsed.get("voidBoostSeconds"),text,PhaseSpeed.DEFAULTS.boostSeconds(),0,3600,invalid),
                    ConfigValues.integer("voidSlowPercent",parsed.get("voidSlowPercent"),text,PhaseSpeed.DEFAULTS.slowPercent(),0,100,invalid),
                    ConfigValues.integer("voidSlowSeconds",parsed.get("voidSlowSeconds"),text,PhaseSpeed.DEFAULTS.slowSeconds(),0,3600,invalid),
                    ConfigValues.integer("voidWallSlowPercent",parsed.get("voidWallSlowPercent"),text,PhaseSpeed.DEFAULTS.wallPercent(),0,100,invalid)));
            WeaponOptions weapons=WeaponOptions.parse(parsed,text,invalid);
            UniverseOptions universe=UniverseOptions.parse(parsed,text,invalid);
            MultiverseOptions multiverse=MultiverseOptions.parse(parsed,text,invalid);
            CitadelOptions citadel=CitadelOptions.parse(parsed,text,invalid);
            boolean primeTerrain=ConfigValues.bool("primeTntDamagesTerrain",parsed.get("primeTntDamagesTerrain"),true,invalid);
            // Fill missing options, then place them in their related group without changing existing assignments.
            String additions="";
            // NightConfig represents [[tables]] as lists. A root map alone cannot establish line ownership.
            boolean flat=ConfigPresentation.canRegroup(text,parsed);
            if (flat) {
                for(var option:OPTIONS.entrySet())if(!parsed.contains(option.getKey())){
                    if(legacyDebug&&option.getKey().equals("moreDebugInfo"))continue;
                    String template=option.getValue();
                    if(option.getKey().equals(INTERVAL_MAX_KEY))template=template.replace(INTERVAL_MAX_KEY+" = 10.0",INTERVAL_MAX_KEY+" = "+migratedMax);
                    additions+="\n"+template;
                }
            }
            String upgraded=text+(originalText.contains("\r\n")?additions.replace("\n","\r\n"):additions);
            String rewriteIssue=!flat&&(parsed.contains("moduleRefillMinutes")||parsed.contains("debug"))?"non_flat_file_preserved":null;
            if (flat) {
                try {
                    upgraded=ConfigPresentation.update(upgraded,OPTIONS);
                    if(!upgraded.equals(text)){
                        // A formatting failure must not replace the valid runtime snapshot or the editor's file.
                        var revised=new TomlParser().parse(upgraded);
                        Map<String,Object> retained=new HashMap<>(parsed.valueMap());
                        retained.keySet().removeIf(k->k.equals("moduleRefillMinutes")||MultiverseOptions.internal(k));
                        Object previousDebug=retained.remove("debug");
                        if(legacyDebug)retained.put("moreDebugInfo",previousDebug);
                        Set<String> keys=new HashSet<>(retained.keySet());
                        keys.addAll(OPTIONS.keySet());
                        if(!keys.equals(revised.valueMap().keySet())||!revised.valueMap().entrySet().containsAll(retained.entrySet()))
                            rewriteIssue="unsafe_rewrite_preserved";
                        else if(!rewriteIfUnchanged(file,originalText,originalText.startsWith("\ufeff")?"\ufeff"+upgraded:upgraded))
                            rewriteIssue="concurrent_edit_preserved";
                    }
                }
                catch (IOException | RuntimeException error) { rewriteIssue=error.getClass().getSimpleName()+": "+error.getMessage(); }
            }
            return new Result(new Settings(moreDebugInfo,limit,attempts,ticks,blocks,preload,pingSeconds,pingBlocks,emergencyTicks,fallHeight,modules,yEnabled,overloadRefund,voidPhase,aftermath,weapons,universe,multiverse,citadel,primeTerrain,distance),List.copyOf(invalid),null,rewriteIssue);
        } catch (IOException | RuntimeException error) {
            // Includes bare abc/TRUE, duplicate keys, broken tables/quotes and permission errors.
            return new Result(DEFAULTS,List.of(),error);
        }
    }

    static boolean writeNumbersIfUnchanged(Path file,String expected,Map<String,String> writes)throws IOException {
        if(!Files.readString(file).equals(expected))return false;
        String prefix=expected.startsWith("\ufeff")?"\ufeff":"";
        String body=expected.substring(prefix.length());
        try {
            String updated=ConfigPresentation.editNumbers(body,writes);
            // Check every requested result as well as all untouched data before committing the whole edit.
            Map<String,Object> wanted=new HashMap<>(new TomlParser().parse(body).valueMap());
            writes.forEach((key,value)->wanted.put(key,new TomlParser().parse(key+" = "+value).valueMap().get(key)));
            if(!wanted.equals(new TomlParser().parse(updated).valueMap()))
                throw new IOException("无法安全修改根设置，已保留原配置");
            return body.equals(updated)?Files.readString(file).equals(expected):rewriteIfUnchanged(file,expected,prefix+updated);
        } catch(RuntimeException invalid) {
            throw new IOException("无法安全修改配置，已保留原文件",invalid);
        }
    }

    static boolean rewriteIfUnchanged(Path file,String expected,String updated)throws IOException {
        Path absolute=file.toAbsolutePath(),temporary=Files.createTempFile(absolute.getParent(),".rtaddon-config-",".tmp");
        try {
            Files.writeString(temporary,updated);
            if(!Files.readString(absolute).equals(expected))return false; // An editor saved a newer version.
            try{Files.move(temporary,absolute,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException ignored){Files.move(temporary,absolute,StandardCopyOption.REPLACE_EXISTING);}
            return true;
        } finally {Files.deleteIfExists(temporary);}
    }
}
