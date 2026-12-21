package cn.zzydd.ricktechnology.addon.citadel.resident;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

final class ResidentJourney {
    private enum Stage { IDLE, ARRIVING, OBSERVING, DRAWING, FRONT, FLOOR, ENTERING_FLOOR }
    enum Departure {
        NORMAL(ResidentVoiceCue.EXIT), FOREIGN(ResidentVoiceCue.EXIT), STUCK(ResidentVoiceCue.EXIT_STUCK), ESCAPE(null);

        final ResidentVoiceCue cue;
        Departure(ResidentVoiceCue cue) { this.cue = cue; }
    }
    static final int DRAW_TICKS = 4, ENTRY_TICKS = 6;
    private static final int OBSERVE_TICKS = 40;

    private Stage stage = Stage.IDLE;
    private ResidentDoor door;
    private BlockPos goal;
    private Vec3 footing;
    private int elapsed;
    private int walkingTicks;
    private int floorAttempts;
    private Departure departure;
    private float observeYaw;

    boolean busy() { return stage != Stage.IDLE; }

    // A late buyer may interrupt a voluntary exit until Rick actually crosses.
    // Do not turn arrival, escape, a forced return or an already-entered door into a trade.
    boolean mayPauseForTrade() {
        return departure == Departure.NORMAL && (stage == Stage.OBSERVING || stage == Stage.DRAWING
                || stage == Stage.FRONT || stage == Stage.FLOOR);
    }

    void pauseForTrade(CitadelResident resident) {
        if (!mayPauseForTrade()) return;
        close();
        resident.getNavigation().stop();
        stage = Stage.IDLE;
        elapsed = floorAttempts = walkingTicks = 0;
        // Keep the elapsed lifetime. CitadelResident resumes its exit after the last portal disappears.
        Diagnostics.debug("CITADEL_EXIT_PAUSED_FOR_TRADE", "resident", resident.getUUID());
    }

    boolean arrive(CitadelResident resident, ServerLevel level, BlockPos feet, BlockPos exit) {
        Vec3 anchor = Vec3.atBottomCenterOf(feet);
        resident.gear.showPortalGun(resident);
        float yaw = yaw(Vec3.atBottomCenterOf(exit).subtract(anchor));
        face(resident, yaw, 0);
        door = ResidentDoor.open(level, anchor.add(0, 1.03, 0), yaw, false);
        if (door == null) return false;
        stage = Stage.ARRIVING;
        walkingTicks = 0;
        goal = exit;
        footing = anchor;
        return true;
    }

    boolean tick(CitadelResident resident, ServerLevel level) {
        if (stage == Stage.IDLE && !resident.atHome(level)) {
            retire(resident, resident.isFieldResident() ? Departure.FOREIGN : Departure.NORMAL);
            return true;
        }
        if (stage == Stage.IDLE) return false;
        elapsed++;
        switch (stage) {
            case ARRIVING -> walkOut(resident, level);
            case OBSERVING -> observe(resident);
            case FRONT -> enterFront(resident, level);
            case FLOOR -> enterFloor(resident, level);
            case DRAWING -> {
                if (elapsed >= DRAW_TICKS && (departure == Departure.STUCK || !resident.getRandom().nextBoolean()
                    || !front(resident, level))) floor(resident, level);
            }
            case ENTERING_FLOOR -> {
                if (elapsed >= ENTRY_TICKS) leave(resident, level);
            }
            default -> throw new IllegalStateException("Unexpected resident journey " + stage);
        }
        return true;
    }

    private void walkOut(CitadelResident resident, ServerLevel level) {
        if (door != null && !door.isRemoved() && !door.opened()) return;
        walkingTicks++;
        if (door != null && !door.isRemoved() && resident.position().distanceToSqr(footing) > .01) door.crossed(resident);
        if (resident.position().distanceToSqr(footing) > .75 * .75) {
            if (door != null) door.arrivalComplete();
            resident.getNavigation().stop();
            resident.gear.idleHand(resident);
            door = null;
            stage = Stage.IDLE;
            resident.voice.say(resident, level, ResidentVoiceCue.ENTRY);
        } else if (walkingTicks % 10 == 1 && resident.getNavigation().isDone()) {
            Path path = ResidentFooting.path(level, resident, goal, 0);
            if (ResidentFooting.legalPath(level, path, resident.populationDistrict(level))) {
                resident.getNavigation().moveTo(path, .9);
            } else if (door == null || door.isRemoved()) {
                retire(resident, Departure.STUCK);
            }
        }
        if (stage == Stage.ARRIVING && walkingTicks >= 100) retire(resident, Departure.STUCK);
    }

    void retire(CitadelResident resident, Departure reason) {
        close();
        resident.getNavigation().stop();
        resident.closeTrade();
        resident.aimPose(false);
        departure = reason;
        if (reason == Departure.NORMAL || reason == Departure.FOREIGN) {
            observeYaw = resident.getYRot();
            stage = Stage.OBSERVING;
            elapsed = 0;
        } else {
            draw(resident);
        }
    }

    private void observe(CitadelResident resident) {
        int duration = departure == Departure.FOREIGN ? 60 : OBSERVE_TICKS;
        if (elapsed >= duration) {
            resident.setYHeadRot(observeYaw);
            draw(resident);
            return;
        }
        resident.setYHeadRot(observeYaw + 45 * Mth.sin(Mth.TWO_PI * elapsed / duration));
    }

    private void draw(CitadelResident resident) {
        resident.gear.showPortalGun(resident);
        stage = Stage.DRAWING;
        elapsed = 0;
    }

    private boolean front(CitadelResident resident, ServerLevel level) {
        Vec3 direction = Vec3.directionFromRotation(0, resident.getYRot());
        BlockPos projected = BlockPos.containing(resident.position().add(direction.scale(5)));
        int district = CitadelResidents.district(level, resident.blockPosition());
        for (BlockPos candidate : new BlockPos[]{projected, projected.above(), projected.below()}) {
            if ((district >= 0 && CitadelResidents.district(level, candidate) != district) || !ResidentFooting.standable(level, candidate)) continue;
            Path path = ResidentFooting.path(level, resident, candidate, 0);
            if (!ResidentFooting.legalPath(level, path, district)) continue;
            Vec3 anchor = Vec3.atBottomCenterOf(candidate);
            float yaw = yaw(anchor.subtract(resident.position()));
            face(resident, yaw, 0);
            resident.swing(InteractionHand.MAIN_HAND, true);
            door = ResidentDoor.open(level, anchor.add(0, 1.03, 0), yaw, false);
            if (door == null) return false;
            stage = Stage.FRONT;
            elapsed = 0;
            goal = candidate;
            footing = anchor;
            return true;
        }
        return false;
    }

    private void enterFront(CitadelResident resident, ServerLevel level) {
        if (door == null || door.isRemoved()) {
            floor(resident, level);
            return;
        }
        if (!door.opened()) return;
        if (resident.hurtTime == 0 && resident.position().distanceToSqr(footing) <= .55 * .55) {
            door.crossed(resident);
            leave(resident, level);
        } else if (elapsed % 10 == 0) {
            Path path = ResidentFooting.path(level, resident, goal, 0);
            int district = CitadelResidents.district(level, resident.blockPosition());
            if (ResidentFooting.legalPath(level, path, district)) resident.getNavigation().moveTo(path, 1.2);
        }
        if (!resident.isRemoved() && elapsed >= 120) floor(resident, level);
    }

    private void floor(CitadelResident resident, ServerLevel level) {
        close();
        resident.getNavigation().stop();
        stage = Stage.FLOOR;
        elapsed = 0;
        floorAttempts++;
        if (!ResidentFooting.standable(level, resident.position(), resident)) return;
        footing = resident.position();
        face(resident, resident.getYRot(), 72);
        resident.swing(InteractionHand.MAIN_HAND, true);
        door = ResidentDoor.open(level, footing.add(0, .065, 0), resident.getYRot(), true);
    }

    private void enterFloor(CitadelResident resident, ServerLevel level) {
        if (door != null && !door.isRemoved() && !door.opened()) return;
        if (door != null && !door.isRemoved() && resident.hurtTime == 0 && resident.onGround()
            && resident.position().distanceToSqr(footing) <= .62 * .62
            && ResidentFooting.standable(level, resident.position(), resident)) {
            door.crossed(resident);
            resident.startFloorEntry(level.getGameTime());
            stage = Stage.ENTERING_FLOOR;
            elapsed = 0;
            return;
        }
        if (elapsed < (door == null ? 20 : 85)) return;
        if (floorAttempts < 2) floor(resident, level);
        else fail(resident, level, door == null ? "floor_no_footing_or_spawn_rejected" : "floor_unreachable_or_displaced");
    }

    void fail(CitadelResident resident, ServerLevel level, String reason) {
        Diagnostics.error("CITADEL_RESIDENT_RETIRE_FAILED", null, "resident", resident.getUUID(),
            "dimension", level.dimension().location(), "at", resident.blockPosition(), "stage", stage, "reason", reason);
        close();
        resident.discard();
    }

    private void leave(CitadelResident resident, ServerLevel level) {
        if (!resident.isAlive()) return;
        Diagnostics.debug("CITADEL_RESIDENT_RETIRED", "resident", resident.getUUID(), "dimension", level.dimension().location(),
            "at", resident.blockPosition(), "stage", stage);
        if (departure.cue != null) resident.voice.say(resident, level, departure.cue);
        close();
        resident.discard();
    }

    void close() {
        if (door == null) return;
        door.close();
        door = null;
    }

    static float yaw(Vec3 direction) { return (float) (Mth.atan2(-direction.x, direction.z) * Mth.RAD_TO_DEG); }

    static void face(CitadelResident resident, float yaw, float pitch) {
        resident.setYRot(yaw);
        resident.setYHeadRot(yaw);
        resident.setYBodyRot(yaw);
        resident.setXRot(pitch);
    }
}
