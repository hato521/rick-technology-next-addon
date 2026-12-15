package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.ricktechnology.addon.config.*;
import cn.zzydd.ricktechnology.addon.portal.PortalHooks;
import cn.zzydd.ricktechnology.addon.weapon.*;
import cn.zzydd.ricktechnology.addon.holiday.Holiday;
import cn.zzydd.ricktechnology.addon.holiday.Holidays;
import java.time.LocalDate;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.*;
import java.lang.reflect.*;

/** Real gun NBT and native setters through the shipped charge hooks; not an FML/server substitute. */
public final class PortalWeaponCostTest {
    private PortalWeaponCostTest(){}
    private static void holidaySelection(ItemStack gun){
        holidayCalendar();
        assert WeaponMode.step(0,-1,true)==4 && WeaponMode.step(4,1,true)==0;
        assert WeaponMode.step(0,-1,false)==3 && WeaponMode.step(3,1,false)==0;
        try{
            ModuleStore.setWeaponMode(gun,2);
            Holidays.receive(new Holidays.Window(Holiday.APRIL,123));
            ModuleStore.setWeaponMode(gun,4);
            ItemStack inChest=ItemStack.of(gun.save(new CompoundTag()));
            assert ModuleStore.weaponMode(inChest)==4;
            Holidays.receive(new Holidays.Window(Holiday.HALLOWEEN,125));
            assert ModuleStore.weaponMode(inChest)==2;
            assert Holidays.clientToken(Holiday.HALLOWEEN)==125 && Holidays.aprilToken()==0;
            Holidays.receive(new Holidays.Window(Holiday.CHRISTMAS,126));
            assert Holidays.clientToken(Holiday.HALLOWEEN)==0 && Holidays.clientToken(Holiday.CHRISTMAS)==126;
            Holidays.disconnected();
            assert Holidays.clientToken(Holiday.CHRISTMAS)==0;
            assert ModuleStore.weaponMode(inChest)==2;
            Holidays.receive(new Holidays.Window(Holiday.APRIL,124));
            assert ModuleStore.weaponMode(inChest)==2;
        }finally{Holidays.disconnected();}
    }
    private static void holidayCalendar(){
        var expected=new java.util.HashMap<LocalDate,Holiday>();
        for(String first:new String[]{"2027-02-06","2028-01-26","2029-02-13","2030-02-03","2031-01-23"})
            for(int n=0;n<7;n++)expected.put(LocalDate.parse(first).plusDays(n),Holiday.SPRING);
        for(int year=2025;year<=2032;year++){
            for(int n=0;n<2;n++)expected.put(LocalDate.of(year,4,1).plusDays(n),Holiday.APRIL);
            if(year>=2027)expected.put(LocalDate.of(year,11,11),Holiday.DOUBLE);
            if(year>=2027 && year<=2031)
                for(int n=0;n<3;n++)expected.put(LocalDate.of(year,10,30).plusDays(n),Holiday.HALLOWEEN);
            if(year>=2026 && year<=2031)
                for(int n=0;n<3;n++)expected.put(LocalDate.of(year,12,24).plusDays(n),Holiday.CHRISTMAS);
        }
        for(LocalDate day=LocalDate.of(2025,1,1);day.getYear()<=2032;day=day.plusDays(1))
            assert Holiday.on(day)==expected.getOrDefault(day,Holiday.NONE):day;
    }
    public static void verify(Item gunType,Item lethal,Item reagent)throws Exception{
        Field config=AddonConfig.class.getDeclaredField("current");config.setAccessible(true);
        Object previous=config.get(null);
        try{
            var old=gun(gunType,lethal,null);
            holidaySelection(old.copy());
            assert ModuleStore.weaponMode(old)==0;
            for(int id=0;id<4;id++){
                ModuleStore.setWeaponMode(old,id);
                assert ModuleStore.weaponMode(ItemStack.of(old.save(new CompoundTag())))==id;
                assert WeaponMode.fromId(id).nextId()==(id+1)%4;
            }
            ModuleStore.data(old).putInt("weaponMode",4);assert ModuleStore.weaponMode(old)==0;
            ModuleStore.setWeaponMode(old,3);assert !WeaponService.blocksPortal(old);
            ModuleStore.setLethalEnabled(old,false);assert !PortalWeaponService.mode(old);
            for(int extra:new int[]{0,1,2,7}){
                ModuleOptions base=AddonConfig.settings().modules();
                var policy=new ModuleOptions(base.refillMinIntervalMinutes(),base.refillMaxIntervalMinutes(),
                    base.refillMin(),base.refillMax(),base.ancientCityChancePercent(),base.refillToast(),
                    base.overloadCapacity(),extra,base.overloadCapacityPerLevel());
                config.set(null,replace(previous,"modules",policy));
                var stack=gun(gunType,lethal,reagent);ModuleStore.setWeaponMode(stack,3);
                var tier=((PortalGunItem)stack.getItem()).tier();int energy=tier.defaultOpenEnergyCost();
                PortalGunData.setEnergy(stack,energy*10,tier);PortalGunData.setFluid(stack,80,tier);
                assert UpgradePower.canPayForShot(stack)&&UpgradePower.fuelCost(stack)==0;
                charge(stack);
                assert PortalGunData.energy(stack)==energy*4&&PortalGunData.fluid(stack)==74:"Exactly six FE shots and six liquid (1+5)";
                int total=6*(1+extra);
                PortalGunData.setEnergy(stack,energy*5,tier);PortalGunData.setFluid(stack,total,tier);
                assert UpgradePower.fuelCost(stack)==total&&UpgradePower.canPayForShot(stack);
                charge(stack);
                assert PortalGunData.energy(stack)==energy*5&&PortalGunData.fluid(stack)==0:
                    "Whole-bill compensation multiplies six, never adds another six or debits partial FE";
                PortalGunData.setFluid(stack,total-1,tier);
                assert !UpgradePower.canPayForShot(stack)&&UpgradePower.energyForGate(stack,energy*5)==0;
                PortalGunData.setEnergy(stack,energy*6,tier);PortalGunData.setFluid(stack,5,tier);
                assert !UpgradePower.canPayForShot(stack)&&UpgradePower.fluidForGate(stack,5)==0;
                PortalGunData.setFluid(stack,6,tier);assert UpgradePower.canPayForShot(stack);
                ModuleStore.setWeaponMode(stack,2);PortalGunData.setEnergy(stack,energy,tier);PortalGunData.setFluid(stack,1,tier);
                assert UpgradePower.canPayForShot(stack):"Other modes' emergency portal pricing remains one native shot";
            }
            System.out.println("PASS portal weapon mode/cost: four IDs round-trip and wrap, legacy default; complete six-shot normal FE/fluid bill (1+5), 6x configured compensation (default 18), no partial/double charge, insufficient full-bill gates, ordinary one-shot policy retained");
        }finally{config.set(null,previous);}
    }
    private static ItemStack gun(Item type,Item lethal,Item reagent){
        var stack=new ItemStack(type);var modules=NonNullList.withSize(ModuleStore.SLOT_COUNT,ItemStack.EMPTY);
        modules.set(0,new ItemStack(lethal));if(reagent!=null)modules.set(1,new ItemStack(reagent));
        ModuleStore.writeContents(stack,modules);
        ModuleStore.setLethalEnabled(stack,true);
        return stack;
    }
    private static void charge(ItemStack stack)throws Exception{
        var tier=((PortalGunItem)stack.getItem()).tier();var meta=new CompoundTag();meta.putBoolean(PortalWeaponService.TRAP,true);
        var scope=new PortalHooks.Scope(null,stack,meta);scope.fuelCost=UpgradePower.fuelCost(stack);
        scope.refundOverload=true; // Even a permissive ordinary refund policy cannot cover a weapon bill.
        PortalHooks.scoped(scope,()->{
            assert !UpgradePower.chargingRefundEligible(stack);
            assert UpgradePower.chargingWithFluid(stack)==(scope.fuelCost>0);
            return ModuleOpeningAccount.INSTANCE.debit(stack);
        });
    }
    private static Object replace(Object record,String name,Object value)throws Exception{
        var fields=record.getClass().getRecordComponents();Class<?>[] types=new Class<?>[fields.length];Object[] args=new Object[fields.length];
        for(int i=0;i<fields.length;i++){
            types[i]=fields[i].getType();args[i]=fields[i].getName().equals(name)?value:fields[i].getAccessor().invoke(record);
        }
        return record.getClass().getConstructor(types).newInstance(args);
    }
}
