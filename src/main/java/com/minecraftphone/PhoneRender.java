package com.minecraftphone;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/** Draws the phone in browser-pixel units (0,0 = top-left of the screen). Callers set up translate/scale/rotate. */
final class PhoneRender {
    static final int BEZEL = 16;

    static void draw(GuiGraphics g, int bw, int bh) {
        roundFill(g, -BEZEL, -BEZEL, bw + BEZEL, bh + BEZEL, 26, 0xFF3A3A40);       // body (metal frame)
        roundFill(g, -BEZEL + 2, -BEZEL + 2, bw + BEZEL - 2, bh + BEZEL - 2, 24, 0xFF0B0B0D); // glass edge
        if (!PhoneHome.inBrowser) {
            PhoneHome.draw(g, bw, bh);
        } else {
            Identifier id = PhoneBrowser.frame();
            if (id != null) {
                g.blit(RenderPipelines.GUI_TEXTURED, id, 0, 0, 0f, 0f, bw, bh, bw, bh, bw, bh);
            } else {
                g.fill(0, 0, bw, bh, 0xFF000000);
                g.drawCenteredString(Minecraft.getInstance().font, "Loading...", bw / 2, bh / 2, 0xFFFFFFFF);
                int y = bh / 2 + 16;
                String err = Chromium.error();
                if (err != null) { g.drawWordWrap(Minecraft.getInstance().font, net.minecraft.network.chat.Component.literal(err), 6, y, bw - 12, 0xFFFF6666); y += 40; }
                for (String p : Chromium.problemList()) {
                    if (y > bh - 10) break;
                    g.drawWordWrap(Minecraft.getInstance().font, net.minecraft.network.chat.Component.literal(p), 6, y, bw - 12, 0xFFFFCC66);
                    y += 30;
                }
            }
        }
        cornerMask(g, bw, bh, 14);
        g.fill(bw / 2 - 22, -BEZEL + 5, bw / 2 + 22, -BEZEL + 10, 0xFF1A1A1E); // speaker
        g.fill(bw / 2 + 28, -BEZEL + 4, bw / 2 + 36, -BEZEL + 12, 0xFF15233A); // camera
    }

    /** Filled rectangle with rounded corners. */
    static void roundFill(GuiGraphics g, int x0, int y0, int x1, int y1, int r, int color) {
        for (int i = 0; i < r; i++) {
            double dy = r - i - 0.5;
            int inset = (int) Math.round(r - Math.sqrt(Math.max(0, r * r - dy * dy)));
            g.fill(x0 + inset, y0 + i, x1 - inset, y0 + i + 1, color);
            g.fill(x0 + inset, y1 - i - 1, x1 - inset, y1 - i, color);
        }
        g.fill(x0, y0 + r, x1, y1 - r, color);
    }

    /** Rounds the corners of the screen itself by painting the bezel colour over them. */
    private static void cornerMask(GuiGraphics g, int bw, int bh, int r) {
        for (int i = 0; i < r; i++) {
            double dy = r - i - 0.5;
            int w = (int) Math.round(r - Math.sqrt(Math.max(0, r * r - dy * dy)));
            if (w <= 0) continue;
            g.fill(0, i, w, i + 1, 0xFF0B0B0D);
            g.fill(bw - w, i, bw, i + 1, 0xFF0B0B0D);
            g.fill(0, bh - i - 1, w, bh - i, 0xFF0B0B0D);
            g.fill(bw - w, bh - i - 1, bw, bh - i, 0xFF0B0B0D);
        }
    }

    /** The phone as shown on the HUD / in edit mode: position, rotation and size all come from the config. */
    static void drawHud(GuiGraphics g) {
        PhoneConfig c = PhoneModClient.cfg;
        int bw = PhoneBrowser.w(), bh = PhoneBrowser.h();
        float s = g.guiHeight() * c.hudHeightFraction / bh;
        g.pose().pushMatrix();
        g.pose().translate(c.hudX * g.guiWidth(), c.hudY * g.guiHeight());
        g.pose().rotate((float) Math.toRadians(c.tilt));
        g.pose().scale(s, s);
        g.pose().translate(-bw / 2f, -bh / 2f);
        draw(g, bw, bh);
        g.pose().popMatrix();
    }
}
