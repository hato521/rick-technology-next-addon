package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.ricktechnology.addon.config.ModuleOptions;
import java.nio.file.Files;
import java.nio.file.Path;

/** Integer base-reservoir percentage boundaries, including native configurable large capacities. */
public final class RefillBucketTest {
    private static int checks;
    private static void check(boolean valid,String message){checks++;if(!valid)throw new AssertionError(message);}
    private static void bucket(int fluid,int capacity,int expected) {
        check(ModuleClock.percentBucket(fluid,capacity)==expected,
            "bucket for "+fluid+" / "+capacity+" expected "+expected+" got "+ModuleClock.percentBucket(fluid,capacity));
    }
    public static void main(String[] args)throws Exception {
        for(int capacity:new int[]{1,50,100,150,153,1537,Integer.MAX_VALUE}) {
            bucket(Integer.MIN_VALUE,capacity,0);bucket(-1,capacity,0);bucket(0,capacity,0);
            bucket(capacity,capacity,100);bucket(Integer.MAX_VALUE,capacity,100);
            if(capacity>1){bucket(1,capacity,capacity==50?2:1);bucket(capacity-1,capacity,capacity==50?98:99);}
            // Literal percentage boundary k begins at ceil(capacity*k/100), with an explicit
            // positive-reservoir floor of 1. BigInteger keeps this oracle independent of long math.
            for(int percent=2;percent<=99;percent++) {
                var numerator=java.math.BigInteger.valueOf(capacity).multiply(java.math.BigInteger.valueOf(percent));
                int first=numerator.add(java.math.BigInteger.valueOf(99)).divide(java.math.BigInteger.valueOf(100)).intValueExact();
                if(first>=capacity)continue;
                check(ModuleClock.percentBucket(first,capacity)>=percent,"first tick of percentage bucket is included");
                check(ModuleClock.percentBucket(first-1,capacity)<percent,"tick before percentage bucket is excluded");
            }
        }
        bucket(1,1,100);bucket(25,50,50);bucket(50,100,50);bucket(75,150,50);
        bucket(1,150,1);bucket(2,150,1);bucket(3,150,2);
        bucket(76,153,49);bucket(77,153,50);bucket(152,153,99);
        bucket(15,1537,1);bucket(30,1537,1);bucket(31,1537,2);
        bucket(768,1537,49);bucket(769,1537,50);bucket(1536,1537,99);
        bucket(1073741823,Integer.MAX_VALUE,49);bucket(1073741824,Integer.MAX_VALUE,50);
        for(int invalid:new int[]{0,-1,Integer.MIN_VALUE})for(int fluid:new int[]{-1,0,1,Integer.MAX_VALUE})bucket(fluid,invalid,-1);
        var dynamic=new ModuleOptions(1,10,0,2,.2,false);
        check(dynamic.periodTicks(0)==1200&&dynamic.periodTicks(50)==3900&&dynamic.periodTicks(100)==12000,
            "quadratic empty/half/full examples");
        for(int percent=1;percent<=100;percent++)
            check(dynamic.periodTicks(percent)>=dynamic.periodTicks(percent-1),"more remaining uses never shortens period");
        var fixed=new ModuleOptions(10,10,0,2,.2,false);
        check(fixed.fixedInterval(),"equal limits select fixed mode");
        for(int percent=0;percent<=100;percent++)check(fixed.periodTicks(percent)==12000,"fixed interval ignores percentage");
        String result="PASS refill buckets: "+checks+" assertions; capacities 1/50/100/150/153/1537/Integer.MAX_VALUE, exact integer boundaries, clamping, invalid capacity sentinel, quadratic and fixed intervals";
        Files.writeString(Path.of("build/test-refill-buckets.result.txt"),result+"\n");System.out.println(result);
    }
}
