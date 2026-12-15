package cn.zzydd.ricktechnology.addon.parallel.end;

import cn.zzydd.ricktechnology.addon.parallel.UniverseCatalog.Kind;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.VanillaPackResourcesBuilder;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraft.world.level.levelgen.feature.SpikeFeature;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.structures.EndCityPieces;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.storage.LevelStorageSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Real vanilla ship template + native piece serialization/rotation, no generated world or stub markers. */
public final class ParallelEndCityTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion(); Bootstrap.bootStrap();
        Path work = Path.of(args.length==0?"build/end-template-fixture":args[0]); Files.createDirectories(work);
        try (var access = LevelStorageSource.createDefault(work).createAccess("template-fixture");
             var resources = new MultiPackResourceManager(PackType.SERVER_DATA, List.of(
                 new VanillaPackResourcesBuilder().pushJarResources().exposeNamespace("minecraft").build()))) {
            var manager = new StructureTemplateManager(resources, access, DataFixers.getDataFixer(), BuiltInRegistries.BLOCK.asLookup());
            var context = new StructurePieceSerializationContext(resources, RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY), manager);
            check(manager.get(new ResourceLocation("minecraft", "end_city/ship")).isPresent(), "actual ship asset must exist");
            for (Rotation rotation : Rotation.values()) {
                var ship = new EndCityPieces.EndCityPiece(manager, "ship", new BlockPos(-1000, 80, 1000), rotation, true);
                CompoundTag start = new CompoundTag(); start.putString("id", "minecraft:end_city");
                ListTag children = new ListTag(); children.add(ship.createTag(context)); start.put("Children", children);
                List<ParallelEndCity.Marker> markers = new ArrayList<>();
                var box = ship.getBoundingBox();
                for (int x = (box.minX() >> 4) - 1; x <= (box.maxX() >> 4) + 1; x++)
                    for (int z = (box.minZ() >> 4) - 1; z <= (box.maxZ() >> 4) + 1; z++)
                        markers.addAll(ParallelEndCity.markers(manager, List.of(start), new ChunkPos(x, z)));
                List<ParallelEndCity.Marker> frames = markers.stream().filter(marker -> marker.type().equals("frame")).toList();
                check(frames.size() == 1, "one certified Elytra marker per actual ship " + rotation + ": " + markers);
                check(markers.stream().filter(marker -> marker.type().equals("sentry")).count() == 3, "three native ship sentries");
                var frameMarker = frames.get(0);
                check(frameMarker.facing() == rotation.rotate(net.minecraft.core.Direction.SOUTH), "native frame rotation");
                ListTag entities = new ListTag();
                CompoundTag frame = frame(frameMarker);
                entities.add(frame);
                check(ParallelEndCity.findFrame(entities, frameMarker) != null, "certified source elytra");
                var prepared = new ParallelEndService.Prepared(UUID.randomUUID(), Kind.MIRROR, 7, work, 3,
                    ParallelEndPlan.normalize(Kind.MIRROR, 7, EndDragonFight.Data.DEFAULT, false, false));
                ChunkPos chunk = new ChunkPos(frameMarker.position());
                CompoundTag built = ParallelEndCity.build(prepared, chunk, List.of(frameMarker), entities);
                var object = built.getList("Objects", Tag.TAG_COMPOUND).getCompound(0);
                check(!object.getUUID("LocalUUID").equals(frame.getUUID("UUID")), "new local frame identity");
                check(object.getCompound("Item").equals(frame.getCompound("Item")), "full elytra NBT unchanged");
                frame.putInt("TileX", frame.getInt("TileX") + 1);
                check(ParallelEndCity.findFrame(entities, frameMarker) == null, "player frame elsewhere excluded");
                frame.putInt("TileX", frame.getInt("TileX") - 1);
                frame.remove("Item");
                check(ParallelEndCity.findFrame(entities, frameMarker) == null, "taken elytra never restored");
                CompoundTag empty = ParallelEndCity.build(prepared, chunk, List.of(frameMarker), entities);
                check(empty.getBoolean("Empty") && empty.contains("Objects", Tag.TAG_LIST), "explicit no-entity completion");
                ParallelEndCity.validate(empty, prepared, chunk);
            }
        }
        var spike = new SpikeFeature.EndSpike(42, 0, 3, 90, false);
        CompoundTag crystal = new CompoundTag(); crystal.putString("id", "minecraft:end_crystal");
        ListTag position = new ListTag(); position.add(DoubleTag.valueOf(42.5)); position.add(DoubleTag.valueOf(91));
        position.add(DoubleTag.valueOf(.5)); crystal.put("Pos", position);
        check(ParallelEndArena.atPillarTop(crystal, spike), "only actual pillar top");
        position.set(1, DoubleTag.valueOf(65));
        check(!ParallelEndArena.atPillarTop(crystal, spike), "ritual crystal excluded");
        ListTag raw = new ListTag(); raw.add(crystal);
        CompoundTag minecart = new CompoundTag(); minecart.putString("id", "minecraft:chest_minecart"); raw.add(minecart);
        CompoundTag shulker = new CompoundTag(); shulker.putString("id", "minecraft:shulker"); raw.add(shulker);
        check(ParallelEndSource.filter(raw).size() == 1, "no generic mob or entity inventory copying");
        System.out.println("PASS PARALLEL_END_CITY_PASS");
    }
    private static CompoundTag frame(ParallelEndCity.Marker marker) {
        CompoundTag tag = new CompoundTag(); tag.putString("id", "minecraft:item_frame"); tag.putUUID("UUID", UUID.randomUUID());
        tag.putInt("TileX", marker.position().getX()); tag.putInt("TileY", marker.position().getY()); tag.putInt("TileZ", marker.position().getZ());
        tag.putByte("Facing", (byte)marker.facing().get3DDataValue());
        CompoundTag item = new CompoundTag(); item.putString("id", "minecraft:elytra"); item.putByte("Count", (byte)1);
        CompoundTag nbt = new CompoundTag(); nbt.putInt("Damage", 321); nbt.putString("mod-private-data", "must survive");
        item.put("tag", nbt); tag.put("Item", item);
        return tag;
    }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
