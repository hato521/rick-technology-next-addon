package cn.zzydd.ricktechnology.addon.weapon;

/** One clock for an unchanged pair, including button-up time. The physical guns
 * keep their own normal NEXT deadlines, even on the day of the event. */
final class DualCadence {
    private long due;
    private int remainder=6;
    private boolean preferOffhand;

    boolean waiting(long now){return now<due;}
    boolean offhand(boolean mainAvailable,boolean offAvailable){
        return offAvailable&&(!mainAvailable||preferOffhand);
    }

    void accepted(long now,int singleInterval,boolean offhand,boolean bothAvailable){
        preferOffhand=!offhand;
        if(!bothAvailable){
            remainder=6;
            due=now+singleInterval;
            return;
        }
        // 1.4x speed = 5/7 of an interval. Carry the fraction instead of rounding each shot.
        int units=5*singleInterval+remainder;
        remainder=units%7;
        due=now+units/7;
    }
}
