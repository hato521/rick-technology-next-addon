/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code upgrade/ModuleStore.java}、{@code client/PanelTheme.java}、{@code upgrade/UpgradeMenu.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code client/ClientEvents.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.screen.PortalConsole;
import cn.zzydd.mcmod.rick_technology.client.screen.GlassControls;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.ricktechnology.addon.upgrade.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/** The native generator's 260-wide panel, slot palette and inventory geometry; own gun-backed menu. */
public final class UpgradeScreen extends AbstractContainerScreen<UpgradeMenu> {
    private PortalConsole frame;
    private Button universe;
    private WeaponModeButton modeButton;
    private WeaponToggleButton toggleButton;
    private HolidayGuide.Icon guide;
    private Button research;
    private double modeScroll;
    private final UpgradeGear gear;
    private boolean returnRequested;
    private boolean administrator;
    public UpgradeScreen(UpgradeMenu menu,Inventory inventory,Component title) {
        super(menu,inventory,title);gear=new UpgradeGear(menu);imageWidth=UpgradeMenu.WIDTH;imageHeight=UpgradeMenu.HEIGHT;
        inventoryLabelX=9;inventoryLabelY=UpgradeMenu.INVENTORY_Y-11;
    }
    @Override protected void init() {
        var tier=menu.gun().getItem() instanceof PortalGunItem gun?gun.tier():PortalGunTier.RICK;
        frame=PortalConsole.open(this,menu.hand(),tier,()->PortalGunData.fluid(menu.gun()),()->PortalGunData.energy(menu.gun()));
        super.init();
        leftPos=frame.bodyX+(frame.bodyWidth-imageWidth)/2;topPos=frame.top+28+(frame.height-30-imageHeight)/2;
        frame.install(this::addRenderableWidget);
        frame.addTab(this::addRenderableWidget,PortalConsole.mainTab(),false,this::returnToPanel);
        frame.addTab(this::addRenderableWidget,Component.translatable("gui.rick_technology_addon.upgrades"),true,()->{},0,ConsoleIcons.MODULES);
        universe=menu.anchorInstalled()?frame.addTab(this::addRenderableWidget,Component.translatable("gui.rick_technology_addon.universe.title"),false,()->{
            UniverseClient.showUniverseOnReturn();returnToPanel();
        },0,ConsoleIcons.UNIVERSES):null;
        // Keep the handbook beside GearOverlay's 16 px gear, separate from the module controls.
        int gearX=frame.left+frame.width-23, gearY=frame.top+27;
        guide=addRenderableWidget(new HolidayGuide.Icon(gearX-24,gearY-1,menu));
        research=addRenderableWidget(ResearchScreen.icon(gearX-44,gearY,menu));
        int weaponX=frame.left+frame.width-7-76;
        int weaponY=frame.top+46;
        modeButton=addRenderableWidget(new WeaponModeButton(weaponX,weaponY,b->cycle(0)));
        toggleButton=addRenderableWidget(new WeaponToggleButton(weaponX,weaponY+22,b->toggle()));
        updateControls();
        ConsoleControls.attach(frame,this::addRenderableWidget,menu::gun,menu::value,null);
        administrator=cn.zzydd.mcmod.rick_technology.client.screen.GearPreferences.administrator()&&!menu.administratorValues().isEmpty();
        cn.zzydd.mcmod.rick_technology.client.screen.GearOverlay.install(this,frame,gear::form);
        if(universe!=null)universe.active=!menu.lethalActive();
    }
    private void updateControls(){
        guide.refresh();
        research.setX(guide.getX()+(guide.visible?-20:4));
        boolean installed=menu.lethalInstalled();
        modeButton.active=modeButton.visible=installed;
        toggleButton.active=toggleButton.visible=installed;
        modeButton.mode(menu.weaponMode());
        toggleButton.enabled(menu.lethalActive());
    }
    private void cycle(int direction){
        WeaponInput.stop();
        cn.zzydd.ricktechnology.addon.network.AddonNetwork.send(
            new cn.zzydd.ricktechnology.addon.network.AddonNetwork.WeaponMode(menu.containerId,menu.hand().ordinal(),direction));
    }
    @Override public boolean mouseScrolled(double x,double y,double delta){
        if(!modeButton.active || !modeButton.isMouseOver(x,y) || !Double.isFinite(delta)){
            modeScroll=0;
            return super.mouseScrolled(x,y,delta);
        }
        // Match the console's wheel direction and accumulate fractional trackpad movements only here.
        modeScroll-=delta;
        int steps=(int)modeScroll;
        modeScroll-=steps;
        for(int i=0;i<Math.min(5,Math.abs(steps));i++)cycle(Integer.signum(steps));
        return true;
    }
    @Override protected boolean hasClickedOutside(double x,double y,int left,int top,int button){
        // The console extends beyond the vanilla slots. Picking up the module hides its controls,
        // so a click on their old position must not turn into a drop outside the inventory.
        if(frame!=null && x>=frame.left && x<frame.left+frame.width
                && y>=frame.top && y<frame.top+frame.height)return false;
        return super.hasClickedOutside(x,y,left,top,button);
    }
    private void toggle(){
        WeaponInput.stop();
        if(minecraft!=null&&minecraft.gameMode!=null)minecraft.gameMode.handleInventoryButtonClick(menu.containerId,UpgradeMenu.TOGGLE_WEAPON);
    }
    @Override protected void containerTick(){
        super.containerTick();
        updateControls();
        boolean mayAdmin=cn.zzydd.mcmod.rick_technology.client.screen.GearPreferences.administrator()&&!menu.administratorValues().isEmpty();
        if(menu.anchorInstalled()!=(universe!=null)||mayAdmin!=administrator){
            rebuildWidgets();
        }else if(universe!=null)universe.active=!menu.lethalActive();
    }
    void receive(cn.zzydd.ricktechnology.addon.network.GearSettings.Reply message){gear.reply(message);}
    void returnToPanel() {
        if(returnRequested)return;
        if(minecraft==null||minecraft.player==null||minecraft.gameMode==null){super.onClose();return;}
        returnRequested=true;
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId,0);
    }
    @Override public void onClose() {
        // ESC follows the same server-authorized return as the button, including carried-item cleanup.
        returnToPanel();
    }
    @Override protected void renderBg(GuiGraphics g,float partial,int mouseX,int mouseY) {
        int x=leftPos,y=topPos;
        frame.draw(g,font,title);
        // Use the same slot geometry as BTC's inventory, with the six upgrade slots highlighted.
        if (cn.zzydd.mcmod.rick_technology.client.screen.ConsoleAppearance.glass()) {
            GlassControls.sockets(g,x,y,menu.slots,ModuleStore.SLOT_COUNT);
        } else {
            for (var slot : menu.slots) classicSlot(g, x + slot.x - 1, y + slot.y - 1);
        }
        int line=UpgradeMenu.INVENTORY_Y-16;g.fill(x+8,y+line,x+imageWidth-8,y+line+1,PanelTheme.ACCENT);
    }
    private static void classicSlot(GuiGraphics g,int x,int y) {
        g.fill(x,y,x+18,y+18,0xFF0C1317);
        g.fill(x+1,y+1,x+17,y+17,0xFF71808A);
        g.fill(x+2,y+2,x+16,y+16,0xFF17252B);
    }
    @Override protected void renderLabels(GuiGraphics g,int mouseX,int mouseY) {
        g.drawString(font,Component.translatable("gui.rick_technology_addon.module_slots_short",ModuleStore.SLOT_COUNT),8,31,PanelTheme.MUTED,false);
        g.drawString(font,playerInventoryTitle,inventoryLabelX,inventoryLabelY,0xFFFFFFFF,false);
    }
    @Override public void render(GuiGraphics g,int mouseX,int mouseY,float partial) {
        PortalConsole.backdrop(g);super.render(g,mouseX,mouseY,partial);renderTooltip(g,mouseX,mouseY);frame.dashboard.tooltip(g,font,mouseX,mouseY);
        if(!modeButton.isMouseOver(mouseX,mouseY))modeScroll=0;
        if(menu.trapWarning() && modeButton.visible)
            g.renderTooltip(font,Component.translatable("gui.rick_technology_addon.trap_scroll_warning").withStyle(net.minecraft.ChatFormatting.GOLD),modeButton.getX(),modeButton.getY()+30);
        if(mouseX>=leftPos+8 && mouseX<leftPos+86 && mouseY>=topPos+30 && mouseY<topPos+42)
            g.renderTooltip(font,Component.translatable("gui.rick_technology_addon.module_slots",ModuleStore.SLOT_COUNT),mouseX,mouseY);
    }
}
