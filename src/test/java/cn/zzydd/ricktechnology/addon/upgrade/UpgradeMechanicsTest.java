package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling;
import cn.zzydd.mcmod.rick_technology.item.PortalFluidItem;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.ricktechnology.addon.config.ModuleOptions;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.config.AddonConfigFile;
import cn.zzydd.ricktechnology.addon.core.GunPriority;
import cn.zzydd.ricktechnology.addon.portal.PortalHooks;
import cn.zzydd.ricktechnology.addon.weapon.WeaponService;
import com.electronwill.nightconfig.core.CommentedConfig;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.SharedConstants;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.*;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.RandomSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import java.nio.file.*;
import java.util.*;

/** Real MC item/NBT/container operations and original gun data. No FML/world/network simulation. */
public final class UpgradeMechanicsTest {
    private static Item blueGun,greenGun,yellowGun,green,yellow,anti,phase,lethal,anchor;
    private static sun.misc.Unsafe unsafe;
    public static void main(String[] args)throws Exception {
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        ModuleOverload.registerBilling();
        var config=CommentedConfig.inMemory();ServerConfig.SPEC.correct(config);ServerConfig.SPEC.setConfig(config);
        var f=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");f.setAccessible(true);unsafe=(sun.misc.Unsafe)f.get(null);
        var registry=(MappedRegistry<Item>)BuiltInRegistries.ITEM;
        var frozen=MappedRegistry.class.getDeclaredField("frozen");frozen.setAccessible(true);
        var holders=MappedRegistry.class.getDeclaredField("unregisteredIntrusiveHolders");holders.setAccessible(true);
        frozen.setBoolean(registry,false);holders.set(registry,new IdentityHashMap<>());
        var bottle=new PortalFluidItem(PortalGunTier.RICK,new Item.Properties());
        try {
            register("rtaddon_test:green_bottle",bottle);
            blueGun=register("rtaddon_test:blue",new PortalGunItem(PortalGunTier.PROTOTYPE,new Item.Properties()));
            greenGun=register("rtaddon_test:green",new PortalGunItem(PortalGunTier.RICK,new Item.Properties()));
            yellowGun=register("rtaddon_test:yellow",new PortalGunItem(PortalGunTier.EVIL_MORTY,new Item.Properties()));
            green=register(UpgradeKind.GREEN_REAGENT.id(),new UpgradeItem(UpgradeKind.GREEN_REAGENT));
            yellow=register(UpgradeKind.YELLOW_REAGENT.id(),new UpgradeItem(UpgradeKind.YELLOW_REAGENT));
            phase=register(UpgradeKind.VOID.id(),new UpgradeItem(UpgradeKind.VOID));
            anti=register(UpgradeKind.ANTI_CRUSH.id(),new UpgradeItem(UpgradeKind.ANTI_CRUSH));
            lethal=register(UpgradeKind.LETHAL.id(),new UpgradeItem(UpgradeKind.LETHAL));
            anchor=register(UpgradeKind.INTERDIMENSIONAL_ANCHOR.id(),new UpgradeItem(UpgradeKind.INTERDIMENSIONAL_ANCHOR));
        } finally {registry.freeze();}
        workbenchBottles(bottle);
        cn.zzydd.ricktechnology.addon.phase.VoidMechanicsTest.verify();
        cn.zzydd.ricktechnology.addon.phase.VoidGeometryTest.verify();
        cn.zzydd.ricktechnology.addon.server.ManualTargetsTest.verify();
        OverloadEnchantmentTest.verify(greenGun,yellowGun,blueGun,green,yellow,anti,unsafe);anchorModule();phaseModule();lethalModule();lethalToggle();storage();clock();menu();weaponMenuToggle();charge();overload();configurableCharge();pingFeedback();feedbackAndRefund();
        String result="PASS upgrade mechanics: real per-gun NBT round-trip/removal/color isolation; native container pickup/shift-click/number-key locking/item conservation; predrawn deadline/quiet-phase/pause snapshots, endpoint deadlines, legacy/invalid plans, zero/equal/random ranges/capacity/config change; actual charge hooks keep FE and debit configured 1+extra (0/1/2/10000), ordinary debit unchanged, zero-extra fuel refund exclusion, emergency readiness/ranking, fire/resume config snapshots/exception cleanup; overload base-first refill/extra-first charge/native-write isolation/instant module-removal clear/capacity/shape; debug-only Y failure policy and native-only refund bounds; S1 green/yellow exact/insufficient/overload-only fuel feedback (extra 0/1/2), sync/async explicit-addon/native reasons, stale/offline/removed-module/callback exception cleanup";
        PortalWeaponCostTest.verify(greenGun,lethal,green);
        PortalWeaponCostTest.verify(yellowGun,lethal,yellow);
        Files.writeString(Path.of("build/test-upgrades.result.txt"),result+"\n");System.out.println(result);
    }
    private static Item register(String id,Item item){return Registry.register(BuiltInRegistries.ITEM,new ResourceLocation(id),item);}
    private static void anchorModule()throws Exception {
        for(Item type:List.of(greenGun,yellowGun)) {
            var stack=gun(type);
            assert !cn.zzydd.ricktechnology.addon.parallel.UniverseTravel.capable(stack):"A bare gun cannot address parallel universes";
            ModuleStore.writeContents(stack,contents(anchor));
            assert cn.zzydd.ricktechnology.addon.parallel.UniverseTravel.capable(stack):"One universal module serves both tiers";
            var restored=ItemStack.of(stack.save(new CompoundTag()));
            assert cn.zzydd.ricktechnology.addon.parallel.UniverseTravel.capable(restored):"Native save/load retains physical module authorization";
            ModuleStore.writeContents(stack,contents());
            assert !cn.zzydd.ricktechnology.addon.parallel.UniverseTravel.capable(stack)
                &&cn.zzydd.ricktechnology.addon.parallel.UniverseTravel.capable(restored):"Removal revokes only this gun";
            var player=(PlayerFixture)unsafe.allocateInstance(PlayerFixture.class);
            player.inventory=new Inventory(player);player.abilities=new Abilities();player.world=(Level)unsafe.allocateInstance(LevelFixture.class);
            player.inventory.setItem(0,stack);player.inventory.setItem(9,new ItemStack(anchor));
            var menu=new UpgradeMenu(null,7,player.inventory,0);player.containerMenu=menu;
            assert !menu.anchorInstalled():"A bare gun hides the parallel-universe entry";
            assert !menu.quickMoveStack(player,ModuleStore.SLOT_COUNT).isEmpty()&&player.inventory.getItem(9).isEmpty();
            assert menu.slots.get(0).getItem().getItem()==anchor&&!menu.slots.get(1).mayPlace(new ItemStack(anchor)):
                "Native menu installs one physical anchor and refuses duplicates";
            assert !menu.quickMoveStack(player,0).isEmpty();
            int total=0;for(var item:player.inventory.items)if(item.getItem()==anchor)total+=item.getCount();
            assert total==1&&menu.slots.get(0).getItem().isEmpty():"Native removal conserves the module";
            for(int gunSlot:new int[]{0,40}) {
                player.inventory.setItem(gunSlot,stack);
                var display=new UpgradeMenu(null,8,player.inventory,gunSlot);
                assert !display.anchorInstalled();
                player.inventory.setItem(gunSlot,ItemStack.of(gun(type,anchor).save(new CompoundTag())));
                assert display.anchorInstalled():"Main/offhand entry follows the synchronized physical gun copy";
                player.inventory.setItem(gunSlot,ItemStack.of(stack.save(new CompoundTag())));
                assert !display.anchorInstalled():"Removal hides the entry after the native inventory copy is replaced";
            }
        }
        assert !cn.zzydd.ricktechnology.addon.parallel.UniverseTravel.capable(gun(blueGun,anchor));
        var invalid=gun(greenGun,anchor);ModuleStore.data(invalid).getList("Items",Tag.TAG_COMPOUND).getCompound(0).putByte("Count",(byte)0);
        assert !cn.zzydd.ricktechnology.addon.parallel.UniverseTravel.capable(invalid):"An empty serialized module cannot grant access";
        var catalog=new cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog();
        for(var kind:cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog.Kind.values()) {
            var entry=catalog.create(UUID.randomUUID(),kind,123,cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog.Theme.PRISTINE,10);
            var greenStack=gun(greenGun,anchor);var yellowStack=gun(yellowGun,anchor);
            String denied=cn.zzydd.ricktechnology.addon.parallel.UniverseTravel.accessError(greenStack,entry.dimension(),catalog);
            assert Objects.equals(kind==cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog.Kind.DIFFERENT_SEED?"YELLOW_ONLY":null,denied):
                "Green access depends on the known universe kind, including saved history and dynamic targets";
            assert cn.zzydd.ricktechnology.addon.parallel.UniverseTravel.accessError(yellowStack,entry.dimension(),catalog)==null;
        }
        assert "YELLOW_ONLY".equals(cn.zzydd.ricktechnology.addon.parallel.UniverseTravel.accessError(
            gun(greenGun,anchor),cn.zzydd.ricktechnology.addon.parallel.UniverseTravel.discovery(true),catalog));
        assert cn.zzydd.ricktechnology.addon.parallel.UniverseTravel.accessError(gun(greenGun),Level.OVERWORLD.location(),catalog)==null:
            "Native return destinations do not require the module or a yellow gun";
        System.out.println("PASS interdimensional anchor: green/yellow universal fit, prototype exclusion, per-gun install/removal, native save/load, unique native menu shift-click and item conservation");
    }
    private static void lethalModule(){
        assert ModuleStore.lethal(gun(greenGun,lethal))&&ModuleStore.lethal(gun(yellowGun,lethal));
        assert !ModuleStore.lethal(gun(blueGun,lethal));
        var stack=gun(greenGun,lethal);assert ModuleStore.weaponMode(stack)==0;
        assert ModuleStore.targetingLocked(stack,gun(yellowGun));
        assert !ModuleStore.targetingLocked(gun(yellowGun),stack):"supported main hand owns the binding/list gesture";
        assert ModuleStore.targetingLocked(ItemStack.EMPTY,stack);
        ModuleStore.setWeaponMode(stack,2);
        var restored=ItemStack.of(stack.save(new CompoundTag()));
        assert ModuleStore.lethal(restored)&&ModuleStore.weaponMode(restored)==2;
        ModuleStore.writeContents(restored,contents());
        assert !ModuleStore.lethal(restored)&&ModuleStore.weaponMode(restored)==2;
        ModuleStore.writeContents(restored,contents(lethal));
        assert ModuleStore.lethal(restored)&&ModuleStore.weaponMode(restored)==2;
        assert ModuleStore.weaponMode(gun(greenGun,lethal))==0:"mode is per gun, not global or module";
        ModuleStore.writable(restored).putInt("weaponMode",99);assert ModuleStore.weaponMode(restored)==0;
        try{ModuleStore.setWeaponMode(restored,-1);throw new AssertionError("invalid mode accepted");}
        catch(IllegalArgumentException expected){}
        System.out.println("PASS lethal modules: matching colors, prototype exclusion, initial single, persistent per-gun mode after removal/reinstall and native ItemStack save/load, invalid mode guard");
    }
    private static ItemStack gun(Item type,Item... modules) {
        var gun=new ItemStack(type);
        ModuleStore.writeContents(gun,contents(modules));
        if(ModuleStore.lethal(gun))ModuleStore.setLethalEnabled(gun,true);
        return gun;
    }
    private static NonNullList<ItemStack> contents(Item... modules) {
        var list=NonNullList.withSize(ModuleStore.SLOT_COUNT,ItemStack.EMPTY);
        for(int i=0;i<modules.length;i++){
            var module=new ItemStack(modules[i]);
            if(OverloadEnchantment.module(module))OverloadEnchantmentTest.enchant(module,1);
            list.set(i,module);
        }return list;
    }
    private static void lethalToggle(){
        for(var pair:List.of(new Item[]{greenGun,lethal},new Item[]{yellowGun,lethal})){
            var fresh=new ItemStack(pair[0]);
            ModuleStore.writeContents(fresh,contents(pair[1]));
            assert ModuleStore.lethal(fresh)&&!ModuleStore.lethalActive(fresh):"First installation starts OFF";
            var stack=new ItemStack(pair[0]);
            net.minecraft.world.ContainerHelper.saveAllItems(ModuleStore.writable(stack),contents(pair[1]),true);
            assert ModuleStore.lethalActive(stack):"Legacy guns with an installed module and no setting stay ON";
            ModuleStore.writeContents(stack,contents());
            stack=ItemStack.of(stack.save(new CompoundTag()));
            ModuleStore.writeContents(stack,contents(pair[1]));
            assert ModuleStore.lethalActive(stack):"Removing while ON preserves ON through a save and reinstall";
            ModuleStore.setWeaponMode(stack,2);
            stack.getOrCreateTag().putLong(WeaponService.NEXT,731);
            stack.getOrCreateTag().putLong(WeaponService.BLAST_UNTIL,812);
            ModuleStore.setLethalEnabled(stack,false);
            assert ModuleStore.lethal(stack)&&!ModuleStore.lethalActive(stack);
            assert !WeaponService.locked(stack)&&!WeaponService.blocksPortal(stack):"OFF restores ordinary portal policy";
            assert !ModuleStore.targetingLocked(stack,ItemStack.EMPTY)&&!ModuleStore.targetingLocked(ItemStack.EMPTY,stack);
            assert ModuleStore.load(stack).get(0).getItem()==pair[1]:"OFF does not remove the real item";
            var restored=ItemStack.of(stack.save(new CompoundTag()));
            assert ModuleStore.lethal(restored)&&!ModuleStore.lethalActive(restored):"OFF survives native ItemStack save/load";
            assert ModuleStore.weaponMode(restored)==2;
            ModuleStore.writeContents(restored,contents(pair[1],anti));
            assert !ModuleStore.lethalActive(restored)&&ModuleStore.antiCrush(restored):"Other slot changes retain OFF";
            assert ModuleStore.lethalActive(gun(pair[0],pair[1])):"Another gun remains independently ON";
            ModuleStore.setLethalEnabled(restored,true);
            assert ModuleStore.lethalActive(restored)&&WeaponService.blocksPortal(restored);
            ModuleStore.setLethalEnabled(restored,false);
            ModuleStore.writeContents(restored,contents(anti));
            assert !ModuleStore.lethal(restored)&&!ModuleStore.lethalActive(restored);
            restored=ItemStack.of(restored.save(new CompoundTag()));
            ModuleStore.writeContents(restored,contents(pair[1],anti));
            assert ModuleStore.lethal(restored)&&!ModuleStore.lethalActive(restored):"Removing while OFF preserves OFF through a save and reinstall";
            assert ModuleStore.weaponMode(restored)==2&&restored.getTag().getLong(WeaponService.NEXT)==731
                &&restored.getTag().getLong(WeaponService.BLAST_UNTIL)==812:"Toggle/removal/reinstall preserve mode and both deadlines";
        }
        for(var invalid:List.of(gun(greenGun),gun(yellowGun,phase),gun(blueGun,lethal))){
            assert !ModuleStore.lethalActive(invalid);
            try{ModuleStore.setLethalEnabled(invalid,true);throw new AssertionError("Invalid module enabled");}
            catch(IllegalArgumentException expected){}
        }
        System.out.println("PASS weapon master switch: green/yellow first install OFF, legacy installed ON, ON/OFF retained through removal/save/reinstall, installed item retained, ordinary portal/targeting restored, unrelated-slot edits preserve OFF, prototype/missing-module rejection, mode and cooldown deadlines unchanged");
    }
    private static void phaseModule() {
        assert ModuleStore.voidPhase(gun(greenGun,phase))&&ModuleStore.voidPhase(gun(yellowGun,phase));
        assert !ModuleStore.voidPhase(gun(blueGun,phase))&&!ModuleStore.reagent(gun(greenGun,phase));
        ItemStack stack=gun(greenGun,green,phase);
        PortalGunData.setFluid(stack,5,PortalGunTier.RICK);PortalGunData.setEnergy(stack,99,PortalGunTier.RICK);
        ModuleStore.writable(stack).putInt("overloadFluid",3);
        cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling.begin(stack);
        try {
            assert cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling.pay(stack,4)
                && ModuleOverload.active(stack)==0 && PortalGunData.fluid(stack)==4 && PortalGunData.energy(stack)==99;
            assert !cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling.pay(stack,5) && PortalGunData.fluid(stack)==4;
        } finally {
            cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling.finish(stack);
        }
        assert ModuleOverload.refund(stack,100,new ModuleOptions(10,0,2,.2,true,7))==9;
        assert ModuleOverload.active(stack)==9&&PortalGunData.fluid(stack)==4;
        ModuleStore.writeContents(stack,contents(phase));assert ModuleOverload.active(stack)==0;
        assert ModuleOverload.refund(stack,1,ModuleOptions.DEFAULTS)==0;
    }
    private static void workbenchBottles(PortalFluidItem bottle) {
        var grid=new SimpleContainer(9);
        int capacity=bottle.capacity();
        for(int mask=0;mask<512;mask++) {
            long missing=0;
            for(int i=0;i<9;i++) {
                var stack=new ItemStack(bottle,i==4?8:1);
                if((mask & (1<<i))!=0) {
                    bottle.fillBottle(stack,capacity-i-1);
                    missing+=i+1;
                } else if(i!=8) bottle.initializeFull(stack); // 末格另验旧瓶只读满量
                grid.setItem(i,stack);
            }
            var issue=FullBottleRecipe.BottleIssue.inspect(grid,bottle);
            if(mask==0) assert issue==null && !grid.getItem(8).hasTag();
            else assert issue.equals(new FullBottleRecipe.BottleIssue(mask,0,missing));
        }
        var over=grid.getItem(4);
        over.getOrCreateTag().putInt("rick_technology:bottle_uses",capacity+50);
        var before=over.copy();
        assert FullBottleRecipe.BottleIssue.inspect(grid,bottle).equals(new FullBottleRecipe.BottleIssue(495,16,40));
        assert ItemStack.matches(before,over);
        grid.setItem(4,ItemStack.EMPTY);
        assert FullBottleRecipe.BottleIssue.inspect(grid,bottle)==null;
        grid.setItem(4,new ItemStack(Items.GLASS_BOTTLE));
        assert FullBottleRecipe.BottleIssue.inspect(grid,bottle)==null;
        System.out.println("PASS workbench bottles: 512 layouts, stack count, legacy full, excess, incomplete and wrong item");
    }

    private static void workbenchModules() {
        var gun=new ItemStack(greenGun);
        assert ModuleStore.occupiedSlots(gun)==0 && !gun.hasTag();
        var slots=contents();
        // Sparse last slot, disabled weapon, duplicate reagent, then every slot filled.
        var modules=List.of(lethal,green,green,anti,phase,anchor);
        for(int i=0;i<modules.size();i++) {
            int index=slots.size()-1-i;
            slots.set(index,new ItemStack(modules.get(i)));
            if(i==1)OverloadEnchantmentTest.enchant(slots.get(index),5);
            ModuleStore.writeContents(gun,slots);
            var before=gun.getTag().copy();
            assert ModuleStore.occupiedSlots(gun)==i+1 && !ModuleStore.lethalActive(gun);
            assert before.equals(gun.getTag()):"checking the recipe mutated the source gun";
            assert ModuleStore.occupiedSlots(ItemStack.of(gun.save(new CompoundTag())))==i+1;
        }
        assert ModuleStore.overloadLevel(gun)==5;
        ModuleStore.writeContents(gun,contents());
        assert gun.hasTag() && ModuleStore.occupiedSlots(gun)==0:"empty module settings must not prevent upgrading";
        System.out.println("PASS gun upgrade protection: 0..6 occupied slots, sparse disabled weapon, duplicate reagents, overload V, save/load and manual removal");
    }
    private static void storage() {
        workbenchModules();
        var first=gun(greenGun,green,anti);var second=gun(greenGun);var gold=gun(yellowGun,yellow);
        first.getOrCreateTag().putString("foreign","preserved");
        assert ModuleStore.flags(first)==5&&ModuleStore.flags(second)==0&&ModuleStore.flags(gold)==2;
        var restored=ItemStack.of(first.save(new CompoundTag()));assert ModuleStore.flags(restored)==5;
        ModuleStore.writeContents(first,contents());assert ModuleStore.flags(first)==0&&ModuleStore.flags(restored)==5;
        assert first.getTag().getString("foreign").equals("preserved")&&!ModuleStore.data(first).contains("refillRemainingTicks");
        assert !ModuleStore.reagent(gun(greenGun,yellow));assert !ModuleStore.reagent(gun(yellowGun,green));
        assert ModuleStore.antiCrush(gun(yellowGun,anti));
        for(var pair:List.of(new Item[]{greenGun,green},new Item[]{yellowGun,yellow})) {
            var installed=NonNullList.withSize(ModuleStore.SLOT_COUNT,ItemStack.EMPTY);
            for(int i=0;i<installed.size();i++)installed.set(i,new ItemStack(pair[1]));
            var stacked=new ItemStack(pair[0]);ModuleStore.writeContents(stacked,installed);
            assert ModuleStore.reagentCount(stacked)==ModuleStore.SLOT_COUNT;
            assert ModuleStore.reagentCount(ItemStack.of(stacked.save(new CompoundTag())))==ModuleStore.SLOT_COUNT;
            OverloadEnchantmentTest.enchant(installed.get(installed.size()-1),5);ModuleStore.writeContents(stacked,installed);
            assert ModuleStore.overloadLevel(stacked)==5&&ModuleOverload.capacity(stacked,ModuleOptions.DEFAULTS)==20:
                "All valid slots authorize their highest level; module count does not add capacity";
            OverloadEnchantmentTest.enchant(installed.get(0),2);ModuleStore.writeContents(stacked,installed);
            assert ModuleStore.overloadLevel(stacked)==5:"A weaker earlier module cannot hide a stronger later one";
            ModuleStore.writable(stacked).putInt(ModuleOverload.STOCK,19);
            installed.set(installed.size()-1,ItemStack.EMPTY);ModuleStore.writeContents(stacked,installed);
            assert ModuleStore.overloadLevel(stacked)==2&&ModuleOverload.stored(stacked)==19:
                "Removing strongest retains existing stock while a lower level still authorizes overload";
            installed.set(0,new ItemStack(pair[1]));ModuleStore.writeContents(stacked,installed);
            assert ModuleStore.overloadLevel(stacked)==0&&ModuleOverload.stored(stacked)==0:
                "Losing final enchanted authorization clears stock while ordinary modules remain";
            var malformedRows=ModuleStore.data(stacked).getList("Items",Tag.TAG_COMPOUND);
            malformedRows.getCompound(0).putByte("Count",(byte)64);
            int validCount=ModuleStore.reagentCount(stacked);
            malformedRows.add(malformedRows.getCompound(0).copy());
            assert ModuleStore.reagentCount(stacked)==validCount:"Item Count and duplicate serialized slots cannot multiply speed";
        }
        assert ModuleStore.reagentCount(gun(greenGun,yellow))==0&&ModuleStore.reagentCount(gun(yellowGun,green))==0;
        assert ModuleStore.reagentCount(gun(blueGun,green))==0;
        var malformed=gun(greenGun);var rows=new ListTag();
        var row=new ItemStack(green).save(new CompoundTag());row.putByte("Slot",(byte)99);rows.add(row);
        ModuleStore.writable(malformed).put("Items",rows);assert ModuleStore.flags(malformed)==0;
        assert ModuleStore.load(malformed).stream().allMatch(ItemStack::isEmpty);
    }
    private static final class PlannedRandom extends net.minecraft.world.level.levelgen.LegacyRandomSource {
        final int delay,amount;int calls;
        PlannedRandom(int delay,int amount){super(1);this.delay=delay;this.amount=amount;}
        @Override public int nextInt(int bound){return ((calls++&1)==0?delay-1:amount)%bound;}
    }
    private static void clock() {
        var options=new ModuleOptions(1,0,2,.2,false);var random=new PlannedRandom(620,1);
        var plan=RefillSchedule.start(100,options,random);
        assert random.calls==2&&plan.nextTick()==720&&plan.cycleEnd()==1300&&plan.amount()==1;
        // Deadline comparisons do not draw again or mutate a countdown.
        for(long tick=101;tick<720;tick++)assert plan.nextTick()>tick&&random.calls==2;
        var paused=new CompoundTag();plan.snapshot(paused,400);
        assert paused.getLong(RefillSchedule.REMAINING)==900&&paused.getLong(RefillSchedule.DELAY)==320;
        var restored=RefillSchedule.restore(paused,100000,options,random);
        assert random.calls==2&&restored.nextTick()==100320&&restored.amount()==1&&restored.cycleEnd()==100900;
        restored.refilled();restored.snapshot(paused,100400);
        assert !paused.getBoolean(RefillSchedule.PENDING)&&paused.getLong(RefillSchedule.REMAINING)==500;
        restored=RefillSchedule.restore(paused,200000,options,random);
        assert !restored.pending()&&restored.nextTick()==200500&&random.calls==2;
        // Pausing exactly at a pending deadline retains a zero-delay event, without losing/duplicating it.
        plan.snapshot(paused,720);restored=RefillSchedule.restore(paused,300000,options,random);
        assert restored.pending()&&restored.nextTick()==300000&&restored.amount()==1&&random.calls==2;
        // Every endpoint is legal; last-tick refill and cycle end coincide without creating a second refill.
        for(int delay:new int[]{1,620,1200}) {
            var edge=RefillSchedule.start(0,options,new PlannedRandom(delay,2));assert edge.nextTick()==delay;
            edge.refilled();assert edge.nextTick()==1200&&!edge.pending();
        }
        // No inter-cycle cooldown: last-tick and first-tick refills can be adjacent.
        var last=RefillSchedule.start(0,options,new PlannedRandom(1200,2));
        long lastRefill=last.nextTick();last.refilled();
        var first=RefillSchedule.start(last.cycleEnd(),options,new PlannedRandom(1,2));
        assert first.nextTick()==lastRefill+1&&last.amount()==2&&first.amount()==2;
        var stack=gun(greenGun,green);PortalGunData.setEnergy(stack,7,PortalGunTier.RICK);PortalGunData.setFluid(stack,0,PortalGunTier.RICK);
        assert ModuleOverload.refill(stack,2,options).added()==2&&PortalGunData.energy(stack)==7&&PortalGunData.fluid(stack)==2;
        PortalGunData.setFluid(stack,PortalGunTier.RICK.defaultFuelCapacity(),PortalGunTier.RICK);
        assert ModuleOverload.refill(stack,2,options).overload()==2&&PortalGunData.energy(stack)==7;
        var zero=new ModuleOptions(1,0,0,.2,false);
        for(int cycle=0;cycle<5;cycle++)assert RefillSchedule.start(cycle*1200L,zero,random).amount()==0;
        assert RefillSchedule.start(0,new ModuleOptions(1,7,7,.2,false),random).amount()==7;
        var choices=new HashSet<Integer>();var rng=RandomSource.create(1234);
        for(int i=0;i<100;i++){var p=RefillSchedule.start(0,options,rng);choices.add(p.amount());assert p.nextTick()>=1&&p.nextTick()<=1200;}
        assert choices.equals(Set.of(0,1,2));
        // Old per-second checkpoints retain cycle remainder; invalid pre-draw metadata is not trusted.
        var legacy=new CompoundTag();legacy.putLong(RefillSchedule.PERIOD,1200);legacy.putLong(RefillSchedule.REMAINING,100);
        var old=RefillSchedule.restore(legacy,0,options,new PlannedRandom(60,1));assert old.cycleEnd()==100&&old.nextTick()==60;
        old.snapshot(legacy,10);legacy.putInt(RefillSchedule.AMOUNT,-1);
        assert !RefillSchedule.validPlan(legacy,90);
        assert RefillSchedule.restore(legacy,0,options,new PlannedRandom(20,1)).amount()==1;
        var changed=RefillSchedule.restore(legacy,10,new ModuleOptions(2,0,2,.2,false),random);assert changed.cycleEnd()==2410;
        RefillSchedule.erase(legacy);assert legacy.isEmpty();ModuleClock.clear();
    }
    private static void overload()throws Exception {
        var options=ModuleOptions.DEFAULTS;
        for(var entry:List.of(Map.entry(greenGun,green),Map.entry(yellowGun,yellow))) {
            var stack=gun(entry.getKey(),entry.getValue());var tier=((PortalGunItem)stack.getItem()).tier();int cap=tier.defaultFuelCapacity();
            PortalGunData.setFluid(stack,cap-3,tier);PortalGunData.setEnergy(stack,17,tier);
            var fill=ModuleOverload.refill(stack,2,options);
            assert fill.base()==2&&fill.overload()==0&&PortalGunData.fluid(stack)==cap-1;
            fill=ModuleOverload.refill(stack,4,options);
            assert fill.base()==1&&fill.overload()==3&&ModuleOverload.stored(stack)==3&&PortalGunData.energy(stack)==17;
            assert ModuleOverload.displayExtra(PortalGunData.fluid(stack),ModuleOverload.active(stack),cap)==3;
            var restored=ItemStack.of(stack.save(new CompoundTag()));assert ModuleOverload.active(restored)==3;
            assert PortalFluidBilling.debitWhole(restored,1)!=null;
            assert PortalGunData.fluid(restored)==cap&&ModuleOverload.active(restored)==2:"spend extra first, base debit zero means fluid refund zero";
            assert PortalFluidBilling.debitWhole(restored,3)!=null;
            assert PortalGunData.fluid(restored)==cap-1&&ModuleOverload.active(restored)==0:"3-use cost crosses the reservoir boundary";
            assert ModuleOverload.refill(restored,1000000,options).added()==13;
            assert PortalGunData.fluid(restored)==cap&&ModuleOverload.stored(restored)==12;
            assert ModuleOverload.refill(restored,2,options).added()==0;
            // The actual native setter used by bottles/refunds cannot add to the separate extra stock.
            assert PortalFluidBilling.debitWhole(restored,1)!=null;
            int extra=ModuleOverload.stored(restored);PortalGunData.setFluid(restored,cap,tier);
            assert ModuleOverload.stored(restored)==extra;
            // Draining the last extra use must hand subsequent debits back to the native reservoir.
            for(int remaining=extra;remaining>0;remaining--) {
                assert PortalFluidBilling.debitWhole(restored,1)!=null;
                assert ModuleOverload.active(restored)==remaining-1&&PortalGunData.fluid(restored)==cap;
            }
            var ledger=new cn.zzydd.ricktechnology.addon.server.PortalLedger();
            var owner=UUID.randomUUID();var id=UUID.randomUUID();
            for(int used=1;used<=3;used++) {
                int before=PortalGunData.fluid(restored);
                assert PortalFluidBilling.debitWhole(restored,1)!=null;
                assert PortalGunData.fluid(restored)==cap-used&&ModuleOverload.active(restored)==0;
                var pair=UUID.randomUUID();ledger.charged(pair,owner,id,100,before-PortalGunData.fluid(restored));
                ledger.traversed(pair);assert !ledger.closed(pair)&&ledger.credits(owner).isEmpty():"used native charges cannot be refunded";
            }
            // An unused native shot is still refundable. Its apparent zero net cost is intentional.
            int before=PortalGunData.fluid(restored);
            assert PortalFluidBilling.debitWhole(restored,1)!=null;
            var unused=UUID.randomUUID();ledger.charged(unused,owner,id,100,before-PortalGunData.fluid(restored));
            assert ledger.closed(unused)&&!ledger.closed(unused);
            var credit=ledger.credits(owner).get(new cn.zzydd.ricktechnology.addon.server.PortalLedger.Wallet(owner,id));
            assert credit.fluid()==1;
            PortalGunData.setFluid(restored,PortalGunData.fluid(restored)+(int)credit.fluid(),tier);
            assert PortalGunData.fluid(restored)==before&&ModuleOverload.stored(restored)==0;
            PortalGunData.setFluid(restored,cap,tier);
            assert ModuleOverload.refill(restored,2,options).overload()==2;
            ModuleStore.writeContents(restored,contents(anti));
            assert ModuleOverload.stored(restored)==0&&ModuleOverload.active(restored)==0&&PortalGunData.fluid(restored)==cap;
            assert ModuleOverload.refill(restored,2,options).added()==0;
            ModuleStore.writeContents(restored,contents(entry.getValue()));assert ModuleOverload.active(restored)==0;
        }
        assert ModuleOverload.refill(gun(greenGun,yellow),10,options).added()==0;
        assert ModuleOverload.refill(gun(yellowGun,green),10,options).added()==0;
        var blue=new ItemStack(blueGun);
        ModuleStore.writeContents(blue,contents(green));assert ModuleOverload.refill(blue,10,options).added()==0;
        // Config cap reduction stops new extra additions without truncating previously stored stock.
        var stack=gun(greenGun,green);var tier=PortalGunTier.RICK;PortalGunData.setFluid(stack,tier.defaultFuelCapacity(),tier);
        ModuleOverload.refill(stack,10000,new ModuleOptions(20,0,2,.2,true,10000));assert ModuleOverload.stored(stack)==10000;
        assert ModuleOverload.refill(stack,1,new ModuleOptions(20,0,2,.2,true,1)).added()==0;
        assert ModuleOverload.stored(stack)==10000&&ModuleOverload.barPixels(10000,1,189)==189;
        for(int cap:new int[]{1,10,100,10000}) {
            int previous=0;
            for(int n=0;n<=cap;n++){int width=ModuleOverload.barPixels(n,cap,189);assert width>=previous&&width<=189;previous=width;}
            assert ModuleOverload.barPixels(0,cap,189)==0&&ModuleOverload.barPixels(cap,cap,189)==189;
        }
        assert ModuleOverload.displayExtra(100,0,100)==0&&ModuleOverload.displayExtra(100,1,100)==1;
        assert ModuleOverload.displayExtra(99,1,100)==0&&ModuleOverload.displayBase(99,1,100)==100;
        assert ModuleOverload.displayExtra(150,0,100)==0&&ModuleOverload.displayBase(150,0,100)==150:"native excess is not module stock";
        assert ModuleOverload.displayExtra(150,10,100)==10&&ModuleOverload.displayBase(150,10,100)==150;
        assert ModuleOverload.displayExtra(100,10,200)==0&&ModuleOverload.displayBase(100,10,200)==110;
        // Gate policy and actual production charge wrapper must agree when native capacity is tiny.
        stack=gun(greenGun,green);PortalGunData.setFluid(stack,1,tier);ModuleStore.writable(stack).putInt(ModuleOverload.STOCK,2);
        PortalGunData.setEnergy(stack,0,tier);assert UpgradePower.fuelCost(stack)==3&&ModuleOverload.available(stack)==3;
        var scope=new PortalHooks.Scope(null,stack,new CompoundTag());scope.fuelCost=3;
        var charged=stack;
        var receipt=PortalHooks.scoped(scope,()->ModuleOpeningAccount.INSTANCE.debit(charged));
        assert receipt.energy()==0 && receipt.fluid()==1 && receipt.additional().get(ModuleOpeningAccount.OVERLOAD)==2;
        assert PortalGunData.fluid(charged)==0&&ModuleOverload.stored(charged)==0;
    }
    private static void pingFeedback()throws Exception {
        var field=AddonConfig.class.getDeclaredField("current");field.setAccessible(true);
        Object previous=field.get(null);
        try {
            for(int extra:new int[]{0,1,2}) {
                publishOptions(new ModuleOptions(10,0,2,.2,true,10,extra));
                for(Item type:new Item[]{greenGun,yellowGun}) {
                    ItemStack stack=gun(type,type==greenGun?green:yellow);
                    cn.zzydd.ricktechnology.addon.server.PingFeedbackTest.verify(stack);
                }
            }
        } finally {field.set(null,previous);}
    }
    private static void publishOptions(ModuleOptions options)throws Exception {
        var field=AddonConfig.class.getDeclaredField("current");field.setAccessible(true);
        var d=AddonConfigFile.DEFAULTS;
        field.set(null,new AddonConfigFile.Settings(d.moreDebugInfo(),d.maxBindingsPerPlayer(),d.ySearchMaxAttempts(),d.ySearchMaxTicks(),
            d.ySafeBlocks(),d.emergencyChunkLoading(),d.pingTeleportSeconds(),d.pingBlockedBlocks(),d.emergencyOpenTicks(),d.emergencyFallMinHeight(),options));
    }
    /** Execute the registered module account, including cost capture before the native FE setter. */
    private static void configurableCharge()throws Exception {
        var field=AddonConfig.class.getDeclaredField("current");field.setAccessible(true);Object previous=field.get(null);
        var fake=(ServerPlayer)unsafe.allocateInstance(ServerPlayer.class); // No server: any erroneous refund path fails.
        try {
            for(var pair:List.of(Map.entry(greenGun,green),Map.entry(yellowGun,yellow)))for(int extra:new int[]{0,1,2,10000}) {
                var options=new ModuleOptions(10,0,2,.2,false,10000,extra);publishOptions(options);
                var stack=gun(pair.getKey(),pair.getValue());var tier=((PortalGunItem)stack.getItem()).tier();
                int required=1+extra,feCost=tier.defaultOpenEnergyCost(),realEnergy=feCost-1;
                PortalGunData.setEnergy(stack,realEnergy,tier);PortalGunData.setFluid(stack,0,tier);
                ModuleStore.writable(stack).putInt(ModuleOverload.STOCK,extra);
                assert UpgradePower.energyForGate(stack,realEnergy)==realEnergy:"one fluid short must fail";
                assert !new GunPriority(tier==PortalGunTier.EVIL_MORTY,realEnergy,extra,feCost,required).ready();
                PortalGunData.setFluid(stack,1,tier);
                assert UpgradePower.energyForGate(stack,realEnergy)==feCost&&UpgradePower.fuelCost(stack)==required;
                assert new GunPriority(tier==PortalGunTier.EVIL_MORTY,realEnergy,required,feCost,required).remainingShots()==1;
                var scope=new PortalHooks.Scope(fake,stack,new CompoundTag());scope.pair=UUID.randomUUID();
                UpgradePower.withCostPolicy(()->PortalHooks.scoped(scope,()->ModuleOpeningAccount.INSTANCE.debit(stack)));
                assert scope.fuelCost==required&&PortalGunData.energy(stack)==realEnergy;
                assert PortalGunData.fluid(stack)==0&&ModuleOverload.stored(stack)==0:"exact configurable debit across both reservoirs";
                assert PortalHooks.active()==null;
                // Normal FE-supported firing never pays the extra, even at the maximum setting.
                PortalGunData.setEnergy(stack,feCost*2,tier);PortalGunData.setFluid(stack,5,tier);
                assert UpgradePower.fuelCost(stack)==0;
                ModuleOpeningAccount.INSTANCE.debit(stack);
                assert PortalGunData.energy(stack)==feCost&&PortalGunData.fluid(stack)==4;
                ModuleStore.writeContents(stack,contents());PortalGunData.setEnergy(stack,0,tier);
                assert UpgradePower.energyForGate(stack,0)==0:"removal disables fuel power for every configured cost";
            }
            publishOptions(new ModuleOptions(10,0,2,.2,false,10,0));
            var stack=gun(greenGun,green);PortalGunData.setEnergy(stack,0,PortalGunTier.RICK);PortalGunData.setFluid(stack,1,PortalGunTier.RICK);
            var scope=new PortalHooks.Scope(fake,stack,new CompoundTag());scope.pair=UUID.randomUUID();
            UpgradePower.withCostPolicy(()->{
                assert UpgradePower.fuelCost(stack)==1;
                try {publishOptions(ModuleOptions.DEFAULTS);}catch(Exception error){throw new AssertionError(error);}
                UpgradePower.withCostPolicy(()->assertCost(1));
                PortalHooks.scoped(scope,()->ModuleOpeningAccount.INSTANCE.debit(stack));
                assert scope.fuelCost==1&&PortalGunData.fluid(stack)==0:"reload must not turn a gated one-fluid charge into three";
            });
            assertCost(3);
            // Schedule first, change config, then run the preserved native resume: snapshot is taken on execution.
            var resume=new cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.Scoped();
            resume.addScope(UpgradePower::enterCostPolicy);
            var failure=new IllegalStateException("expected-test-exception");
            Runnable[] scheduled={null};int[] calls={0};
            Runnable nativeResume=()->{calls[0]++;assertCost(1);
                try {publishOptions(ModuleOptions.DEFAULTS);}catch(Exception error){throw new AssertionError(error);}
                assertCost(1);throw failure;
            };
            scheduled[0]=()->resume.run(()->{nativeResume.run();return null;});
            publishOptions(new ModuleOptions(10,0,2,.2,false,10,0));
            try {scheduled[0].run();throw new AssertionError("exception must propagate");}
            catch(IllegalStateException error){assert error==failure;}
            assert calls[0]==1;assertCost(3);
            // Gun ranking includes the configured post-FE shots, without changing route/color precedence.
            for(int extra:new int[]{0,1,2,10000}) {
                int cost=extra+1;
                assert new GunPriority(true,200,2+2*cost,100,cost).remainingShots()==4;
                assert new GunPriority(true,0,cost,100,cost).compareTo(new GunPriority(false,500,5,100,0))>0;
                assert new GunPriority(true,0,cost-1,100,cost).compareTo(new GunPriority(false,500,5,100,0))<0;
            }
            assert UpgradePower.fuelCost(gun(greenGun,yellow))==0;
            assert UpgradePower.fuelCost(gun(yellowGun,green))==0;
            assert UpgradePower.fuelCost(gun(blueGun,green))==0;
        } finally {field.set(null,previous);}
    }
    private static void assertCost(int expected){assert UpgradePower.configuredFluidCost()==expected;}
    private static void feedbackAndRefund() {
        for(boolean debug:new boolean[]{false,true})for(boolean matched:new boolean[]{false,true})for(String reason:List.of("deadline","attempt_limit","coordinate_limit","chunk_not_ready")) {
            var key=cn.zzydd.ricktechnology.addon.server.HeightFeedback.key(debug,matched,reason);
            assert (key!=null)==(debug&&!matched);
            if(key!=null)assert key.equals("y_"+reason);
        }
        var onlyEnergy=cn.zzydd.ricktechnology.addon.core.RefundCapacity.fit(100,1,900,100,1000,100);
        assert onlyEnergy.energy()==100&&onlyEnergy.fluid()==0;
        var full=cn.zzydd.ricktechnology.addon.core.RefundCapacity.fit(100,1,1000,100,1000,100);
        assert full.energy()==0&&full.fluid()==0;
        var fluid=cn.zzydd.ricktechnology.addon.core.RefundCapacity.fit(100,1,1000,99,1000,100);
        assert fluid.energy()==0&&fluid.fluid()==1;
        var bounded=cn.zzydd.ricktechnology.addon.core.RefundCapacity.fit(Long.MAX_VALUE,Long.MAX_VALUE,999,99,1000,100);
        assert bounded.energy()==1&&bounded.fluid()==1;
        var ledger=new cn.zzydd.ricktechnology.addon.server.PortalLedger();var pair=UUID.randomUUID();var owner=UUID.randomUUID();var gun=UUID.randomUUID();
        ledger.charged(pair,owner,gun,100,0);assert ledger.closed(pair)&&!ledger.closed(pair);
        var wallet=new cn.zzydd.ricktechnology.addon.server.PortalLedger.Wallet(owner,gun);
        ledger.paid(wallet,100,0);assert ledger.credits(owner).isEmpty();
    }
    public static final class PlayerFixture extends Player {
        Inventory inventory;Abilities abilities;Level world;
        private PlayerFixture(){super(null,BlockPos.ZERO,0,null);}
        @Override public Inventory getInventory(){return inventory;}
        @Override public Abilities getAbilities(){return abilities;}
        @Override public Level level(){return world;}
        @Override public boolean isAlive(){return true;}
        @Override public boolean isSpectator(){return false;}
        @Override public boolean isCreative(){return false;}
    }
    public static final class LevelFixture extends ServerLevel {
        long time;
        private LevelFixture(){super(null,null,null,null,null,null,null,false,0,null,false,null);}
        @Override public net.minecraft.world.flag.FeatureFlagSet enabledFeatures(){return net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS;}
        @Override public long getGameTime(){return time;}
    }
    private static void menu()throws Exception {
        playerSlotLocks();
        stackedModuleMenu();
        var player=(PlayerFixture)unsafe.allocateInstance(PlayerFixture.class);
        player.inventory=new Inventory(player);player.abilities=new Abilities();player.world=(Level)unsafe.allocateInstance(LevelFixture.class);
        var inv=player.inventory;var stack=gun(greenGun);inv.setItem(0,stack);inv.setItem(9,new ItemStack(green));
        var menu=new UpgradeMenu(null,7,inv,0);player.containerMenu=menu;
        assert menu.slots.size()==ModuleStore.SLOT_COUNT+36&&menu.stillValid(player);
        assert menu.gun()==stack&&menu.hand()==net.minecraft.world.InteractionHand.MAIN_HAND;
        assert menu.slots.get(1).mayPlace(new ItemStack(lethal));
        assert !menu.slots.get(1).mayPlace(new ItemStack(yellow));
        assert !menu.quickMoveStack(player,ModuleStore.SLOT_COUNT).isEmpty();assert inv.getItem(9).isEmpty();
        assert menu.slots.get(0).getItem().getItem()==green;
        inv.setItem(10,new ItemStack(green));assert !menu.quickMoveStack(player,ModuleStore.SLOT_COUNT+1).isEmpty();
        assert menu.slots.get(1).getItem().getItem()==green;
        assert !menu.quickMoveStack(player,1).isEmpty():"Second endless module can be removed through native transaction";
        inv.setItem(11,new ItemStack(yellow));assert menu.quickMoveStack(player,ModuleStore.SLOT_COUNT+2).isEmpty();
        menu.clicked(0,0,ClickType.SWAP,player);assert inv.getItem(0)==stack&&menu.slots.get(0).getItem().getItem()==green;
        menu.clicked(ModuleStore.SLOT_COUNT+27,0,ClickType.PICKUP,player);assert menu.getCarried().isEmpty()&&inv.getItem(0)==stack;
        assert !menu.quickMoveStack(player,0).isEmpty();assert menu.slots.get(0).getItem().isEmpty();
        int count=0;for(int i=0;i<36;i++)if(inv.getItem(i).getItem()==green)count+=inv.getItem(i).getCount();assert count==2;
        menu.setCarried(new ItemStack(anti));menu.clicked(2,0,ClickType.PICKUP,player);
        assert menu.getCarried().isEmpty()&&menu.slots.get(2).getItem().getItem()==anti;
        menu.clicked(2,0,ClickType.PICKUP,player);assert menu.getCarried().getItem()==anti&&menu.slots.get(2).getItem().isEmpty();
        inv.setItem(0,gun(greenGun));assert !menu.stillValid(player);assert menu.quickMoveStack(player,ModuleStore.SLOT_COUNT+1).isEmpty();
        var offhand=gun(yellowGun,lethal);ModuleStore.setWeaponMode(offhand,2);inv.setItem(40,offhand);
        var offMenu=new UpgradeMenu(null,8,inv,40);
        assert offMenu.gun()==offhand&&offMenu.hand()==net.minecraft.world.InteractionHand.OFF_HAND;
        assert offMenu.lethalInstalled()&&offMenu.lethalActive()&&offMenu.weaponMode()==2;
        offMenu.setData(2,0);
        assert offMenu.lethalInstalled()&&!offMenu.lethalActive():"OFF DataSlot preserves installation and mode button";
        offMenu.setData(0,0);offMenu.setData(1,1);offMenu.setData(2,1);
        assert !offMenu.lethalInstalled()&&offMenu.weaponMode()==1:"native menu data updates offhand UI independently of stale ItemStack NBT";
        assert !offMenu.lethalActive():"A stale ON DataSlot cannot activate an absent module";
        assert ModuleStore.lethalActive(offhand)&&ModuleStore.weaponMode(offhand)==2:"presentation sync does not mutate the client gun";
    }
    private static void stackedModuleMenu()throws Exception {
        for(var pair:List.of(new Item[]{greenGun,green},new Item[]{yellowGun,yellow})) {
            var player=(PlayerFixture)unsafe.allocateInstance(PlayerFixture.class);
            player.inventory=new Inventory(player);player.abilities=new Abilities();player.world=(Level)unsafe.allocateInstance(LevelFixture.class);
            var inventory=player.inventory;var stack=gun(pair[0]);inventory.setItem(0,stack);
            var menu=new UpgradeMenu(null,7,inventory,0);player.containerMenu=menu;
            for(int slot=0;slot<ModuleStore.SLOT_COUNT;slot++) {
                inventory.setItem(9,new ItemStack(pair[1]));
                assert !menu.quickMoveStack(player,ModuleStore.SLOT_COUNT).isEmpty();
                assert inventory.getItem(9).isEmpty()&&menu.slots.get(slot).getItem().getItem()==pair[1];
                assert menu.slots.get(slot).getItem().getCount()==1&&menu.slots.get(slot).getMaxStackSize()==1;
            }
            inventory.setItem(9,new ItemStack(pair[1]));
            assert menu.quickMoveStack(player,ModuleStore.SLOT_COUNT).isEmpty()&&inventory.getItem(9).getCount()==1:
                "All upgrade slots may contain endless modules, and a full menu preserves the next item";
            for(int slot=0;slot<ModuleStore.SLOT_COUNT;slot++)assert !menu.quickMoveStack(player,slot).isEmpty();
            int count=0;for(var item:inventory.items)if(item.getItem()==pair[1])count+=item.getCount();
            assert count==ModuleStore.SLOT_COUNT+1:"Repeated native insertion/removal conserves every module";
            menu.setCarried(new ItemStack(anti));menu.clicked(0,0,ClickType.PICKUP,player);
            menu.setCarried(new ItemStack(anti));menu.clicked(1,0,ClickType.PICKUP,player);
            assert menu.slots.get(0).getItem().getItem()==anti&&menu.slots.get(1).getItem().isEmpty()&&menu.getCarried().getItem()==anti:
                "Other module kinds remain unique under pickup transactions";
        }
    }
    public static final class WeaponPlayerFixture extends ServerPlayer {
        Inventory inventory;Level world;boolean alive,closed;
        private WeaponPlayerFixture(){super(null,null,null);}
        @Override public boolean hasPermissions(int level){return false;}
        @Override public Inventory getInventory(){return inventory;}
        @Override public Level level(){return world;}
        @Override public boolean isAlive(){return alive;}
        @Override public boolean isSpectator(){return false;}
        @Override public UUID getUUID(){return new UUID(0,1453);}
        @Override public ItemStack getItemInHand(InteractionHand hand){return inventory.getItem(hand==InteractionHand.OFF_HAND?40:inventory.selected);}
        @Override public void closeContainer(){closed=true;}
    }
    public static final class WeaponConnectionFixture extends ServerGamePacketListenerImpl {
        List<Packet<?>> sent;
        private WeaponConnectionFixture(){super(null,null,null);}
        @Override public void send(Packet<?> packet){sent.add(packet);}
        @Override public void send(Packet<?> packet,net.minecraft.network.PacketSendListener listener){sent.add(packet);}
    }
    /** Real server menu policy and vanilla inventory packet payload; no socket/FML/game rendering. */
    private static void weaponMenuToggle()throws Exception {
        var world=(LevelFixture)unsafe.allocateInstance(LevelFixture.class);world.time=600;
        var server=(DedicatedServer)unsafe.allocateInstance(DedicatedServer.class);
        var levels=MinecraftServer.class.getDeclaredField("levels");levels.setAccessible(true);levels.set(server,Map.of(Level.OVERWORLD,world));
        var serverField=ServerPlayer.class.getDeclaredField("server");serverField.setAccessible(true);
        for(int gunSlot:new int[]{6,40}){
            var player=(WeaponPlayerFixture)unsafe.allocateInstance(WeaponPlayerFixture.class);
            player.inventory=new Inventory(player);player.inventory.selected=6;player.world=world;player.alive=true;serverField.set(player,server);
            var connection=(WeaponConnectionFixture)unsafe.allocateInstance(WeaponConnectionFixture.class);
            connection.sent=new ArrayList<>();player.connection=connection;
            var stack=gun(gunSlot==40?yellowGun:greenGun,lethal);
            ModuleStore.setWeaponMode(stack,1);stack.getOrCreateTag().putLong(WeaponService.NEXT,731);stack.getOrCreateTag().putLong(WeaponService.BLAST_UNTIL,812);
            player.inventory.setItem(gunSlot,stack);
            var menu=new UpgradeMenu(null,123+gunSlot,player.inventory,gunSlot);player.containerMenu=menu;
            assert !menu.clickMenuButton(player,99)&&ModuleStore.lethalActive(stack):"Unknown button is rejected";
            assert menu.clickMenuButton(player,UpgradeMenu.TOGGLE_WEAPON);
            assert menu.lethalInstalled()&&!menu.lethalActive()&&!ModuleStore.lethalActive(stack);
            assert !WeaponService.blocksPortal(stack)&&WeaponService.blocksPortalCooldown(player,stack):"OFF restores portal permission but never bypasses blast cooldown";
            assertInventoryPacket(connection,gunSlot,false,1);
            WeaponService.cycle(player,menu.containerId+1,menu.hand().ordinal());
            WeaponService.cycle(player,menu.containerId,1-menu.hand().ordinal());
            assert ModuleStore.weaponMode(stack)==1:"Wrong menu/hand cannot cycle";
            WeaponService.cycle(player,menu.containerId,menu.hand().ordinal());
            assert ModuleStore.weaponMode(stack)==2&&!ModuleStore.lethalActive(stack):"Mode remains selectable while OFF";
            assertInventoryPacket(connection,gunSlot,false,2);
            assert menu.clickMenuButton(player,UpgradeMenu.TOGGLE_WEAPON)&&ModuleStore.lethalActive(stack);
            assertInventoryPacket(connection,gunSlot,true,2);
            assert stack.getTag().getLong(WeaponService.NEXT)==731&&stack.getTag().getLong(WeaponService.BLAST_UNTIL)==812;
            int packets=connection.sent.size();
            player.containerMenu=null;assert !WeaponService.toggle(player,menu):"Inactive menu object is rejected";player.containerMenu=menu;
            player.alive=false;assert !menu.clickMenuButton(player,UpgradeMenu.TOGGLE_WEAPON);player.alive=true;
            var stranger=(WeaponPlayerFixture)unsafe.allocateInstance(WeaponPlayerFixture.class);
            assert !menu.clickMenuButton(stranger,UpgradeMenu.TOGGLE_WEAPON):"Foreign owner cannot mutate the gun";
            player.inventory.setItem(gunSlot,stack.copy());assert !menu.clickMenuButton(player,UpgradeMenu.TOGGLE_WEAPON):"Same-NBT replacement is not the original gun";
            player.inventory.setItem(gunSlot,stack);
            if(gunSlot!=40){
                player.inventory.selected=7;assert !menu.clickMenuButton(player,UpgradeMenu.TOGGLE_WEAPON)&&player.closed;
                player.inventory.selected=6;
            }
            assert connection.sent.size()==packets&&ModuleStore.lethalActive(stack):"Rejected requests do not write or synchronize state";
            ModuleStore.writeContents(stack,contents());
            assert !menu.clickMenuButton(player,UpgradeMenu.TOGGLE_WEAPON):"Missing module cannot be switched on";
            assert stack.getTag().getLong(WeaponService.NEXT)==731&&stack.getTag().getLong(WeaponService.BLAST_UNTIL)==812;
        }
        System.out.println("PASS weapon menu switch: native button and three DataSlots, exact owner/menu/hand/stack/alive/selected-slot validation, offhand/main-hand -2 packet payload, OFF-mode cycling, no missing-module enable, unchanged deadlines and active blast portal lock");
    }
    private static void assertInventoryPacket(WeaponConnectionFixture connection,int slot,boolean enabled,int mode){
        assert !connection.sent.isEmpty():"Held gun NBT must synchronize even when its slot is absent from the menu";
        var packet=connection.sent.get(connection.sent.size()-1);
        assert packet instanceof ClientboundContainerSetSlotPacket;
        var update=(ClientboundContainerSetSlotPacket)packet;
        assert update.getContainerId()==-2&&update.getSlot()==slot;
        assert ModuleStore.lethalActive(update.getItem())==enabled&&ModuleStore.weaponMode(update.getItem())==mode;
    }
    private static void playerSlotLocks()throws Exception {
        for(int gunSlot:new int[]{0,6,8,40}){
            var player=(PlayerFixture)unsafe.allocateInstance(PlayerFixture.class);
            player.inventory=new Inventory(player);player.abilities=new Abilities();player.world=(Level)unsafe.allocateInstance(LevelFixture.class);
            var locked=gun(greenGun,lethal);player.inventory.setItem(gunSlot,locked);
            var menu=new UpgradeMenu(null,90+gunSlot,player.inventory,gunSlot);player.containerMenu=menu;
            for(int menuSlot=ModuleStore.SLOT_COUNT;menuSlot<menu.slots.size();menuSlot++){
                var slot=menu.slots.get(menuSlot);boolean editable=slot.getContainerSlot()!=gunSlot;
                assert slot.mayPickup(player)==editable:"pickup must use inventory slot, gun="+gunSlot+", menu="+menuSlot;
                assert slot.mayPlace(new ItemStack(Items.STONE))==editable:"placement must use inventory slot, gun="+gunSlot+", menu="+menuSlot;
                if(!editable)assert menu.quickMoveStack(player,menuSlot).isEmpty():"shift-click cannot move the edited gun";
            }
            assert player.inventory.getItem(gunSlot)==locked;
        }
    }
    private static void charge()throws Exception {
        var stack=gun(greenGun,green);int cost=PortalGunTier.RICK.defaultOpenEnergyCost();
        PortalGunData.setEnergy(stack,Math.max(0,cost-1),PortalGunTier.RICK);PortalGunData.setFluid(stack,3,PortalGunTier.RICK);
        int realEnergy=PortalGunData.energy(stack);assert UpgradePower.energyForGate(stack,realEnergy)==cost;
        assert PortalGunData.energy(stack)==realEnergy;assert UpgradePower.fuelCost(stack)==3;
        var scope=new PortalHooks.Scope(null,stack,new CompoundTag());scope.fuelCost=3;scope.pair=UUID.randomUUID();
        var paid=PortalHooks.scoped(scope,()->ModuleOpeningAccount.INSTANCE.debit(stack));
        assert PortalGunData.energy(stack)==realEnergy&&PortalGunData.fluid(stack)==0;
        assert paid.energy()==0&&paid.fluid()==3&&paid.additional().isEmpty();
        // 代偿收据不能访问退款账本。这个测试玩家没有 server。
        var fake=(ServerPlayer)unsafe.allocateInstance(ServerPlayer.class);
        try (var ignored = PortalHooks.enter(scope)) {
            PortalHooks.chargedReceipt(fake,stack,paid.energy(),paid.fluid(),0,scope.refundOverload);
        }
        assert PortalHooks.active()==null;
        PortalGunData.setEnergy(stack,cost*2,PortalGunTier.RICK);PortalGunData.setFluid(stack,3,PortalGunTier.RICK);
        assert UpgradePower.fuelCost(stack)==0;
        ModuleOpeningAccount.INSTANCE.debit(stack);
        assert PortalGunData.energy(stack)==cost&&PortalGunData.fluid(stack)==2;
        ModuleStore.writeContents(stack,contents());PortalGunData.setEnergy(stack,0,PortalGunTier.RICK);
        assert UpgradePower.energyForGate(stack,0)==0;
        assert new GunPriority(true,0,3,cost,3).ready()&&!new GunPriority(true,0,2,cost,3).ready();
    }
}
