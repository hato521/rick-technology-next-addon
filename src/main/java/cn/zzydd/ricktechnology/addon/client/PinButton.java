/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 本类直接引用：
 * {@code network/AddonNetwork.java}、{@code Diagnostics.java}
 * 反向引用（改接口/语义时同步核对）：
 * {@code client/EmergencyControls.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.ricktechnology.addon.Diagnostics;
import cn.zzydd.ricktechnology.addon.network.AddonNetwork;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import java.util.Objects;
import java.util.UUID;

/** Shared five-point star within the original row; state remains server-confirmed. */
final class PinButton extends PanelIconButton {
    static final int WIDTH=19;
    private UUID waypoint;
    private String waypointName;
    private boolean pinned;

    PinButton(int x,int y) {
        super(x,y,WIDTH,19,Component.empty(),button->((PinButton)button).requestPin());
        clearEntry();
    }
    void bind(UUID id,String name,boolean selected) {
        visible=true;active=true;
        if(id.equals(waypoint)&&Objects.equals(name,waypointName)&&selected==pinned)return;
        waypoint=id;waypointName=name;pinned=selected;
        Component description=Component.translatable("gui.rick_technology_addon."+(pinned?"pin_on":"pin_off"),name);
        setMessage(description); // Native keyboard narration describes the state and the action.
        setTooltip(Tooltip.create(description));
    }
    void clearEntry() {visible=false;active=false;waypoint=null;waypointName=null;}
    private void requestPin() {
        if(waypoint==null||!visible||!active)return;
        // Use the UUID actually shown in the last frame, even if a reply reordered the rows meanwhile.
        Diagnostics.info("EMERGENCY_PIN_REQUESTED","waypoint",waypoint,"displayedPinned",pinned);
        AddonNetwork.send(new AddonNetwork.Pin(waypoint));
    }
    @Override public void renderString(GuiGraphics graphics,Font font,int color) {
        UniverseActionButton.drawStar(graphics,getX(),getY(),getWidth(),getHeight(),pinned,active);
    }
}
