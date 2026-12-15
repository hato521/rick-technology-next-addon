package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.api.HuntWorlds;
import cn.zzydd.ricktechnology.addon.api.HuntRuinSources;
import cn.zzydd.ricktechnology.addon.api.HuntWorlds.Residence;
import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelRuinTerrain;
import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelThemeTerrain;
import com.mojang.authlib.GameProfile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;

/** Disposable flat-world server exercise of real addon discovery, native placement, and restart. */
public final class HuntWorldsRuntimeProbe {
    private static final ChunkPos CENTER = new ChunkPos(0, 0);
    private HuntWorldsRuntimeProbe() {}

    public static CompletableFuture<Void> run(MinecraftServer server) throws Exception {
        var runtime = UniverseRuntime.get(server);
        var player = new FakePlayer(server.overworld(), new GameProfile(UUID.randomUUID(), "HuntWorldProbe"));
        Path checkpoint = server.getWorldPath(LevelResource.ROOT).resolve("hunt-worlds-probe.dat");
        var existing = Files.isRegularFile(checkpoint) ? NbtIo.readCompressed(checkpoint.toFile()) : null;
        return runtime.storage().sample(server).thenComposeAsync(ignored -> existing == null
            ? initial(server, runtime, player, checkpoint) : restart(server, existing), server);
    }

    public static CompletableFuture<Void> materials(MinecraftServer server) {
        boolean branch=net.minecraftforge.fml.ModList.get().isLoaded("rick_prime_hunt");
        check((HuntRuinSources.installed()!=null)==branch, "sources only installed with hunt");
        for(String path:new String[]{"detuned_coil","phase_scale_plate","retired_relay","phase_instrument_panel"}){
            var registry=path.equals("detuned_coil")||path.equals("phase_scale_plate")?ForgeRegistries.ITEMS:ForgeRegistries.BLOCKS;
            check(!registry.containsKey(new ResourceLocation("rick_technology_addon",path)), "obsolete registry entry "+path);
            check(registry.containsKey(new ResourceLocation("rick_prime_hunt",path))==branch, "hunt registry entry "+path);
        }
        var runtime = UniverseRuntime.get(server);
        var player = new FakePlayer(server.overworld(), new GameProfile(UUID.randomUUID(), "HuntMaterialProbe"));
        if(branch)checkInstrumentRecipes(server,player);
        return runtime.storage().sample(server).thenComposeAsync(ignored -> materialWorld(server, runtime, player,
            UniverseCatalog.Theme.WAR, ParallelRuinTerrain.Kind.OUTPOST), server)
            .thenComposeAsync(ignored -> materialWorld(server, runtime, player, UniverseCatalog.Theme.DERELICT,
                ParallelRuinTerrain.Kind.LABORATORY, ParallelRuinTerrain.Kind.ARCHIVE), server)
            .thenRunAsync(() -> System.out.println("HUNT_MATERIALS_PASS branch="+branch+" outpost+laboratory+archive native starts, harvested drops and lab hit/miss"), server);
    }

    private static void checkInstrumentRecipes(MinecraftServer server,FakePlayer player){
        var coil=ForgeRegistries.ITEMS.getValue(new ResourceLocation("rick_prime_hunt","detuned_coil"));
        var plate=ForgeRegistries.ITEMS.getValue(new ResourceLocation("rick_prime_hunt","phase_scale_plate"));
        var control=ForgeRegistries.ITEMS.getValue(new ResourceLocation("rick_prime_hunt","decoy_controller"));
        checkInstrument(server,player,"trace_sampler",Items.COPPER_INGOT,Items.COPPER_INGOT,Items.REDSTONE,Items.COMPASS,coil);
        checkInstrument(server,player,"echo_comparator",Items.COMPARATOR,Items.AMETHYST_SHARD,Items.AMETHYST_SHARD,Items.GLASS,plate);
        checkInstrument(server,player,"probability_locker",Items.COPPER_INGOT,Items.COPPER_INGOT,Items.ECHO_SHARD,plate,control);
    }

    private static void checkInstrument(MinecraftServer server,FakePlayer player,String name,net.minecraft.world.item.Item... inputs){
        var id=new ResourceLocation("rick_prime_hunt",name);
        var grid=new net.minecraft.world.inventory.TransientCraftingContainer(player.inventoryMenu,3,3);
        for(int i=0;i<inputs.length;i++)grid.setItem(i,new ItemStack(inputs[i]));
        var recipe=server.getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING,grid,player.serverLevel()).orElseThrow();
        var crafted=recipe.assemble(grid,server.registryAccess());
        check(recipe.getId().equals(id)&&crafted.is(ForgeRegistries.ITEMS.getValue(id)), "craft using hunt-owned ingredients "+id);
        check(server.getAdvancements().getAdvancement(new ResourceLocation("rick_prime_hunt","recipes/"+name))!=null,"recipe unlock "+id);
    }

    private static CompletableFuture<Void> materialWorld(MinecraftServer server, UniverseRuntime runtime, FakePlayer player,
            UniverseCatalog.Theme theme, ParallelRuinTerrain.Kind... kinds) {
        var intent = new ResourceLocation("parallel_world_probe", "hunt_ruin/" + UUID.randomUUID());
        var row = runtime.create(player, intent, UniverseCatalog.Kind.SAME_SEED_FRESH, player.serverLevel().getSeed(), theme, 8, 8, false);
        return HuntWorlds.prepare(server, row.id(), CENTER).thenAcceptAsync(level -> {
            for (var kind : kinds) {
                testLoot(level, row.id(), theme, kind, false);
                if(kind==ParallelRuinTerrain.Kind.LABORATORY)testLoot(level, row.id(), theme, kind, true);
            }
            if(theme==UniverseCatalog.Theme.WAR && HuntRuinSources.installed()!=null)testMirror(level,row);
        }, server);
    }

    private static void testMirror(ServerLevel level, UniverseCatalog.Entry row) {
        var sites=HuntRuinSources.installed();
        var pos=new ChunkPos(87,87);
        var copy=new net.minecraft.world.level.chunk.LevelChunk(level,pos);
        var relay=pos.getBlockAt(7,120,7);
        var panel=relay.above();
        copy.setBlockState(relay,sites.relay().defaultBlockState(),false);
        copy.setBlockState(panel,sites.panel().defaultBlockState(),false);
        ParallelChunkRules.initialize(copy,row,UniverseRuntime.options(),true,new CompoundTag());
        check(copy.getBlockState(relay).is(Blocks.CUT_COPPER)&&copy.getBlockState(panel).is(Blocks.SMOOTH_STONE),
            "actual mirror initialization exhausts both source blocks");
    }

    private static void testLoot(ServerLevel level, UUID id, UniverseCatalog.Theme theme, ParallelRuinTerrain.Kind kind, boolean hit) {
        for (int ring = 0; ring <= 18; ring++) {
            for (int x = -ring; x <= ring; x++) for (int z = -ring; z <= ring; z++) {
                if (Math.max(Math.abs(x),Math.abs(z)) != ring) continue;
                var site = ParallelRuinTerrain.site(id, theme, x, z);
                if (site == null || site.kind() != kind) continue;
                if(kind==ParallelRuinTerrain.Kind.LABORATORY){
                    long seed=ParallelThemeTerrain.mix(site.seed()^0x535550504C59L);
                    if((new Random(seed^0x444554554E4544L).nextInt(4)==0)!=hit)continue;
                }
                var pos = new BlockPos(site.x(), 63, site.z());
                if (!level.getWorldBorder().isWithinBounds(pos)) continue;
                level.getChunk(pos);
                var lootSite = HuntWorlds.ruinAt(level, pos, 12).orElse(null);
                if (lootSite == null || lootSite.anchor().getX() != pos.getX() || lootSite.anchor().getZ() != pos.getZ()) continue;
                check(HuntWorlds.ruinAt(level, pos, 12, java.util.Set.of(lootSite.kind())).orElseThrow().equals(lootSite),
                    "accepted type returns the published anchor and stable key");
                check(HuntWorlds.ruinAt(level, pos, 12, java.util.Set.of()).isEmpty(), "empty type selection accepts no structure");
                boolean coil = kind == ParallelRuinTerrain.Kind.OUTPOST;
                String blockId = coil ? "retired_relay" : "phase_instrument_panel";
                String itemId = coil ? "detuned_coil" : "phase_scale_plate";
                var block = ForgeRegistries.BLOCKS.getValue(new ResourceLocation("rick_prime_hunt", blockId));
                var expected = ForgeRegistries.ITEMS.getValue(new ResourceLocation("rick_prime_hunt", itemId));
                var offset = switch (kind) {
                    case OUTPOST -> new BlockPos(5, 1, 1);
                    case LABORATORY -> new BlockPos(1, 1, 5);
                    case ARCHIVE -> new BlockPos(-1, 1, 5);
                    default -> throw new IllegalArgumentException(kind.toString());
                };
                var material = lootSite.anchor().offset(offset);
                var state = level.getBlockState(material);
                boolean installed=HuntRuinSources.installed()!=null;
                if(kind==ParallelRuinTerrain.Kind.LABORATORY)testChests(level,lootSite.anchor(),hit&&installed);
                if(!installed) {
                    boolean original=switch(kind){
                        case OUTPOST -> state.isAir()||state.is(Blocks.STONE_BRICKS);
                        case LABORATORY -> state.isAir();
                        case ARCHIVE -> state.is(Blocks.DARK_OAK_PLANKS); // Original stair support.
                        default -> false;
                    };
                    check(original,"undecorated vanilla site "+kind+" was "+state);
                    return;
                }
                check(block != null && state.is(block) && block.asItem() == Items.AIR, "only natural physical source in " + kind);
                var stack = new ItemStack(Items.IRON_PICKAXE);
                var drops = Block.getDrops(state, level, material, null, null, stack);
                check(drops.size() == 1 && drops.get(0).is(expected) && drops.get(0).getCount() == 1, "exact single material drop");
                check(level.destroyBlock(material, false) && level.getBlockState(material).isAir(), "physical source can only be mined once");
                return;
            }
        }
        throw new AssertionError("No accepted structure found for " + kind);
    }

    private static void testChests(ServerLevel level,BlockPos anchor,boolean win) {
        int index=0;
        var coil=ForgeRegistries.ITEMS.getValue(new ResourceLocation("rick_prime_hunt","detuned_coil"));
        for(int[] offset:new int[][]{{-4,-4},{0,-4},{4,-4},{-4,0},{4,0},{-4,4}}){
            var box=(net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity)
                level.getBlockEntity(anchor.offset(offset[0],0,offset[1]));
            check(box!=null,"real laboratory cache "+index);
            int count=0;
            for(int slot=0;slot<box.getContainerSize();slot++){
                var stack=box.getItem(slot);
                if(!stack.isEmpty()&&coil!=null&&stack.is(coil))count+=stack.getCount();
            }
            check(count==(win&&index==0?1:0),"target-only laboratory coil roll "+index+" got "+count);
            check(!ParallelRuinLoot.materialize(box),"no reroll on opening");
            index++;
        }
    }

    private static CompletableFuture<Void> initial(MinecraftServer server, UniverseRuntime runtime, FakePlayer player, Path checkpoint) {
        var mirror = choose(runtime, player, UniverseCatalog.Kind.MIRROR, true);
        var fresh = choose(runtime, player, UniverseCatalog.Kind.SAME_SEED_FRESH, true);
        var absent = choose(runtime, player, UniverseCatalog.Kind.SAME_SEED_FRESH, false);
        var different = choose(runtime, player, UniverseCatalog.Kind.DIFFERENT_SEED, true);
        check(HuntWorlds.locateResidence(server, different.id()).pending(), "different-seed residence awaiting placement");
        check(!HuntWorlds.locateResidence(server, absent.id()).pending(), "off draw is final");
        return residence(server, mirror.id()).thenComposeAsync(mirrorHouse ->
            residence(server, fresh.id()).thenComposeAsync(freshHouse ->
                HuntWorlds.prepare(server, absent.id(), CENTER).thenComposeAsync(level -> {
                    check(HuntWorlds.residence(level).isEmpty(), "10% off draw has no parcel");
                    checkSampler(level, "house_absent", null);
                    var p = new ChunkPos(45, -43);
                    return waitFor(server, () -> HuntWorlds.inspect(server, absent.id(), p), HuntWorlds.Availability.UNTOUCHED)
                        .thenComposeAsync(ignored -> residence(server, different.id()), server)
                        .thenComposeAsync(house -> reuse(server, runtime, player), server)
                        .thenRunAsync(() -> {
                            var marker = new CompoundTag();
                            save(marker, "mirror", mirrorHouse);
                            save(marker, "fresh", freshHouse);
                            marker.putUUID("absent", absent.id());
                            try { NbtIo.writeCompressed(marker, checkpoint.toFile()); }
                            catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
                            System.out.println("HUNT_WORLDS_INITIAL_PASS mirror=" + mirrorHouse.garage()
                                + " fresh=" + freshHouse.garage() + " off=" + absent.id());
                        }, server);
                }, server), server), server);
    }

    private static UniverseCatalog.Entry choose(UniverseRuntime runtime, FakePlayer player, UniverseCatalog.Kind kind, boolean shouldPlace) {
        for (int i = 0; i < 256; i++) {
            var intent = new ResourceLocation("parallel_world_probe", "hunt_world/" + UUID.randomUUID());
            var record = runtime.create(player, intent, kind, player.serverLevel().getSeed(), UniverseCatalog.Theme.PRISTINE, 8, 8, false);
            long salt = record.id().getMostSignificantBits() ^ record.id().getLeastSignificantBits();
            if ((new Random(salt).nextInt(10) != 0) == shouldPlace) return record;
        }
        throw new AssertionError("Did not get the expected one-time draw for " + kind);
    }

    private static CompletableFuture<Residence> residence(MinecraftServer server, UUID id) {
        return HuntWorlds.prepare(server, id, CENTER).thenComposeAsync(level -> {
            level.setChunkForced(0, 0, true);
            return until(server, () -> HuntWorlds.residence(level).orElse(null)).thenApplyAsync(house -> {
                inspect(level, house);
                level.setChunkForced(0, 0, false);
                return house;
            }, server);
        }, server);
    }

    private static void inspect(ServerLevel level, Residence house) {
        check(HuntWorlds.locateResidence(level.getServer(), house.id()).placed().orElseThrow().equals(house), "published locator result");
        checkSampler(level, "house_found", house.garage());
        check(house.templateVersion() == 1, "template version");
        check(level.getWorldBorder().isWithinBounds(house.garage()), "garage within border");
        level.getChunk(house.garage());
        check(level.getBlockState(house.garage().below()).is(Blocks.SMOOTH_STONE), "garage floor from final ZIP");
        check(level.getBlockState(house.garage()).isAir() && level.getBlockState(house.garage().above()).isAir(), "garage clear");
        BlockPos door = StructureTemplate.transform(new BlockPos(36, 10, 51), Mirror.NONE, house.rotation(), BlockPos.ZERO)
            .offset(house.origin());
        level.getChunk(door);
        var state = level.getBlockState(door);
        check(state.is(Blocks.OAK_DOOR) && state.getValue(DoorBlock.FACING) == house.rotation().rotate(Direction.SOUTH),
            "real front door rotated about template corner: " + state);
    }

    private static void checkSampler(ServerLevel level, String key, BlockPos garage) {
        if (!net.minecraftforge.fml.ModList.get().isLoaded("rick_prime_hunt")) return;
        var messages = new java.util.ArrayList<net.minecraft.network.chat.Component>();
        var tester = new FakePlayer(level, new com.mojang.authlib.GameProfile(UUID.randomUUID(), "LocatorProbe")) {
            @Override public void displayClientMessage(net.minecraft.network.chat.Component msg, boolean overlay) { messages.add(msg); }
            @Override public void sendSystemMessage(net.minecraft.network.chat.Component msg) { messages.add(msg); }
        };
        var sampler = ForgeRegistries.ITEMS.getValue(new ResourceLocation("rick_prime_hunt", "trace_sampler"));
        var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
        tester.setItemInHand(hand, sampler.getDefaultInstance());
        tester.setShiftKeyDown(true);
        tester.getItemInHand(hand).use(level, tester, hand);
        check(messages.stream().anyMatch(msg -> msg.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t
            && t.getKey().equals("message.rick_prime_hunt." + key) && (garage == null ||
            java.util.Arrays.asList(t.getArgs()).subList(1,4).equals(java.util.List.of(garage.getX(),garage.getY(),garage.getZ())))), "real sampler: " + key);
        System.out.println("HUNT_SAMPLER_PASS " + key + " " + garage);
    }

    private static CompletableFuture<Void> reuse(MinecraftServer server, UniverseRuntime runtime, FakePlayer player) {
        String address = HuntWorlds.randomAddress();
        var intent = new ResourceLocation("parallel_world_probe", "hunt_world/deleted");
        var first = HuntWorlds.discover(player, intent, address, CENTER).orElseThrow();
        check(HuntWorlds.discover(player, intent, address, CENTER).orElseThrow().id().equals(first.id()), "intent deduplication");
        var row = runtime.catalog().get(first.id());
        check(runtime.catalog().manage(row.id(), row.revision(), "DELETE"), "request real delete");
        return waitFor(server, () -> HuntWorlds.byAddress(server, address).isEmpty(), true).thenAcceptAsync(ignored -> {
            var next = HuntWorlds.discover(player, new ResourceLocation("parallel_world_probe", "hunt_world/rebuilt"), address, CENTER)
                .orElseThrow();
            check(!next.id().equals(first.id()) && HuntWorlds.byId(server, first.id()).isEmpty(), "same address, distinct instance");
            check(HuntWorlds.discover(player, intent, address, CENTER).isEmpty(), "old intent cannot retarget replacement");
        }, server);
    }

    private static CompletableFuture<Void> restart(MinecraftServer server, CompoundTag marker) {
        return sequentialRestart(server, marker.getCompound("mirror")).thenComposeAsync(ignored ->
            sequentialRestart(server, marker.getCompound("fresh")), server).thenComposeAsync(ignored ->
                HuntWorlds.prepare(server, marker.getUUID("absent"), CENTER).thenAcceptAsync(level -> {
                    check(HuntWorlds.residence(level).isEmpty(), "off draw survives restart");
                    System.out.println("HUNT_WORLDS_RESTART_PASS mirror+fresh+one-time-off-draw");
                }, server), server);
    }

    private static CompletableFuture<Void> sequentialRestart(MinecraftServer server, CompoundTag expected) {
        return HuntWorlds.prepare(server, expected.getUUID("id"), CENTER).thenAcceptAsync(level -> {
            var house = HuntWorlds.residence(level).orElseThrow();
            check(house.origin().asLong() == expected.getLong("origin") && house.garage().asLong() == expected.getLong("garage")
                && house.rotation().name().equals(expected.getString("rotation")), "persist original transform");
            inspect(level, house);
        }, server);
    }

    private static void save(CompoundTag marker, String name, Residence house) {
        var tag = new CompoundTag();
        tag.putUUID("id", house.id());
        tag.putLong("origin", house.origin().asLong());
        tag.putLong("garage", house.garage().asLong());
        tag.putString("rotation", house.rotation().name());
        marker.put(name, tag);
    }

    private static <T> CompletableFuture<T> waitFor(MinecraftServer server, Supplier<T> sample, T expected) {
        return until(server, () -> expected.equals(sample.get()) ? expected : null);
    }

    private static <T> CompletableFuture<T> until(MinecraftServer server, Supplier<T> sample) {
        var result = new CompletableFuture<T>();
        Consumer<TickEvent.ServerTickEvent> listener = new Consumer<>() {
            int ticks;
            @Override public void accept(TickEvent.ServerTickEvent event) {
                if (event.phase != TickEvent.Phase.END || event.getServer() != server) return;
                try {
                    T answer = sample.get();
                    if (answer != null) result.complete(answer);
                    else if (++ticks >= 2400) result.completeExceptionally(new AssertionError("Hunt world probe timed out"));
                } catch (Throwable failure) {
                    result.completeExceptionally(failure);
                } finally {
                    if (result.isDone()) MinecraftForge.EVENT_BUS.unregister(this);
                }
            }
        };
        MinecraftForge.EVENT_BUS.addListener(listener);
        return result;
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
