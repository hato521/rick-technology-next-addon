package cn.zzydd.ricktechnology.addon.phase;

import com.mojang.serialization.Lifecycle;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.damagesource.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.*;
import net.minecraftforge.event.VanillaGameEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

/** Real Forge events and native damage keys; no live world/client is claimed. */
public final class VoidPolicyTest {
    private static final class Player extends ServerPlayer implements VoidAccess {
        byte mode;ItemStack main,off;boolean hungry;int useStarts;
        private Player(){super(null,null,null);}
        @Override public BlockPos blockPosition(){return BlockPos.ZERO;}
        @Override public ItemStack getItemInHand(InteractionHand hand){return hand==InteractionHand.MAIN_HAND?main:off;}
        @Override public boolean canEat(boolean alwaysEat){return hungry||alwaysEat;}
        @Override public void startUsingItem(InteractionHand hand){useStarts++;}
        public byte rtaddon$voidMode(){return mode;}public void rtaddon$voidMode(byte v){mode=v;}
        public boolean rtaddon$voidBound(){return false;}public void rtaddon$voidBound(boolean v){}
        public int rtaddon$voidDepth(){return 8;}public void rtaddon$voidDepth(int v){}
        public boolean rtaddon$voidBreaking(){return false;}public void rtaddon$voidBreaking(boolean v){}
        public Vec3 rtaddon$voidOrigin(){return null;}public void rtaddon$voidOrigin(Vec3 v){}
        public void rtaddon$voidSpeed(PhaseSpeedSample value){}
        public double rtaddon$voidReduction(){return 0;}
        public boolean rtaddon$voidWall(){return false;}public void rtaddon$voidWall(boolean v){}
        public boolean rtaddon$voidRecovery(){return false;}public void rtaddon$voidRecovery(boolean v){}
    }
    public static void verify(sun.misc.Unsafe unsafe,Item gun)throws Exception{
        Player player=(Player)unsafe.allocateInstance(Player.class);player.mode=VoidState.ACTIVE;player.main=new ItemStack(gun);player.off=ItemStack.EMPTY;
        var item=new PlayerInteractEvent.RightClickItem(player,InteractionHand.MAIN_HAND);
        VoidEvents.useItem(item);assert !item.isCanceled():"Main-hand gun may run its native panel use";
        var hit=new BlockHitResult(Vec3.ZERO,Direction.UP,BlockPos.ZERO,false);
        var block=new PlayerInteractEvent.RightClickBlock(player,InteractionHand.MAIN_HAND,BlockPos.ZERO,hit);
        VoidEvents.useBlock(block);assert block.isCanceled()&&block.getCancellationResult()==InteractionResult.PASS;
        assert block.getUseBlock()==net.minecraftforge.eventbus.api.Event.Result.DENY:"World block is never used";
        var entity=new PlayerInteractEvent.EntityInteract(player,InteractionHand.MAIN_HAND,player);
        VoidEvents.interact(entity);assert entity.isCanceled()&&entity.getCancellationResult()==InteractionResult.PASS;
        var specific=new PlayerInteractEvent.EntityInteractSpecific(player,InteractionHand.MAIN_HAND,player,Vec3.ZERO);
        VoidEvents.interactAt(specific);assert specific.isCanceled()&&specific.getCancellationResult()==InteractionResult.PASS;
        for(InteractionHand hand:InteractionHand.values()) {
            for(Item consumable:new Item[]{Items.APPLE,Items.GOLDEN_APPLE,Items.CHORUS_FRUIT,Items.SWEET_BERRIES,
                    Items.POTION,Items.MILK_BUCKET,Items.HONEY_BOTTLE,Items.MUSHROOM_STEW,Items.SUSPICIOUS_STEW}) {
                setHand(player,hand,consumable);player.hungry=true;int before=player.useStarts;
                item=new PlayerInteractEvent.RightClickItem(player,hand);
                VoidEvents.useItem(item);assert !item.isCanceled():consumable+" must permit personal consumption";
                worldUse(player,hand,hit,InteractionResult.PASS);
                assert player.useStarts==before:"Forge policy must never call Item.use itself";
                assert consumable.use(null,player,hand).getResult().consumesAction();
                assert player.useStarts==before+1:"The native item path starts use exactly once";
            }
            for(Item external:new Item[]{Items.SPLASH_POTION,Items.LINGERING_POTION,Items.BOW,Items.CROSSBOW,
                    Items.TRIDENT,Items.SHIELD,Items.WATER_BUCKET,Items.BUCKET,Items.GLASS_BOTTLE,
                    Items.ENDER_PEARL,Items.SNOWBALL,Items.EGG,Items.EXPERIENCE_BOTTLE,Items.OAK_BOAT,Items.STONE}) {
                setHand(player,hand,external);
                item=new PlayerInteractEvent.RightClickItem(player,hand);
                VoidEvents.useItem(item);assert item.isCanceled()&&item.getCancellationResult()==InteractionResult.FAIL:external;
                worldUse(player,hand,hit,InteractionResult.FAIL);
            }
        }
        // PotionItem's block operation can turn dirt into mud. Even an allowed drinking item
        // may never run useOn/entity interaction while looking at the world.
        assert new ItemStack(Items.SPLASH_POTION).getUseAnimation()==UseAnim.DRINK;
        assert new ItemStack(Items.LINGERING_POTION).getUseAnimation()==UseAnim.DRINK;
        for(Item main:new Item[]{Items.AIR,Items.STICK,Items.SPLASH_POTION}) {
            player.main=new ItemStack(main);player.off=new ItemStack(Items.APPLE);
            worldUse(player,InteractionHand.MAIN_HAND,hit,InteractionResult.PASS);
            item=new PlayerInteractEvent.RightClickItem(player,InteractionHand.MAIN_HAND);
            VoidEvents.useItem(item);
            assert item.isCanceled()&&item.getCancellationResult()==InteractionResult.PASS:"Skip blocked/empty main hand without using it, then try offhand";
            item=new PlayerInteractEvent.RightClickItem(player,InteractionHand.OFF_HAND);
            VoidEvents.useItem(item);assert !item.isCanceled():"Main-hand fallback reaches personal offhand use";
        }
        player.main=new ItemStack(Items.APPLE);player.hungry=false;int before=player.useStarts;
        assert Items.APPLE.use(null,player,InteractionHand.MAIN_HAND).getResult()==InteractionResult.FAIL;
        assert player.useStarts==before:"Native hunger eligibility still controls consumption";
        var attack=new AttackEntityEvent(player,player);VoidEvents.attackEntity(attack);assert attack.isCanceled();
        player.off=new ItemStack(gun);
        item=new PlayerInteractEvent.RightClickItem(player,InteractionHand.OFF_HAND);VoidEvents.useItem(item);assert item.isCanceled();
        for(GameEvent event:new GameEvent[]{GameEvent.EAT,GameEvent.DRINK,GameEvent.ITEM_INTERACT_START,GameEvent.ITEM_INTERACT_FINISH,GameEvent.TELEPORT}) {
            var vibration=new VanillaGameEvent(null,event,Vec3.ZERO,GameEvent.Context.of(player));
            VoidEvents.selfUseVibration(vibration);assert vibration.isCanceled():"Self-use must not notify sculk listeners";
            vibration=new VanillaGameEvent(null,event,Vec3.ZERO,GameEvent.Context.of((net.minecraft.world.entity.Entity)null));
            VoidEvents.selfUseVibration(vibration);assert !vibration.isCanceled():"Other event sources are untouched";
        }
        var unrelated=new VanillaGameEvent(null,GameEvent.BLOCK_DESTROY,Vec3.ZERO,GameEvent.Context.of(player));
        VoidEvents.selfUseVibration(unrelated);assert !unrelated.isCanceled():"Do not change the configured breaking policy";
        var damage=new MappedRegistry<DamageType>(Registries.DAMAGE_TYPE,Lifecycle.stable());
        Registry.register(damage,DamageTypes.GENERIC_KILL,new DamageType("genericKill",0));
        Registry.register(damage,DamageTypes.FELL_OUT_OF_WORLD,new DamageType("outOfWorld",0));
        var kill=new DamageSource(damage.getHolderOrThrow(DamageTypes.GENERIC_KILL));
        var voidDamage=new DamageSource(damage.getHolderOrThrow(DamageTypes.FELL_OUT_OF_WORLD));
        assert !VoidState.protectedFrom(player,kill)&&VoidState.protectedFrom(player,voidDamage);
        player.mode=VoidState.OFF;
        assert !VoidState.protectedFrom(player,voidDamage);
        item=new PlayerInteractEvent.RightClickItem(player,InteractionHand.MAIN_HAND);
        VoidEvents.useItem(item);assert !item.isCanceled():"Exit immediately restores native item policy";
        player.main=new ItemStack(Items.SPLASH_POTION);
        item=new PlayerInteractEvent.RightClickItem(player,InteractionHand.MAIN_HAND);VoidEvents.useItem(item);assert !item.isCanceled();
        var vibration=new VanillaGameEvent(null,GameEvent.EAT,Vec3.ZERO,GameEvent.Context.of(player));
        VoidEvents.selfUseVibration(vibration);assert !vibration.isCanceled();
        System.out.println("PASS void policy: main/offhand food/drink/milk/honey/stew permit native once-only consumption and hunger eligibility; block/entity operations remain canceled with PASS fallback; throwable potions (despite DRINK animation), weapons/buckets/throwables/shield denied; self-consumption vibrations isolated from sculk; main-hand native gun panel, attack prohibition and OFF restoration preserved; generic_kill bypasses while environmental void damage remains immune");
    }
    private static void setHand(Player player,InteractionHand hand,Item item){
        player.main=hand==InteractionHand.MAIN_HAND?new ItemStack(item):ItemStack.EMPTY;
        player.off=hand==InteractionHand.OFF_HAND?new ItemStack(item):ItemStack.EMPTY;
    }
    private static void worldUse(Player player,InteractionHand hand,BlockHitResult hit,InteractionResult result){
        var block=new PlayerInteractEvent.RightClickBlock(player,hand,BlockPos.ZERO,hit);
        VoidEvents.useBlock(block);assert block.isCanceled()&&block.getCancellationResult()==result;
        assert block.getUseBlock()==net.minecraftforge.eventbus.api.Event.Result.DENY;
        assert block.getUseItem()==net.minecraftforge.eventbus.api.Event.Result.DENY:"No useOn; only the separate native Item.use fallback";
        var entity=new PlayerInteractEvent.EntityInteract(player,hand,player);
        VoidEvents.interact(entity);assert entity.isCanceled()&&entity.getCancellationResult()==result;
        var specific=new PlayerInteractEvent.EntityInteractSpecific(player,hand,player,Vec3.ZERO);
        VoidEvents.interactAt(specific);assert specific.isCanceled()&&specific.getCancellationResult()==result;
    }
}
