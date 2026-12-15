/** 与本体联动：读取枪面板草稿并返回原屏幕，实际发射只交给 SelectionService/ModNetworking。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code network/AddonNetwork.java}、{@code client/ClientTargetState.java}、{@code client/PanelTheme.java}
 * {@code network/TargetRow.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code client/ClientEvents.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.screen.PortalGunScreen;
import cn.zzydd.mcmod.rick_technology.client.screen.GlassControls;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import cn.zzydd.ricktechnology.addon.network.TargetRow;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import java.util.*;

/** This child screen owns list input while sharing the parent console's button and field surfaces. */
public final class TargetScreen extends ScrollListScreen {
    private final PortalGunScreen parent;
    private final InteractionHand hand;
    private int left,top,panelWidth,panelHeight,pageSize,seenRevision=-1,ticks;
    private cn.zzydd.mcmod.rick_technology.client.screen.PortalConsole frame;
    private EditBox search;
    private String filter="";
    private boolean showHidden;
    private final List<Button> rows=new ArrayList<>();
    private Button hidden;
    private UUID lastClick;
    private long lastClickNanos;
    private int visibleCount,hiddenCount;

    public TargetScreen(PortalGunScreen parent,InteractionHand hand) {
        super(text("title"));this.parent=parent;this.hand=hand;
    }
    private static Component text(String key) { return Component.translatable("gui.rick_technology_addon."+key); }
    @Override protected void init() {
        frame=parent.childConsole(this,cn.zzydd.mcmod.rick_technology.client.screen.PortalConsole.mainTab(),this::addRenderableWidget);
        left=frame.bodyX;top=frame.top+27;panelWidth=frame.bodyWidth;panelHeight=frame.height-30;
        // Reserve the complete footer, including its hint, at Minecraft's 320x240 GUI size.
        pageSize=Math.max(1,(panelHeight-116)/24);
        search=GlassControls.field(font,left+10,top+36,panelWidth-96,20,text("search"));
        search.setHint(text("search"));search.setMaxLength(64);search.setValue(filter);
        search.setResponder(value -> { filter=value;list.offset(0);rebuildRows(); });addRenderableWidget(search);
        hidden=addRenderableWidget(GlassControls.button(left+panelWidth-80,top+36,70,20,text(showHidden?"hide_hidden":"manage"),button -> {
            showHidden=!showHidden;button.setMessage(text(showHidden?"hide_hidden":"manage"));list.offset(0);rebuildRows();
        }));
        hidden.setTooltip(Tooltip.create(text("manage_tooltip")));
        addRenderableWidget(GlassControls.button(left+panelWidth-70,top+panelHeight-30,60,20,text("back"),button -> onClose()));
        rebuildRows();AddonNetwork.send(new AddonNetwork.ListRequest());
    }

    private void rebuildRows() {
        if (search==null || hidden==null) return;
        clearListWidgets();
        for (Button row:rows) removeWidget(row);rows.clear();
        String query=filter.trim().toLowerCase(Locale.ROOT);
        hiddenCount=(int)ClientTargetState.rows().stream().filter(row->!row.availability().visible).count();
        List<TargetRow> filtered=ClientTargetState.rows().stream()
            .filter(row->showHidden||row.availability().visible)
            .filter(row->query.isEmpty() || row.displayName().toLowerCase(Locale.ROOT).contains(query)
                || row.name().toLowerCase(Locale.ROOT).contains(query)).toList();
        visibleCount=filtered.size();
        layoutList(left+8,left+panelWidth-5,top+60,pageSize*24+8,visibleCount,pageSize);
        lastClick=null;
        int begin=list.offset();
        for (int index=begin;index<Math.min(begin+pageSize,filtered.size());index++) {
            TargetRow target=filtered.get(index);int y=top+64+(index-begin)*24;
            Component state=Component.translatable("state.rick_technology_addon."+target.availability().name().toLowerCase(Locale.ROOT));
            String name=target.displayName();
            String label=font.plainSubstrByWidth(name,Math.max(20,panelWidth-146));
            Component caption=Component.literal(label+"  ").append(state);
            Button choose=GlassControls.button(left+10,y,panelWidth-54,20,caption,button -> clicked(target));
            choose.active=target.availability().visible;
            choose.setTooltip(Tooltip.create(Component.literal(name+"\n"+target.dimension()+"\n")
                .append(text(target.player()?"player":"entity"))));
            rows.add(addRow(choose));
            Button forget=GlassControls.button(left+panelWidth-43,y,25,20,Component.literal("×"),button -> {
                AddonNetwork.send(new AddonNetwork.Unbind(target.id()));
                ClientTargetState.cancelFor(this);lastClick=null;
            });
            forget.setTooltip(Tooltip.create(text("unbind")));
            rows.add(addRow(forget));
        }
        seenRevision=ClientTargetState.revision();
    }
    private void clicked(TargetRow row) {
        long now=System.nanoTime();
        if (row.id().equals(lastClick) && now-lastClickNanos<=350_000_000L) {
            ClientTargetState.select(row.id(),hand,this);lastClick=null;
        } else { lastClick=row.id();lastClickNanos=now; }
    }
    @Override public void tick() {
        if(WeaponPanelLocks.locked(parent)){onClose();return;}
        search.tick();
        if (++ticks%20==0) AddonNetwork.send(new AddonNetwork.ListRequest());
        if (seenRevision!=ClientTargetState.revision()) rebuildRows();
    }
    @Override protected void listMoved() { rebuildRows(); }
    @Override public void render(GuiGraphics graphics,int mouseX,int mouseY,float partialTick) {
        cn.zzydd.mcmod.rick_technology.client.screen.PortalConsole.backdrop(graphics);frame.draw(graphics,font,title);

        Component count=Component.translatable("gui.rick_technology_addon.count",visibleCount,hiddenCount);
        graphics.drawString(font,count,left+panelWidth-12-font.width(count),top+12,PanelTheme.MUTED,false);
        if(cn.zzydd.mcmod.rick_technology.client.screen.ConsoleAppearance.glass())
            GlassControls.surface(graphics,left+8,top+60,panelWidth-16,panelHeight-116,5,0x6489a6ae,0x581e3039,0x7813222b);
        else graphics.fill(left+8,top+60,left+panelWidth-8,top+panelHeight-56,PanelTheme.INSET);
        if (visibleCount==0) graphics.drawCenteredString(font,text("empty"),left+panelWidth/2,top+82,PanelTheme.MUTED);
        Component hint=text(ClientTargetState.waiting(this)?"resolving":"double_click");
        graphics.drawString(font,hint,left+12,top+panelHeight-49,PanelTheme.MUTED,false);
        super.render(graphics,mouseX,mouseY,partialTick);frame.dashboard.tooltip(graphics,font,mouseX,mouseY);
    }
    @Override public void removed(){ClientTargetState.cancelFor(this);super.removed();}
    @Override public void onClose() {
        ClientTargetState.cancelFor(this);
        if (minecraft!=null) minecraft.setScreen(parent);
    }
    @Override public boolean isPauseScreen() { return false; }
}
