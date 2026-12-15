package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.network.UniverseNetwork;
import cn.zzydd.mcmod.rick_technology.client.screen.GlassControls;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

/** Operator-only account delegation; the server checks authority again for every request. */
public final class UniverseDelegationScreen extends ScrollListScreen {
    private final UniverseScreen parent;
    private final cn.zzydd.mcmod.rick_technology.client.screen.PortalGunScreen menu;
    private CompoundTag snapshot=new CompoundTag();
    private cn.zzydd.mcmod.rick_technology.client.screen.PortalConsole frame;
    private EditBox account;
    private int left,top,panelWidth,capacity;
    private boolean pending;
    private long sequence;
    public UniverseDelegationScreen(UniverseScreen parent,cn.zzydd.mcmod.rick_technology.client.screen.PortalGunScreen menu) {
        super(label("delegates"));this.parent=parent;this.menu=menu;
    }
    private static Component label(String key){return Component.translatable("gui.rick_technology_addon.universe."+key);}
    @Override protected void init() {

        build();request("LIST","");
    }
    private void build() {
        String value=account==null?"":account.getValue();clearListWidgets();clearWidgets();
        frame=menu.childConsole(this,label("title"),this::addRenderableWidget);
        left=frame.bodyX;top=frame.top+26;panelWidth=frame.bodyWidth;
        button("back",left+8,top+8,48,()->onClose());
        account=GlassControls.field(font,left+8,top+28,panelWidth-87,18,label("account"));
        account.setMaxLength(36);account.setHint(label("account"));account.setValue(value);addRenderableWidget(account);
        button("delegate",left+panelWidth-71,top+28,63,()->request("DELEGATE",account.getValue()));
        int y=top+54;
        capacity=Math.max(1,Math.min(64,(frame.top+frame.height-y-8)/20));
        layoutList(left+8,left+panelWidth-8,y-3,capacity*20+5,snapshot.getInt("total"),capacity);
        for(Tag raw:snapshot.getList("delegates",Tag.TAG_COMPOUND)) {
            CompoundTag row=(CompoundTag)raw;
            var revoke=GlassControls.button(left+8,y,panelWidth-(snapshot.getInt("total")>capacity?27:16),18,
                Component.translatable("gui.rick_technology_addon.universe.revoke_account",row.getString("name")),
                pressed->request("REVOKE",row.getUUID("id").toString()));
            addRow(revoke);y+=20;
        }
    }
    @Override protected void listMoved() { pending=true;snapshot.remove("delegates");build(); }
    public void refresh() { request("LIST",""); }
    private void button(String key,int x,int y,int width,Runnable action) {
        addRenderableWidget(GlassControls.button(x,y,width,18,label(key),pressed->action.run()));
    }
    private void request(String action,String value) {
        pending=false;sequence=UniverseScreen.nextRequest();
        UniverseNetwork.send(new UniverseNetwork.Request(menu.getMenu().containerId,menu.getMenu().hand().ordinal(),
            action,value,0,list.offset(),true,capacity,0,"delegates",sequence));
    }
    public void update(UniverseNetwork.Snapshot response) {
        if(response.menu()!=menu.getMenu().containerId||pending||response.data().getLong("sequence")!=sequence
            ||!"delegates".equals(response.data().getString("tab")))return;
        if(!response.data().getBoolean("operator")){minecraft.setScreen(parent);return;}
        snapshot=response.data();build();list.offset(snapshot.getInt("offset"));
    }
    @Override public void onClose(){minecraft.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}
    @Override public void tick(){if(minecraft.player==null||minecraft.player.containerMenu!=menu.getMenu())minecraft.setScreen(null);else if(WeaponPanelLocks.locked(menu))minecraft.setScreen(menu);else if(pending)refresh();}
    @Override public void render(GuiGraphics graphics,int x,int y,float partial) {
        cn.zzydd.mcmod.rick_technology.client.screen.PortalConsole.backdrop(graphics);frame.draw(graphics,font,title);
        
        super.render(graphics,x,y,partial);frame.dashboard.tooltip(graphics,font,x,y);
    }
}
