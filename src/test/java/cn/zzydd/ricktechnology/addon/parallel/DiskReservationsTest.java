package cn.zzydd.ricktechnology.addon.parallel;

import java.util.List;
import java.util.UUID;

public final class DiskReservationsTest {
    public static void main(String[] args) {
        var ledger=new DiskReservations();UUID world=UUID.randomUUID();
        ledger.reserve(world,List.of(1L,2L,2L));assert ledger.size()==2;
        assert ledger.additional(world,List.of(2L,3L,3L))==1;
        ledger.written(world,1L);var sample=ledger.sampleBoundary();assert ledger.size()==2;
        ledger.reserve(world,List.of(3L));ledger.sampled(sample);assert ledger.size()==2;
        ledger.closed(world);sample=ledger.sampleBoundary();
        ledger.renew(world,2L);ledger.sampled(sample);assert ledger.size()==1:"actual reopened work survives a stale sample";
        ledger.written(world,2L);ledger.sampled(ledger.sampleBoundary());assert ledger.size()==0;
        inFlightWriteCannotReleaseRenewedWork();
        staleSampleCannotReleaseRenewedWork();
        footprintPreservesWriteEvidence();
        tokensBelongToOneWorldAndLifetime();
        retireOnlyUnusedDependencies();
        System.out.println("PASS disk reservations: unique admission, fresh-sample release, in-flight save/renew token isolation, stale sample protection, unchanged halo retains written evidence, world/lifetime/absent-token isolation, close/reopen boundary");
    }

    private static void inFlightWriteCannotReleaseRenewedWork(){
        var ledger=new DiskReservations();UUID world=UUID.randomUUID();
        ledger.reserve(world,List.of(10L,11L));
        long savedSnapshot=ledger.token(world,10L);
        assert savedSnapshot!=0&&ledger.needsWrite(world,10L);
        // Serialize v1 and enqueue its physical write, then resume generation to v2.
        ledger.renew(world,10L);long resumedWork=ledger.token(world,10L);
        assert resumedWork!=savedSnapshot&&resumedWork!=0;
        ledger.written(world,10L,savedSnapshot);
        assert ledger.needsWrite(world,10L):"An older completed IO cannot certify newer unsaved terrain";
        assert ledger.sampleBoundary().isEmpty():"Unwritten resumed work cannot enter a release boundary";
        ledger.sampled(ledger.sampleBoundary());assert ledger.size()==2;
        ledger.written(world,10L,resumedWork);
        assert !ledger.needsWrite(world,10L);
        ledger.sampled(ledger.sampleBoundary());
        assert ledger.size()==1&&ledger.token(world,10L)==0&&ledger.needsWrite(world,11L):
            "Only the successfully saved position can release its own peak";
    }

    private static void staleSampleCannotReleaseRenewedWork(){
        var ledger=new DiskReservations();UUID world=UUID.randomUUID();
        ledger.reserve(world,List.of(20L));long old=ledger.token(world,20L);
        ledger.written(world,20L,old);var beforeRenew=ledger.sampleBoundary();
        ledger.renew(world,20L);long current=ledger.token(world,20L);
        ledger.sampled(beforeRenew);ledger.written(world,20L,old);
        assert ledger.size()==1&&ledger.token(world,20L)==current&&ledger.needsWrite(world,20L):
            "Neither an overlapping disk sample nor a repeated old callback may release renewed work";
        ledger.written(world,20L,current);ledger.sampled(ledger.sampleBoundary());
        assert ledger.size()==0;
    }

    private static void footprintPreservesWriteEvidence(){
        var ledger=new DiskReservations();UUID world=UUID.randomUUID();
        ledger.reserve(world,List.of(30L,31L));
        long written=ledger.token(world,30L),pending=ledger.token(world,31L);
        ledger.written(world,30L,written);var sample=ledger.sampleBoundary();
        ledger.reserve(world,List.of(30L,31L,32L,32L));
        assert ledger.token(world,30L)==written&&!ledger.needsWrite(world,30L):
            "A neighboring dependency footprint must not reopen a clean saved proto";
        assert ledger.token(world,31L)==pending&&ledger.needsWrite(world,31L):
            "Repeated halo coverage does not renew an in-flight position";
        assert ledger.size()==3;
        ledger.sampled(sample);
        assert ledger.size()==2&&ledger.token(world,30L)==0:
            "A saved dependency remains releasable after another footprint includes it";
        ledger.renew(world,999L);assert ledger.size()==2&&ledger.token(world,999L)==0:
            "Renew cannot manufacture a reservation that never passed disk admission";
    }

    private static void tokensBelongToOneWorldAndLifetime(){
        var ledger=new DiskReservations();UUID world=UUID.randomUUID(),other=UUID.randomUUID();
        long absent=ledger.token(world,40L);assert absent==0;
        ledger.reserve(world,List.of(40L));ledger.reserve(other,List.of(40L));
        long first=ledger.token(world,40L),foreign=ledger.token(other,40L);
        ledger.written(world,40L,absent);ledger.written(other,40L,first);
        assert ledger.needsWrite(world,40L)&&ledger.needsWrite(other,40L):
            "An unreserved snapshot or another universe's IO token cannot certify this debt";
        ledger.closed(world);var closed=ledger.sampleBoundary();
        ledger.renew(world,40L);long reopened=ledger.token(world,40L);
        ledger.sampled(closed);ledger.written(world,40L,first);
        assert ledger.size()==2&&ledger.token(world,40L)==reopened&&ledger.needsWrite(world,40L):
            "An old mount's close sample and delayed write cannot clear reopened generation";
        ledger.written(world,40L,reopened);ledger.sampled(ledger.sampleBoundary());
        assert ledger.size()==1&&ledger.token(other,40L)==foreign&&ledger.needsWrite(other,40L);
        ledger.closed(other);ledger.sampled(ledger.sampleBoundary());assert ledger.size()==0;
        ledger.reserve(world,List.of(40L));long recreated=ledger.token(world,40L);
        ledger.written(world,40L,reopened);
        assert recreated!=reopened&&ledger.needsWrite(world,40L):
            "A position released by sampling has a fresh lifetime when reserved again";
    }
    private static void retireOnlyUnusedDependencies(){
        var ledger=new DiskReservations();UUID world=UUID.randomUUID(),other=UUID.randomUUID();
        ledger.reserve(world,UniverseDimension.NETHER,List.of(1L,2L,3L,4L));
        ledger.reserve(other,UniverseDimension.NETHER,List.of(3L));
        ledger.reserve(world,UniverseDimension.END,List.of(3L));
        ledger.renew(world,UniverseDimension.NETHER,1L); // Real work, even if its holder later vanishes.
        assert ledger.retireUnused(world,UniverseDimension.NETHER,pos->pos==2L)==2;
        var boundary=ledger.sampleBoundary();
        assert ledger.size()==6 : "Retirement does not bypass a fresh disk sample";
        ledger.renew(world,UniverseDimension.NETHER,3L); // A later request wins over the old scan.
        ledger.sampled(boundary);
        assert ledger.size()==5&&ledger.token(world,UniverseDimension.NETHER,4L)==0;
        assert ledger.needsWrite(world,UniverseDimension.NETHER,1L);
        assert ledger.needsWrite(world,UniverseDimension.NETHER,2L);
        assert ledger.needsWrite(world,UniverseDimension.NETHER,3L);
        assert ledger.needsWrite(other,UniverseDimension.NETHER,3L)&&ledger.needsWrite(world,UniverseDimension.END,3L);
    }
}
