package com.minecraftphone;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The phone's home screen, drawn natively by Minecraft (so clicks always work). Left click opens an app in the in-phone browser, right click in your real browser.
 */
final class PhoneHome {
    /** True while the embedded Chromium view is shown instead of the home screen. */
    static boolean inBrowser;

    // action: 0 = open url in your real browser, 1 = embedded browser, 2 = pick a wallpaper image
    private record App(String name, String domain, String url, int action, int color, String letter) {}

    private static final App[] GRID = {
        new App("TikTok",    "tiktok.com",      "https://www.tiktok.com/",       0, 0xFF111111, "T"),
        new App("Instagram", "instagram.com",   "https://www.instagram.com/",    0, 0xFFC13584, "I"),
        new App("Netflix",   "netflix.com",     "https://www.netflix.com/",      0, 0xFF111111, "N"),
        new App("Twitch",    "twitch.tv",       "https://m.twitch.tv/",          0, 0xFF9146FF, "T"),
        new App("Reddit",    "reddit.com",      "https://www.reddit.com/",       0, 0xFFFF4500, "R"),
        new App("Maps",      "maps.google.com", "https://maps.google.com/",      0, 0xFF34A853, "M"),
        new App("Snapchat",  "snapchat.com",    "https://www.snapchat.com/",     0, 0xFFFFFC00, "S"),
        new App("Browser",   null,              null,                            1, 0xFF2F80ED, "B"),
        new App("Wallpaper", null,              null,                            2, 0xFF8E44AD, "W"),
    };
    /** PC versions, used when the phone is rotated to landscape. */
    private static final Map<String, String> DESKTOP = Map.of(
        "https://m.youtube.com/", "https://www.youtube.com/",
        "https://m.twitch.tv/", "https://www.twitch.tv/");

    private static final App[] DOCK = {
        new App("Google",    "google.com",      "https://www.google.com/",       0, 0xFF4285F4, "G"),
        new App("YouTube",   "youtube.com",     "https://m.youtube.com/",        0, 0xFFFF0000, "Y"),
        new App("Spotify",   "spotify.com",     "https://open.spotify.com/",     0, 0xFF1DB954, "S"),
        new App("Discord",   "discord.com",     "https://discord.gg/",       0, 0xFF5865F2, "D"),
    };

    /** Built-in wallpapers (ARGB colour stops, top-left to bottom-right). */
    private static final String[] THEME_NAMES = {"Midnight", "Sunset", "Ocean", "Forest", "Aurora", "Candy", "Lava", "Graphite"};
    private static final int[][] THEMES = {
        {0xFF1B1B3A, 0xFF0D0D1A},
        {0xFFFF9966, 0xFFFF5E62, 0xFF4B1D6B},
        {0xFF00C6FF, 0xFF0072FF, 0xFF03133A},
        {0xFF56AB2F, 0xFF1E5B2B, 0xFF06200F},
        {0xFF00FFA3, 0xFF7A5CFF, 0xFF0B1026},
        {0xFFFF9AD5, 0xFFC471ED, 0xFF12C2E9},
        {0xFFF12711, 0xFFF5AF19, 0xFF2A0A00},
        {0xFF4B4F58, 0xFF16181D},
    };

    // ---- state ----
    private static final List<Object[]> hits = new ArrayList<>();   // {x, y, w, h, App}
    private static ImgTexture wallTex;
    private static int wallW, wallH, wallBuilt = -99, texCounter;
    private static boolean wallDirty = true;
    private static BufferedImage customImg;
    private static volatile boolean pendingApply;
    private static volatile String toast;
    private static volatile long toastUntil;

    private static final Map<String, ImgTexture> icons = new HashMap<>();
    private static final Map<String, BufferedImage> loadedIcons = new ConcurrentHashMap<>();
    private static final Set<String> requested = ConcurrentHashMap.newKeySet();

    private PhoneHome() {}

    // =====================================================================================
    //  public actions
    // =====================================================================================

    /** Home button: the app goes to the background (keeps running) and the home screen shows. */
    static void goHome() { PhoneBrowser.minimize(); inBrowser = false; }

    static void nextTheme() {
        int n = THEMES.length + (hasCustom() ? 1 : 0);
        PhoneModClient.cfg.wallpaper = (wallIndex() + 1) % n;
        PhoneModClient.cfg.save();
        wallDirty = true;
        say("Wallpaper: " + (wallIndex() < THEMES.length ? THEME_NAMES[wallIndex()] : "your image"));
    }

    /** Opens a file chooser (your OS's own) and uses the picked image as wallpaper. */
    static void pickWallpaper() {
        say("Choose an image in the window that opens...");
        Thread t = new Thread(() -> {
            try {
                String path = chooseFile();
                if (path == null) { say("No image chosen"); return; }
                BufferedImage img = ImageIO.read(Path.of(path).toFile());
                if (img == null) { say("That file is not an image I can read"); return; }
                Files.createDirectories(dir());
                ImageIO.write(img, "png", customPath().toFile());
                pendingApply = true;
            } catch (Throwable e) {
                say("No file picker here. Put an image at config/minecraftphone/wallpaper.png");
            }
        }, "minecraftphone-picker");
        t.setDaemon(true);
        t.start();
    }

    /** Left click opens the app inside the phone; right click opens it in your real browser instead. */
    static void click(int x, int y, boolean rightClick) {
        for (Object[] h : hits) {
            int hx = (int) h[0], hy = (int) h[1], hw = (int) h[2], hh = (int) h[3];
            if (x >= hx && x < hx + hw && y >= hy && y < hy + hh) {
                if (h[4] instanceof PhoneBrowser.Session ses) {
                    if (rightClick) { say("Closed " + ses.name()); PhoneBrowser.kill(ses); }
                    else { PhoneBrowser.resume(ses); inBrowser = true; }
                } else act((App) h[4], rightClick);
                return;
            }
        }
    }

    private static void act(App a, boolean external) {
        switch (a.action) {
            case 1 -> {
                if (PhoneBrowser.launch("Browser", null, "https://www.google.com/")) inBrowser = true;
                else say(Chromium.error() != null ? "Browser: " + Chromium.error() : "In-phone browser is still starting...");
            }
            case 2 -> pickWallpaper();
            default -> {
                if (external) { openExternal(DESKTOP.getOrDefault(a.url, a.url)); say("Opening " + a.name + " in your real browser..."); }
                else if (PhoneBrowser.launch(a.name, a.domain, PhoneBrowser.landscape() ? DESKTOP.getOrDefault(a.url, a.url) : a.url)) {
                    inBrowser = true;
                } else say(Chromium.error() != null ? "Browser: " + Chromium.error() : "Browser is still starting, try again in a few seconds...");
            }
        }
    }

    private static void openExternal(String url) {
        try {
            String os = System.getProperty("os.name", "").toLowerCase();
            if (os.contains("win")) new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start();
            else if (os.contains("mac")) new ProcessBuilder("open", url).start();
            else new ProcessBuilder("xdg-open", url).start();
        } catch (Throwable e) { say("Could not open your browser"); }
    }

    private static void say(String s) { toast = s; toastUntil = System.currentTimeMillis() + 3500; }

    // =====================================================================================
    //  files / wallpaper
    // =====================================================================================

    private static Path dir() { return FabricLoader.getInstance().getConfigDir().resolve("minecraftphone"); }
    private static Path customPath() { return dir().resolve("wallpaper.png"); }
    private static boolean hasCustom() { return Files.exists(customPath()); }

    private static int wallIndex() {
        int n = THEMES.length + (hasCustom() ? 1 : 0);
        return Math.floorMod(PhoneModClient.cfg.wallpaper, n);
    }

    private static String chooseFile() throws Exception {
        String os = System.getProperty("os.name", "").toLowerCase();
        ProcessBuilder pb;
        if (os.contains("win")) {
            pb = new ProcessBuilder("powershell", "-NoProfile", "-STA", "-Command",
                "Add-Type -AssemblyName System.Windows.Forms; $f=New-Object System.Windows.Forms.OpenFileDialog; "
                + "$f.Title='Choose phone wallpaper'; $f.Filter='Images|*.png;*.jpg;*.jpeg;*.bmp;*.gif'; "
                + "if($f.ShowDialog() -eq 'OK'){ Write-Output $f.FileName }");
        } else if (os.contains("mac")) {
            pb = new ProcessBuilder("osascript", "-e", "POSIX path of (choose file with prompt \"Choose phone wallpaper\" of type {\"public.image\"})");
        } else {
            pb = new ProcessBuilder("zenity", "--file-selection", "--title=Choose phone wallpaper",
                "--file-filter=Images | *.png *.jpg *.jpeg *.bmp *.gif");
        }
        Process p = pb.start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        p.waitFor();
        return out.isEmpty() ? null : out.lines().findFirst().orElse(null).trim();
    }

    private static BufferedImage cover(BufferedImage src, int tw, int th) {
        BufferedImage out = new BufferedImage(tw, th, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        double s = Math.max((double) tw / src.getWidth(), (double) th / src.getHeight());
        int dw = (int) Math.ceil(src.getWidth() * s), dh = (int) Math.ceil(src.getHeight() * s);
        g.drawImage(src, (tw - dw) / 2, (th - dh) / 2, dw, dh, null);
        g.dispose();
        return out;
    }

    private static BufferedImage gradient(int[] cols, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        float[] fr = new float[cols.length];
        Color[] cs = new Color[cols.length];
        for (int i = 0; i < cols.length; i++) { fr[i] = i / (float) (cols.length - 1); cs[i] = new Color(cols[i], true); }
        Graphics2D g = out.createGraphics();
        g.setPaint(new LinearGradientPaint(new Point2D.Float(0, 0), new Point2D.Float(w * 0.45f, h), fr, cs));
        g.fillRect(0, 0, w, h);
        g.dispose();
        return out;
    }

    private static void ensureWallpaper(int w, int h) {
        if (pendingApply) {
            pendingApply = false;
            PhoneModClient.cfg.wallpaper = THEMES.length;
            PhoneModClient.cfg.save();
            customImg = null;
            wallDirty = true;
            say("Wallpaper changed");
        }
        int idx = wallIndex();
        if (wallTex != null && !wallDirty && wallW == w && wallH == h && wallBuilt == idx) return;
        if (wallTex != null) { wallTex.close(); wallTex = null; }
        BufferedImage img = null;
        if (idx >= THEMES.length) {
            try {
                if (customImg == null) customImg = ImageIO.read(customPath().toFile());
                if (customImg != null) img = cover(customImg, w * 2, h * 2);
            } catch (Throwable ignored) { }
        }
        if (img == null) img = gradient(THEMES[idx < THEMES.length ? idx : 0], w * 2, h * 2);
        wallTex = new ImgTexture("wall" + (texCounter++), img);
        wallW = w; wallH = h; wallBuilt = idx; wallDirty = false;
    }

    // =====================================================================================
    //  app icons (real logos, fetched once and cached on disk)
    // =====================================================================================

    private static ImgTexture icon(String domain) {
        if (domain == null) return null;
        ImgTexture t = icons.get(domain);
        if (t != null) return t;
        BufferedImage b = loadedIcons.remove(domain);
        if (b != null) { t = new ImgTexture("icon_" + domain, b); icons.put(domain, t); return t; }
        requestIcon(domain);
        return null;
    }

    private static void requestIcon(String domain) {
        if (!requested.add(domain)) return;
        Thread t = new Thread(() -> {
            try {
                Path f = dir().resolve("icons").resolve(domain + ".png");
                BufferedImage img = Files.exists(f) ? ImageIO.read(f.toFile()) : null;
                if (img == null) {
                    HttpClient c = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.ALWAYS)
                        .connectTimeout(Duration.ofSeconds(8)).build();
                    HttpResponse<byte[]> r = c.send(HttpRequest.newBuilder(
                            URI.create("https://www.google.com/s2/favicons?domain=" + domain + "&sz=128"))
                        .timeout(Duration.ofSeconds(10)).header("User-Agent", "Mozilla/5.0").build(),
                        HttpResponse.BodyHandlers.ofByteArray());
                    if (r.statusCode() == 200) {
                        img = ImageIO.read(new ByteArrayInputStream(r.body()));
                        if (img != null) { Files.createDirectories(f.getParent()); ImageIO.write(img, "png", f.toFile()); }
                    }
                }
                if (img != null) loadedIcons.put(domain, square(img));
            } catch (Throwable ignored) { }
        }, "minecraftphone-icons");
        t.setDaemon(true);
        t.start();
    }

    private static BufferedImage square(BufferedImage src) {
        BufferedImage out = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(src, 0, 0, 128, 128, null);
        g.dispose();
        return out;
    }

    // =====================================================================================
    //  drawing
    // =====================================================================================

    static void draw(GuiGraphics g, int bw, int bh) {
        Font font = Minecraft.getInstance().font;
        boolean land = bw > bh;
        hits.clear();

        ensureWallpaper(bw, bh);
        g.blit(RenderPipelines.GUI_TEXTURED, wallTex.id, 0, 0, 0f, 0f, bw, bh, wallTex.w, wallTex.h, wallTex.w, wallTex.h);
        g.fill(0, 0, bw, 28, 0x22000000);

        // status bar
        String time = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"));
        g.drawCenteredString(font, time, 16 + font.width(time) / 2, 8, 0xFFFFFFFF);
        for (int i = 0; i < 4; i++) g.fill(bw - 68 + i * 4, 15 - (i * 2 + 2), bw - 65 + i * 4, 15, 0xFFFFFFFF);
        g.drawCenteredString(font, "5G", bw - 40, 8, 0xFFFFFFFF);
        g.fill(bw - 32, 8, bw - 12, 16, 0xFFFFFFFF);
        g.fill(bw - 31, 9, bw - 13, 15, 0xFF2A2A2E);
        g.fill(bw - 31, 9, bw - 17, 15, 0xFFFFFFFF);
        g.fill(bw - 12, 10, bw - 10, 14, 0xFFFFFFFF);

        // big clock + date
        float cs = land ? 2.2f : 3.6f;
        g.pose().pushMatrix();
        g.pose().translate(bw / 2f, land ? 20 : 38);
        g.pose().scale(cs, cs);
        g.drawCenteredString(font, time, 0, 0, 0xFFFFFFFF);
        g.pose().popMatrix();
        String date = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM"));
        g.drawCenteredString(font, date, bw / 2, land ? 44 : 76, 0xFFEDEDED);

        // app grid
        int cols = land ? 6 : 4;
        int icon = land ? 34 : 54;
        int rowH = icon + (land ? 22 : 36);
        int top = land ? 62 : 108;
        int cell = (bw - 38) / cols;
        for (int i = 0; i < GRID.length; i++) {
            int cx = 6 + (i % cols) * cell + cell / 2;
            int x = cx - icon / 2;
            int y = top + (i / cols) * rowH;
            drawIcon(g, font, GRID[i], x, y, icon);
            g.drawCenteredString(font, GRID[i].name, cx, y + icon + 4, 0xFFFFFFFF);
            hits.add(new Object[]{x, y, icon, icon + 14, GRID[i]});
        }

        // dock
        int dockH = land ? 50 : 76;
        int dockY = bh - dockH - 12;
        PhoneRender.roundFill(g, 10, dockY, bw - 10, dockY + dockH, 20, 0x55FFFFFF);
        int dIcon = land ? 34 : 54;
        int dCell = (bw - 20) / DOCK.length;
        for (int i = 0; i < DOCK.length; i++) {
            int x = 10 + i * dCell + (dCell - dIcon) / 2;
            int y = dockY + (dockH - dIcon) / 2;
            drawIcon(g, font, DOCK[i], x, y, dIcon);
            hits.add(new Object[]{x, y, dIcon, dIcon, DOCK[i]});
        }
        g.fill(bw / 2 - 40, bh - 7, bw / 2 + 40, bh - 4, 0xCCFFFFFF);

        // running apps (multitasking): small icons on the right. Click = back to the app, right click = close it.
        List<PhoneBrowser.Session> running = PhoneBrowser.sessions();
        if (!running.isEmpty()) {
            int sx = bw - 32;
            PhoneRender.roundFill(g, sx - 4, top - 6, sx + 30, top + running.size() * 36 + 2, 10, 0x55000000);
            for (int i = 0; i < running.size(); i++) {
                PhoneBrowser.Session ses = running.get(i);
                int y = top + i * 36;
                drawIcon(g, font, appByName(ses), sx, y, 26);
                hits.add(new Object[]{sx, y, 26, 26, ses});
            }
        }

        // toast
        if (toast != null && System.currentTimeMillis() < toastUntil) {
            int tw = Math.min(bw - 20, font.width(toast) + 20);
            int ty = dockY - 28;
            PhoneRender.roundFill(g, (bw - tw) / 2, ty, (bw + tw) / 2, ty + 20, 10, 0xDD000000);
            g.drawCenteredString(font, toast, bw / 2, ty + 6, 0xFFFFFFFF);
        }
    }

    private static App appByName(PhoneBrowser.Session s) {
        for (App a : GRID) if (a.name.equals(s.name())) return a;
        for (App a : DOCK) if (a.name.equals(s.name())) return a;
        return new App(s.name(), s.domain(), null, 0, 0xFF444444, s.name().substring(0, 1));
    }

    private static void drawIcon(GuiGraphics g, Font font, App a, int x, int y, int s) {
        int r = Math.max(6, s / 4);
        PhoneRender.roundFill(g, x + 1, y + 2, x + s + 1, y + s + 2, r, 0x44000000);
        ImgTexture t = icon(a.domain);
        if (t != null) {
            PhoneRender.roundFill(g, x, y, x + s, y + s, r, 0xFFF4F4F7);
            int m = Math.round(s * 0.16f);
            g.blit(RenderPipelines.GUI_TEXTURED, t.id, x + m, y + m, 0f, 0f, s - 2 * m, s - 2 * m, t.w, t.h, t.w, t.h);
        } else {
            PhoneRender.roundFill(g, x, y, x + s, y + s, r, a.color);
            boolean dark = a.color == 0xFFFFFC00;
            g.pose().pushMatrix();
            g.pose().translate(x + s / 2f, y + s / 2f - 5);
            g.pose().scale(2f, 2f);
            g.drawCenteredString(font, a.letter, 0, 0, dark ? 0xFF000000 : 0xFFFFFFFF);
            g.pose().popMatrix();
        }
    }
}
