package com.minecraftphone;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * Copies MCEF's GL texture into a vanilla DynamicTexture so it can be drawn with normal GuiGraphics calls.
 * If a Minecraft/MCEF update breaks drawing, this is the class to look at first.
 */
final class BrowserTexture {
    final int w, h;
    final Identifier id;
    boolean valid;
    private final DynamicTexture tex;
    private final ByteBuffer buf;

    BrowserTexture(int w, int h) {
        this.w = w;
        this.h = h;
        this.tex = new DynamicTexture(() -> "minecraftphone_screen", w, h, false);
        this.id = Identifier.fromNamespaceAndPath("minecraftphone", "screen_" + w + "x" + h);
        Minecraft.getInstance().getTextureManager().register(id, tex);
        this.buf = MemoryUtil.memAlloc(w * h * 4);
    }

    /** Returns true if a fresh frame was uploaded. */
    boolean update(int glTexture) {
        // Minecraft (e.g. while saving a screenshot) can leave a pixel-pack buffer bound. glGetTexImage would then write
        // into that buffer at a bogus offset and crash the NVIDIA driver, so unbind it and reset the pack state first.
        int prevPackBuf = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        int prevRow = GL11.glGetInteger(GL11.GL_PACK_ROW_LENGTH);
        int prevSkipRows = GL11.glGetInteger(GL11.GL_PACK_SKIP_ROWS);
        int prevSkipPix = GL11.glGetInteger(GL11.GL_PACK_SKIP_PIXELS);
        int prevAlign = GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT);
        int prev = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        boolean ok = false;
        try {
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
            GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
            GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, 0);
            GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, 0);
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, glTexture);
            int tw = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
            int th = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
            ok = tw == w && th == h;
            if (!ok) Chromium.note("texture size mismatch: browser texture is " + tw + "x" + th + ", expected " + w + "x" + h + " (glId " + glTexture + ")");
            if (ok) GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buf);
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prev);
            GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, prevRow);
            GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, prevSkipRows);
            GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, prevSkipPix);
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, prevAlign);
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, prevPackBuf);
        }
        if (!ok) return false;

        NativeImage img = tex.getPixels();
        if (img == null) return false;
        MemoryUtil.memCopy(MemoryUtil.memAddress(buf), img.getPointer(), (long) w * h * 4);
        tex.upload();
        valid = true;
        return true;
    }

    void close() {
        Minecraft.getInstance().getTextureManager().release(id);
        tex.close();
        MemoryUtil.memFree(buf);
    }
}
