package cn.zzydd.ricktechnology.addon.client;

import cn.zzydd.mcmod.rick_technology.client.api.PanelScroll;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.LinkedHashMap;
import java.util.Map;

/** Native widgets move with the elastic list, so mouse and keyboard target the displayed row. */
abstract class ScrollListScreen extends Screen {
    protected final PanelScroll list = new PanelScroll();
    private final Map<AbstractWidget,Integer> rowPositions = new LinkedHashMap<>();
    private int listLeft, listRight, listTop, listBottom;
    private boolean dragging;

    ScrollListScreen(Component title) { super(title); }

    protected final void layoutList(int left, int right, int top, int height, int total, int visible) {
        listLeft = left; listRight = right; listTop = top; listBottom = top + height;
        list.layout(right, top, height, total, visible);
    }
    protected final void clearListWidgets() { rowPositions.clear(); }
    protected final <T extends AbstractWidget> T addRow(T widget) {
        rowPositions.put(widget, widget.getY());
        return addRenderableWidget(widget);
    }
    protected abstract void listMoved();
    protected void scrollingStarted() {}
    private void moved(int before) {
        if (before != list.offset()) listMoved();
    }
    @Override public boolean mouseScrolled(double x, double y, double delta) {
        int before = list.offset();
        if (x >= listLeft && x < listRight && y >= listTop && y < listBottom && list.wheel(delta)) {
            scrollingStarted();
            moved(before);
            return true;
        }
        return super.mouseScrolled(x,y,delta);
    }
    @Override public boolean mouseClicked(double x, double y, int button) {
        int before = list.offset();
        if (button == 0 && list.press(x,y)) {
            dragging = true;
            scrollingStarted();
            moved(before);
            return true;
        }
        return super.mouseClicked(x,y,button);
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy) {
        if (dragging && button == 0) {
            int before = list.offset();
            list.drag(x,y);
            moved(before);
            return true;
        }
        return super.mouseDragged(x,y,button,dx,dy);
    }
    @Override public boolean mouseReleased(double x,double y,int button) {
        if (dragging && button == 0) { dragging=false; list.release(); return true; }
        return super.mouseReleased(x,y,button);
    }
    @Override public void render(GuiGraphics graphics,int x,int y,float partial) {
        int displacement = list.bounce();
        rowPositions.forEach((widget,baseline) -> widget.setY(baseline + displacement));
        for (var child : children()) {
            if (!(child instanceof net.minecraft.client.gui.components.Renderable item)) continue;
            if (item instanceof AbstractWidget widget && rowPositions.containsKey(widget)) {
                graphics.enableScissor(listLeft,listTop,listRight,listBottom);
                try { item.render(graphics,x,y,partial); }
                finally { graphics.disableScissor(); }
            } else item.render(graphics,x,y,partial);
        }
        list.draw(graphics);
    }
}
