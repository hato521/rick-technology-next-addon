package cn.zzydd.ricktechnology.addon.weapon;

/** Server-only hit counter owned by one held laser. WeaponService combines all real hurt results
 * into one boolean and calls once per tick, so piercing two targets cannot double the progress.
 * WeaponService synchronizes the tick's policy before calculating cost and damage.
 */
public final class WeaponPressure {
    /** Defaults retained for a new held session until its first policy synchronization. */
    public static final int HITS_PER_STAGE=20, MAX_STAGE=6, DECAY_TICKS=20;
    private int hitsPerStage=HITS_PER_STAGE, maxStage=MAX_STAGE;
    private int stage, progress, missed;
    public int stage(){return stage;}
    public boolean empty(){return stage==0&&progress==0;}

    /** Apply the immutable policy snapshot used for this tick without advancing its clock.
     * A changed hit requirement starts fresh partial progress; earned stages remain until
     * capped or decayed. Raising the cap never awards stages or releases stored excess hits.
     */
    public void configure(int hitsPerStage,int maxStage){
        int nextHits=Math.max(1,Math.min(1200,hitsPerStage));
        int nextMax=Math.max(0,Math.min(100,maxStage));
        if(this.hitsPerStage!=nextHits)progress=0;
        this.hitsPerStage=nextHits;
        this.maxStage=nextMax;
        stage=Math.min(stage,nextMax);
        if(stage==nextMax)progress=0;
    }

    public void tick(boolean effective){
        if(effective){
            missed=0;
            if(stage<maxStage&&++progress>=hitsPerStage){stage++;progress=0;}
        } else if(++missed>=DECAY_TICKS){
            missed=0;
            // Remove one complete layer of hits without discarding the unfinished layer.
            // A remaining fraction expires only after its own twenty-tick empty interval.
            if(stage>0)stage--;else progress=0;
        }
    }
}
