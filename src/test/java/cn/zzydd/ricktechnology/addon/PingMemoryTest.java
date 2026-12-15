package cn.zzydd.ricktechnology.addon;

import cn.zzydd.ricktechnology.addon.core.PingMemory;
import cn.zzydd.ricktechnology.addon.core.SelectionBook;
import java.util.UUID;

public final class PingMemoryTest {
    public static void main(String[] args) {
        var memory=new PingMemory<String>();UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        memory.put(a,"old",3,10);memory.put(a,"new",3,20);memory.put(b,"other owner",3,30);
        var entry=memory.take(a);assert entry.value().equals("new")&&memory.take(a)==null;
        assert !entry.expired(3_000_000_019L)&&entry.expired(3_000_000_020L);
        assert memory.take(b).value().equals("other owner");
        memory.put(a,"900",900,0);entry=memory.take(a);
        assert !entry.expired(899_999_999_999L)&&entry.expired(900_000_000_000L);
        // Each new mark captures a fresh duration and origin; expiry of the removed mark cannot
        // remove the replacement. There is no dependency on a client's visible marker lifetime.
        memory.put(a,"old three seconds",3,0);
        var old=memory.put(a,"new fifteen minutes",900,2_000_000_000L);
        assert old.value().equals("old three seconds");
        memory.expire(3_000_000_000L,(owner,value)->{throw new AssertionError("old deadline removed new mark");});
        memory.expire(600_000_000_000L,(owner,value)->{throw new AssertionError("visual lifetime must not expire a stored mark");});
        entry=memory.take(a);assert entry.value().equals("new fifteen minutes")&&!entry.expired(901_999_999_999L)&&entry.expired(902_000_000_000L);
        memory.put(a,"old fifteen minutes",900,0);memory.put(a,"new three seconds",3,2_000_000_000L);
        memory.expire(5_000_000_000L,(owner,value)->{assert value.equals("new three seconds");});assert memory.isEmpty();
        // Subtraction-based deadlines also survive nanoTime's signed wraparound.
        long nearWrap=Long.MAX_VALUE-100;
        memory.put(a,"wrap",900,nearWrap);entry=memory.take(a);
        assert !entry.expired(nearWrap+899_999_999_999L)&&entry.expired(nearWrap+900_000_000_000L);
        memory.put(a,"expired",1,0);memory.expire(1_000_000_000L,(owner,value)->{assert owner.equals(a)&&value.equals("expired");});
        assert memory.isEmpty();
        // Coordinate intents invalidate both captured hands and late native async continuations.
        var book=new SelectionBook<String>();var main=new SelectionBook.Key(a,0);var off=new SelectionBook.Key(a,1);
        var entity=book.begin(main,1,"entity");book.arm(entity);book.take(main);
        var offEntity=book.begin(off,2,"entity offhand");book.arm(offEntity);
        book.override(main);book.override(off);memory.put(a,"ping",3,0);
        assert !book.isCurrent(entity)&&!book.isCurrent(offEntity)&&book.take(off)==null;
        memory.take(a);book.override(main);book.override(off); // a later emergency/manual choice
        assert memory.take(a)==null;
        memory.put(a,"reselected",3,1);assert memory.take(a).value().equals("reselected");
        memory.put(a,"logout",3,2);memory.take(a);assert memory.isEmpty();
        for(int invalid:new int[]{0,-1,901,Integer.MAX_VALUE}) {
            boolean rejected=false;try{memory.put(a,"invalid",invalid,0);}catch(IllegalArgumentException expected){rejected=true;}
            assert rejected;
        }
        System.out.println("PASS ping memory: owner isolation, newest-only, 900-second boundary, independent visual lifetime, new duration/origin replaces old deadline, nanoTime wraparound, consume-once, reselect, old async invalidation, cleanup");
    }
}
