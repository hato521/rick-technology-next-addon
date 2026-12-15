package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.config.UniverseOptions;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import java.util.List;

/** Real vanilla Items serialization/reduction; Mixin/native GUI and hopper wiring is exercised
 * separately by MixinTransformTest and the dedicated Forge provenance probe. */
public final class ContainerProvenanceTest {
    private static final UniverseOptions ECONOMY=new UniverseOptions(16,2,32768,4096,20,2,30,.5,.50,.10,.002,java.util.Set.of(),.005,.025,.10,.20,cn.zzydd.ricktechnology.addon.config.MirrorCaptureOptions.DEFAULTS);

    private static final class OriginChest extends ChestBlockEntity implements ContainerProvenanceAccess {
        private byte origin;
        OriginChest(){super(BlockPos.ZERO,Blocks.CHEST.defaultBlockState());}
        public byte rtaddon$containerOrigin(){return origin;}
        public void rtaddon$containerOrigin(byte value){origin=value;}
        @Override public void load(CompoundTag data){super.load(data);origin=data.getByte(ContainerProvenance.KEY);}
        @Override protected void saveAdditional(CompoundTag data){super.saveAdditional(data);if(origin!=0)data.putByte(ContainerProvenance.KEY,origin);}
    }
    public static void main(String[] args){
        SharedConstants.tryDetectVersion();Bootstrap.bootStrap();
        assert !ContainerProvenance.base(ContainerProvenance.Origin.UNKNOWN,false);
        assert ContainerProvenance.base(ContainerProvenance.Origin.UNKNOWN,true):"Unknown legacy keeps chunk fallback";
        assert !ContainerProvenance.base(ContainerProvenance.Origin.NATURAL,true):"Known natural overrides dense/powered chunk";
        assert ContainerProvenance.base(ContainerProvenance.Origin.PLAYER,false):"One proven player container is a base";
        assert ContainerProvenance.decode((byte)99)==ContainerProvenance.Origin.UNKNOWN;
        OriginChest natural=new OriginChest();
        NaturalContainerLoot.fill(natural,container->container.setItem(0,new ItemStack(Items.DIAMOND,18)));
        assert ContainerProvenance.origin(natural)==ContainerProvenance.Origin.NATURAL:"Normal table filling records source outside parallel worlds too";
        natural.removeItem(0,1);
        assert ContainerProvenance.origin(natural)==ContainerProvenance.Origin.NATURAL:"Taking does not claim a natural container";
        ContainerProvenance.player(natural);ContainerProvenance.natural(natural);
        assert ContainerProvenance.origin(natural)==ContainerProvenance.Origin.PLAYER:"Later natural table calls cannot erase player evidence";
        var saved=natural.saveWithFullMetadata();var restored=new OriginChest();restored.load(saved);
        assert ContainerProvenance.origin(restored)==ContainerProvenance.Origin.PLAYER:"Source marker survives inventory NBT round trip";
        reduction(ContainerProvenance.Origin.PLAYER,false,2);
        reduction(ContainerProvenance.Origin.NATURAL,true,10);
        reduction(ContainerProvenance.Origin.UNKNOWN,false,10);
        reduction(ContainerProvenance.Origin.UNKNOWN,true,2);
        for(boolean fallback:new boolean[]{false,true}){
            reduction(ContainerProvenance.Origin.UNKNOWN,false,fallback,10,ContainerProvenance.Origin.NATURAL);
            reduction(ContainerProvenance.Origin.NATURAL,false,fallback,10,ContainerProvenance.Origin.NATURAL);
            reduction(ContainerProvenance.Origin.PLAYER,false,fallback,2,ContainerProvenance.Origin.PLAYER);
        }
        deposits();
        System.out.println("PASS container provenance: single player base 10%, natural 50% despite chunk base, generated UNKNOWN becomes NATURAL without overriding PLAYER, mirrored legacy fallback, persisted marker, table fill/taking preserved, in-place merge and identical/smaller hotbar deposits");
    }
    private static void reduction(ContainerProvenance.Origin origin,boolean fallback,int expected){
        reduction(origin,true,fallback,expected,origin);
    }
    private static void reduction(ContainerProvenance.Origin origin,boolean mirrored,boolean fallback,int expected,
            ContainerProvenance.Origin expectedOrigin){
        var chest=new OriginChest();chest.rtaddon$containerOrigin((byte)origin.ordinal());
        chest.setItem(0,new ItemStack(Items.DIAMOND,20));boolean absent=false,survived=false;
        boolean base=expectedOrigin==ContainerProvenance.Origin.PLAYER
            ||expectedOrigin==ContainerProvenance.Origin.UNKNOWN&&fallback;
        for(long salt=0;salt<100000&&!(absent&&survived);salt+=1009){
            var plan=MirrorInventories.plan(null,List.of(chest),mirrored,ECONOMY,fallback,salt);
            assert plan.changes().size()==1;
            CompoundTag data=plan.changes().get(0).data();var items=data.getList("Items",10);int count=0;
            for(int index=0;index<items.size();index++){
                ItemStack stack=ItemStack.of(items.getCompound(index));if(stack.is(Items.DIAMOND))count+=stack.getCount();
            }
            assert count==0||count==expected:"Each physical container chooses its own appearance and quantity rules";
            if(base)assert count==expected:"PLAYER and legacy-base fallback never roll whole contents away";
            assert ContainerProvenance.decode(data.getByte(ContainerProvenance.KEY))==expectedOrigin:"Planning retains known source and records generated natural source";
            assert chest.getItem(0).getCount()==20:"Source inventory remains unchanged";
            assert ContainerProvenance.origin(chest)==origin:"Planning does not mutate source provenance";
            absent|=count==0;survived|=count==expected;
        }
        assert survived&&(base?!absent:absent):"Presence outcomes follow resolved provenance for "+origin;
    }
    private static void deposits(){
        var original=new ItemStack(Items.ARROW,10);
        assert !ContainerProvenance.deposited(original,10,original):"Opening/read is not a deposit";
        original.shrink(2);assert !ContainerProvenance.deposited(original,10,original):"Partial take is not a deposit";
        assert !ContainerProvenance.deposited(original,10,ItemStack.EMPTY):"Full take is not a deposit";
        original.setCount(11);assert ContainerProvenance.deposited(original,10,original):"Native merge grows an existing object";
        original.setCount(10);original.getOrCreateTag().putInt("local-state",1);
        assert !ContainerProvenance.deposited(original,10,original):"NBT-only mutation on a resident stack is not item insertion";
        assert ContainerProvenance.deposited(original,10,original.copy()):"Identical hotbar replacement still puts a player stack in";
        assert ContainerProvenance.deposited(original,10,new ItemStack(Items.ARROW,2)):"Smaller replacement is also a deposit";
        assert ContainerProvenance.deposited(ItemStack.EMPTY,0,new ItemStack(Items.BREAD,1));
    }
}
