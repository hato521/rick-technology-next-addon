package cn.zzydd.ricktechnology.addon.advancement;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;
import net.minecraft.advancements.FrameType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameRules;
import net.minecraft.server.level.ServerPlayer;

/** Gameplay hooks confirm completion. Only the world record and a localized system-chat line are produced. */
public enum AddonAdvancement {
    MIRROR("mirror_neighbor"),
    GRAVE("backyard_grave", FrameType.CHALLENGE),
    CHANNELS("third_channel"),
    RETURN("native_return"),
    CITADEL("citadel_tales"),
    TRADE("citadel_trade"),
    FUEL("fridge_fluid"),
    DICE_JACKPOT("triplicate_expenses", FrameType.CHALLENGE),
    VOID_RESCUE("backup_plan"),
    PING("brain_interface"),
    EMERGENCY("morty_jump"),
    AFTERMATH("warranty_page_nine", FrameType.CHALLENGE),
    PRIME_REFUSAL("prime_refusal"),
    PRIME_ACCEPTANCE("prime_acceptance", FrameType.CHALLENGE);

    private final ResourceLocation id;
    private final FrameType frame;

    AddonAdvancement(String path) {
        this(path, FrameType.GOAL);
    }

    AddonAdvancement(String path, FrameType frame) {
        this.id = new ResourceLocation(RickTechnologyAddon.ID, path);
        this.frame = frame;
    }

    public boolean pending(ServerPlayer player) {
        return player.server != null && !AchievementHistory.get(player.server).has(player.getUUID(), id.getPath());
    }

    public void award(ServerPlayer player) {
        if (player.server == null) return;
        var history = AchievementHistory.get(player.server);
        // PrimeInvitation settles one ending per owner after the actor has fully crossed the exit.
        if (this == PRIME_ACCEPTANCE && history.has(player.getUUID(), PRIME_REFUSAL.id.getPath())
                || this == PRIME_REFUSAL && history.has(player.getUUID(), PRIME_ACCEPTANCE.id.getPath())) return;
        if (!history.complete(player.getUUID(), id.getPath())) return;
        Diagnostics.info("ADVANCEMENT_AWARDED", "owner", player.getUUID(), "advancement", id);
        if (player.level().getGameRules().getBoolean(GameRules.RULE_ANNOUNCE_ADVANCEMENTS)) {
            player.server.getPlayerList().broadcastSystemMessage(announcement(player), false);
        }
    }

    private Component announcement(ServerPlayer player) {
        String key = "advancements." + id.getNamespace() + "." + id.getPath();
        var color = frame.getChatColor();
        var title = Component.translatable(key + ".title");
        var tooltip = title.copy().append("\n").append(Component.translatable(key + ".description")).withStyle(color);
        var label = ComponentUtils.wrapInSquareBrackets(title).withStyle(color)
            .withStyle(style -> style.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, tooltip)));
        // Use the vanilla sentence so each recipient sees their own language and player display name styling.
        return Component.translatable("chat.type.advancement." + frame.getName(), player.getDisplayName(), label);
    }
}
