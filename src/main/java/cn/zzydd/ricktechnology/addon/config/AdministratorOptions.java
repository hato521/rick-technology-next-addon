package cn.zzydd.ricktechnology.addon.config;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.ToDoubleFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The gear submits only edited fields. Check those fields against the latest file before replacing it. */
public enum AdministratorOptions {
    COOLING("红温","热量冷却时长","分钟。修改时折算已有热量。","emergencyAftermathMinutes",.1,10080,false,s->s.emergencyAftermath().windowMinutes()),
    LAYERS("红温","允许层数","降低上限会截去多出的热量。","emergencyAftermathUses",1,1000000,true,s->s.emergencyAftermath().threshold()),
    REFILL_TIME_MIN("补液","最短补液周期","分钟。保留当前周期的相对进度。","moduleRefillMinIntervalMinutes",.1,10080,false,s->s.modules().refillMinIntervalMinutes()),
    REFILL_TIME_MAX("补液","最长补液周期","分钟，可以与最短周期相等。","moduleRefillMaxIntervalMinutes",.1,10080,false,s->s.modules().refillMaxIntervalMinutes()),
    REFILL_MIN("补液","每次最少补液量","下一轮抽取时使用。","moduleRefillMin",0,1000000,true,s->s.modules().refillMin()),
    REFILL_MAX("补液","每次最多补液量","下一轮抽取时使用。","moduleRefillMax",0,1000000,true,s->s.modules().refillMax()),
    OPACITY("相位","相位可见度","百分比。设为 0 时，成功入相的玩家暂时脱离生物索敌，原仇恨照常计时。相位中的玩家互相正常可见。","voidPhaseOpacityPercent",0,50,true,s->s.voidPhase().opacityPercent()),
    BASE("相位","基础秒费","传送液次数，最多两位小数。","voidBaseUsesPerSecond",.01,10000,false,s->s.voidPhase().base()),
    WALL("相位","墙内附加费","传送液次数，最多两位小数。","voidWallUsesPerSecond",0,10000,false,s->s.voidPhase().wall()),
    INTERVAL("相位","多久涨一次","秒，零关闭涨价。","voidIncreaseIntervalSeconds",0,3600,false,s->s.voidPhase().increaseSeconds()),
    INCREASE("相位","每档增加的秒费","按已经入相的时间计算，从下次扣费生效。","voidIncreaseUsesPerSecond",0,10000,false,s->s.voidPhase().increaseUses()),
    HEALTH("瑞城","新瑞克生命上限","出生时使用，已有瑞克保留已有生命。","citadelRickMaxHealth",1,200,false,s->s.citadel().maxHealth()),
    RETAINED("宇宙管理","宇宙保留上限","下调约束后续创建。","parallelMaxRetained",1,Integer.MAX_VALUE,true,s->s.universe().maxRetained()),
    MOUNTED("宇宙管理","同时挂载上限","不可超过保留上限。已有宇宙内玩家可继续活动。","parallelMaxMounted",1,Integer.MAX_VALUE,true,s->s.universe().maxMounted()),
    GRACE("宇宙管理","空置回收宽限","分钟。已空置 25 分钟，现调为 10 分钟，下次正常检查就可能回收。","parallelGcGraceMinutes",1,Integer.MAX_VALUE,true,s->s.universe().gcGraceMinutes()),
    DECAY("返程衰变","返程衰变概率","百分比，返程结算时使用。","parallelDecayChance",0,100,false,s->100*s.universe().decayChance()),
    LOSS("返程衰变","返程扣减比例","百分比，返程结算时使用。","parallelDecayLoss",0,100,false,s->100*s.universe().decayLoss());

    public final String page,label,tip,key;
    public final double min,max;
    public final boolean integer;
    private final ToDoubleFunction<AddonConfigFile.Settings> getter;
    AdministratorOptions(String page,String label,String tip,String key,double min,double max,boolean integer,ToDoubleFunction<AddonConfigFile.Settings> getter){
        this.page=page;this.label=label;this.tip=tip;this.key=key;this.min=min;this.max=max;this.integer=integer;this.getter=getter;
    }
    public String value(AddonConfigFile.Settings settings){
        if(this==COOLING&&!settings.emergencyAftermath().enabled())return "false";
        return BigDecimal.valueOf(getter.applyAsDouble(settings)).stripTrailingZeros().toPlainString();
    }
    public static Map<String,String> snapshot(AddonConfigFile.Settings settings){
        var result=new LinkedHashMap<String,String>();
        for(var field:values())result.put(field.key,field.value(settings));
        return Map.copyOf(result);
    }
    private String normalized(String text){
        if(text==null||text.length()>32||!text.matches("(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)"))throw new IllegalArgumentException(label+"：请输入有效数值");
        var number=new BigDecimal(text).stripTrailingZeros();
        if(number.compareTo(BigDecimal.valueOf(min))<0||number.compareTo(BigDecimal.valueOf(max))>0||integer&&number.scale()>0)
            throw new IllegalArgumentException(label+"：超出范围或类型错误");
        if((this==BASE||this==WALL||this==INTERVAL||this==INCREASE)&&number.scale()>2)
            throw new IllegalArgumentException(label+"：最多两位小数");
        return number.toPlainString();
    }
    static void apply(Path file,Map<String,String> edits)throws IOException{
        String expected=Files.readString(file);
        var latest=AddonConfigFile.read(file);
        if(latest.failure()!=null)throw new IOException("服务器配置读取失败",latest.failure());
        var merged=new LinkedHashMap<>(snapshot(latest.settings()));
        var writes=new LinkedHashMap<AdministratorOptions,String>();
        for(var e:edits.entrySet()){
            AdministratorOptions field=null;
            for(var option:values())if(option.key.equals(e.getKey())){field=option;break;}
            if(field==null)throw new IllegalArgumentException("未知管理设置");
            if(field==COOLING&&!latest.settings().emergencyAftermath().enabled())throw new IllegalArgumentException("热量冷却已在配置文件关闭");
            String number=field.normalized(e.getValue());
            merged.put(field.key,number);
            writes.put(field,(field==DECAY||field==LOSS)?new BigDecimal(number).movePointLeft(2).toPlainString():number);
        }
        requireOrder(merged,REFILL_TIME_MIN,REFILL_TIME_MAX);
        requireOrder(merged,REFILL_MIN,REFILL_MAX);
        requireOrder(merged,MOUNTED,RETAINED);
        String original=Files.readString(file),updated=original;
        if(!original.equals(expected))throw new IOException("配置文件已更新，请重试");
        // The config supports root scalar settings. Never replace a same-named key inside a TOML table.
        Matcher section=Pattern.compile("(?m)^\\h*\\[").matcher(updated);
        int end=section.find()?section.start():updated.length();
        String root=updated.substring(0,end),tables=updated.substring(end);
        for(var write:writes.entrySet()){
            String key=write.getKey().key;
            Pattern assignment=Pattern.compile("(?m)^(\\h*[\"']?"+key+"[\"']?\\h*=\\h*)[^#\\r\\n]*?(\\h*(?:#.*)?)(?=\\r?$)");
            Matcher m=assignment.matcher(root);
            if(m.find())root=root.substring(0,m.start())+m.group(1)+write.getValue()+m.group(2)+root.substring(m.end());
            else root+=(root.contains("\r\n")?"\r\n":"\n")+key+" = "+write.getValue()+(root.contains("\r\n")?"\r\n":"\n");
        }
        updated=root+tables;
        if(!original.equals(updated)&&!AddonConfigFile.rewriteIfUnchanged(file,original,updated))throw new IOException("配置文件刚被其他程序修改，请重试");
    }
    private static void requireOrder(Map<String,String> merged,AdministratorOptions lower,AdministratorOptions upper){
        if(new BigDecimal(merged.get(lower.key)).compareTo(new BigDecimal(merged.get(upper.key)))>0)
            throw new IllegalArgumentException(lower.label+"不能超过"+upper.label);
    }
}
