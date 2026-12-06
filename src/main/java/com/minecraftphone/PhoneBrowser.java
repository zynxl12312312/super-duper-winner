package com.minecraftphone;

import net.minecraft.resources.Identifier;

/** Owns the single embedded browser. Created lazily, frames are only copied when the phone is drawn, closed when idle. */
public final class PhoneBrowser {
    private static Object browser;
    private static BrowserTexture tex;
    private static boolean landscape;
    private static long lastUpdate;
    private static long hiddenSince;
    private static long createdAt;
    private static boolean dumpedStuck;

    private PhoneBrowser() {}

    public static boolean ready() { return browser != null; }
    public static boolean landscape() { return landscape; }

    public static int w() { PhoneConfig c = PhoneModClient.cfg; return landscape ? c.height : c.width; }
    public static int h() { PhoneConfig c = PhoneModClient.cfg; return landscape ? c.width : c.height; }

    /** One running app (its own browser). Several can run at once; the one on screen is "current". */
    public static final class Session {
        final String name, domain;
        Object browser;
        BrowserTexture tex;
        Session(String name, String domain) { this.name = name; this.domain = domain; }
        public String name() { return name; }
        public String domain() { return domain; }
    }

    private static final java.util.List<Session> sessions = new java.util.ArrayList<>();
    private static Session cur;

    public static java.util.List<Session> sessions() { return new java.util.ArrayList<>(sessions); }

    private static void saveCur() { if (cur != null) { cur.browser = browser; cur.tex = tex; } }

    /**
     * Opens an app in its own browser, or brings it back if it is already running (page and login state kept).
     * @return false while MCEF Modern is still downloading/initialising Chromium (first launch only).
     */
    public static boolean launch(String name, String domain, String url) {
        for (Session s : sessions) if (s.name.equals(name)) { resume(s); return true; }
        if (!Chromium.isReady()) return false;
        while (sessions.size() >= 5) kill(sessions.get(0));
        saveCur();
        Object b = Chromium.createBrowser(url);
        if (b == null) return false;
        Session s = new Session(name, domain);
        s.browser = b;
        sessions.add(s);
        cur = s;
        browser = b;
        tex = null;
        Chromium.resize(b, w(), h());
        Chromium.setFps(b, PhoneModClient.cfg.fps);
        applyEmulation();
        Chromium.loadUrl(b, url);
        Chromium.setFocus(b, true);
        if (sessions.size() == 1) Chromium.dump(b);
        createdAt = System.currentTimeMillis();
        dumpedStuck = false;
        hiddenSince = 0;
        return true;
    }

    /** Brings a running app to the front. */
    public static void resume(Session s) {
        hiddenSince = 0;
        if (cur == s) return;
        saveCur();
        cur = s;
        browser = s.browser;
        tex = s.tex;
        if (browser != null) {
            Chromium.resize(browser, w(), h());
            applyEmulation();
            Chromium.setFocus(browser, true);
        }
    }

    /** Sends the current app to the background (it keeps running) and goes back to the home screen. */
    public static void minimize() {
        if (browser != null) Chromium.setFocus(browser, false);
        saveCur();
        cur = null;
        browser = null;
        tex = null;
    }

    /** Closes one app for good. */
    public static void kill(Session s) {
        Object b = s == cur ? browser : s.browser;
        BrowserTexture t = s == cur ? tex : s.tex;
        if (b != null) Chromium.close(b);
        if (t != null) t.close();
        sessions.remove(s);
        if (s == cur) { cur = null; browser = null; tex = null; }
    }

    public static void toggleLandscape() {
        landscape = !landscape;
        if (browser != null) { Chromium.resize(browser, w(), h()); applyEmulation(); }
    }

    public static void onHidden() {
        hiddenSince = System.currentTimeMillis();
        if (browser != null) Chromium.setFocus(browser, false);
    }

    public static void tick(boolean visible) {
        int idle = PhoneModClient.cfg.idleCloseSeconds;
        if (!sessions.isEmpty() && !visible && idle > 0 && hiddenSince > 0
                && System.currentTimeMillis() - hiddenSince > idle * 1000L) {
            close();
        }
    }

    /** Texture to draw this frame, or null while the page has not painted yet. Throttled to cfg.fps. */
    public static Identifier frame() {
        if (browser == null) return null;
        int w = w(), h = h();
        if (tex == null || tex.w != w || tex.h != h) {
            if (tex != null) tex.close();
            tex = new BrowserTexture(w, h);
        }
        long now = System.currentTimeMillis();
        if (!tex.valid || now - lastUpdate >= 1000L / PhoneModClient.cfg.fps) {
            lastUpdate = now;
            Object view = Chromium.textureView(browser);
            if (view == null) Chromium.note("getTextureView() returned nothing (browser has not painted yet, or the method name differs)");
            else {
                int id = Chromium.glId(view);
                if (id > 0) tex.update(id);
                else Chromium.note("could not read the OpenGL id from the texture view " + view.getClass().getName());
            }
            if (!tex.valid && !dumpedStuck && now - createdAt > 5000) { dumpedStuck = true; Chromium.dump(browser); }
        }
        return tex.valid ? tex.id : null;
    }

    public static void close() {
        for (Session s : new java.util.ArrayList<>(sessions)) kill(s);
    }

    // ----- input passthroughs (all no-ops while there is no browser) -----
    public static void focus(boolean f) { if (browser != null) Chromium.setFocus(browser, f); }
    public static void back() { if (browser != null) Chromium.goBack(browser); }
    static final String MOBILE_UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36";
    static final String DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36";
    /** Opens a page: phone version in portrait, PC version in landscape. */
    public static void open(String url) {
        if (browser == null) return;
        applyEmulation();
        Chromium.loadUrl(browser, url);
    }
    private static void applyEmulation() {
        if (browser != null) Chromium.emulate(browser, landscape ? DESKTOP_UA : MOBILE_UA, !landscape, w(), h());
    }
    public static void typeText(String t) { if (browser != null) Chromium.typeText(browser, t); }
    public static java.util.List<String> debugLines() { return Chromium.debugLines(browser); }
    public static void home() { if (browser != null) Chromium.loadUrl(browser, "https://www.google.com/"); }
    public static void reload() { if (browser != null) Chromium.reload(browser); }
    public static boolean clickEvent(Object ev, int x, int y, boolean dbl) { return browser != null && Chromium.evClick(browser, ev, x, y, dbl); }
    public static boolean releaseEvent(Object ev, int x, int y) { return browser != null && Chromium.evRelease(browser, ev, x, y); }
    public static boolean isSpecialKey(int key, int mods) { return Chromium.isSpecialKey(key, mods); }
    public static boolean specialKey(int key, int mods) {
        if (browser == null) return false;
        String clip = null;
        if (key == 86 && (mods & 2) != 0) {
            try { clip = net.minecraft.client.Minecraft.getInstance().keyboardHandler.getClipboard(); } catch (Throwable ignored) { }
        }
        return Chromium.jsSpecial(browser, key, mods, clip);
    }
    public static boolean keyEvent(Object ev, boolean press) { return browser != null && Chromium.evKey(browser, ev, press); }
    public static boolean charEvent(Object ev) { return browser != null && Chromium.evChar(browser, ev); }
    public static void mousePress(int x, int y, int b) { if (browser != null) Chromium.mousePress(browser, x, y, b); }
    public static void mouseRelease(int x, int y, int b) { if (browser != null) Chromium.mouseRelease(browser, x, y, b); }
    public static void mouseMove(int x, int y) { if (browser != null) Chromium.mouseMove(browser, x, y); }
    public static void wheel(int x, int y, double d) { if (browser != null) Chromium.wheel(browser, x, y, d); }
    public static void keyPress(int k, int s, int m) { if (browser != null) Chromium.keyPress(browser, k, s, m); }
    public static void keyRelease(int k, int s, int m) { if (browser != null) Chromium.keyRelease(browser, k, s, m); }
    public static void keyTyped(char c, int m) { if (browser != null) Chromium.keyTyped(browser, c, m); }
    public static void dump() { Chromium.dump(browser); }
}
