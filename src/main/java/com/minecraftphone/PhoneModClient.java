package com.minecraftphone;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

public class PhoneModClient implements ClientModInitializer {
    public static PhoneConfig cfg;
    private static KeyMapping toggle, interact, edit, landscape, wallpaperKey;
    static KeyMapping rotL, rotR, editBigger, editSmaller, editReset;
    private static boolean visible;

    @Override
    public void onInitializeClient() {
        cfg = PhoneConfig.load();

        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("minecraftphone", "main"));
        toggle    = key("toggle",    GLFW.GLFW_KEY_P,         cat);
        interact  = key("interact",  GLFW.GLFW_KEY_O,         cat);
        edit      = key("edit",      GLFW.GLFW_KEY_K,         cat);
        wallpaperKey = key("wallpaper", GLFW.GLFW_KEY_B, cat);
        rotL      = key("rotl",      GLFW.GLFW_KEY_LEFT,      cat);
        rotR      = key("rotr",      GLFW.GLFW_KEY_RIGHT,     cat);
        landscape = key("landscape", GLFW.GLFW_KEY_BACKSLASH, cat);
        editBigger  = key("editbigger",  GLFW.GLFW_KEY_EQUAL, cat);
        editSmaller = key("editsmaller", GLFW.GLFW_KEY_MINUS, cat);
        editReset   = key("editreset",   GLFW.GLFW_KEY_R,     cat);

        ClientTickEvents.END_CLIENT_TICK.register(PhoneModClient::tick);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("minecraftphone", "phone"), PhoneModClient::renderHud);
    }

    private static KeyMapping key(String name, int code, KeyMapping.Category cat) {
        return KeyBindingHelper.registerKeyBinding(new KeyMapping("key.minecraftphone." + name, InputConstants.Type.KEYSYM, code, cat));
    }

    private static void tick(Minecraft mc) {
        while (toggle.consumeClick()) {
            visible = !visible;
            if (visible) tryStart(mc);
            else { PhoneBrowser.onHidden(); cfg.save(); }
        }
        while (interact.consumeClick()) {
            if (mc.screen == null && mc.player != null) {
                visible = true;
                if (tryStart(mc)) mc.setScreen(new PhoneScreen());
            }
        }
        while (edit.consumeClick()) {
            if (mc.screen == null && mc.player != null) {
                visible = true;
                if (tryStart(mc)) mc.setScreen(new PhoneEditScreen());
            }
        }
        while (wallpaperKey.consumeClick()) { PhoneHome.nextTheme(); }
        while (landscape.consumeClick()) PhoneBrowser.toggleLandscape();
        if (rotL.isDown()) cfg.addTilt(-2f);
        if (rotR.isDown()) cfg.addTilt(2f);
        PhoneBrowser.tick(visible);
    }

    /** The home screen is drawn natively, so the phone can always open. The browser only starts when you open the Browser app. */
    private static boolean tryStart(Minecraft mc) { return true; }

    private static void renderHud(GuiGraphics g, DeltaTracker dt) {
        Minecraft mc = Minecraft.getInstance();
        if (!visible || mc.screen != null || mc.options.hideGui) return;
        PhoneRender.drawHud(g);
    }
}
