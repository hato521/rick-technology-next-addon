package cn.zzydd.ricktechnology.addon.client;

import net.minecraft.network.chat.Component;
import java.util.ArrayDeque;

/** Bounded pending UI messages. Overflow keeps exact decay totals instead of discarding receipts. */
public final class UniverseNoticeQueue {
    public static final int CAPACITY=64;
    public record Notice(Component text,boolean success,long removedItems,int groups){}
    private final ArrayDeque<Notice> pending=new ArrayDeque<>();
    private long omittedItems,omittedGroups,omittedNotices;
    public void notice(Component text,boolean success) {
        if(pending.size()<CAPACITY)pending.add(new Notice(text,success,0,0));else omittedNotices++;
    }
    public void decay(Component group,int count) {
        if(count<=0)return;
        if(pending.size()<CAPACITY)pending.add(new Notice(Component.translatable("message.rick_technology_addon.universe.decay",group,count),true,count,1));
        else {omittedItems+=count;omittedGroups++;}
    }
    public int queued(){return pending.size();}
    public Notice poll() {
        Notice next=pending.poll();if(next!=null)return next;
        if(omittedGroups>0) {
            long groups=omittedGroups,items=omittedItems;omittedGroups=0;omittedItems=0;
            return new Notice(Component.translatable("message.rick_technology_addon.universe.decay_summary",groups,items),true,items,(int)Math.min(Integer.MAX_VALUE,groups));
        }
        if(omittedNotices>0) {
            long count=omittedNotices;omittedNotices=0;
            return new Notice(Component.translatable("message.rick_technology_addon.universe.notice_summary",count),false,0,0);
        }
        return null;
    }
}
