package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.ricktechnology.addon.config.*;
import cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.ForgeConfigSpec;
import java.lang.reflect.Field;
import java.util.UUID;

/** Integration checks through transformed native inventory/setter/save/transfer routes.
 * Like the original harness, this supplies inventory identity and server time only, not FML.
 * Assertions inspect persisted contracts and actual refills, never the private deadline queue.
 */
public final class DynamicModuleRuntimeTest {
    public static final class DynamicPlayerFixture extends ServerPlayer {
        Inventory inventory;
        RandomSource random;
        private DynamicPlayerFixture(){super(null,null,null);}
        @Override public Inventory getInventory(){return inventory;}
        @Override public RandomSource getRandom(){return random;}
        @Override public Level level(){return null;}
        @Override public UUID getUUID(){return new UUID(0,2);}
    }
    private static final class PlannedRandom extends net.minecraft.world.level.levelgen.LegacyRandomSource {
        int calls;
        boolean last;
        PlannedRandom(){super(21);}
        @Override public int nextInt(int bound){
            boolean position=(calls++&1)==0;
            return position?(last?bound-1:Math.max(0,3*bound/4-1)):0;
        }
    }
    private final DynamicPlayerFixture player;
    private final PortalGunItem gunItem;
    private final Item module;
    private final Field tickField,current;
    private final ForgeConfigSpec.IntValue capacity;
    private final AddonConfigFile.Settings settings;
    private PlannedRandom random;
    private int tick;

    private DynamicModuleRuntimeTest(DynamicPlayerFixture player,PortalGunItem gunItem,Item module,
                                     Field tickField,Field current,ForgeConfigSpec.IntValue capacity,
                                     AddonConfigFile.Settings settings){
        this.player=player;this.gunItem=gunItem;this.module=module;this.tickField=tickField;
        this.current=current;this.capacity=capacity;this.settings=settings;
    }
    public static void verify(ModuleInventoryRuntimeTest.PlayerFixture original,PortalGunItem gunItem,
                              Item module,Field tickField)throws Exception {
        var current=AddonConfig.class.getDeclaredField("current");current.setAccessible(true);
        var old=(AddonConfigFile.Settings)current.get(null);
        ForgeConfigSpec.IntValue capacity=cn.zzydd.mcmod.rick_technology.config.ServerConfig.SPEC.getValues().get("portalGun.green.internalPortalFluid");
        int oldCapacity=capacity.get(),oldTick=tickField.getInt(original.server);
        var uf=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");uf.setAccessible(true);
        var unsafe=(sun.misc.Unsafe)uf.get(null);
        var player=(DynamicPlayerFixture)unsafe.allocateInstance(DynamicPlayerFixture.class);
        player.inventory=new Inventory(player);
        var server=ServerPlayer.class.getDeclaredField("server");server.setAccessible(true);server.set(player,original.server);
        var test=new DynamicModuleRuntimeTest(player,gunItem,module,tickField,current,capacity,old);
        try {
            test.sameBucket();test.setterAfterInventory();test.capacityReload();test.sameTickSaveAndTransfer();
            test.virtualFuel();test.quietPhase();test.fixedDynamicRoundTrip();test.cycleBoundary();test.handleLifecycle();
            test.stackedSpeeds();test.stackedChangesAndTransfer();
        } finally {
            for(ItemStack stack:player.inventory.items)PortalFluidBilling.finish(stack);
            ModuleClock.clear();capacity.set(oldCapacity);current.set(null,old);tickField.setInt(original.server,oldTick);
        }
        System.out.println("PASS dynamic native module integration: same-bucket stability; post-inventory setters; native capacity reload; same-tick save/transfer and offline resume; virtual fuel ledger; post-refill quiet rescale; fixed/dynamic round trip; inclusive cycle-end position, one attempt and one draw pair per cycle; 1..slot-capacity stacked speeds through transformed inventory, exact countdown progress, add/remove old-rate settlement, quiet preservation, pause/resume and final removal; fixture is not an FML/modpack run");
        java.nio.file.Files.writeString(java.nio.file.Path.of("build/test-dynamic-module.result.txt"),"PASS dynamic native module integration: resource changes, capacity reload, same-tick save/transfer, virtual account, quiet rescale, fixed/dynamic round trip, cycle boundary, transient handle copy/transfer/generation/weak collection; 1..slot-capacity stacked speeds, no amount/random multiplication, old-rate settlement, immutable autosaves, quiet state, native transfer/resume/final removal\n");
    }
    private void options(ModuleOptions options)throws Exception {
        current.set(null,new AddonConfigFile.Settings(settings.moreDebugInfo(),settings.maxBindingsPerPlayer(),
            settings.ySearchMaxAttempts(),settings.ySearchMaxTicks(),settings.ySafeBlocks(),settings.emergencyChunkLoading(),
            settings.pingTeleportSeconds(),settings.pingBlockedBlocks(),settings.emergencyOpenTicks(),settings.emergencyFallMinHeight(),
            options,settings.ySearchEnabled(),settings.moduleOverloadRefund(),settings.voidPhase()));
    }
    private ItemStack fresh(int fluid,ModuleOptions options)throws Exception {
        ModuleClock.clear();player.inventory.clearContent();capacity.set(1000);options(options);
        random=new PlannedRandom();player.random=random;tick=10000;tickField.setInt(player.server,tick);
        var gun=new ItemStack(gunItem);fluid(gun,fluid);
        var contents=NonNullList.withSize(ModuleStore.SLOT_COUNT,ItemStack.EMPTY);contents.set(0,new ItemStack(module));
        ModuleStore.writeContents(gun,contents);player.inventory.setItem(0,gun);
        return gun;
    }
    private void start(){player.inventory.tick();ModuleClock.serverTick(player.server);}
    private void inventoryNext()throws Exception {tickField.setInt(player.server,++tick);player.inventory.tick();}
    private void advance(int count)throws Exception {
        for(int i=0;i<count;i++){inventoryNext();ModuleClock.serverTick(player.server);}
    }
    private static void fluid(ItemStack gun,int amount){PortalGunData.setFluid(gun,amount,PortalGunTier.RICK);}
    private ItemStack saved(){
        ListTag inventory=player.inventory.save(new ListTag());
        for(int i=0;i<inventory.size();i++)if(inventory.getCompound(i).getByte("Slot")==0)return ItemStack.of(inventory.getCompound(i));
        throw new AssertionError("Missing saved test gun");
    }
    private CompoundTag plan(){return ModuleStore.data(saved());}
    private static void expect(CompoundTag tag,long period,long remaining,long delay,boolean pending,String reason){
        assert tag.getLong(RefillSchedule.PERIOD)==period:reason+" period: "+tag;
        assert tag.getLong(RefillSchedule.REMAINING)==remaining:reason+" remaining: "+tag;
        assert tag.getLong(RefillSchedule.DELAY)==delay:reason+" delay: "+tag;
        assert tag.getBoolean(RefillSchedule.PENDING)==pending:reason+" pending: "+tag;
        assert RefillSchedule.validPlan(tag,remaining):reason+" persisted contract must validate";
    }
    private static void sameDraw(CompoundTag a,CompoundTag b){
        assert a.getLong(RefillSchedule.POSITION)==b.getLong(RefillSchedule.POSITION);
        assert a.getLong(RefillSchedule.POSITION_PERIOD)==b.getLong(RefillSchedule.POSITION_PERIOD);
        assert a.getInt(RefillSchedule.AMOUNT)==b.getInt(RefillSchedule.AMOUNT);
    }
    private void sameBucket()throws Exception {
        ItemStack gun=fresh(500,new ModuleOptions(1.0,10.0,1,1,0,false));start();
        CompoundTag first=plan();expect(first,3900,3900,2925,true,"50 percent quadratic period");
        CompoundTag unchanged=gun.getTag().copy();advance(100);
        assert gun.getTag().equals(unchanged):"Active countdown may not dirty live NBT";
        inventoryNext();fluid(gun,509);ModuleClock.serverTick(player.server);
        CompoundTag later=plan();expect(later,3900,3799,2824,true,"Same integer bucket keeps deadlines");
        sameDraw(first,later);assert random.calls==2;
        unchanged=gun.getTag().copy();for(int i=0;i<20;i++)plan();
        assert gun.getTag().equals(unchanged):"Repeated dynamic autosave may not dirty live NBT";
    }
    private void setterAfterInventory()throws Exception {
        ItemStack gun=fresh(1000,new ModuleOptions(.1,.4,1,1,0,false));
        PortalGunData.setEnergy(gun,7,PortalGunTier.RICK);start();advance(119);
        // Start=0; at elapsed 120, progress=1/4. New period=210, R=3/4.
        inventoryNext();fluid(gun,500);ModuleClock.serverTick(player.server);
        // No save before the deadline: save's own resource refresh must not hide a missed setter hook.
        advance(104);assert PortalGunData.fluid(gun)==500:"Changed deadline must not fire one tick early";
        advance(1);assert PortalGunData.fluid(gun)==501:"Post-inventory setter must affect this END's deadline";
        CompoundTag after=plan();expect(after,210,53,0,false,"Rescaled one-shot refill enters quiet phase");
        assert random.calls==2&&PortalGunData.energy(gun)==7;
        ModuleClock.serverTick(player.server);assert PortalGunData.fluid(gun)==501&&random.calls==2;
    }
    private void capacityReload()throws Exception {
        ItemStack gun=fresh(500,new ModuleOptions(.1,.4,1,1,0,false));start();advance(70);
        // 50%->25% with unchanged fluid; 210 ticks->143 ticks, progress stays 1/3.
        capacity.set(2000);ModuleClock.serverTick(player.server);
        advance(59);assert PortalGunData.fluid(gun)==500;
        advance(1);assert PortalGunData.fluid(gun)==501:"Capacity reload must advance the real refill deadline";
        expect(plan(),143,36,0,false,"Reload rescales remaining full cycle");assert random.calls==2;
        capacity.set(0);ModuleClock.serverTick(player.server);
        assert plan().getLong(RefillSchedule.PERIOD)==480:"Invalid native capacity uses maximum interval without division";
    }
    private void sameTickSaveAndTransfer()throws Exception {
        ItemStack gun=fresh(1000,new ModuleOptions(.1,.4,1,1,0,false));start();advance(119);
        CompoundTag original=plan();inventoryNext();fluid(gun,500);
        CompoundTag live=gun.getTag().copy();CompoundTag save=plan();
        expect(save,210,158,105,true,"Save before END observes latest native fluid");sameDraw(original,save);
        assert gun.getTag().equals(live):"Resource reconciliation at autosave cannot mutate live NBT";
        fluid(gun,0);ItemStack removed=player.inventory.removeItemNoUpdate(0);
        expect(ModuleStore.data(removed),120,90,60,true,"Transfer in same tick includes latest rescale");
        ModuleClock.serverTick(player.server);advance(500);
        player.inventory.setItem(0,removed);advance(1);
        expect(plan(),120,90,60,true,"Offline time is excluded on native return");assert random.calls==2;
        advance(59);assert PortalGunData.fluid(removed)==0;
        advance(1);assert PortalGunData.fluid(removed)==1&&random.calls==2;
    }
    private void virtualFuel()throws Exception {
        ItemStack gun=fresh(1000,new ModuleOptions(.1,.4,1,1,0,false));start();advance(119);
        var account=PortalFluidBilling.begin(gun);CompoundTag original=gun.getTag().copy();
        inventoryNext();assert PortalFluidBilling.pay(gun,500);ModuleClock.serverTick(player.server);
        assert PortalGunData.fluid(gun)==500&&gun.getTag().equals(original):"Virtual base changes without stale NBT writes";
        CompoundTag tag=plan();expect(tag,210,158,105,true,"Dynamic period uses native virtual getter");
        assert PortalGunData.fluid(saved())==500&&PortalFluidBilling.account(gun)==account;
        advance(105);assert PortalGunData.fluid(gun)==501&&gun.getTag().equals(original):"Refill shares the real account";
        assert !plan().getBoolean(RefillSchedule.PENDING)&&random.calls==2;
        PortalFluidBilling.finish(gun);assert PortalGunData.fluid(gun)==501;
    }
    private void quietPhase()throws Exception {
        ItemStack gun=fresh(0,new ModuleOptions(.1,.4,1000,1000,0,false));start();advance(90);
        assert PortalGunData.fluid(gun)==1000;
        CompoundTag quiet=plan();expect(quiet,480,120,0,false,"Refill itself lengthens remaining quiet phase");
        advance(30);fluid(gun,500);ModuleClock.serverTick(player.server);
        CompoundTag changed=plan();expect(changed,210,40,0,false,"Consumption shortens quiet phase without rearming");
        sameDraw(quiet,changed);advance(39);
        assert PortalGunData.fluid(gun)==500&&random.calls==2:"Quiet phase cannot refill a second time";
        advance(1);expect(plan(),210,210,157,true,"Only cycle end draws the next attempt");assert random.calls==4;
    }
    private void fixedDynamicRoundTrip()throws Exception {
        ItemStack gun=fresh(500,new ModuleOptions(1.0,10.0,1,1,0,false));start();advance(1300);
        CompoundTag original=plan();expect(original,3900,2600,1625,true,"Initial dynamic progress");
        options(new ModuleOptions(2,1,1,0,false));ModuleClock.serverTick(player.server);
        CompoundTag fixed=plan();expect(fixed,2400,1600,1000,true,"Entering fixed mode retains 1/3 progress");sameDraw(original,fixed);
        advance(100);fluid(gun,0);ModuleClock.serverTick(player.server);
        expect(plan(),2400,1500,900,true,"Fixed mode ignores fluid notifications");
        options(new ModuleOptions(1.0,10.0,1,1,0,false));ModuleClock.serverTick(player.server);
        CompoundTag dynamic=plan();expect(dynamic,1200,750,450,true,"Leaving fixed mode reads current base fluid");sameDraw(original,dynamic);
        assert random.calls==2:"Mode changes never reroll the scheduled position or amount";
        advance(449);assert PortalGunData.fluid(gun)==0;
        advance(1);assert PortalGunData.fluid(gun)==1&&random.calls==2;
    }
    private void cycleBoundary()throws Exception {
        ItemStack gun=fresh(0,new ModuleOptions(.1,.4,1000,1000,0,false));random.last=true;start();
        expect(plan(),120,120,120,true,"Random position includes the end of the complete cycle");
        advance(119);assert PortalGunData.fluid(gun)==0;advance(1);
        assert PortalGunData.fluid(gun)==1000&&random.calls==4:"Boundary refills once and draws exactly one next plan";
        expect(plan(),480,480,480,true,"Next cycle uses the post-refill capacity percentage");
        ModuleClock.serverTick(player.server);assert random.calls==4;
        advance(480);assert PortalGunData.fluid(gun)==1000&&random.calls==6:"A full gun still performs only one bounded attempt per cycle";
    }
    private void handleLifecycle()throws Exception {
        ItemStack gun=fresh(1000,new ModuleOptions(1,0,0,0,false));start();
        ModuleClockAccess access=(ModuleClockAccess)(Object)gun;
        ModuleClock.Handle original=access.rtaddon$refillClock();
        assert original!=null&&((ModuleClockAccess)(Object)gun.copy()).rtaddon$refillClock()==null:"NBT copies cannot inherit active identity";
        ItemStack removed=player.inventory.removeItemNoUpdate(0);
        assert access.rtaddon$refillClock()==null&&!original.active:"Native transfer detaches handle";
        player.inventory.setItem(0,removed);advance(1);
        assert access.rtaddon$refillClock()!=null&&access.rtaddon$refillClock()!=original;
        original=access.rtaddon$refillClock();ModuleClock.clear();start();
        assert access.rtaddon$refillClock()!=original:"Previous server generation cannot revive a queued handle";
        ModuleClock.Handle collected=access.rtaddon$refillClock();
        collected.clear();collected.enqueue();ModuleClock.serverTick(player.server);
        assert !collected.active:"Collected weak references release queue entries without retaining guns";
        advance(1);assert access.rtaddon$refillClock()!=collected:"Collected identities cannot be reused";
    }
    private void moduleCount(ItemStack gun,int count) {
        var contents=NonNullList.withSize(ModuleStore.SLOT_COUNT,ItemStack.EMPTY);
        for(int slot=0;slot<count;slot++)contents.set(slot,new ItemStack(module));
        ModuleStore.writeContents(gun,contents);
    }
    private void stackedSpeeds()throws Exception {
        for(int count=1;count<=ModuleStore.SLOT_COUNT;count++) {
            ItemStack gun=fresh(0,new ModuleOptions(1,1,1,0,false));moduleCount(gun,count);start();
            CompoundTag initial=plan();expect(initial,1200,1200,900,true,"Stacked cycle keeps base period and random point");
            CompoundTag live=gun.getTag().copy();advance(20);
            expect(plan(),1200,1200-20L*count,900-20L*count,true,"20 ticks consume 20 times installed count");
            assert gun.getTag().equals(live)&&random.calls==2:"Stacked countdown/autosave never write live NBT or draw extra random values";
            int due=(900+count-1)/count;
            advance(due-21);assert PortalGunData.fluid(gun)==0:"No stacked refill before accelerated deadline";
            advance(1);assert PortalGunData.fluid(gun)==1&&random.calls==2:"Exactly one unmultiplied amount at accelerated deadline";
            assert !plan().getBoolean(RefillSchedule.PENDING):"Stacked refill enters existing quiet phase";
            ModuleClock.serverTick(player.server);assert PortalGunData.fluid(gun)==1&&random.calls==2;
        }
    }
    private void stackedChangesAndTransfer()throws Exception {
        ItemStack gun=fresh(0,new ModuleOptions(1,1,1,0,false));start();advance(100);CompoundTag draw=plan();
        inventoryNext();moduleCount(gun,2);ModuleClock.serverTick(player.server);
        expect(plan(),1200,1099,799,true,"Adding second settles elapsed tick at old single speed");sameDraw(draw,plan());
        advance(399);assert PortalGunData.fluid(gun)==0&&random.calls==2;
        advance(1);assert PortalGunData.fluid(gun)==1&&random.calls==2;
        inventoryNext();moduleCount(gun,3);ModuleClock.serverTick(player.server);
        expect(plan(),1200,297,0,false,"Quiet addition preserves used attempt and old-rate progress");
        advance(98);assert random.calls==2&&PortalGunData.fluid(gun)==1;
        advance(1);assert random.calls==4:"Stacked quiet ends once and draws only one new pair";
        advance(20);inventoryNext();moduleCount(gun,1);ModuleClock.serverTick(player.server);
        expect(plan(),1200,1137,837,true,"Removing modules preserves elapsed progress at old triple speed");
        assert random.calls==4;
        inventoryNext();moduleCount(gun,2);
        CompoundTag before=gun.getTag().copy(),saved=plan();
        expect(saved,1200,1136,836,true,"Same-tick save observes new rate without adding elapsed time");
        assert gun.getTag().equals(before):"Stacked autosave cannot write live countdown NBT";
        ItemStack removed=player.inventory.removeItemNoUpdate(0);
        expect(ModuleStore.data(removed),1200,1136,836,true,"Native transfer snapshots base countdown units");
        advance(500);player.inventory.setItem(0,removed);advance(1);
        expect(plan(),1200,1136,836,true,"Stacked return excludes offline time without redraw");
        advance(417);assert PortalGunData.fluid(removed)==1;
        advance(1);assert PortalGunData.fluid(removed)==2&&random.calls==4:"Restored stacked plan refills at preserved accelerated deadline";
        moduleCount(removed,0);assert !ModuleStore.data(removed).contains(RefillSchedule.REMAINING);
        advance(2000);assert PortalGunData.fluid(removed)==2&&random.calls==4:"Final module removal cancels only remaining schedule";
    }
}
