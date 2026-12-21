package cn.zzydd.ricktechnology.probe.citadel;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.ricktechnology.addon.citadel.resident.CitadelMerchantMenu;
import cn.zzydd.ricktechnology.addon.citadel.resident.CitadelResident;
import cn.zzydd.ricktechnology.addon.citadel.resident.CitadelResidents;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeCatalog;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeOffers;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradePolicy;
import cn.zzydd.ricktechnology.addon.citadel.trade.RescueTrade;
import cn.zzydd.ricktechnology.addon.parallel.ExpeditionService;
import cn.zzydd.ricktechnology.addon.parallel.ParallelChunkRules;
import cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradePower;
import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.random.RandomGenerator;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.storage.LevelResource;

/** Real patched dedicated server. A mounted dimension and two packet-sink players exercise the
 * actual resident interaction and vanilla result slot; unrelated world generation is unnecessary. */
public final class RescueTradeProbe {
    public static void run(MinecraftServer server) throws Exception {
        if (!server.isDedicatedServer() || !server.isSameThread() || !server.getPlayerList().getPlayers().isEmpty())
            throw new IllegalStateException("Requires empty disposable dedicated server");
        UUID id = UUID.randomUUID();
        var root = server.getWorldPath(LevelResource.ROOT).resolve("rescue-trade-fixture").resolve(id.toString());
        var world = WorldMountAdapter.mount(server, id, 37L, root, true);
        try {
            var rick = resident(world, id);
            var first = player(world, "RescueA");
            var second = player(world, "RescueB");
            wornBag(rick, player(world, "RescueWorn"));
            shop(rick, first, second);
            bottles(world,id);
            equipment(world, id);
            gunFloor();
        } finally {
            WorldMountAdapter.close(server, id);
        }
        System.out.println("BETA5_RESCUE_TRADE_PASS");
    }

    private static void wornBag(CitadelResident rick, ServerPlayer buyer) throws Exception {
        if (!net.minecraftforge.fml.ModList.get().isLoaded("travelersbackpack")) return;
        var item = (Item)((net.minecraftforge.registries.RegistryObject<?>)Class.forName("com.tiviacz.travelersbackpack.init.ModItems")
            .getField("STANDARD_TRAVELERS_BACKPACK").get(null)).get();
        var bag = new ItemStack(item);
        var gun = CitadelTradeOffers.create(rick.rescuePrice(), new Random(11)).getResult();
        var inventory = new net.minecraftforge.items.ItemStackHandler(27);
        inventory.setStackInSlot(0, box(gun));
        bag.getOrCreateTag().put("Inventory", inventory.serializeNBT());
        begin(buyer);
        var slots = cn.zzydd.ricktechnology.addon.compat.CarriedEquipment.slots(buyer);
        if (!slots.isEmpty()) {
            slots.get(0).set(bag);
        } else {
            var api = Class.forName("com.tiviacz.travelersbackpack.capability.CapabilityUtils");
            var attachment = (net.minecraftforge.common.util.LazyOptional<?>)api
                .getMethod("getCapability", net.minecraft.world.entity.player.Player.class).invoke(null, buyer);
            Class.forName("com.tiviacz.travelersbackpack.capability.ITravelersBackpack")
                .getMethod("equipBackpack", ItemStack.class).invoke(attachment.orElseThrow(IllegalStateException::new), bag);
        }
        require(cn.zzydd.ricktechnology.addon.compat.CarriedEquipment.contains(buyer, bag), "Worn backpack physically attached");
        RescueTrade.qualify(rick, buyer);
        require(ExpeditionService.record(buyer).rescueOffer(rick.getUUID()) == null, "Worn backpack -> shulker -> green gun");
        System.out.println("BETA5_RESCUE_WORN_BACKPACK_PASS");
    }

    private static void shop(CitadelResident rick, ServerPlayer first, ServerPlayer second) {
        var green = CitadelTradeOffers.create(rick.rescuePrice(), new Random(1));
        var shared = rick.getOffers();
        shared.clear();
        var ordinary = new MerchantOffer(new ItemStack(Items.DIAMOND), new ItemStack(Items.BREAD), 3, 0, 0);
        shared.add(ordinary);
        begin(first);
        begin(second);
        first.getInventory().setItem(16, box(box(green.getResult())));
        RescueTrade.qualify(rick, first);
        require(ExpeditionService.record(first).rescueOffer(rick.getUUID()) == null, "Nested blue shulker holding green gun");
        first.getInventory().setItem(16, ItemStack.EMPTY);
        first.getEnderChestInventory().setItem(1, green.getResult());
        var team = open(rick, first);
        require(team.getOffers().size() == 1, "Teammate may browse shared food before qualification");
        RescueTrade.qualify(rick, first);
        require(team.getOffers().size() == 2 && team.getOffers().get(0) == ordinary, "Mature while browsing; Ender storage excluded");
        var snapshot = team.getOffers().get(1).getResult().copy();
        team.clicked(2, 0, ClickType.PICKUP, first);
        require(team.getCarried().isEmpty() && ExpeditionService.record(first).rescueAvailable(), "Empty payment cannot consume eligibility");
        first.closeContainer();
        require(ItemStack.matches(open(rick, first).getOffers().get(1).getResult(), snapshot), "Reopen preserves the rolled gun");
        first.closeContainer();

        shared.add(green);
        RescueTrade.qualify(rick, second);
        require(open(rick, first).getOffers().get(1) == green && first.containerMenu instanceof CitadelMerchantMenu, "Natural offer merges");
        require(((CitadelMerchantMenu)first.containerMenu).getOffers().size() == 2, "Only one gun row");
        purchase(first, green);
        require(green.isOutOfStock() && !ExpeditionService.record(first).rescueAvailable(), "Shared stock and first personal right consumed");
        require(ExpeditionService.record(second).rescueAvailable(), "Other buyer keeps separate right");
        first.closeContainer();

        var personal = open(rick, second).getOffers().get(1);
        require(personal != green && !personal.isOutOfStock() && personal.getUses() == 0, "Other buyer can buy after natural sale");
        require(personal.getBaseCostA().getCount() == green.getBaseCostA().getCount()
            && personal.getCostB().getCount() == green.getCostB().getCount(), "Same resident birth price");
        purchase(second, personal);
        require(!ExpeditionService.record(second).rescueAvailable(), "Second private sale consumed");
        second.closeContainer();
        require(open(rick, first).getOffers().get(1) == green && green.isOutOfStock(), "No replacement right on reopen");
        first.closeContainer();

        var secondResident = residentUnchecked(first.serverLevel(), WorldMountAdapter.mountedId(first.serverLevel()));
        secondResident.getOffers().clear();
        var naturalLater = CitadelTradeOffers.create(secondResident.rescuePrice(), new Random(2));
        secondResident.getOffers().add(naturalLater);
        RescueTrade.qualify(secondResident, first);
        require(open(secondResident, first).getOffers().get(0) == naturalLater, "Natural stock still available after rescue sale");
        first.closeContainer();
        ExpeditionService.settle(first, cn.zzydd.ricktechnology.addon.config.AddonConfig.universe());
        begin(first);
        first.getInventory().clearContent();
        RescueTrade.qualify(secondResident, first);
        require(ExpeditionService.record(first).rescueOffer(secondResident.getUUID()) != null, "A fresh expedition may qualify again");
        secondResident.discard();
        rick.discard();
    }

    private static void begin(ServerPlayer p) {
        require(ExpeditionService.confirm(p, ExpeditionService.prepare(p)), "Actual departure confirmation");
    }

    private static void bottles(ServerLevel world, UUID id) throws ReflectiveOperationException {
        var rick=resident(world,id,394);
        var buyer=player(world,"BottleBuyer");
        var rows=rick.getOffers();
        rows.clear();
        var colors=List.of(cn.zzydd.mcmod.rick_technology.registry.ModItems.BLUE_PORTAL_REAGENT.get(),
                cn.zzydd.mcmod.rick_technology.registry.ModItems.GREEN_PORTAL_REAGENT.get(),
                cn.zzydd.mcmod.rick_technology.registry.ModItems.YELLOW_PORTAL_REAGENT.get());
        for(var color:colors)rows.add(new MerchantOffer(new ItemStack(Items.GOLD_INGOT,10),new ItemStack(color),16,0,.1f));
        var menu=open(rick,buyer);
        for(int i=0;i<colors.size();i++){
            var fluid=colors.get(i);var row=rows.get(i);var seen=new java.util.HashSet<Integer>();
            for(int n=0;n<12;n++){
                int preview=fluid.contents(row.getResult()),full=fluid.capacity();
                require(preview>=full-full/5 && preview<=full,"actual offer inside 80-100%");
                row.setSpecialPriceDiff(n%2==0?-3:0);
                require(fluid.contents(row.getResult())==preview,"price adjustment must preserve merchandise");
                menu.setSelectionHint(i);menu.getSlot(0).set(row.getCostA().copy());
                require(fluid.contents(menu.getSlot(2).getItem())==preview,"result preview");
                if(n%2==0){
                    menu.clicked(2,0,ClickType.PICKUP,buyer);
                    require(menu.getCarried().is(fluid)&&fluid.contents(menu.getCarried())==preview,"exact picked-up bottle");
                    menu.setCarried(ItemStack.EMPTY);
                }else{
                    buyer.getInventory().clearContent();menu.clicked(2,0,ClickType.QUICK_MOVE,buyer);
                    require(buyer.getInventory().items.stream().anyMatch(item->item.is(fluid)&&fluid.contents(item)==preview),"exact shift-click bottle");
                }
                require(row.getUses()==n+1 && menu.getSlot(0).getItem().isEmpty(),"one complete sale");
                seen.add(preview);
                int queued=fluid.contents(row.getResult());
                buyer.closeContainer();menu=open(rick,buyer);
                require(fluid.contents(menu.getOffers().get(i).getResult())==queued,"reopen keeps next bottle");
            }
            require(seen.size()>1,"successive sales must make fresh rolls");
            System.out.println("RICK_BOTTLE_SALES_PASS capacity="+fluid.capacity()+" sales=12 observed="+seen);
        }
        buyer.closeContainer();rick.discard();
    }

    private static CitadelMerchantMenu open(CitadelResident rick, ServerPlayer p) {
        require(rick.interact(p, InteractionHand.MAIN_HAND).consumesAction()
            && p.containerMenu instanceof CitadelMerchantMenu, "Actual resident interaction opens the vanilla merchant");
        return (CitadelMerchantMenu)p.containerMenu;
    }

    private static void purchase(ServerPlayer p, MerchantOffer row) {
        var menu = (CitadelMerchantMenu)p.containerMenu;
        menu.setSelectionHint(menu.getOffers().indexOf(row));
        menu.getSlot(0).set(row.getCostA().copy());
        menu.getSlot(1).set(row.getCostB().copy());
        require(menu.getSlot(2).hasItem(), "Native merchant result populated");
        menu.clicked(2, 0, ClickType.PICKUP, p);
        require(menu.getCarried().is(row.getResult().getItem()) && !menu.getSlot(0).hasItem() && !menu.getSlot(1).hasItem(),
            "Taking result delivers green gun and deducts both currencies");
    }

    private static ItemStack box(ItemStack stack) {
        var content = new ListTag();
        var encoded = stack.save(new CompoundTag());
        encoded.putByte("Slot", (byte)1);
        content.add(encoded);
        var box = new ItemStack(Items.BLUE_SHULKER_BOX);
        box.getOrCreateTagElement("BlockEntityTag").put("Items", content);
        return box;
    }

    private static CitadelResident residentUnchecked(ServerLevel world, UUID id) {
        try { return resident(world, id); }
        catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
    }

    private static CitadelResident resident(ServerLevel world, UUID id) throws ReflectiveOperationException {
        return resident(world, id, 17);
    }

    private static CitadelResident resident(ServerLevel world, UUID id, int seed) throws ReflectiveOperationException {
        var rick = CitadelResidents.RICK.get().create(world);
        rick.getRandom().setSeed(seed);
        var field = CitadelResident.class.getDeclaredField("fieldOrigin");
        field.setAccessible(true);
        field.set(rick, id);
        var born = CitadelResident.class.getDeclaredMethod("born", ServerLevel.class);
        born.setAccessible(true);
        born.invoke(rick, world);
        rick.moveTo(0.5, 120, 0.5, 0, 0);
        return rick;
    }

    private static ServerPlayer player(ServerLevel world, String name) {
        var p = new ServerPlayer(world.getServer(), world, new GameProfile(UUID.randomUUID(), name));
        p.moveTo(1, 120, 0.5, 0, 0);
        p.connection = new ServerGamePacketListenerImpl(world.getServer(), new Connection(PacketFlow.SERVERBOUND), p) {
            @Override public void send(Packet<?> packet) {}
            @Override public void send(Packet<?> packet, PacketSendListener listener) {}
        };
        return p;
    }

    private static void equipment(ServerLevel world, UUID id) throws Exception {
        var roll = Class.forName("cn.zzydd.ricktechnology.addon.citadel.resident.ResidentEnchantments")
            .getDeclaredMethod("roll", ItemStack.class, RandomGenerator.class);
        roll.setAccessible(true);
        Random random = new Random(1515);
        boolean treasure = false, curse = false, tool = false, axeDamage = false, pair = false;
        for (Item item : List.of(Items.IRON_SWORD, Items.IRON_AXE, Items.IRON_HELMET, Items.IRON_BOOTS)) {
            int hits = 0;
            for (int sample = 0; sample < 1200; sample++) {
                var stack = new ItemStack(item);
                if (!(boolean)roll.invoke(null, stack, random)) continue;
                hits++;
                var entries = EnchantmentHelper.getEnchantments(stack);
                require(entries.size() >= 1 && entries.size() <= 2, "One or two valid enchantments");
                var selected = new ArrayList<>(entries.keySet());
                if (entries.size() == 2) {
                    require(selected.get(0).isCompatibleWith(selected.get(1)), "Mutually compatible pair");
                    pair = true;
                }
                for (var e : entries.entrySet()) {
                    require(BuiltInRegistries.ENCHANTMENT.getKey(e.getKey()).getNamespace().equals("minecraft")
                        && e.getKey().canEnchant(stack) && e.getValue() >= e.getKey().getMinLevel()
                        && e.getValue() <= e.getKey().getMaxLevel(), "Vanilla anvil applicability and legal level");
                    treasure |= e.getKey().isTreasureOnly();
                    curse |= e.getKey().isCurse();
                    tool |= item == Items.IRON_AXE && e.getKey() == Enchantments.BLOCK_EFFICIENCY;
                    axeDamage |= item == Items.IRON_AXE && e.getKey() == Enchantments.SHARPNESS;
                }
            }
            require(hits > 270 && hits < 450, "Seeded independent rolls near 30% for " + item + " hits=" + hits);
        }
        require(treasure && curse && tool && axeDamage && pair, "Treasure, curse, axe tool/damage and two-enchantment draws");
        CitadelResident original = null;
        for (int seed = 0; seed < 100; seed++) {
            var candidate = resident(world, id, seed);
            if (candidate.getInventory().getItem(1).isEnchanted()) {
                original = candidate;
                break;
            }
            candidate.discard();
        }
        require(original != null, "An actual resident is born carrying enchanted melee gear");
        var melee = original.getInventory().getItem(1);
        var expected = melee.copy();
        var gearField = CitadelResident.class.getDeclaredField("gear");
        gearField.setAccessible(true);
        var gear = gearField.get(original);
        var equip = gear.getClass().getDeclaredMethod("equip", CitadelResident.class, int.class);
        equip.setAccessible(true);
        for (int slot : new int[]{1, 0, 1}) equip.invoke(gear, original, slot);
        require(original.getMainHandItem() == melee && ItemStack.matches(expected, melee), "Actual hand swaps retain the original enchanted stack");
        var boots = new ItemStack(Items.IRON_BOOTS);
        boots.enchant(Enchantments.FROST_WALKER, 2);
        original.setItemSlot(EquipmentSlot.FEET, boots);
        var replacement = CitadelResidents.RICK.get().create(world.getServer().overworld());
        replacement.restoreFrom(original);
        require(ItemStack.matches(boots, replacement.getItemBySlot(EquipmentSlot.FEET))
            && replacement.getMainHandItem() == melee && ItemStack.matches(expected, melee)
            && replacement.rescuePrice().equals(original.rescuePrice()), "Vanilla transfer preserves boots and birth price");
        replacement.discard();
        original.discard();
    }

    private static void gunFloor() {
        var zero = new Random(17) { @Override public int nextInt(int bound) { return 0; } };
        for (var entry : CitadelTradeCatalog.entries()) if (entry.resultKind() == CitadelTradeCatalog.ResultKind.PORTAL_GUN) {
            var price = CitadelTradePolicy.price(entry, 1, 0, CitadelTradeOffers::stackLimit);
            var gun = CitadelTradeOffers.create(price, zero).getResult();
            var tier = ((PortalGunItem)gun.getItem()).tier();
            require(PortalGunData.energy(gun) == tier.defaultOpenEnergyCost() && PortalGunData.fluid(gun) == 1
                && UpgradePower.canPayForShot(gun), "Natural green/yellow and rescue cover one actual opening");
        }
        require(PortalGunData.energy(ParallelChunkRules.greenGun(zero)) == 0, "Loot and Prime gift retain possible zero energy");
        var neutral = RescueTrade.birthPrice(1, 0);
        require(neutral.primaryCount() == 20 && neutral.secondaryCount() == 1
            && neutral.entry().primary().itemId().equals("minecraft:netherite_ingot")
            && neutral.entry().secondary().itemId().equals("minecraft:heart_of_the_sea"), "R07 exact base price");
    }

    private static void require(boolean value, String reason) {
        if (!value) throw new AssertionError(reason);
    }
}
