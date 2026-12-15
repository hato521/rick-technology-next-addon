package cn.zzydd.ricktechnology.addon.holiday.christmas;

import java.util.UUID;

/** A label belongs to a live drop, never to its ItemStack. Paper -1 means it has not travelled yet. */
record GiftLabel(long window, UUID sender, String name, int paper) {
    boolean wrapped() { return paper >= 0; }

    GiftLabel wrap(UUID uuid) {
        return wrapped() ? this : new GiftLabel(window, sender, name, paperFor(uuid.hashCode()));
    }

    static int paperFor(int hash) {
        int draw = Math.floorMod(hash, 100);
        return draw == 99 ? 4 : draw % 4;
    }

    // Both inputs must belong to the current window. Vanilla chooses the surviving entity.
    // Never attribute a mixed delivery (including ordinary drops) to just one player.
    static GiftLabel merge(GiftLabel survivor, GiftLabel other) {
        if (survivor == null && other == null) return null;
        if (survivor != null && other != null && survivor.wrapped() == other.wrapped()
                && survivor.sender != null && survivor.sender.equals(other.sender)) return survivor;
        GiftLabel box = survivor != null && survivor.wrapped() ? survivor : other;
        if (box != null && box.wrapped()) return new GiftLabel(box.window, null, "", box.paper);
        // A pile made exclusively of player tosses can still travel as an anonymous parcel.
        if (survivor != null && other != null) return new GiftLabel(survivor.window, null, "", -1);
        return null;
    }
}
