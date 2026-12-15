package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.ricktechnology.addon.core.PreloadMode;
import net.minecraft.server.level.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.util.SortedArraySet;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.UUID;
import java.util.Comparator;

/** Test native ticket arbitration, without creating a world or duplicating the arbitration algorithm. */
public final class NativeTicketsTest {
    private static final class Manager extends DistanceManager {
        Manager(){super(Runnable::run,Runnable::run);}
        protected boolean isChunkToRemove(long pos){return false;}
        protected ChunkHolder getChunk(long pos){return null;}
        protected ChunkHolder updateChunkScheduling(long pos,int level,ChunkHolder holder,int previous){return null;}
    }
    @SuppressWarnings("unchecked")
    public static void main(String[] args)throws Exception {
        var result=java.nio.file.Path.of("build/test-tickets.result.txt");
        java.nio.file.Files.writeString(result,"STARTED\n");
        net.minecraft.SharedConstants.tryDetectVersion();net.minecraft.server.Bootstrap.bootStrap();
        Manager manager=new Manager();ChunkPos chunk=new ChunkPos(3,-7);
        var type=TicketType.create("rtaddon_test",Comparator.comparing(UUID::toString));
        UUID own=UUID.randomUUID(),other=UUID.randomUUID();
        var field=DistanceManager.class.getDeclaredField("tickets");field.setAccessible(true);
        var tickets=(Long2ObjectOpenHashMap<SortedArraySet<Ticket<?>>>)field.get(manager);
        manager.addRegionTicket(type,chunk,PreloadMode.WEAK.distance(),other);
        manager.addRegionTicket(type,chunk,PreloadMode.WEAK.distance(),own);
        assert tickets.size()==1&&tickets.get(chunk.toLong()).size()==2;
        manager.addRegionTicket(type,chunk,PreloadMode.WEAK.distance(),own);
        assert tickets.get(chunk.toLong()).size()==2 : "identical requests deduplicate";
        manager.removeRegionTicket(type,chunk,PreloadMode.WEAK.distance(),own);
        manager.addRegionTicket(type,chunk,PreloadMode.STRONG.distance(),own);
        assert tickets.size()==1&&tickets.get(chunk.toLong()).first().getTicketLevel()==31;
        manager.removeRegionTicket(type,chunk,PreloadMode.WEAK.distance(),own);
        assert tickets.get(chunk.toLong()).first().getTicketLevel()==31 : "release must use the original distance";
        manager.removeRegionTicket(type,chunk,PreloadMode.STRONG.distance(),own);
        assert tickets.get(chunk.toLong()).size()==1&&tickets.get(chunk.toLong()).first().getTicketLevel()==33;
        manager.removeRegionTicket(type,chunk,PreloadMode.WEAK.distance(),other);
        assert tickets.isEmpty();
        String passed="PASS native tickets: one chunk entry, duplicate ticket coalescing, stronger level wins, exact mode removal, other owners preserved, final release\n";
        java.nio.file.Files.writeString(result,passed);System.out.print(passed);
    }
}
