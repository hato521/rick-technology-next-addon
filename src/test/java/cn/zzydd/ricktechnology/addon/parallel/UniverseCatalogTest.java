package cn.zzydd.ricktechnology.addon.parallel;

import net.minecraft.nbt.CompoundTag;
import java.util.UUID;

/** Public directory operations; no world is loaded to browse an address. */
public final class UniverseCatalogTest {
    public static void main(String[] args) {
        sharedSeeds();
        openingReceipts();
        randomAddresses();
        shortAddressesAndPinnedLocks();
        publicDirectory();
        displayNames();
        UUID alice = UUID.fromString("10000000-0000-0000-0000-000000000001");
        UUID bob = UUID.fromString("10000000-0000-0000-0000-000000000002");
        UniverseCatalog catalog = new UniverseCatalog();
        var created = catalog.create(alice, UniverseCatalog.Kind.MIRROR, 42,
            UniverseCatalog.Theme.WAR, 16);
        assert catalog.list(alice, false).size() == 1;
        assert catalog.list(bob, false).isEmpty();
        assert catalog.list(alice, false).get(0).theme() == null : "Creation must not reveal theme";
        assert catalog.list(bob, true).get(0).theme() == null : "Admin browse is not a visit";
        assert catalog.resolve("unknown").isEmpty() && catalog.all().size() == 1;
        catalog.learn(bob, created.address().toLowerCase());
        assert catalog.list(bob, false).size() == 1;
        assert catalog.alias(alice,created.id()," 家园 ");
        assert catalog.alias(bob,created.id(),"矿场");
        assert catalog.alias(alice,created.id()).equals("家园");
        assert catalog.alias(bob,created.id()).equals("矿场"):"Aliases are personal, not shared addresses";
        assert !catalog.alias(UUID.randomUUID(),created.id(),"unknown"):"Unknown universes cannot be renamed by guessing UUIDs";
        assert !catalog.alias(alice,created.id(),"bad\nname");
        assert catalog.resolve("家园").isEmpty():"Aliases never replace the permanent address index";
        catalog.delegate(bob,true);
        catalog.visited(alice, created.id());
        var restored = UniverseCatalog.load(catalog.save(new CompoundTag()));
        assert restored.list(alice, false).get(0).theme() == UniverseCatalog.Theme.WAR;
        assert restored.list(bob, false).get(0).theme() == null;
        assert restored.resolve(created.address()).orElseThrow().seed() == 42;
        assert restored.alias(alice,created.id()).equals("家园")&&restored.alias(bob,created.id()).equals("矿场");
        assert restored.delegates().contains(bob);
        restored.delegate(bob,false);
        assert !restored.manager(bob);
        assert restored.alias(bob,created.id(),"")&&restored.alias(bob,created.id()).isEmpty();
        var beforeLock = restored.get(created.id());
        assert restored.manage(created.id(), beforeLock.revision(), "LOCK");
        assert !restored.manage(created.id(), beforeLock.revision(), "DELETE") : "Stale confirmation cannot bypass a new lock";
        assert !restored.manage(created.id(), restored.get(created.id()).revision(), "DELETE");
        assert restored.manage(created.id(), restored.get(created.id()).revision(), "UNLOCK");
        assert restored.manage(created.id(), restored.get(created.id()).revision(), "DELETE");
        assert restored.list(alice,false).size()==1 : "Draining remains visible until deletion commits";
        restored.state(created.id(), UniverseCatalog.State.DELETED);
        assert restored.list(alice,false).isEmpty()&&restored.list(bob,false).isEmpty();
        assert restored.list(bob,true).isEmpty() : "Deleted rows must disappear before filtering favorites or paging";
        assert restored.get(created.id()).state()==UniverseCatalog.State.DELETED && restored.resolve(created.address()).isEmpty() : "Retire address but keep UUID tombstone";
        boolean resurrected = false;
        try { restored.state(created.id(), UniverseCatalog.State.READY); resurrected = true; }
        catch (IllegalStateException expected) {}
        assert !resurrected : "Deleted identity must never be reactivated";
        var second = restored.create(alice, UniverseCatalog.Kind.SAME_SEED_FRESH, 42, UniverseCatalog.Theme.PRISTINE, 1);
        assert !second.id().equals(created.id());
        assert restored.list(bob, false).isEmpty();
        var intent = new net.minecraft.resources.ResourceLocation("rick_technology_addon", "discover/same/aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        var third = restored.discover(alice, intent, UniverseCatalog.Kind.MIRROR, 42,
            UniverseCatalog.Theme.WAR, new net.minecraft.world.level.ChunkPos(-9, 13), 2);
        var retry = UniverseCatalog.load(restored.save(new CompoundTag()));
        var replay = retry.discover(bob, intent, UniverseCatalog.Kind.DIFFERENT_SEED, 99,
            UniverseCatalog.Theme.PRISTINE, new net.minecraft.world.level.ChunkPos(100, 100), 2);
        assert replay.id().equals(third.id()) && replay.seed() == 42 : "Saved intent must not create or reroll on retry";
        assert retry.initialCenter(third.id()).equals(new net.minecraft.world.level.ChunkPos(-9, 13));
        retry.state(third.id(), UniverseCatalog.State.MISSING);
        assert retry.list(alice,false).stream().anyMatch(view->view.id().equals(third.id())) : "Missing is not deleted";
        assert retry.discover(alice, intent, UniverseCatalog.Kind.MIRROR, 42,
            UniverseCatalog.Theme.WAR, new net.minecraft.world.level.ChunkPos(0, 0), 2).state() == UniverseCatalog.State.MISSING;
        System.out.println("PASS universe directory: random unique addresses, old identity preservation, deleted-list removal, display-only labels, NBT restart");
    }
    private static void openingReceipts() {
        UUID a=UUID.randomUUID(), one=UUID.randomUUID(), two=UUID.randomUUID();
        var catalog=new UniverseCatalog(()->321L);
        var intent=UniverseTravel.discovery(true);
        long seed=catalog.discoveryRandom(intent).nextLong();
        assert UniverseCatalog.load(catalog.save(new CompoundTag())).discoveryRandom(intent).nextLong()==seed;
        var id=catalog.create(a,UniverseCatalog.Kind.DIFFERENT_SEED,seed,UniverseCatalog.Theme.PRISTINE,1).id();
        assert catalog.openingUses(id)==1 : "Old rows carry no obligation";
        catalog.requireOpening(id);
        assert catalog.openingUses(id)==16 && !catalog.canShare(id);
        assert !catalog.share(a,true,id,catalog.get(id).revision());
        assert catalog.reserveOpening(id,one) && !catalog.reserveOpening(id,two);
        var restart=UniverseCatalog.load(catalog.save(new CompoundTag()));
        assert restart.openingUses(id)==16 && !restart.holdsOpening(id,one);
        assert restart.reserveOpening(id,two);
        restart.releaseOpening(id,one);
        assert !restart.settleOpening(id,one) && restart.settleOpening(id,two);
        assert !restart.settleOpening(id,two) && restart.openingUses(id)==1 && restart.canShare(id);
        assert !restart.share(a,true,id,0) : "Stale revision before settlement";
        assert restart.share(a,true,id,restart.get(id).revision());
        var data=restart.save(new CompoundTag());
        data.getList("universes",net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).putBoolean("unopened",true);
        assert UniverseCatalog.load(data).openingUses(id)==1 : "No retroactive fees for public worlds";
        catalog.state(id,UniverseCatalog.State.DELETED);
        var other=catalog.create(a,UniverseCatalog.Kind.MIRROR,seed,UniverseCatalog.Theme.WAR,1);
        catalog.requireOpening(other.id());
        assert other.address().equals(catalog.get(id).address()) && !other.id().equals(id);
        assert !catalog.holdsOpening(id,one) && !catalog.settleOpening(id,one);
        assert catalog.openingUses(other.id())==8;
    }
    private static void sharedSeeds() {
        UUID alice=UUID.randomUUID(), bob=UUID.randomUUID();
        var catalog=new UniverseCatalog();
        var firstIntent=UniverseTravel.discovery(true);
        var secondIntent=UniverseTravel.discovery("-42");
        var center=new net.minecraft.world.level.ChunkPos(-12345 >> 4,54513 >> 4);
        var firstPortal = new UniverseBorders.Center(-12345,54513);
        var first=catalog.discover(alice,firstIntent,UniverseCatalog.Kind.DIFFERENT_SEED,-42,UniverseCatalog.Theme.WAR,center,2,firstPortal);
        var other=catalog.discover(bob,secondIntent,UniverseCatalog.Kind.DIFFERENT_SEED,-42,UniverseCatalog.Theme.DERELICT,
            new net.minecraft.world.level.ChunkPos(-4,8),1,new UniverseBorders.Center(-64,128));
        assert first.id().equals(other.id()) && catalog.all().size()==1 && catalog.initialCenter(first.id()).equals(center);
        assert catalog.list(bob,false).isEmpty() && !catalog.hasVisited(bob,other.id(),UniverseDimension.OVERWORLD);
        catalog=UniverseCatalog.load(catalog.save(new CompoundTag()));
        assert catalog.bySeed(-42).orElseThrow().id().equals(first.id());
        assert catalog.borderCenter(first.id()).equals(firstPortal) : "Shared seed and restart preserve exact X/Z";
        var legacy = catalog.save(new CompoundTag());
        var row = legacy.getList("universes", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0);
        row.remove("borderX"); row.remove("borderZ");
        assert UniverseCatalog.load(legacy).borderCenter(first.id()).equals(UniverseBorders.Center.ORIGIN)
            : "Legacy snapshot chunk must never relocate the wall";
        catalog.state(first.id(),UniverseCatalog.State.DRAINING);
        assert catalog.bySeed(-42).orElseThrow().id().equals(first.id());
        catalog.state(first.id(),UniverseCatalog.State.DELETED);
        assert catalog.bySeed(-42).isEmpty();
        assert catalog.borderCenter(first.id()).equals(UniverseBorders.Center.ORIGIN);
        var fresh=catalog.discover(bob,UniverseTravel.discovery("-42"),UniverseCatalog.Kind.DIFFERENT_SEED,-42,UniverseCatalog.Theme.WAR,center,2);
        assert !fresh.id().equals(first.id()) && catalog.discovered(firstIntent).id().equals(first.id());
        assert UniverseTravel.discovery("0").getPath().endsWith("/0");
        assert UniverseTravel.discovery("text").getPath().endsWith("/"+"text".hashCode());
        assert UniverseTravel.discovery("  ").getPath().split("/").length==3;
    }

    private static void randomAddresses() {
        long[] values={876543210,123456789,876543210,456789123};int[] next={0};
        var catalog=new UniverseCatalog(()->values[next[0]++]);
        UUID owner=UUID.randomUUID();
        var first=catalog.create(owner,UniverseCatalog.Kind.MIRROR,1,UniverseCatalog.Theme.PRISTINE,3);
        var second=catalog.create(owner,UniverseCatalog.Kind.MIRROR,1,UniverseCatalog.Theme.PRISTINE,3);
        assert first.address().equals("C-876543210")&&second.address().equals("C-123456789") : "Each creation uses its own random draw";
        catalog.state(first.id(),UniverseCatalog.State.DELETED);
        var third=catalog.create(owner,UniverseCatalog.Kind.MIRROR,1,UniverseCatalog.Theme.PRISTINE,3);
        assert third.address().equals(first.address())&&next[0]==3 : "Only permanent deletion releases the display address";
        CompoundTag saved=catalog.save(new CompoundTag());
        var row=saved.getList("universes",net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(1);
        row.putString("address","C-137");saved.putLong("nextAddress",138);
        var restored=UniverseCatalog.load(saved);
        assert restored.get(second.id()).address().equals("C-137") : "Old sequential addresses remain permanent";
        assert restored.get(second.id()).dimension().equals(second.dimension());
        assert restored.get(first.id()).state()==UniverseCatalog.State.DELETED;
        assert restored.resolve(first.address()).orElseThrow().id().equals(third.id()) : "Long stored addresses remain valid";
        var random = new java.util.Random(20261109L);
        var letters = new java.util.HashSet<Character>();
        var lengths = new java.util.HashSet<Integer>();
        for (int i = 0; i < 2000; i++) {
            String address = UniverseCatalog.randomAddress(random);
            assert address.matches("[A-Z]-[1-9][0-9]{0,4}");
            letters.add(address.charAt(0)); lengths.add(address.length() - 2);
        }
        assert letters.size() == 26 && lengths.equals(java.util.Set.of(1, 2, 3, 4, 5));
    }
    private static void publicDirectory() {
        UUID discoverer = UUID.randomUUID(), newcomer = UUID.randomUUID(), stranger = UUID.randomUUID();
        var catalog = new UniverseCatalog(() -> 137L);
        var entry = catalog.create(discoverer, UniverseCatalog.Kind.MIRROR, 1, UniverseCatalog.Theme.WAR, 1);
        var id = entry.id();
        for (String address : java.util.List.of("c—137","C_137","c-137","c一137"," C－137 ","C‑137","c−137")) {
            assert catalog.resolve(address).orElseThrow().id().equals(id);
        }
        for (String invalid : java.util.List.of("c137","C--137","c 137","C-0137","C-137x","C-137-1"))
            assert catalog.resolve(invalid).isEmpty();
        assert !catalog.share(stranger, false, id, entry.revision());
        assert !catalog.setFavorite(stranger, id, entry.revision(), true);
        assert catalog.manage(id, entry.revision(), "BLOCK");
        assert !catalog.canShare(id);
        var blocked = catalog.get(id);
        assert !catalog.share(discoverer, false, id, blocked.revision());
        assert catalog.setFavorite(discoverer, id, blocked.revision(), true);
        assert catalog.manage(id, blocked.revision(), "OPEN");
        assert !catalog.share(discoverer, false, id, blocked.revision());
        long revision = catalog.get(id).revision();
        assert catalog.share(discoverer, false, id, revision);
        assert !catalog.share(discoverer, false, id, revision);
        assert catalog.get(id).revision() == revision + 1;
        assert catalog.list(newcomer, false).size() == 1 && !catalog.favorite(newcomer, id);
        assert catalog.setFavorite(newcomer, id, revision + 1, true);
        assert !catalog.get(id).protectedFromCollection() && !catalog.get(id).locked();
        assert !catalog.hasVisited(newcomer, id, UniverseDimension.NETHER);
        assert catalog.alias(newcomer, id, "我的基地");
        var restored = UniverseCatalog.load(catalog.save(new CompoundTag()));
        assert restored.visible(UUID.randomUUID(), id) && !restored.canShare(id);
        assert restored.favorite(newcomer, id) && restored.favorite(discoverer, id);
        assert restored.alias(newcomer, id).equals("我的基地");
        assert restored.setFavorite(newcomer, id, revision + 1, false) && restored.favorite(discoverer, id);
        assert restored.manage(id, revision + 1, "BLOCK");
        assert restored.list(stranger, false).size() == 1;
        restored.state(id, UniverseCatalog.State.DELETED);
        assert !restored.visible(newcomer, id) && !restored.favorite(discoverer, id);
        assert !restored.alreadyShared(id);
        var reuse = restored.discoverExact(discoverer, new net.minecraft.resources.ResourceLocation("test","replacement"),
            2, UniverseCatalog.Theme.WAR, new net.minecraft.world.level.ChunkPos(0,0), 1, entry.address());
        assert !reuse.id().equals(id) && !restored.visible(newcomer, reuse.id()) && !restored.alreadyShared(reuse.id());
    }
    private static void displayNames() {
        var id=UUID.fromString("0d84bbc1-8dc6-426b-bf25-df2c59291fdd");
        var dimension=new net.minecraft.resources.ResourceLocation("rick_technology_addon","universe/"+id+"/overworld");
        var names=new CompoundTag();names.putString(id.toString(),"C-137");
        var data=new CompoundTag();data.put("names",names);
        cn.zzydd.ricktechnology.addon.client.UniverseNames.accept(data);
        assert cn.zzydd.ricktechnology.addon.client.UniverseNames.label(dimension).equals("C-137 · "+
            cn.zzydd.ricktechnology.addon.client.UniverseNames.dimensionLabel(UniverseDimension.OVERWORLD).getString());
        assert cn.zzydd.ricktechnology.addon.client.UniverseNames.label(new net.minecraft.resources.ResourceLocation("minecraft","overworld"))==null;
        assert dimension.getPath().equals("universe/"+id+"/overworld") : "Labels never alter persistent dimension keys";
        cn.zzydd.ricktechnology.addon.client.UniverseNames.clear();
        assert cn.zzydd.ricktechnology.addon.client.UniverseNames.label(dimension).startsWith("C-? · ") : "Disconnect clears server-specific labels";
    }
    private static void shortAddressesAndPinnedLocks() {
        var catalog = new UniverseCatalog();
        UUID owner = UUID.randomUUID();
        var ordinary = catalog.create(owner, UniverseCatalog.Kind.MIRROR, 1, UniverseCatalog.Theme.PRISTINE, 3);
        var pinned = catalog.create(owner, UniverseCatalog.Kind.MIRROR, 1, UniverseCatalog.Theme.PRISTINE, 3);
        assert ordinary.address().matches("[A-Z]-[1-9][0-9]{0,4}") : "New addresses use a random letter and 1-5 digits";
        assert catalog.manage(pinned.id(), pinned.revision(), "LOCK");
        assert catalog.list(owner, false).get(0).id().equals(pinned.id()) : "Locked universes lead the known list";
        assert catalog.list(owner, true).get(0).id().equals(ordinary.id()) : "Management rows stay stable";
        assert catalog.manage(pinned.id(), catalog.get(pinned.id()).revision(), "UNLOCK");
        assert catalog.list(owner, false).get(0).id().equals(ordinary.id());
        assert catalog.manage(pinned.id(), catalog.get(pinned.id()).revision(), "BLOCK");
        var blocked = catalog.get(pinned.id());
        var refs = new UniverseReferences(); refs.ready();
        assert blocked.blocked() && !blocked.locked() && blocked.state() != UniverseCatalog.State.DRAINING;
        assert !refs.collectible(blocked.id(), blocked.protectedFromCollection(), false, 100_000, 0)
            : "Blocked universes survive automatic collection even with no references";
        var restored = UniverseCatalog.load(catalog.save(new CompoundTag())).get(blocked.id());
        assert restored.protectedFromCollection() : "Block protection survives restart";
        assert catalog.manage(blocked.id(), blocked.revision(), "DELETE") : "Explicit confirmed deletion is still allowed";
    }
}
