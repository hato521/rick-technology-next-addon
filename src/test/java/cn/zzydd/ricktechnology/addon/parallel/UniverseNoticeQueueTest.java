package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.client.UniverseNoticeQueue;
import net.minecraft.network.chat.Component;

public final class UniverseNoticeQueueTest {
    public static void main(String[] args) {
        var queue=new UniverseNoticeQueue();
        for(int i=1;i<=100;i++)queue.decay(Component.literal("group "+i),i);
        assert queue.queued()==UniverseNoticeQueue.CAPACITY;
        long total=0;int groups=0,messages=0;
        for(var notice=queue.poll();notice!=null;notice=queue.poll()) {
            total+=notice.removedItems();groups+=notice.groups();messages++;
        }
        assert total==5050&&groups==100:"Overflow must retain exact deleted items and group count";
        assert messages==UniverseNoticeQueue.CAPACITY+1:"Overflow is one explicit summary, not an unbounded queue";
        queue.decay(Component.literal("zero"),0);assert queue.poll()==null;
        queue.notice(Component.literal("failure"),false);assert !queue.poll().success();
        System.out.println("PASS bounded universe notices: 100 groups / 5050 items preserved, zero losses silent, failure independent");
    }
}
