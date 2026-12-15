package cn.zzydd.ricktechnology.addon.weapon;

/** Public behavior of one server-held laser; no timing or render-thread proxy. */
public final class WeaponPressureTest {
    public static void main(String[] args){
        defaultBehavior();
        configurableLimits();
        configurationChanges();
        decayAcrossConfigurationChanges();
        partialLayerDecay();
        System.out.println("PASS weapon pressure: default 20/6, configurable 1..1200 hits and 0..100 stages, disabled pressure, no banked overflow, immediate hot-reload cap, no free stages, requirement-change partial reset, exact twenty-tick decay preserving remainders and final fractional-layer expiry");
    }

    private static void defaultBehavior(){
        var pressure=new WeaponPressure();
        for(int tick=0;tick<10000;tick++)pressure.tick(false);
        assert pressure.stage()==0:"Shooting empty space cannot preheat";
        for(int hit=0;hit<10;hit++)pressure.tick(true);
        assert pressure.stage()==0:"Ten effective hits are below one stage";
        for(int tick=0;tick<19;tick++)pressure.tick(false);
        for(int hit=0;hit<9;hit++)pressure.tick(true);
        assert pressure.stage()==0;
        pressure.tick(true);assert pressure.stage()==1:"Exactly twenty effective hits accumulate across targets and short gaps";
        for(int hit=0;hit<100;hit++)pressure.tick(true);
        assert pressure.stage()==6:"Six twenty-hit stages are the cap";
        for(int tick=0;tick<500;tick++)pressure.tick(true);
        assert pressure.stage()==6;
        for(int tick=0;tick<19;tick++)pressure.tick(false);
        assert pressure.stage()==6:"Nineteen ticks without a hit do not decay yet";
        pressure.tick(false);assert pressure.stage()==5:"Exactly twenty missed ticks remove one stage";
        for(int tick=0;tick<19;tick++)pressure.tick(true);
        assert pressure.stage()==5:"Overflow hits at cap cannot bank an instant recovered stage";
        pressure.tick(true);assert pressure.stage()==6;
        for(int tick=0;tick<119;tick++)pressure.tick(false);
        assert pressure.stage()==1:"Each separate twenty-tick empty interval loses one stage";
        pressure.tick(false);
        assert pressure.stage()==0;
        var restarted=new WeaponPressure();assert restarted.stage()==0:"A new hold session starts unpressurized";
        for(int hit=0;hit<19;hit++)restarted.tick(true);
        for(int tick=0;tick<20;tick++)restarted.tick(false);
        for(int hit=0;hit<19;hit++)restarted.tick(true);
        assert restarted.stage()==0:"Twenty missed ticks also discard partial progress at stage zero";
        restarted.tick(true);assert restarted.stage()==1;
        for(int hit=0;hit<19;hit++)restarted.tick(true);
        for(int tick=0;tick<20;tick++)restarted.tick(false);
        assert restarted.stage()==0;
        restarted.tick(true);assert restarted.stage()==1:"Decay preserves partial progress after removing a complete stage";
        var intermittent=new WeaponPressure();
        for(int hit=0;hit<19;hit++){intermittent.tick(true);for(int tick=0;tick<19;tick++)intermittent.tick(false);}
        assert intermittent.stage()==0:"Elapsed seconds alone cannot add a stage";
        intermittent.tick(true);assert intermittent.stage()==1:"Every effective hit resets the consecutive-miss timer";
    }

    private static void configurableLimits(){
        var disabled=new WeaponPressure();
        disabled.configure(1,0);
        hits(disabled,10000);
        assert disabled.stage()==0:"A zero maximum disables pressure completely";
        disabled.configure(20,1);
        hits(disabled,19);
        assert disabled.stage()==0:"Hits while disabled cannot be banked";
        disabled.tick(true);
        assert disabled.stage()==1;

        var one=new WeaponPressure();
        one.configure(1,1);
        one.tick(true);
        assert one.stage()==1:"One hit can earn one stage when configured";
        hits(one,1000);
        misses(one,20);
        assert one.stage()==0:"The one-stage maximum still decays after twenty missed ticks";
        one.tick(true);
        assert one.stage()==1;

        var hundred=new WeaponPressure();
        hundred.configure(1200,100);
        hits(hundred,1199);
        assert hundred.stage()==0:"The maximum hit requirement must not round down";
        hundred.tick(true);
        assert hundred.stage()==1;
        hits(hundred,118800);
        assert hundred.stage()==100:"All one hundred server stages can be earned";
        hits(hundred,10000);
        misses(hundred,20);
        assert hundred.stage()==99;
        hits(hundred,1199);
        assert hundred.stage()==99:"Overflow at stage one hundred cannot fund recovery";
        hundred.tick(true);
        assert hundred.stage()==100;
    }

    private static void configurationChanges(){
        var pressure=new WeaponPressure();
        hits(pressure,95);
        assert pressure.stage()==4;
        pressure.configure(20,2);
        assert pressure.stage()==2:"Lowering the cap clamps before the next hit or resource charge";
        pressure.configure(20,10);
        assert pressure.stage()==2:"Raising the cap grants no stages";
        hits(pressure,19);
        assert pressure.stage()==2:"Clamping to the maximum also discards partial progress";
        pressure.tick(true);
        assert pressure.stage()==3;
        pressure.configure(20,0);
        assert pressure.stage()==0:"Disabling pressure takes effect immediately";
        hits(pressure,1000);
        pressure.configure(20,100);
        hits(pressure,19);
        assert pressure.stage()==0:"Reenabling pressure cannot reuse a disabled hold's hits";
        pressure.tick(true);
        assert pressure.stage()==1;

        var lowerRequirement=new WeaponPressure();
        hits(lowerRequirement,39);
        lowerRequirement.configure(2,6);
        assert lowerRequirement.stage()==1:"Lowering the hit requirement never grants a stage";
        lowerRequirement.tick(true);
        assert lowerRequirement.stage()==1:"Old partial progress is discarded when the requirement changes";
        lowerRequirement.tick(true);
        assert lowerRequirement.stage()==2;
        lowerRequirement.tick(true);
        lowerRequirement.configure(4,6);
        hits(lowerRequirement,3);
        assert lowerRequirement.stage()==2:"Raising the hit requirement also starts fresh partial progress";
        lowerRequirement.tick(true);
        assert lowerRequirement.stage()==3;

        var repeatedSnapshot=new WeaponPressure();
        for(int tick=0;tick<19;tick++){
            repeatedSnapshot.configure(20,6);
            repeatedSnapshot.tick(true);
        }
        assert repeatedSnapshot.stage()==0;
        repeatedSnapshot.configure(20,100);
        repeatedSnapshot.tick(true);
        assert repeatedSnapshot.stage()==1:"Unchanged requirements and a higher cap preserve earned partial progress";

        var oldCap=new WeaponPressure();
        oldCap.configure(3,1);
        hits(oldCap,100);
        oldCap.configure(3,2);
        hits(oldCap,2);
        assert oldCap.stage()==1:"Raising the cap cannot consume hits made at the old cap";
        oldCap.tick(true);
        assert oldCap.stage()==2;
    }

    private static void decayAcrossConfigurationChanges(){
        var pressure=new WeaponPressure();
        pressure.configure(1,100);
        hits(pressure,100);
        for(int tick=0;tick<19;tick++){
            pressure.configure(1,100);
            pressure.tick(false);
        }
        assert pressure.stage()==100;
        pressure.configure(1200,100);
        pressure.tick(false);
        assert pressure.stage()==99:"Repeated synchronization and requirement changes preserve the miss timer";
        hits(pressure,1199);
        misses(pressure,19);
        assert pressure.stage()==99;
        pressure.tick(false);
        assert pressure.stage()==98:"Twenty misses decay one complete stage and preserve partial progress";
        pressure.tick(true);
        assert pressure.stage()==99:"The retained 1199-hit remainder needs only one new effective hit";
        misses(pressure,1980);
        assert pressure.stage()==0:"Long idle periods remain bounded at zero with a high configured maximum";
    }

    private static void partialLayerDecay(){
        var thirty=new WeaponPressure();
        hits(thirty,30);misses(thirty,19);
        assert thirty.stage()==1;
        thirty.tick(false);
        assert thirty.stage()==0&&!thirty.empty():"Thirty hits decay to ten; a partial layer adds no damage stage";
        misses(thirty,19);
        assert !thirty.empty():"The ten-hit remainder gets a separate full second";
        thirty.tick(false);
        assert thirty.empty():"The second second clears the last ten hits";

        var seventy=new WeaponPressure();
        hits(seventy,70);
        for(int expected=2;expected>=0;expected--){
            misses(seventy,20);
            assert seventy.stage()==expected&&!seventy.empty():"Each empty second removes twenty hits without the ten-hit remainder";
        }
        hits(seventy,9);assert seventy.stage()==0;
        seventy.tick(true);assert seventy.stage()==1:"The preserved ten-hit remainder can still finish one complete layer";
        misses(seventy,20);assert seventy.empty():"An exact full layer leaves no fractional residue";
    }

    private static void hits(WeaponPressure pressure,int count){
        for(int i=0;i<count;i++)pressure.tick(true);
    }

    private static void misses(WeaponPressure pressure,int count){
        for(int i=0;i<count;i++)pressure.tick(false);
    }
}
