package cn.zzydd.ricktechnology.addon.testing;

import com.llamalad7.mixinextras.MixinExtrasBootstrap;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import java.nio.file.*;
import java.util.*;

public final class MixinTransformTest {
    public static void main(String[] args)throws Exception {
        MixinBootstrap.init();
        var transformer=TestMixinService.factory.createTransformer();
        MixinExtrasBootstrap.init();
        var gotoPhase=MixinEnvironment.class.getDeclaredMethod("gotoPhase",MixinEnvironment.Phase.class);
        gotoPhase.setAccessible(true);gotoPhase.invoke(null,MixinEnvironment.Phase.DEFAULT);
        boolean client=System.getProperty("rtaddon.test.side","CLIENT").equals("CLIENT");
        boolean btc=Boolean.getBoolean("rtaddon.test.btc");
        MixinEnvironment.getDefaultEnvironment().setSide(client?MixinEnvironment.Side.CLIENT:MixinEnvironment.Side.SERVER);
        boolean forge=ForgeInventoryTickFixture.enabled();
        if(forge)ForgeInventoryTickFixture.verifyDelegates();
        if(Boolean.getBoolean("rtaddon.test.legacyInventory")) {
            if(!forge)throw new AssertionError("Legacy failure requires Forge inventory fixture");
            Mixins.addConfiguration("rtaddon.test.legacy-inventory.mixins.json");
            String name="net.minecraft.world.entity.player.Inventory";
            try {
                transformer.transformClassBytes(name,name,readInput(name));
            } catch(org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError |
                    org.spongepowered.asm.mixin.injection.throwables.InjectionError failure) {
                Throwable expected=failure instanceof org.spongepowered.asm.mixin.injection.throwables.InjectionError?failure:failure.getCause();
                if(!(expected instanceof org.spongepowered.asm.mixin.injection.throwables.InjectionError)
                        ||!expected.getMessage().contains("rtaddon$moduleTick")||!expected.getMessage().contains("(0/1)"))throw failure;
                Files.writeString(Path.of("build/test-legacy-inventory.result.txt"),
                    "PASS negative regression: 1.3.0 inventory selector fails (0/1) on the Forge-route fixture, matching the supplied startup log\n");
                return;
            }
            throw new AssertionError("Broken 1.3.0 inventory selector unexpectedly succeeded");
        }
        // Exercise the actual ItemStack hook chain installed by the paired release.
        Mixins.addConfiguration("rick_technology.mixins.json");
        Mixins.addConfiguration(System.getProperty("rtaddon.test.mixinConfig","rick_technology_addon.mixins.json"));
        List<String> targets=new ArrayList<>(List.of(
            "cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi",
            "cn.zzydd.mcmod.rick_technology.item.UpgradePortalGunRecipe",
            "cn.zzydd.mcmod.rick_technology.network.ModNetworking",
            "cn.zzydd.mcmod.rick_technology.portal.PortalPairService",
            "cn.zzydd.mcmod.rick_technology.portal.PortalEntity",
            "net.minecraft.world.entity.Entity",
            "net.minecraft.world.entity.LivingEntity",
            "net.minecraft.world.entity.ai.Brain",
            "net.minecraft.world.entity.ai.targeting.TargetingConditions",
            "net.minecraft.world.entity.player.Player",
            "net.minecraft.server.network.ServerGamePacketListenerImpl",
            "net.minecraft.world.item.ItemCooldowns",
            "net.minecraft.server.commands.LocateCommand",
            "net.minecraft.server.level.ChunkMap",
            "net.minecraft.world.level.chunk.ChunkAccess",
            "net.minecraft.world.level.chunk.LevelChunk",
            "net.minecraft.world.level.chunk.storage.ChunkSerializer",
            "net.minecraft.world.level.chunk.storage.ChunkStorage",
            "net.minecraft.world.level.storage.loot.LootTable",
            "net.minecraft.world.level.block.entity.BlockEntity",
            "net.minecraft.world.CompoundContainer",
            "net.minecraft.world.inventory.AbstractContainerMenu",
            "net.minecraft.world.level.block.entity.HopperBlockEntity",
            "net.minecraftforge.items.wrapper.InvWrapper",
            "net.minecraftforge.items.wrapper.SidedInvWrapper",
            "net.minecraft.world.item.MinecartItem",
            "net.minecraft.server.level.ServerLevel",
            "net.minecraft.server.MinecraftServer",
            "net.minecraft.world.level.storage.LevelStorageSource$LevelStorageAccess",
            "net.minecraft.server.players.PlayerList",
            "net.minecraft.world.level.block.EndPortalBlock",
            "net.minecraft.world.level.border.WorldBorder",
            "net.minecraft.world.entity.player.Inventory", "net.minecraft.world.item.ItemStack"));
        if(btc)targets.add("cn.zzydd.mcmod.rick_technology_btc.network.BtcNetworking");
        if(client)targets.add("net.minecraft.client.multiplayer.ClientPacketListener");
        if(client){targets.add("cn.zzydd.mcmod.rick_technology.client.ClientGameEvents");targets.add("net.minecraft.client.gui.GuiGraphics");targets.add("net.minecraftforge.client.ForgeHooksClient");targets.add("net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen");targets.add("net.minecraft.client.player.LocalPlayer");targets.add("net.minecraft.client.renderer.entity.LivingEntityRenderer");
            targets.add("cn.zzydd.mcmod.rick_technology.client.screen.PortalWaypointListScreen");
            targets.add("cn.zzydd.mcmod.rick_technology.client.screen.PortalWaypointEditScreen");
            targets.add("cn.zzydd.mcmod.rick_technology.client.screen.PortalHistoryDetailScreen");
            targets.add("net.minecraft.client.renderer.ItemInHandRenderer");targets.add("net.minecraft.client.renderer.GameRenderer");
            targets.add("net.minecraft.client.renderer.entity.ItemRenderer");
            targets.add("net.minecraft.client.renderer.entity.ItemEntityRenderer");}
        targets.add("net.minecraft.world.entity.item.ItemEntity");
        List<String> results=new ArrayList<>();
        String mob="net.minecraft.world.entity.Mob";byte[] mobBytes=readInput(mob);
        assert Arrays.equals(mobBytes,transformer.transformClassBytes(mob,mob,mobBytes)):"Mob anger and retaliation continue through Forge events and native logic";
        results.add("PASS Mob class requires no direct transformation for phase targeting");
        for (String store : List.of("cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypointStore",
                "cn.zzydd.mcmod.rick_technology.history.PortalHistoryStore")) {
            byte[] original = readInput(store);
            assert Arrays.equals(original, transformer.transformClassBytes(store, store, original)) : store;
        }
        results.add("PASS waypoint and history stores require no addon transformation");
        String contacts = "cn.zzydd.mcmod.rick_technology.portal.PortalGameEvents";
        byte[] originalContacts = readInput(contacts);
        if (!Arrays.equals(originalContacts, transformer.transformClassBytes(contacts, contacts, originalContacts)))
            throw new AssertionError("The movement loop must not need an addon transformation");
        results.add("PASS initial overlap uses Ready without transforming the native movement loop");
        for(String name:targets) {
            byte[] original=readInput(name);
            byte[] result=transformer.transformClassBytes(name,name,original);
            if(Arrays.equals(original,result))throw new AssertionError("Mixin did not transform "+name);
            ClassNode node=new ClassNode();new ClassReader(result).accept(node,0);
            long hooks=node.methods.stream().filter(m->m.name.contains("rtaddon$")).count();
            if(hooks==0)throw new AssertionError("No addon hooks in "+name);
            for(MethodNode method:node.methods) {
                if((method.access&(Opcodes.ACC_ABSTRACT|Opcodes.ACC_NATIVE))==0)
                    new Analyzer<>(new BasicVerifier()).analyze(node.name,method);
            }
            Path output=Path.of(forge?"build/transformed-forge":"build/transformed",name.replace('.','/')+".class");Files.createDirectories(output.getParent());Files.write(output,result);
            results.add("PASS transform and stack verification: "+name+" hooks="+hooks);
            verifyPhaseHooks(node);
            verifyDimensionLabels(node);
            verifyBorderHooks(node);
            verifyContainerOriginHooks(node);
            if(name.equals("cn.zzydd.mcmod.rick_technology.item.UpgradePortalGunRecipe")) {
                String check="cn/zzydd/ricktechnology/addon/upgrade/GunUpgradeCheck";
                assert node.interfaces.contains(check);
                MethodNode shape=methodCalling(node,"net/minecraft/world/item/crafting/ShapedRecipe","m_5818_");
                assert shape.name.equals("rtaddon$checkUpgrade") && callPosition(shape,check,"atRisk")>=0;
                assert methodCalling(node,node.name,shape.name).name.equals("m_5818_"):"matches must consult the same guard as the workbench";
                MethodNode assemble=methodCalling(node,"net/minecraft/world/item/crafting/ShapedRecipe","m_5874_");
                assert assemble.name.equals("m_5874_") && callPosition(assemble,check,"atRisk")>=0;
                // SRG erases Container on the bridge. The typed body retains getRemainingItems.
                MethodNode remaining=methodCalling(node,"net/minecraft/world/item/crafting/ShapedRecipe","m_7457_");
                assert methodCalling(node,node.name,remaining.name).name.equals("m_7457_");
                assert callPosition(remaining,"cn/zzydd/mcmod/rick_technology/api/GunModels","storedId")>=0;
                results.add("PASS yellow gun recipe: matches and assemble protect installed modules, native shell remainder retained");
            }
            if (name.equals("net.minecraft.world.item.ItemStack")) {
                String billing = "cn/zzydd/mcmod/rick_technology/api/PortalFluidBilling";
                assertRoute(node, "m_41739_", billing, "forSave");
                assertRoute(node, "m_41620_", billing, "checkpoint");
                results.add("PASS paired native ItemStack.save/split: base billing and addon stack hooks transformed together");
            }
            if(name.equals("net.minecraft.world.item.ItemCooldowns"))verifyCooldownCause(result);
            if(name.equals("cn.zzydd.mcmod.rick_technology.network.ModNetworking")) {
                verifyFailureOutcomeHook(node);verifyUniverseTargetHooks(node);
                results.add("PASS fire: native terminal result, target before heat, cooldown exceptions, no message interception");
                results.add("PASS parallel targeting admission: native panel/history/favorites confirmation and random target requests reach module/tier policy before native target mutation or lookup");
            }
            if(name.equals("cn.zzydd.mcmod.rick_technology.portal.PortalPairService"))verifyHeightHooks(node);
            if(name.equals("cn.zzydd.mcmod.rick_technology.portal.PortalEntity"))results.add(PortalAnimationProbe.verify(result));
        }
        verifyLifecycle();
        verifyPublicExtensions(client);
        results.add("PASS packaged ordinary fluid account, menu value provider and client panel extension bindings");
        results.add("PASS native hot/cold request scopes, successful movement listeners, distinct receipts and unwind paths");
        results.add("PASS cooldown origin: native cooldown expiry/removal/replacement clears BTC attribution; ordinary cooldowns remain ordinary");
        if(forge) {
            Path output=Path.of("build/transformed-forge/net/minecraft/world/item/Item.class");
            Files.createDirectories(output.getParent());Files.write(output,readInput("net.minecraft.world.item.Item"));
            results.add("PASS real Forge interface delegates + representative Inventory.onInventoryTick fixture (not full Forge patch set)");
        }
        results.add("PASS actual Mixin 0.8.5 + MixinExtras 0.4.1 on "+(client?"CLIENT":"SERVER")+" BTC="+btc+" inventory="+(forge?"forge-route-fixture":"vanilla"));
        // A completion artifact also detects premature successful JVM exit or redirected stdout.
        Files.write(Path.of("build/test-mixin-"+(client?"client":"server")+(btc?"-btc":"")+(forge?"-forge-inventory":"")+".result.txt"),results);
        results.forEach(System.out::println);
    }
    private static void verifyBorderHooks(ClassNode node) {
        String owner="cn/zzydd/ricktechnology/addon/parallel/UniverseBorders";
        switch(node.name) {
            case "net/minecraft/world/level/border/WorldBorder" -> {
                MethodNode hook=assertRoute(node,"m_187566_",owner,"exempt");
                assert callPosition(hook,"org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable","setReturnValue")>=0;
            }
            case "cn/zzydd/mcmod/rick_technology/api/RickTechnologyApi" ->
                assertRoute(node,"hasYellowBorderPass",owner,"exempt");
            case "net/minecraft/server/players/PlayerList" -> {
                assertRoute(node,"m_11229_",owner,"sync");
                MethodNode hook=assertRoute(node,"m_11268_",owner,"broadcast");
                assert callPosition(hook,"com/llamalad7/mixinextras/injector/wrapoperation/Operation","call")>
                    callPosition(hook,owner,"broadcast") : "Personalize the packet before the original send";
            }
            case "net/minecraft/server/level/ServerLevel" -> {
                MethodNode hook=assertRoute(node,"m_7966_",owner,"exempt");
                assert java.util.stream.StreamSupport.stream(hook.instructions.spliterator(),false).anyMatch(instruction->
                    instruction instanceof MethodInsnNode call&&call.owner.equals("net/minecraft/server/MinecraftServer")
                    &&call.desc.equals("(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;)Z"))
                    : "Personal border access retains the native spawn-protection check";
            }
            case "net/minecraft/server/network/ServerGamePacketListenerImpl" -> {
                MethodNode hook=assertRoute(node,"m_6946_",owner,"exempt");
                int original=callPosition(hook,"com/llamalad7/mixinextras/injector/wrapoperation/Operation","call");
                assert original>=0&&original<callPosition(hook,owner,"exempt") : "Native entity interaction border result is consulted first";
            }
        }
    }
    private static void verifyContainerOriginHooks(ClassNode node) {
        String owner="cn/zzydd/ricktechnology/addon/parallel/ContainerProvenance";
        switch(node.name) {
            case "net/minecraft/world/level/block/entity/BlockEntity" -> {
                assert node.interfaces.contains("cn/zzydd/ricktechnology/addon/parallel/ContainerProvenanceAccess");
                for(String hook:List.of("rtaddon$readOrigin","rtaddon$saveOrigin","rtaddon$restoreOrigin"))
                    assert node.methods.stream().anyMatch(method->method.name.contains(hook)):"Origin persistence hook must transform actual BlockEntity";
            }
            case "net/minecraft/world/CompoundContainer" -> {
                assert node.interfaces.contains("cn/zzydd/ricktechnology/addon/parallel/ContainerParts");
            }
            case "net/minecraft/world/inventory/AbstractContainerMenu" -> assertRoute(node,"m_150399_",owner,"observeMenu");
            case "net/minecraft/world/level/block/entity/HopperBlockEntity" -> assertRoute(node,"m_59326_",owner,"observeTransfer");
            case "net/minecraftforge/items/wrapper/InvWrapper", "net/minecraftforge/items/wrapper/SidedInvWrapper" -> assertRoute(node,"insertItem",owner,"observeSlot");
            case "net/minecraft/world/item/MinecartItem" -> {
                MethodNode hook=methodCalling(node,owner,"placedCart");
                MethodNode use=node.methods.stream().filter(method->method.name.equals("m_6225_")).findFirst().orElseThrow();
                boolean routed=callPosition(use,node.name,hook.name)>=0||node.methods.stream().anyMatch(bridge->
                    callPosition(use,node.name,bridge.name)>=0&&callPosition(bridge,node.name,hook.name)>=0);
                assert routed:"Native useOn must reach placement through its actual MixinExtras local-capture bridge";
                assert callPosition(hook,"com/llamalad7/mixinextras/injector/wrapoperation/Operation","call")
                    <callPosition(hook,owner,"placedCart"):"Native add result precedes provenance marking";
            }
        }
    }
    private static void verifyUniverseTargetHooks(ClassNode node) throws java.io.IOException {
        String api="cn/zzydd/mcmod/rick_technology/api/PortalTargetCommitted";
        MethodNode panel=node.methods.stream().filter(m->m.name.equals("setTarget")).findFirst().orElseThrow();
        assert callPosition(panel,api,"select")>=0 : "The real menu must use the shared validation path";
        MethodNode wheel=methodCalling(classNode("cn.zzydd.ricktechnology.addon.wheel.WheelService"),api,"select");
        MethodNode selecting=methodCalling(classNode("cn.zzydd.ricktechnology.addon.portal.NativePortalEvents"),
                "cn/zzydd/ricktechnology/addon/parallel/UniverseTravel","select");
        assert selecting.desc.contains("PortalTargetCommitted$Selecting") : "Admission must run before target commitment";
        // Both inputs must reach the UUID-aware overload, even if a legacy overload precedes it.
        MethodNode validate=classNode(api.replace('/','.')).methods.stream()
                .filter(m->m.name.equals("select") && m.desc.endsWith("Ljava/util/UUID;)Z")).findFirst().orElseThrow();
        for (MethodNode input : List.of(panel,wheel)) {
            MethodInsnNode chosen=(MethodInsnNode)input.instructions.get(callPosition(input,api,"select"));
            assert chosen.desc.equals(validate.desc) : "Lost selected waypoint in "+input.name;
        }
        int admission=callPosition(validate,"net/minecraftforge/eventbus/api/IEventBus","post");
        assert admission>=0 && callPosition(validate,"cn/zzydd/mcmod/rick_technology/waypoint/PlayerPortalTarget","commit")>admission;
        MethodNode hook=node.methods.stream().filter(m->m.name.contains("rtaddon$parallelRandomTarget")).findFirst().orElseThrow();
        assert callPosition(hook,"cn/zzydd/ricktechnology/addon/parallel/UniverseTravel","select")>=0;
        assert callPosition(hook,"org/spongepowered/asm/mixin/injection/callback/CallbackInfo","cancel")>=0;
        MethodNode random=node.methods.stream().filter(m->m.name.equals("requestRandomTarget")).findFirst().orElseThrow();
        int gate=callPosition(random,node.name,hook.name);
        assert gate>=0 && callPosition(random,"net/minecraft/server/MinecraftServer","m_129880_")>gate;
    }
    private static MethodNode assertRoute(ClassNode node,String nativeName,String owner,String target) {
        MethodNode hook=methodCalling(node,owner,target);
        assert node.methods.stream().filter(method->method.name.equals(nativeName))
            .anyMatch(method->callPosition(method,node.name,hook.name)>=0)
            : "Actual native method must reach "+owner+"."+target+": "+node.name+"."+nativeName;
        return hook;
    }
    private static void verifyDimensionLabels(ClassNode node) {
        String leaf=switch(node.name) {
            case "cn/zzydd/mcmod/rick_technology/client/screen/PortalWaypointEditScreen" -> "dimensionText";
            case "cn/zzydd/mcmod/rick_technology/client/screen/PortalHistoryDetailScreen" -> "drawEndpoint";
            default -> null;
        };
        if(leaf==null)return;
        MethodNode hook=methodCalling(node,"cn/zzydd/ricktechnology/addon/client/UniverseNames","label");
        MethodNode display=node.methods.stream().filter(method->method.name.equals(leaf)).findFirst().orElseThrow();
        assert callPosition(display,node.name,hook.name)>=0 : "Address display must reach the actual native UI leaf";
        if(!leaf.equals("drawEndpoint")) {
            assert node.interfaces.contains("cn/zzydd/ricktechnology/addon/client/UniverseDimensionDisplay");
            MethodNode refresh=node.methods.stream().filter(method->method.name.equals("rtaddon$refreshDimensionName")).findFirst().orElseThrow();
            assert callPosition(refresh,node.name,leaf)>=0 : "Late name packets refresh the existing button from the same display leaf";
        }
    }
    private static ClassNode classNode(String name) throws java.io.IOException {
        ClassNode node=new ClassNode();
        new ClassReader(readInput(name)).accept(node,0);
        return node;
    }
    static void verifyPublicExtensions(boolean client) throws Exception {
        var data=classNode("cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData");
        String billing="cn/zzydd/mcmod/rick_technology/api/PortalFluidBilling";
        for(String name:List.of("fluid","setFluid")) {
            var method=data.methods.stream().filter(m->m.name.equals(name)).findFirst().orElseThrow();
            assert callPosition(method,billing,"account")>=0 : "The native stock accessor resolves the base billing account";
            if(name.equals("setFluid"))assert callPosition(method,"cn/zzydd/mcmod/rick_technology/api/PortalFluidAccounts","changed")>callPosition(method,billing,"account");
        }
        String extra="cn/zzydd/ricktechnology/addon/upgrade/ModuleOverload";
        methodCalling(classNode("cn.zzydd.ricktechnology.addon.RickTechnologyAddon"),extra,"registerBilling");
        methodCalling(classNode("cn.zzydd.ricktechnology.addon.upgrade.ModuleOverload"),billing,"registerReserve");
        methodCalling(classNode("cn.zzydd.ricktechnology.addon.phase.VoidPhase"),billing,"payUnits");
        methodCalling(classNode("cn.zzydd.ricktechnology.addon.weapon.WeaponService"),billing,"pay");
        methodCalling(classNode("cn.zzydd.ricktechnology.addon.upgrade.ModuleOpeningAccount"),billing,"debitWhole");
        String api="cn/zzydd/mcmod/rick_technology/menu/PortalPanelApi";
        methodCalling(classNode("cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu"),api,"initialize");
        methodCalling(classNode("cn.zzydd.ricktechnology.addon.upgrade.PanelExtension"),api,"register");
        if(client) {
            String clients="cn/zzydd/mcmod/rick_technology/client/api/RickTechnologyClientApi";
            var preview=methodCalling(classNode("cn.zzydd.ricktechnology.addon.client.wheel.WheelInput"),
                    "cn/zzydd/mcmod/rick_technology/client/screen/WaypointPreview","wheel");
            assert preview.name.equals("overlay") : "Preview must not delay or commit an input";
            var panel=classNode("cn.zzydd.ricktechnology.addon.client.GunPanel");
            methodCalling(panel,clients,"registerPanelDimensions");
            methodCalling(panel,clients,"registerPortalGunScreenExtension");
            methodCalling(panel,"cn/zzydd/ricktechnology/addon/client/UniverseNames","label");
            var screen=classNode("cn.zzydd.mcmod.rick_technology.client.screen.PortalGunScreen");
            var label=screen.methods.stream().filter(m->m.name.equals("dimensionName")).findFirst().orElseThrow();
            assert callPosition(label,clients,"panelDimensions")>=0;
            assert callPosition(label,clients+"$PanelDimensions","label")>=0;
            var refresh=screen.methods.stream().filter(m->m.name.equals("refreshDimensionName")).findFirst().orElseThrow();
            assert callPosition(refresh,screen.name,"dimensionName")>=0;
        }
    }
    private static void verifyLifecycle() throws Exception {
        var listener=classNode("cn.zzydd.ricktechnology.addon.portal.NativePortalEvents");
        var overlap = methodCalling(listener, "cn/zzydd/mcmod/rick_technology/api/PortalLifecycle$Ready",
                "protectInitialOverlap");
        assert overlap.name.equals("ready") && overlap.desc.contains("PortalLifecycle$Ready;");
        var migration = classNode("cn.zzydd.ricktechnology.addon.upgrade.UpgradeEvents");
        methodCalling(migration, "cn/zzydd/mcmod/rick_technology/portal/PortalEntity", "restoreInitialOverlap");
        String feedback="cn/zzydd/ricktechnology/addon/server/FailureFeedback";
        String selection="cn/zzydd/ricktechnology/addon/server/SelectionService";
        String emergency="cn/zzydd/ricktechnology/addon/server/EmergencyService";
        var request=methodCalling(listener,emergency,"waypoint");
        int pin=callPosition(request,emergency,"waypoint");
        assert request.name.equals("request") && request.instructions.get(pin+1) instanceof FieldInsnNode field
                && field.getOpcode()==Opcodes.PUTFIELD && field.name.equals("waypoint")
                && field.owner.endsWith("/PortalLifecycle$Requested") : "Emergency must bind the shot's own pinned point";
        MethodNode intent=methodCalling(listener,emergency,"offer");
        assert intent.desc.contains("PortalFire$Intent;") && callPosition(intent,selection,"offer")>=0;
        MethodNode validate=methodCalling(listener,selection,"asyncValidationTarget");
        assert validate.desc.contains("PortalFire$Revalidate;") && callPosition(validate,emergency,"asyncTarget")>=0;
        var feedbackClass=classNode(feedback.replace('/','.'));
        var outcome=methodCalling(feedbackClass,"cn/zzydd/ricktechnology/addon/core/FireOutcome","permitsFeedback");
        assertSubscribed(outcome,"PortalFire$Result");
        var marker=methodCalling(listener,selection,"suppressNativeFailure");
        assertSubscribed(marker,"PortalFire$Result");
        assert callPosition(marker,"cn/zzydd/mcmod/rick_technology/api/PortalFire$Result","suppressGenericFailure")>
                callPosition(marker,selection,"suppressNativeFailure");
        var hooks=classNode("cn.zzydd.ricktechnology.addon.portal.PortalHooks");
        String weapon="cn/zzydd/ricktechnology/addon/weapon/PortalWeaponService";
        assertSubscribed(methodCalling(hooks,weapon,"configured"),"PortalEndpoint$Configured");
        assertSubscribed(methodCalling(hooks,weapon,"removed"),"PortalEndpoint$Removing");
        String refund="cn/zzydd/ricktechnology/addon/server/RefundService";
        var settle=methodCalling(classNode(refund.replace('/','.')),"cn/zzydd/ricktechnology/addon/server/PortalLedger","traversed");
        assert settle.name.equals("traversed");
        var used=methodCalling(listener,refund,"traversed");
        assert callPosition(used,"cn/zzydd/ricktechnology/addon/emergency/EmergencyHeat","traversed")>
               callPosition(used,refund,"traversed");
        assert used.desc.contains("PortalLifecycle$Traversed;");
        var mover=classNode("cn.zzydd.mcmod.rick_technology.portal.PortalTeleportService");
        var move=mover.methods.stream().filter(m->m.name.equals("move")).findFirst().orElseThrow();
        long confirmed=java.util.stream.StreamSupport.stream(move.instructions.spliterator(),false)
                .filter(i->i instanceof MethodInsnNode c&&c.owner.equals(mover.name)&&c.name.equals("traversed")).count();
        assert confirmed==1 && callPosition(move,mover.name,"changeWorld")>=0
                && callPosition(move,mover.name,"traversed")>callPosition(move,mover.name,"changeWorld"):
                "In-level and cross-world moves share one post-placement traversal receipt";
        var scoped=classNode("cn.zzydd.mcmod.rick_technology.api.PortalLifecycle$Scoped");
        var unwind=methodCalling(scoped,"cn/zzydd/mcmod/rick_technology/api/PortalLifecycle$Scope","close");
        assert !unwind.tryCatchBlocks.isEmpty():"Transit and preparation scopes must release on exceptions";
    }
    private static void verifyPhaseHooks(ClassNode node) {
        if(node.name.equals("net/minecraft/world/entity/player/Player")){
            MethodNode speed=node.methods.stream().filter(m->m.name.equals("rtaddon$voidReduction")).findFirst().orElseThrow();
            assert callPosition(speed,"cn/zzydd/ricktechnology/addon/phase/PhaseSpeedSample","reduction")>=0;
            assert node.methods.stream().anyMatch(m->m.name.equals("rtaddon$voidSpeed"));
        }
        String policy="cn/zzydd/ricktechnology/addon/phase/PhaseTargeting";
        if(node.name.equals("net/minecraft/world/entity/ai/Brain"))
            assertRoute(node,"m_21941_",policy,"hidden");
        if(node.name.equals("net/minecraft/world/entity/ai/targeting/TargetingConditions"))
            assertRoute(node,"m_26885_",policy,"hidden");
        if(node.name.equals("net/minecraft/client/renderer/entity/ItemRenderer")) {
            MethodNode hook=methodCalling(node,"cn/zzydd/ricktechnology/addon/client/EnergyCoreRenderer","render");
            assert callPosition(hook,"cn/zzydd/ricktechnology/addon/client/FailureSmoke","renderHeld")>=0:
                "Core and failure smoke must share the final item matrix";
            MethodNode render=node.methods.stream().filter(m->m.name.equals("m_115143_")).findFirst().orElseThrow();
            int injection=-1;List<Integer> pops=new ArrayList<>();
            for(int i=0;i<render.instructions.size();i++)if(render.instructions.get(i) instanceof MethodInsnNode call){
                if(call.name.equals(hook.name))injection=i;
                if(call.owner.equals("com/mojang/blaze3d/vertex/PoseStack")&&call.name.equals("m_85849_"))pops.add(i);
            }
            assert pops.size()==2&&injection>pops.get(0)&&injection<pops.get(1):
                "Exactly one final-item hook after the temporary compass pose, before final pop";
        }
        if(node.name.equals("net/minecraft/client/renderer/ItemInHandRenderer")) {
            MethodNode wrapper=methodCalling(node,"cn/zzydd/ricktechnology/addon/client/WeaponPresentation","render");
            assert callPosition(wrapper,"org/spongepowered/asm/mixin/injection/callback/CallbackInfo","cancel")>=0;
            MethodNode nativeHand=node.methods.stream().filter(m->m.name.equals("m_109371_")).findFirst().orElseThrow();
            long hooks=java.util.stream.StreamSupport.stream(nativeHand.instructions.spliterator(),false)
                .filter(i->i instanceof MethodInsnNode call&&call.name.equals(wrapper.name)).count();
            assert hooks==1:"Exactly one first-person pose hook, without replacing other item rendering";
        }
        if(node.name.equals("net/minecraft/client/renderer/GameRenderer")) {
            assert node.interfaces.contains("cn/zzydd/ricktechnology/addon/mixin/WeaponCameraAccess");
            MethodNode accessor=node.methods.stream().filter(m->m.name.equals("rtaddon$weaponFov")).findFirst().orElseThrow();
            assert callPosition(accessor,"net/minecraft/client/renderer/GameRenderer","m_109141_")>=0:"FOV accessor invokes actual native calculation";
        }
        if(node.name.equals("net/minecraft/world/entity/Entity")) {
            MethodNode move=node.methods.stream().filter(m->m.name.equals("m_19920_")).findFirst().orElseThrow();
            int hooks=0;String hook=null;
            for(var instruction:move.instructions)if(instruction instanceof MethodInsnNode call&&call.name.contains("rtaddon$")&&call.desc.equals("(F)F")){
                hooks++;hook=call.name;
            }
            assert hooks==1:"moveRelative acceleration must have one combined phase/weapon hook";
            String selected=hook;
            MethodNode wrapper=node.methods.stream().filter(m->m.name.equals(selected)).findFirst().orElseThrow();
            int delegates=0;
            for(var instruction:wrapper.instructions)if(instruction instanceof MethodInsnNode call
                    &&call.owner.equals("cn/zzydd/ricktechnology/addon/weapon/WeaponMovement")&&call.name.equals("acceleration")){
                assert call.desc.equals("(Lnet/minecraft/world/entity/Entity;F)F");delegates++;
            }
            assert delegates==1:"Single acceleration hook delegates to actual WeaponMovement policy";
        }
        if(node.name.equals("net/minecraft/world/entity/LivingEntity")) {
            for(String name:List.of("m_21161_","m_6515_")){
                MethodNode mitigation=node.methods.stream().filter(m->m.name.equals(name)).findFirst().orElseThrow();
                assert java.util.stream.StreamSupport.stream(mitigation.instructions.spliterator(),false).anyMatch(i->
                    i instanceof MethodInsnNode call&&call.name.contains("rtaddon$weaponMitigation")):"Native armor/magic tags require the exact weapon-scope hook";
            }
            MethodNode magic=node.methods.stream().filter(m->m.name.equals("m_6515_")).findFirst().orElseThrow();
            for(String hook:List.of("rtaddon$hasTransitResistance","rtaddon$transitResistance")){
                long calls=java.util.stream.StreamSupport.stream(magic.instructions.spliterator(),false)
                        .filter(i->i instanceof MethodInsnNode call && call.name.contains(hook)).count();
                assert calls==1:"Missing or duplicated portal buffer hook "+hook+" calls="+calls;
            }
            assert java.util.stream.StreamSupport.stream(magic.instructions.spliterator(),false).anyMatch(i->
                i instanceof MethodInsnNode call&&call.name.contains("rtaddon$weaponProtection")):"Protection and projectile protection require the local enchantment argument view";
            MethodNode cure=node.methods.stream().filter(m->m.name.equals("curePotionEffects")).findFirst().orElseThrow();
            assert java.util.stream.StreamSupport.stream(cure.instructions.spliterator(),false).anyMatch(i->
                i instanceof MethodInsnNode call&&call.name.contains("rtaddon$milkProtection")):"Forge cure predicate must pass through the narrow milk hook";
            MethodNode milk=node.methods.stream().filter(m->m.name.contains("rtaddon$milkProtection")).findFirst().orElseThrow();
            assert java.util.stream.StreamSupport.stream(milk.instructions.spliterator(),false).anyMatch(i->
                i instanceof MethodInsnNode call&&call.name.equals("blocks")&&call.owner.endsWith("/AftermathMilkProtection"));
            MethodNode clear=node.methods.stream().filter(m->m.name.equals("m_21219_")).findFirst().orElseThrow();
            assert java.util.stream.StreamSupport.stream(clear.instructions.spliterator(),false).noneMatch(i->
                i instanceof MethodInsnNode call&&call.name.contains("rtaddon$milkProtection")):"Commands must retain native clearing";
            MethodNode totem=node.methods.stream().filter(m->m.name.equals("m_21262_")).findFirst().orElseThrow();
            int instructions=0,hooks=0;
            for(var i:totem.instructions){
                if(i instanceof MethodInsnNode call&&call.name.contains("rtaddon$voidLethal")){assert instructions>8:"Rescue is not a HEAD hook";hooks++;}
                if(i.getOpcode()>=0)instructions++;
            }
            assert hooks>=2:"Every native totem return has a lower-priority rescue decision";
            MethodNode rescue=node.methods.stream().filter(m->m.name.contains("rtaddon$voidLethal")).findFirst().orElseThrow();
            boolean readNativeResult=false,branch=false;
            for(var i:rescue.instructions){
                if(i instanceof MethodInsnNode call&&call.name.equals("getReturnValueZ"))readNativeResult=true;
                if(readNativeResult&&i instanceof JumpInsnNode)branch=true;
                if(i instanceof MethodInsnNode call&&call.name.equals("protectLethal"))assert branch:"Native totem success must bypass phase";
            }
        }
        if(node.name.equals("net/minecraft/world/entity/player/Player")) {
            assert node.interfaces.contains("cn/zzydd/ricktechnology/addon/weapon/WeaponMotionAccess"):"Firing state belongs to this player instance";
            assert node.methods.stream().anyMatch(m->m.name.equals("rtaddon$weaponFiring")&&m.desc.equals("()Z"));
            assert node.methods.stream().anyMatch(m->m.name.equals("rtaddon$weaponFiring")&&m.desc.equals("(Z)V"));
            MethodNode tick=node.methods.stream().filter(m->m.name.equals("m_8119_")).findFirst().orElseThrow();
            int nativeIdentity=0;
            for(var instruction:tick.instructions)if(instruction instanceof MethodInsnNode call&&call.name.equals("m_5833_"))nativeIdentity++;
            assert nativeIdentity>0:"Phase must retain native spectator identity and gravity";
            assert node.methods.stream().anyMatch(m->m.name.contains("rtaddon$phaseTravel"));
        }
        if(node.name.equals("net/minecraft/client/renderer/entity/LivingEntityRenderer")) {
            boolean alpha=node.methods.stream().filter(m->m.name.contains("rtaddon$phaseAlpha"))
                .anyMatch(m->{for(var i:m.instructions)if(i instanceof LdcInsnNode c&&Float.valueOf(.5f).equals(c.cst))return true;return false;});
            assert alpha:"Phase skin must render with literal 0.5 alpha";
        }
        if(node.name.equals("net/minecraft/server/network/ServerGamePacketListenerImpl")) {
            MethodNode move=node.methods.stream().filter(m->m.name.equals("m_7185_")).findFirst().orElseThrow();
            boolean mainThread=false,validated=false,guarded=false;int horizontalClamps=0,verticalClamps=0;
            for(var instruction:move.instructions)if(instruction instanceof MethodInsnNode call) {
                if(call.owner.equals("net/minecraft/network/protocol/PacketUtils"))mainThread=true;
                if(call.name.equals("m_143663_"))validated=true;
                if(call.name.equals("m_143609_"))horizontalClamps++;
                if(call.name.equals("m_143653_"))verticalClamps++;
                if(call.name.contains("rtaddon$phaseMove")){
                    assert mainThread&&validated&&horizontalClamps==2&&verticalClamps==1;
                    assert call.desc.endsWith(";DDD)V"):"Use the three native clamped double locals";
                    guarded=true;
                }
            }
            assert guarded&&horizontalClamps==2&&verticalClamps==1:"Phase guard must reuse native validation/clamps, never repeat them";
            for(MethodNode method:node.methods)if(method.name.contains("rtaddon$phaseMove"))
                for(var instruction:method.instructions)if(instruction instanceof MethodInsnNode call)
                    assert !call.owner.equals("net/minecraft/network/protocol/game/ServerboundMovePlayerPacket")
                        &&!(call.owner.equals("java/lang/Double")&&call.name.equals("isFinite"))
                        :"Phase hook must not reread/revalidate raw packet coordinates";
        }
    }
    private static void verifyHeightHooks(ClassNode node) {
        for (String name:List.of("createPair","completePendingPair")) {
            var method=node.methods.stream().filter(m->m.name.equals(name)).findFirst().orElseThrow();
            int tickets=callPosition(method,"cn/zzydd/mcmod/rick_technology/portal/PortalEntity","acquireChunkTickets");
            int insert=callPosition(method,node.name,"addDestination");
            int commit=callPosition(method,node.name,"commit");
            assert tickets>=0 && insert>tickets && commit>insert:"Tickets -> corrected insert -> charge on "+name;
        }
        var corrected=node.methods.stream().filter(m->m.name.equals("addDestination")).findFirst().orElseThrow();
        assert callPosition(corrected,"cn/zzydd/mcmod/rick_technology/api/PortalLifecycle","post")>=0;
        assert callPosition(corrected,"net/minecraft/server/level/ServerLevel","m_7967_")>
               callPosition(corrected,"cn/zzydd/mcmod/rick_technology/api/PortalLifecycle","post");
    }
    private static void assertSubscribed(MethodNode handler,String event) {
        assert handler.desc.equals("(Lcn/zzydd/mcmod/rick_technology/api/"+event+";)V")
                && handler.visibleAnnotations!=null && handler.visibleAnnotations.stream().anyMatch(a->
                a.desc.equals("Lnet/minecraftforge/eventbus/api/SubscribeEvent;")) : "Missing subscriber for "+event;
    }
    private static void verifyFailureOutcomeHook(ClassNode node) throws java.io.IOException {
        String selection="cn/zzydd/ricktechnology/addon/server/SelectionService";
        MethodNode cost=methodCalling(node,"cn/zzydd/ricktechnology/addon/upgrade/UpgradePower","enterCostPolicy");
        int call=callPosition(cost,"com/llamalad7/mixinextras/injector/wrapoperation/Operation","call");
        int enter=callPosition(cost,"cn/zzydd/ricktechnology/addon/upgrade/UpgradePower","enterCostPolicy");
        assert call>=0 && enter>=0 && !cost.tryCatchBlocks.isEmpty() &&
                callPositionAfter(cost,"com/llamalad7/mixinextras/injector/wrapoperation/Operation","call",enter)>enter
                && callPosition(cost,"cn/zzydd/mcmod/rick_technology/api/PortalLifecycle$Scope","close")>enter
                : "Weapon input must retain the cost snapshot and release it on exceptions";
        var listener=classNode("cn.zzydd.ricktechnology.addon.portal.NativePortalEvents");
        var intent=methodCalling(listener,selection,"offer");
        assertSubscribed(intent,"PortalFire$Intent");
        int consume=callPosition(intent,selection,"offer");
        int heat=callPosition(intent,"cn/zzydd/ricktechnology/addon/emergency/EmergencyHeat","rejectFire");
        assert heat>consume && callPosition(intent,"cn/zzydd/mcmod/rick_technology/api/PortalFire$Intent","reject")>heat
                : "Consume the selected target before the heat veto";
        assert node.methods.stream().noneMatch(method->method.name.contains("rtaddon$creationFailureMessage")
                ||method.name.contains("rtaddon$preparingGuard")):"Failure observation leaked back into the packet handler";
        var guard=node.methods.stream().filter(method->method.name.contains("rtaddon$refreshGuard")).findFirst().orElseThrow();
        int original=callPosition(guard,"com/llamalad7/mixinextras/injector/wrapoperation/Operation","call");
        assert original>=0 && callPosition(guard,"cn/zzydd/ricktechnology/addon/compat/CooldownAccess","rtaddon$isBlast")>original;
        var nativeFire=methodCalling(node,node.name,guard.name);
        String reply="cn/zzydd/mcmod/rick_technology/network/PortalFireReply";
        int gate=callPosition(nativeFire,"cn/zzydd/mcmod/rick_technology/api/PortalFire$Intent","rejected");
        assert gate>=0 && callPosition(nativeFire,node.name,guard.name)>gate
                && callPosition(nativeFire,node.name,"early")>=0 && callPosition(nativeFire,reply,"returned")>=0
                : "Lost native refusal or routing";
        String result="cn/zzydd/mcmod/rick_technology/api/PortalFire$Result";
        String life="cn/zzydd/mcmod/rick_technology/api/PortalLifecycle";
        var early=node.methods.stream().filter(m->m.name.equals("early")).findFirst().orElseThrow();
        assert callPosition(early,result,"<init>")>=0;
        var terminal=classNode(reply.replace('/','.'));
        var finish=methodCalling(terminal,result,"<init>");
        var cooldown=methodCalling(node,"cn/zzydd/ricktechnology/addon/weapon/WeaponService","nativePortalCooldown");
        assert callPosition(finish,node.name,"opened")>=0 && methodCalling(node,node.name,cooldown.name).name.equals("opened")
                : "A hot opening must keep the weapon-specific cooldown for the original gun";
        for (var method:List.of(early,finish))
            assert callPosition(method,life,"post")>callPosition(method,result,"<init>") : "Result never reaches Forge";
        assert callPosition(finish,result,"genericFailureSuppressed")>callPosition(finish,life,"post");
        assert terminal.methods.stream().anyMatch(m->m.name.equals("accept") && callPosition(m,reply,finish.name)>=0)
                : "Cold callback must deliver the same result";
    }
    private static MethodNode methodCalling(ClassNode node,String owner,String name) {
        var matches=node.methods.stream().filter(method->callPosition(method,owner,name)>=0).toList();
        assert matches.size()==1:"Expected one transformed caller of "+owner+"."+name+", got "+matches.size();
        return matches.get(0);
    }
    private static int callPosition(MethodNode method,String owner,String name){return callPositionAfter(method,owner,name,-1);}
    private static int callPositionAfter(MethodNode method,String owner,String name,int after) {
        for(int i=after+1;i<method.instructions.size();i++) {
            var instruction=method.instructions.get(i);
            if(instruction instanceof MethodInsnNode call&&call.owner.equals(owner)&&call.name.equals(name))return i;
        }
        return -1;
    }
    private static byte[] readInput(String name)throws java.io.IOException {
        try(var in=MixinTransformTest.class.getClassLoader().getResourceAsStream(name.replace('.','/')+".class")) {
            if(in==null)throw new java.io.IOException("Missing class "+name);
            return ForgeMilkCureFixture.prepare(name,ForgeInventoryTickFixture.prepare(name,in.readAllBytes()));
        }
    }
    private static void verifyCooldownCause(byte[] transformed)throws Exception {
        String target="net.minecraft.world.item.ItemCooldowns";
        ClassLoader loader=new ClassLoader(MixinTransformTest.class.getClassLoader()) {
            @Override protected Class<?> loadClass(String name,boolean resolve)throws ClassNotFoundException {
                if(!name.equals(target)&&!name.startsWith(target+"$"))return super.loadClass(name,resolve);
                synchronized(getClassLoadingLock(name)) {
                    Class<?> found=findLoadedClass(name);
                    if(found==null)try {
                        byte[] bytes=name.equals(target)?transformed:getParent().getResourceAsStream(name.replace('.','/')+".class").readAllBytes();
                        found=defineClass(name,bytes,0,bytes.length);
                    } catch(java.io.IOException error){throw new ClassNotFoundException(name,error);}
                    if(resolve)resolveClass(found);return found;
                }
            }
        };
        Class<?> type=loader.loadClass(target),item=Class.forName("net.minecraft.world.item.Item",false,loader);
        Object cooldown=type.getConstructor().newInstance();
        var add=type.getMethod("m_41524_",item,int.class);var remove=type.getMethod("m_41527_",item);
        var mark=type.getMethod("rtaddon$markBtc",item);var btc=type.getMethod("rtaddon$isBtc",item);
        var markBlast=type.getMethod("rtaddon$markBlast",item);var blast=type.getMethod("rtaddon$isBlast",item);
        var tick=type.getMethod("m_41518_");
        add.invoke(cooldown,null,5);assert !(Boolean)btc.invoke(cooldown,new Object[]{null});
        mark.invoke(cooldown,new Object[]{null});assert (Boolean)btc.invoke(cooldown,new Object[]{null});
        add.invoke(cooldown,null,2);assert !(Boolean)btc.invoke(cooldown,new Object[]{null});
        mark.invoke(cooldown,new Object[]{null});remove.invoke(cooldown,new Object[]{null});
        assert !(Boolean)btc.invoke(cooldown,new Object[]{null});
        add.invoke(cooldown,null,1);mark.invoke(cooldown,new Object[]{null});type.getMethod("m_41518_").invoke(cooldown);
        assert !(Boolean)btc.invoke(cooldown,new Object[]{null});
        assert !(Boolean)blast.invoke(cooldown,new Object[]{null});
        // Only our explicitly attributed overlay may be ignored by emergency escape.
        add.invoke(cooldown,null,60);
        assert !(Boolean)btc.invoke(cooldown,new Object[]{null})&&!(Boolean)blast.invoke(cooldown,new Object[]{null}):"Ordinary cooldown is never a blast overlay";
        markBlast.invoke(cooldown,new Object[]{null});
        assert (Boolean)blast.invoke(cooldown,new Object[]{null})&&!(Boolean)btc.invoke(cooldown,new Object[]{null});
        for(int elapsed=0;elapsed<59;elapsed++)tick.invoke(cooldown);
        assert (Boolean)blast.invoke(cooldown,new Object[]{null}):"Overlay keeps provenance until the exact native expiry";
        tick.invoke(cooldown);assert !(Boolean)blast.invoke(cooldown,new Object[]{null});
        add.invoke(cooldown,null,60);markBlast.invoke(cooldown,new Object[]{null});
        add.invoke(cooldown,null,200);mark.invoke(cooldown,new Object[]{null});
        assert (Boolean)btc.invoke(cooldown,new Object[]{null})&&!(Boolean)blast.invoke(cooldown,new Object[]{null}):"BTC replacing an overlay cannot inherit the emergency exemption";
        add.invoke(cooldown,null,60);markBlast.invoke(cooldown,new Object[]{null});
        assert (Boolean)blast.invoke(cooldown,new Object[]{null})&&!(Boolean)btc.invoke(cooldown,new Object[]{null}):"Native replacement clears prior BTC attribution";
        add.invoke(cooldown,null,3);
        assert !(Boolean)blast.invoke(cooldown,new Object[]{null})&&!(Boolean)btc.invoke(cooldown,new Object[]{null}):"Ordinary replacement clears both causes";
        markBlast.invoke(cooldown,new Object[]{null});remove.invoke(cooldown,new Object[]{null});
        assert !(Boolean)blast.invoke(cooldown,new Object[]{null});
    }
}
