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
        int laserHitsPerStage,int laserMaxStage,boolean weaponIgnoreArmor) {
    public static final Set<String> BUILTIN_BOSSES=Set.of("minecraft:ender_dragon","minecraft:wither","minecraft:warden");
    public static final WeaponOptions DEFAULTS=new WeaponOptions(.30,1,.5,.20,1.10,.4,BUILTIN_BOSSES,2,20,6,false);
    public WeaponOptions { bossEntityIds=Set.copyOf(bossEntityIds); }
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
    /** Projectile tariffs settle whole uses. Round the final price once, after the blast multiplier. */
    public int projectileFluidCost(boolean blast) { return (int)Math.ceil(singleFluidCost * (blast ? 5 : 1)); }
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
            number(config,source,invalid,"laserFluidMultiplier",1.10,.1,100),
            number(config,source,invalid,"bossDamageMultiplier",.4,0,100),
            bosses(config.get("bossEntityIds"),invalid),
            number(config,source,invalid,"blastInnerRadius",2,1,16),
            ConfigValues.integer("laserHitsPerStage",config.get("laserHitsPerStage"),source,20,1,1200,invalid),
            ConfigValues.integer("laserMaxStage",config.get("laserMaxStage"),source,6,0,100,invalid),
            ConfigValues.bool("weaponIgnoreArmor",config.get("weaponIgnoreArmor"),false,invalid));
    }
    /** Config's laserDamage is a reference at single=.30; the snapshot stores the effective base.
     * WeaponService uses this value for both tick damage and execution, then adds pressure. */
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
        result.put("singleShotDamage","#杀伤模块相关\n# 单发模式最大生命伤害比例：0.01～1，默认0.30。\nsingleShotDamage = 0.30\n");
        result.put("singleShotFluidCost","# 耗液基准：0.1～10000，默认1。单发和爆破按总价向上取整；激光按原始基准逐刻精确计费。\nsingleShotFluidCost = 1.0\n");
        result.put("singleShotIntervalSeconds","# 单发间隔秒数：0.4～60，默认0.5。\nsingleShotIntervalSeconds = 0.5\n");
        result.put("laserDamage","# 单发比例0.30时的普通激光参考比例：0.01～1，默认0.20；有效基础=参考值+(singleShotDamage-0.30)，下限0.01、上限max(0.01,单发-0.10)。旧合法值保留，单发非0.30时运行效果随之改变。\nlaserDamage = 0.20\n");
        result.put("laserFluidMultiplier","# 激光耗液倍率：0.1～100，默认1.10；每tick费用=单发耗液/单发间隔tick×本倍率×0.8×(0.85+0.03×当前层数)，空射同样收费；既有合法自定义倍率保留，费用统一为旧公式的80%。\nlaserFluidMultiplier = 1.10\n");
        result.put("laserHitsPerStage","# 激光每层所需有效命中tick数：整数1～1200，默认20；同tick命中至多三个目标仍只计一次；按顺序伤害100%/50%/25%，实际0伤害不增压。\nlaserHitsPerStage = 20\n");
        result.put("laserMaxStage","# 激光最大增压层数：整数0～100，默认6；0关闭增压，每层伤害/斩杀参数加0.01，最高1；超过6层保留最高光束颜色。\n# 松开射击后仍每连续20tick无有效命中降一整层并保留零头，不足一层时再等20tick清零；切换模式/关闭杀伤模块立即清零。\nlaserMaxStage = 6\n");
        result.put("bossDamageMultiplier","# BOSS单发倍率：0～100，默认0.4；实伤限10%～20%。\nbossDamageMultiplier = 0.4\n");
        result.put("bossEntityIds","# 额外BOSS名单以兼容模组怪：0～256项，默认三原版BOSS且固定保留。\nbossEntityIds = [\"minecraft:ender_dragon\", \"minecraft:wither\", \"minecraft:warden\"]\n");
        result.put("blastInnerRadius","# 爆破弹中心半径秒杀格数：1～16，默认2；外环各加1.5格。\nblastInnerRadius = 2.0\n");
        result.put("weaponIgnoreArmor","# 三模式普通伤害是否无视护甲、护甲韧性、保护/弹射物保护附魔及抗性提升等原版减伤：默认false；true无视。两种设置均先消耗吸收生命；斩杀忽略吸收生命及减伤。\nweaponIgnoreArmor = false\n");
        return Collections.unmodifiableMap(result);
    }
}
