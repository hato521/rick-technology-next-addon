package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.network.UniversePackets;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** Headless state/geometry tests, not a GPU or in-game HUD acceptance test. */
public final class UniversePresentationTest {
    private static final ResourceLocation OVER = new ResourceLocation("rick_technology_addon",
        "universe/00000000-0000-0000-0000-000000000001/overworld");
    private static final ResourceLocation NETHER = new ResourceLocation("rick_technology_addon",
        "universe/00000000-0000-0000-0000-000000000001/nether");
    private static UniversePackets.Enter entry(ResourceLocation dim) {
        return new UniversePackets.Enter(dim, true, Component.literal("C-123 alias"),
            Component.literal("server description"), 0x75A7AD, true, new CompoundTag());
    }
    public static void main(String[] args) {
        rowActions();
        UniverseHudState state = new UniverseHudState();
        state.enter(entry(OVER));
        assert state.entry(OVER) != null && state.entry(NETHER) == null;
        for (int i = 0; i < 300; i++) state.tick(OVER);
        assert state.alpha(0) == 1 : "15 seconds fully opaque";
        for (int i = 0; i < 20; i++) state.tick(OVER);
        assert Math.abs(state.alpha(0) - .5F) < 1e-6;
        state.border(new UniversePackets.Border(OVER, Component.literal("border"), -100, -100, 100, 100));
        assert !state.outside(OVER, 0, 0) && state.outside(OVER, 100, 0);
        assert !state.outside(NETHER, 101, 0) : "Old child warning must not leak";
        for (int i = 0; i < 500; i++) state.tick(OVER);
        assert state.alpha(0) == 0 && state.outside(OVER, 101, 0) : "Boundary has no entry timeout";
        state.enter(entry(NETHER));
        assert state.alpha(0) == 1 && state.entry(NETHER) != null : "Same universe, new child resets timer";
        state.tick(NETHER); state.enter(entry(NETHER));
        assert state.age() == 0 : "Login/re-entry resets even for the same key";
        state.clear();
        assert state.entry(NETHER) == null && !state.outside(OVER, 101, 0);

        assert UniverseHudLayout.SCALE == 1 && UniverseHudLayout.LINE == 10 && UniverseHudLayout.textY(12) == 13;
        int rows = UniverseHudLayout.rowsAvailable(240, 60);
        assert rows > 0 && UniverseHudLayout.bottom(60, rows) <= 236;
        assert UniverseHudLayout.wrapWidth(320) == 292;
        assert UniverseHudLayout.pageStart(80, 20, 5) == 5;
        assert UniverseHudLayout.suppressBtcBoundary(true, 10_000);
        assert !UniverseHudLayout.suppressBtcBoundary(true, 30_000_000);
        assert !UniverseHudLayout.suppressBtcBoundary(true, 33_554_432);
        assert !UniverseHudLayout.suppressBtcBoundary(false, 10_000);
        System.out.println("PASS universe HUD: 15+2 seconds, re-entry, isolated persistent border, 320x240 layout, BTC warning scope");
    }
    private static void rowActions() {
        var confirmation=new cn.zzydd.mcmod.rick_technology.client.screen.DeleteConfirmation<java.util.UUID>();
        var first=java.util.UUID.randomUUID();var second=java.util.UUID.randomUUID();
        assert !confirmation.click(first,3) && confirmation.armed(first,3) : "First click only arms";
        assert !confirmation.click(second,3) : "Another row cannot confirm the first";
        assert !confirmation.click(second,4) : "A changed revision needs a new confirmation";
        assert confirmation.click(second,4) && !confirmation.armed(second,4);
        assert !confirmation.click(first,3);
        confirmation.clear();
        assert !confirmation.click(first,3) : "Page/tab/action changes cancel confirmation";
        for(int screenWidth:new int[]{320,640,1280}) {
            for (int actions=1;actions<=4;actions++) {
                int right=Math.min(350,screenWidth-8)-12;
                int startX=UniverseScreen.firstActionX(right,actions);
                assert startX>100 && startX+(actions-1)*UniverseActionButton.STEP+UniverseActionButton.SIZE==right;
            }
        }
        try(var input=UniversePresentationTest.class.getResourceAsStream("/assets/rick_technology_addon/lang/zh_cn.json")) {
            var language=com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(input,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            String prefix="gui.rick_technology_addon.universe.row_";
            assert language.get(prefix+"lock").getAsString().equals("保护宇宙不被删除");
            assert language.get(prefix+"block").getAsString().equals("宇宙不可被访问");
            String delete=language.get(prefix+"delete").getAsString();
            assert delete.equals("永久删除该宇宙")&&delete.length()==7;
        } catch(java.io.IOException error) { throw new AssertionError(error); }
    }
}
