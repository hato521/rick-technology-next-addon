package cn.zzydd.ricktechnology.probe.citadel;

import cn.zzydd.ricktechnology.addon.advancement.AddonAdvancement;
import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.GameRules;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

public final class ChatAchievementProbe {
    private static final String[] IDS = {"mirror_neighbor","backyard_grave","third_channel","native_return",
        "citadel_tales","citadel_trade","fridge_fluid","backup_plan","brain_interface","morty_jump",
        "warranty_page_nine","prime_refusal","prime_acceptance"};

    public static void run(MinecraftServer server) {
        var owner = new Listener(server, "ChatOwner");
        var other = new Listener(server, "ChatOther");
        var rule = server.getGameRules().getRule(GameRules.RULE_ANNOUNCE_ADVANCEMENTS);
        boolean original = rule.get();
        List<ServerPlayer> audience = ObfuscationReflectionHelper.getPrivateValue(PlayerList.class, server.getPlayerList(), "f_11196_");
        if (audience == null || !audience.isEmpty()) throw new AssertionError("Requires an empty disposable server");
        audience.add(owner);
        audience.add(other);
        try {
            require(server.getAdvancements().getAdvancement(new ResourceLocation("rick_technology_addon","root"))==null,"old tab registered");
            var achievements=AddonAdvancement.values();
            require(achievements.length==IDS.length, "achievement count");
            boolean resumed = Boolean.getBoolean("chat.resume");
            rule.set(true, server);
            for (int i=0; i<IDS.length; i++) {
                String id=IDS[i];
                boolean challenge = id.equals("backyard_grave") || id.equals("warranty_page_nine") || id.equals("prime_acceptance");
                var recipient = id.equals("prime_acceptance") ? other : owner;
                var award=achievements[i];
                require(server.getAdvancements().getAdvancement(new ResourceLocation("rick_technology_addon",id))==null,id+" shown in progress screen");
                require(award.pending(recipient)!=resumed, id+" initial history");
                int before=owner.lines.size();
                award.award(recipient);
                award.award(recipient);
                require(!award.pending(recipient),id+" completion");
                require(owner.lines.size()==before+(resumed?0:1) && other.lines.size()==owner.lines.size(),id+" duplicate or missing broadcast");
                if (!resumed) {
                    validate(owner.lines.get(before),recipient,id,challenge);
                    validate(other.lines.get(before),recipient,id,challenge);
                }
            }
            AddonAdvancement.PRIME_ACCEPTANCE.award(owner);
            AddonAdvancement.PRIME_REFUSAL.award(other);
            require(AddonAdvancement.PRIME_ACCEPTANCE.pending(owner) && AddonAdvancement.PRIME_REFUSAL.pending(other),"both endings");
            int before=owner.lines.size();
            rule.set(false, server);
            AddonAdvancement.TRADE.award(other);
            require(!AddonAdvancement.TRADE.pending(other) && owner.lines.size()==before && other.lines.size()==before,"announcement gamerule");
            System.out.println("CHAT_ACHIEVEMENTS_PASS resumed="+resumed+" oldRoot=absent goals=10 challenges=3 hover=true listeners=2 mutualExclusion=true");
        } finally {
            audience.remove(owner);
            audience.remove(other);
            rule.set(original,server);
        }
    }

    private static void validate(ClientboundSystemChatPacket packet, ServerPlayer owner, String id, boolean challenge) {
        require(!packet.overlay(),id+" sent to action bar");
        var body=(TranslatableContents)packet.content().getContents();
        require(body.getKey().equals("chat.type.advancement."+(challenge?"challenge":"goal")),id+" wrong sentence");
        require(((Component)body.getArgs()[0]).getString().equals(owner.getDisplayName().getString()),id+" wrong owner");
        var label=(Component)body.getArgs()[1];
        require(label.getStyle().getColor().equals(TextColor.fromLegacyFormat(challenge?ChatFormatting.DARK_PURPLE:ChatFormatting.GREEN)),id+" wrong color");
        var tooltip=label.getStyle().getHoverEvent().getValue(HoverEvent.Action.SHOW_TEXT);
        var key="advancements.rick_technology_addon."+id;
        require(tooltip!=null && ((TranslatableContents)tooltip.getContents()).getKey().equals(key+".title")
            && tooltip.getSiblings().get(0).getString().equals("\n")
            && ((TranslatableContents)tooltip.getSiblings().get(1).getContents()).getKey().equals(key+".description"),id+" wrong tooltip");
    }

    private static void require(boolean valid,String message) { if(!valid) throw new AssertionError(message); }

    private static final class Listener extends ServerPlayer {
        final List<ClientboundSystemChatPacket> lines=new ArrayList<>();
        Listener(MinecraftServer server,String name) {
            super(server,server.overworld(),new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8)),name));
            connection=new ServerGamePacketListenerImpl(server,new Connection(PacketFlow.SERVERBOUND),this) {
                @Override public void send(Packet<?> packet) {
                    if(packet instanceof ClientboundSystemChatPacket line) lines.add(line);
                }
                @Override public void send(Packet<?> packet, PacketSendListener listener) { send(packet); }
            };
        }
    }
}
