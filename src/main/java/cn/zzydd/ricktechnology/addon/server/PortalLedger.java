/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code Diagnostics.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code server/EmergencyService.java}、{@code portal/PortalHooks.java}
 * {@code portal/NativePortalEvents.java}、{@code server/RefundService.java}、{@code weapon/LaserPath.java}（光线实际通过后取消未使用退款）
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.server;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.upgrade.DiceBilling;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/** Durable unpaid receipts and one emergency waypoint ID per owner. No portal/entity references. */
public final class PortalLedger extends SavedData {
    public static final String NAME="rick_technology_addon_portals";
    public record Wallet(UUID owner,UUID gun) {}
    public record Amount(long energy,long fluid,long overload) {
        public Amount(long energy,long fluid){this(energy,fluid,0);}
        public boolean empty() { return energy<=0 && fluid<=0 && overload<=0; }
    }
    public record Receipt(Wallet wallet,Amount amount,boolean dice) {}
    public record Award(long price,DiceBilling.Prize prize) {}
    private final Map<UUID,Map<UUID,List<Award>>> awards=new HashMap<>();
    public boolean hasAwards(UUID owner) { return awards.containsKey(owner); }
    private void queueAward(Wallet wallet,Award award) {
        awards.computeIfAbsent(wallet.owner(),ignored->new HashMap<>())
                .computeIfAbsent(wallet.gun(),ignored->new ArrayList<>()).add(award);
    }
    public List<Award> takeAwards(Wallet wallet) {
        var guns=awards.get(wallet.owner());
        if (guns==null) return List.of();
        var result=guns.remove(wallet.gun());
        if (result==null) return List.of();
        if (guns.isEmpty()) awards.remove(wallet.owner());
        setDirty();
        return result;
    }
    private final Map<UUID,Receipt> unused=new HashMap<>();
    private final Map<UUID,Map<UUID,Amount>> credits=new HashMap<>();
    private final Map<UUID,UUID> pins=new HashMap<>();
    public static PortalLedger get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(PortalLedger::load,PortalLedger::new,NAME);
    }
    public UUID pin(UUID owner) { return pins.get(owner); }
    public void pin(UUID owner,UUID waypoint) {
        if (waypoint==null) pins.remove(owner);else pins.put(owner,waypoint);
        setDirty();
    }
    public void charged(UUID pair,UUID owner,UUID gun,int energy,int fluid) {
        charged(pair,owner,gun,energy,fluid,0);
    }
    public void charged(UUID pair,UUID owner,UUID gun,int energy,int fluid,int overload) {
        charged(pair,owner,gun,energy,fluid,overload,false);
    }
    public void charged(UUID pair,UUID owner,UUID gun,int energy,int fluid,int overload,boolean dice) {
        if (energy<=0 && fluid<=0 && overload<=0) return;
        if (unused.putIfAbsent(pair,new Receipt(new Wallet(owner,gun),new Amount(Math.max(0,energy),Math.max(0,fluid),Math.max(0,overload)),dice))!=null)
            Diagnostics.warn("REFUND_DUPLICATE_CHARGE","pair",pair);
        setDirty();
    }
    /** Consume the prepaid ticket before rolling; both ends and later crossings share one receipt. */
    public UUID traversed(UUID pair) {
        var receipt=unused.remove(pair);
        if (receipt==null) return null;
        setDirty();
        Diagnostics.info("PORTAL_USED","pair",pair);
        if (!receipt.dice() || receipt.amount().fluid()<=0) return null;
        var prize=DiceBilling.roll();
        if (prize==DiceBilling.Prize.PAY) return null;
        queueAward(receipt.wallet(),new Award(receipt.amount().fluid(),prize));
        return receipt.wallet().owner();
    }
    // 【迁移】LEGACY_1_0_1_MIGRATION: only retire the old pair; earned wallet credits are independent.
    public void retireLegacy(UUID pair) {
        if (unused.remove(pair) != null) {
            setDirty();
            Diagnostics.info("【迁移】LEGACY_RECEIPT_RETIRED", "pair", pair);
        }
    }
    /** Removal before crediting makes closing from both endpoints idempotent. */
    public boolean closed(UUID pair) {
        Receipt receipt=unused.remove(pair);
        if (receipt==null) return false;
        Map<UUID,Amount> account=credits.computeIfAbsent(receipt.wallet().owner(),ignored->new HashMap<>());
        Amount old=account.getOrDefault(receipt.wallet().gun(),new Amount(0,0));
        account.put(receipt.wallet().gun(),new Amount(add(old.energy(),receipt.amount().energy()),add(old.fluid(),receipt.amount().fluid()),add(old.overload(),receipt.amount().overload())));
        setDirty();return true;
    }
    private static long add(long a,long b) { return a>Long.MAX_VALUE-b?Long.MAX_VALUE:a+b; }
    public Map<Wallet,Amount> credits(UUID owner) {
        Map<UUID,Amount> account=credits.get(owner);if(account==null)return Map.of();
        Map<Wallet,Amount> result=new HashMap<>();
        account.forEach((gun,amount)->result.put(new Wallet(owner,gun),amount));
        return result;
    }
    public void paid(Wallet wallet,long energy,long fluid) { paid(wallet,energy,fluid,0); }
    public void paid(Wallet wallet,long energy,long fluid,long overload) {
        Map<UUID,Amount> account=credits.get(wallet.owner());if(account==null)return;
        Amount old=account.get(wallet.gun());if(old==null)return;
        Amount left=new Amount(Math.max(0,old.energy()-Math.max(0,energy)),Math.max(0,old.fluid()-Math.max(0,fluid)),Math.max(0,old.overload()-Math.max(0,overload)));
        if(left.empty())account.remove(wallet.gun());else account.put(wallet.gun(),left);
        if(account.isEmpty())credits.remove(wallet.owner());
        setDirty();
    }
    @Override public CompoundTag save(CompoundTag root) {
        root.putInt("schema",2);
        ListTag receipts=new ListTag(),refunds=new ListTag(),points=new ListTag();
        unused.forEach((pair,receipt)->{CompoundTag t=money(receipt.wallet(),receipt.amount());t.putUUID("pair",pair);if(receipt.dice())t.putBoolean("dice",true);receipts.add(t);});
        credits.forEach((owner,account)->account.forEach((gun,amount)->refunds.add(money(new Wallet(owner,gun),amount))));
        pins.forEach((owner,waypoint)->{CompoundTag t=new CompoundTag();t.putUUID("owner",owner);t.putUUID("waypoint",waypoint);points.add(t);});
        var prizes=new ListTag();
        awards.forEach((owner,guns)->guns.forEach((gun,rows)->rows.forEach(row->{
            var t=new CompoundTag();
            t.putUUID("owner",owner); t.putUUID("gun",gun); t.putLong("price",row.price());
            t.putString("prize",row.prize().name()); prizes.add(t);
        })));
        root.put("diceAwards",prizes);
        root.put("unused",receipts);root.put("credits",refunds);root.put("pins",points);return root;
    }
    private static CompoundTag money(Wallet wallet,Amount amount) {
        CompoundTag tag=new CompoundTag();tag.putUUID("owner",wallet.owner());tag.putUUID("gun",wallet.gun());
        tag.putLong("energy",amount.energy());tag.putLong("fluid",amount.fluid());tag.putLong("overload",amount.overload());return tag;
    }
    public static PortalLedger load(CompoundTag root) {
        PortalLedger ledger=new PortalLedger();
        for(String kind:List.of("unused","credits","pins")) for(Tag row:root.getList(kind,Tag.TAG_COMPOUND)) {
            CompoundTag t=(CompoundTag)row;
            try {
                UUID owner=t.getUUID("owner");
                if(kind.equals("pins")){ledger.pins.put(owner,t.getUUID("waypoint"));continue;}
                Wallet wallet=new Wallet(owner,t.getUUID("gun"));
                Amount amount=new Amount(Math.max(0,t.getLong("energy")),Math.max(0,t.getLong("fluid")),Math.max(0,t.getLong("overload")));
                if(amount.empty())continue;
                if(kind.equals("unused"))ledger.unused.put(t.getUUID("pair"),new Receipt(wallet,amount,t.getBoolean("dice")));
                else ledger.credits.computeIfAbsent(owner,ignored->new HashMap<>()).put(wallet.gun(),amount);
            } catch(RuntimeException error){Diagnostics.error("PORTAL_LEDGER_INVALID",error,"section",kind);}
        }
        for (Tag row:root.getList("diceAwards",Tag.TAG_COMPOUND)) {
            var t=(CompoundTag)row;
            try {
                var prize=DiceBilling.Prize.valueOf(t.getString("prize"));
                if (prize!=DiceBilling.Prize.PAY && t.getLong("price")>0)
                    ledger.queueAward(new Wallet(t.getUUID("owner"),t.getUUID("gun")),new Award(t.getLong("price"),prize));
            } catch (RuntimeException error) { Diagnostics.error("DICE_AWARD_INVALID",error); }
        }
        ledger.setDirty(false);return ledger;
    }
}
