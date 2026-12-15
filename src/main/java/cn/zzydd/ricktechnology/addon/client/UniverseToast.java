package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.network.UniverseNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import java.util.List;

/** Bounded receipts use the same native actionbar slot and fade as the addon's other notices. */
public final class UniverseToast {
    private static UniverseNoticeQueue queue=new UniverseNoticeQueue();
    private static UniverseNoticeQueue.Notice current;
    private static List<FormattedText> lines=List.of();
    private static int page;
    private static Component showing;
    private UniverseToast(){}
    public static void show(Component text,boolean success){queue.notice(text,success);}
    public static void showDecay(List<UniverseNetwork.DecayItem> receipts){
        for(var receipt:receipts)queue.decay(receipt.group(),receipt.count());
    }
    public static void clear(){
        queue=new UniverseNoticeQueue();current=null;lines=List.of();page=0;showing=null;
        ClientNotices.clear();
    }
    public static void tick(){
        var mc=Minecraft.getInstance();
        if(mc.player==null||mc.isPaused())return;
        ClientNotices.tick();
        if(ClientNotices.busy())return;
        if(showing!=null){
            // An immediate addon message may replace a receipt. Replay that page after it
            // fades, so quick resource/failure notices cannot silently consume a receipt.
            if(ClientNotices.lastWas(showing))page++;
            showing=null;
            if(page>=lines.size())current=null;
        }
        if(current==null){
            current=queue.poll();
            if(current==null)return;
            lines=mc.font.getSplitter().splitLines(current.text(),Math.max(1,mc.getWindow().getGuiScaledWidth()-20),Style.EMPTY);
            page=0;
        }
        if(lines.isEmpty()){current=null;return;}
        showing=Component.literal(lines.get(page).getString()).withStyle(current.success()?ChatFormatting.GREEN:ChatFormatting.RED);
        ClientNotices.show(showing);
    }
}
