package cn.zzydd.ricktechnology.addon.citadel.recovery;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.citadel.map.CitadelMap;
import cn.zzydd.ricktechnology.addon.citadel.map.ReturnSites.Site;
import cn.zzydd.ricktechnology.addon.parallel.ParallelChunkState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.extensions.IForgeBlockEntity;

import java.util.Arrays;

/** World mutations are confined to the server thread and to already prepared chunks. */
final class ReturnPlacement {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    private ReturnPlacement() {}

    private static Component title() {
        return Component.translatableWithFallback("container.rick_technology_addon.citadel_return_barrel", "Emergency Fare");
    }

    private static SignText text() {
        return new SignText().setMessage(1, title()).setMessage(2,
            Component.translatableWithFallback("block.rick_technology_addon.citadel_return_iron", "Return Iron"));
    }

    private static BlockState board(Site site) {
        return Blocks.SPRUCE_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, site.facing());
    }

    private static boolean matches(IForgeBlockEntity entity, ReturnLedger record) {
        String key = record.legacy() ? ReturnLedger.OLD : ReturnLedger.KEY;
        var identity = entity.getPersistentData();
        return identity.hasUUID(key) && identity.getUUID(key).equals(record.id());
    }

    static BarrelBlockEntity owned(LevelChunk chunk, ReturnLedger record) {
        var pos = record.site().barrel();
        if (!chunk.getBlockState(pos).is(Blocks.BARREL)
            || !(chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK) instanceof BarrelBlockEntity barrel)) return null;
        return matches((IForgeBlockEntity) barrel, record) ? barrel : null;
    }

    private static boolean ownedSign(LevelChunk chunk, ReturnLedger record) {
        var pos = record.site().barrel().above();
        var state = chunk.getBlockState(pos);
        if (!(state.getBlock() instanceof WallSignBlock)
            || !(chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK) instanceof SignBlockEntity sign)) return false;
        if (!record.legacy()) return matches((IForgeBlockEntity) sign, record);
        // LEGACY_RETURN_BARREL_V1: v1 did not stamp signs. Require the exact two faces,
        // material, orientation and wax, never remove a player's sign by position alone.
        return state == Blocks.DARK_OAK_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, record.site().facing())
            && sign.isWaxed() && same(sign.getFrontText(), text().setColor(DyeColor.YELLOW).setHasGlowingText(true))
            && same(sign.getBackText(), new SignText());
    }

    private static boolean same(SignText left, SignText right) {
        return left.getColor() == right.getColor() && left.hasGlowingText() == right.hasGlowingText()
            && Arrays.equals(left.getMessages(false), right.getMessages(false))
            && Arrays.equals(left.getMessages(true), right.getMessages(true));
    }

    static boolean protectedOverlay(LevelChunk chunk, BlockPos pos, BlockState actual) {
        if (!actual.is(Blocks.BARREL) && !(actual.getBlock() instanceof WallSignBlock)) return false;
        var state = ParallelChunkState.state(chunk);
        if (!state.contains(ReturnLedger.KEY) && !state.contains(ReturnLedger.OLD)) return false;
        var record = ReturnLedger.read(chunk);
        if (record == null || record.moving()) return false;
        var barrel = record.site().barrel();
        return pos.equals(barrel) && owned(chunk, record) != null || pos.equals(barrel.above()) && ownedSign(chunk, record);
    }

    static boolean busy(ServerLevel city, LevelChunk chunk, ReturnLedger record) {
        var barrel = owned(chunk, record);
        // A saved OPEN flag can outlive its owner. Only live menus block structural recovery.
        return barrel != null && city.players().stream().anyMatch(p ->
            p.containerMenu instanceof ChestMenu menu && menu.getContainer() == barrel);
    }

    private static LevelChunk loaded(ServerLevel city, BlockPos pos) {
        return city.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static boolean clean(ServerLevel city, RecoveryData data, BlockPos pos) {
        var dirty = data.dirty.get(ChunkPos.asLong(pos));
        return (dirty == null || !dirty.get(CitadelRecovery.cell(city, pos))) && !city.isOutsideBuildHeight(pos)
            && city.getWorldBorder().isWithinBounds(pos) && CitadelMap.contains(pos);
    }

    private static boolean empty(ServerLevel city, RecoveryData data, BlockPos pos) {
        var chunk = loaded(city, pos);
        return chunk != null && clean(city, data, pos) && CitadelMap.baseline(pos).is(Blocks.AIR)
            && chunk.getBlockState(pos).is(Blocks.AIR) && !chunk.getBlockEntities().containsKey(pos)
            && chunk.getBlockEntityNbt(pos) == null;
    }

    private static boolean support(ServerLevel city, RecoveryData data, BlockPos pos, Direction face) {
        var chunk = loaded(city, pos);
        if (chunk == null || !clean(city, data, pos)) return false;
        var state = chunk.getBlockState(pos);
        return state == CitadelMap.baseline(pos) && state.isFaceSturdy(city, pos, face);
    }

    static boolean safe(ServerLevel city, RecoveryData data, Site site, ReturnLedger restoring) {
        var pos = site.barrel();
        var front = site.approach();
        var sign = pos.above();
        if (CitadelMap.district(pos) != site.dome()
            || !support(city, data, sign.relative(site.facing().getOpposite()), site.facing())
            || !board(site).canSurvive(city, sign)
            || !support(city, data, pos.below(), Direction.UP) || !support(city, data, front.below(), Direction.UP)
            || !empty(city, data, front) || !empty(city, data, front.above())) return false;
        var chunk = loaded(city, pos);
        if (chunk == null) return false;
        boolean barrelHere = restoring != null && owned(chunk, restoring) != null;
        boolean signHere = restoring != null && ownedSign(chunk, restoring);
        if (!barrelHere && !empty(city, data, pos) || !signHere && !empty(city, data, sign)) return false;
        var volume = new AABB(pos).expandTowards(0, 1, 0);
        if (restoring == null) volume = volume.minmax(new AABB(front).expandTowards(0, 1, 0));
        return city.getEntities((Entity) null, volume, entity -> !entity.isRemoved()).isEmpty();
    }

    static CompoundTag take(CitadelRecovery owner, ServerLevel city, RecoveryData data, LevelChunk chunk, ReturnLedger record) {
        if (record == null) return new CompoundTag();
        var pos = record.site().barrel();
        var barrel = owned(chunk, record);
        var cargo = new CompoundTag();
        if (barrel != null) {
            cargo = barrel.saveWithoutMetadata().copy();
            if (cargo.contains("LootTable")) throw new IllegalStateException("Unexpected return barrel loot table");
            // Refuse a lossy third-party inventory codec before touching the original.
            var check = new BarrelBlockEntity(pos, chunk.getBlockState(pos));
            check.load(cargo.copy());
            for (int i = 0; i < barrel.getContainerSize(); i++) {
                if (!ItemStack.matches(barrel.getItem(i), check.getItem(i))) {
                    throw new IllegalStateException("Cannot preserve return barrel slot " + i);
                }
            }
            // Vanilla BarrelBlock.onRemove otherwise drops the contents even with SUPPRESS_DROPS.
            barrel.clearContent();
            if (!owner.replace(city, pos, chunk.getBlockState(pos), Blocks.AIR.defaultBlockState(), FLAGS)) {
                barrel.load(cargo);
                barrel.setChanged();
                throw new IllegalStateException("Cannot retire return barrel");
            }
        }
        if (ownedSign(chunk, record) && (!record.legacy() || clean(city, data, pos.above()))) {
            owner.replace(city, pos.above(), chunk.getBlockState(pos.above()), Blocks.AIR.defaultBlockState(), FLAGS);
        }
        return cargo;
    }

    static BarrelBlockEntity install(CitadelRecovery owner, ServerLevel city, LevelChunk chunk, ReturnLedger record) {
        var pos = record.site().barrel();
        var barrel = owned(chunk, record);
        if (!ownedSign(chunk, record)) {
            if (!owner.replace(city, pos.above(), Blocks.AIR.defaultBlockState(), board(record.site()), FLAGS)
                || !(chunk.getBlockEntity(pos.above()) instanceof SignBlockEntity sign)) {
                throw new IllegalStateException("Cannot place return sign");
            }
            ((IForgeBlockEntity) sign).getPersistentData().putUUID(ReturnLedger.KEY, record.id());
            sign.setText(text(), true);
            sign.setWaxed(true);
            sign.setChanged();
        }
        if (barrel != null) return barrel;
        var state = Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, record.site().facing());
        if (!owner.replace(city, pos, Blocks.AIR.defaultBlockState(), state, FLAGS)
            || !(chunk.getBlockEntity(pos) instanceof BarrelBlockEntity installed)) {
            throw new IllegalStateException("Cannot place return barrel");
        }
        if (record.moving()) installed.load(record.cargo().copy());
        var marker = ((IForgeBlockEntity) installed).getPersistentData();
        marker.remove(ReturnLedger.OLD);
        marker.putUUID(ReturnLedger.KEY, record.id());
        installed.setCustomName(title());
        installed.setChanged();
        return installed;
    }

    static boolean complete(LevelChunk chunk, ReturnLedger record) {
        return owned(chunk, record) != null && ownedSign(chunk, record);
    }

    /** In the same chunk as the actual inventory. A full barrel postpones the entire difference. */
    static ReturnLedger fund(LevelChunk chunk, ReturnLedger record, BarrelBlockEntity barrel, int price) {
        if (record.reset() == record.placed() && price <= record.funded()) return record;
        var iron = new ItemStack(Items.IRON_INGOT);
        int limit = Math.min(64, Math.min(barrel.getMaxStackSize(), iron.getMaxStackSize()));
        int present = 0, space = 0;
        for (int i = 0; i < barrel.getContainerSize(); i++) {
            ItemStack stack = barrel.getItem(i);
            if (stack.isEmpty()) space += limit;
            else if (ItemStack.isSameItemSameTags(iron, stack)) {
                present += Math.min(price - present, stack.getCount());
                space += Math.max(0, limit - stack.getCount());
            }
        }
        var grant = ReturnStock.plan(record.reset(), record.placed(), record.funded(), price, present, space);
        if (grant == null) {
            Diagnostics.warn("CITADEL_RETURN_BARREL_SKIPPED", "reason", "no-space", "pos", record.site().barrel(),
                "price", price, "space", space);
            return null;
        }
        var credited = record.credit(grant.funded());
        credited.write(chunk);
        int left = grant.add();
        for (int i = 0; left > 0 && i < barrel.getContainerSize(); i++) {
            ItemStack stack = barrel.getItem(i);
            if (!stack.isEmpty() && !ItemStack.isSameItemSameTags(iron, stack)) continue;
            int amount = Math.min(left, limit - stack.getCount());
            if (amount <= 0) continue;
            if (stack.isEmpty()) barrel.setItem(i, new ItemStack(Items.IRON_INGOT, amount));
            else stack.grow(amount);
            left -= amount;
        }
        barrel.setChanged();
        Diagnostics.info("CITADEL_RETURN_BARREL", "pos", record.site().barrel(), "reset", record.placed(),
            "price", price, "present", present, "added", grant.add() - left);
        return credited;
    }
}
