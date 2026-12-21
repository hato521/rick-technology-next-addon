package cn.zzydd.ricktechnology.addon.citadel.resident;

import cn.zzydd.ricktechnology.addon.citadel.trade.RescueTrade;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradeOffers;
import net.minecraft.world.item.trading.MerchantOffers;
import cn.zzydd.ricktechnology.addon.citadel.trade.CitadelTradePolicy;
import cn.zzydd.ricktechnology.addon.config.AddonConfig;
import cn.zzydd.ricktechnology.addon.config.CitadelOptions;
import cn.zzydd.ricktechnology.addon.phase.VoidState;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.Random;
import java.util.UUID;

public final class CitadelResident extends AbstractVillager implements VoidState.PhasedMob {
    private static final Component NAME = Component.literal("rick");
    private static final EntityDataAccessor<Integer> SKIN = SynchedEntityData.defineId(CitadelResident.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> PHASED = SynchedEntityData.defineId(CitadelResident.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> AIMING = SynchedEntityData.defineId(CitadelResident.class, EntityDataSerializers.BOOLEAN);
    // Tracking clients reconstruct the two-hand setup and release from one server timestamp.
    private static final EntityDataAccessor<Long> PASSAGE_START = SynchedEntityData.defineId(CitadelResident.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> FLOOR_ENTRY = SynchedEntityData.defineId(CitadelResident.class, EntityDataSerializers.LONG);

    final ResidentSecurity security = new ResidentSecurity();
    final ResidentJourney journey = new ResidentJourney();
    final ResidentEscape escape = new ResidentEscape();
    final ResidentMind mind = new ResidentMind();
    final ResidentVoice voice = new ResidentVoice();
    ResidentGear gear;
    // FieldResidents owns each live group; the entity keeps its birth universe across real transfers.
    UUID fieldOrigin;
    FieldResidents.Group fieldGroup;
    public boolean isFieldResident() { return fieldOrigin != null; }
    public boolean losePhasedTarget(ServerPlayer player) { return mind.losePhasedTarget(this, player); }
    boolean atHome(ServerLevel level) {
        return isFieldResident() ? fieldOrigin.equals(cn.zzydd.ricktechnology.addon.parallel.WorldMountAdapter.mountedId(level))
            : CitadelResidents.inCity(level);
    }
    private boolean available(ServerLevel level) {
        return isFieldResident() ? atHome(level) : CitadelResidents.open(level);
    }
    private boolean born;
    private int districtAtBirth = -1;
    private int tradePercent;
    // Orders and live endpoints have different lifetimes. The base finishes payment
    // before the pair finishes closing. Keep each buyer's two real endpoints until
    // removal, including cancellation and timeout. Residents and links are noSave.
    private int passageRequests;
    private final java.util.Set<cn.zzydd.mcmod.rick_technology.portal.PortalEntity> serviceDoors=new java.util.HashSet<>();
    void trackPassage(cn.zzydd.mcmod.rick_technology.portal.PortalEntity endpoint){serviceDoors.add(endpoint);}
    void releaseOrder(){if(passageRequests>0)passageRequests--;}
    private boolean awaitingPassage() {
        if(!serviceDoors.isEmpty())serviceDoors.removeIf(Entity::isRemoved);
        return passageRequests>0||!serviceDoors.isEmpty();
    }
    int pricePercent() { return tradePercent; }
    private int idleRemaining;
    private boolean canEscape;
    private boolean phaseEscape;
    private CitadelMerchantMenu tradeMenu;
    private CitadelTradePolicy.PricedOffer rescueTrade;

    public CitadelTradePolicy.PricedOffer rescuePrice() { return rescueTrade; }

    /** An unqualified teammate may already be browsing when their own timer matures. */
    public void refreshBuyerOffers(ServerPlayer buyer) {
        if (!ownsTrade(buyer, tradeMenu)) return;
        var view = RescueTrade.view(this, buyer, super.getOffers());
        CitadelTradeOffers.applyReputation(view.offers(), reputation(buyer.getUUID()));
        tradeMenu.refresh(buyer, view);
    }

    @Override public MerchantOffers getOffers() {
        return tradeMenu == null ? super.getOffers() : tradeMenu.buyerOffers();
    }

    public CitadelResident(EntityType<? extends CitadelResident> type, Level level) {
        super(type, level);
        xpReward = 0;
    }

    @Override protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(SKIN, 0);
        entityData.define(PHASED, false);
        entityData.define(AIMING, false);
        entityData.define(FLOOR_ENTRY, -1L);
        entityData.define(PASSAGE_START, -1L);
    }

    float passageAge(float partial) {
        long start=entityData.get(PASSAGE_START);
        if(start<0)return -1;
        float age=level().getGameTime()-start+partial;
        return age<0 || age>FieldPassage.ANIMATION_TICKS ? -1 : age;
    }
    void startPassage() {
        passageRequests++;
        mind.stop(this);
        entityData.set(PASSAGE_START,level().getGameTime());
    }
    void endPassage() { entityData.set(PASSAGE_START,-1L); }
    void facePassage(Vec3 point) {
        var aim=point.subtract(getEyePosition());
        if(aim.horizontalDistanceSqr()<.001)return;
        float yaw=ResidentJourney.yaw(aim);
        setYRot(yaw);
        setYHeadRot(yaw);
        setYBodyRot(yaw);
        setXRot((float)(-Math.atan2(aim.y,aim.horizontalDistance())*180/Math.PI));
    }

    void startFloorEntry(long tick) { entityData.set(FLOOR_ENTRY, tick); }
    float entryFraction(float partial) {
        long tick = entityData.get(FLOOR_ENTRY);
        return tick < 0 ? 0 : net.minecraft.util.Mth.clamp((level().getGameTime() - tick + partial) / ResidentJourney.ENTRY_TICKS, 0, 1);
    }

    void born(ServerLevel level) {
        if (born) return;
        CitadelOptions options = AddonConfig.citadel();
        Random choices = new Random(random.nextLong());
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(options.maxHealth());
        setHealth(getMaxHealth());
        setAge(0);
        setCanPickUpLoot(false);
        setPersistenceRequired();
        districtAtBirth = CitadelResidents.district(level, blockPosition());
        entityData.set(SKIN, choices.nextInt(ResidentSkins.size()));
        idleRemaining = choices.nextInt(12_000, 24_001);
        canEscape = choices.nextDouble() < options.escapeChance();
        phaseEscape = canEscape && choices.nextDouble() < options.phaseAmongEscapersChance();
        gear = ResidentGear.create(this, choices, options.rangedChance(), level.getDifficulty());
        var roll = CitadelTradePolicy.roll(choices, options.tradePriceMultiplier(),
            options.rareTradeChance(), CitadelTradeOffers::stackLimit);
        tradePercent = roll.percent();
        offers = CitadelTradeOffers.create(roll, choices);
        if(!isFieldResident()){
            CitadelTradeOffers.addCitySupplies(offers, options.tradePriceMultiplier(), roll.percent());
            CitadelTradeOffers.addCabinetOffer(offers,options.tradePriceMultiplier(),roll.percent(),getUUID().getLeastSignificantBits());
        }
        if (isFieldResident()) rescueTrade = RescueTrade.birthPrice(options.tradePriceMultiplier(), roll.percent());
        born = true;
    }

    boolean arrive(ServerLevel level, BlockPos feet, BlockPos exit) { return journey.arrive(this, level, feet, exit); }

    int populationDistrict(ServerLevel level) {
        int current = CitadelResidents.district(level, blockPosition());
        return current >= 0 ? current : districtAtBirth;
    }

    @Override public Component getName() { return NAME; }
    @Override public AgeableMob getBreedOffspring(ServerLevel level, AgeableMob other) { return null; }
    @Override public boolean canBeLeashed(Player player) { return false; }
    @Override public boolean showProgressBar() { return false; }
    @Override protected void rewardTradeXp(MerchantOffer offer) {}
    @Override protected void updateTrades() {}
    @Override protected boolean shouldDropLoot() { return false; }
    @Override protected void dropCustomDeathLoot(DamageSource source, int looting, boolean recentlyHit) {}

    // Native input previews are neither sales nor attempts to take the result.
    @Override public void notifyTradeUpdated(ItemStack preview) {}

    @Override public void notifyTrade(MerchantOffer offer) {
        super.notifyTrade(offer);
        if (level() instanceof ServerLevel level && getTradingPlayer() instanceof ServerPlayer buyer) {
            security.traded(buyer.getUUID());
            if (ownsTrade(buyer, tradeMenu)) {
                tradeMenu.traded(level, buyer, offer);
                if (!isFieldResident()) cn.zzydd.ricktechnology.addon.advancement.AddonAdvancement.TRADE.award(buyer);
            }
        }
    }

    @Override public void setTradingPlayer(Player player) {
        super.setTradingPlayer(player);
        if (player == null) {
            tradeMenu = null;
            if (offers != null) for (MerchantOffer offer : offers) offer.resetSpecialPriceDiff();
        }
    }

    public boolean canTradeWith(ServerPlayer player) {
        if (passageAge(0)>=0 || !(level() instanceof ServerLevel level) || player.level() != level || !available(level)
            || !isAlive() || !player.isAlive() || player.isSpectator() || (journey.busy() && !journey.mayPauseForTrade()) || citadelPhased()
            || (getTradingPlayer() != null && getTradingPlayer() != player) || distanceToSqr(player) > 64) return false;
        return level.getDifficulty() == Difficulty.PEACEFUL || !security.hostileTo(player.getUUID(), ResidentSecurity.now(level));
    }

    public int reputation(UUID player) { return security.reputation(player); }

    boolean ownsTrade(ServerPlayer buyer, CitadelMerchantMenu menu) {
        return menu != null && tradeMenu == menu && buyer.containerMenu == menu
            && getTradingPlayer() == buyer && canTradeWith(buyer);
    }

    @Override protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || !isAlive()) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer serverPlayer) || !canTradeWith(serverPlayer)) return InteractionResult.PASS;
        InteractionResult result = CitadelResidents.trade(this, serverPlayer);
        if (getTradingPlayer() == serverPlayer && serverPlayer.containerMenu instanceof CitadelMerchantMenu menu
            && menu != tradeMenu) {
            tradeMenu = menu;
            journey.pauseForTrade(this);
            getNavigation().stop();
            mind.stop(this);
            tradeMenu.opened(serverPlayer.serverLevel());
        }
        return result;
    }

    void closeTrade() {
        if (getTradingPlayer() instanceof ServerPlayer player && tradeMenu != null && player.containerMenu == tradeMenu) {
            player.closeContainer();
        }
        if (getTradingPlayer() != null) setTradingPlayer(null);
    }

    @Override public boolean hurt(DamageSource source, float amount) {
        float healthBefore = getHealth();
        float absorptionBefore = getAbsorptionAmount();
        boolean hit = super.hurt(source, amount);
        if (level() instanceof ServerLevel level && (getHealth() < healthBefore || getAbsorptionAmount() < absorptionBefore)) {
            if (hit) {
                security.hit(this, level, source.getEntity());
                if (isFieldResident() && isAlive() && source.getEntity() instanceof net.minecraft.world.entity.LivingEntity attacker
                    && !(attacker instanceof Player)) mind.retaliate(this, level, attacker);
            }
            if (isAlive()) voice.say(this, level, ResidentVoiceCue.HURT);
        }
        return hit;
    }

    @Override public void die(DamageSource source) {
        boolean alreadyDead = dead;
        closeTrade();
        super.die(source);
        if (!dead || getRemovalReason() != null || !(level() instanceof ServerLevel level)) return;
        if (!alreadyDead) {
            FieldResidents.removed(this);
            voice.say(this, level, ResidentVoiceCue.DEATH);
        }
        security.killed(this, level, source.getEntity());
        journey.close();
        mind.stop(this);
        if (gear != null) gear.endShotSession();
    }

    @Override public void remove(RemovalReason reason) {
        if (!level().isClientSide) {
            closeTrade();
            journey.close();
            if (gear != null) gear.endShotSession();
        }
        super.remove(reason);
    }

    @Override public void restoreFrom(Entity source) {
        super.restoreFrom(source);
        if (!(source instanceof CitadelResident old) || !old.born) return;
        born = true;
        setAge(0);
        fieldOrigin = old.fieldOrigin;
        fieldGroup = old.fieldGroup;
        rescueTrade = old.rescueTrade;
        tradePercent = old.tradePercent;
        idleRemaining = old.idleRemaining;
        canEscape = old.canEscape;
        phaseEscape = old.phaseEscape;
        entityData.set(SKIN, old.skin());
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(old.getMaxHealth());
        setHealth(old.getHealth());
        gear = old.gear;
        gear.transfer(this);
        old.gear = null;
        offers = old.offers;
        security.copyFrom(old.security);
        setPhased(false);
    }

    @Override public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level) || !isAlive() || !born) return;
        if (isTrading() && (!(getTradingPlayer() instanceof ServerPlayer player) || !canTradeWith(player)
            || (tradeMenu != null && player.containerMenu != tradeMenu))) closeTrade();
        if (escape.tick(this, level)) {
            voice.pauseActivity();
            return;
        }
        if (passageAge(0)>=0) {
            getNavigation().stop();
            voice.pauseActivity();
            return;
        }
        if (isNoAi()) {
            voice.pauseActivity();
            return;
        }
        if (journey.tick(this, level)) {
            voice.pauseActivity();
            return;
        }
        if (!available(level)) {
            voice.pauseActivity();
            mind.stop(this);
            return;
        }
        if (isTrading()) {
            if (tradeMenu != null) tradeMenu.browse(level);
            voice.pauseActivity();
            mind.stop(this);
            return;
        }
        if (awaitingPassage()) {
            // Continue to admit another buyer after the shot, but do not wander or
            // retire under a customer's feet. Death/removal still cancels the service.
            getNavigation().stop();
            voice.pauseActivity();
            return;
        }
        if (canEscape && getHealth() <= getMaxHealth() * .25F) {
            canEscape = false;
            voice.say(this, level, ResidentVoiceCue.ESCAPE_ATTEMPT);
            mind.stop(this);
            if (!phaseEscape || !escape.begin(this, level)) journey.retire(this, ResidentJourney.Departure.ESCAPE);
            return;
        }
        if (mind.tick(this, level)) return;
        if (--idleRemaining <= 0) {
            mind.stop(this);
            journey.retire(this, ResidentJourney.Departure.NORMAL);
        }
    }

    @Override public void travel(Vec3 motion) { if (!citadelPhased()) super.travel(motion); }
    @Override public boolean citadelPhased() { return entityData.get(PHASED); }

    void setPhased(boolean active) {
        entityData.set(PHASED, active);
        noPhysics = active;
        setNoGravity(active);
        setDeltaMovement(Vec3.ZERO);
        fallDistance = 0;
    }

    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (PHASED.equals(key) && level().isClientSide) {
            noPhysics = citadelPhased();
            net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(net.minecraftforge.api.distmarker.Dist.CLIENT,
                    ()->()->cn.zzydd.ricktechnology.addon.client.PhaseAppearance.residentChanged(this,citadelPhased()));
        }
    }

    int skin() { return entityData.get(SKIN); }
    boolean aiming() { return entityData.get(AIMING); }
    void aimPose(boolean value) { entityData.set(AIMING, value); }
}
