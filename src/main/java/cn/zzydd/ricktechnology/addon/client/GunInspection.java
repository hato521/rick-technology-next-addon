package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.api.GunClientModels;
import cn.zzydd.mcmod.rick_technology.client.api.GunModelDefinition;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.server.RefundService;
import cn.zzydd.ricktechnology.addon.upgrade.ModuleStore;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemDisplayContext;
import java.util.UUID;
import org.joml.Matrix4f;

/** A manual cosmetic action lives on the local player. No item-use gesture or network message is sent. */
public final class GunInspection {
    private static LocalPlayer owner;
    private static ClientLevel level;
    private static ItemStack original;
    private static GunModelDefinition definition;
    private static float holdEnd,hostReturn,end;
    private static UUID identity;
    private static int slot,requested;
    private static float firstDraw;
    private static float passAge=Float.NaN;
    private static boolean drawing, handBack, punchyReturn;
    private static LocalPlayer passPlayer,idlePlayer;
    private static GunModelDefinition idleDefinition;
    private static int idleTick,idleSlot;
    private static boolean idleRight;
    private static final Matrix4f idleGun=new Matrix4f();
    private static final Matrix4f punchyGun=new Matrix4f();
    private static final Matrix4f[] punchyArms={new Matrix4f(),new Matrix4f()};
    private static final boolean[] hostArms=new boolean[2];
    private static final Matrix4f[] lastArms={new Matrix4f(),new Matrix4f()};
    private static final Matrix4f lastGun=new Matrix4f();
    private static final boolean[] armSeen=new boolean[2];
    private static boolean gunSeen;
    private GunInspection(){}

    private static UUID id(ItemStack stack){
        var tag=stack.getTag();
        return tag!=null && tag.hasUUID(RefundService.GUN_ID)?tag.getUUID(RefundService.GUN_ID):null;
    }
    private static boolean matches(ItemStack stack){
        return original!=null && stack.getItem()==original.getItem()
                && (stack==original||identity!=null&&identity.equals(id(stack)))
                && definition==GunClientModels.resolve(stack);
    }
    static void start(){
        Minecraft mc=Minecraft.getInstance();
        if(owner!=null||!GunSpinPunchy.inspectionAvailable()||!GunSpin.visible(mc))return;
        LocalPlayer player=mc.player;
        ItemStack gun=player.getMainHandItem();
        if(!ModuleStore.supported(gun))return;
        var model=GunClientModels.resolve(gun);
        float hold=GunInspectionPose.holdTicks(model.inspection());
        if(hold<=0)return;
        GunSpin.interrupt();
        // Query the outgoing renderer before our leave-hands callback can claim those hands.
        boolean right=player.getMainArm()==HumanoidArm.RIGHT;
        boolean punchy=GunSpinPunchy.ownsMainHand();
        boolean weapon=WeaponPresentation.projectileMode(gun);
        // Punchy matrices already include this shell's display transform. Never reuse them for a
        // different selection, model or resource bake, even if the item ID and UUID are unchanged.
        punchyReturn=punchy&&idlePlayer==player&&idleDefinition==model&&idleSlot==player.getInventory().selected
                &&idleRight==right&&player.tickCount-idleTick<=3;
        if(punchyReturn)punchyGun.set(idleGun).translate(.5f,.5f,.5f);
        // The item snapshot includes Punchy's pack offsets, physics, display context and grip.
        // The inspection keeps drawing it until the settled handoff, independently of either arm.
        handBack=!punchyReturn&&weapon;
        hostArms[right?1:0]=punchyReturn?snapshotArm(player,right):weapon;
        hostArms[right?0:1]=player.getOffhandItem().isEmpty()&&(punchyReturn?snapshotArm(player,!right):weapon);
        gunSeen=false;armSeen[0]=armSeen[1]=false;
        owner=player; level=mc.level; original=gun; identity=id(gun);definition=model;
        holdEnd=hold;hostReturn=holdEnd+3;end=holdEnd+GunInspectionPose.RETURN_TICKS;
        slot=player.getInventory().selected; requested=player.tickCount; firstDraw=Float.NaN;
        Diagnostics.debug("GUN_INSPECT_START","slot",slot,"gun",gun.getItem(),"model",model.id(),
                "custom",model.inspection()!=null,"ticks",end,"punchyReturn",punchyReturn);
    }
    private static boolean snapshotArm(LocalPlayer player,boolean right){
        var arm=punchyArms[right?1:0];
        if(!GunSpinPunchy.readArm(right,arm))return false;
        float center=(right?-1:1)*("slim".equals(player.getModelName())?.5f:1f)/16;
        arm.rotateZ((float)Math.PI).translate(-center,0,0);
        return true;
    }
    static void cancel(){
        owner=null;level=null;original=null;identity=null;definition=null;
        drawing=false;handBack=false;punchyReturn=false;passAge=Float.NaN;
    }
    static void tick(){
        var mc=Minecraft.getInstance();
        if(idlePlayer!=mc.player){idlePlayer=null;idleDefinition=null;}
        if(owner==null)return;
        if(mc.player!=owner||level!=mc.level||!GunSpin.visible(mc)||slot!=owner.getInventory().selected
                ||!matches(owner.getMainHandItem())){cancel();return;}
        if(Float.isNaN(firstDraw)?owner.tickCount-requested>20:owner.tickCount-firstDraw>=end)cancel();
    }
    /** During inspection our clip animates the player's own arm(s). Punchy keeps any occupied off hand. */
    public static boolean claimsHand(Object player, boolean mainHand){
        if(owner==null||player!=owner||(!mainHand&&!owner.getOffhandItem().isEmpty())||!matches(owner.getMainHandItem()))return false;
        float age=owner.tickCount+Minecraft.getInstance().getFrameTime()-firstDraw;
        return !handBack||!gunSeen||!(age>=hostReturn);
    }
    static boolean handBack(){return handBack;}
    static boolean punchyReturn(){return punchyReturn;}
    /** The inverse of the caller's pose puts the captured view-space shape back in this hand pass.
     * Both endpoints render the original gun with the same model context conversion. */
    static Matrix4f towardPunchy(Matrix4f local,PoseStack pass,int arm,float age){
        if(!punchyReturn||arm>=0&&!hostArms[arm])return local;
        float t=GunInspectionPose.smooth((age-holdEnd)/GunInspectionPose.RETURN_TICKS);
        if(definition.inspection()!=null&&age<5)t=1-GunInspectionPose.smooth(age/5);
        if(t<=0)return local;
        var dest=new Matrix4f(pass.last().pose()).invert().mul(arm<0?punchyGun:punchyArms[arm]);
        return WeaponPoseGeometry.blend(local,dest,t);
    }
    static float armWeight(boolean right,float age,float weight){
        if(punchyReturn)return hostArms[right?1:0]?weight:weight*(1-GunInspectionPose.smooth((age-holdEnd)/GunInspectionPose.RETURN_TICKS));
        if(!handBack||hostArms[right?1:0])return weight;
        // A missing host arm (e.g. Punchy's hidden empty offhand) withdraws inside the phase envelope.
        return weight*(1-GunInspectionPose.smooth((age-holdEnd)/3));
    }
    static void rememberArm(boolean right,Matrix4f matrix){
        if(!handBack)return;
        int i=right?1:0;lastArms[i].set(matrix);armSeen[i]=true;
    }
    public static float beginPass(LocalPlayer player,float partial){
        float prev=passAge;
        passPlayer=player;
        passAge=owner==player?player.tickCount+partial-firstDraw:Float.NaN;
        return prev;
    }
    public static void endPass(float previous){passAge=previous;passPlayer=null;}

    private static float tailWeight(float age){
        return 1-GunInspectionPose.smooth((age-hostReturn)/(end-hostReturn));
    }
    private static boolean returning(float age){
        return owner!=null&&handBack&&gunSeen&&age>=hostReturn&&age<end&&matches(owner.getMainHandItem());
    }
    /** Both owners reach the same final BEWLR matrix. This includes the host's display context,
     * hand animation and user tuning; a cached pre-inspection idle position can become stale. */
    public static void itemMatrix(ItemStack stack,ItemDisplayContext context,PoseStack pose){
        if(owner==null&&passPlayer!=null&&GunSpinPunchy.present()&&ModuleStore.supported(stack)){
            boolean right=passPlayer.getMainArm()==HumanoidArm.RIGHT;
            if(context==(right?ItemDisplayContext.THIRD_PERSON_RIGHT_HAND:ItemDisplayContext.THIRD_PERSON_LEFT_HAND)
                    &&stack.getItem()==passPlayer.getMainHandItem().getItem()){
                idleGun.set(pose.last().pose());
                idlePlayer=passPlayer;idleRight=right;idleDefinition=GunClientModels.resolve(stack);
                idleSlot=passPlayer.getInventory().selected;idleTick=passPlayer.tickCount;
            }
            return;
        }
        if(!handBack||owner==null||!matches(stack))return;
        if(drawing&&context==ItemDisplayContext.NONE){
            lastGun.set(pose.last().pose());gunSeen=true;return;
        }
        if(!returning(passAge))return;
        boolean right=owner.getMainArm()==HumanoidArm.RIGHT;
        if(context!=ItemDisplayContext.NONE && !(right?
            context==ItemDisplayContext.FIRST_PERSON_RIGHT_HAND||context==ItemDisplayContext.THIRD_PERSON_RIGHT_HAND:
            context==ItemDisplayContext.FIRST_PERSON_LEFT_HAND||context==ItemDisplayContext.THIRD_PERSON_LEFT_HAND))return;
        blendIntoPass(pose,lastGun,tailWeight(passAge));
    }
    static void weaponArm(boolean main,boolean armRight,PoseStack pose){
        if(!main||!returning(passAge)||!armSeen[armRight?1:0])return;
        blendIntoPass(pose,lastArms[armRight?1:0],tailWeight(passAge));
    }
    private static void blendIntoPass(PoseStack pose,Matrix4f inspection,float influence){
        var current=pose.last().pose();
        var blended=WeaponPoseGeometry.blend(current,inspection,influence);
        WeaponPresentation.apply(pose,new Matrix4f(current).invert().mul(blended));
    }
    public static boolean render(AbstractClientPlayer player,InteractionHand hand,ItemStack gun,float equip,float swing,float partial,
                                 PoseStack pose,MultiBufferSource buffers,int light){
        if(owner==null||player!=owner||hand!=InteractionHand.MAIN_HAND||!matches(gun))return false;
        tick();
        if(owner==null)return false;
        float now=owner.tickCount+partial;
        if(Float.isNaN(firstDraw)){
            firstDraw=now;
            Diagnostics.debug("GUN_INSPECT_DRAW","slot",slot,"side",owner.getMainArm(),"gun",gun.getItem(),"model",definition.id());
        }
        float age=Math.max(0,now-firstDraw);
        if(age>=end){cancel();return false;}
        if(returning(age))return false;
        boolean right=player.getMainArm()==HumanoidArm.RIGHT;
        boolean yellow=((PortalGunItem)gun.getItem()).tier()==PortalGunTier.EVIL_MORTY;
        drawing=true;
        try{GunInspectionPose.render(player,gun,definition,right,yellow,equip,swing,age,pose,buffers,light);}
        finally{drawing=false;}
        return true;
    }
}
