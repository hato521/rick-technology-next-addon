package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import java.lang.invoke.LambdaMetafactory;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.MethodHandle;
import org.joml.Matrix4f;

/** Punchy 3.2b and vanilla both submit the native gun item model in their own hand passes. */
@Mod.EventBusSubscriber(modid=RickTechnologyAddon.ID,bus=Mod.EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
public final class GunSpinPunchy {
    private static MethodHandle inspectOwner,inspectArm;
    private static boolean available;
    private static boolean inspectionAvailable;
    private static boolean present;
    private GunSpinPunchy(){}

    @SubscribeEvent public static void setup(FMLClientSetupEvent event){
        event.enqueueWork(()->{
            var entry=ModList.get().getModContainerById("punchy");
            if(entry.isEmpty()){available=true;inspectionAvailable=true;return;}
            present=true;
            String version=entry.get().getModInfo().getVersion().toString();
            available="3.2b".equals(version);
            Diagnostics.info("GUN_SPIN_PUNCHY","version",version,"enabled",available,"hands","punchy");
            if(available){
                registerHands();
                available=inspectionAvailable;
            }
        });
    }
    private static void registerHands(){
        try{
            Class<?> api=Class.forName("punchy.api.PunchyApi");
            Class<?> condition=Class.forName("punchy.api.PunchyApi$HandCondition");
            var signature=MethodType.methodType(boolean.class,Object.class,boolean.class);
            var lookup=MethodHandles.lookup();
            var target=lookup.findStatic(GunSpinPunchy.class,"claimsHand",signature);
            Object callback=LambdaMetafactory.metafactory(lookup,"leave",MethodType.methodType(condition),
                    signature,target,signature).getTarget().invoke();
            inspectOwner=lookup.findStatic(api,"handOwner",MethodType.methodType(String.class,boolean.class));
            inspectArm=lookup.findStatic(api,"armMatrix",MethodType.methodType(boolean.class,boolean.class,Matrix4f.class));
            api.getMethod("leaveHandsToMinecraft",String.class,condition).invoke(null,RickTechnologyAddon.ID,callback);
            inspectionAvailable=true;
        }catch(Throwable ex){
            if(ex instanceof Error fatal && !(fatal instanceof LinkageError))throw fatal;
            Diagnostics.warn("GUN_INSPECT_PUNCHY_UNAVAILABLE",ex);
        }
    }
    static boolean available(){return available;}
    static boolean inspectionAvailable(){return inspectionAvailable;}
    static boolean ownsMainHand(){
        if(inspectOwner==null)return false;
        try{return "punchy".equals((String)inspectOwner.invokeExact(true));}
        catch(Throwable ex){Diagnostics.warn("GUN_INSPECT_OWNER_QUERY",ex);return false;}
    }
    static boolean readArm(boolean right,Matrix4f result){
        if(inspectArm==null)return false;
        try{return (boolean)inspectArm.invokeExact(!right,result);}
        catch(Throwable ex){Diagnostics.warn("GUN_INSPECT_ARM_QUERY",ex);return false;}
    }
    static boolean present(){return present;}
    public static boolean claimsHand(Object player,boolean mainHand){
        return GunInspection.claimsHand(player,mainHand)||GunSpin.claimsHand(player,mainHand);
    }
}
