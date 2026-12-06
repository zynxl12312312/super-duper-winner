package com.minecraftphone;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * Edit mode. Mouse: drag to move, scroll to rotate. Keys (all rebindable in Controls > Minecraft Phone):
 * bigger / smaller / reset, plus the tilt keys to rotate. On-screen buttons do the same. Esc or Enter saves and exits.
 */
public class PhoneEditScreen extends Screen {
    private static final String[] BUTTONS = {"Smaller", "Bigger", "Reset", "Done"};
    private static final int BW = 54, BH = 14, GAP = 4, BAR_Y = 24;
    private static final float STEP = 0.03f;

    private boolean dragging;
    private double grabX, grabY;

    public PhoneEditScreen() { super(Component.literal("Move phone")); }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float pt) { }

    private static String keyName(KeyMapping k) { return k.getTranslatedKeyMessage().getString(); }

    private int barX() { return width / 2 - (BUTTONS.length * BW + (BUTTONS.length - 1) * GAP) / 2; }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        PhoneRender.drawHud(g);

        String hint = "Drag: move   Scroll / " + keyName(PhoneModClient.rotL) + " " + keyName(PhoneModClient.rotR)
                + ": rotate   " + keyName(PhoneModClient.editBigger) + " / " + keyName(PhoneModClient.editSmaller)
                + ": size   " + keyName(PhoneModClient.editReset) + ": reset   Esc: save";
        int tw = font.width(hint);
        g.fill(width / 2 - tw / 2 - 6, 4, width / 2 + tw / 2 + 6, 18, 0xAA000000);
        g.drawCenteredString(font, hint, width / 2, 7, 0xFFFFFFFF);

        for (int i = 0; i < BUTTONS.length; i++) {
            int x = barX() + i * (BW + GAP);
            boolean hover = mx >= x && mx < x + BW && my >= BAR_Y && my < BAR_Y + BH;
            g.fill(x, BAR_Y, x + BW, BAR_Y + BH, hover ? 0xFF5A3FD0 : 0xCC2A2A2E);
            g.drawCenteredString(font, BUTTONS[i], x + BW / 2, BAR_Y + 3, 0xFFFFFFFF);
        }
        int pct = Math.round(PhoneModClient.cfg.hudHeightFraction * 100f);
        g.drawCenteredString(font, "Size " + pct + "%", width / 2, BAR_Y + BH + 5, 0xFFFFFFFF);
    }

    private void bigger() { PhoneConfig c = PhoneModClient.cfg; c.hudHeightFraction = Math.min(0.9f, c.hudHeightFraction + STEP); }
    private void smaller() { PhoneConfig c = PhoneModClient.cfg; c.hudHeightFraction = Math.max(0.15f, c.hudHeightFraction - STEP); }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        double mx = e.x(), my = e.y();
        if (my >= BAR_Y && my < BAR_Y + BH && mx >= barX() && mx < barX() + BUTTONS.length * (BW + GAP)) {
            int i = (int) ((mx - barX()) / (BW + GAP));
            switch (i) {
                case 0 -> smaller();
                case 1 -> bigger();
                case 2 -> PhoneModClient.cfg.resetLayout();
                default -> onClose();
            }
            return true;
        }
        PhoneConfig c = PhoneModClient.cfg;
        dragging = true;
        grabX = mx - c.hudX * width;
        grabY = my - c.hudY * height;
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (!dragging) return true;
        PhoneConfig c = PhoneModClient.cfg;
        c.hudX = clamp((float) ((e.x() - grabX) / width));
        c.hudY = clamp((float) ((e.y() - grabY) / height));
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) { dragging = false; return true; }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        PhoneModClient.cfg.addTilt((float) sy * 5f);
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (e.key() == GLFW.GLFW_KEY_ESCAPE || e.key() == GLFW.GLFW_KEY_ENTER) { onClose(); return true; }
        if (PhoneModClient.editBigger.matches(e)) bigger();
        else if (PhoneModClient.editSmaller.matches(e)) smaller();
        else if (PhoneModClient.editReset.matches(e)) PhoneModClient.cfg.resetLayout();
        else if (PhoneModClient.rotL.matches(e)) PhoneModClient.cfg.addTilt(-3f);
        else if (PhoneModClient.rotR.matches(e)) PhoneModClient.cfg.addTilt(3f);
        else if (e.key() == GLFW.GLFW_KEY_KP_ADD) bigger();
        else if (e.key() == GLFW.GLFW_KEY_KP_SUBTRACT) smaller();
        return true;
    }

    private static float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }

    @Override
    public void onClose() {
        PhoneModClient.cfg.save();
        super.onClose();
    }
}
