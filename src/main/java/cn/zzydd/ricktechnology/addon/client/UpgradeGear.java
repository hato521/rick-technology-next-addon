package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.screen.DeleteConfirmation;
import cn.zzydd.mcmod.rick_technology.client.screen.ConsoleAppearance;
import cn.zzydd.mcmod.rick_technology.client.screen.GearOverlay;
import cn.zzydd.mcmod.rick_technology.client.screen.GearPreferences;
import cn.zzydd.ricktechnology.addon.citadel.CitadelAdmin;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.config.AddonConfigFile;
import cn.zzydd.ricktechnology.addon.config.AdministratorOptions;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.network.GearSettings;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeMenu;
import net.minecraft.client.Minecraft;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/** Gun actions use the existing checked menu packets. Only form Save changes preferences and TOML. */
final class UpgradeGear {
    private static final String PING="addon.ping",EMERGENCY="addon.emergency",GESTURE="addon.gesture",STRENGTH="addon.strength";
    private static int visual=-1;
    private static final String SPIN_CHANCE="addon.gunSpinChance";
    private static int spinChance=5;
    private final UpgradeMenu menu;
    private final DeleteConfirmation<UUID> reset=new DeleteConfirmation<>();
    private Consumer<String> pending;
    private int sequence;
    UpgradeGear(UpgradeMenu menu){this.menu=menu;}
    private static int local(String key,int min,int max,int fallback){
        try{int value=Integer.parseInt(GearPreferences.read(key,""));return value>=min&&value<=max?value:fallback;}
        catch(NumberFormatException ignored){return fallback;}
    }
    static void synchronize(){
        visual=local(STRENGTH,0,100,-1);
        spinChance=local(SPIN_CHANCE,0,100,5);
        AddonNetwork.send(new GearSettings.Personal(local(PING,1,900,0),local(EMERGENCY,1,5,0),local(GESTURE,0,2,0)));
    }
    static double strength(){return visual<0?AddonConfig.multiverse().visualStrength():visual/100d;}
    static int spinChance(){return spinChance;}
    private static String following(String key,int max){
        int value=local(key,1,max,0);return value==0?"":Integer.toString(value);
    }
    GearOverlay.Form form(){
        reset.clear();
        var form=new GearOverlay.Form(this::save);
        var personal=form.page("个人玩法");
        personal.number(PING,"标点有效时间","秒，从下一次新标点起生效。",following(PING,900),"",1,900,true,true);
        personal.number(EMERGENCY,"紧急开门时间","可设 1～5 游戏刻。紧急传送按此值与普通开门时间中较快的一个开门。",following(EMERGENCY,5),"",1,5,true,true);
        personal.choice(GESTURE,"相位按键",java.util.List.of("下一次入相采用服务器设置的手势。","按住入相，松开退出。","按一次入相，再按一次退出。"),local(GESTURE,0,2,0),0,"跟随服务器","按住","点按切换");
        var visuals=form.page("本机画面");
        ConsoleAppearance.addSetting(visuals);
        visuals.number(STRENGTH,"平行宇宙画面浓度","百分比。一起调整天空染色和额外空气薄雾。",
            Integer.toString((int)Math.round(strength()*100)),"100",0,100,true,false);
        visuals.number(SPIN_CHANCE,"转枪触发概率","主动切出主手黄枪或绿枪时的百分比，0 关闭，100 每次触发。",
            Integer.toString(spinChance),"5",0,100,true,false);
        if(GearPreferences.administrator()&&!menu.administratorValues().isEmpty())management(form);
        return form;
    }
    private void management(GearOverlay.Form form){
        var pages=new LinkedHashMap<String,GearOverlay.Page>();
        for(var field:AdministratorOptions.values()){
            var page=pages.computeIfAbsent(field.page,key->form.page("管理 · "+key));
            String current=menu.administratorValues().get(field.key);
            if(current==null)continue;
            if(field==AdministratorOptions.COOLING&&current.equals("false")){
                page.action(()->"冷却时长 · 已在配置文件关闭",()->field.tip,()->false,()->{});
            }else page.number(field.key,field.label,field.tip,current,field.value(AddonConfigFile.DEFAULTS),field.min,field.max,field.integer,false);
        }
        pages.get("瑞城").action(this::resetLabel,()->"连续确认两次会重置瑞城。",()->{
            var state=ClientCitadel.status(menu);return state!=null&&state.resettable();
        },()->{
            var state=ClientCitadel.status(menu);
            if(state!=null&&state.resettable())AddonNetwork.send(new CitadelAdmin.Reset(menu.containerId,state.session(),state.revision(),
                reset.click(state.session(),state.revision())));
        });
    }
    private String resetLabel(){
        var state=ClientCitadel.status(menu);
        if(state==null)return "重置瑞城";
        if(reset.armed(state.session(),state.revision()))return "确认重置瑞城";
        return state.resettable()?"重置瑞城":"重置瑞城 · "+state.percent()+"%";
    }
    private void save(Map<String,String> changes,Consumer<String> reply){
        if(ConsoleAppearance.localOnly(changes,reply))return;
        if(pending!=null){reply.accept("正在等待服务器");return;}
        var local=new LinkedHashMap<String,String>();
        var server=new LinkedHashMap<String,String>();
        changes.forEach((key,value)->{
            if(key.startsWith("addon.")||ConsoleAppearance.isSetting(key))local.put(key,value);
            else server.put(key,value);
        });
        Consumer<String> finish=error->{
            if(error.isEmpty()&&!local.isEmpty())try{
                GearPreferences.write(local);
                if(local.keySet().stream().anyMatch(key->key.startsWith("addon.")))synchronize();
            }
            catch(java.io.UncheckedIOException ex){
                cn.zzydd.ricktechnology.addon.Diagnostics.error("GEAR_LOCAL_WRITE_FAILED",ex);
                error="本机设置保存失败";
            }
            reply.accept(error);
        };
        if(server.isEmpty()){finish.accept("");return;}
        pending=finish;
        AddonNetwork.send(new GearSettings.Save(menu.containerId,++sequence,server));
    }
    void reply(GearSettings.Reply result){
        menu.administratorValues(result.values());
        if(result.request()!=0&&result.request()==sequence&&pending!=null){
            var callback=pending;pending=null;callback.accept(result.error());
        }
    }
}
