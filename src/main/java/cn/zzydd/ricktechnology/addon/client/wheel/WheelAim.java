package cn.zzydd.ricktechnology.addon.client.wheel;

/** Relative mouse deltas from MouseHandler, before GUI scaling or camera sensitivity.
 * Keeping the virtual cursor close to the center makes a reversal as quick as initial aim. */
final class WheelAim {
    private static final double ENTER=6, RELEASE=3, LIMIT=18;
    private double x,y;
    private boolean pointing;

    void reset(){
        x=y=0;
        pointing=false;
    }

    void move(double dx,double dy){
        if(!Double.isFinite(dx) || !Double.isFinite(dy))return;
        x+=dx;
        y+=dy;
        double length=Math.hypot(x,y);
        if(length>LIMIT){
            x*=LIMIT/length;
            y*=LIMIT/length;
        }
        // Hysteresis avoids dropping the choice for a tiny rebound after the initial flick.
        pointing=pointing?length>RELEASE:length>=ENTER;
    }

    int selected(int count){
        return pointing?sector(x,y,count):-1;
    }

    static int sector(double x,double y,int count){
        return count<=0?-1:Math.floorMod((int)Math.floor(Math.atan2(x,-y)*count/(Math.PI*2)+.5),count);
    }
}
