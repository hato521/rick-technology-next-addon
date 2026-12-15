package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.screen.ConsoleAppearance;
import cn.zzydd.ricktechnology.addon.holiday.Holiday;
import cn.zzydd.ricktechnology.addon.holiday.Holidays;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeMenu;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.client.ForgeHooksClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** A separate Forge GUI layer keeps the actual menu, cursor stack and server slot identity intact. */
final class HolidayGuide extends Screen {
    private static final String PREFIX="gui.rick_technology_addon.guide.";
    private final Holiday holiday;
    private final long window;
    private final UpgradeMenu menu;
    private final String key;
    private final List<List<FormattedCharSequence>> rows=new ArrayList<>();
    private int left,top,bookWidth,bookHeight;
    private static final String[] BOOK={
        "                ",
        "  #####  #####  ",
        " #ppppp##pppap# ",
        " #ppppppppppap# ",
        "#bppddppbpppapb#",
        "#bppppppbpppapb#",
        "#bppddppbpdddpb#",
        "#bppppppbpppppb#",
        "#bppdddpppdddpb#",
        "#bppppppbpppppb#",
        "#beeeeepppeeeeb#",
        "#edddddeeeddade#",
        " ######ded##aa# ",
        "       ###  aa  ",
        "            a   "
    };

    static final class Icon extends PanelIconButton {
        Icon(int x,int y,UpgradeMenu menu){
            super(x,y,20,18,Component.empty(),b->{
                var active=Holidays.client();
                if(active!=Holiday.NONE)
                    ForgeHooksClient.pushGuiLayer(Minecraft.getInstance(),new HolidayGuide(active,menu));
            });
        }
        void refresh(){
            // Reading the guide is available before installing any required modules.
            visible=active=Holidays.client()!=Holiday.NONE;
        }
        @Override protected net.minecraft.network.chat.MutableComponent createNarrationMessage(){return Component.translatable(PREFIX+"open");}
        @Override public void renderWidget(GuiGraphics g,int mx,int my,float partial){
            super.renderWidget(g,mx,my,partial);
            int x=getX()+2,y=getY()+(isHoveredOrFocused()?1:2);
            drawBook(g,x,y,Holidays.client());
            long step=(System.currentTimeMillis()/135)%18;
            if(step<6||isHoveredOrFocused()){
                int r=step==2||step==3||isHoveredOrFocused()?2:1;
                g.fill(x+13-r,y+1,x+14+r,y+2,0xffffe38b);
                g.fill(x+13,y+1-r,x+14,y+2+r,0xfffff7da);
            }
        }
    }
    private static int accent(Holiday h){
        return switch(h){
            case SPRING -> 0xffff8266;
            case APRIL -> 0xffffd45f;
            case HALLOWEEN -> 0xffffa15f;
            case CHRISTMAS -> 0xff8de0ad;
            default -> 0xff8edbff;
        };
    }
    private static void drawBook(GuiGraphics g,int x,int y,Holiday holiday){
        for(int row=0;row<BOOK.length;row++)for(int col=0;col<BOOK[row].length();col++){
            int c=switch(BOOK[row].charAt(col)){
                case '#' -> 0xff0e1e35;
                case 'p' -> 0xfffff4ce;
                case 'b' -> 0xff256b77;
                case 'd' -> 0xff80bcb5;
                case 'e' -> 0xff399e99;
                case 'a' -> accent(holiday);
                default -> 0;
            };
            if(c!=0)g.fill(x+col,y+row,x+col+1,y+row+1,c);
        }
    }

    private HolidayGuide(Holiday holiday,UpgradeMenu menu){
        super(Component.translatable(PREFIX+holiday.name().toLowerCase(Locale.ROOT)+".title"));
        this.holiday=holiday;
        this.window=Holidays.clientToken(holiday);
        this.menu=menu;
        key=PREFIX+holiday.name().toLowerCase(Locale.ROOT)+".";
    }
    @Override protected void init(){
        bookWidth=Math.min(288,width-12);
        rows.clear();
        bookHeight=57;
        int count=holiday==Holiday.APRIL?4:3;
        for(int i=1;i<=count;i++){
            var lines=font.split(Component.translatable(key+i),bookWidth-52);
            rows.add(lines);
            bookHeight+=Math.max(31,lines.size()*11+10);
        }
        left=(width-bookWidth)/2;
        top=(height-bookHeight)/2;
        addRenderableWidget(new PanelIconButton(left+bookWidth-27,top+8,19,19,Component.literal("×"),b->onClose()){});
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void onClose(){
        if(minecraft!=null && minecraft.screen==this) ForgeHooksClient.popGuiLayer(minecraft);
    }
    @Override public void tick(){
        if(minecraft.player==null || minecraft.player.containerMenu!=menu
                || Holidays.clientToken(holiday)!=window)onClose();
    }
    @Override public boolean mouseClicked(double x,double y,int button){
        if(x<left || y<top || x>=left+bookWidth || y>=top+bookHeight){onClose();return true;}
        return super.mouseClicked(x,y,button);
    }
    @Override public void render(GuiGraphics g,int mouseX,int mouseY,float partial){
        int x=left,y=top,r=x+bookWidth,b=y+bookHeight,a=accent(holiday);
        g.fill(0,0,width,height,0x99030c15);
        g.fill(x-1,y-1,r+2,b+3,0xc008101c);
        g.fill(x,y,r,b,0xff547a87);
        g.fill(x+1,y+1,r-1,b-1,ConsoleAppearance.glass()?0xf01a303e:0xff172b39);
        g.fill(x+2,y+2,x+5,b-2,a);
        g.fill(x+8,y+36,r-9,y+37,0xff40606a);
        drawBook(g,x+13,y+10,holiday);
        g.drawString(font,title,x+36,y+14,a,false);
        int yy=y+40;
        for(int i=0;i<rows.size();i++){
            var lines=rows.get(i);
            int h=Math.max(31,lines.size()*11+10),mid=yy+h/2;
            boolean tip=i==3;
            g.fill(x+14,mid-7,x+28,mid+7,tip?0xff295555:0xff284956);
            if(tip){
                // The bonus trick uses a small up arrow, rather than a fourth required step.
                for(int k=0;k<4;k++)g.fill(x+20-k,mid-5+k,x+22+k,mid-4+k,0xff8af3e2);
                g.fill(x+20,mid-1,x+22,mid+4,0xff8af3e2);
            }else g.drawString(font,Integer.toString(i+1),x+18,mid-4,a,false);
            int start=mid-(lines.size()*11)/2;
            for(var line:lines){g.drawString(font,line,x+36,start,tip?0xffa6f3e5:0xffedf6f3,false);start+=11;}
            yy+=h;
            if(i<rows.size()-1)g.fill(x+36,yy-1,r-14,yy,0xff314b59);
        }
        g.fill(x+14,b-11,r-14,b-10,0xff42606a);
        g.fill(x+14,b-11,x+34,b-10,a);
        super.render(g,mouseX,mouseY,partial);
    }
}
