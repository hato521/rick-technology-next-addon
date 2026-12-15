package cn.zzydd.ricktechnology.addon.client;

import java.util.ArrayList;
import java.util.List;

/** Linked to WeaponMuzzleFlashes: bounded first-frame lifetime for third-person muzzle flashes. */
final class ShotTrailCache<T> {
    static final int CAPACITY=512;
    static final long VISIBLE_NANOS=60_000_000L;
    static final class Entry<T> {
        private final T value;
        private boolean rendered;
        private long firstRendered;
        Entry(T value){this.value=value;}
        T value(){return value;}
    }
    private final List<Entry<T>> entries=new ArrayList<>();
    private Object world;

    boolean world(Object current){
        if(current==world)return false;
        entries.clear();world=current;return true;
    }
    boolean add(T value,long now){
        expire(now);
        if(entries.size()>=CAPACITY)return false;
        entries.add(new Entry<>(value));return true;
    }
    List<Entry<T>> frame(long now){
        expire(now);return List.copyOf(entries);
    }
    void rendered(List<Entry<T>> frame,long now){
        // Called only after the renderer successfully flushes this frame's geometry.
        for(Entry<T> entry:frame)if(!entry.rendered){entry.rendered=true;entry.firstRendered=now;}
    }
    private void expire(long now){
        // A delayed first frame must still see a trace even when its entity died long ago.
        entries.removeIf(entry->entry.rendered&&now-entry.firstRendered>=VISIBLE_NANOS);
    }
}
