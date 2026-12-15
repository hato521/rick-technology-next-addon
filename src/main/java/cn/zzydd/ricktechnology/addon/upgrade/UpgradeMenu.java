/** 【主附属】本体枪面板可打开附属六槽升级菜单；保存/装卸通知 ModuleStore，保留原枪物品身份。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code Diagnostics.java}、{@code upgrade/ModuleStore.java}、{@code server/RefundService.java}
 * {@code upgrade/UpgradeItem.java}、{@code upgrade/UpgradeRegistry.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code network/AddonNetwork.java}、{@code upgrade/UpgradeRegistry.java}、{@code client/UpgradeScreen.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.server.RefundService;
import net.minecraft.core.NonNullList;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkHooks;

/** Vanilla container transactions, with the edited gun locked for this menu's entire lifetime. */
public final class UpgradeMenu extends AbstractContainerMenu {
    public static final int COLUMNS=Math.min(6,ModuleStore.SLOT_COUNT);
    public static final int ROWS=(ModuleStore.SLOT_COUNT+COLUMNS-1)/COLUMNS;
    public static final int WIDTH=180, INVENTORY_Y=72+ROWS*18, HEIGHT=INVENTORY_Y+77;
    private final java.util.Map<net.minecraft.resources.ResourceLocation, cn.zzydd.mcmod.rick_technology.menu.SplitIntData> readings=new java.util.HashMap<>();
    private final Inventory inventory;
    private final int gunSlot;
    private final ItemStack gun;
    private final ModuleContainer modules;
    public static final int TOGGLE_WEAPON=1;
    // Independent server data also covers offhand guns absent from native inventory menu slots.
    private final ContainerData weaponData=new SimpleContainerData(4);
    private long warnedAt;
    private int warnedDirection;

    public boolean trapWarning(){return weaponData.get(3)!=0;}
    /** Opening another menu or reversing scroll cannot confirm a destructive roll from a prior gesture. */
    public boolean allowModeChange(ServerPlayer player,int direction){
        if(direction==0 || !cn.zzydd.ricktechnology.addon.weapon.PortalWeaponService.hasTrap(player,gun())){
            warnedDirection=0;
            return true;
        }
        long now=player.server.overworld().getGameTime();
        if(warnedDirection==direction && now-warnedAt<40){
            if(now-warnedAt<3)return false;
            warnedDirection=0;
            return true;
        }
        warnedDirection=direction;
        warnedAt=now;
        broadcastChanges();
        return false;
    }
    private java.util.Map<String,String> administratorValues=java.util.Map.of();
    private cn.zzydd.ricktechnology.addon.config.AddonConfigFile.Settings lastConfig;
    private boolean lastAdministrator;
    public java.util.Map<String,String> administratorValues(){return administratorValues;}
    public void administratorValues(java.util.Map<String,String> values){administratorValues=values;}
    public UpgradeMenu(int id,Inventory inventory,FriendlyByteBuf buffer){
        this(id,inventory,readSlot(buffer));
        administratorValues=cn.zzydd.ricktechnology.addon.network.GearSettings.readValues(buffer);
    }
    public UpgradeMenu(int id,Inventory inventory,int gunSlot) {
        this(UpgradeRegistry.UPGRADE_MENU.get(),id,inventory,gunSlot);
    }
    UpgradeMenu(MenuType<?> type,int id,Inventory inventory,int gunSlot) {
        super(type,id);
        if(!validSlot(gunSlot))throw new IllegalArgumentException("Invalid module gun slot");
        this.inventory=inventory;this.gunSlot=gunSlot;this.gun=inventory.getItem(gunSlot);
        modules=new ModuleContainer();
        for(int slot=0;slot<ModuleStore.SLOT_COUNT;slot++) {
            final int index=slot;
            addSlot(new Slot(modules,slot,moduleX(slot),moduleY(slot)) {
                @Override public boolean mayPlace(ItemStack stack){return modules.canPlaceItem(index,stack);}
                @Override public int getMaxStackSize(){return 1;}
            });
        }
        for(int row=0;row<3;row++)for(int col=0;col<9;col++)addPlayerSlot(col+row*9+9,9+18*col,INVENTORY_Y+18*row);
        for(int col=0;col<9;col++)addPlayerSlot(col,9+18*col,INVENTORY_Y+58);
        updateWeaponData();addDataSlots(weaponData);
        PanelExtension.bind((key,source)->{
            var value=inventory.player.level().isClientSide
                    ? cn.zzydd.mcmod.rick_technology.menu.SplitIntData.client(0)
                    : cn.zzydd.mcmod.rick_technology.menu.SplitIntData.server(source);
            readings.put(key,value);addDataSlot(value.lowSlot());addDataSlot(value.highSlot());
        },this::gun,inventory.player);
    }
    public static int moduleX(int slot){return (WIDTH-COLUMNS*18)/2+1+(slot%COLUMNS)*18;}
    public static int moduleY(int slot){return 47+(slot/COLUMNS)*18;}
    /** Client reads the synchronized inventory copy; server validation retains the original identity. */
    public int value(net.minecraft.resources.ResourceLocation key){return readings.get(key).get();}
    public ItemStack gun(){return inventory.getItem(gunSlot);}
    public InteractionHand hand(){return gunSlot==40?InteractionHand.OFF_HAND:InteractionHand.MAIN_HAND;}
    /** Entry visibility follows the synchronized physical gun, independently of resident travel ability. */
    public boolean anchorInstalled(){return ModuleStore.interdimensionalAnchor(gun());}
    public boolean lethalInstalled(){return weaponData.get(0)!=0;}
    public boolean lethalActive(){return lethalInstalled()&&weaponData.get(2)!=0;}
    public int weaponMode(){return cn.zzydd.ricktechnology.addon.weapon.WeaponMode.fromId(weaponData.get(1)).id();}
    private void updateWeaponData(){
        weaponData.set(0,ModuleStore.lethal(gun())?1:0);weaponData.set(1,ModuleStore.weaponMode(gun()));
        weaponData.set(2,ModuleStore.lethalActive(gun())?1:0);
        if(inventory.player instanceof ServerPlayer player){
            if(warnedDirection!=0 && (!ModuleStore.lethalActive(gun()) || player.server.overworld().getGameTime()-warnedAt>=40))warnedDirection=0;
            weaponData.set(3,warnedDirection==0?0:1);
        }
    }
    @Override public void broadcastChanges(){
        if(inventory.player instanceof ServerPlayer player){
            var config=cn.zzydd.ricktechnology.addon.config.AddonConfig.settings();
            boolean admin=cn.zzydd.ricktechnology.addon.network.GearSettings.administrator(player);
            if(lastAdministrator!=admin||admin&&lastConfig!=config){
                lastAdministrator=admin;lastConfig=config;
                cn.zzydd.ricktechnology.addon.network.AddonNetwork.send(player,
                    new cn.zzydd.ricktechnology.addon.network.GearSettings.Reply(containerId,0,"",
                        cn.zzydd.ricktechnology.addon.network.GearSettings.serverValues(player)));
            }
            updateWeaponData();cn.zzydd.ricktechnology.addon.citadel.CitadelAdmin.session(this).synchronize(player,this);
        }
        super.broadcastChanges();
    }
    /** ModuleStore.save and WeaponService.cycle/toggle share this committed-state update.
     * The native -2 packet uses inventory indices and includes offhand, absent from menu Slots. */
    public void syncGun(ServerPlayer player){
        if(player.containerMenu!=this||!stillValid(player))return;
        inventory.setChanged();broadcastChanges();
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket(-2,0,gunSlot,gun()));
    }
    private static boolean validSlot(int slot){return slot>=0&&(slot<36||slot==40);}
    private static int readSlot(FriendlyByteBuf b){int slot=b.readVarInt();if(!validSlot(slot))throw new IllegalArgumentException("Invalid module slot");return slot;}
    private void addPlayerSlot(int inventorySlot,int x,int y) {
        // Slot.index is the menu ordinal; capture the inventory index under a distinct name.
        addSlot(new Slot(inventory,inventorySlot,x,y) {
            @Override public boolean mayPickup(Player player){return inventorySlot!=gunSlot;}
            @Override public boolean mayPlace(ItemStack item){return inventorySlot!=gunSlot;}
        });
    }
    @Override public boolean stillValid(Player player) {
        return player==inventory.player&&player.isAlive()&&(player.level().isClientSide||inventory.getItem(gunSlot)==gun)
            &&ModuleStore.supported(inventory.getItem(gunSlot));
    }
    @Override public void clicked(int slot,int button,ClickType type,Player player) {
        if(!stillValid(player)||type==ClickType.SWAP&&button==gunSlot)return;
        if(slot>=ModuleStore.SLOT_COUNT&&slot<slots.size()&&slots.get(slot).container==inventory&&slots.get(slot).getContainerSlot()==gunSlot)return;
        super.clicked(slot,button,type,player);
    }
    @Override public ItemStack quickMoveStack(Player player,int index) {
        if(!stillValid(player)||index<0||index>=slots.size())return ItemStack.EMPTY;
        Slot slot=slots.get(index);if(!slot.hasItem()||!slot.mayPickup(player))return ItemStack.EMPTY;
        ItemStack current=slot.getItem(),original=current.copy();int count=ModuleStore.SLOT_COUNT;
        if(index<count) {
            if(!moveItemStackTo(current,count,slots.size(),true))return ItemStack.EMPTY;
        } else if(current.getItem() instanceof UpgradeItem) {
            if(!moveItemStackTo(current,0,count,false))return ItemStack.EMPTY;
        } else if(index<count+27) {
            if(!moveItemStackTo(current,count+27,slots.size(),false))return ItemStack.EMPTY;
        } else if(!moveItemStackTo(current,count,count+27,false))return ItemStack.EMPTY;
        if(current.isEmpty())slot.set(ItemStack.EMPTY);else slot.setChanged();
        if(current.getCount()==original.getCount())return ItemStack.EMPTY;
        slot.onTake(player,current);return original;
    }
    @Override public boolean clickMenuButton(Player player,int button) {
        if((button!=0&&button!=TOGGLE_WEAPON)||!stillValid(player)||!(player instanceof ServerPlayer server))return false;
        InteractionHand hand=gunSlot==40?InteractionHand.OFF_HAND:InteractionHand.MAIN_HAND;
        if(hand==InteractionHand.MAIN_HAND&&inventory.selected!=gunSlot){server.closeContainer();return false;}
        if(button==TOGGLE_WEAPON)return cn.zzydd.ricktechnology.addon.weapon.WeaponService.toggle(server,this);
        PortalGunMenu.open(server,hand);
        Diagnostics.info("MODULE_UI_RETURN","owner",player.getUUID(),"gun",RefundService.identify(gun));return true;
    }
    @Override public void removed(Player player) {
        super.removed(player);
        if(!player.level().isClientSide)Diagnostics.info("MODULE_UI_CLOSED","owner",player.getUUID(),"slot",gunSlot);
    }
    public static void open(ServerPlayer player,int containerId,int handId) {
        if(!(player.containerMenu instanceof PortalGunMenu panel)||panel.containerId!=containerId||panel.hand().ordinal()!=handId)return;
        int slot=panel.hand()==InteractionHand.OFF_HAND?40:player.getInventory().selected;
        ItemStack gun=player.getInventory().getItem(slot);if(!ModuleStore.supported(gun)||!panel.stillValid(player))return;
        RefundService.identify(gun);
        NetworkHooks.openScreen(player,new SimpleMenuProvider((id,inventory,p)->new UpgradeMenu(id,inventory,slot),
            Component.translatable("gui.rick_technology_addon.upgrades")),buffer->{
                buffer.writeVarInt(slot);
                cn.zzydd.ricktechnology.addon.network.GearSettings.writeValues(buffer,
                    cn.zzydd.ricktechnology.addon.network.GearSettings.serverValues(player));
            });
        Diagnostics.info("MODULE_UI_OPENED","owner",player.getUUID(),"gun",RefundService.identify(gun),"slot",slot,"capacity",ModuleStore.SLOT_COUNT);
    }
    private final class ModuleContainer extends SimpleContainer {
        private boolean ready;
        ModuleContainer() {
            super(ModuleStore.SLOT_COUNT);
            var saved=ModuleStore.load(gun);for(int i=0;i<saved.size();i++)setItem(i,saved.get(i));ready=true;
        }
        @Override public int getMaxStackSize(){return 1;}
        @Override public boolean canPlaceItem(int slot,ItemStack stack) {
            if(!(stack.getItem() instanceof UpgradeItem upgrade)||!(gun.getItem() instanceof PortalGunItem item)||!upgrade.kind.fits(item.tier()))return false;
            for (int i=0; i<getContainerSize(); i++) {
                if (i==slot || !(getItem(i).getItem() instanceof UpgradeItem other)) continue;
                if (upgrade.kind==other.kind && !upgrade.kind.reagent()) return false;
                if (upgrade.kind==UpgradeKind.DICE && other.kind.reagent()
                        || other.kind==UpgradeKind.DICE && upgrade.kind.reagent()) return false;
            }
            return true;
        }
        @Override public void setChanged() {
            super.setChanged();
            if(!ready||!(inventory.player instanceof ServerPlayer owner)||inventory.getItem(gunSlot)!=gun)return;
            NonNullList<ItemStack> saved=NonNullList.withSize(ModuleStore.SLOT_COUNT,ItemStack.EMPTY);
            for(int i=0;i<saved.size();i++)saved.set(i,getItem(i));
            ModuleStore.save(owner,gun,saved);
        }
    }
}
