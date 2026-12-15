package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.core.FailureWindow;

/** Pure, bounded plume recipe consumed by FailureSmoke at the actual held OBJ's front vent.
 * Positions and radii are blocks in camera space, independent of native gun-model scale.
 * Staggered clouds rise and expand smoothly, then the complete plume expires at tick 20.
 */
public final class FailureSmokeShape {
    public static final int PUFFS=7;
    private static final float SIZE_SCALE=1.25f;
    public record Puff(float x,float y,float z,float size,float alpha,int frame,float roll){}
    private FailureSmokeShape(){}
    public static Puff puff(int index,double elapsed){
        if(index<0||index>=PUFFS||!Double.isFinite(elapsed)||elapsed<0||elapsed>=FailureWindow.TICKS)return null;
        double birth=index*1.35,age=elapsed-birth,lifetime=FailureWindow.TICKS-birth;
        if(age<0)return null;
        double phase=index*2.3999632297,progress=age/lifetime;
        float alpha=(float)(.85*Math.min(1,(age+.4)/1.5)*Math.pow(1-progress,1.1));
        float x=(float)(Math.sin(phase+age*.16)*(.012+age*.0018));
        float y=(float)(.012+age*.018);
        float z=(float)(Math.cos(phase+age*.13)*.012);
        // Enlarge the approved plume uniformly without changing its animation timing or lifetime.
        return new Puff(x*SIZE_SCALE,y*SIZE_SCALE,z*SIZE_SCALE,(float)(.05+.07*progress)*SIZE_SCALE,alpha,
            Math.min(11,(int)(progress*12)),(float)(phase+age*.015));
    }
}
