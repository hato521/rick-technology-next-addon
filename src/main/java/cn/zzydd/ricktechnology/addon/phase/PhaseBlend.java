package cn.zzydd.ricktechnology.addon.phase;

/** Read-only visual envelope in level ticks. Authority and damage never read interpolated progress. */
public record PhaseBlend(long tick,float from,boolean active) {
    public static PhaseBlend stable(boolean inPhase){return new PhaseBlend(-1,inPhase?1:0,inPhase);}
    public float at(double time){
        if(tick<0)return active?1:0;
        float travel=(float)Math.max(0,(time-tick)/12.);
        return active?Math.min(1,from+travel):Math.max(0,from-travel);
    }
    public PhaseBlend change(long now,boolean value){return value==active?this:new PhaseBlend(now,at(now),value);}
}
