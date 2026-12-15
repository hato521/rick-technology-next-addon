package cn.zzydd.ricktechnology.addon.research;

import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradePolicy;
import cn.zzydd.ricktechnology.addon.upgrade.UpgradeRegistry;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.*;

/** Plain oriented block, no block entity. The world registry owns the real terminal location. */
public final class ResearchItems {
    private static final DeferredRegister<Block> BLOCKS=DeferredRegister.create(ForgeRegistries.BLOCKS,RickTechnologyAddon.ID);
    private static final RegistryObject<Block> TERMINAL=BLOCKS.register("research_terminal",Terminal::new);
    private static final RegistryObject<Item> DEVICE=UpgradeRegistry.ITEMS.register("research_terminal",
            ()->new BlockItem(TERMINAL.get(),new Item.Properties()));
    public static final RegistryObject<Item> ERASER=UpgradeRegistry.ITEMS.register("memory_eraser",Eraser::new);
    private static final RegistryObject<Item> NOTE=UpgradeRegistry.ITEMS.register("research_record",Notebook::new);
    private ResearchItems(){}
    public static void register(IEventBus bus){BLOCKS.register(bus);bus.addListener(ResearchItems::items);}
    private static void items(BuildCreativeModeTabContentsEvent event){
        if(!event.getTabKey().location().equals(new net.minecraft.resources.ResourceLocation("rick_technology","main")))return;
        event.accept(DEVICE);event.accept(ERASER);
        for(int i=0;i<3;i++)event.accept(note(i));
    }
    public static BlockState terminal(Direction facing){
        return TERMINAL.get().defaultBlockState().setValue(HorizontalDirectionalBlock.FACING,facing);
    }
    public static ItemStack eraser(){return new ItemStack(ERASER.get());}
    public static MerchantOffer offer(double multiplier){
        var price=new ItemStack(Items.DIAMOND,Math.max(1,(int)Math.round(6*multiplier)));
        return new MerchantOffer(price,ItemStack.EMPTY,eraser(),3,0,CitadelTradePolicy.REPUTATION_MULTIPLIER);
    }
    public static ItemStack note(int index){
        var stack=new ItemStack(NOTE.get());
        stack.getOrCreateTag().putInt("Entry",Math.floorMod(index,3));return stack;
    }
    static final class Terminal extends HorizontalDirectionalBlock {
        private static final VoxelShape SHAPE=Block.box(1,0,1,15,15,15);
        Terminal(){
            super(BlockBehaviour.Properties.of().strength(3.5f,6).noOcclusion().sound(SoundType.METAL).lightLevel(s->10));
            registerDefaultState(stateDefinition.any().setValue(FACING,Direction.NORTH));
        }
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){b.add(FACING);}
        @Override public BlockState getStateForPlacement(BlockPlaceContext c){return terminal(c.getHorizontalDirection().getOpposite());}
        @Override public VoxelShape getShape(BlockState s,BlockGetter world,BlockPos pos,CollisionContext c){return SHAPE;}
        @Override public BlockState rotate(BlockState s,Rotation rotation){return s.setValue(FACING,rotation.rotate(s.getValue(FACING)));}
        @Override public BlockState mirror(BlockState s,Mirror mirror){return rotate(s,mirror.getRotation(s.getValue(FACING)));}
        @Override public InteractionResult use(BlockState s,Level level,BlockPos pos,Player player,InteractionHand hand,BlockHitResult hit){
            if(player instanceof ServerPlayer p)Research.terminal(p,pos);
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
    }
    static final class Eraser extends Item {
        Eraser(){super(new Properties().stacksTo(16).rarity(Rarity.UNCOMMON));}
        @Override public InteractionResultHolder<ItemStack> use(Level level,Player player,InteractionHand hand){
            if(player instanceof ServerPlayer p)Research.erase(p,hand);
            return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand),level.isClientSide);
        }
        @Override public void appendHoverText(ItemStack stack,Level level,List<Component> lines,TooltipFlag flag){
            lines.add(Component.translatable("research.rt.eraser.use").withStyle(ChatFormatting.AQUA));
            lines.add(Component.translatable("research.rt.eraser.tip").withStyle(ChatFormatting.GRAY,ChatFormatting.ITALIC));
        }
    }
    static final class Notebook extends Item {
        Notebook(){super(new Properties().stacksTo(1));}
        private int index(ItemStack item){return item.hasTag()?Math.floorMod(item.getTag().getInt("Entry"),3):0;}
        @Override public Component getName(ItemStack item){
            return Component.translatable("research.rt.record",index(item)+1);
        }
        @Override public InteractionResultHolder<ItemStack> use(Level level,Player player,InteractionHand hand){
            var stack=player.getItemInHand(hand);
            if(level.isClientSide)cn.zzydd.ricktechnology.addon.client.ResearchScreen.book(index(stack));
            return InteractionResultHolder.sidedSuccess(stack,level.isClientSide);
        }
        @Override public void appendHoverText(ItemStack stack,Level level,List<Component> lines,TooltipFlag flag){
            lines.add(Component.translatable("research.rt.read").withStyle(ChatFormatting.GRAY));
        }
    }
}
