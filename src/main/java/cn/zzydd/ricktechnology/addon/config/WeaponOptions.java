package cn.zzydd.ricktechnology.addon.config;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import java.math.BigDecimal;
import java.util.*;

/** Immutable server weapon policy. AddonConfigFile publishes it atomically with all other options.
 * Reverse callers: weapon/WeaponService, weapon/WeaponDamage, weapon/PortalBullet.
 * WeaponPressure supplies the capped effective-hit stage; each adds one percentage point.
 */
public record WeaponOptions(double singleDamage,double singleFluidCost,double singleIntervalSeconds,
        double laserDamage,double laserFluidMultiplier,double bossMultiplier,Set<String> bossEntityIds,double blastRadius,
        int laserHitsPerStage,int laserMaxStage,boolean weaponIgnoreArmor,boolean weaponUseBossTag,
        double highHealthScaling,int blastFluidMultiplier) {
    public static final Set<String> BUILTIN_BOSSES=Set.of("minecraft:ender_dragon","minecraft:wither","minecraft:warden");
    public static final WeaponOptions DEFAULTS=new WeaponOptions(.30,1,.5,.20,.88,.4,BUILTIN_BOSSES,2,20,6,false);
    public WeaponOptions { bossEntityIds=Set.copyOf(bossEntityIds); }
    public WeaponOptions(double singleDamage,double singleFluidCost,double singleIntervalSeconds,
            double laserDamage,double laserFluidMultiplier,double bossMultiplier,Set<String> bossEntityIds,double blastRadius,
            int laserHitsPerStage,int laserMaxStage,boolean weaponIgnoreArmor){
        this(singleDamage,singleFluidCost,singleIntervalSeconds,laserDamage,laserFluidMultiplier,bossMultiplier,bossEntityIds,
            blastRadius,laserHitsPerStage,laserMaxStage,weaponIgnoreArmor,true,.8,4);
    }
    public WeaponOptions(double singleDamage,double singleFluidCost,double singleIntervalSeconds,
            double laserDamage,double laserFluidMultiplier,double bossMultiplier,Set<String> bossEntityIds,double blastRadius){
        this(singleDamage,singleFluidCost,singleIntervalSeconds,laserDamage,laserFluidMultiplier,bossMultiplier,bossEntityIds,blastRadius,20,6,false);
    }
    public WeaponOptions(double singleDamage,double singleFluidCost,double singleIntervalSeconds,
            double laserDamage,double laserFluidMultiplier,double bossMultiplier,Set<String> bossEntityIds,double blastRadius,
            int laserHitsPerStage,int laserMaxStage){
        this(singleDamage,singleFluidCost,singleIntervalSeconds,laserDamage,laserFluidMultiplier,bossMultiplier,bossEntityIds,blastRadius,
            laserHitsPerStage,laserMaxStage,false);
    }
    public int singleIntervalTicks(){return Math.max(8,(int)Math.ceil(singleIntervalSeconds*20-1e-9));}
    public double bossSingleDamage(){return Math.max(.10,Math.min(.20,singleDamage*bossMultiplier));}
    public double bossLaserDamage(){return Math.max(.01,bossSingleDamage()-.10);}
    public double bossLaserDamageForStage(int stage){return Math.min(1,bossLaserDamage()+.01*boundedStage(stage));}
    public double laserDamageForStage(int stage){return Math.min(1,laserDamage+.01*boundedStage(stage));}
    /** Only the health above 40 is discounted. Never apply this to players or bosses. */
    public double ordinaryHealth(double maximum) {
        return maximum<=40 ? maximum : 40+highHealthScaling*(maximum-40);
    }
    /** Round one total price, not each use. Decimal multiplication avoids 0.14 * 100 rounding up to 15. */
    public int projectileFluidCost(boolean blast) {
        if(!blast)return (int)Math.ceil(singleFluidCost);
        return BigDecimal.valueOf(singleFluidCost).multiply(BigDecimal.valueOf(blastFluidMultiplier))
            .setScale(0,java.math.RoundingMode.CEILING).intValueExact();
    }
    private int boundedStage(int stage){return Math.max(0,Math.min(laserMaxStage,stage));}
    /** WeaponService pays once before tracing/hit progress; the base billing account retains fractional credit. */
    public double laserFluidCostForStage(int stage){
        return singleFluidCost/singleIntervalTicks()*laserFluidMultiplier*.8*(.85+.03*boundedStage(stage));
    }

    static WeaponOptions parse(UnmodifiableConfig config,String source,List<String> invalid){
        double single=number(config,source,invalid,"singleShotDamage",.30,.01,1);
        double fluid=number(config,source,invalid,"singleShotFluidCost",1,.1,10000);
        double interval=number(config,source,invalid,"singleShotIntervalSeconds",.5,.4,60);
        double referenceLaser=number(config,source,invalid,"laserDamage",.20,.01,1);
        double laser=linkedLaser(single,referenceLaser);
        return new WeaponOptions(single,fluid,interval,laser,
            number(config,source,invalid,"laserFluidMultiplier",DEFAULTS.laserFluidMultiplier(),.1,100),
            number(config,source,invalid,"bossDamageMultiplier",.4,0,100),
            bosses(config.get("bossEntityIds"),invalid),
            number(config,source,invalid,"blastInnerRadius",2,1,16),
            ConfigValues.integer("laserHitsPerStage",config.get("laserHitsPerStage"),source,20,1,1200,invalid),
            ConfigValues.integer("laserMaxStage",config.get("laserMaxStage"),source,6,0,100,invalid),
            ConfigValues.bool("weaponIgnoreArmor",config.get("weaponIgnoreArmor"),false,invalid),
            ConfigValues.bool("weaponUseBossTag",config.get("weaponUseBossTag"),true,invalid),
            number(config,source,invalid,"highHealthScaling",DEFAULTS.highHealthScaling(),0,1),
            ConfigValues.integer("blastFluidMultiplier",config.get("blastFluidMultiplier"),source,DEFAULTS.blastFluidMultiplier(),1,100,invalid));
    }
    /** Config's laserDamage is a reference at single=.30; the snapshot stores the effective base.
     * WeaponService applies pressure and target attenuation to this effective base. */
    private static double linkedLaser(double single,double referenceLaser){
        BigDecimal value=BigDecimal.valueOf(single);
        double limit=Math.max(.01,value.subtract(new BigDecimal("0.10")).doubleValue());
        double shifted=BigDecimal.valueOf(referenceLaser).add(value).subtract(new BigDecimal("0.30")).doubleValue();
        return Math.min(limit,Math.max(.01,shifted));
    }
    private static double number(UnmodifiableConfig c,String source,List<String> invalid,String key,double fallback,double min,double max){
        return ConfigValues.decimal(key,c.get(key),source,fallback,min,max,invalid);
    }
    private static Set<String> bosses(Object raw,List<String> invalid){
        if(raw==null)return BUILTIN_BOSSES;
        if(!(raw instanceof List<?> entries)||entries.size()>256){invalid.add("bossEntityIds");return BUILTIN_BOSSES;}
        Set<String> result=new LinkedHashSet<>(BUILTIN_BOSSES);
        for(int i=0;i<entries.size();i++){
            Object entry=entries.get(i);
            if(entry instanceof String id&&id.length()<=256&&id.matches("[a-z0-9_.-]+:[a-z0-9/._-]+"))result.add(id);
            else invalid.add("bossEntityIds["+i+"]");
        }
        return Set.copyOf(result);
    }
    static Map<String,String> templates(){
        Map<String,String> result=new LinkedHashMap<>();
        result.put("singleShotDamage","# 单发基础比例 0.01～1，默认 0.30。普通生物按折算生命计算，玩家按原规则，BOSS 另算。\nsingleShotDamage = 0.30\n");
        result.put("highHealthScaling","# 普通生物超过 40 点的最大生命按此比例折算，0～1，默认 0.8。只影响单发、激光和爆破，1 恢复全额比例，不恢复斩杀。\nhighHealthScaling = 0.8\n");
        result.put("singleShotFluidCost","# 耗液基准：0.1～10000，默认1。单发和爆破按总价向上取整；激光按原始基准逐刻精确计费。\nsingleShotFluidCost = 1.0\n");
        result.put("singleShotIntervalSeconds","# 单发间隔秒数：0.4～60，默认0.5。\nsingleShotIntervalSeconds = 0.5\n");
        result.put("laserDamage","# 单发比例0.30时的普通激光参考比例：0.01～1，默认0.20；有效基础=参考值+(singleShotDamage-0.30)，下限0.01、上限max(0.01,单发-0.10)。旧合法值保留，单发非0.30时运行效果随之改变。\nlaserDamage = 0.20\n");
        result.put("laserFluidMultiplier","# 激光耗液倍率 0.1～100，默认 0.88。每刻费用=单发耗液/间隔刻数×本倍率×0.8×(0.85+0.03×当前层数)，空射照付。旧配置含 1.10 在内的合法值保留。\nlaserFluidMultiplier = 0.88\n");
        result.put("laserHitsPerStage","# 激光每层所需有效命中tick数：整数1～1200，默认20；同tick命中至多三个目标仍只计一次；按顺序伤害100%/50%/25%，实际0伤害不增压。\nlaserHitsPerStage = 20\n");
        result.put("laserMaxStage","# 激光最大增压层数 0～100，整数，默认 6。0 关闭增压，每层伤害比例加 0.01，最高 1。超过 6 层保留最高光束颜色。\n# 松开射击后仍每连续20tick无有效命中降一整层并保留零头，不足一层时再等20tick清零；切换模式/关闭杀伤模块立即清零。\nlaserMaxStage = 6\n");
        result.put("bossDamageMultiplier","# BOSS 单发倍率 0～100，默认 0.4。减伤前单发比例限 10%～20%，爆破中心和付费陷阱按两倍单发，均不强制斩杀。\nbossDamageMultiplier = 0.4\n");
        result.put("bossEntityIds","# 额外BOSS名单以兼容模组怪：0～256项，默认三原版BOSS且固定保留。\nbossEntityIds = [\"minecraft:ender_dragon\", \"minecraft:wither\", \"minecraft:warden\"]\n");
        result.put("weaponUseBossTag","# 用服务端实体类型标签 #forge:bosses 补充 BOSS 名单，默认 true。重载数据包后立即按新标签判定，重复命中只算一次。\nweaponUseBossTag = true\n");
        result.put("blastFluidMultiplier","# 爆破耗液倍率，整数 1～100，默认 4。单发耗液基准乘此数后向上取整一次，不影响其他模式。\nblastFluidMultiplier = 4\n");
        result.put("blastInnerRadius","# 爆破中心半径 1～16 格，默认 2。每向外一圈增加 1.5 格，普通生物由内到外按单发的 3、2、1 倍计算。\nblastInnerRadius = 2.0\n");
        result.put("weaponIgnoreArmor","# 武器伤害是否忽略护甲、韧性、保护类附魔和抗性，默认 false。两档均先扣吸收生命。普通怪的付费门处决和原玩家斩杀另算。\nweaponIgnoreArmor = false\n");
        return Collections.unmodifiableMap(result);
    }
}
