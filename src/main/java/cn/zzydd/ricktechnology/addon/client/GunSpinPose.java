package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.api.GunMounts;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.player.PlayerModelPart;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** A single side-on wheel followed by a closed catch. The arm travels with the grip only:
 * the firearm turns relative to it, and the camera/player do not turn with the item. */
final class GunSpinPose {
    static final float END=12;
    private static final float RAD=(float)Math.PI/180;
    private GunSpinPose(){}

    private static float ramp(float age,float from,float to){
        float t=Math.max(0,Math.min(1,(age-from)/(to-from)));
        return t*t*(3-2*t);
    }
    static float lift(float age){
        return ramp(age,0,3.3f)*(1-ramp(age,8.5f,END));
    }
    private static Vector3f grip(PoseStack pose,boolean yellow){
        var g=GunMounts.of(yellow).grip();
        return pose.last().pose().transformPosition(new Vector3f(g.x(),g.y(),g.z()));
    }
    static void offset(PoseStack host,boolean right,boolean yellow,Vector3f out){
        Vector3f p=grip(host,yellow);
        int side=right?1:-1;
        // The native handle can begin beyond the bottom of the frame. Extend the wrist forward
        // and lift it on its own side, leaving room for the shell to pass below and above it.
        setOffset(p,side,out);
    }
    private static void setOffset(Vector3f palm,int side,Vector3f out){
        out.set(side*Math.max(.37f,Math.min(.43f,side*palm.x-.025f)),-.22f,-.91f).sub(palm);
    }
    static void apply(PoseStack pose,LocalPlayer player,boolean right,boolean yellow,float age,Vector3f delta,
                      MultiBufferSource buffers,int light,Matrix4f hostGun,Matrix4f hostArm){
        if((age<=0&&hostGun==null)||age>=END)return;
        int side=right?1:-1;
        float travel=lift(age);
        Vector3f nativePalm=grip(pose,yellow);
        Vector3f palm=new Vector3f(nativePalm);
        setOffset(palm,side,delta);
        palm.fma(travel,delta);
        // Film excerpt: draw out the side profile first, accelerate over the top, reverse the
        // small overshoot on the catch. The wheel is read in the camera plane on either side.
        float angle=360*ramp(age,2.5f,8.0f)+4.5f*(ramp(age,7,8.2f)-ramp(age,8.2f,9.4f));
        Matrix4f matrix=pose.last().pose();
        Quaternionf turn=new Quaternionf().rotateZ(side*angle*RAD)
            .rotateY(side*46*travel*RAD).rotateZ(side*7*travel*RAD);
        Matrix4f viewChange=new Matrix4f().translation(palm).rotate(turn)
            .translate(-nativePalm.x,-nativePalm.y,-nativePalm.z);
        matrix.mulLocal(viewChange);
        pose.last().normal().mulLocal(new Matrix3f().rotation(turn));

        // The wheel itself is identical on both clients. Ease only the short edges into the pack's grip.
        float edge=hostGun==null?0:1-ramp(age,0,2)*(1-ramp(age,10,END));
        if(edge>0){
            matrix.set(WeaponPoseGeometry.blend(matrix,hostGun,edge));
            pose.last().normal().set(new Matrix3f(matrix).invert().transpose());
        }
        if(!player.isInvisible()){
            // The normal held-item path has no arm. The player's own sleeve crosses the near
            // screen edge continuously with the lifted grip, then exits along the same arc.
            drawPalm(player,right,palm,buffers,light,hostArm,edge);
        }
    }
    private static void drawPalm(LocalPlayer player,boolean right,Vector3f palm,MultiBufferSource buffers,int light,Matrix4f hostArm,float edge){
        var dispatcher=Minecraft.getInstance().getEntityRenderDispatcher();
        if(!(dispatcher.getRenderer(player) instanceof PlayerRenderer renderer))return;
        int side=right?1:-1;
        float palmX=-side*("slim".equals(player.getModelName())?.5f:1f)/16;
        // The sleeve's proximal edge must continue outside the camera. Keep the palm keyed
        // on the grip; only its length down to the offscreen shoulder follows the lift.
        float shoulderZ=Math.min(-.22f,palm.z+.35f);
        var reach=new Vector3f(-side*.24f,palm.y+1.35f*Math.abs(shoulderZ)+.12f,palm.z-shoulderZ);
        float armLength=reach.length();
        reach.div(armLength);
        var arm=new PoseStack();
        var matrix=new Matrix4f().translation(palm).translate(side*.012f,-.015f,.012f)
            .rotate(new Quaternionf().rotationTo(new Vector3f(0,1,0),reach))
            .scale(.55f,armLength/.625f,.55f).translate(-palmX,-.50f,0);
        if(hostArm!=null&&edge>0)matrix=WeaponPoseGeometry.blend(matrix,hostArm,edge);
        WeaponPresentation.apply(arm,matrix);
        var model=renderer.getModel();var skin=player.getSkinTextureLocation();
        WeaponPresentation.renderNeutralArm(right?model.rightArm:model.leftArm,arm,buffers.getBuffer(RenderType.entitySolid(skin)),light);
        if(player.isModelPartShown(right?PlayerModelPart.RIGHT_SLEEVE:PlayerModelPart.LEFT_SLEEVE))
            WeaponPresentation.renderNeutralArm(right?model.rightSleeve:model.leftSleeve,arm,buffers.getBuffer(RenderType.entityTranslucent(skin)),light);
    }
}

