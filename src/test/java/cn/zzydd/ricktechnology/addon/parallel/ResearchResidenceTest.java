package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.api.HuntWorlds.Residence;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Rotation;

/** Exercise the actual structure in both the classes and packaged-resource test runs. */
final class ResearchResidenceTest {
    private ResearchResidenceTest() {}

    static void run() throws IOException {
        var template=blocks();
        var hatch=new BlockPos(13,8,38);
        var terminal=new BlockPos(15,2,45);
        assert named(template,hatch,"spruce_trapdoor");
        assert template.get(hatch).getCompound("Properties").getString("open").equals("false");
        for(int i=1;i<=7;i++) {
            assert named(template,hatch.below(i),"ladder");
            assert template.get(hatch.below(i)).getCompound("Properties").getString("facing")
                    .equals(template.get(hatch).getCompound("Properties").getString("facing"));
        }
        assert named(template,terminal,"air") && named(template,terminal.below(),"barrel");
        assert named(template,terminal.north(),"air") && named(template,terminal.north().below(),"air");
        assert named(template,terminal.north().below(2),"polished_deepslate");
        var origin=new BlockPos(-75,67,205);
        for(var rotation:Rotation.values()) {
            var house=new Residence(new UUID(1,2),1,origin,rotation,BlockPos.ZERO);
            assert ResearchResidence.position(house).equals(origin.offset(terminal.rotate(rotation)));
            assert ResearchResidence.hatch(house).equals(origin.offset(hatch.rotate(rotation)));
            assert ResearchResidence.position(house).relative(rotation.rotate(Direction.NORTH))
                    .equals(origin.offset(terminal.north().rotate(rotation)));
        }
        var rates=new HashMap<BlockPos,Integer>();
        template.forEach((where,state)->{
            if(!named(template,where,"barrel")&&!named(template,where,"chest"))return;
            int chance=ResidenceLoot.researchChance(where);
            if(chance>0) rates.put(where,chance);
        });
        assert rates.equals(Map.of(terminal.below(),45,new BlockPos(16,9,36),15,
                new BlockPos(13,1,45),25,new BlockPos(44,16,54),10)):rates;
        laboratory();
        System.out.println("PASS research residence: original LAB stairwell, clear terminal, all rotations, unique drawers and lab draw");
    }

    private static boolean named(Map<BlockPos,CompoundTag> template,BlockPos where,String block) {
        return template.containsKey(where) && template.get(where).getString("Name").equals("minecraft:"+block);
    }

    private static Map<BlockPos,CompoundTag> blocks() throws IOException {
        var blocks=new HashMap<BlockPos,CompoundTag>();
        try(var source=ResearchResidenceTest.class.getResourceAsStream("/data/rick_technology_addon/structures/smith_residence.nbt")) {
            if(source==null) throw new IOException("Missing smith_residence.nbt");
            CompoundTag root=NbtIo.readCompressed(source);
            var palette=root.getList("palette",Tag.TAG_COMPOUND);
            for(var tag:root.getList("blocks",Tag.TAG_COMPOUND)) {
                var piece=(CompoundTag)tag;
                var pos=piece.getList("pos",Tag.TAG_INT);
                blocks.put(new BlockPos(pos.getInt(0),pos.getInt(1),pos.getInt(2)),palette.getCompound(piece.getInt("state")));
            }
        }
        return blocks;
    }

    private static void laboratory() {
        var lab=ParallelRuinLootProfile.DERELICT_LABORATORY;
        int count=0;
        for(long seed=0;seed<10000;seed++) {
            boolean eraser=ParallelRuinLoot.researchEraser(lab,seed);
            if(eraser) count++;
            assert eraser==ParallelRuinLoot.researchEraser(lab,seed);
            for(var profile:ParallelRuinLootProfile.values())
                assert profile==lab || !ParallelRuinLoot.researchEraser(profile,seed);
        }
        assert count>=410&&count<=590:count;
        for(int seed=0;seed<64;seed++){
            var common=new ItemStack(Items.SADDLE);
            var special=new ItemStack(Items.BELL);
            var extra=new ItemStack(Items.LADDER);
            var stock=ParallelRuinLoot.contents(27,RandomSource.create(seed),false,lab,common,false,special,ItemStack.EMPTY);
            var withEraser=ParallelRuinLoot.contents(27,RandomSource.create(seed),false,lab,common,false,special,extra);
            assert withEraser.contains(common)&&withEraser.contains(special)&&withEraser.contains(extra);
            for(int i=0;i<27;i++) if(withEraser.get(i)!=extra)
                assert ItemStack.matches(stock.get(i),withEraser.get(i));
        }
    }
}
