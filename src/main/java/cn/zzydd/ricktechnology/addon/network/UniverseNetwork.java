package cn.zzydd.ricktechnology.addon.network;

import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.parallel.*;
import cn.zzydd.ricktechnology.addon.research.Research;
import cn.zzydd.ricktechnology.addon.research.Study;
import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.history.PortalHistoryStore;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypointStore;
import net.minecraft.nbt.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.*;
import net.minecraftforge.network.simple.SimpleChannel;
import java.util.*;
import java.util.function.Consumer;

/** Separate UI/HUD channel. Requests carry no world/seed/theme or authority over inventory.
 * Linked: UniverseScreen/UniverseNames consume visit masks; Transitions send enter, Borders send border.
 * A SELECT reply is only a draft: UniverseTravel rechecks authority when confirming/firing it. */
public final class UniverseNetwork {
    // Both peers must understand the personal departure in Enter. With an older
    // server a missing field would be indistinguishable from a pre-update trip.
    public static final String PROTOCOL = "5";
    private static SimpleChannel channel;
    private static Consumer<Object> client = ignored -> {};
    public record Request(int menu, int hand, String action, String argument, long revision, int offset,
            boolean management, int pageSize, int dimension, String tab, long sequence) {
        public Request {
            if (!UniverseSelectionPolicy.validDimension(dimension)) throw new IllegalArgumentException("Invalid child dimension");
            if (!Set.of("known","favorites","manage","delegates").contains(tab))
                throw new IllegalArgumentException("Unknown directory tab");
        }
        public Request(int menu, int hand, String action, String argument, long revision, int offset,
                boolean management, int pageSize, int dimension) {
            this(menu, hand, action, argument, revision, offset, management, pageSize, dimension,
                management ? "manage" : "favorites".equals(argument) ? "favorites" : "known", 0);
        }
        public Request(int menu, int hand, String action, String argument, long revision, int page, boolean management, int pageSize) {
            this(menu, hand, action, argument, revision, page, management, pageSize, 0);
        }
    }
    public record Snapshot(int menu, CompoundTag data) {}
    public record Notice(Component text, boolean success) {}
    public record DecayItem(Component group,int count) {}
    /** The action bar cannot open a SHOW_ITEM tooltip. Omit its duplicate stack and
     * capability data while keeping the translated label, rarity and visible styling. */
    public static Component noticeName(Component name) {
        return name.getStyle().getHoverEvent()==null ? name : name.copy().setStyle(name.getStyle().withHoverEvent(null));
    }
    public record Decay(List<DecayItem> items) {
        public Decay { items=List.copyOf(items); }
        public static Decay fromReceipts(List<InventorySnapshot.Receipt> receipts) {
            // Receipts use positive VarInts. Split only the display rows, never the group's
            // roll or its rounding. Each row accounts for at least one contributing stack.
            var items=new ArrayList<DecayItem>();
            for(var receipt:receipts) {
                long remaining=receipt.count();
                Component name=noticeName(receipt.group());
                while(remaining>0) {
                    if(items.size()>=4096)throw new IllegalArgumentException("Expedition receipt budget exceeded");
                    int part=(int)Math.min(Integer.MAX_VALUE,remaining);
                    items.add(new DecayItem(name,part));
                    remaining-=part;
                }
            }
            return new Decay(items);
        }
    }
    private UniverseNetwork() {}
    public static void client(Consumer<Object> receiver) { client = receiver; }
    public static void initialize() {
        channel = NetworkRegistry.newSimpleChannel(new ResourceLocation(RickTechnologyAddon.ID, "universes"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);
        channel.messageBuilder(Request.class, 0, NetworkDirection.PLAY_TO_SERVER)
            .encoder(UniversePackets::writeRequest).decoder(UniversePackets::readRequest)
            .consumerMainThread((p, ctx) -> { var sender = ctx.get().getSender(); if (sender != null) request(sender, p); ctx.get().setPacketHandled(true); }).add();
        channel.messageBuilder(Snapshot.class, 1, NetworkDirection.PLAY_TO_CLIENT)
            .encoder((p, b) -> { b.writeVarInt(p.menu()); b.writeNbt(p.data()); })
            .decoder(b -> new Snapshot(b.readVarInt(), Objects.requireNonNull(b.readNbt())))
            .consumerMainThread((p, ctx) -> { client.accept(p); ctx.get().setPacketHandled(true); }).add();
        channel.messageBuilder(Decay.class,3,NetworkDirection.PLAY_TO_CLIENT)
            .encoder((p,b)->b.writeCollection(p.items(),(buffer,item)->{buffer.writeComponent(item.group());buffer.writeVarInt(item.count());}))
            .decoder(b->new Decay(b.readCollection(FriendlyByteBuf.limitValue(ArrayList::new,4096),buffer->new DecayItem(buffer.readComponent(),buffer.readVarInt()))))
            .consumerMainThread((p,ctx)->{client.accept(p);ctx.get().setPacketHandled(true);}).add();
        channel.messageBuilder(Notice.class, 2, NetworkDirection.PLAY_TO_CLIENT)
            .encoder((p, b) -> { b.writeComponent(p.text()); b.writeBoolean(p.success()); })
            .decoder(b -> new Notice(b.readComponent(), b.readBoolean()))
            .consumerMainThread((p, ctx) -> { client.accept(p); ctx.get().setPacketHandled(true); }).add();
        channel.messageBuilder(UniversePackets.Enter.class, 4, NetworkDirection.PLAY_TO_CLIENT)
            .encoder(UniversePackets::writeEnter).decoder(UniversePackets::readEnter)
            .consumerMainThread((p, ctx) -> { client.accept(p); ctx.get().setPacketHandled(true); }).add();
        channel.messageBuilder(UniversePackets.Border.class, 5, NetworkDirection.PLAY_TO_CLIENT)
            .encoder(UniversePackets::writeBorder).decoder(UniversePackets::readBorder)
            .consumerMainThread((p, ctx) -> { client.accept(p); ctx.get().setPacketHandled(true); }).add();
        channel.messageBuilder(UniversePackets.PortalWait.class, 6, NetworkDirection.PLAY_TO_CLIENT)
            .encoder(UniversePackets::writePortalWait).decoder(UniversePackets::readPortalWait)
            .consumerMainThread((p, ctx) -> { client.accept(p); ctx.get().setPacketHandled(true); }).add();
        channel.messageBuilder(UniversePackets.PortalCancel.class, 7, NetworkDirection.PLAY_TO_SERVER)
            .encoder((p,b) -> b.writeLong(p.request())).decoder(b -> new UniversePackets.PortalCancel(b.readLong()))
            .consumerMainThread((p,ctx) -> {
                var sender = ctx.get().getSender();
                if (sender != null) UniversePortals.cancel(sender, p.request());
                ctx.get().setPacketHandled(true);
            }).add();
    }
    public static void portalWait(ServerPlayer player, long request, boolean waiting) {
        if (channel != null) channel.send(PacketDistributor.PLAYER.with(() -> player), new UniversePackets.PortalWait(request, waiting));
    }
    public static void cancelPortal(long request) { channel.sendToServer(new UniversePackets.PortalCancel(request)); }
    /** Actual enter/login/respawn only. No prepare, terrain query, trait roll or visit grant here. */
    public static void enter(ServerPlayer player) {
        var dimension = player.level().dimension().location();
        var catalog = UniverseCatalog.get(player.server);
        var entry = catalog.forDimension(dimension).orElse(null);
        UniversePackets.Enter packet;
        if (entry == null || !entry.exists()) {
            packet = new UniversePackets.Enter(dimension, false, Component.empty(), Component.empty(), 0, false, new CompoundTag());
        } else {
            String alias = catalog.alias(player.getUUID(), entry.id());
            Component title = Component.literal(entry.address() + (alias.isBlank() ? "" : " · " + alias))
                .append(" · ").append(Component.translatable("gui.rick_technology_addon.universe.theme." + entry.theme().name().toLowerCase(Locale.ROOT)));
            var traits = entry.traits();
            int rgb = traits.hasVisual() ? traits.visualRgb() : switch (entry.theme()) {
                case WAR -> 0x9B8A76; case DERELICT -> 0x7A947D; case PRISTINE -> 0;
            };
            var screenTraits = traits.save();
            screenTraits.putString("ScreenAddress",entry.address());
            // This per-player copy only goes to the traveller. Never publish it to the directory.
            NativeReturnPoints.origin(cn.zzydd.ricktechnology.addon.compat.EntityIdentity.data(player))
                .ifPresent(origin -> screenTraits.put("ReturnOrigin", origin.save()));
            // ResearchScreen 只读本人这趟的进度。目录访问权和旧聊天成就都不能代替实到。
            if(!Research.study(player).has(Study.SURVEY)){
                int progress=ExpeditionService.record(player).surveyProgress(entry.id());
                if(progress>=0)screenTraits.putByte("SurveyVisits",(byte)progress);
            }
            for (var hand:net.minecraft.world.InteractionHand.values())
                cn.zzydd.mcmod.rick_technology.api.GunDisplay.refresh(player,player.getItemInHand(hand));
            packet = new UniversePackets.Enter(dimension, true, title, Component.literal(traits.description()),
                rgb, traits.hasVisual(), screenTraits);
        }
        channel.send(PacketDistributor.PLAYER.with(() -> player), packet);
        Diagnostics.debug("UNIVERSE_ENTER_SYNC", "player", player.getUUID(), "dimension", dimension, "active", packet.active(),
                "returnOrigin", packet.traits().contains("ReturnOrigin"),
                "survey",packet.traits().contains("SurveyVisits")?packet.traits().getByte("SurveyVisits"):-1);
    }
    /** Sync geometry when entering or changing the wall/pass, not every tick. Empty text clears it.
     * Client position only controls presentation; Borders owns when an authorized pass clears it. */
    public static void border(ServerPlayer player, Component text) {
        var wall = player.serverLevel().getWorldBorder();
        channel.send(PacketDistributor.PLAYER.with(() -> player), new UniversePackets.Border(
            player.level().dimension().location(), text, wall.getMinX(), wall.getMinZ(), wall.getMaxX(), wall.getMaxZ()));
    }
    public static void send(Request request) { channel.sendToServer(request); }
    public static void toast(ServerPlayer player, Component message, boolean success) {
        channel.send(PacketDistributor.PLAYER.with(() -> player), new Notice(message, success));
    }
    public static void decay(ServerPlayer player,List<InventorySnapshot.Receipt> receipts) {
        var packet=Decay.fromReceipts(receipts);
        if(!packet.items().isEmpty())channel.send(PacketDistributor.PLAYER.with(()->player),packet);
    }
    /** Display metadata only: names do not grant discovery, travel or management access. */
    public static void names(ServerPlayer player) {
        UniverseCatalog catalog=UniverseCatalog.get(player.server);
        Map<UUID,String> names=new LinkedHashMap<>();
        for(var view:catalog.list(player.getUUID(),false))names.put(view.id(),view.address());
        java.util.function.Consumer<ResourceLocation> add=dimension->catalog.forDimension(dimension)
            .ifPresent(entry->names.put(entry.id(),entry.address()));
        add.accept(player.level().dimension().location());
        if(PlayerPortalTarget.hasTarget(player))add.accept(PlayerPortalTarget.target(player,player.level().dimension().location()).dimension());
        for(var point:PortalWaypointStore.get(player))add.accept(point.dimension());
        for(var history:PortalHistoryStore.get(player)) {
            add.accept(history.source().dimension());add.accept(history.destination().dimension());
        }
        CompoundTag batch=new CompoundTag();
        for(var entry:names.entrySet()) {
            batch.putString(entry.getKey().toString(),entry.getValue());
            if(batch.getAllKeys().size()==256){sendNames(player,batch);batch=new CompoundTag();}
        }
        if(!batch.isEmpty())sendNames(player,batch);
    }
    /** Only the selected/saved note's display name and the reader's own visit mask, never the author's catalogue. */
    public static void noteName(ServerPlayer player, UniverseCatalog.Entry entry) {
        CompoundTag names = new CompoundTag();
        names.putString(entry.id().toString(),entry.address());
        sendNames(player,names);
    }

    private static void sendNames(ServerPlayer player,CompoundTag names) {
        CompoundTag data=new CompoundTag();data.put("names",names);
        CompoundTag visits=new CompoundTag();
        var catalog=UniverseCatalog.get(player.server);
        for(String id:names.getAllKeys())visits.putInt(id,visitedMask(catalog,player.getUUID(),UUID.fromString(id)));
        data.put("visits",visits);
        channel.send(PacketDistributor.PLAYER.with(()->player),new Snapshot(-1,data));
    }
    public static int visitedMask(UniverseCatalog catalog, UUID player, UUID id) {
        int result=0;
        for(UniverseDimension child:UniverseDimension.values())
            if(catalog.hasVisited(player,id,child))result|=1<<child.ordinal();
        return result;
    }
    // Additive Snapshot field. A rate change must not invalidate a pending selection or alias edit.
    public static final String OPENING_RATE="openingFuelCost";
    public static void openingRateChanged() {
        if (channel==null) return;
        var server=net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server==null) return;
        server.execute(()->{
            if (net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer()!=server) return;
            for (var player:server.getPlayerList().getPlayers()) {
                if (!(player.containerMenu instanceof PortalGunMenu menu)) continue;
                var data=new CompoundTag();
                data.putInt(OPENING_RATE,AddonConfig.settings().modules().fuelCost());
                channel.send(PacketDistributor.PLAYER.with(()->player),new Snapshot(menu.containerId,data));
            }
        });
    }
    /** Changes to visibility, row actions or delegation refresh open panels, including other players. */
    public static void catalogChanged(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) refreshPanel(player);
    }
    public static void refreshPanel(ServerPlayer player) {
        if (!(player.containerMenu instanceof PortalGunMenu)) return;
        CompoundTag data=new CompoundTag();data.putBoolean("refresh",true);
        channel.send(PacketDistributor.PLAYER.with(()->player),new Snapshot(-1,data));
    }
    private static void request(ServerPlayer player, Request request) {
        if (!(player.containerMenu instanceof PortalGunMenu menu) || menu.containerId != request.menu()
                || menu.hand().ordinal() != request.hand() || !menu.stillValid(player)
                || !cn.zzydd.ricktechnology.addon.upgrade.ModuleStore.interdimensionalAnchor(menu.gun())) return;
        UniverseRuntime runtime = UniverseRuntime.get(player.server);
        boolean manager = runtime.manager(player);
        boolean management = request.tab().equals("manage");
        boolean operator = player.hasPermissions(2);
        var catalog = runtime.catalog();
        UUID viewer = player.getUUID();
        boolean refreshOthers = false;
        String error = null;
        ResourceLocation selection = null;
        UUID searchResult = null;
        switch (request.action()) {
            case "LIST" -> {}
            case "SEARCH" -> {
                var found=runtime.catalog().resolve(request.argument()).orElse(null);
                String denied=found==null?null:UniverseTravel.accessError(player,menu.gun(),found.dimension(),runtime.catalog());
                if (!UniverseTravel.capable(player,menu.gun())) error = "module_required";
                else if(denied!=null)error=denied.toLowerCase(Locale.ROOT);
                else if (!runtime.catalog().learn(player.getUUID(), request.argument())) error = "missing";
                else searchResult = found.id();
            }
            case "ALIAS" -> { error=alias(player,runtime,request.argument()); }
            case "SELECT" -> {
                try {
                    UUID id = UUID.fromString(request.argument());
                    var entry=manager || catalog.visible(viewer, id) ? catalog.get(id) : null;
                    var child=UniverseDimension.values()[request.dimension()];
                    error=UniverseSelectionPolicy.error(entry,request.dimension(),
                        entry==null?0:visitedMask(runtime.catalog(),player.getUUID(),entry.id()));
                    if(error==null) {
                        selection=entry.dimension(child);
                        var denied=UniverseTravel.accessError(player,menu.gun(),selection,runtime.catalog());
                        if(denied!=null){error=denied.toLowerCase(Locale.ROOT);selection=null;}
                    }
                } catch(IllegalArgumentException invalid){error="invalid_address";}
                if(error!=null)Diagnostics.debug("UNIVERSE_UI_SELECTION_REJECTED","player",player.getUUID(),"reason",error);
            }
            case "SHARE", "FAVORITE", "UNFAVORITE" -> {
                try {
                    UUID id = UUID.fromString(request.argument());
                    boolean share = request.action().equals("SHARE");
                    if (!management || (!share && manager)) error = "permission";
                    else if (share) {
                        if (catalog.share(viewer, manager, id, request.revision())) refreshOthers = true;
                        else if (!catalog.alreadyShared(id)) error = "stale_or_locked";
                    } else if (!catalog.setFavorite(viewer, id, request.revision(), request.action().equals("FAVORITE"))) {
                        error = "stale_or_locked";
                    }
                    Diagnostics.debug("UNIVERSE_DIRECTORY_ACTION", "action", request.action(), "universe", id,
                        "player", viewer, "result", error == null ? "ok" : error);
                } catch (IllegalArgumentException invalid) { error = "invalid_address"; }
            }
            case "LOCK", "UNLOCK", "BLOCK", "OPEN", "DELETE" -> {
                try {
                    UUID id = UUID.fromString(request.argument());
                    if (!management || !manager) error = "permission";
                    else if (!runtime.manage(player, id, request.revision(), request.action())) error = "stale_or_locked";
                    else refreshOthers = true;
                } catch (IllegalArgumentException invalid) { error = "invalid_address"; }
            }
            case "DELEGATE", "REVOKE" -> {
                if (!operator || !request.tab().equals("delegates")) error = "permission";
                else try {
                    catalog.delegate(delegateId(player,request.argument()), request.action().equals("DELEGATE"));
                    refreshOthers = true;
                }
                catch (IllegalArgumentException invalid) { error = "invalid_address"; }
            }
            default -> { return; }
        }
        if (error != null) toast(player, Component.translatable("message.rick_technology_addon.universe." + error), false);
        CompoundTag response = new CompoundTag();
        response.putBoolean("manager", manager);
        response.putBoolean("operator", operator);
        response.putBoolean("management", management);
        response.putString("tab", request.tab());
        response.putLong("sequence", request.sequence());
        if (selection != null) response.putString("selection", selection.toString());
        if (searchResult != null) response.putUUID("found", searchResult);
        if (request.tab().equals("delegates")) {
            if (operator) writeDelegates(response, request, catalog, player.server);
        } else {
            response.putInt(OPENING_RATE,AddonConfig.settings().modules().fuelCost());
            writeRows(response, request, runtime, player, manager, searchResult);
        }
        channel.send(PacketDistributor.PLAYER.with(() -> player), new Snapshot(menu.containerId, response));
        if (refreshOthers) catalogChanged(player.server);
    }

    private static void writeRows(CompoundTag response, Request request, UniverseRuntime runtime,
                                  ServerPlayer player, boolean manager, UUID searchResult) {
        UniverseCatalog catalog = runtime.catalog();
        UUID viewer = player.getUUID();
        boolean management = request.tab().equals("manage");
        boolean favorites = request.tab().equals("favorites");
        boolean fullManagement = management && manager;
        List<UniverseCatalog.View> views = catalog.list(viewer, fullManagement || (favorites && manager));
        if (favorites) {
            Set<UUID> waypoints = new HashSet<>();
            for (var point : PortalWaypointStore.get(player)) {
                UUID id = WorldMountAdapter.id(point.dimension());
                if (id != null) waypoints.add(id);
            }
            views = views.stream().filter(view -> catalog.favorite(viewer, view.id()) || waypoints.contains(view.id())
                || (manager && view.locked())).toList();
        } else if (management && !manager) {
            views = views.stream().filter(view -> view.state() != UniverseCatalog.State.MISSING
                && view.state() != UniverseCatalog.State.DRAINING).toList();
        }
        var rows = new ListTag();
        int offset = request.offset();
        if (searchResult != null) {
            for (int i = 0; i < views.size(); i++) {
                if (views.get(i).id().equals(searchResult)) { offset = i; break; }
            }
        }
        for (var view : window(views, offset, request.pageSize(), response)) {
            CompoundTag row = directoryRow(catalog, viewer, view, management, manager);
            if (fullManagement) row.put("details", runtime.details(view.id()));
            rows.add(row);
        }
        response.put("rows", rows);
        if (fullManagement) {
            response.putLong("disk", runtime.storage().used()); response.putLong("reserved", runtime.storage().reserved());
            response.putLong("usable", runtime.storage().usable()); response.putLong("sampledAt", runtime.storage().sampledAtMillis());
        }
    }

    /** The ordinary management page receives a separate, minimal wire representation. */
    static CompoundTag directoryRow(UniverseCatalog catalog, UUID viewer, UniverseCatalog.View view,
                                    boolean management, boolean manager) {
        CompoundTag row = new CompoundTag();
        row.putUUID("id", view.id());
        row.putString("address", view.address());
        row.putLong("revision", view.revision());
        // 使用现有 NBT 行的可选字段，不发送种子、主题或其他玩家的访问状态。
        int opening = catalog.openingUses(view.id());
        if (opening > 1) row.putInt("openingUses", opening);
        if (management) {
            row.putBoolean("starred", manager ? view.locked() : catalog.favorite(viewer, view.id()));
            row.putBoolean("canShare", catalog.canShare(view.id()));
            if (!manager) return row;
        }
        row.putString("kind", view.kind().name()); row.putString("theme", view.theme() == null ? "UNKNOWN" : view.theme().name());
        var entry = catalog.get(view.id());
        row.putBoolean("selectable", UniverseSelectionPolicy.error(entry, 0, 0) == null);
        if (manager) {
            row.putString("state", view.state().name()); row.putBoolean("locked", view.locked());
            row.putBoolean("blocked", view.blocked());
        }
        row.putString("alias", catalog.alias(viewer, view.id()));
        row.putInt("visited", visitedMask(catalog, viewer, view.id()));
        // Only the recipient's own visits can reveal traits or the seed.
        if (view.theme() != null) {
            if (view.kind() == UniverseCatalog.Kind.DIFFERENT_SEED) row.putLong("seed", entry.seed());
            row.putString("traits", entry.traits().description());
        }
        return row;
    }

    static <T> List<T> window(List<T> items, int requestedOffset, int requestedSize, CompoundTag response) {
        int size = Math.max(1, Math.min(64, requestedSize));
        int offset = Math.max(0, Math.min(requestedOffset, Math.max(0, items.size() - size)));
        response.putInt("offset", offset); response.putInt("total", items.size());
        return items.subList(offset, offset + Math.min(size, items.size() - offset));
    }

    private static void writeDelegates(CompoundTag response, Request request, UniverseCatalog catalog, MinecraftServer server) {
        var rows = new ListTag();
        for (UUID id : window(catalog.delegates().stream().sorted().toList(), request.offset(), request.pageSize(), response)) {
            CompoundTag row = new CompoundTag(); row.putUUID("id", id);
            var online = server.getPlayerList().getPlayer(id);
            row.putString("name", online == null ? id.toString() : online.getGameProfile().getName());
            rows.add(row);
        }
        response.put("delegates", rows);
    }
    private static UUID delegateId(ServerPlayer sender,String input) {
        var online=sender.server.getPlayerList().getPlayerByName(input.trim());
        return online!=null?online.getUUID():UUID.fromString(input.trim());
    }
    private static String alias(ServerPlayer player,UniverseRuntime runtime,String argument) {
        if(argument.length()<37||argument.charAt(36)!='|')return "invalid_alias";
        try {
            UUID id=UUID.fromString(argument.substring(0,36));
            var entry=runtime.catalog().get(id);
            if(entry==null)return "missing";
            if(runtime.manager(player))runtime.catalog().learn(player.getUUID(),entry.address());
            return runtime.catalog().alias(player.getUUID(),id,argument.substring(37))?null:"invalid_alias";
        }catch(IllegalArgumentException invalid){return "invalid_alias";}
    }
}
