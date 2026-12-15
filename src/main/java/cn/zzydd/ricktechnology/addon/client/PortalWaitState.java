package cn.zzydd.ricktechnology.addon.client;

/** Linked: UniversePortalLoading; delayed completion may never close a newer request's screen. */
public final class PortalWaitState {
    private long id;
    private boolean waiting;
    public boolean accept(long request, boolean begin) {
        if (request <= 0 || begin && request <= id || !begin && (request != id || !waiting)) return false;
        id = request;
        waiting = begin;
        return true;
    }
    public long id() { return id; }
    public boolean waiting() { return waiting; }
    public void clear() { id = 0; waiting = false; }
}
