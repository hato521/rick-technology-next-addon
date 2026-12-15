/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code config/AddonConfigFile.java}、{@code server/PingService.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.core;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;

/** One newest ping per authenticated owner. Wall time bounds real seconds even on a slow server. */
public final class PingMemory<T> {
    public static final int DEFAULT_SECONDS=3,MAX_SECONDS=900;
    public record Entry<T>(T value,long received,long duration) {
        public boolean expired(long now){return now-received>=duration;}
    }
    private final Map<UUID,Entry<T>> entries=new HashMap<>();
    public Entry<T> put(UUID owner,T value,int seconds,long now) {
        if(seconds<1||seconds>MAX_SECONDS)throw new IllegalArgumentException("ping duration");
        return entries.put(owner,new Entry<>(value,now,seconds*1_000_000_000L));
    }
    public boolean active(UUID owner,long now) {
        var mark=entries.get(owner);
        return mark!=null && !mark.expired(now);
    }
    public Entry<T> take(UUID owner){return entries.remove(owner);}
    public void expire(long now,BiConsumer<UUID,T> observer) {
        var iterator=entries.entrySet().iterator();
        while(iterator.hasNext()) {
            var row=iterator.next();if(!row.getValue().expired(now))continue;
            observer.accept(row.getKey(),row.getValue().value());iterator.remove();
        }
    }
    public boolean isEmpty(){return entries.isEmpty();}
    public void clear(){entries.clear();}
}
