package com.minecraftphone;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;

/** Config file: .minecraft/config/minecraftphone.json */
public class PhoneConfig {
    /** Browser resolution in portrait. Lower = faster. 270x480 is very light, 360x640 is the default. */
    public int width = 360;
    public int height = 640;
    /** How many times per second the phone screen is copied into Minecraft. 15-30 is plenty. */
    public int fps = 30;
    /** Seconds hidden before the browser is shut down to free RAM/CPU. 0 = never (keeps music playing forever). */
    public int idleCloseSeconds = 300;
    /** Phone height on the HUD as a fraction of the screen height. Changed in edit mode with + / -. */
    public float hudHeightFraction = 0.45f;
    /** Phone center on the screen as a fraction of the screen width/height. Changed in edit mode by dragging. */
    public float hudX = 0.12f;
    public float hudY = 0.87f;
    /** Rotation in degrees. Changed in edit mode with the scroll wheel, or with the tilt keys. */
    public float tilt = -12f;
    public float scrollSpeed = 100f;
    /** Home screen wallpaper (0-7 = built-in themes, 8 = your own image). Changed with the Image / Theme buttons or the B key. */
    public int wallpaper = 0;
    public String userAgent = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("minecraftphone.json");

    public static PhoneConfig load() {
        try {
            if (Files.exists(PATH)) {
                PhoneConfig c = GSON.fromJson(Files.readString(PATH), PhoneConfig.class);
                if (c != null) { c.fps = Math.max(1, Math.min(60, c.fps)); return c; }
            }
            PhoneConfig c = new PhoneConfig();
            c.save();
            return c;
        } catch (Exception e) {
            return new PhoneConfig();
        }
    }

    public void save() {
        try { Files.writeString(PATH, GSON.toJson(this)); } catch (Exception ignored) { }
    }

    public void resetLayout() {
        PhoneConfig d = new PhoneConfig();
        hudX = d.hudX; hudY = d.hudY; tilt = d.tilt; hudHeightFraction = d.hudHeightFraction;
    }

    /** Keeps rotation within -180..180 so it can spin all the way around. */
    public void addTilt(float deg) {
        float t = tilt + deg;
        while (t > 180f) t -= 360f;
        while (t < -180f) t += 360f;
        tilt = t;
    }
}
