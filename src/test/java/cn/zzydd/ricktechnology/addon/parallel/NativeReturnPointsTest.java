package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/** Exact persisted recovery coordinates; no server or teleport stand-in. */
public final class NativeReturnPointsTest {
    public static void main(String[] args) {
        CompoundTag persistent=new CompoundTag();
        var first=new NativeReturnPoints.Point(new ResourceLocation("minecraft:overworld"),123.25,-27.75,-456.5,123.5F,-19.5F);
        NativeReturnPoints.departed(persistent,first);
        assert NativeReturnPoints.recovery(persistent).orElseThrow().equals(first):"First departure is the fallback without any true native logout";
        var later=new NativeReturnPoints.Point(new ResourceLocation("minecraft:overworld"),1,80,2,0,0);
        NativeReturnPoints.departed(persistent,later);
        assert NativeReturnPoints.recovery(persistent).orElseThrow().equals(first):"Later departures do not replace the first fallback";
        var logout=new NativeReturnPoints.Point(new ResourceLocation("minecraft:the_nether"),-19.75,126.125,803.5,7.5F,88.25F);
        NativeReturnPoints.loggedOut(persistent,logout);
        assert NativeReturnPoints.recovery(persistent).orElseThrow().equals(logout):"Latest real native logout takes precedence";
        var parallel=new NativeReturnPoints.Point(new ResourceLocation("rick_technology_addon:universe/00000000-0000-0000-0000-000000000001/overworld"),9,9,9,0,0);
        NativeReturnPoints.loggedOut(persistent,parallel);
        assert NativeReturnPoints.recovery(persistent).orElseThrow().equals(logout):"Parallel logout cannot replace the native location";
        CompoundTag playerSave=new CompoundTag();playerSave.put("ForgeData",persistent.copy());
        assert NativeReturnPoints.applyToPlayerData(playerSave):"Recovery can occur before vanilla resolves the login dimension";
        assert playerSave.getString("Dimension").equals("minecraft:the_nether");
        assert playerSave.getList("Pos",6).getDouble(1)==126.125:"No Y adjustment or block rounding";
        assert playerSave.getList("Rotation",5).getFloat(0)==7.5F;
        assert !NativeReturnPoints.applyToPlayerData(new CompoundTag()):"No invented saved location";
        var trip = new ExpeditionRecord(persistent);
        assert trip.confirm(new CompoundTag());
        assert NativeReturnPoints.origin(persistent).isEmpty() : "An older expedition cannot borrow recovery coordinates";
        var longTrip = new NativeReturnPoints.Point(first.dimension(),-23456789.01,71.9,12345678.9,0,0);
        NativeReturnPoints.expedition(persistent,longTrip,false);
        var origin = NativeReturnPoints.origin(persistent).orElseThrow();
        assert origin.pos().getX()==-23456790 && origin.pos().getY()==71 && origin.pos().getZ()==12345678;
        assert NativeReturnPoints.Origin.read(origin.save()).orElseThrow().equals(origin);
        assert NativeReturnPoints.recovery(persistent).orElseThrow().equals(logout);
        assert !trip.confirm(new CompoundTag());
        CompoundTag replacement=new CompoundTag();
        trip.copyTo(replacement);
        assert NativeReturnPoints.origin(replacement).orElseThrow().equals(origin);
        trip.complete();
        assert NativeReturnPoints.origin(persistent).isEmpty();
        assert trip.confirm(new CompoundTag());
        NativeReturnPoints.expedition(persistent,later,false);
        assert NativeReturnPoints.origin(persistent).orElseThrow().pos().getX()==1;
        var corrupt = origin.save();
        corrupt.putIntArray("XYZ", new int[]{4,5});
        assert NativeReturnPoints.Origin.read(corrupt).isEmpty();
        System.out.println("PASS expedition return: old record, signed long XYZ, clone, next trip and recovery isolation");
        System.out.println("PASS exact native recovery: logout precedence, first departure fallback, untouched XYZ and rotation");
    }
}
