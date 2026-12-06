package com.minecraftphone;

import net.fabricmc.loader.api.FabricLoader;

import java.awt.Canvas;
import java.awt.Component;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * The ONLY place that talks to MCEF Modern. It uses reflection so this mod compiles no matter what the library's
 * exact method names are, and it tries several likely names for each action. Anything it cannot find is recorded in
 * config/minecraftphone-api-dump.txt together with the library's real method list, so a missing name can be fixed
 * in this one file.
 */
final class Chromium {
    private static final Object NONE = new Object(); // method not found / failed
    private static final Object OK = new Object();   // method ran and returned void/null

    private static Object api;
    private static CompletableFuture<?> future;
    private static boolean started;
    private static String error;
    private static final Set<String> problems = new LinkedHashSet<>();
    private static Component awtSource;
    private static boolean mouseDown;

    private Chromium() {}

    // ---------- reflection helpers ----------

    private static String[] n(String... names) { return names; }

    private static Object call(Object target, String[] names, Object... args) {
        return target == null ? NONE : callOn(target.getClass(), target, names, args);
    }

    private static Object callOn(Class<?> cls, Object target, String[] names, Object... args) {
        List<String> nameList = Arrays.asList(names);
        for (Method m : cls.getMethods()) {
            if (m.getParameterCount() != args.length || !nameList.contains(m.getName())) continue;
            Object[] conv = convert(m.getParameterTypes(), args);
            if (conv == null) continue;
            try { m.setAccessible(true); } catch (Throwable ignored) { }
            try {
                Object r = m.invoke(target, conv);
                return r == null ? OK : r;
            } catch (InvocationTargetException e) {
                problems.add(m.getName() + " threw " + e.getCause());
                return NONE;
            } catch (Throwable e) {
                // try the next overload
            }
        }
        return NONE;
    }

    private static Object[] convert(Class<?>[] types, Object[] args) {
        Object[] out = new Object[args.length];
        for (int i = 0; i < args.length; i++) {
            Class<?> p = types[i];
            Object a = args[i];
            if (p == int.class || p == Integer.class) { if (!(a instanceof Number x)) return null; out[i] = x.intValue(); }
            else if (p == long.class || p == Long.class) { if (!(a instanceof Number x)) return null; out[i] = x.longValue(); }
            else if (p == double.class || p == Double.class) { if (!(a instanceof Number x)) return null; out[i] = x.doubleValue(); }
            else if (p == float.class || p == Float.class) { if (!(a instanceof Number x)) return null; out[i] = x.floatValue(); }
            else if (p == boolean.class || p == Boolean.class) { if (!(a instanceof Boolean)) return null; out[i] = a; }
            else if (p == char.class || p == Character.class) { if (!(a instanceof Character)) return null; out[i] = a; }
            else if (a == null || p.isInstance(a)) out[i] = a;
            else return null;
        }
        return out;
    }

    /** Fallback when the exact method name is not found: any public method whose name contains one word from each group. */
    private static Object fuzzy(Object target, String[] groupA, String[] groupB, Object... args) {
        if (target == null) return NONE;
        for (Method m : target.getClass().getMethods()) {
            if (m.getParameterCount() != args.length) continue;
            String nm = m.getName().toLowerCase();
            if (!anyIn(nm, groupA) || !anyIn(nm, groupB)) continue;
            Object[] conv = convert(m.getParameterTypes(), args);
            if (conv == null) continue;
            try { m.setAccessible(true); } catch (Throwable ignored) { }
            try { Object r = m.invoke(target, conv); return r == null ? OK : r; }
            catch (InvocationTargetException e) { problems.add(m.getName() + " threw " + e.getCause()); }
            catch (Throwable ignored) { }
        }
        return NONE;
    }

    /**
     * Last-resort matcher: any method whose name matches the regex and whose parameters are all numbers/booleans.
     * Numbers are filled in order from nums (missing ones: 0, or 1 for a 4th "click count"), booleans get `flag`.
     */
    private static Object typed(Object b, String regex, boolean flag, Number... nums) {
        for (Object o : new Object[]{b, target(b)}) {
            if (o == null) continue;
            List<Method> ms = new ArrayList<>(Arrays.asList(o.getClass().getMethods()));
            ms.sort(java.util.Comparator.comparingInt(Method::getParameterCount));
            for (Method m : ms) {
                if (m.getDeclaringClass() == Object.class || !m.getName().toLowerCase().matches(regex)) continue;
                Class<?>[] ps = m.getParameterTypes();
                Object[] args = new Object[ps.length];
                int ni = 0;
                boolean good = true;
                for (int i = 0; i < ps.length && good; i++) {
                    Class<?> p = ps[i];
                    if (p == boolean.class || p == Boolean.class) args[i] = flag;
                    else if (p.isPrimitive() && p != char.class) {
                        double v = ni < nums.length ? nums[ni].doubleValue() : (ni == 3 ? 1 : 0);
                        ni++;
                        if (p == int.class) args[i] = (int) v; else if (p == long.class) args[i] = (long) v;
                        else if (p == double.class) args[i] = v; else if (p == float.class) args[i] = (float) v;
                        else good = false;
                    } else good = false;
                }
                if (!good || ni < Math.min(2, nums.length)) continue;
                try { m.setAccessible(true); Object r = m.invoke(o, args); return r == null ? OK : r; }
                catch (Throwable ignored) { }
            }
        }
        return NONE;
    }

    // ---------- JavaScript input (used when the library has no usable mouse/keyboard methods) ----------

    private static final Map<Object, Boolean> jsModes = new IdentityHashMap<>();

    /** True when the browser object has nothing that looks like mouse input, but can run JavaScript. */
    private static boolean jsMode(Object b) {
        if (b == null) return false;
        Boolean c = jsModes.get(b);
        if (c != null) return c;
        boolean mouse = false, js = false;
        for (Object o : new Object[]{b, target(b)}) {
            for (Method m : o.getClass().getMethods()) {
                String nm = m.getName().toLowerCase();
                if (nm.equals("sendmouseevent") || nm.matches(".*mouse.*(press|click|button|down).*")) mouse = true;
                if (nm.equals("executejavascript")) js = true;
            }
        }
        boolean r = !mouse && js;
        if (r) problems.add("no native mouse input found - using JavaScript clicks instead");
        jsModes.put(b, r);
        return r;
    }

    private static String q(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char ch : s.toCharArray()) {
            if (ch == '"' || ch == '\\') sb.append('\\').append(ch);
            else if (ch == '\n') sb.append("\\n");
            else if (ch < 32) sb.append(String.format("\\u%04x", (int) ch));
            else sb.append(ch);
        }
        return sb.append('"').toString();
    }

    private static void runJs(Object b, String code) {
        if (!ok(call(target(b), n("executeJavaScript"), code, "about:blank", 0))) miss("executeJavaScript(String,String,int)");
    }

    private static void jsClick(Object b, int x, int y) {
        runJs(b, "(function(x,y){var e=document.elementFromPoint(x,y);if(!e)return;"
            + "['pointerdown','mousedown','pointerup','mouseup','click'].forEach(function(t){"
            + "e.dispatchEvent(new MouseEvent(t,{bubbles:true,cancelable:true,view:window,clientX:x,clientY:y,button:0}));});"
            + "if(e.focus)e.focus();})(" + x + "," + y + ")");
    }

    private static void jsWheel(Object b, int x, int y, double delta) {
        runJs(b, "(function(x,y,d){var e=document.elementFromPoint(x,y);"
            + "while(e&&e!==document.body&&e!==document.documentElement){var s=getComputedStyle(e).overflowY;"
            + "if((s=='auto'||s=='scroll')&&e.scrollHeight>e.clientHeight){e.scrollBy(0,d);return;}e=e.parentElement;}"
            + "window.scrollBy(0,d);})(" + x + "," + y + "," + (-delta) + ")");
    }

    private static void jsType(Object b, String text) {
        runJs(b, "(function(c){var a=document.activeElement;if(!a)return;"
            + "if(a.isContentEditable){document.execCommand('insertText',false,c);return;}"
            + "if(!('value' in a))return;var v=a.value,s=a.selectionStart,e=a.selectionEnd;if(s==null||e==null){s=v.length;e=v.length;}"
            + "var d=Object.getOwnPropertyDescriptor(Object.getPrototypeOf(a),'value');"
            + "var nv=v.slice(0,s)+c+v.slice(e);if(d&&d.set)d.set.call(a,nv);else a.value=nv;"
            + "try{a.selectionStart=a.selectionEnd=s+c.length;}catch(x){}a.dispatchEvent(new Event('input',{bubbles:true}));})(" + q(text) + ")");
    }

    private static void jsKey(Object b, int glfwKey) {
        if (glfwKey == 259) { // backspace
            runJs(b, "(function(){var a=document.activeElement;if(!a)return;if(a.isContentEditable){document.execCommand('delete');return;}"
                + "if(!('value' in a))return;var s=a.selectionStart,e=a.selectionEnd,v=a.value;if(s===e&&s>0)s--;"
                + "var d=Object.getOwnPropertyDescriptor(Object.getPrototypeOf(a),'value');var nv=v.slice(0,s)+v.slice(e);"
                + "if(d&&d.set)d.set.call(a,nv);else a.value=nv;a.selectionStart=a.selectionEnd=s;a.dispatchEvent(new Event('input',{bubbles:true}));})()");
        } else if (glfwKey == 257 || glfwKey == 335) { // enter
            runJs(b, "(function(){var a=document.activeElement;if(!a)return;"
                + "['keydown','keypress','keyup'].forEach(function(t){a.dispatchEvent(new KeyboardEvent(t,{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true,cancelable:true}));});"
                + "if(a.form&&a.tagName!=='TEXTAREA'){if(a.form.requestSubmit)a.form.requestSubmit();else a.form.submit();}})()");
        }
    }

    private static boolean anyIn(String s, String[] words) {
        if (words.length == 0) return true;
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    private static boolean ok(Object r) { return r != NONE; }
    private static boolean isObj(Object r) { return r != NONE && r != OK; }
    private static void miss(String what) { problems.add("no working method for: " + what); }

    // ---------- startup ----------

    private static void start() {
        if (started) return;
        started = true;
        try {
            Class<?> c = Class.forName("net.dimaskama.mcef.api.MCEFApi");
            callOn(c, null, n("initialize"));
            Object f = callOn(c, null, n("getInstanceFuture"));
            if (f instanceof CompletableFuture<?> cf) future = cf;
            else error = "MCEFApi.getInstanceFuture() was not found";
        } catch (Throwable t) {
            error = "MCEF Modern is not installed or its API changed: " + t;
        }
    }

    /** True once MCEF Modern has finished downloading/starting Chromium (first launch only takes a while). */
    static boolean isReady() {
        start();
        if (api != null) return true;
        if (future != null && future.isDone()) {
            try { api = future.getNow(null); }
            catch (Throwable t) { error = "MCEF failed to initialise: " + t; future = null; }
        }
        return api != null;
    }

    static String error() { return error; }

    static Object createBrowser(String url) {
        Object r = call(api, n("createBrowser"), url, false);
        if (!isObj(r)) r = call(api, n("createBrowser"), url);
        if (!isObj(r)) { error = "createBrowser(url, boolean) was not found on the MCEF api object"; return null; }
        return r;
    }

    // ---------- browser actions ----------

    static void resize(Object b, int w, int h) { if (!ok(call(b, n("resize", "setSize"), w, h))) miss("resize(int,int)"); }
    static void setFps(Object b, int fps) { call(b, n("setWindowlessFrameRate", "setFrameRate"), fps); }
    static void setFocus(Object b, boolean f) { if (!ok(call(b, n("setFocus"), f))) miss("setFocus(boolean)"); }
    static void loadUrl(Object b, String url) { if (!ok(call(b, n("loadURL", "loadUrl"), url))) miss("loadURL(String)"); }
    static void goBack(Object b) { if (!ok(call(b, n("goBack")))) miss("goBack()"); }
    static void reload(Object b) { if (!ok(call(b, n("reload")))) miss("reload()"); }

    static void close(Object b) {
        if (!ok(call(b, n("close"), true)) && !ok(call(b, n("close")))) miss("close()");
    }

    /** The browser's current frame as a Blaze3D GpuTextureView (an Object here so nothing needs compiling against it). */
    static Object textureView(Object b) {
        Object r = call(b, n("getTextureView", "textureView"));
        return isObj(r) ? r : null;
    }

    /**
     * OpenGL id of the texture behind that view, or -1. Uses Minecraft's own classes directly (NOT reflection):
     * at runtime Minecraft's methods have obfuscated names, so looking them up by name never works.
     */
    static int glId(Object view) {
        try {
            if (view instanceof com.mojang.blaze3d.textures.GpuTextureView v) {
                com.mojang.blaze3d.textures.GpuTexture t = v.texture();
                if (t instanceof com.mojang.blaze3d.opengl.GlTexture g) return g.glId();
                problems.add("texture is not an OpenGL texture: " + t.getClass().getName());
            } else problems.add("texture view is not a GpuTextureView: " + view.getClass().getName());
        } catch (Throwable t) { problems.add("glId failed: " + t); }
        return -1;
    }

    // ---------- input ----------

    // MCEF Modern's browser takes Minecraft's own input events directly (onMouseClicked(MouseButtonEvent, boolean),
    // onMouseReleased(MouseButtonEvent), onMouseMoved(int,int), onMouseScrolled(int,int,double), onKeyPressed(KeyEvent),
    // onKeyReleased(KeyEvent), onCharTyped(CharacterEvent)). Found from the in-game Info panel.

    /** Copy of a Minecraft mouse event with new x/y (the first two double components), via its record constructor. */
    private static Object remapMouse(Object ev, double x, double y) {
        try {
            Class<?> c = ev.getClass();
            RecordComponent[] rc = c.getRecordComponents();
            Class<?>[] types = new Class<?>[rc.length];
            Object[] vals = new Object[rc.length];
            int doubles = 0;
            for (int i = 0; i < rc.length; i++) {
                types[i] = rc[i].getType();
                Method acc = rc[i].getAccessor();
                acc.setAccessible(true);
                vals[i] = acc.invoke(ev);
                if (types[i] == double.class && doubles < 2) { vals[i] = doubles == 0 ? x : y; doubles++; }
            }
            var ctor = c.getDeclaredConstructor(types);
            ctor.setAccessible(true);
            return ctor.newInstance(vals);
        } catch (Throwable t) {
            problems.add("could not rebuild mouse event: " + t);
            return null;
        }
    }

    /** Keys the library's own key handling does not deal with, so they are done with JavaScript instead. */
    static boolean isSpecialKey(int key, int mods) {
        boolean ctrl = (mods & 2) != 0;
        if (ctrl && (key == 65 || key == 67 || key == 86 || key == 88)) return true; // Ctrl+A / C / V / X
        return key == 259 || key == 261 || key == 257 || key == 335 || key == 263 || key == 262 || key == 268 || key == 269;
    }

    /** @return true if the key was handled here. */
    static boolean jsSpecial(Object b, int key, int mods, String clipboard) {
        if (b == null || !isSpecialKey(key, mods)) return false;
        boolean ctrl = (mods & 2) != 0;
        if (ctrl) {
            switch (key) {
                case 65 -> runJs(b, "(function(){var a=document.activeElement;if(a&&a.select&&('value' in a))a.select();else document.execCommand('selectAll');})()");
                case 67 -> runJs(b, "document.execCommand('copy')");
                case 88 -> runJs(b, "document.execCommand('cut')");
                case 86 -> { if (clipboard != null && !clipboard.isEmpty()) jsType(b, clipboard); }
                default -> { }
            }
            return true;
        }
        switch (key) {
            case 259, 257, 335 -> jsKey(b, key);
            case 261 -> runJs(b, "(function(){var a=document.activeElement;if(!a)return;if(a.isContentEditable){document.execCommand('forwardDelete');return;}"
                + "if(!('value' in a))return;var s=a.selectionStart,e=a.selectionEnd,v=a.value;if(s===e&&e<v.length)e++;"
                + "var d=Object.getOwnPropertyDescriptor(Object.getPrototypeOf(a),'value');var nv=v.slice(0,s)+v.slice(e);"
                + "if(d&&d.set)d.set.call(a,nv);else a.value=nv;a.selectionStart=a.selectionEnd=s;a.dispatchEvent(new Event('input',{bubbles:true}));})()");
            case 263, 262, 268, 269 -> {
                String k = key == 263 ? "L" : key == 262 ? "R" : key == 268 ? "H" : "E";
                runJs(b, "(function(k){var a=document.activeElement;if(!a||!('value' in a)||a.selectionStart==null)return;"
                    + "var s=a.selectionStart,e=a.selectionEnd,L=a.value.length,p;"
                    + "if(k=='L')p=(s==e)?Math.max(0,s-1):s;else if(k=='R')p=(s==e)?Math.min(L,e+1):e;else if(k=='H')p=0;else p=L;"
                    + "a.setSelectionRange(p,p);})(" + q(k) + ")");
            }
            default -> { return false; }
        }
        return true;
    }

    static boolean hasEventApi(Object b) { return b != null && hasMethod(b, "onMouseClicked"); }

    static boolean evClick(Object b, Object ev, int x, int y, boolean dbl) {
        if (!hasEventApi(b)) return false;
        Object m = remapMouse(ev, x, y);
        return m != null && ok(call(b, n("onMouseClicked"), m, dbl));
    }

    static boolean evRelease(Object b, Object ev, int x, int y) {
        if (!hasEventApi(b)) return false;
        Object m = remapMouse(ev, x, y);
        return m != null && ok(call(b, n("onMouseReleased"), m));
    }

    static boolean evKey(Object b, Object ev, boolean press) {
        if (b == null || !hasMethod(b, "onKeyPressed")) return false;
        return ok(call(b, n(press ? "onKeyPressed" : "onKeyReleased"), ev));
    }

    static boolean evChar(Object b, Object ev) {
        if (b == null || !hasMethod(b, "onCharTyped")) return false;
        return ok(call(b, n("onCharTyped"), ev));
    }

    private static final Map<Object, Object> targets = new IdentityHashMap<>();

    private static boolean hasMethod(Object o, String name) {
        for (Method m : o.getClass().getMethods()) if (m.getName().equals(name)) return true;
        return false;
    }

    /** Finds the object that really accepts AWT mouse/key events: the browser itself, or something it wraps. */
    private static Object findTarget(Object o, int depth) {
        if (hasMethod(o, "sendMouseEvent")) return o;
        if (depth >= 3) return null;
        for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getType().isPrimitive() || Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(o);
                    if (v == null) continue;
                    String cn = v.getClass().getName();
                    if (cn.startsWith("java.") || cn.startsWith("net.minecraft") || cn.startsWith("com.mojang")) continue;
                    Object r = findTarget(v, depth + 1);
                    if (r != null) return r;
                } catch (Throwable ignored) { }
            }
        }
        for (Method m : o.getClass().getMethods()) {
            String nm = m.getName().toLowerCase();
            if (m.getParameterCount() != 0 || m.getReturnType().isPrimitive() || !nm.contains("browser")) continue;
            try {
                Object v = m.invoke(o);
                if (v != null && v != o) { Object r = findTarget(v, depth + 1); if (r != null) return r; }
            } catch (Throwable ignored) { }
        }
        return null;
    }

    private static Object target(Object b) {
        if (b == null) return null;
        Object t = targets.get(b);
        if (t == null) {
            t = findTarget(b, 0);
            if (t == null) { problems.add("no object with sendMouseEvent found inside the browser"); t = b; }
            targets.put(b, t);
        }
        return t;
    }


    private static Component src() {
        if (awtSource == null) awtSource = new Canvas();
        return awtSource;
    }

    private static int awtButton(int glfw) { return glfw == 0 ? MouseEvent.BUTTON1 : glfw == 1 ? MouseEvent.BUTTON3 : MouseEvent.BUTTON2; }
    private static int awtDownMask(int glfw) { return glfw == 0 ? InputEvent.BUTTON1_DOWN_MASK : glfw == 1 ? InputEvent.BUTTON3_DOWN_MASK : InputEvent.BUTTON2_DOWN_MASK; }

    private static void awtMouse(Object b, int id, int x, int y, int button, int mods, int clicks) {
        try {
            MouseEvent e = new MouseEvent(src(), id, System.currentTimeMillis(), mods, x, y, clicks, false, button);
            if (!ok(call(target(b), n("sendMouseEvent"), e))) miss("sendMouseEvent(MouseEvent)");
        } catch (Throwable t) { problems.add("AWT mouse event failed: " + t); }
    }

    static void mousePress(Object b, int x, int y, int button) {
        mouseDown = true;
        if (jsMode(b)) return;
        if (ok(call(b, n("sendMousePress"), x, y, button))) return;
        if (ok(fuzzy(b, n("mouse"), n("press", "down", "click"), x, y, button))) return;
        if (ok(typed(b, ".*(mouse|click|button).*(press|down|click).*", true, x, y, button))) return;
        if (ok(typed(b, ".*mouse.*button.*", true, x, y, button))) return;
        awtMouse(b, MouseEvent.MOUSE_PRESSED, x, y, awtButton(button), awtDownMask(button), 1);
    }

    static void mouseRelease(Object b, int x, int y, int button) {
        mouseDown = false;
        if (jsMode(b)) { if (button == 0) jsClick(b, x, y); return; }
        if (ok(call(b, n("sendMouseRelease"), x, y, button))) return;
        if (ok(fuzzy(b, n("mouse"), n("release", "up"), x, y, button))) return;
        if (ok(typed(b, ".*(mouse|click|button).*(release|up).*", false, x, y, button))) return;
        if (ok(typed(b, ".*mouse.*button.*", false, x, y, button))) return;
        awtMouse(b, MouseEvent.MOUSE_RELEASED, x, y, awtButton(button), 0, 1);
        awtMouse(b, MouseEvent.MOUSE_CLICKED, x, y, awtButton(button), 0, 1);
    }

    static void mouseMove(Object b, int x, int y) {
        if (ok(call(b, n("onMouseMoved"), x, y))) return;
        if (jsMode(b)) return;
        if (ok(call(b, n("sendMouseMove"), x, y))) return;
        if (ok(fuzzy(b, n("mouse"), n("move", "motion", "drag"), x, y))) return;
        if (ok(typed(b, ".*(mouse|cursor|pointer).*(move|motion|pos|drag).*", false, x, y))) return;
        awtMouse(b, mouseDown ? MouseEvent.MOUSE_DRAGGED : MouseEvent.MOUSE_MOVED, x, y, MouseEvent.NOBUTTON,
                mouseDown ? InputEvent.BUTTON1_DOWN_MASK : 0, 0);
    }

    static void wheel(Object b, int x, int y, double delta) {
        if (ok(call(b, n("onMouseScrolled"), x, y, delta))) return;
        if (jsMode(b)) { jsWheel(b, x, y, delta); return; }
        if (ok(call(b, n("sendMouseWheel"), x, y, delta, 0))) return;
        if (ok(fuzzy(b, n("wheel", "scroll"), n(""), x, y, delta, 0))) return;
        if (ok(fuzzy(b, n("wheel", "scroll"), n(""), x, y, delta))) return;
        if (ok(typed(b, ".*(wheel|scroll).*", false, x, y, delta))) return;
        try {
            int rot = delta == 0 ? 0 : (delta > 0 ? -1 : 1) * Math.max(1, (int) Math.round(Math.abs(delta) / 100.0));
            MouseWheelEvent e = new MouseWheelEvent(src(), MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), 0, x, y, 0,
                    false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, rot);
            if (!ok(call(target(b), n("sendMouseWheelEvent"), e))) miss("sendMouseWheelEvent(MouseWheelEvent)");
        } catch (Throwable t) { problems.add("AWT wheel event failed: " + t); }
    }

    /** GLFW key code to AWT virtual key code. Letters, digits and space are the same number in both. */
    private static int vk(int glfw) {
        return switch (glfw) {
            case 257, 335 -> KeyEvent.VK_ENTER;
            case 259 -> KeyEvent.VK_BACK_SPACE;
            case 258 -> KeyEvent.VK_TAB;
            case 261 -> KeyEvent.VK_DELETE;
            case 263 -> KeyEvent.VK_LEFT;
            case 262 -> KeyEvent.VK_RIGHT;
            case 265 -> KeyEvent.VK_UP;
            case 264 -> KeyEvent.VK_DOWN;
            case 268 -> KeyEvent.VK_HOME;
            case 269 -> KeyEvent.VK_END;
            case 266 -> KeyEvent.VK_PAGE_UP;
            case 267 -> KeyEvent.VK_PAGE_DOWN;
            default -> (glfw >= 32 && glfw <= 96) ? glfw : KeyEvent.VK_UNDEFINED;
        };
    }

    private static void awtKey(Object b, int id, int vk, char ch) {
        try {
            KeyEvent e = new KeyEvent(src(), id, System.currentTimeMillis(), 0, vk, ch);
            if (!ok(call(target(b), n("sendKeyEvent"), e))) miss("sendKeyEvent(KeyEvent)");
        } catch (Throwable t) { problems.add("AWT key event failed: " + t); }
    }

    static void keyPress(Object b, int key, int scan, int mods) {
        if (jsMode(b)) { jsKey(b, key); return; }
        if (ok(call(b, n("sendKeyPress"), key, (long) scan, mods))) return;
        if (ok(fuzzy(b, n("key"), n("press", "down"), key, (long) scan, mods))) return;
        if (ok(fuzzy(b, n("key"), n("press", "down"), key, scan, mods))) return;
        if (ok(typed(b, ".*key.*(press|down).*", true, key, scan, mods))) return;
        if (ok(typed(b, ".*key.*", true, key, scan, mods))) return;
        awtKey(b, KeyEvent.KEY_PRESSED, vk(key), KeyEvent.CHAR_UNDEFINED);
    }

    static void keyRelease(Object b, int key, int scan, int mods) {
        if (jsMode(b)) return;
        if (ok(call(b, n("sendKeyRelease"), key, (long) scan, mods))) return;
        if (ok(fuzzy(b, n("key"), n("release", "up"), key, (long) scan, mods))) return;
        if (ok(fuzzy(b, n("key"), n("release", "up"), key, scan, mods))) return;
        if (ok(typed(b, ".*key.*(release|up).*", false, key, scan, mods))) return;
        awtKey(b, KeyEvent.KEY_RELEASED, vk(key), KeyEvent.CHAR_UNDEFINED);
    }

    static void keyTyped(Object b, char ch, int mods) {
        if (jsMode(b)) { jsType(b, String.valueOf(ch)); return; }
        if (ok(call(b, n("sendKeyTyped"), ch, mods))) return;
        if (ok(fuzzy(b, n("key", "char"), n("typed", "type", "char"), ch, mods))) return;
        awtKey(b, KeyEvent.KEY_TYPED, KeyEvent.VK_UNDEFINED, ch);
    }

    // ---------- diagnostics ----------

    /** Writes config/minecraftphone-api-dump.txt: what we could not find, and the library's real method list. */
    static void dump(Object browser) {
        try {
            List<String> out = new ArrayList<>();
            out.add("Minecraft Phone - MCEF Modern API report");
            out.add("error: " + error);
            out.add("problems: " + (problems.isEmpty() ? "none" : ""));
            out.addAll(problems);
            out.add("");
            if (api != null) { out.add("== api object: " + api.getClass().getName()); methods(api.getClass(), out); }
            if (browser != null) { out.add(""); out.add("== browser object: " + browser.getClass().getName()); methods(browser.getClass(), out); }
            Files.write(Path.of(FabricLoader.getInstance().getConfigDir().toString(), "minecraftphone-api-dump.txt"), out);
            // Also print into the game log (logs/latest.log) so one log file has everything.
            for (String l : out) System.out.println("[minecraftphone] " + l);
        } catch (Throwable ignored) { }
    }

    private static void methods(Class<?> c, List<String> out) {
        Arrays.stream(c.getMethods()).map(Method::toGenericString).sorted().forEach(out::add);
    }

    static List<String> problemList() { return new ArrayList<>(problems); }
    static void note(String s) { problems.add(s); }

    /** Method names that look input-related, for the on-screen Info panel. */
    static List<String> debugLines(Object b) {
        List<String> out = new ArrayList<>();
        if (b == null) { out.add("no browser yet - open an app first"); return out; }
        Object t = target(b);
        out.add("browser=" + b.getClass().getName());
        out.add("target=" + t.getClass().getName());
        for (String pr : problems) out.add("! " + pr);
        java.util.TreeSet<String> names = new java.util.TreeSet<>();
        for (Object o : new Object[]{b, t}) {
            for (Method m : o.getClass().getMethods()) {
                if (m.getDeclaringClass() == Object.class) continue;
                String nm = m.getName().toLowerCase();
                if (!nm.matches(".*(mouse|key|click|button|wheel|scroll|focus|send|input|event|type|char|press|release|move|touch|cursor|devtools).*")) continue;
                StringBuilder sb = new StringBuilder(m.getName()).append('(');
                Class<?>[] ps = m.getParameterTypes();
                for (int i = 0; i < ps.length; i++) sb.append(i > 0 ? "," : "").append(ps[i].getSimpleName());
                names.add(sb.append(')').toString());
            }
        }
        out.addAll(names);
        return out;
    }

    /**
     * Makes pages think this is a phone (mobile=true: phone user agent + phone-sized screen) or a PC (mobile=false).
     * Goes through the DevTools client, since the browser object has no executeDevToolsMethod of its own.
     */
    static void emulate(Object b, String ua, boolean mobile, int w, int h) {
        String uaJson = "{\"userAgent\":" + q(ua) + "}";
        Object client = call(b, n("getDevToolsClient"));
        if (isObj(client)) {
            call(client, n("executeDevToolsMethod"), "Emulation.setUserAgentOverride", uaJson);
            if (mobile) {
                call(client, n("executeDevToolsMethod"), "Emulation.setDeviceMetricsOverride",
                    "{\"width\":" + w + ",\"height\":" + h + ",\"deviceScaleFactor\":1,\"mobile\":true}");
                call(client, n("executeDevToolsMethod"), "Emulation.setTouchEmulationEnabled", "{\"enabled\":true}");
            } else {
                call(client, n("executeDevToolsMethod"), "Emulation.clearDeviceMetricsOverride", "{}");
                call(client, n("executeDevToolsMethod"), "Emulation.setTouchEmulationEnabled", "{\"enabled\":false}");
            }
        } else {
            problems.add("getDevToolsClient() gave nothing, cannot switch phone/PC mode");
            call(target(b), n("executeDevToolsMethod"), "Emulation.setUserAgentOverride", uaJson);
        }
    }

    /** Types text into the focused field with JavaScript (used for digits, which the library's char handler may drop). */
    static void typeText(Object b, String text) { jsType(b, text); }

    static boolean hasProblems() { return !problems.isEmpty(); }
}
