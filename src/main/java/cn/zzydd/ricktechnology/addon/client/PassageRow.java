package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.citadel.trade.PassagePrices;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.network.FieldPassagePackets;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import java.util.List;
import java.util.Locale;

/**
 * Client-only projection of the seven visible vanilla rows. The service occupies
 * display index zero. No item, payment slot or sellable MerchantOffer is created in
 * MerchantMenu. The existing quote nonce is the only authority to request a passage.
 * Linked to PassageScreenMixin, PassageTooltipMixin and ClientTargetState.
 */
public final class PassageRow {
    public interface View {
        PassageRow rtaddon$passage();
        int rtaddon$scroll();
        void rtaddon$quote(PassageRow row);
    }
    private static final String KEY="message.rt.passage.";
    private final FieldPassagePackets.Quote quote;
    private final MerchantOffers display=new MerchantOffers();
    private final MerchantOffer service;
    private final ItemStack price;
    private final Component title;
    private final List<FormattedCharSequence> tip;
    private final boolean enabled;
    private boolean selected;
    private Component warning;
    private long lastConfirm=-20;

    public static void receive(FieldPassagePackets.Quote q) {
        if (!(Minecraft.getInstance().screen instanceof MerchantScreen screen)
                || screen.getMenu().containerId!=q.menu())return;
        // Resending a quote after reputation or policy changes invalidates the previous selection.
        ((View)screen).rtaddon$quote(new PassageRow(q,screen));
    }

    private PassageRow(FieldPassagePackets.Quote q, MerchantScreen screen) {
        quote=q;
        enabled=q.nonce()!=0&&q.state()==FieldPassagePackets.State.AVAILABLE;
        var fare=q.fare();
        var base=PassagePrices.base(q.child());
        price=base.copyWithCount(fare.count());
        service=new MerchantOffer(price,ItemStack.EMPTY,ItemStack.EMPTY,1,0,0F);
        display.add(service);
        title=Component.translatable(KEY+(q.city()?"home_button":"button"),FieldPassagePackets.describe(q.child(),fare.count()));
        var details=title.copy().withStyle(ChatFormatting.GREEN);
        if(enabled) {
            details.append(Component.literal("\n").append(Component.translatable(KEY+"select")).withStyle(ChatFormatting.YELLOW));
            details.append(Component.literal("\n").append(Component.translatable(KEY+(q.city()?"home_tip":"tip"),q.destination())).withStyle(ChatFormatting.WHITE));
            details.append(Component.literal("\n").append(Component.translatable(KEY+"pricing",base.getCount(),
                    Double.toString(fare.multiplier()),signed(fare.percent())+"%",signed(fare.adjustment()))).withStyle(ChatFormatting.GRAY));
        }else details.append(Component.literal("\n").append(Component.translatable(KEY+"locked."+q.state().name().toLowerCase(Locale.ROOT))).withStyle(ChatFormatting.RED));
        tip=Minecraft.getInstance().font.split(details,Math.min(272,Math.max(100,screen.width-24)));
    }

    private static String signed(int amount){return amount>0?"+"+amount:Integer.toString(amount);}

    /** Project a live list for painting, tips and scroll bounds only. Preserve row
     * instances when a resident changes stock, refresh on replacement or resize. */
    public MerchantOffers display(MerchantOffers stock) {
        boolean rebuild=display.size()!=stock.size()+1;
        if(!rebuild)for(int i=0;i<stock.size();i++)if(stock.get(i)!=display.get(i+1)){rebuild=true;break;}
        if(rebuild){display.clear();display.add(service);display.addAll(stock);}
        return display;
    }
    private static boolean clear(MerchantMenu menu){
        return menu.getCarried().isEmpty()&&!menu.getSlot(0).hasItem()&&!menu.getSlot(1).hasItem()&&!menu.getSlot(2).hasItem();
    }
    /** The native click handler has set shopItem. Only merchandise proceeds with its original index. */
    public boolean select(MerchantMenu menu,int index) {
        selected=false;
        warning=null;
        if(index!=0)return index<0||index>menu.getOffers().size();
        if(!enabled)warning=Component.translatable(KEY+"locked."+quote.state().name().toLowerCase(Locale.ROOT));
        else if(!clear(menu))warning=Component.translatable(KEY+"empty_inputs");
        else selected=true;
        return true;
    }
    private static boolean contains(double x,double y,int left,int top,int width,int height) {
        return x>=left&&x<left+width&&y>=top&&y<top+height;
    }

    /** Clicking the preview at the actual empty output slot is an order, not a
     * container click. Other items and mouse gestures keep their vanilla meaning. */
    public boolean confirm(MerchantMenu menu,double mx,double my,int button,int x,int y) {
        if(!selected||!enabled)return false;
        if(!clear(menu)){selected=false;return false;}
        var result=menu.getSlot(2);
        if(!contains(mx,my,x+result.x-4,y+result.y-4,24,24))return false;
        if(button==0) {
            var mc=Minecraft.getInstance();
            if(mc.player!=null&&mc.player.containerMenu==menu&&mc.player.tickCount-lastConfirm>=5){
                AddonNetwork.send(new FieldPassagePackets.Request(quote.menu(),quote.nonce()));
                lastConfirm=mc.player.tickCount;
            }
        }
        return true;
    }

    public void draw(MerchantMenu menu,GuiGraphics g,int x,int y,int scroll,int mx,int my) {
        var mc=Minecraft.getInstance();
        var font=mc.font;
        if(selected&&!clear(menu))selected=false;
        if(!selected&&warning!=null&&clear(menu)&&enabled)warning=null;
        g.pose().pushPose();
        try{
            g.pose().translate(0,0,126);
            if(scroll==0) {
                boolean hover=contains(mx,my,x+5,y+18,88,20);
                symbol(g,x+73,y+19,enabled,hover||selected);
            }
            if(!selected&&warning==null)return;
            var text=selected?Component.translatable(KEY+(quote.city()?"home_confirm":"confirm")):warning;
            int width=font.width(text);
            if(width<=160)g.drawString(font,text,x+188-width/2,y+21,selected?0xff12532a:0xff882322,false);
            else g.drawString(font,font.plainSubstrByWidth(text.getString(),156),x+110,y+21,0xff882322,false);
            if(!selected)return;
            var first=menu.getSlot(0);
            var result=menu.getSlot(2);
            g.renderFakeItem(price,x+first.x,y+first.y);
            g.renderItemDecorations(font,price,x+first.x,y+first.y);
            int ox=x+result.x,oy=y+result.y;
            boolean hover=contains(mx,my,ox-4,oy-4,24,24);
            symbol(g,ox,oy,true,hover);
        } finally {g.pose().popPose();}
    }
    // Draw only the return glyph. Dots leave the underlying vanilla slot (including
    // its own hover) untouched. The same 16-pixel design is used in both columns.
    private static final String[] GLYPH={
        ".........###....",
        ".......##lll##..",
        "......#lhhgggl#.",
        ".....#lhg##.gh#.",
        "....##gg#...#gl#",
        "...#w###....#gl#",
        "..#ww#####..#gh#",
        ".#wwwwwwww#.#gh#",
        "#wttttttwww##gh#",
        ".#ttt####ww##gl#",
        "..#tt#g#.#w##gl#",
        "...#t#lg#.#.gl#.",
        "....##hlg###gl#.",
        "......#ghllhg#..",
        ".......##ggg#...",
        ".........###...."
    };
    private static void symbol(GuiGraphics g,int x,int y,boolean enabled,boolean hot) {
        for(int v=0;v<GLYPH.length;v++){
            String line=GLYPH[v];
            for(int u=0;u<line.length();){
                char pixel=line.charAt(u);
                int end=u+1;
                while(end<line.length()&&line.charAt(end)==pixel)end++;
                if(pixel!='.'){
                    int color=switch(pixel){
                        case '#' -> 0xff18252a;
                        case 'w' -> 0xfffcffff;
                        case 't' -> enabled ? 0xffa6e1f1 : 0xffbcbcbc;
                        case 'h' -> !enabled?0xffc0c0c0:hot?0xfff5ffd8:0xffdcff8c;
                        case 'l' -> !enabled?0xff999999:hot?0xffacff53:0xff8ce93c;
                        default -> !enabled?0xff676767:hot?0xff40b542:0xff278839;
                    };
                    g.fill(x+u,y+v,x+end,y+v+1,color);
                }
                u=end;
            }
        }
    }
    public void tooltip(GuiGraphics g,int x,int y) {
        g.renderTooltip(Minecraft.getInstance().font,tip,x,y);
    }
    public void previewTip(MerchantMenu menu,GuiGraphics g,int x,int y,int mx,int my) {
        if(!selected)return;
        var first=menu.getSlot(0);var result=menu.getSlot(2);
        if(contains(mx,my,x+result.x-4,y+result.y-4,24,24)||contains(mx,my,x+first.x,y+first.y,16,16))
            tooltip(g,mx,my);
    }
}
