package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.api.GunMounts;
import cn.zzydd.ricktechnology.addon.weapon.MuzzleAim;
import org.joml.*;

/** Shared geometry for WeaponPresentation and its non-GL anchor regression.
 * The gun front and palm are authored in the base's GunMounts. MuzzleAim still owns the world ray.
 */
final class WeaponPoseGeometry {
    private static final float RAD=(float)(java.lang.Math.PI/180);
    private WeaponPoseGeometry(){}
    static Vector3f muzzle(GunMounts mounts){
        var p=mounts.muzzle();return new Vector3f(p.x(),p.y(),p.z());
    }
    static float scale(boolean yellow){return yellow?.20f:.27f;}
    static float rigScale(boolean yellow){return scale(yellow)*(yellow?2.17f:1.39f)/(.515625f);}
    static Matrix4f rig(boolean yellow,boolean right,RhinoAnimation.Pose root){
        int side=right?1:-1;float size=rigScale(yellow);
        var position=root.position();
        return new Matrix4f().translation((float)(side*MuzzleAim.RIGHT),(float)-MuzzleAim.DOWN,(float)-MuzzleAim.FORWARD)
            .translate(0,-1.21339f/16*size,8.25f/16*size)
            .translate((float)(-position.x()*side/16*size),(float)(position.y()/16*size),(float)(position.z()/16*size))
            .rotate(rotation(root.rotation(),right)).scale(size);
    }
    static Matrix4f model(GunMounts mounts,boolean yellow,boolean right,RhinoAnimation.Pose root){
        // The shell moves to the existing presentation origin. Changing models never moves the world ray.
        Vector3f muzzle=muzzle(mounts).sub(.5f,.5f,.5f);
        return rig(yellow,right,root).translate(0,1.21339f/16,-8.25f/16)
            .rotateY(-90*RAD).scale(scale(yellow)/rigScale(yellow)).translate(muzzle.negate());
    }
    /** Player arms only: their palms meet the private OBJ grip, with forearms extending down/back.
     * WeaponPresentation applies this after the unchanged beta3 rig, so draw/recoil and the gun's
     * muzzle registration stay shared. The support hand cups the firing hand, not the barrel.
     * Local arm cubes are native PlayerModel skin geometry, neutralized by renderNeutralArm.
     */
    static Matrix4f pistolArm(GunMounts mounts,boolean yellow,boolean right,boolean primary,boolean slim){
        float size=rigScale(yellow);int side=right?1:-1;
        var grip=mounts.grip();
        Vector3f palm=new Vector3f(grip.x(),grip.y(),grip.z()).sub(muzzle(mounts));
        palm.rotateY(-90*RAD).mul(scale(yellow)/size).add(0,1.21339f/16,-8.25f/16);
        // 斜握时宽臂袖角高出掌心约 0.15 格。按机匣顶面和斜边调掌高，保留原臂长、角度及枪架。
        // 经典绿枪只有持枪手越界，黄枪较窄，两手均需避让。其他挂点沿用原握姿。
        float height=primary?.01f:-.035f;
        if(primary&&GunMounts.GREEN.equals(mounts))height=-.03f;
        if(GunMounts.YELLOW.equals(mounts))height=primary?-.055f:-.057f;
        palm.add(side*(primary?.028f:-.05f)/size,height/size,(primary?.015f:.025f)/size);
        Vector3f direction=new Vector3f(side*(primary?-.18f:.28f),.28f,-.26f).normalize();
        boolean armRight=primary==right;
        float palmX=(armRight?-1:1)*(slim?.5f:1)/16;
        return new Matrix4f().translation(palm).rotate(new Quaternionf().rotationTo(new Vector3f(0,1,0),direction))
            .scale(.63f/size).translate(-palmX,-.5f,0);
    }
    static Quaternionf rotation(RhinoAnimation.Vector value,boolean right){
        int side=right?1:-1;
        // Bedrock Y inversion followed by the renderer's 180-degree Z conversion.
        return new Quaternionf().rotationZYX((float)value.z()*side*RAD,(float)-value.y()*side*RAD,(float)-value.x()*RAD);
    }
    static double projectionRatio(double handFov,double worldFov){
        if(!Double.isFinite(handFov)||!Double.isFinite(worldFov)||handFov<=0||worldFov<=0||handFov>=179||worldFov>=179)return 1;
        return java.lang.Math.tan(java.lang.Math.toRadians(handFov/2))/java.lang.Math.tan(java.lang.Math.toRadians(worldFov/2));
    }
    static Matrix4f project(Matrix4f model,boolean right,double ratio){
        // Keep the held model's apparent size, moving its muzzle into the world ray's projection.
        return new Matrix4f().translation((float)((right?1:-1)*MuzzleAim.RIGHT*(ratio-1)),
            (float)(-MuzzleAim.DOWN*(ratio-1)),0).mul(model);
    }
    static Matrix4f blend(Matrix4f from,Matrix4f to,float weight){
        Vector3f position=from.getTranslation(new Vector3f()).lerp(to.getTranslation(new Vector3f()),weight);
        Vector3f scale=from.getScale(new Vector3f()).lerp(to.getScale(new Vector3f()),weight);
        Quaternionf rotation=from.getUnnormalizedRotation(new Quaternionf()).normalize()
            .slerp(to.getUnnormalizedRotation(new Quaternionf()).normalize(),weight);
        return new Matrix4f().translationRotateScale(position,rotation,scale);
    }
}
