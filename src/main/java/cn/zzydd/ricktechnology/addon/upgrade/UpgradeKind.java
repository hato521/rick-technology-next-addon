/** 与本体联动：模块类型按本体绿/黄枪识别；注册和效果分别由 UpgradeRegistry/ModuleStore 接入。
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code RickTechnologyAddon.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code upgrade/ModuleStore.java}、{@code upgrade/OverloadEnchantment.java}
 * {@code upgrade/UpgradeItem.java}、{@code upgrade/UpgradeRegistry.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.upgrade;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.ricktechnology.addon.RickTechnologyAddon;

public enum UpgradeKind {
    GREEN_REAGENT("infinite_green_reagent_module",1),
    YELLOW_REAGENT("infinite_yellow_reagent_module",2),
    ANTI_CRUSH("anti_crush_module",4),
    VOID("into_the_void_upgrade",8),
    LETHAL("lethal_reagent_module",32),
    INTERDIMENSIONAL_ANCHOR("interdimensional_anchor_upgrade",128),
    DICE("dice_module",256);
    public final String path;
    public final int flag;
    private final String id;
    private static final java.util.Map<String,UpgradeKind> BY_ID;
    static {
        var kinds=new java.util.HashMap<String,UpgradeKind>();
        for(var kind:values())kinds.put(kind.id,kind);
        BY_ID=java.util.Map.copyOf(kinds);
    }
    UpgradeKind(String path,int flag){this.path=path;this.flag=flag;this.id=RickTechnologyAddon.ID+":"+path;}
    public String id(){return id;}
    public boolean reagent(){return this==GREEN_REAGENT||this==YELLOW_REAGENT;}
    public boolean fits(PortalGunTier tier) {
        return switch(tier){
            case PROTOTYPE -> false;
            case RICK -> this!=YELLOW_REAGENT;
            case EVIL_MORTY -> this!=GREEN_REAGENT;
        };
    }
    public static UpgradeKind byId(String id){return BY_ID.get(id);}
}
