package bin.cnpccar.client;

import bin.cnpccar.mixin.client.VehicleScrollAccess;
import java.util.*;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.math.MathHelper;
import noppes.npcs.client.gui.util.GuiCustomScroll;

/** Native CNPC list, with checkbox and rectangular selection matching the source wand. */
final class VehicleWandScroll extends GuiCustomScroll {
    private final VehicleWandScreen owner;
    private final Set<String> beforeDrag = new LinkedHashSet<>();
    private int startX, startY, mouseX, mouseY;
    private boolean dragging, rectangle;
    private long lastScroll;
    VehicleWandScroll(VehicleWandScreen owner) { super(owner, 0, true); this.owner = owner; }
    private VehicleScrollAccess access() { return (VehicleScrollAccess)(Object)this; }
    private int offset() { return access().cnpccar$scrollY(); }
    private void scroll(int amount) { access().cnpccar$scrollY(MathHelper.clamp(offset() + amount, 0, Math.max(0, access().cnpccar$maxScrollY()))); }
    @Override public void mouseClicked(int x, int y, int button) { }
    boolean pointerDown(int x, int y, int button) {
        if (button != 0 || x < guiLeft + 2 || x >= guiLeft + getXSize() - 12 || y < guiTop + 2 || y >= guiTop + getYSize() - 2) return false;
        beforeDrag.clear();
        if (GuiScreen.isShiftKeyDown() || GuiScreen.isCtrlKeyDown()) beforeDrag.addAll(getSelectedList());
        startX = mouseX = x; mouseY = y; startY = y + offset(); dragging = true; rectangle = false; lastScroll = System.nanoTime();
        int row = Math.floorDiv(y - guiTop - 4 + offset(), 14); Set<String> next = new LinkedHashSet<>(beforeDrag);
        if (row >= 0 && row < getList().size()) { String label = getList().get(row); if (!next.add(label)) next.remove(label); setSelected(label); }
        else selected = -1;
        setSelectedList(new HashSet<>(next)); owner.selectionChanged(); return true;
    }
    boolean pointerDrag(int x, int y, int button) {
        if (!dragging || button != 0) return false;
        mouseX = x; mouseY = y;
        if (Math.abs(x - startX) > 3 || Math.abs(y + offset() - startY) > 3) rectangle = true;
        if (rectangle) selectRectangle(); return true;
    }
    boolean pointerUp(int button) { if (!dragging || button != 0) return false; cancelDrag(); return true; }
    void cancelDrag() { dragging = false; rectangle = false; beforeDrag.clear(); }
    private void selectRectangle() {
        Set<String> next = new LinkedHashSet<>(beforeDrag);
        int endY = MathHelper.clamp(mouseY, guiTop + 2, guiTop + getYSize() - 2) + offset();
        int left = Math.min(startX, mouseX), right = Math.max(startX, mouseX), top = Math.min(startY, endY), bottom = Math.max(startY, endY);
        for (int i = 0; i < getList().size(); i++) {
            int row = guiTop + 4 + i * 14;
            if (right >= guiLeft + 2 && left <= guiLeft + getXSize() - 12 && bottom >= row && top <= row + 14) next.add(getList().get(i));
        }
        setSelectedList(new HashSet<>(next)); owner.selectionChanged();
    }
    @Override protected void drawItems() {
        for (int i = 0; i < getList().size(); i++) {
            int y = 4 + i * 14 - offset();
            if (y < 4 || y + 12 >= getYSize()) continue;
            boolean checked = getSelectedList().contains(getList().get(i));
            Gui.drawRect(4, y, 13, y + 9, 0xFFCCCCCC); Gui.drawRect(5, y + 1, 12, y + 8, 0xFF333333);
            if (checked) { Gui.drawRect(6, y + 3, 8, y + 7, 0xFF44BBDD); Gui.drawRect(8, y + 2, 11, y + 5, 0xFF44BBDD); }
            String text = fontRenderer.trimStringToWidth(getList().get(i), getXSize() - 30);
            fontRenderer.drawString(text, 17, y, checked ? 0x66CCFF : 0xFFFFFF);
        }
    }
    @Override public void drawScreen(int x, int y, float partial, int wheel) {
        if (dragging && rectangle && System.nanoTime() - lastScroll >= 70_000_000L) {
            scroll(mouseY < guiTop + 12 ? -14 : mouseY > guiTop + getYSize() - 12 ? 14 : 0);
            lastScroll = System.nanoTime(); selectRectangle();
        }
        super.drawScreen(x, y, partial, wheel);
        if (dragging && rectangle) {
            if (wheel != 0) selectRectangle();
            int left = MathHelper.clamp(Math.min(startX, mouseX), guiLeft + 2, guiLeft + getXSize() - 12);
            int right = MathHelper.clamp(Math.max(startX, mouseX), guiLeft + 2, guiLeft + getXSize() - 12);
            int top = MathHelper.clamp(Math.min(startY - offset(), mouseY), guiTop + 2, guiTop + getYSize() - 2);
            int bottom = MathHelper.clamp(Math.max(startY - offset(), mouseY), guiTop + 2, guiTop + getYSize() - 2);
            Gui.drawRect(left, top, right, bottom, 0x3344BBDD);
            Gui.drawRect(left, top, right, top + 1, 0xFF44BBDD); Gui.drawRect(left, bottom - 1, right, bottom, 0xFF44BBDD);
            Gui.drawRect(left, top, left + 1, bottom, 0xFF44BBDD); Gui.drawRect(right - 1, top, right, bottom, 0xFF44BBDD);
        }
    }
}
