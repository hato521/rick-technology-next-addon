package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.screen.GlassControls;
import cn.zzydd.mcmod.rick_technology.client.screen.PortalConsole;
import cn.zzydd.mcmod.rick_technology.client.screen.ConsoleAppearance;
import cn.zzydd.mcmod.rick_technology.client.screen.GlassMaterial;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.network.ResearchPackets.*;
import cn.zzydd.ricktechnology.addon.research.Study;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeMenu;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.Mth;
import net.minecraftforge.client.ForgeHooksClient;

/** One layout for both console finishes. Nothing changes in inventory or in the study until server confirmation. */
public final class ResearchScreen extends Screen {
    private static final int AQUA=0xff88efdc, TEXT=0xffeef8fa, MUTED=0xffb3c9d4, GOLD=0xffffcf80;
    private static final int H=226;
    private static final int[] INK={0xff75ecbe,0xff8acbff,0xffffb777};
    private static final String PREFIX="research.rt.";
    private static Component tr(String key,Object... args){return Component.translatable(PREFIX+key,args);}
    private View view;
    private int x,y,w,selection=-1;
    private boolean sources,pending,closed,closingClick;
    private Button closeButton;
    private ManifestScreen.Sheet manifest;
    private int elapsed;
    private ResearchScreen(View data){super(tr("title"));view=data;}
    private boolean layered(){return view.from()==From.UPGRADE;}
    private boolean download(){return view.from()==From.LAB&&!view.study().has(Study.LAB);}
    private boolean reading(){return view.status()==Status.READING;}
    private boolean paid(int row){return view.study().choice(row)>0&&!view.study().free(row);}
    ManifestScreen.Sheet manifest(){return manifest;}

    static Button icon(int x,int y,UpgradeMenu menu){
        Button button=new PanelIconButton(x,y,16,16,Component.empty(),b->{
            if(menu.getCarried().isEmpty())
                AddonNetwork.send(new Request(0,0,Action.OPEN,menu.containerId,0));
        }){
            @Override protected net.minecraft.network.chat.MutableComponent createNarrationMessage(){return tr("title").copy();}
            @Override public void renderWidget(GuiGraphics g,int mx,int my,float ticks){
                active=menu.getCarried().isEmpty();
                boolean hot=isHovered()||isFocused()&&Minecraft.getInstance().getLastInputType().isKeyboard();
                int left=getX(),top=getY();
                // Keep exactly the gear dimensions and pointer-dependent glass lens. The 10px
                // microscope leaves at least three pixels of straight inset before the bezel.
                if(ConsoleAppearance.glass()){
                    GlassMaterial.panel(g,left,top,16,16,7,AQUA,active?(hot?.85f:.25f):0);
                }else{
                    g.fill(left,top,left+16,top+16,PortalConsole.INSET);
                    g.renderOutline(left,top,16,16,hot?PortalConsole.GLOW:
                            PortalConsole.EDGE);
                }
                microscope(g,left+3,top+3,active?AQUA:MUTED);
            }
        };
        button.setTooltip(Tooltip.create(tr("title")));
        return button;
    }
    static void receive(View data){
        var mc=Minecraft.getInstance();
        if(mc.player==null)return;
        if(data.status()==Status.OPENED){
            if(mc.screen instanceof ResearchScreen old)old.dismiss(false);
            if(data.from()==From.UPGRADE){
                if(mc.screen instanceof UpgradeScreen screen && screen.getMenu().containerId==data.menu())
                    ForgeHooksClient.pushGuiLayer(mc,new ResearchScreen(data));
            }else if(mc.screen==null && mc.player.containerMenu==mc.player.inventoryMenu){
                mc.setScreen(new ResearchScreen(data));
            }
            return;
        }
        if(!(mc.screen instanceof ResearchScreen s)||s.view.session()!=data.session()||s.view.revision()>=data.revision())return;
        if(data.status()==Status.EXPIRED){s.dismiss(false);return;}
        s.view=data;s.pending=false;s.elapsed=0;
        if(data.status()==Status.FINISHED){
            s.dismiss(false);
            mc.player.displayClientMessage(tr("status.ok"),true);
            return;
        }
        if(data.status()!=Status.CONFIG){s.selection=-1;s.sources=false;}
        s.rebuildWidgets();
    }
    public static void book(int index){
        // Use the read-only vanilla reader so localization, keybindings and page controls stay native.
        Minecraft.getInstance().setScreen(new BookViewScreen(new BookViewScreen.BookAccess(){
            public int getPageCount(){return 2;}
            public FormattedText getPageRaw(int page){
                if(page<0||page>=2)return Component.empty();
                return tr("page."+index+"."+page);
            }
        }));
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void tick(){
        elapsed++;
        if(minecraft.player==null||!minecraft.player.isAlive()||minecraft.player.containerMenu.containerId!=view.menu())
            dismiss(true);
    }
    private void dismiss(boolean notify){
        if(closed)return;
        closed=true;
        if(notify&&minecraft!=null&&minecraft.getConnection()!=null)
            AddonNetwork.send(new Request(view.session(),view.revision(),Action.CLOSE,0,0));
        if(minecraft!=null&&minecraft.screen==this){
            if(layered())ForgeHooksClient.popGuiLayer(minecraft);else minecraft.setScreen(null);
        }
    }
    // Complete the close gesture in this layer, including the release. A drag out cancels it.
    @Override public boolean mouseClicked(double mx,double my,int button){
        if(button==0 && closeButton.isMouseOver(mx,my)){
            closingClick=true;
            return true;
        }
        return super.mouseClicked(mx,my,button)||layered();
    }
    @Override public boolean mouseReleased(double mx,double my,int button){
        if(button==0 && closingClick){
            closingClick=false;
            if(closeButton.isMouseOver(mx,my)){
                closeButton.playDownSound(minecraft.getSoundManager());
                closeButton.onPress();
            }
            return true;
        }
        return super.mouseReleased(mx,my,button)||layered();
    }
    @Override public boolean mouseScrolled(double mx,double my,double delta){
        if(manifest!=null){manifest.scroll(mx,my,delta);return true;}
        return layered()||super.mouseScrolled(mx,my,delta);
    }
    @Override public boolean keyPressed(int key,int scan,int modifiers){
        return manifest!=null&&manifest.key(key)||super.keyPressed(key,scan,modifiers);
    }
    @Override public void onClose(){
        if(selection>=0||sources||manifest!=null){back();return;}
        dismiss(true);
    }
    private void back(){selection=-1;sources=false;manifest=null;rebuildWidgets();}
    private void send(Action action,int index,int value){
        if(pending||closed)return;
        pending=true;AddonNetwork.send(new Request(view.session(),view.revision(),action,index,value));
    }
    private Button control(int dx,int dy,int width,Component title,Runnable action){
        Button.OnPress press=b->action.run();
        if(ConsoleAppearance.glass())return addRenderableWidget(GlassControls.button(x+dx,y+dy,width,19,title,press));
        return addRenderableWidget(new PanelIconButton(x+dx,y+dy,width,19,title,press){});
    }
    @Override protected void init(){
        // Keep the actual study session visible to expiry, menu and close checks, including
        // when this screen is itself a Forge layer over the six-slot upgrade menu.
        if(manifest!=null){
            closeButton=manifest.layout(width,height,this::addRenderableWidget,this::back,true);
            return;
        }
        w=Math.min(372,width-10);x=(width-w)/2;y=(height-H)/2;
        closeButton=control(w-28,7,19,Component.literal("×"),()->dismiss(true));
        if(download()){
            if(!reading())control((w-154)/2,176,154,tr("download"),()->send(Action.DOWNLOAD,0,0));
            return;
        }
        if(sources){control((w-116)/2,192,116,tr("back"),this::back);return;}
        if(selection>=0){
            int row=selection/2;
            boolean clear=view.study().choice(row)==selection%2+1;
            int value=clear?0:selection%2+1;
            boolean hasPoint=view.study().choice(row)>0||view.study().points()>0;
            boolean canPay=!paid(row)||view.erasers()>0;
            control(12,193,(w-31)/2,tr("back"),this::back);
            Button confirm=control(19+(w-31)/2,193,(w-31)/2,
                    tr(clear?"clear":view.study().choice(row)>0?"replace":"confirm"),
                    ()->send(Action.CHOOSE,row,value));
            confirm.active=hasPoint&&canPay;
            return;
        }
        Study state=view.study();
        for(int i=0;i<6;i++)addRenderableWidget(new Option(i));
        int third=(w-32)/3;
        control(10,177,third,tr("how"),()->{sources=true;rebuildWidgets();});
        control(16+third,177,third,ManifestScreen.caption(),()->{
            if(!pending){manifest=new ManifestScreen.Sheet();rebuildWidgets();}
        }).setTooltip(Tooltip.create(ManifestScreen.hint()));
        var auto=control(22+third*2,177,w-32-third*2,tr(state.choice(1)==1?
                state.automatic()?"auto.on":"auto.off":"auto.locked"),()->send(Action.TOGGLE,0,0));
        auto.active=state.choice(1)==1;
        auto.setTooltip(Tooltip.create(tr("auto.tip")));
    }
    private final class Option extends PanelIconButton {
        private final int id;
        Option(int id){
            super(ResearchScreen.this.x+10+(id%2)*((ResearchScreen.this.w-54)/2+34),
                    ResearchScreen.this.y+36+(id/2)*46,(ResearchScreen.this.w-54)/2,41,
                    Component.empty(),b->{selection=id;rebuildWidgets();});
            this.id=id;
        }
        @Override protected net.minecraft.network.chat.MutableComponent createNarrationMessage(){return tr("skill."+id).copy();}
        @Override public void renderWidget(GuiGraphics g,int mx,int my,float partial){
            int dx=getX(),dy=getY(),color=INK[id/2],right=dx+getWidth();
            boolean picked=view.study().choice(id/2)==1+id%2;
            int left=dx+30;
            if(ConsoleAppearance.glass()){
                float radius=11f;
                boolean hot=isHovered()||isFocused()&&minecraft.getLastInputType().isKeyboard();
                GlassMaterial.panel(g,dx,dy,getWidth(),getHeight(),radius,color,hot?.67f:picked?.32f:.08f);
                // The inset tint and edge follow one concentric arc. Nothing extends past the outer lens.
                if(picked)GlassControls.surface(g,dx+1.25f,dy+1.25f,getWidth()-2.5f,getHeight()-2.5f,radius-1.25f,
                        tint(color,0xd0),tint(color,0x32),tint(color,0x1c));
            }else{
                super.renderWidget(g,mx,my,partial);
                if(picked){
                    g.fill(dx+3,dy+3,right-3,dy+getHeight()-3,tint(color,0x33));
                    g.fill(dx+2,dy+3,dx+4,dy+getHeight()-3,color);
                }
            }
            if(picked){
                g.fill(right-14,dy+9,right-11,dy+12,color);
                g.fill(right-11,dy+11,right-8,dy+14,color);
                g.fill(right-9,dy+8,right-7,dy+12,color);
                g.fill(right-7,dy+6,right-5,dy+10,color);
            }
            glyph(g,dx+9,dy+13,id,color);
            label(g,tr("skill."+id),left,dy+8,right-left-15,picked?color:TEXT);
            label(g,tr("brief."+id),left,dy+23,right-left-5,picked?0xffdefff4:0xffdeebf1);
        }
    }
    private static void microscope(GuiGraphics g,int x,int y,int color){
        g.fill(x+1,y,x+5,y+1,color);
        g.fill(x+2,y+1,x+3,y+7,color);
        g.fill(x+2,y+6,x+8,y+7,color);
        g.fill(x+5,y+3,x+9,y+4,color);
        g.fill(x+6,y+4,x+8,y+5,color);
        g.fill(x+7,y+7,x+8,y+9,color);
        g.fill(x+1,y+9,x+9,y+10,color);
    }
    // Not a button: opposite arrowheads bracket "or" for each mutually exclusive pair.
    private void choiceMark(GuiGraphics g,int row){
        int cx=x+10+(w-54)/2+17, cy=y+56+row*46;
        int color=INK[row];
        for(int side=-1;side<=1;side+=2){
            int tip=cx+side*14;
            g.fill(Math.min(tip,cx+side*8),cy,Math.max(tip,cx+side*8)+1,cy+1,color);
            for(int i=1;i<=3;i++){
                int u=tip-side*i;
                g.fill(u,cy-i,u+1,cy-i+1,color);
                g.fill(u,cy+i,u+1,cy+i+1,color);
            }
        }
        g.drawCenteredString(font,tr("or"),cx,cy-4,TEXT);
    }
    private static int tint(int color,int alpha){return (color&0xffffff)|(alpha<<24);}
    private static final String[][] MARKS={
        {"1100110","0110011","0011001","0001100","0011001","0110011","1100110"},
        {"0001000","0001000","0101010","0011100","0001000","1000001","1111111"},
        {"0100110","1001100","1011001","1011111","1000111","0011010","0110000"},
        {"0110000","1001000","1001110","1011011","0111101","0001001","0000110"},
        {"0001000","0101010","0011100","1111111","0011100","0101010","0001000"},
        {"0001000","0011100","0101010","0001000","1111111","1000001","1111111"},
        {"0111000","0010000","0010111","0100010","0111100","1000010","1111111"}
    };
    private static void glyph(GuiGraphics g,int x,int y,int id,int color){
        for(int i=0;i<7;i++)for(int j=0;j<7;j++)
            if(MARKS[id][i].charAt(j)=='1')g.fill(x+2*j,y+2*i,x+2*j+2,y+2*i+2,color);
    }
    private void label(GuiGraphics g,Component t,int ax,int ay,int width,int color){
        float k=Math.min(1f,(float)width/Math.max(1,font.width(t)));
        g.pose().pushPose();g.pose().translate(ax,ay+4*(1-k),0);g.pose().scale(k,k,1);
        g.drawString(font,t,0,0,color,false);g.pose().popPose();
    }
    private void paragraph(GuiGraphics g,Component t,int dx,int dy,int width,int color){
        for(var line:font.split(t,width)){
            g.drawString(font,line,x+dx,y+dy,color,false);dy+=12;
        }
    }
    private static String duration(int ticks){
        return java.math.BigDecimal.valueOf(ticks*5L,2).stripTrailingZeros().toPlainString();
    }
    // 仅在研究点来源页读取本人当趟快照。已获得的研究点即使花掉或洗点也不会重新显示任务。
    private void survey(GuiGraphics g,int by,boolean done){
        if(done){
            label(g,tr("survey.done"),x+72,y+by+3,w-87,TEXT);
            return;
        }
        var trip=UniverseHud.current();
        var traits=trip==null?null:trip.traits();
        int visits=traits!=null&&traits.contains("SurveyVisits",net.minecraft.nbt.Tag.TAG_BYTE)
                ? traits.getByte("SurveyVisits") : -1;
        label(g,tr(visits==7?"survey.pending":"todo"),x+22,y+by+3,45,visits==7?GOLD:MUTED);
        if(visits<0||visits>7){
            paragraph(g,tr("source.2"),72,by+3,w-87,TEXT);
            return;
        }
        label(g,Component.literal(Integer.bitCount(visits)+" / 3"),x+22,y+by+16,45,AQUA);
        if(visits==7){
            // 可能已在别的宇宙集齐，不把本趟成果误标为当前宇宙的三次到访。
            label(g,tr("survey.ready"),x+72,y+by+3,w-87,AQUA);
            label(g,tr("survey.submit"),x+72,y+by+16,w-87,TEXT);
            return;
        }
        label(g,tr("survey.trip",traits.getString("ScreenAddress")),x+72,y+by+3,w-87,TEXT);
        int step=(w-87)/3;
        for(int i=0;i<3;i++){
            int left=x+72+i*step,top=y+by+16;
            boolean reached=(visits&(1<<i))!=0;
            int color=reached?AQUA:MUTED;
            g.fill(left,top,left+8,top+8,color);
            g.fill(left+1,top+1,left+7,top+7,0xff1a2934);
            if(reached){
                for(int n=0;n<3;n++)g.fill(left+1+n,top+3+n,left+2+n,top+4+n,AQUA);
                for(int n=1;n<4;n++)g.fill(left+3+n,top+5-n,left+4+n,top+6-n,AQUA);
            }
            label(g,tr("survey."+i),left+12,top,step-15,color);
        }
    }

    private void head(GuiGraphics g){
        if(!GlassControls.standalone(g,x,y,w,H,0xff61c9bb)){
            g.fill(0,0,width,height,0xb0081016);
            PanelTheme.draw(g,x,y,w,H);
        }
        glyph(g,x+12,y+9,6,AQUA);
        label(g,title,x+33,y+12,w/2-36,AQUA);
        Component points=tr("points",view.study().points(),view.study().total());
        label(g,points,x+w-38-Math.min(w/2-40,font.width(points)),y+12,w/2-40,TEXT);
        g.fill(x+11,y+29,x+w-11,y+30,0x88589d9e);
    }
    @Override public void render(GuiGraphics g,int mouseX,int mouseY,float partial){
        if(manifest!=null){
            manifest.render(g,mouseX,mouseY);
            super.render(g,mouseX,mouseY,partial);
            return;
        }
        head(g);
        if(download()){
            glyph(g,x+20,y+50,6,AQUA);
            label(g,tr("lab"),x+43,y+52,w-65,AQUA);
            paragraph(g,tr("lab.detail"),20,82,w-40,TEXT);
            g.fill(x+20,y+148,x+w-20,y+151,0xff27465a);
            if(reading()){
                int length=Mth.clamp((w-40)*elapsed/30,0,w-40);
                g.fill(x+20,y+148,x+20+length,y+151,AQUA);
                g.drawCenteredString(font,tr("reading"),x+w/2,y+177,AQUA);
            }
        }else if(sources){
            for(int i=0;i<3;i++){
                boolean done=view.study().has(1<<i);
                int by=42+i*39;
                int color=done?AQUA:PanelTheme.ACCENT;
                if(ConsoleAppearance.glass())GlassControls.surface(g,x+13,y+by,3,29,1.5f,color,color,color);
                else g.fill(x+13,y+by,x+16,y+by+29,color);
                if(i!=2||done)label(g,tr(done?"done":"todo"),x+22,y+by+3,45,done?AQUA:MUTED);
                if(i==2)survey(g,by,done);
                else paragraph(g,tr("source."+i),72,by+3,w-87,TEXT);
            }
            paragraph(g,tr("source.tip"),14,161,w-28,GOLD);
        }else if(selection>=0){
            int row=selection/2;
            glyph(g,x+16,y+43,selection,INK[row]);
            label(g,tr("skill."+selection),x+39,y+46,w-54,INK[row]);
            Component details=selection==4 ? view.normalLayerTicks()==0 ? tr("cooling.off")
                    : tr("detail.4",duration(view.normalLayerTicks()),duration(view.fastLayerTicks()))
                    : tr("detail."+selection,view.chance(),view.seconds(),view.heatSeconds());
            paragraph(g,details,16,70,w-32,TEXT);
            boolean clear=view.study().choice(row)==selection%2+1;
            String tip=view.study().choice(row)==0?view.study().points()>0?"spend":"need.point":
                    paid(row)?view.erasers()>0?"spend.eraser":"need.eraser":"spend.free";
            g.fill(x+14,y+141,x+w-14,y+142,0x995f98a6);
            label(g,tr(clear?"ask.clear":view.study().choice(row)==0?"ask.learn":"ask.swap"),x+16,y+150,w-32,AQUA);
            label(g,tr(tip,view.erasers()),x+16,y+167,w-32,GOLD);
        }else{
            for(int row=0;row<3;row++)choiceMark(g,row);
            String hint=switch(view.status()){
                case OPENED -> view.from()==From.ERASER?"eraser.use":"hint";
                case OK, LEARNED, NO_POINT, BUSY, MOVING, NO_ERASER, CHANGED -> "status."+view.status().name().toLowerCase(Locale.ROOT);
                default -> "hint";
            };
            int remaining=Math.max(0,view.cooldown()-elapsed);
            boolean charge=view.study().choice(1)!=0 && remaining>0 && view.status()==Status.OPENED;
            label(g,charge?tr("capacitor",(remaining+19)/20):tr(hint),x+12,y+205,w-24,
                    charge||view.status()==Status.BUSY||view.status()==Status.MOVING||view.status()==Status.NO_ERASER?GOLD:MUTED);
        }
        super.render(g,mouseX,mouseY,partial);
    }
}
