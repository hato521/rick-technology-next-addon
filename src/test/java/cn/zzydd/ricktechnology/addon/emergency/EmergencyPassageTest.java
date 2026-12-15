package cn.zzydd.ricktechnology.addon.emergency;

import cn.zzydd.ricktechnology.addon.core.EmergencyHeatMeter;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradePortals;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import java.io.*;
import java.util.UUID;

/** Regression: one opened emergency pair is one heat use, regardless of direction/reloads. */
public final class EmergencyPassageTest {
    public static void run() throws IOException {
        UUID owner=UUID.randomUUID(),friend=UUID.randomUUID(),gun=UUID.randomUUID();
        CompoundTag a=portal(gun),b=portal(gun);
        assert EmergencyPassage.claim(owner,owner,true,a,b)==EmergencyPassage.Result.FIRST;
        assert EmergencyPassage.claim(owner,owner,true,a,b)==EmergencyPassage.Result.REPEATED
            : "same emergency portal owner crossing twice must add heat only once";
        assert EmergencyPassage.claim(owner,owner,true,b,a)==EmergencyPassage.Result.REPEATED
            : "returning through the opposite endpoint must share the receipt";

        // Encode and load endpoints separately in reverse order, as different dimensions do.
        CompoundTag loadedB=roundTrip(b),loadedA=roundTrip(a);
        assert EmergencyPassage.claim(owner,owner,true,loadedB,loadedA)==EmergencyPassage.Result.REPEATED;
        var meter=EmergencyHeatMeter.empty(0,12000,2).enter();
        for(int i=0;i<100;i++) {
            var result=EmergencyPassage.claim(owner,owner,true,i%2==0?loadedA:loadedB,i%2==0?loadedB:loadedA);
            if(result==EmergencyPassage.Result.FIRST)meter=meter.enter();
        }
        assert meter.layers()==1&&meter.opacity()==5000 : "100 round trips cannot overheat one opened pair";
        assert meter.at(6000).layers()==0;
        assert EmergencyPassage.claim(owner,owner,true,loadedB,loadedA)==EmergencyPassage.Result.REPEATED
            : "heat expiry must not rearm a still-open pair";
        assert EmergencyPassage.claim(owner,owner,true,portal(gun),portal(gun))==EmergencyPassage.Result.FIRST
            : "new pair with the same gun must count again";

        a=portal(gun);b=portal(gun);
        assert EmergencyPassage.claim(friend,owner,true,a,b)==EmergencyPassage.Result.INELIGIBLE;
        assert EmergencyPassage.claim(owner,owner,false,a,b)==EmergencyPassage.Result.INELIGIBLE;
        assert !a.contains(EmergencyPassage.USED)&&!b.contains(EmergencyPassage.USED);
        assert EmergencyPassage.claim(owner,owner,true,a,b)==EmergencyPassage.Result.FIRST
            : "allowed entities/other players and disabled aftermath do not consume the owner's first use";
        a=portal(gun);b=portal(gun);a.putBoolean("heatSupported",false);b.putBoolean("heatSupported",false);
        assert EmergencyPassage.claim(owner,owner,true,a,b)==EmergencyPassage.Result.INELIGIBLE : "blue gun excluded";
        a=portal(gun);b=portal(gun);a.putBoolean("emergency",false);b.putBoolean("emergency",false);
        assert EmergencyPassage.claim(owner,owner,true,a,b)==EmergencyPassage.Result.INELIGIBLE : "ordinary portal excluded";

        a=portal(gun);b=portal(gun);b.putBoolean(EmergencyPassage.USED,true);
        assert EmergencyPassage.claim(owner,owner,true,a,b)==EmergencyPassage.Result.REPAIRED;
        assert EmergencyPassage.claim(owner,owner,true,b,a)==EmergencyPassage.Result.REPEATED
            : "one saved used endpoint must prevent duplicate heat and repair its peer";
        a=portal(gun);b=portal(gun);a.putString(EmergencyPassage.USED,"broken");
        assert EmergencyPassage.claim(owner,owner,true,a,b)==EmergencyPassage.Result.REPAIRED
            : "invalid persisted receipt must fail closed instead of applying a duplicate penalty";
        assert EmergencyPassage.claim(owner,owner,true,portal(gun),portal(UUID.randomUUID()))==EmergencyPassage.Result.INVALID_PAIR;
        assert EmergencyPassage.claim(owner,owner,true,portal(gun),null)==EmergencyPassage.Result.INVALID_PAIR;
        a=portal(gun);b=portal(gun);
        assert EmergencyPassage.reportOnce(a,b,"testDiagnostic");
        assert !EmergencyPassage.reportOnce(b,a,"testDiagnostic");
        assert !EmergencyPassage.reportOnce(roundTrip(a),roundTrip(b),"testDiagnostic") : "diagnostics stay bounded across reload";
        System.out.println("PASS emergency passage: first-owner-only, bidirectional once per opened pair, 100 repeat crossings, separately saved reverse reload, disabled and blue/ordinary exclusions, heat expiry independent, new pair same gun, partial/malformed receipt repair");
    }
    private static CompoundTag portal(UUID gun) {
        CompoundTag tag=new CompoundTag();tag.putBoolean("emergency",true);tag.putBoolean("heatSupported",true);
        tag.putUUID(UpgradePortals.GUN,gun);return tag;
    }
    private static CompoundTag roundTrip(CompoundTag tag) throws IOException {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();NbtIo.writeCompressed(tag,bytes);
        return NbtIo.readCompressed(new ByteArrayInputStream(bytes.toByteArray()));
    }
}
