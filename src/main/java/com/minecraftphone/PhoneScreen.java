package com.minecraftphone;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** Mouse mode: the phone is shown flat and large, and all mouse/keyboard input goes to the browser. ESC to leave. */
public class PhoneScreen extends Screen {
    private static final String[] BUTTONS = {"<", "Home", "Reload", "Rotate", "Image", "Theme", "Info", "Close"};
    private boolean showInfo;
    private String infoText = "";
    private float k;
    private int sx, sy, sw, sh;

    public PhoneScreen() { super(Component.literal("Phone")); }

    private void layout() {
        int bw = PhoneBrowser.w(), bh = PhoneBrowser.h();
        k = Math.min((height - 70f) / bh, (width - 70f) / bw);
        sw = (int) (bw * k);
        sh = (int) (bh * k);
        sx = (width - sw) / 2;
        sy = (height - sh - 18) / 2;
    }

    private static final int BW = 56, GAP = 6, BH = 16;
    private int navY() { return sy + sh + 6; }
    private int barX() { return width / 2 - (BUTTONS.length * BW + (BUTTONS.length - 1) * GAP) / 2; }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float pt) { /* keep the world visible */ }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        layout();
        g.pose().pushMatrix();
        g.pose().translate(sx, sy);
        g.pose().scale(k, k);
        PhoneRender.draw(g, PhoneBrowser.w(), PhoneBrowser.h());
        g.pose().popMatrix();

        for (int i = 0; i < BUTTONS.length; i++) {
            int x = barX() + i * (BW + GAP);
            boolean hover = mx >= x && mx < x + BW && my >= navY() && my < navY() + BH;
            g.fill(x, navY(), x + BW, navY() + BH, hover ? 0xFF5A3FD0 : 0xFF2A2A2E);
            g.drawCenteredString(font, BUTTONS[i], x + BW / 2, navY() + 4, 0xFFFFFFFF);
        }
        if (showInfo) {
            g.fill(6, 6, width - 6, Math.max(60, navY() - 6), 0xE6000000);
            g.drawWordWrap(font, net.minecraft.network.chat.Component.literal(infoText), 12, 12, width - 24, 0xFFFFEE88);
        }
    }

    private int bx(double mx) { return (int) ((mx - sx) / k); }
    private int by(double my) { return (int) ((my - sy) / k); }
    private boolean inScreen(double mx, double my) { return mx >= sx && mx < sx + sw && my >= sy && my < sy + sh; }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        layout();
        double mx = e.x(), my = e.y();
        int rel = (int) mx - barX();
        if (my >= navY() && my < navY() + BH && rel >= 0 && rel < BUTTONS.length * (BW + GAP) && rel % (BW + GAP) < BW) {
            int i = rel / (BW + GAP);
            switch (i) {
                case 0 -> { if (PhoneHome.inBrowser) PhoneBrowser.back(); else PhoneHome.goHome(); }
                case 1 -> PhoneHome.goHome();
                case 2 -> PhoneBrowser.reload();
                case 3 -> PhoneBrowser.toggleLandscape();
                case 4 -> PhoneHome.pickWallpaper();
                case 5 -> PhoneHome.nextTheme();
                case 6 -> {
                    showInfo = !showInfo;
                    if (showInfo) {
                        StringBuilder sb = new StringBuilder("INFO (screenshot this): ");
                        try { for (String l : PhoneBrowser.debugLines()) sb.append(l).append("  |  "); }
                        catch (Throwable t) { sb.append("error: ").append(t); }
                        infoText = sb.length() > 3000 ? sb.substring(0, 3000) : sb.toString();
                    }
                }
                default -> onClose();
            }
            return true;
        }
        if (inScreen(mx, my)) {
            if (!PhoneHome.inBrowser) { PhoneHome.click(bx(mx), by(my), e.button() == 1); }
            else {
                PhoneBrowser.focus(true);
                PhoneBrowser.mouseMove(bx(mx), by(my));
                if (!PhoneBrowser.clickEvent(e, bx(mx), by(my), dbl)) PhoneBrowser.mousePress(bx(mx), by(my), e.button());
            }
        }
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        if (PhoneHome.inBrowser && !PhoneBrowser.releaseEvent(e, bx(e.x()), by(e.y())))
            PhoneBrowser.mouseRelease(bx(e.x()), by(e.y()), e.button());
        return true;
    }

    @Override
    public void mouseMoved(double mx, double my) {
        if (PhoneHome.inBrowser && inScreen(mx, my)) PhoneBrowser.mouseMove(bx(mx), by(my));
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (PhoneHome.inBrowser) PhoneBrowser.mouseMove(bx(e.x()), by(e.y()));
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sxx, double syy) {
        if (PhoneHome.inBrowser && inScreen(mx, my)) PhoneBrowser.wheel(bx(mx), by(my), syy * PhoneModClient.cfg.scrollSpeed);
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (e.key() == GLFW.GLFW_KEY_ESCAPE) { onClose(); return true; }
        if (PhoneHome.inBrowser && isModifierKey(e.key())) return true;
        if (PhoneHome.inBrowser && PhoneBrowser.specialKey(e.key(), e.modifiers())) return true;
        if (PhoneHome.inBrowser && !Character.isLetter(e.key()) && e.key() < 128 && e.key() >= 32) return true; // digits/symbols are typed by charTyped instead
        if (PhoneHome.inBrowser && !PhoneBrowser.keyEvent(e, true)) PhoneBrowser.keyPress(e.key(), e.scancode(), e.modifiers());
        return true;
    }

    private static boolean isModifierKey(int k) { return k >= 340 && k <= 347; }

    @Override
    public boolean keyReleased(KeyEvent e) {
        if (isModifierKey(e.key())) return true;
        if (PhoneHome.inBrowser && !PhoneBrowser.isSpecialKey(e.key(), e.modifiers()) && !PhoneBrowser.keyEvent(e, false)) PhoneBrowser.keyRelease(e.key(), e.scancode(), e.modifiers());
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent e) {
        if (!PhoneHome.inBrowser) return true;
        int cp = e.codepoint();
        if (Character.isLetter(cp)) {
            if (!PhoneBrowser.charEvent(e)) PhoneBrowser.keyTyped((char) cp, e.modifiers());
        } else if (cp >= 32) {
            // digits, @, symbols (also AltGr combos on non-US keyboards): inserted directly so they always arrive
            PhoneBrowser.typeText(new String(Character.toChars(cp)));
        }
        return true;
    }

    @Override
    public void onClose() {
        PhoneBrowser.focus(false);
        PhoneBrowser.dump();
        super.onClose();
    }
}
