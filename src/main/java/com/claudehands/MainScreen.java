package com.claudehands;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import java.util.ArrayList;
import java.util.List;

/** "NEURAL" theme: dark glass panel, pulsing cyan border, magenta glitch title, scanline. Immediate-mode buttons keep it light. */
public class MainScreen extends Screen {
    static final int CYAN = 0xFF00E5FF, MAG = 0xFFB04CFF, TXT = 0xFFD8E6FF, DIM = 0xFF6B7A99, RED = 0xFFFF4D6A;
    record B(int x, int y, int w, int h, Runnable r) { boolean in(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; } }
    record L(String s, int c) {}

    final Screen parent; int tab, scrollChat, scrollAct, catIdx, x, y, w, h;
    EditBox chatIn, search, amount, key, model, panic;
    final List<B> bs = new ArrayList<>();
    List<Actions.Act> view = new ArrayList<>();

    public MainScreen(Screen parent) { super(Component.literal("Claude Hands")); this.parent = parent; }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { ClaudeHands.show(parent); }

    @Override
    protected void init() {
        w = Math.min(width - 24, 600); h = Math.min(height - 24, 340); x = (width - w) / 2; y = (height - h) / 2;
        chatIn = box(x + 12, y + h - 50, w - 96, 18, "Ask Claude or give it a goal...");
        chatIn.setMaxLength(300);
        search = box(x + 12, y + 56, w - 130, 16, "Search 1000+ actions...");
        search.setResponder(s -> { filter(); scrollAct = 0; });
        amount = box(x + w - 110, y + 56, 98, 16, "Amount (blank = endless)"); amount.setValue("16");
        key = box(x + 12, y + 80, w - 24, 18, "sk-ant-..."); key.setMaxLength(200); key.setValue(Cfg.I.apiKey);
        model = box(x + 12, y + 122, w - 24, 18, "claude-haiku-5-5"); model.setValue(Cfg.I.model);
        panic = box(x + 12, y + 164, 60, 18, "6"); panic.setValue("" + Cfg.I.panicHealth);
        filter();
    }

    EditBox box(int bx, int by, int bw, int bh, String hint) {
        EditBox e = new EditBox(font, bx, by, bw, bh, Component.literal(hint));
        e.setHint(Component.literal(hint)); addRenderableWidget(e); return e;
    }

    void filter() {
        view.clear(); String q = search == null ? "" : search.getValue().toLowerCase().trim(); String c = Actions.CATS[catIdx];
        for (Actions.Act a : Actions.ALL) if ((c.equals("ALL") || a.cat().equals(c)) && (q.isEmpty() || a.label().toLowerCase().contains(q))) view.add(a);
    }

    void send() {
        String s = chatIn.getValue().trim();
        if (!s.isEmpty()) { chatIn.setValue(""); scrollChat = 0; Brain.ask(s); }
    }

    void runAct(Actions.Act a) {
        String am = amount.getValue().trim(); int n = -1;
        if (!am.isEmpty()) { try { n = Integer.parseInt(am); } catch (Exception ignored) { n = 16; } }
        try {
            Tasks.Task t = Actions.make(a, n);
            if (t == null) Tasks.stopAll("button"); else Tasks.run(t);
        } catch (Exception e) { Brain.log("! " + e.getMessage()); }
    }

    // ---------- drawing helpers ----------
    void tx(GuiGraphicsExtractor g, String s, int px, int py, int c) { g.text(font, s, px, py, c); }
    void frame(GuiGraphicsExtractor g, int bx, int by, int bw, int bh, int c) {
        g.fill(bx, by, bx + bw, by + 1, c); g.fill(bx, by + bh - 1, bx + bw, by + bh, c);
        g.fill(bx, by, bx + 1, by + bh, c); g.fill(bx + bw - 1, by, bx + bw, by + bh, c);
    }
    void btn(GuiGraphicsExtractor g, int mx, int my, int bx, int by, int bw, int bh, String label, int col, boolean active, Runnable r) {
        boolean hov = mx >= bx && mx < bx + bw && my >= by && my < by + bh;
        g.fill(bx, by, bx + bw, by + bh, active ? 0xFF1B3158 : hov ? 0xFF15233F : 0xFF0D1526);
        g.fill(bx, by + bh - 1, bx + bw, by + bh, active || hov ? col : 0xFF26365A);
        tx(g, label, bx + (bw - font.width(label)) / 2, by + (bh - 8) / 2, active || hov ? 0xFFFFFFFF : col);
        bs.add(new B(bx, by, bw, bh, r));
    }
    void wrap(String s, int maxW, int col, List<L> out) {
        StringBuilder cur = new StringBuilder();
        for (String wd : s.split(" ")) {
            String t = cur.length() == 0 ? wd : cur + " " + wd;
            if (font.width(t) > maxW && cur.length() > 0) { out.add(new L(cur.toString(), col)); cur = new StringBuilder("  " + wd); }
            else cur = new StringBuilder(t);
        }
        out.add(new L(cur.toString(), col));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        super.extractRenderState(g, mx, my, pt);
        bs.clear();
        long t = System.currentTimeMillis();
        int pulse = (int) (150 + 90 * Math.sin(t / 400.0));
        int accent = (pulse << 24) | 0x00E5FF;

        // panel, gradient header, scanline, border, sci-fi corners
        g.fill(x, y, x + w, y + h, 0xF2090D18);
        for (int i = 0; i < 28; i++) {
            int r = 0x1B - i / 3, b = 0x3A - i; g.fill(x, y + i, x + w, y + i + 1, 0xFF000000 | (Math.max(r, 8) << 16) | (0x10 << 8) | Math.max(b, 0x18));
        }
        g.fill(x, y + (int) ((t / 25) % h), x + w, y + (int) ((t / 25) % h) + 1, 0x2200E5FF);
        frame(g, x, y, w, h, accent);
        for (int cx : new int[]{x - 1, x + w - 9}) for (int cy : new int[]{y - 1, y + h - 1}) { g.fill(cx, cy, cx + 10, cy + 2, MAG); }
        tx(g, "CLAUDE HANDS", x + 13, y + 11, MAG);
        tx(g, "CLAUDE HANDS", x + 12, y + 10, CYAN);
        tx(g, "neural autopilot", x + 12 + font.width("CLAUDE HANDS") + 8, y + 10, DIM);
        btn(g, mx, my, x + w - 64, y + 6, 54, 16, "STOP", RED, !Tasks.status().equals("Idle"), () -> Tasks.stopAll("button"));

        String[] tabs = {"CHAT", "ACTIONS", "SETTINGS"};
        for (int i = 0; i < 3; i++) { final int ti = i; btn(g, mx, my, x + 12 + i * 94, y + 32, 90, 16, tabs[i], CYAN, tab == i, () -> tab = ti); }
        chatIn.visible = tab == 0; search.visible = amount.visible = tab == 1;
        key.visible = model.visible = panic.visible = tab == 2;

        int top = y + 56, bottom = y + h - 26;
        if (tab == 0) drawChat(g, mx, my, top, bottom);
        else if (tab == 1) drawActions(g, mx, my, top, bottom);
        else drawSettings(g, mx, my);

        // status bar
        g.fill(x + 1, y + h - 22, x + w - 1, y + h - 1, 0xFF070A12);
        String s = Tasks.status(); boolean idle = s.equals("Idle");
        tx(g, (idle ? "IDLE" : "RUNNING") + "  " + (idle ? (Brain.thinking ? "Claude is thinking..." : "ready") : s), x + 10, y + h - 15, idle ? DIM : CYAN);
        String hk = "K menu  J emergency stop"; tx(g, hk, x + w - 10 - font.width(hk), y + h - 15, DIM);

        // re-draw text boxes on top of the panel (the base screen drew them underneath it)
        for (EditBox e : new EditBox[]{chatIn, search, amount, key, model, panic}) if (e.visible) e.extractRenderState(g, mx, my, pt);
    }

    void drawChat(GuiGraphicsExtractor g, int mx, int my, int top, int bottom) {
        int bh = bottom - top - 26;
        g.fill(x + 12, top, x + w - 12, top + bh, 0xFF060912); frame(g, x + 12, top, w - 24, bh, 0xFF1B2B4A);
        List<L> lines = new ArrayList<>();
        if (Brain.LOG.isEmpty()) { wrap("Tell me a goal: \"get me 3 stacks of oak logs\", \"mine diamonds until I say stop\", \"hunt cows\". The ACTIONS tab runs things instantly without using any AI.", w - 40, DIM, lines); }
        for (String s : Brain.LOG) {
            int c = s.startsWith("You:") ? 0xFFE0B0FF : s.startsWith("Claude:") ? CYAN : s.startsWith("!") ? RED : DIM;
            wrap(s, w - 40, c, lines);
        }
        int rows = (bh - 8) / 10, n = lines.size();
        scrollChat = Math.max(0, Math.min(scrollChat, Math.max(0, n - rows)));
        int start = Math.max(0, n - rows - scrollChat);
        for (int i = 0; i < rows && start + i < n; i++) tx(g, lines.get(start + i).s(), x + 18, top + 5 + i * 10, lines.get(start + i).c());
        btn(g, mx, my, x + w - 78, y + h - 50, 66, 18, "SEND", MAG, false, this::send);
    }

    void drawActions(GuiGraphicsExtractor g, int mx, int my, int top, int bottom) {
        int cw = (w - 24) / Actions.CATS.length;
        for (int i = 0; i < Actions.CATS.length; i++) { final int ci = i; btn(g, mx, my, x + 12 + i * cw, top + 20, cw - 2, 14, Actions.CATS[i], MAG, catIdx == i, () -> { catIdx = ci; scrollAct = 0; filter(); }); }
        int ly = top + 38, rows = (bottom - ly) / 14;
        scrollAct = Math.max(0, Math.min(scrollAct, Math.max(0, view.size() - rows)));
        g.fill(x + 12, ly - 2, x + w - 12, ly + rows * 14 + 1, 0xFF060912);
        for (int i = 0; i < rows && scrollAct + i < view.size(); i++) {
            Actions.Act a = view.get(scrollAct + i); int ry = ly + i * 14;
            boolean hov = mx >= x + 12 && mx < x + w - 16 && my >= ry && my < ry + 14;
            if (hov) g.fill(x + 12, ry, x + w - 16, ry + 14, 0xFF14274A);
            tx(g, a.label(), x + 18, ry + 3, hov ? 0xFFFFFFFF : TXT);
            tx(g, a.cat(), x + w - 24 - font.width(a.cat()), ry + 3, DIM);
            final Actions.Act fa = a; bs.add(new B(x + 12, ry, w - 28, 14, () -> runAct(fa)));
        }
        if (view.size() > rows) { // scrollbar
            int th = Math.max(10, rows * rows * 14 / view.size()), tp = ly + (int) ((rows * 14 - th) * (scrollAct / (double) (view.size() - rows)));
            g.fill(x + w - 14, tp, x + w - 12, tp + th, CYAN);
        }
        tx(g, view.size() + " actions", x + 12, bottom - 2 + 2, DIM);
    }

    void drawSettings(GuiGraphicsExtractor g, int mx, int my) {
        tx(g, "ANTHROPIC API KEY", x + 12, y + 68, CYAN);
        tx(g, "MODEL", x + 12, y + 110, CYAN);
        tx(g, "PANIC STOP AT HP (20 = full)", x + 12, y + 152, CYAN);
        btn(g, mx, my, x + 90, y + 164, 110, 18, "Auto-eat: " + (Cfg.I.autoEat ? "ON" : "OFF"), MAG, Cfg.I.autoEat, () -> Cfg.I.autoEat = !Cfg.I.autoEat);
        btn(g, mx, my, x + 12, y + 192, 110, 18, "SAVE", CYAN, false, () -> {
            Cfg.I.apiKey = key.getValue().trim(); Cfg.I.model = model.getValue().trim().isEmpty() ? "claude-haiku-5-5" : model.getValue().trim();
            try { Cfg.I.panicHealth = Integer.parseInt(panic.getValue().trim()); } catch (Exception ignored) {}
            Cfg.save(); Brain.log("# Settings saved");
        });
        List<L> n = new ArrayList<>();
        wrap("The key is stored in plain text in config/claudehands.json. Chat uses your Anthropic API (billed per use, separate from a claude.ai subscription); ACTIONS buttons never call the API. Only use this on servers that allow automation.", w - 24, DIM, n);
        for (int i = 0; i < n.size(); i++) tx(g, n.get(i).s(), x + 12, y + 222 + i * 10, n.get(i).c());
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        boolean r = super.mouseClicked(e, dbl);
        if (e.button() == 0) for (B b : new ArrayList<>(bs)) if (b.in(e.x(), e.y())) { b.r().run(); return true; }
        return r;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (tab == 0 && chatIn.isFocused() && (e.key() == GLFW.GLFW_KEY_ENTER || e.key() == GLFW.GLFW_KEY_KP_ENTER)) { send(); return true; }
        return super.keyPressed(e);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        int d = (int) Math.signum(sy) * 3;
        if (tab == 0) scrollChat = Math.max(0, scrollChat + d); else if (tab == 1) scrollAct = Math.max(0, scrollAct - d);
        return true;
    }
}
