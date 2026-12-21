package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.screen.ConfirmDeleteButton;
import cn.zzydd.mcmod.rick_technology.client.screen.GlassControls;
import cn.zzydd.mcmod.rick_technology.client.screen.DeleteConfirmation;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.ricktechnology.addon.network.UniverseNetwork;
import cn.zzydd.ricktechnology.addon.network.UniverseSelectionPolicy;
import cn.zzydd.ricktechnology.addon.parallel.UniverseDimension;
import cn.zzydd.ricktechnology.addon.parallel.UniverseTravel;
import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import java.util.UUID;
import cn.zzydd.ricktechnology.addon.client.UniverseActionButton.Icon;

/** Discovery/address browsing only. Selection returns a native coordinate draft and never opens a portal. */
public final class UniverseScreen extends ScrollListScreen {
    private final cn.zzydd.mcmod.rick_technology.client.screen.PortalGunScreen parent;
    private final PortalGunData.Target draft;
    private CompoundTag snapshot=new CompoundTag(), selected;
    private EditBox address,alias,seed;
    private cn.zzydd.mcmod.rick_technology.client.screen.PortalConsole frame;
    private UUID submittedAliasId;
    private String submittedAlias;
    private boolean management, favorites;
    private int left,top,panelWidth,panelHeight,listY,capacity;
    private boolean windowPending;
    private long requested;
    private int openingRate;
    private OpeningPreview preview;
    private final java.util.List<Runnable> priceHints=new java.util.ArrayList<>();
    private static long requestCounter;
    static long nextRequest() { return ++requestCounter; }
    private final DeleteConfirmation<UUID> shareConfirmation = new DeleteConfirmation<>();
    private UniverseDimension child=UniverseDimension.OVERWORLD;
    private ResourceLocation pendingSelection;
    private final DeleteConfirmation<UUID> deleteConfirmation = new DeleteConfirmation<>();
    public UniverseScreen(cn.zzydd.mcmod.rick_technology.client.screen.PortalGunScreen parent) {
        super(label("title"));this.parent=parent;this.draft=parent.draftTarget();
    }
    private static Component label(String key){return Component.translatable("gui.rick_technology_addon.universe."+key);}
    @Override protected void init() {

        build();refresh();
    }
    private void build() {
        String typed=address==null?"":address.getValue();
        boolean focusAddress=address!=null&&address.isFocused(), focusSeed=seed!=null&&seed.isFocused();
        priceHints.clear();
        preview=OpeningPreview.read(parent.getMenu(),openingRate);
        clearListWidgets();clearWidgets();
        frame=parent.childConsole(this,label("title"),this::addRenderableWidget);
        left=frame.bodyX;top=frame.top+26;panelWidth=frame.bodyWidth;panelHeight=frame.height-28;
        int x=left+8, right=left+panelWidth-8;
        int headerY=top+6;
        int discoverWidth=Math.min(86,(right-x)/3), findWidth=Math.min(51,(right-x)/4);
        discoveryButton("same",x,headerY,discoverWidth,false);
        address=GlassControls.field(font,x+discoverWidth+4,headerY,right-x-discoverWidth-findWidth-8,18,label("address"));
        address.setMaxLength(64);address.setValue(typed);address.setHint(label("address"));
        address.setTooltip(Tooltip.create(label("address_tip")));addRenderableWidget(address);
        if(focusAddress)setFocused(address);
        requireAnchor(button("search",right-findWidth,headerY,findWidth,()->{
            setTab(false,false);request("SEARCH",address.getValue());
        }));
        int tabY=headerY+22;
        if(parent.portalGunTier()==PortalGunTier.EVIL_MORTY) {
            String seedValue=seed==null?"":seed.getValue();
            discoveryButton("different",x,tabY,discoverWidth,true);
            seed=GlassControls.field(font,x+discoverWidth+4,tabY,right-x-discoverWidth-4,18,label("seed"));
            seed.setMaxLength(128);seed.setValue(seedValue);seed.setHint(label("seed"));addRenderableWidget(seed);
            if(focusSeed)setFocused(seed);
            tabY+=22;
        }
        int groups=snapshot.getBoolean("operator")?4:3;
        int tab=(right-x+2)/groups;
        markSelection(button("known",x,tabY,tab-2,()->switchTab(false,false)),!management&&!favorites);
        markSelection(button("favorites",x+tab,tabY,tab-2,()->switchTab(false,true)),favorites);
        markSelection(button("manage",x+2*tab,tabY,tab-2,()->switchTab(true,false)),management);
        if(groups==4)button("delegates",x+3*tab,tabY,tab-2,()->minecraft.setScreen(new UniverseDelegationScreen(this,parent)));
        int footer=top+panelHeight-49;
        listY=tabY+25;
        int listEnd=management?top+panelHeight-(snapshot.getBoolean("manager")?20:8):footer-26;
        capacity=Math.max(1,Math.min(64,(listEnd-listY)/19));
        layoutList(x,right,listY-3,capacity*19+6,snapshot.getInt("total"),capacity);
        int rowY=listY;
        boolean administrator=snapshot.getBoolean("manager");
        boolean scroller=snapshot.getInt("total")>capacity;
        for(Tag raw:snapshot.getList("rows",Tag.TAG_COMPOUND)) {
            if(rowY>=listY+capacity*19)break;
            CompoundTag row=(CompoundTag)raw;
            int actionRight=right-(scroller?9:0);
            boolean share=row.getBoolean("canShare");
            int actions=management?1+(share||administrator?1:0)+(administrator?2:0):0;
            int first=firstActionX(actionRight,actions);
            int width=(actions==0?actionRight:first-2)-x;
            if(management) {
                Component caption=rowCaption(row);
                var name=new StringWidget(x,rowY,width,18,caption,font).alignLeft();
                if(administrator)rowHint(name,row,()->caption.copy().append("\n").append(rowDetails(row)));
                else if(row.contains("openingUses"))watchPrice(name,()->openingHint(row.getInt("openingUses"),OpeningPreview.Entry.PENDING));
                addRow(name);
                buildActions(row,first,rowY,administrator,share);
            } else {
                var button=GlassControls.button(x,rowY,width,18,rowCaption(row),press->{
                    selected=row;child=UniverseDimension.OVERWORLD;pendingSelection=null;build();
                });
                markSelection(button,selected!=null&&row.getUUID("id").equals(selected.getUUID("id")));
                rowHint(button,row,()->rowDetails(row));
                addRow(button);
            }
            rowY+=19;
        }
        if(!management&&selected!=null) {
            buildDimensions(footer-22);
            var select=button("select",left+panelWidth-95,footer,87,()->select(selected.getUUID("id")));
            select.active=selected.getBoolean("selectable");
            requireAnchor(select);
            if(!UniverseSelectionPolicy.selectable(child.ordinal(),selected.getInt("visited"))) {
                select.active=false; select.setTooltip(Tooltip.create(label("unvisited_dimension")));
            }
            if(!UniverseTravel.tierAllows(parent.getMenu().gun(),UniverseCatalog.Kind.valueOf(selected.getString("kind")))) {
                select.active=false;
                select.setTooltip(Tooltip.create(Component.translatable("message.rick_technology_addon.universe.yellow_only")));
            }
            if (select.active && selected.contains("openingUses")) {
                int uses=selected.getInt("openingUses");
                watchPrice(select,()->openingHint(uses,OpeningPreview.Entry.PENDING));
            }
            if(!management)buildAlias(footer+24);
        }
    }
    private void buildDimensions(int y) {
        int w=(panelWidth-24)/3;
        for(UniverseDimension option:UniverseDimension.values()) {
            var text=Component.literal(child==option?"• ":"").append(UniverseNames.dimensionLabel(option));
            var button=GlassControls.button(left+8+option.ordinal()*(w+4),y,w,18,text,pressed->{child=option;pendingSelection=null;build();});
            button.accent(frame.accent,child==option);
            button.active=UniverseSelectionPolicy.selectable(option.ordinal(),selected.getInt("visited"));
            if(!button.active)button.setTooltip(Tooltip.create(label("unvisited_dimension")));
            addRenderableWidget(button);
        }
    }
    static int firstActionX(int right,int count) {
        return count==0?right:right-count*UniverseActionButton.STEP+1;
    }
    private void markSelection(GlassControls.Action button,boolean selected) {
        button.accent(frame.accent,selected);
        if(selected&&!cn.zzydd.mcmod.rick_technology.client.screen.ConsoleAppearance.glass())
            button.setMessage(button.getMessage().copy().withStyle(net.minecraft.ChatFormatting.GREEN));
    }
    private String tab() { return management?"manage":favorites?"favorites":"known"; }
    private void setTab(boolean manage,boolean fav) {
        management=manage;favorites=fav;selected=null;pendingSelection=null;
        snapshot.remove("rows");snapshot.putInt("total",0);list.offset(0);clearConfirmation();
        build();
    }
    private void switchTab(boolean manage,boolean fav) { setTab(manage,fav);request("LIST",""); }
    private void clearConfirmation() { deleteConfirmation.clear();shareConfirmation.clear(); }
    private void buildActions(CompoundTag row,int x,int y,boolean admin,boolean share) {
        UUID id=row.getUUID("id");long revision=row.getLong("revision");
        if(share||admin) {
            var button=addRow(new UniverseActionButton(x,y,label("row_share"),
                ()->shareConfirmation.armed(id,revision)?Icon.CONFIRM:Icon.SHARE,()->{
                    deleteConfirmation.clear();
                    if(shareConfirmation.click(id,revision))manage(row,"SHARE");
                }));
            button.active=share;
            x+=UniverseActionButton.STEP;
        }
        boolean starred=row.getBoolean("starred");
        boolean available=!java.util.Set.of("MISSING","DELETED","DRAINING").contains(row.getString("state"));
        var star=addRow(new UniverseActionButton(x,y,label(admin?"row_lock":"row_favorite"),()->starred?Icon.STAR_ON:Icon.STAR_OFF,
            ()->manage(row,admin?(starred?"UNLOCK":"LOCK"):(starred?"UNFAVORITE":"FAVORITE"))));
        star.active=available;
        if(!admin)return;
        x+=UniverseActionButton.STEP;
        boolean blocked=row.getBoolean("blocked");
        var block=addRow(new UniverseActionButton(x,y,label("row_block"),()->blocked?Icon.BLOCKED:Icon.OPEN,
            ()->manage(row,blocked?"OPEN":"BLOCK")));
        block.active=available;
        var delete=addRow(new ConfirmDeleteButton<UUID>(x+UniverseActionButton.STEP,y,label("row_delete"),
            deleteConfirmation,(target,confirmed)->{shareConfirmation.clear();if(confirmed)manage(row,"DELETE");}));
        delete.bind(id,revision);
        delete.active=available&&!row.getBoolean("locked");
    }
    private void buildAlias(int y) {
        alias=GlassControls.field(font,left+8,y,panelWidth-82,18,label("alias"));alias.setMaxLength(32);
        alias.setValue(selected.getString("alias"));alias.setHint(label("alias"));addRenderableWidget(alias);
        button("save_alias",left+panelWidth-68,y,60,()->request("ALIAS",selected.getUUID("id")+"|"+alias.getValue()));
    }
    private Component rowCaption(CompoundTag row) {
        String address=row.getString("address");
        if(!management) {
            String alias=row.getString("alias");
            return Component.literal(address+(alias.isBlank()?" ":" "+alias+" "))
                .append(label("theme."+row.getString("theme").toLowerCase(java.util.Locale.ROOT)));
        }
        if(!snapshot.getBoolean("manager"))return Component.literal(address);
        var data=row.getCompound("details");
        return Component.translatable("gui.rick_technology_addon.universe.management_row",address,
            label("state."+row.getString("state").toLowerCase(java.util.Locale.ROOT)),data.getInt("players"),
            size(data.getLong("bytes")),row.getBoolean("locked")?label("locked"):Component.empty());
    }
    private Component rowDetails(CompoundTag row) {
        var text=Component.literal(row.getString("address")+" "+row.getString("alias"))
            .append("\n").append(label("theme."+row.getString("theme").toLowerCase(java.util.Locale.ROOT)))
            .append("\n").append(label("kind."+row.getString("kind").toLowerCase(java.util.Locale.ROOT)));
        if(!row.getString("traits").isEmpty())text.append("\n").append(Component.translatable(
            "hud.rick_technology_addon.universe.overworld_traits",row.getString("traits")));
        if (row.contains("seed", Tag.TAG_LONG))
            text.append("\n").append(Component.translatable("gui.rick_technology_addon.universe.seed_value", row.getLong("seed")));
        if (row.contains("openingUses")) text.append("\n").append(openingHint(row.getInt("openingUses"),OpeningPreview.Entry.PENDING));
        if(!management)return text;
        var data=row.getCompound("details");
        return text.append("\n").append(Component.translatable("gui.rick_technology_addon.universe.details",
            data.getLong("chunks"),data.getInt("references"),label("hold."+data.getString("reason").toLowerCase(java.util.Locale.ROOT)),
            (data.getLong("graceTicks")+1199)/1200));
    }
    private static Component size(long bytes) {
        return bytes<0?label("calculating"):Component.literal(String.format(java.util.Locale.ROOT,"%.1f MiB",bytes/1048576D));
    }
    private GlassControls.Action button(String key,int x,int y,int width,Runnable action) {
        return addRenderableWidget(GlassControls.button(x,y,width,18,label(key),button->action.run()));
    }
    private void rowHint(AbstractWidget widget,CompoundTag row,java.util.function.Supplier<Component> text) {
        if (row.contains("openingUses")) watchPrice(widget,text);
        else widget.setTooltip(Tooltip.create(text.get()));
    }
    private void watchPrice(AbstractWidget widget,java.util.function.Supplier<Component> text) {
        Runnable update=()->widget.setTooltip(Tooltip.create(text.get()));
        priceHints.add(update);
        update.run();
    }
    private Component openingHint(int uses,OpeningPreview.Entry entry) {
        if (preview!=null) return preview.hint(uses,entry);
        // Before the reply or on an earlier beta12 server, keep the original tariff, never guess local settings.
        return Component.translatable("gui.rick_technology_addon.universe."+(entry==OpeningPreview.Entry.PENDING?"opening_pending":"opening"),uses,uses-1);
    }
    private void acceptRate(CompoundTag data) {
        int rate=data.getInt(UniverseNetwork.OPENING_RATE);
        if (rate==openingRate) return;
        openingRate=rate;
        cn.zzydd.ricktechnology.addon.Diagnostics.debug("UNIVERSE_OPENING_PREVIEW",
                "tier",parent.portalGunTier(),"rate",rate,"perPortalFE",parent.portalGunTier().defaultOpenEnergyCost());
    }
    private void refreshPrices() {
        var next=OpeningPreview.read(parent.getMenu(),openingRate);
        if (java.util.Objects.equals(next,preview)) return;
        preview=next;
        priceHints.forEach(Runnable::run);
    }
    private void discoveryButton(String key,int x,int y,int width,boolean different) {
        var button=button(key,x,y,width,()->discover(different));
        int uses=UniverseCatalog.openingUses(different ? UniverseCatalog.Kind.DIFFERENT_SEED : UniverseCatalog.Kind.MIRROR);
        requireAnchor(button);
        if(button.active)watchPrice(button,()->openingHint(uses,different?OpeningPreview.Entry.DIFFERENT:OpeningPreview.Entry.SAME));
    }
    private void requireAnchor(Button button) {
        if(UniverseTravel.capable(minecraft.player,parent.getMenu().gun()))return;
        button.active=false;
        button.setTooltip(Tooltip.create(Component.translatable("message.rick_technology_addon.universe.module_required")));
    }
    private void discover(boolean different) { choose(different ? UniverseTravel.discovery(seed == null ? "" : seed.getValue()) : UniverseTravel.discovery(false)); }
    private void select(UUID id) {
        if(selected==null||!UniverseTravel.tierAllows(parent.getMenu().gun(),UniverseCatalog.Kind.valueOf(selected.getString("kind"))))return;
        if(!UniverseSelectionPolicy.selectable(child.ordinal(),selected.getInt("visited")))return;
        pendingSelection=child.key(id).location();
        request("SELECT",id.toString());
    }
    private void choose(ResourceLocation dimension) {
        if(!UniverseTravel.capable(minecraft.player,parent.getMenu().gun()))return;
        parent.useTarget(new PortalGunData.Target(draft.x(),draft.y(),draft.z(),dimension,draft.horizontal()));
        minecraft.setScreen(parent);
    }
    private void manage(CompoundTag row,String action) {
        send(action,row.getUUID("id").toString(),row.getLong("revision"));
    }
    private void request(String action,String argument) {
        if(action.equals("ALIAS")&&selected!=null) {
            submittedAliasId=selected.getUUID("id");submittedAlias=alias.getValue();
        }
        send(action,argument,selected==null?0:selected.getLong("revision"));
    }
    private void send(String action,String argument,long revision) {
        clearConfirmation();windowPending=false;requested=nextRequest();
        UniverseNetwork.send(new UniverseNetwork.Request(parent.getMenu().containerId,parent.getMenu().hand().ordinal(),
            action,argument,revision,list.offset(),management,capacity,child.ordinal(),tab(),requested));
    }
    @Override protected void scrollingStarted() { clearConfirmation(); }
    @Override protected void listMoved() {
        selected=null;pendingSelection=null;windowPending=true;
        snapshot.remove("rows");build();
    }
    public void update(UniverseNetwork.Snapshot update) {
        if(update.menu()!=parent.getMenu().containerId)return;
        if (!update.data().contains("sequence") && update.data().contains(UniverseNetwork.OPENING_RATE,Tag.TAG_INT)) {
            acceptRate(update.data());
            refreshPrices();
            return;
        }
        if(windowPending||update.data().getLong("sequence")!=requested||!tab().equals(update.data().getString("tab")))return;
        acceptRate(update.data());
        ResourceLocation accepted=ResourceLocation.tryParse(update.data().getString("selection"));
        if(pendingSelection!=null&&pendingSelection.equals(accepted)) {
            pendingSelection=null;choose(accepted);return;
        }
        String editedAlias=null;
        if(!management&&selected!=null&&alias!=null
                &&(!alias.getValue().equals(selected.getString("alias"))
                    ||selected.getUUID("id").equals(submittedAliasId)&&!alias.getValue().equals(submittedAlias)))
            editedAlias=alias.getValue();
        snapshot=update.data();
        clearConfirmation();
        layoutList(left+8,left+panelWidth-8,listY-3,capacity*19+6,snapshot.getInt("total"),capacity);
        list.offset(snapshot.getInt("offset"));
        if(selected!=null) {
            UUID id=selected.getUUID("id");selected=null;
            for(Tag raw:snapshot.getList("rows",Tag.TAG_COMPOUND))if(((CompoundTag)raw).getUUID("id").equals(id))selected=(CompoundTag)raw;
        }
        if(!management && snapshot.hasUUID("found")) {
            for(Tag raw:snapshot.getList("rows",Tag.TAG_COMPOUND)) {
                CompoundTag row=(CompoundTag)raw;
                if(row.getUUID("id").equals(snapshot.getUUID("found"))) { selected=row;child=UniverseDimension.OVERWORLD;break; }
            }
        }
        boolean acknowledged=selected!=null&&selected.getUUID("id").equals(submittedAliasId)
            &&selected.getString("alias").equals(submittedAlias.strip());
        if(acknowledged&&java.util.Objects.equals(editedAlias,submittedAlias))editedAlias=null;
        if(acknowledged||selected==null){submittedAliasId=null;submittedAlias=null;}
        build();
        if(editedAlias!=null&&selected!=null&&!management)alias.setValue(editedAlias);
    }
    public void refresh() { request("LIST",""); }
    @Override public void onClose(){minecraft.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}
    @Override public void tick(){if(minecraft.player==null||minecraft.player.containerMenu!=parent.getMenu())minecraft.setScreen(null);
        else if(WeaponPanelLocks.locked(parent))minecraft.setScreen(parent);
        else if(windowPending)request("LIST","");
        else refreshPrices();
    }
    @Override public void render(GuiGraphics graphics,int mouseX,int mouseY,float partial) {
        cn.zzydd.mcmod.rick_technology.client.screen.PortalConsole.backdrop(graphics);frame.draw(graphics,font,title);
        if(management&&snapshot.getBoolean("manager"))graphics.drawString(font,Component.translatable("gui.rick_technology_addon.universe.disk",size(snapshot.getLong("disk"))),left+8,top+panelHeight-11,PanelTheme.MUTED,false);
        super.render(graphics,mouseX,mouseY,partial);frame.dashboard.tooltip(graphics,font,mouseX,mouseY);
    }
}
