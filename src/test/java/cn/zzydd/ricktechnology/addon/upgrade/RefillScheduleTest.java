package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.ricktechnology.addon.config.ModuleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import java.nio.file.Files;
import java.nio.file.Path;

/** Pure scheduling/NBT checks against real Minecraft NBT and random classes; no game world. */
public final class RefillScheduleTest {
    private static final ModuleOptions OPTIONS=new ModuleOptions(10,0,2,.2,false);
    private static int checks;
    private static final class PlannedRandom extends LegacyRandomSource {
        final int delay,amount;int calls,firstBound;
        PlannedRandom(int delay,int amount){super(1);this.delay=delay;this.amount=amount;}
        @Override public int nextInt(int bound){if(calls==0)firstBound=bound;return ((calls++&1)==0?delay-1:amount)%bound;}
    }
    public static void main(String[] args)throws Exception {
        buckets();examples();boundaries();fixedSequence();moduleRates();drift();persistence();legacySnapshots();continuousSwitching();invalidPlans();
        String result="PASS refill schedule: "+checks+" assertions; proportional pending/quiet scaling, original 1320/2640/660 and quadratic 780/1560/390 cases; 1..slot-capacity module speed with unchanged period/draw/amount, exact virtual progress and non-divisible deadlines, old-rate settlement and pending/quiet save/resume; fixed-mode random sequence/deadlines, first/last-tick endpoints, zero amount, no-redraw hot switches, million no-time rescalings, compensated elapsed progress, exhaustive minimum-cycle legacy snapshots, continuous switching with repeated save/resume, versioned/legacy NBT, paused restore and immutable save snapshots, corrupt plans";
        Files.writeString(Path.of("build/test-refill-schedule.result.txt"),result+"\n");
        System.out.println(result);
    }
    private static void check(boolean valid,String message){checks++;if(!valid)throw new AssertionError(message);}
    private static void buckets(){
        int[] fluid={0,1,2,76,77,100,152,153};
        int[] expected={0,1,1,49,50,65,99,100};
        for(int i=0;i<fluid.length;i++)check(ModuleClock.percentBucket(fluid[i],153)==expected[i],"153 capacity floor bucket");
        for(int capacity:new int[]{1,50,100,150,153,1537,Integer.MAX_VALUE}){
            check(ModuleClock.percentBucket(-1,capacity)==0,"negative fluid clamps empty");
            check(ModuleClock.percentBucket(0,capacity)==0,"only empty is zero");
            check(ModuleClock.percentBucket(capacity,capacity)==100,"only full reaches 100");
            if(capacity>1){
                check(ModuleClock.percentBucket(1,capacity)>=1,"nonempty is at least one percent");
                check(ModuleClock.percentBucket(capacity-1,capacity)<100,"partial is never full");
            }
            for(int p=1;p<100;p++){
                int f=(int)((long)capacity*p/100);
                int want=f==0?0:Math.max(1,java.math.BigInteger.valueOf(f).multiply(java.math.BigInteger.valueOf(100)).divide(java.math.BigInteger.valueOf(capacity)).intValue());
                check(ModuleClock.percentBucket(f,capacity)==want,"no multiplication overflow");
            }
        }
        check(ModuleClock.percentBucket(3,0)==-1&&ModuleClock.percentBucket(3,-1)==-1,"invalid capacity is controlled fallback");
    }
    private static void close(double actual,double expected,String message){check(Math.abs(actual-expected)<=2.0e-14,message+": "+actual+" != "+expected);}
    private static RefillSchedule plan(long period,int delay,PlannedRandom random) {
        return RefillSchedule.start(0,period,OPTIONS,random==null?new PlannedRandom(delay,2):random);
    }
    private static void examples() {
        for(long nextPeriod:new long[]{6600,3900}) {
            var random=new PlannedRandom(9600,2);var plan=plan(12000,9600,random);
            check(plan.rescale(7200,nextPeriod),"period changed");
            check(plan.nextTick()==7200+nextPeriod/5,"pending remaining is 20% of new cycle");
            check(plan.cycleEnd()==7200+nextPeriod*2/5,"cycle remaining is 40% of new cycle");
            close(plan.progress(7200),.6,"60% inherited");close(plan.refillPosition(),.8,"R=80% fixed");
            check(plan.amount()==2&&random.calls==2,"rescale preserves both draws");
            plan.refilled();check(!plan.pending(),"refill enters quiet");
            check(plan.nextTick()==7200+nextPeriod*2/5,"quiet retains complete boundary");
            plan=plan(12000,9600,null);plan.refilled();plan.rescale(10800,nextPeriod);
            check(!plan.pending()&&plan.nextTick()==10800+nextPeriod/10,"90% quiet scales without another attempt");
        }
        var plan=plan(1200,600,null);plan.refilled();plan.rescale(600,12000);
        check(!plan.pending()&&plan.nextTick()==6600,"refill rising to full extends current quiet");
        close(plan.progress(600),.5,"refill does not restart the cycle");
    }
    private static void boundaries() {
        for(int delay:new int[]{1,1200}) {
            var random=new PlannedRandom(delay,0);var zero=new ModuleOptions(1,0,0,.2,false);
            var plan=RefillSchedule.start(10,1200,zero,random);
            check(plan.amount()==0&&random.calls==2,"zero still pre-draws once");
            check(plan.nextTick()==10+delay,"inclusive random endpoint");
            plan.rescale(10+delay,12000);
            check(plan.nextTick()==10+delay,"already due refill remains immediate");
            plan.refilled();plan.refilled();check(!plan.pending(),"phase change is idempotent");
            check(plan.nextTick()==plan.cycleEnd(),"zero refill goes quiet");
            if(delay==1200)check(plan.cycleEnd()==1210,"R=1 refill and end occur together");
        }
        var last=plan(120,120,null);last.refilled();
        var first=RefillSchedule.start(last.cycleEnd(),120,OPTIONS,new PlannedRandom(1,2));
        check(first.nextTick()==121,"adjacent cycles can attempt on adjacent ticks");
        var due=plan(1200,800,null);due.rescale(800,120);
        check(due.nextTick()==800,"shortening at refill boundary never delays event");
        due.refilled();due.rescale(800,12000);
        check(!due.pending()&&due.nextTick()==4800,"same-tick grow retains quiet and progress");
        var overdue=plan(1200,1200,null);overdue.rescale(1500,120);
        check(overdue.nextTick()==1500&&overdue.cycleEnd()==1500,"overdue single cycle stays due, no catch-up");
    }
    private static void moduleRates() {
        for(int rate=1;rate<=ModuleStore.SLOT_COUNT;rate++) {
            var random=new PlannedRandom(900,2);
            var plan=RefillSchedule.start(0,1200,rate,OPTIONS,random);
            check(plan.period==1200&&plan.rate()==rate&&random.calls==2&&plan.amount()==2,"count changes speed only");
            check(plan.cycleEnd()==(1200L+rate-1)/rate&&plan.nextTick()==(900L+rate-1)/rate,"60 seconds divided by installed count");
            close(plan.progress(20),20.0*rate/1200,"20 ticks consume 20 times module count countdown ticks");
            var tag=new CompoundTag();plan.snapshot(tag,20);
            check(tag.getLong(RefillSchedule.REMAINING)==1200-20L*rate,"snapshot retains base countdown units");
            check(RefillSchedule.validPlan(tag,tag.getLong(RefillSchedule.REMAINING)),"stacked snapshot validates unchanged schema");
            var restored=RefillSchedule.restore(tag,100000,1200,rate,OPTIONS,random);
            check(restored.nextTick()-100000==plan.nextTick()-20&&restored.cycleEnd()-100000==plan.cycleEnd()-20,"stacked pause preserves exact deadlines");
            check(random.calls==2,"stacked restore never redraws");
            var uneven=RefillSchedule.start(0,121,rate,OPTIONS,new PlannedRandom(119,1));
            check(uneven.nextTick()==(119L+rate-1)/rate&&uneven.cycleEnd()==(121L+rate-1)/rate,"non-divisible periods ceil at deadline, never shorten base period");
        }
        var random=new PlannedRandom(900,2);var plan=RefillSchedule.start(0,1200,OPTIONS,random);
        plan.rescale(100,1200,2);close(plan.progress(100),1.0/12,"addition settles 100 ticks at old rate");
        check(plan.nextTick()==500&&plan.cycleEnd()==650,"addition keeps original random point");
        plan.rescale(200,1200,3);close(plan.progress(200),.25,"second addition settles preceding 100 ticks at rate two");
        check(plan.nextTick()==400&&plan.cycleEnd()==500,"third module speeds remainder only");
        plan.rescale(300,1200,1);close(plan.progress(300),.5,"removal settles preceding 100 ticks at rate three");
        check(plan.nextTick()==600&&plan.cycleEnd()==900&&random.calls==2,"removal preserves progress and both draws");
        plan.refilled();plan.rescale(400,3900,6);
        check(!plan.pending()&&random.calls==2,"quiet remains quiet across count and quadratic period changes");
        var snapshot=new CompoundTag();plan.snapshot(snapshot,411);
        var restored=RefillSchedule.restore(snapshot,900000,3900,6,OPTIONS,random);
        check(!restored.pending()&&restored.cycleEnd()-900000==plan.cycleEnd()-411,"quiet survives stacked pause/resume");
        // Combined interval/count changes and frequent save/resume retain unrounded progress.
        var math=new java.math.MathContext(50);var exact=java.math.BigDecimal.ZERO;
        plan=RefillSchedule.start(0,12096000,6,OPTIONS,new PlannedRandom(12000000,1));
        long oldPeriod=12096000;int oldRate=6;
        for(int tick=1;tick<=10000;tick++) {
            exact=exact.add(java.math.BigDecimal.valueOf(oldRate).divide(java.math.BigDecimal.valueOf(oldPeriod),math),math);
            long period=tick%2==0?12096000:9876543;int rate=1+tick%ModuleStore.SLOT_COUNT;
            plan.rescale(tick,period,rate);oldPeriod=period;oldRate=rate;
            if(tick%13==0) {
                var saved=new CompoundTag();plan.snapshot(saved,tick);
                check(RefillSchedule.validPlan(saved,saved.getLong(RefillSchedule.REMAINING)),"changing speed snapshots validate");
                plan=RefillSchedule.restore(saved,tick,period,rate,OPTIONS,new PlannedRandom(1,0));
            }
        }
        close(plan.progress(10000),exact.doubleValue(),"continuous count changes preserve decimal oracle progress");
    }
    private static void fixedSequence() {
        for(long period:new long[]{120,1200,12000,12096000}) {
            var legacy=RandomSource.create(91831);var current=RandomSource.create(91831);
            for(int cycle=0;cycle<500;cycle++) {
                long now=cycle*(period+7),delay=1L+legacy.nextInt((int)period);
                int amount=legacy.nextInt(3);
                var plan=RefillSchedule.start(now,period,OPTIONS,current);
                check(plan.nextTick()==now+delay&&plan.cycleEnd()==now+period&&plan.amount()==amount,
                    "unchanged legacy random sequence and integer deadlines");
                check(!plan.rescale(now+Math.min(delay-1,100),period),"equal intervals need no reschedule");
                var snapshot=new CompoundTag();long elapsed=Math.min(delay-1,77);
                plan.snapshot(snapshot,now+elapsed);
                var restored=RefillSchedule.restore(snapshot,now+100000000,period,OPTIONS,current);
                check(restored.nextTick()==now+100000000+delay-elapsed,"fixed-mode snapshot exact deadline");
                check(restored.cycleEnd()==now+100000000+period-elapsed,"fixed-mode snapshot exact end");
                check(current.nextInt()==legacy.nextInt(),"restoration consumes no randomness");
            }
        }
        for(int delay=1;delay<=120;delay++)
            check(plan(120,delay,null).nextTick()==delay,"all 120 initial positions represented exactly");
    }
    private static void drift() {
        var random=new PlannedRandom(10000,1);var plan=plan(12000,10000,random);
        plan.rescale(4000,3900);double initial=plan.progress(4000),r=plan.refillPosition();
        long[] periods={120,1200,3900,6600,12000,12096000};
        for(int i=0;i<1000000;i++)plan.rescale(4000,periods[i%periods.length]);
        plan.rescale(4000,12000);
        close(plan.progress(4000),initial,"one million no-time switches never advance progress");
        close(plan.refillPosition(),r,"one million switches preserve original R");
        check(plan.nextTick()==10000&&plan.cycleEnd()==12000&&random.calls==2,"round-trip no deadline drift or redraw");
        // Sum many uneven old-period segments independently using decimal arithmetic.
        var exact=java.math.BigDecimal.ZERO;var math=new java.math.MathContext(40);
        plan=plan(12096000,12000000,null);long oldPeriod=12096000;
        for(int tick=1;tick<=100000;tick++) {
            exact=exact.add(java.math.BigDecimal.ONE.divide(java.math.BigDecimal.valueOf(oldPeriod),math),math);
            oldPeriod=(tick&1)==0?12096000:9876543;
            plan.rescale(tick,oldPeriod);
            if(tick%10000==0)close(plan.progress(tick),exact.doubleValue(),"old speed settled with bounded compensated error");
        }
        check(plan.pending()&&plan.amount()==2,"uneven segment integration retains pending plan");
        var tag=new CompoundTag();plan.snapshot(tag,100000);
        var restored=RefillSchedule.restore(tag,200000,plan.period,OPTIONS,new PlannedRandom(1,0));
        for(int i=0;i<10000;i++) {
            long period=periods[i%periods.length];plan.rescale(100000,period);restored.rescale(200000,period);
            check(plan.nextTick()-100000==restored.nextTick()-200000,"saved precision preserves pending deadline");
            check(plan.cycleEnd()-100000==restored.cycleEnd()-200000,"saved precision preserves end deadline");
        }
        plan.refilled();restored.refilled();
        for(int i=0;i<10000;i++) {plan.rescale(100000,periods[i%6]);restored.rescale(200000,periods[i%6]);}
        check(!plan.pending()&&!restored.pending(),"quiet never resurrects through repeated switching");
    }
    private static CompoundTag legacy(long period,long remaining,long delay,int amount,boolean pending) {
        var tag=new CompoundTag();tag.putLong(RefillSchedule.PERIOD,period);
        tag.putLong(RefillSchedule.REMAINING,remaining);tag.putLong(RefillSchedule.DELAY,delay);
        tag.putInt(RefillSchedule.AMOUNT,amount);tag.putBoolean(RefillSchedule.PENDING,pending);return tag;
    }
    private static void persistence() {
        var random=new PlannedRandom(1,0);
        var old=legacy(12000,4800,2400,2,true);
        check(RefillSchedule.validPlan(old,4800),"v1.4.2 pending validates");
        var plan=RefillSchedule.restore(old,50000,6600,OPTIONS,random);
        check(plan.nextTick()==51320&&plan.cycleEnd()==52640&&random.calls==0,"legacy pending rescales without draw");
        close(plan.refillPosition(),.8,"legacy exact R reconstructed");
        var quiet=legacy(12000,1200,0,2,false);
        plan=RefillSchedule.restore(quiet,100000,6600,OPTIONS,random);
        check(!plan.pending()&&plan.nextTick()==100660&&random.calls==0,"legacy quiet stays quiet");
        for(boolean pending:new boolean[]{true,false}) {
            var boundary=legacy(12000,0,0,2,pending);
            plan=RefillSchedule.restore(boundary,500,3900,OPTIONS,random);
            check(plan.pending()==pending&&plan.nextTick()==500&&plan.cycleEnd()==500,"legacy boundary survives pause");
        }
        var earliest=new CompoundTag();earliest.putLong(RefillSchedule.PERIOD,1200);earliest.putLong(RefillSchedule.REMAINING,100);
        var migratedRandom=new PlannedRandom(60,1);
        plan=RefillSchedule.restore(earliest,1000,1200,OPTIONS,migratedRandom);
        check(plan.nextTick()==1060&&plan.cycleEnd()==1100&&migratedRandom.calls==2,"oldest remainder-only plan draws once");
        for(long remaining:new long[]{0,1200}) {
            earliest.putLong(RefillSchedule.REMAINING,remaining);migratedRandom=new PlannedRandom(3900,1);
            plan=RefillSchedule.restore(earliest,1000,3900,OPTIONS,migratedRandom);
            check(migratedRandom.firstBound==3900&&migratedRandom.calls==2,
                "unstarted/finished metadata draws uniformly over the current complete period");
            check(plan.nextTick()==4900&&plan.cycleEnd()==4900,"initial current-period last tick remains reachable");
            close(plan.progress(1000),0,"unstarted/finished metadata starts at zero progress");
        }
        plan=plan(12000,9600,null);plan.rescale(7200,3900);
        var first=new CompoundTag();plan.snapshot(first,7300);
        check(RefillSchedule.validPlan(first,first.getLong(RefillSchedule.REMAINING)),"versioned snapshot validates");
        long next=plan.nextTick(),end=plan.cycleEnd();double progress=plan.progress(7300);
        var later=new CompoundTag();plan.snapshot(later,7400);var again=new CompoundTag();plan.snapshot(again,7300);
        check(first.equals(again)&&plan.nextTick()==next&&plan.cycleEnd()==end,"save snapshots cannot mutate live schedule");
        close(plan.progress(7300),progress,"autosave keeps live anchor");
        var resume=RefillSchedule.restore(first,1000000,3900,OPTIONS,random);
        check(resume.nextTick()-1000000==next-7300&&resume.cycleEnd()-1000000==end-7300,"offline ticks ignored");
        close(resume.progress(1000000),progress,"pause retains complete progress");
        plan.shift(1000);check(plan.nextTick()==next+1000&&plan.cycleEnd()==end+1000,"fallback pause shifts deadlines");
        close(plan.progress(8300),progress,"fallback pause shifts active-time anchor");
        RefillSchedule.erase(first);check(first.isEmpty(),"module removal erases every scheduling key");
    }
    private static void legacySnapshots() {
        // Every possible draw and active tick of the shortest configured cycle, in both phases.
        // These tags are produced exactly as v1.4.2 snapshots were, including pending at end=0.
        for(int delay=1;delay<=120;delay++)for(int elapsed=0;elapsed<=120;elapsed++) {
            for(boolean pending:new boolean[]{true,false}) {
                if(!pending&&elapsed<delay)continue;
                var old=legacy(120,120-elapsed,pending?Math.max(0,delay-elapsed):0,2,pending);
                var random=new PlannedRandom(1,0);long resumeAt=1000000;
                var plan=RefillSchedule.restore(old,resumeAt,120,OPTIONS,random);
                check(random.calls==0&&plan.pending()==pending&&plan.amount()==2,"every generated legacy snapshot restores without draw");
                check(plan.cycleEnd()==resumeAt+120-elapsed,"legacy full boundary retained exactly");
                check(plan.nextTick()==resumeAt+(pending?Math.max(0,delay-elapsed):120-elapsed),"legacy integer next deadline retained exactly");
                plan.rescale(resumeAt,3900);
                long expectedEnd=((120L-elapsed)*3900+119)/120;
                long expectedDelay=((long)Math.max(0,delay-elapsed)*3900+119)/120;
                check(plan.cycleEnd()==resumeAt+expectedEnd,"legacy scale uses inherited progress");
                check(plan.nextTick()==resumeAt+(pending?expectedDelay:expectedEnd),"legacy scale preserves pending/quiet deadline");
                var current=new CompoundTag();plan.snapshot(current,resumeAt);
                check(RefillSchedule.validPlan(current,current.getLong(RefillSchedule.REMAINING)),"every legacy migration emits a valid current snapshot");
                var restored=RefillSchedule.restore(current,resumeAt+900000,3900,OPTIONS,random);
                check(random.calls==0&&restored.nextTick()-900000==plan.nextTick(),"migrated snapshot roundtrip stays paused and consumes no randomness");
            }
        }
    }
    private static void continuousSwitching() {
        // Decimal integration is independent of the implementation's double and Kahan arithmetic.
        var math=new java.math.MathContext(50);var one=java.math.BigDecimal.ONE;
        long[] periods={120,1200,3900,12000,12096000};
        for(int cycle=1;cycle<=40;cycle++) {
            int delay=cycle*3;var random=new PlannedRandom(delay,cycle%3);
            var live=plan(120,delay,random);var restored=plan(120,delay,null);
            var progress=java.math.BigDecimal.ZERO;long oldPeriod=120,offset=900000;
            var position=java.math.BigDecimal.valueOf(delay).divide(java.math.BigDecimal.valueOf(120),math);
            restored.shift(offset);boolean pending=true;
            for(int tick=1;progress.compareTo(one)<0;tick++) {
                progress=progress.add(one.divide(java.math.BigDecimal.valueOf(oldPeriod),math),math).min(one);
                long period=periods[(tick+cycle)%periods.length];
                live.rescale(tick,period);restored.rescale(offset+tick,period);oldPeriod=period;
                check(live.nextTick()-tick==restored.nextTick()-offset-tick,"continuous save/resume never changes next deadline");
                check(live.cycleEnd()-tick==restored.cycleEnd()-offset-tick,"continuous save/resume never changes full boundary");
                close(live.progress(tick),progress.doubleValue(),"continuous old-speed progress matches decimal oracle");
                if(pending&&live.nextTick()<=tick){live.refilled();restored.refilled();pending=false;}
                if(tick%13==0) {
                    var tag=new CompoundTag();restored.snapshot(tag,offset+tick);
                    check(RefillSchedule.validPlan(tag,tag.getLong(RefillSchedule.REMAINING)),"continually rescaled snapshot validates");
                    offset+=12345;restored=RefillSchedule.restore(tag,offset+tick,period,OPTIONS,random);
                }
                check(live.pending()==pending&&restored.pending()==pending,"continuous switches never reactivate quiet phase");
                if(progress.compareTo(position)>=0)check(!pending,"attempt fires by the first tick reaching its fixed position");
                check(tick<1000,"cycle ends under bounded active-time integration");
            }
            check(random.calls==2&&!pending,"continuous lifecycle consumes exactly the original two draws");
        }
    }
    private static void invalidPlans() {
        var valid=legacy(1200,600,400,2,true);
        var mutations=new java.util.ArrayList<java.util.function.Consumer<CompoundTag>>();
        mutations.add(t->t.putInt(RefillSchedule.PERIOD,1200));
        mutations.add(t->t.putLong(RefillSchedule.PERIOD,0));
        mutations.add(t->t.putLong(RefillSchedule.PERIOD,Long.MAX_VALUE));
        mutations.add(t->t.putLong(RefillSchedule.REMAINING,-1));
        mutations.add(t->t.putLong(RefillSchedule.REMAINING,1201));
        mutations.add(t->t.putLong(RefillSchedule.DELAY,-1));
        mutations.add(t->t.putLong(RefillSchedule.DELAY,601));
        mutations.add(t->t.putInt(RefillSchedule.AMOUNT,-1));
        mutations.add(t->t.putInt(RefillSchedule.AMOUNT,1000001));
        mutations.add(t->t.putByte(RefillSchedule.PENDING,(byte)2));
        mutations.add(t->t.remove(RefillSchedule.PENDING));
        mutations.add(t->t.putString(RefillSchedule.PENDING,"false"));
        mutations.add(t->t.putInt(RefillSchedule.VERSION,99));
        mutations.add(t->t.putDouble(RefillSchedule.PROGRESS,.5));
        for(var change:mutations) {
            var broken=valid.copy();change.accept(broken);
            check(!RefillSchedule.validPlan(broken,broken.getLong(RefillSchedule.REMAINING)),"malformed old/partial schema rejected");
            var random=new PlannedRandom(20,1);var fresh=RefillSchedule.restore(broken,100,1200,OPTIONS,random);
            check(random.calls==2&&fresh.cycleEnd()==1300&&fresh.nextTick()==120,"corrupt plan rebuilds one cycle only");
        }
        var plan=plan(1200,1000,null);var saved=new CompoundTag();plan.snapshot(saved,600);
        for(double progress:new double[]{Double.NaN,Double.POSITIVE_INFINITY,-.1,1.1,.9}) {
            var broken=saved.copy();broken.putDouble(RefillSchedule.PROGRESS,progress);
            check(!RefillSchedule.validPlan(broken,600),"invalid normalized progress rejected");
        }
        for(String key:new String[]{RefillSchedule.POSITION,RefillSchedule.POSITION_PERIOD}) {
            var broken=saved.copy();broken.putLong(key,0);check(!RefillSchedule.validPlan(broken,600),"zero rational denominator/numerator rejected");
        }
        var zeroR=legacy(1200,1200,0,1,true);check(!RefillSchedule.validPlan(zeroR,1200),"legacy R=0 is invalid");
        var empty=new CompoundTag();var random=new PlannedRandom(10,2);
        var fresh=RefillSchedule.restore(empty,0,120,OPTIONS,random);
        check(fresh.nextTick()==10&&fresh.cycleEnd()==120&&random.calls==2,"new gun starts one cycle");
    }
}
