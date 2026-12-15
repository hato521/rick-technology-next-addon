package cn.zzydd.ricktechnology.addon;

import cn.zzydd.ricktechnology.addon.core.Availability;
import cn.zzydd.ricktechnology.addon.core.SelectionBook;
import java.util.UUID;

/** Regression contract, independent of Minecraft: run with -ea. */
public final class SelectionBookTest {
    public static void main(String[] args) {
        var book=new SelectionBook<String>();
        UUID owner=UUID.randomUUID();var main=new SelectionBook.Key(owner,0);var off=new SelectionBook.Key(owner,1);
        var first=book.begin(main,1,"entity-A");assert book.arm(first);
        assert book.take(main).value().equals("entity-A");assert book.take(main)==null;
        assert book.isCurrent(first); // the async continuation still belongs to this single shot
        book.override(main);assert !book.isCurrent(first); // manual coordinate/waypoint/history confirmation
        var delayed=book.begin(main,2,"entity-B");book.override(main);
        assert !book.arm(delayed); // old resolution must never undo a panel confirmation
        var again=book.begin(main,3,"entity-B");assert book.arm(again);assert book.take(main).armed();
        var older=book.begin(main,4,"same-entity");var newer=book.begin(main,5,"same-entity");
        assert !book.cancel(older);assert book.arm(newer); // stale reply/cancel for the SAME UUID
        var secondHand=book.begin(off,6,"offhand");book.override(main);assert book.arm(secondHand);
        book.clearPlayer(owner);assert book.take(off)==null;assert !book.arm(secondHand);assert !book.isCurrent(newer);
        assert Availability.UNLOADED.visible;assert Availability.LIVE.visible;
        assert !Availability.DEAD.visible;assert !Availability.OFFLINE.visible;assert !Availability.STORED.visible;
        System.out.println("PASS: one-shot, override, delayed result, reselect, stale same-UUID cancel, hand isolation, logout, visibility");
    }
}
