package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.inventory.LocalInventories;
import cn.zzydd.ricktechnology.addon.compat.CarriedEquipment;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import java.lang.ref.WeakReference;
import java.util.*;
import net.minecraftforge.items.ItemStackHandler;

/**
 * Linked: ModuleStackMixin/native slot notifications -> cached container tree -> ModuleClock.
 * Only first observation, real contents changes, saves/transfers and reached deadlines inspect
 * contents. Normal ticks confirm the root and already-known guns; no periodic inventory scan.
 */
public final class CarriedContainers {
    private static final ThreadLocal<State> STATE=ThreadLocal.withInitial(State::new);
    private static final ThreadLocal<Boolean> CAPS_SAVE=ThreadLocal.withInitial(()->false);
    private static final ThreadLocal<Boolean> SAVING_STACK=ThreadLocal.withInitial(()->false);
    private static final ThreadLocal<ItemStack> BINDING=new ThreadLocal<>();
    private static final class State {
        final Set<Session> sessions=Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<AbstractContainerMenu> menus=Collections.newSetFromMap(new WeakHashMap<>());
        final Map<ItemStackHandler,WeakReference<ItemStack>> handlers=new WeakHashMap<>();
        final Set<net.minecraft.world.item.Item> unsupportedReported=new HashSet<>();
    }
    private record Gun(ItemStack original,ItemStack current) {}
    public static final class Session extends WeakReference<ItemStack> {
        final WeakReference<ServerPlayer> owner;
        final ItemStack contents;
        final List<LocalInventories.Edit> edits=new ArrayList<>();
        final List<Gun> guns=new ArrayList<>();
        CompoundTag original;
        int slot;
        long lastSeen,validated=Long.MIN_VALUE;
        boolean dirty,writing,refilled,active=true;
        LocalInventories.Token token;
        Session(ServerPlayer player,ItemStack root,int slot,long now) {
            super(root);owner=new WeakReference<>(player);this.slot=slot;lastSeen=now;
            BINDING.set(root);
            try {original=root.save(new CompoundTag()).copy();}
            finally {BINDING.remove();}
            contents=root.copy();token=new LocalInventories.Token(root);
        }
        boolean present(ServerPlayer player,long now) {
            ItemStack root=get();
            if(!active||dirty||owner.get()!=player||lastSeen!=now||root==null
                    ||(slot>=0?player.getInventory().getItem(slot)!=root:!CarriedEquipment.contains(player,root)))return false;
            if(validated!=now) {
                validated=now;
                if(!inventory().matches(root.save(new CompoundTag()))){dirty=true;return false;}
            }
            return true;
        }
        void refilled() {refilled=true;}
        LocalInventories.Edit inventory() {return edits.get(edits.size()-1);}
        ItemStack snapshot() {
            for(Gun gun:guns) {
                var saved=ModuleClock.forSave(gun.current());
                if(saved!=gun.current())LocalInventories.restore(gun.current(),saved.save(new CompoundTag()));
            }
            for(var edit:edits)edit.write();
            return contents.copy();
        }
        void commit() {
            ItemStack root=get();ServerPlayer player=owner.get();
            if(root==null)return;
            // A third party may edit an item without a vanilla menu notification. Never overwrite it.
            CompoundTag latest=root.save(new CompoundTag());
            if(!inventory().matches(latest)){dirty=true;return;}
            writing=true;
            try {
                LocalInventories.restore(root,inventory().merge(latest,snapshot().save(new CompoundTag())));
                if(player!=null)CarriedEquipment.changed(player,root);
                original=root.save(new CompoundTag()).copy();
                inventory().rebase(original);
                token=new LocalInventories.Token(root);
                if((Object)root instanceof CarriedContainerAccess access)access.rtaddon$containerToken(token);
                for(int i=0;i<guns.size();i++) {
                    ItemStack current=guns.get(i).current();guns.set(i,new Gun(current.copy(),current));
                }
            } finally {writing=false;refilled=false;}
        }
        void stop(boolean commit) {
            if(!active)return;
            if(commit)commit();
            active=false;
            for(Gun gun:guns)ModuleClock.beforeTransfer(gun.current());
            ItemStack root=get();
            if((Object)root instanceof CarriedContainerAccess access&&access.rtaddon$containerSession()==this) {
                access.rtaddon$containerSession(null);access.rtaddon$containerChecked(false);
            }
            STATE.get().sessions.remove(this);
        }
    }
    private CarriedContainers() {}
    public static void clear() {STATE.remove();CAPS_SAVE.remove();SAVING_STACK.remove();BINDING.remove();}
    public static void serializedHandler(ItemStackHandler handler) {
        ItemStack root=BINDING.get();
        if(root!=null)STATE.get().handlers.put(handler,new WeakReference<>(root));
    }
    public static void handlerChanged(ItemStackHandler handler) {
        var owner=STATE.get().handlers.get(handler);
        if(owner!=null){ItemStack root=owner.get();if(root!=null)changed(root);}
    }
    public static void observe(ServerPlayer player,ItemStack root,int reportedSlot) {
        if(!((Object)root instanceof CarriedContainerAccess access)||root.isEmpty())return;
        var inventory=player.getInventory();
        int slot=reportedSlot>=0&&reportedSlot<inventory.getContainerSize()&&inventory.getItem(reportedSlot)==root
            ?reportedSlot:inventory.getItem(40)==root?40:-1;
        // Forge armor adapters can report an armor-local index. This is four identity checks,
        // not a scan of the player's inventory or any container contents.
        if(slot<0)for(int i=36;i<40;i++)if(inventory.getItem(i)==root){slot=i;break;}
        if(slot<0)return;
        observe(player,root,slot,access);
    }
    public static void observeEquipment(ServerPlayer player) {
        for(var slot:CarriedEquipment.slots(player)) {
            ItemStack root=slot.get();
            if(!root.isEmpty()&&(Object)root instanceof CarriedContainerAccess access)
                observe(player,root,-1,access);
        }
    }
    private static void observe(ServerPlayer player,ItemStack root,int slot,CarriedContainerAccess access) {
        watch(player,player.inventoryMenu);watch(player,player.containerMenu);
        if(ModuleStore.supported(root)){access.rtaddon$containerChecked(true);return;}
        Session session=access.rtaddon$containerSession();
        var token=access.rtaddon$containerToken();
        if(session==null&&access.rtaddon$containerChecked()&&token!=null&&!token.changed(root))return;
        if(session!=null&&session.token.changed(root))session.dirty=true;
        long now=ModuleClock.time(player.server);
        if(session!=null&&(session.owner.get()!=player||now-session.lastSeen>1)) {
            session.stop(true);session=null;
        }
        if(session==null||session.dirty) {
            Session old=session;
            if(old!=null)old.stop(false);
            access.rtaddon$containerChecked(true);
            try {
                Session fresh=new Session(player,root,slot,now);
                access.rtaddon$containerToken(fresh.token);
                if(!walk(fresh.contents,fresh,old,0,new int[]{LocalInventories.MAX_ITEMS}))return;
                fresh.inventory().rebase(fresh.original);
                session=fresh;access.rtaddon$containerSession(session);STATE.get().sessions.add(session);
                Diagnostics.debug("MODULE_CONTAINER_OBSERVED","owner",player.getUUID(),"guns",session.guns.size(),"equipped",slot<0);
            } catch(RuntimeException unsupported) {
                access.rtaddon$containerToken(LocalInventories.Token.shallow(root));
                if(STATE.get().unsupportedReported.add(root.getItem()))
                    Diagnostics.warn("MODULE_CONTAINER_UNSUPPORTED","item",root.getItem(),"reason",unsupported.toString());
                return;
            }
        }
        session.slot=slot;session.lastSeen=now;
        for(Gun gun:session.guns)ModuleClock.containedTick(player,gun.current(),session);
    }
    private static boolean walk(ItemStack stack,Session session,Session old,int depth,int[] budget) {
        if(depth>LocalInventories.MAX_DEPTH||--budget[0]<0)
            throw new IllegalArgumentException("Carried container nesting budget exceeded");
        if(stack.isEmpty()||LocalInventories.remote(stack))return false;
        if(ModuleStore.reagent(stack)) {
            ItemStack original=stack.copy();
            if(old!=null)for(var iterator=old.guns.iterator();iterator.hasNext();) {
                Gun previous=iterator.next();
                if(original.save(new CompoundTag()).equals(previous.original().save(new CompoundTag()))) {
                    LocalInventories.restore(stack,previous.current().save(new CompoundTag()));iterator.remove();break;
                }
            }
            session.guns.add(new Gun(original,stack));return true;
        }
        var edit=LocalInventories.item(stack);if(edit==null)return false;
        for(var view:edit.views())for(ItemStack child:view.items())walk(child,session,old,depth+1,budget);
        session.edits.add(edit);return true;
    }
    public static void changed(ItemStack root) {
        if(!((Object)root instanceof CarriedContainerAccess access))return;
        var session=access.rtaddon$containerSession();
        if(session!=null) {if(!session.writing)session.dirty=true;}
        else access.rtaddon$containerChecked(false);
    }
    private static void watch(ServerPlayer player,AbstractContainerMenu menu) {
        if(menu==null||!STATE.get().menus.add(menu))return;
        WeakReference<ServerPlayer> owner=new WeakReference<>(player);
        menu.addSlotListener(new ContainerListener() {
            public void slotChanged(AbstractContainerMenu current,int index,ItemStack ignored) {
                ServerPlayer live=owner.get();
                if(live==null||index<0||index>=current.slots.size())return;
                var slot=current.slots.get(index);
                if(slot.container==live.getInventory())changed(slot.getItem());
                else for(Session session:STATE.get().sessions)
                    if(session.owner.get()==live&&session.slot<0)session.dirty=true;
            }
            public void dataChanged(AbstractContainerMenu current,int index,int value) {}
        });
    }
    public static void beforeMenu(ServerPlayer player) {
        for(Session session:new ArrayList<>(STATE.get().sessions))
            if(session.owner.get()==player)session.stop(true);
    }
    static void finishObservations(long now) {
        for(Session session:new ArrayList<>(STATE.get().sessions))
            if(session.lastSeen!=now)session.stop(true);
    }
    static void flush() {
        for(Session session:new ArrayList<>(STATE.get().sessions))if(session.refilled)session.commit();
    }
    public static void beforeTransfer(ItemStack root) {
        if((Object)root instanceof CarriedContainerAccess access) {
            Session session=access.rtaddon$containerSession();if(session!=null&&!session.writing)session.stop(true);
        }
    }
    public static ItemStack forSave(ItemStack root) {
        if((Object)root instanceof CarriedContainerAccess access) {
            Session session=access.rtaddon$containerSession();
            if(session!=null&&session.active) {
                CompoundTag latest=root.save(new CompoundTag());
                if(session.inventory().matches(latest))
                    return ItemStack.of(session.inventory().merge(latest,session.snapshot().save(new CompoundTag())));
                session.dirty=true;
            }
        }
        return root;
    }
    public static void loggedOut(ServerPlayer player) {beforeMenu(player);}
    public static boolean savingPlayerCaps() {return CAPS_SAVE.get()&&!SAVING_STACK.get();}
    public static CompoundTag saveStack(ItemStack stack,CompoundTag tag) {
        SAVING_STACK.set(true);
        try {return ModuleClock.forSave(stack).save(tag);}
        finally {SAVING_STACK.set(false);}
    }
    public static CompoundTag savePlayerCaps(java.util.function.Supplier<CompoundTag> original) {
        boolean previous=CAPS_SAVE.get();CAPS_SAVE.set(true);
        try {return original.get();}
        finally {CAPS_SAVE.set(previous);}
    }
}
