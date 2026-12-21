package cn.zzydd.ricktechnology.addon.parallel;

import cn.zzydd.ricktechnology.addon.api.CabinetFinds;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.ricktechnology.addon.parallel.theme.ParallelThemeTerrain;
import cn.zzydd.ricktechnology.addon.research.ResearchItems;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/** SmithResidence fills new template slices after ordinary chunk loot. InventorySnapshot
 * recognizes only the six plain keepsakes below, never the other contents of a drawer. */
final class ResidenceLoot {
    private enum Room {
        LAB(Items.GLASS_BOTTLE, Items.SLIME_BALL, Items.GLOWSTONE_DUST, Items.REDSTONE, Items.SPIDER_EYE,
                Items.AMETHYST_SHARD, Items.QUARTZ, Items.EXPERIENCE_BOTTLE),
        GARAGE(Items.IRON_NUGGET, Items.COPPER_INGOT, Items.LEVER, Items.REDSTONE, Items.GLASS_PANE,
                Items.TRIPWIRE_HOOK, Items.REPEATER, Items.FLINT),
        PANTRY(Items.BREAD, Items.COOKIE, Items.BAKED_POTATO, Items.APPLE, Items.BOWL, Items.DRIED_KELP,
                Items.CARROT, Items.HONEY_BOTTLE),
        LAUNDRY(Items.STRING, Items.LIGHT_BLUE_WOOL, Items.WHITE_CARPET, Items.LIGHT_GRAY_DYE,
                Items.LEATHER, Items.COAL, Items.GLASS_BOTTLE, Items.BLUE_DYE),
        FAMILY(Items.PAPER, Items.BOOK, Items.FEATHER, Items.MAP, Items.GLOW_INK_SAC, Items.FLOWER_POT),
        BEDROOM(Items.PAPER, Items.BOOK, Items.SNOWBALL, Items.COOKIE, Items.PINK_DYE, Items.BLUE_ORCHID,
                Items.SLIME_BALL, Items.INK_SAC),
        JUNK(Items.VINE, Items.MOSS_BLOCK, Items.MOSS_CARPET, Items.DEAD_BUSH, Items.ROTTEN_FLESH,
                Items.STICK, Items.POISONOUS_POTATO, Items.BONE_MEAL);

        final Item[] items;
        Room(Item... items) { this.items=items; }
    }

    private final long seed;
    private final UniverseCatalog.Theme theme;
    private int assigned, filled;

    ResidenceLoot(UUID universe, UniverseCatalog.Theme theme) {
        seed=universe.getMostSignificantBits() ^ Long.rotateLeft(universe.getLeastSignificantBits(),23);
        this.theme=theme;
    }

    int assigned() { return assigned; }
    int filled() { return filled; }

    void supply(StructureTemplate template,BlockPos origin,StructurePlaceSettings settings,LevelChunk chunk,boolean research) {
        // Read only the two template palettes, never all containers in the neighbourhood.
        // Room and seed use local coordinates so rotation, chunk order and resumption do not reroll.
        var local=new StructurePlaceSettings();
        for (var block : List.of(Blocks.CHEST,Blocks.BARREL)) {
            for (var info : template.filterBlocks(BlockPos.ZERO,local,block)) {
                BlockPos pos=StructureTemplate.calculateRelativePosition(settings,info.pos()).offset(origin);
                if (!settings.getBoundingBox().isInside(pos) || !vacant(info.nbt())
                        || !chunk.getBlockState(pos).is(block)) continue;
                if (chunk.getBlockEntity(pos) instanceof RandomizableContainerBlockEntity box)
                    supplyBox(box,info.pos(),block==Blocks.CHEST,research);
            }
        }
    }

    private static boolean vacant(CompoundTag data) {
        // isEmpty/getItem may unpack an existing loot table. Test serialized slots first.
        return data!=null && !data.contains("LootTable") && !ParallelRuinLoot.owns(data)
                && !data.contains(ContainerProvenance.KEY)
                && data.get("Items") instanceof ListTag items && items.isEmpty();
    }

    void supplyBox(RandomizableContainerBlockEntity box,BlockPos local,boolean chest) {
        supplyBox(box,local,chest,true);
    }

    private void supplyBox(RandomizableContainerBlockEntity box,BlockPos local,boolean chest,boolean research) {
        if (ContainerProvenance.origin(box)!=ContainerProvenance.Origin.UNKNOWN) return;
        var saved=box.saveWithFullMetadata();
        if (!vacant(saved)) return;
        var inventory=contents(local,chest,box.getContainerSize());
        if (research) researchBonus(inventory,local);
        if(local.equals(GARAGE_ERASER)){
            var shell=CabinetFinds.roll(CabinetFinds.Source.GARAGE,seed^0x484f555345L);
            if(!shell.isEmpty())put(inventory,shell,new Random(seed^0x4752414745L));
        }
        if (inventory.stream().anyMatch(item->!item.isEmpty())) {
            ContainerHelper.saveAllItems(saved,inventory);
            box.load(saved);
            filled++;
        }
        // Mark even an empty roll. A later deposit still promotes NATURAL to PLAYER.
        ContainerProvenance.natural(box);
        assigned++;
    }

    // These four exact drawers each receive one independent draw per house, including drawers
    // whose ordinary contents rolled empty. The existing room, keepsake and aether rolls do not move.
    private static final BlockPos LAB_ERASER = new BlockPos(15,1,45), GARAGE_ERASER = new BlockPos(16,9,36);
    private static final BlockPos LAB_NOTE = new BlockPos(13,1,45), BEDROOM_NOTE = new BlockPos(44,16,54);

    static int researchChance(BlockPos pos) {
        if (pos.equals(LAB_ERASER)) return 45;
        if (pos.equals(GARAGE_ERASER)) return 15;
        if (pos.equals(LAB_NOTE)) return 25;
        if (pos.equals(BEDROOM_NOTE)) return 10;
        return 0;
    }

    private void researchBonus(NonNullList<ItemStack> inventory,BlockPos pos) {
        int chance=researchChance(pos);
        if (chance==0) return;
        var random=new Random(ParallelThemeTerrain.mix(seed ^ pos.asLong() ^ 0x5245534541524348L));
        if (random.nextInt(100)>=chance) return;
        var item=pos.equals(LAB_NOTE)||pos.equals(BEDROOM_NOTE)
                ? ResearchItems.note(random.nextInt(3)) : ResearchItems.eraser();
        put(inventory,item,random);
    }

    private static Room room(BlockPos p) {
        if (p.getY()<8) return Room.LAB;
        if (p.getY()>=16) return Room.BEDROOM;
        if (p.getX()>24) return Room.FAMILY;
        if (p.getX()<24) return Room.GARAGE;
        return p.getZ()<=42?Room.PANTRY:Room.LAUNDRY;
    }

    NonNullList<ItemStack> contents(BlockPos pos,boolean chest,int size) {
        var inventory=NonNullList.withSize(size,ItemStack.EMPTY);
        var random=new Random(ParallelThemeTerrain.mix(seed ^ pos.asLong() ^ 0x534d4954484c4f4fL));
        int roll=random.nextInt(100);
        int empty=chest ? 10 : switch(theme) {case PRISTINE->25; case WAR->30; case DERELICT->35;};
        if (roll<empty) return inventory;
        int junk=chest ? 10 : switch(theme) {case PRISTINE->15; case WAR->25; case DERELICT->35;};
        Room room=roll<empty+junk?Room.JUNK:room(pos);
        int count=room==Room.JUNK?1+random.nextInt(2):chest?2+random.nextInt(2):1+random.nextInt(3);
        Item[] pool=room.items.clone();
        for (int i=0;i<count;i++) {
            int pick=i+random.nextInt(pool.length-i);
            Item item=pool[pick];pool[pick]=pool[i];
            int amount=item==Items.REDSTONE || item==Items.IRON_NUGGET || item==Items.STRING
                    || item==Items.COOKIE || item==Items.VINE ? 1+random.nextInt(3) : 1;
            put(inventory,new ItemStack(item,amount),random);
        }
        // Low-tier samples only. These domestic cupboards are not a second ruin reward roll.
        if (room==Room.LAB && random.nextInt(4)==0) put(inventory,new ItemStack(ModItems.AETHER.get()),random);
        if (room==Room.GARAGE && random.nextInt(6)==0) put(inventory,new ItemStack(ModItems.RAW_AETHER.get()),random);
        if (room!=Room.JUNK && random.nextInt(100)<(chest?55:30)) {
            ItemStack keepsake=keepsake(pos);
            if (!keepsake.isEmpty()) put(inventory,keepsake,random);
        }
        return inventory;
    }

    private record Keepsake(BlockPos drawer,Item item,CompoundTag tag) {
        Keepsake(int x,int y,int z,Item item,String key) {
            this(new BlockPos(x,y,z),item,new ItemStack(item)
                    .setHoverName(Component.translatable("item.rick_technology_addon.smith."+key)).getTag());
        }
        ItemStack create() {
            var stack=new ItemStack(item);
            stack.setTag(tag.copy());
            return stack;
        }
    }
    private static final List<Keepsake> KEEPSAKES=List.of(
            new Keepsake(22,1,45,Items.GLASS_BOTTLE,"sample"),
            new Keepsake(14,9,36,Items.TRIPWIRE_HOOK,"key"),
            new Keepsake(24,12,41,Items.PAPER,"groceries"),
            new Keepsake(24,9,49,Items.PAPER,"sock"),
            new Keepsake(45,11,39,Items.PAPER,"resume"),
            new Keepsake(44,16,53,Items.PAPER,"absence"));

    private static ItemStack keepsake(BlockPos pos) {
        for(var sample:KEEPSAKES)if(sample.drawer().equals(pos))return sample.create();
        return ItemStack.EMPTY;
    }

    static boolean isKeepsake(ItemStack stack) {
        // Compare the original serialized translatable name and the entire tag. Reading a
        // rendered name would accept anvils, arguments, extra lore or unrelated valuables.
        // These old vanilla items have no provenance token. An identical plain copy qualifies.
        if(!stack.hasCustomHoverName())return false;
        for(var sample:KEEPSAKES) {
            if(stack.is(sample.item())&&sample.tag().equals(stack.getTag()))
                return !stack.save(new CompoundTag()).contains("ForgeCaps");
        }
        return false;
    }

    private static void put(NonNullList<ItemStack> inventory,ItemStack item,Random random) {
        int start=random.nextInt(inventory.size());
        for (int i=0;i<inventory.size();i++) {
            int slot=(start+i)%inventory.size();
            if (inventory.get(slot).isEmpty()) { inventory.set(slot,item);return; }
        }
    }
}
