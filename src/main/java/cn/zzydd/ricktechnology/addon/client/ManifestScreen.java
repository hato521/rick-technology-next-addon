package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.screen.ConsoleAppearance;
import cn.zzydd.mcmod.rick_technology.client.screen.GlassControls;
import cn.zzydd.ricktechnology.addon.network.CustomsPackets;
import cn.zzydd.ricktechnology.addon.network.CustomsPackets.Page;
import cn.zzydd.ricktechnology.addon.network.CustomsPackets.Row;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraftforge.registries.ForgeRegistries;
import org.lwjgl.glfw.GLFW;

/** The seal and ResearchScreen share this sheet. Only the explicit action sends a server
 * ticket. Refresh, pagination and resizing never change the traveller's declaration. */
public final class ManifestScreen extends Screen {
    private final Sheet sheet=new Sheet();
    private final Level level=Minecraft.getInstance().level;
    private ManifestScreen(){super(caption());}
    private static Component tr(String key,Object... args){return Component.translatable("manifest.rt."+key,args);}
    static Component caption(){return tr("title");}
    static Component hint(){return tr("hint");}

    public static void openSeal(){
        var mc=Minecraft.getInstance();
        if(mc.screen==null&&mc.player!=null&&mc.player.isAlive()&&mc.player.containerMenu==mc.player.inventoryMenu)
            mc.setScreen(new ManifestScreen());
    }
    public static void receive(Page page){
        var screen=Minecraft.getInstance().screen;
        Sheet sheet=screen instanceof ManifestScreen seal?seal.sheet:
                screen instanceof ResearchScreen study?study.manifest():null;
        if(sheet!=null&&sheet.waiting)sheet.accept(page);
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void tick(){
        if(minecraft.player==null||!minecraft.player.isAlive()||minecraft.level!=level||
                minecraft.player.containerMenu!=minecraft.player.inventoryMenu)onClose();
    }
    @Override protected void init(){sheet.layout(width,height,this::addRenderableWidget,this::onClose,false);}
    @Override public boolean mouseScrolled(double mx,double my,double amount){sheet.scroll(mx,my,amount);return true;}
    @Override public boolean keyPressed(int key,int scan,int modifiers){
        return sheet.key(key)||super.keyPressed(key,scan,modifiers);
    }
    @Override public void render(GuiGraphics g,int mx,int my,float partial){
        sheet.render(g,mx,my);
        super.render(g,mx,my,partial);
    }

    static final class Sheet {
        private static final int INK=0xffeef8fa, MUTED=0xffb3cad5, MINT=0xff88efdc, RISK=0xffffbb70;
        private static final int ROW=21, TOP=60, PAGE=CustomsPackets.SIZE;
        private final Font font=Minecraft.getInstance().font;
        private int x,y,w,h,visible,offset,addedWidth,keptWidth;
        private Button refresh,previous,next,close,backButton,declare;
        private int viewport;
        private Page data;
        private boolean waiting,reverse,pointing;
        private int initialMouseX,initialMouseY;
        private long started;
        private String state;
        private Component rates;

        Button layout(int width,int height,Consumer<Button> add,Runnable back,boolean embedded){
            viewport=height;
            w=Math.min(width-10,388);
            x=(width-w)/2;
            fit();
            close=button(w-28,7,19,Component.literal("×"),back);
            close.setTooltip(Tooltip.create(embedded?CommonComponents.GUI_BACK:CommonComponents.GUI_DONE));
            add.accept(close);
            add.accept(refresh=button(w-96,7,63,tr("refresh"),this::reload));
            refresh.setTooltip(Tooltip.create(hint()));
            add.accept(backButton=button(11,h-28,68,embedded?CommonComponents.GUI_BACK:CommonComponents.GUI_DONE,back));
            add.accept(declare=button(w-103,h-54,92,tr("declare"),this::change));
            add.accept(previous=button(w-127,h-28,25,Component.literal("<"),()->turn(-1)));
            add.accept(next=button(w-36,h-28,25,Component.literal(">"),()->turn(1)));
            previous.setTooltip(Tooltip.create(tr("previous")));
            next.setTooltip(Tooltip.create(tr("next")));
            if(state==null)reload(); // resizing or a study revision must not rescan the inventory
            offset=Math.min(offset,maxOffset());
            updateButtons();
            return close;
        }
        // Short trips should not leave a twelve-row glass panel over the whole view.
        // Keep the height stable across pages, including the last partial page.
        private void fit(){
            int capacity=Mth.clamp((viewport-156)/ROW,3,12);
            visible=Mth.clamp(data==null?3:data.total(),3,capacity);
            h=146+visible*ROW;
            y=(viewport-h)/2;
        }
        private Button button(int dx,int dy,int width,Component label,Runnable action){
            Button.OnPress press=b->action.run();
            return ConsoleAppearance.glass()?GlassControls.button(x+dx,y+dy,width,19,label,press):
                    new PanelIconButton(x+dx,y+dy,width,19,label,press){};
        }
        private void change(){
            if(waiting||!declare.active||data==null||data.control().ticket()==0)return;
            request(false);
            state=data.control().declared()?"withdrawing":"filing";
            CustomsPackets.change(data.control().ticket());
        }
        private void reload(){
            if(waiting)return;
            request(false);
            CustomsPackets.refresh();
        }
        private void request(boolean last){
            waiting=true;reverse=last;started=Util.getMillis();state="loading";
            updateButtons();
        }
        private void turn(int delta){
            if(waiting||!ready())return;
            int page=data.page()+delta;
            if(page<0||page>=pages())return;
            request(delta<0);
            CustomsPackets.request(page);
        }
        private void accept(Page page){
            data=page;waiting=false;pointing=false;initialMouseX=Integer.MIN_VALUE;
            fit();
            close.setY(y+7);refresh.setY(y+7);declare.setY(y+h-54);
            backButton.setY(y+h-28);previous.setY(y+h-28);next.setY(y+h-28);
            state=switch(page.status()){
                case "ok" -> page.rows().isEmpty()?"empty":"ok";
                case "inactive","busy","expired" -> page.status();
                default -> "invalid";
            };
            rates=tr("rates",percent(page.chance()),percent(page.loss()));
            // 4,096 legal roots and children can represent several trillion units.
            // Borrow space from names (fully visible on hover) only on pages that need it.
            addedWidth=55;keptWidth=72;
            for(Row row:page.rows()){
                addedWidth=Math.max(addedWidth,font.width("+"+row.added()));
                keptWidth=Math.max(keptWidth,font.width(value(row)));
            }
            addedWidth=Math.min(84,addedWidth);
            keptWidth=Math.min(107,keptWidth);
            offset=reverse?maxOffset():0;
            updateButtons();
        }
        private static String percent(double value){
            if(value>0&&value<0.0001)return "<0.01%";
            if(value<1&&value>0.9999)return ">99.99%";
            return BigDecimal.valueOf(Math.round(value*10000),2).stripTrailingZeros().toPlainString()+"%";
        }
        private boolean ready(){return "ok".equals(state);}
        private int pages(){return (data.total()+PAGE-1)/PAGE;}
        private int maxOffset(){return ready()?Math.max(0,data.rows().size()-visible):0;}
        private void updateButtons(){
            refresh.active=!waiting;
            declare.visible=ready()||"empty".equals(state);
            declare.active=declare.visible&&data!=null&&data.control().ticket()!=0;
            if(declare.visible){
                boolean withdraw=data.control().declared();
                declare.setMessage(tr(withdraw?"withdraw":"declare"));
                declare.setTooltip(Tooltip.create(tr(withdraw?"withdraw.tip":"declare.tip")));
            }
            previous.visible=next.visible=data!=null&&data.total()>PAGE;
            previous.active=ready()&&data.page()>0;
            next.active=ready()&&data.page()+1<pages();
        }
        private void move(int direction){
            if(!ready())return;
            int to=Mth.clamp(offset+direction,0,maxOffset());
            if(to==offset)turn(Integer.signum(direction));
            else offset=to;
        }
        void scroll(double mx,double my,double amount){
            if(mx>=x&&mx<x+w&&my>=y&&my<y+h&&amount!=0)move(amount<0?1:-1);
        }
        boolean key(int key){
            switch(key){
                case GLFW.GLFW_KEY_PAGE_UP -> move(-visible);
                case GLFW.GLFW_KEY_PAGE_DOWN -> move(visible);
                case GLFW.GLFW_KEY_HOME -> offset=0;
                case GLFW.GLFW_KEY_END -> offset=maxOffset();
                default -> {return false;}
            }
            return true;
        }

        void render(GuiGraphics g,int mx,int my){
            if(waiting&&Util.getMillis()-started>10000){
                waiting=false;state="timeout";updateButtons();
            }
            if(!GlassControls.standalone(g,x,y,w,h,0xff61c9bb)){
                g.fill(0,0,g.guiWidth(),g.guiHeight(),0xb0081016);
                PanelTheme.draw(g,x,y,w,h);
            }
            icon(g,x+13,y+9);
            text(g,caption(),32,12,104,MINT);
            Level level=Minecraft.getInstance().level;
            String location=level==null?null:UniverseNames.label(level.dimension().location());
            if(location!=null)right(g,Component.literal(location),w-103,12,w-243,MUTED);
            g.fill(x+11,y+29,x+w-11,y+30,0x88589d9e);
            if(declare.visible)declaration(g);
            if(!ready()){
                int middle=y+(h-24)/2;
                g.drawCenteredString(font,tr(state),x+w/2,middle-12,
                        state.equals("invalid")||state.equals("expired")||state.equals("timeout")?RISK:MINT);
                centered(g,tr(state+".detail"),w/2,middle-y+6,w-32,MUTED);
                return;
            }
            text(g,rates,13,35,w-108,INK);
            right(g,tr("total",data.total()),w-14,35,88,MINT);
            int kept=w-20,added=kept-keptWidth-7;
            text(g,tr("item"),15,49,added-addedWidth-20,MUTED);
            right(g,tr("added"),added,49,addedWidth,MUTED);
            right(g,tr("kept"),kept,49,keptWidth,MUTED);
            // The cursor starts in the middle of a newly opened sheet. Do not cover
            // the very counts the player came to check until they move the pointer.
            if(initialMouseX==Integer.MIN_VALUE){initialMouseX=mx;initialMouseY=my;}
            else if(mx!=initialMouseX||my!=initialMouseY)pointing=true;
            Row hovered=null;
            int index=0;
            for(int i=0;i<visible&&i+offset<data.rows().size();i++){
                int top=y+TOP+ROW*i;
                boolean hot=pointing&&mx>=x+10&&mx<x+w-14&&my>=top&&my<top+ROW;
                Row row=data.rows().get(i+offset);
                int number=data.page()*PAGE+i+offset+1;
                drawRow(g,top,row,number,hot,added,kept);
                if(hot){hovered=row;index=number;}
            }
            if(maxOffset()>0){
                int track=visible*ROW-2,bar=track*visible/data.rows().size();
                int start=y+TOP+1,thumb=start+(track-bar)*offset/maxOffset();
                g.fill(x+w-12,start,x+w-10,start+track,0x607191a2);
                g.fill(x+w-12,thumb,x+w-10,thumb+bar,MINT);
            }
            int first=data.page()*PAGE+offset+1;
            text(g,tr("risk"),12,h-82,w-24,RISK);
            text(g,tr("estimate"),12,h-70,w-24,MUTED);
            if(pages()>1){
                centered(g,tr("range",first,Math.min(first+visible-1,data.total()),data.total()),(w-48)/2,h-23,w-212,MUTED);
                centered(g,Component.literal((data.page()+1)+" / "+pages()),w-69,h-23,60,INK);
            }else if(data.total()>visible){
                right(g,tr("range",first,Math.min(first+visible-1,data.total()),data.total()),w-14,h-23,w-106,MUTED);
            }else right(g,tr(data.control().declared()?"priority":"hands"),w-14,h-23,w-106,MUTED);
            if(hovered!=null)tooltip(g,mx,my,hovered,index);
        }
        private void declaration(GuiGraphics g){
            var c=data.control();
            boolean missing=c.mode().equals("absent")||c.mode().equals("unarmed")||c.mode().equals("unsupported");
            int color=missing?RISK:c.declared()?MINT:INK;
            g.fill(x+12,y+h-58,x+w-12,y+h-57,0x88589d9e);
            int left=13;
            if(!c.sample().isEmpty()){
                g.renderItem(c.sample(),x+left,y+h-53);
                left+=21;
            }
            var name=c.sample().isEmpty()?tr("unknown"):c.sample().getHoverName();
            String label=tr("state."+c.mode(),name).getString();
            int room=w-left-110;
            if(font.width(label)>room)label=font.plainSubstrByWidth(label,room-font.width("…"))+"…";
            text(g,Component.literal(label),left,h-49,room,color);
        }
        private static void icon(GuiGraphics g,int x,int y){
            g.renderOutline(x,y+2,13,13,MINT);
            g.fill(x+4,y,x+9,y+4,MINT);
            for(int i=0;i<3;i++)g.fill(x+3,y+6+2*i,x+(i==2?8:10),y+7+2*i,MINT);
        }
        // The server supplies loss for a hit without the seal. Show the projected final
        // amount, counting the one retained item once, and never hint at the actual roll.
        private boolean sealed(Row row){return row.selected()&&row.loss()>0&&data.chance()>0;}
        private long retained(Row row){
            return data.chance()==0?row.added():row.added()-row.loss()+(sealed(row)?1:0);
        }
        private Component value(Row row){
            long remaining=retained(row);
            return sealed(row)?tr("sealed",remaining):Component.literal((remaining==0?"!  ":"")+remaining);
        }
        private void drawRow(GuiGraphics g,int top,Row row,int number,boolean hot,int added,int kept){
            long remaining=retained(row);
            boolean seal=sealed(row);
            int color=seal?MINT:remaining==0?RISK:INK;
            int bg=hot?0x426fbeb6:seal?0x2935c79e:remaining==0?0x2bc97d43:(number&1)==1?0x3412222c:0x2112222c;
            if(ConsoleAppearance.glass())GlassControls.surface(g,x+10,top,w-25,ROW-1,5,hot?0x657edad6:0x1c91b7bf,bg,bg);
            else g.fill(x+10,top,x+w-15,top+ROW-1,bg);
            int dy=top-y+6;
            right(g,Component.literal(String.valueOf(number)),35,dy,23,MUTED);
            g.renderItem(row.sample(),x+39,top+2);
            String name=row.sample().getHoverName().getString();
            int room=Math.max(13,added-addedWidth-65);
            if(font.width(name)>room)name=font.plainSubstrByWidth(name,room-font.width("..."))+"...";
            g.drawString(font,name,x+59,top+6,INK,false);
            right(g,Component.literal("+"+row.added()),added,dy,addedWidth,INK);
            right(g,value(row),kept,dy,keptWidth,color);
        }
        private void tooltip(GuiGraphics g,int mx,int my,Row row,int number){
            var lines=new ArrayList<Component>();
            lines.add(Component.literal("#"+number+"  ").withStyle(ChatFormatting.GRAY).append(row.sample().getHoverName()));
            lines.add(Component.literal(String.valueOf(ForgeRegistries.ITEMS.getKey(row.sample().getItem()))).withStyle(ChatFormatting.DARK_GRAY));
            lines.add(tr("detail",row.added(),row.added()-retained(row)));
            lines.add(tr("after",retained(row)));
            if(sealed(row))lines.add(tr("seal.tip").copy().withStyle(ChatFormatting.AQUA));
            else if(retained(row)==0){
                lines.add(tr("loss.tip").copy().withStyle(ChatFormatting.GOLD));
                lines.add(tr(data.control().declared()?"priority":"hands").copy().withStyle(ChatFormatting.GRAY));
            }
            g.renderComponentTooltip(font,lines,mx,my);
        }
        private void centered(GuiGraphics g,Component t,int center,int dy,int limit,int color){
            text(g,t,center-Math.min(font.width(t),limit)/2,dy,limit,color);
        }
        private void right(GuiGraphics g,Component t,int edge,int dy,int limit,int color){
            text(g,t,edge-Math.min(font.width(t),limit),dy,limit,color);
        }
        private void text(GuiGraphics g,Component t,int dx,int dy,int limit,int color){
            float scale=Math.min(1f,(float)limit/Math.max(1,font.width(t)));
            g.pose().pushPose();
            g.pose().translate(x+dx,y+dy+4*(1-scale),0);g.pose().scale(scale,scale,1);
            g.drawString(font,t,0,0,color,false);
            g.pose().popPose();
        }
    }
}
