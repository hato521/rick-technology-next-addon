package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.mcmod.rick_technology.block.entity.GunCabinetEntity;
import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.api.CabinetFinds;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

/** 同源镜像首次发布前用独立数据替换目标库存。不能把序列化失败回退为原柜整份保留。 */
final class MirrorCabinets {
    private MirrorCabinets(){}
    static CompoundTag prepare(ServerLevel level,BlockEntity entity,UniverseCatalog.Entry universe){
        var data=entity.saveWithFullMetadata();
        data.remove(GunCabinetEntity.STORAGE);
        // 新宇宙没有原架位的归属。保留空柜，按宇宙 UUID 决定是否留下另一位自己的外壳。
        for(int i=0;i<2;i++){
            data.remove("Sample"+i);
            data.remove("From"+i);
            data.remove("Shell"+i);
        }
        if(universe==null || universe.kind()!=UniverseCatalog.Kind.MIRROR || level==null
                || !universe.dimension().equals(level.dimension().location()))return data;
        var id=universe.id();
        var shell=CabinetFinds.roll(CabinetFinds.Source.MIRROR,id.getMostSignificantBits()^Long.rotateLeft(id.getLeastSignificantBits(),7));
        if(shell.isEmpty() || !UniverseCatalog.get(level.getServer()).claimCabinet(id,entity.getBlockPos().asLong()))return data;
        var row=shell.save(new CompoundTag());
        row.putInt("Slot",0);
        var list=new ListTag();list.add(row);
        data.put(GunCabinetEntity.STORAGE,list);
        Diagnostics.debug("CABINET_MIRROR_FIND","universe",id,"pos",entity.getBlockPos());
        return data;
    }
}
