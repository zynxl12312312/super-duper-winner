package com.minecraftphone;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.lwjgl.system.MemoryUtil;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;

/** A Minecraft texture built from a Java BufferedImage (wallpapers, app icons). Must be created on the render thread. */
final class ImgTexture {
    final int w, h;
    final Identifier id;
    private final DynamicTexture tex;

    ImgTexture(String name, BufferedImage img) {
        this.w = img.getWidth();
        this.h = img.getHeight();
        String safe = name.toLowerCase().replaceAll("[^a-z0-9_]", "_");
        this.tex = new DynamicTexture(() -> "minecraftphone_" + safe, w, h, false);
        this.id = Identifier.fromNamespaceAndPath("minecraftphone", safe);
        Minecraft.getInstance().getTextureManager().register(id, tex);

        int[] px = img.getRGB(0, 0, w, h, null, 0, w);
        ByteBuffer buf = MemoryUtil.memAlloc(w * h * 4);
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            buf.put(i * 4, (byte) (p >> 16));
            buf.put(i * 4 + 1, (byte) (p >> 8));
            buf.put(i * 4 + 2, (byte) p);
            buf.put(i * 4 + 3, (byte) (p >>> 24));
        }
        NativeImage ni = tex.getPixels();
        if (ni != null) MemoryUtil.memCopy(MemoryUtil.memAddress(buf), ni.getPointer(), (long) w * h * 4);
        tex.upload();
        MemoryUtil.memFree(buf);
    }

    void close() {
        Minecraft.getInstance().getTextureManager().release(id);
        tex.close();
    }
}
