/**
 * 联动入口：config/AddonConfigFile、parallel/ParallelLoot、parallel/OrePolicy、parallel/ParallelChunkRules。
 * 配置读取只发布不可变快照；目录、挂载与返程服务使用同一快照，不在此进行世界操作。
 */
package cn.zzydd.ricktechnology.addon.config;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import java.util.*;

/** Immutable parallel-universe policy. Probabilities use 0..1, capacities use GiB. */
public record UniverseOptions(int maxRetained,int maxMounted,long maxChunks,long borderRadius,
        double maxDiskGiB,double minimumFreeGiB,int gcGraceMinutes,double mirrorChance,
        double ordinaryRetention,double baseRetention,double greenGunChance,Set<String> extraOres,
        double ordinaryRuinChance,double baseRuinChance,double decayChance,double decayLoss,MirrorCaptureOptions capture,double ruinRareChance,
        double ordinaryContainerChance,int ordinaryItemCap,double mirrorDenseOreRetention,
        double freshDenseOreRetention,double differentDenseOreRetention) {
    public static final int INITIAL_SNAPSHOT_CHUNKS=1,ORE_CELL_SIZE=8,ORE_THRESHOLD=8;
    public static final UniverseOptions DEFAULTS=new UniverseOptions(16,2,32768,4096,20,2,30,.5,
        .80,.30,.002,Set.of(),.005,.025,.60,.40,MirrorCaptureOptions.DEFAULTS,.05);

    /** Unrelated capacity/return callers retain the standard container and ore policy. */
    public UniverseOptions(int maxRetained,int maxMounted,long maxChunks,long borderRadius,
            double maxDiskGiB,double minimumFreeGiB,int gcGraceMinutes,double mirrorChance,
            double ordinaryRetention,double baseRetention,double greenGunChance,Set<String> extraOres,
            double ordinaryRuinChance,double baseRuinChance,double decayChance,double decayLoss,MirrorCaptureOptions capture,double ruinRareChance){
        this(maxRetained,maxMounted,maxChunks,borderRadius,maxDiskGiB,minimumFreeGiB,gcGraceMinutes,mirrorChance,
            ordinaryRetention,baseRetention,greenGunChance,extraOres,ordinaryRuinChance,baseRuinChance,
            decayChance,decayLoss,capture,ruinRareChance,.90,32,.30,.50,.65);
    }

    /** Existing capacity/economy callers use the standard ruin roll unless explicitly configured. */
    public UniverseOptions(int maxRetained,int maxMounted,long maxChunks,long borderRadius,
            double maxDiskGiB,double minimumFreeGiB,int gcGraceMinutes,double mirrorChance,
            double ordinaryRetention,double baseRetention,double greenGunChance,Set<String> extraOres,
            double ordinaryRuinChance,double baseRuinChance,double decayChance,double decayLoss,MirrorCaptureOptions capture){
        this(maxRetained,maxMounted,maxChunks,borderRadius,maxDiskGiB,minimumFreeGiB,gcGraceMinutes,mirrorChance,
            ordinaryRetention,baseRetention,greenGunChance,extraOres,ordinaryRuinChance,baseRuinChance,
            decayChance,decayLoss,capture,.05);
    }

    public UniverseOptions {
        if(maxRetained<1||maxMounted<1||maxMounted>maxRetained||maxChunks<1||borderRadius<1||gcGraceMinutes<1)
            throw new IllegalArgumentException("Invalid universe capacity");
        if(!Double.isFinite(maxDiskGiB)||maxDiskGiB<=0||!Double.isFinite(minimumFreeGiB)||minimumFreeGiB<=0)
            throw new IllegalArgumentException("Invalid universe disk budget");
        if(!probability(mirrorChance)||mirrorChance==0||mirrorChance==1)
            throw new IllegalArgumentException("Both same-source branches must be possible");
        for(double value:new double[]{ordinaryRetention,baseRetention,greenGunChance,ordinaryRuinChance,baseRuinChance,decayChance,decayLoss,ruinRareChance,
                ordinaryContainerChance,mirrorDenseOreRetention,freshDenseOreRetention,differentDenseOreRetention})
            if(!probability(value))throw new IllegalArgumentException("Invalid universe probability");
        if(ordinaryItemCap<1)throw new IllegalArgumentException("Invalid ordinary item cap");
        extraOres=Set.copyOf(extraOres);
        Objects.requireNonNull(capture);
    }
    public double retention(boolean base){return base?baseRetention:ordinaryRetention;}
    public double ruinChance(boolean base){return base?baseRuinChance:ordinaryRuinChance;}
    public boolean hasChunkLimit(){return maxChunks!=Long.MAX_VALUE;}
    public boolean hasBorder(){return borderRadius!=Long.MAX_VALUE;}
    public long maxDiskBytes(){return bytes(maxDiskGiB);}
    public long minimumFreeBytes(){return bytes(minimumFreeGiB);}
    public long gcGraceTicks(){return Math.multiplyExact((long)gcGraceMinutes,1200L);}
    public static boolean probability(double value){return Double.isFinite(value)&&value>=0&&value<=1;}
    private static long bytes(double gib){return gib>=Long.MAX_VALUE/(double)(1L<<30)?Long.MAX_VALUE:(long)(gib*(1L<<30));}

    /** TOML integers or the literal "max"; zero never has a second, hidden meaning. */
    public static long limit(Object raw,long fallback,String key,List<String> invalid){
        if(raw==null)return fallback;
        if(raw instanceof String value&&value.equalsIgnoreCase("max"))return Long.MAX_VALUE;
        if(raw instanceof Byte||raw instanceof Short||raw instanceof Integer||raw instanceof Long){
            long value=((Number)raw).longValue();if(value>0)return value;
        }
        invalid.add(key);return fallback;
    }
    public static UniverseOptions parse(UnmodifiableConfig parsed,String text,List<String> invalid){
        int retained=ConfigValues.integer("parallelMaxRetained",parsed.get("parallelMaxRetained"),text,16,1,Integer.MAX_VALUE,invalid);
        int mounted=ConfigValues.integer("parallelMaxMounted",parsed.get("parallelMaxMounted"),text,2,1,Integer.MAX_VALUE,invalid);
        if(mounted>retained){invalid.add("parallelMaxMounted");mounted=Math.min(2,retained);}
        double mirror=number(parsed,text,invalid,"parallelMirrorChance",.5,0,1);
        if(mirror==0||mirror==1){invalid.add("parallelMirrorChance");mirror=.5;}
        return new UniverseOptions(retained,mounted,
            exactLimit(parsed,text,invalid,"parallelMaxChunks",32768),
            exactLimit(parsed,text,invalid,"parallelBorderRadius",4096),
            number(parsed,text,invalid,"parallelMaxDiskGiB",20,.000001,Double.MAX_VALUE),
            number(parsed,text,invalid,"parallelMinimumFreeGiB",2,.000001,Double.MAX_VALUE),
            ConfigValues.integer("parallelGcGraceMinutes",parsed.get("parallelGcGraceMinutes"),text,30,1,Integer.MAX_VALUE,invalid),mirror,
            number(parsed,text,invalid,"parallelOrdinaryRetention",.80,0,1),
            number(parsed,text,invalid,"parallelBaseRetention",.30,0,1),
            number(parsed,text,invalid,"parallelGreenGunChance",.002,0,1),
            ores(parsed.get("parallelExtraOres"),invalid),
            number(parsed,text,invalid,"parallelOrdinaryRuinChance",.005,0,1),
            number(parsed,text,invalid,"parallelBaseRuinChance",.025,0,1),
            number(parsed,text,invalid,"parallelDecayChance",.60,0,1),
            number(parsed,text,invalid,"parallelDecayLoss",.40,0,1),MirrorCaptureOptions.parse(parsed,text,invalid),
            number(parsed,text,invalid,"parallelRuinRareChance",.05,0,1),
            number(parsed,text,invalid,"parallelOrdinaryContainerChance",.90,0,1),
            ConfigValues.integer("parallelOrdinaryItemCap",parsed.get("parallelOrdinaryItemCap"),text,32,1,Integer.MAX_VALUE,invalid),
            number(parsed,text,invalid,"parallelMirrorDenseOreRetention",.30,0,1),
            number(parsed,text,invalid,"parallelFreshDenseOreRetention",.50,0,1),
            number(parsed,text,invalid,"parallelDifferentDenseOreRetention",.65,0,1));
    }
    private static double number(UnmodifiableConfig c,String text,List<String> invalid,String key,double fallback,double min,double max){
        return ConfigValues.decimal(key,c.get(key),text,fallback,min,max,invalid);
    }
    private static long exactLimit(UnmodifiableConfig c,String text,List<String> invalid,String key,long fallback){
        Object raw=c.get(key);
        if(raw instanceof Number)try{
            String token=ConfigPresentation.scalarToken(text,key).replace("_","");
            long exact=Long.parseLong(token);
            if(exact>0&&exact==((Number)raw).longValue()&&(raw instanceof Integer||raw instanceof Long))return exact;
        }catch(NumberFormatException ignored){}
        else return limit(raw,fallback,key,invalid);
        invalid.add(key);return fallback;
    }
    private static Set<String> ores(Object raw,List<String> invalid){
        if(raw==null)return Set.of();
        if(!(raw instanceof List<?> entries)||entries.size()>256){invalid.add("parallelExtraOres");return Set.of();}
        Set<String> result=new LinkedHashSet<>();
        for(int i=0;i<entries.size();i++){
            if(entries.get(i) instanceof String id&&id.length()<=256&&id.matches("#?[a-z0-9_.-]+:[a-z0-9/._-]+"))result.add(id);
            else invalid.add("parallelExtraOres["+i+"]");
        }
        return Set.copyOf(result);
    }
    public static Map<String,String> templates(){
        Map<String,String> result=new LinkedHashMap<>();
        result.put("parallelMaxRetained","# 平行宇宙：保留上限／同时挂载上限，正整数。\nparallelMaxRetained = 16\n");
        result.put("parallelMaxMounted","parallelMaxMounted = 2\n");
        result.put("parallelMaxChunks","# 新宇宙首次探索开门的目标 X/Z 固定为主世界边界中心。下界中心按 8:1 换算，半径不变。\n# 方形边界取 8×floor(sqrt(区块数)) 与下项半径（格）中较小值。两项可填正整数或 \"max\"。\nparallelMaxChunks = 32768\n");
        result.put("parallelBorderRadius","parallelBorderRadius = 4096\n");
        result.put("parallelMaxDiskGiB","# 所有平行宇宙磁盘预算／必须保留的空闲空间，GiB，须大于0。\nparallelMaxDiskGiB = 20.0\n");
        result.put("parallelMinimumFreeGiB","parallelMinimumFreeGiB = 2.0\n");
        result.put("parallelGcGraceMinutes","# 无引用宇宙自动回收宽限：至少一名玩家在线时累计服务器运行分钟，无玩家时暂停，正整数。\nparallelGcGraceMinutes = 30\n");
        result.put("parallelMirrorChance","# 同源探索取镜像的概率：大于0、小于1；其余重新生成同种子世界。\nparallelMirrorChance = 0.5\n");
        result.putAll(MirrorCaptureOptions.templates());
        result.put("parallelOrdinaryContainerChance","# 普通天然容器：整箱内容保留概率，0～1；与下项数量倍率独立，默认90%。\n# 有来源记录时：天然按普通；玩家放置或实际存入按PLAYER/基地；仅打开或取走不算接管。\n# 镜像旧UNKNOWN沿用现有区块回退；首次初始化/首次开表处理，后放物品不再削减。\nparallelOrdinaryContainerChance = 0.90\n");
        result.put("parallelOrdinaryRetention","# 普通天然容器数量保留倍率，0～1；旧合法值保留，现在不再兼作整箱概率。\nparallelOrdinaryRetention = 0.80\n");
        result.put("parallelOrdinaryItemCap","# 普通天然容器每物品ID最多保留数量（跨NBT变体合计），正整数；不用于PLAYER/基地。\nparallelOrdinaryItemCap = 32\n");
        result.put("parallelBaseRetention","# PLAYER/基地固定100%进入数量削减；此项只决定数量倍率，0～1，不套普通单ID上限。\nparallelBaseRetention = 0.30\n");
        result.put("parallelRuinRareChance","# 仅附属专有遗迹箱／桶：每箱独立稀有物资概率，0～1，默认0.05；无保底，主题/结构共用概率。\n# 普通堆叠最多45、稀有最多25且遵守物品原生上限；唱片每箱最多2张；超载书固定I级。\n# 遗迹箱内生成豁免上述容器削减及单ID上限；带出仍按返程快照净新增衰变。已生成不重抽。\nparallelRuinRareChance = 0.05\n");
        result.put("parallelGreenGunChance","# 合格容器首次结算的绿枪／防夹模块／绿门传送液共享概率，0～1，默认0.2%；命中后三项等权选一，各1个。\nparallelGreenGunChance = 0.002\n");
        result.put("parallelExtraOres","# 默认forge:ores；额外方块ID或#标签。固定不重叠8³内合计>8才处理，每个完成区块只处理一次。\nparallelExtraOres = []\n");
        result.put("parallelMirrorDenseOreRetention","# 密集矿物保留率，各0～1，按宇宙来源而非主题；镜像/同种子重新生成/异源分别如下。\nparallelMirrorDenseOreRetention = 0.30\n");
        result.put("parallelFreshDenseOreRetention","parallelFreshDenseOreRetention = 0.50\n");
        result.put("parallelDifferentDenseOreRetention","parallelDifferentDenseOreRetention = 0.65\n");
        result.put("parallelOrdinaryRuinChance","# 普通／基地建筑候选方块的首次破败概率，各0～1、分别生效；命中后选一种表现，原生主题不破败。\nparallelOrdinaryRuinChance = 0.005\n");
        result.put("parallelBaseRuinChance","parallelBaseRuinChance = 0.025\n");
        result.put("parallelDecayChance","# 返程每类净新增可堆叠物品的衰变概率／扣减比例，0～1。\nparallelDecayChance = 0.60\n");
        result.put("parallelDecayLoss","parallelDecayLoss = 0.40\n");
        return Collections.unmodifiableMap(result);
    }
}
