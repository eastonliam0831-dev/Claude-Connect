package com.claudehands;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import java.util.ArrayList;
import java.util.List;

/** Settings-style layout: sidebar tabs on the left, option list on the right, details + RUN at the bottom. */
public class MainScreen extends Screen {
    static final int TXT = 0xFFD8E6FF, DIM = 0xFF6B7A99;
    int acc = 0xFF00E5FF, acc2 = 0xFFB04CFF, bgc = 0xFF0A0E1A;
    EditBox radius; Button prov;
    static final String[] TABS = {"Chat", "Blocks", "Wood", "Ores", "Mobs", "Utility", "Guide", "Settings"};
    record L(String s, int c) {}

    final Screen parent;
    int tab, scroll, chatScroll, x, y, w, h, cx, cy, cw, ch, rowsN; String logKey = "";
    Actions.Act sel;
    EditBox search, amount, chatIn, key, model, panic;
    Button run, send, save, eat; final Button[] tabBtn = new Button[TABS.length];
    MultiLineTextWidget desc, chatLog, guide, note;
    final List<AbstractWidget> ws = new ArrayList<>(), rows = new ArrayList<>();
    final List<Actions.Act> view = new ArrayList<>();

    public MainScreen(Screen parent) { super(Component.literal("AI Hands")); this.parent = parent; }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { ClaudeHands.show(parent); }

    final List<AbstractWidget> gAct = new ArrayList<>(), gChat = new ArrayList<>(), gGuide = new ArrayList<>(), gSet = new ArrayList<>();
    /** grp == null: always shown. Otherwise the widget only joins the screen while its tab is open. */
    <T extends AbstractWidget> T add(T wd, List<AbstractWidget> grp) {
        if (grp == null) { ws.add(wd); addRenderableWidget(wd); } else grp.add(wd);
        return wd;
    }
    EditBox box(List<AbstractWidget> g, int bx, int by, int bw, int bh, String hint) {
        EditBox e = new EditBox(font, bx, by, bw, bh, Component.literal(hint)); e.setHint(Component.literal(hint)); return add(e, g);
    }
    Button btn(List<AbstractWidget> g, String label, int bx, int by, int bw, int bh, Button.OnPress p) {
        return add(Button.builder(Component.literal(label), p).bounds(bx, by, bw, bh).build(), g);
    }

    @Override
    protected void init() {
        ws.clear(); rows.clear(); gAct.clear(); gChat.clear(); gGuide.clear(); gSet.clear();
        w = Math.min(width - 16, 520); h = Math.min(height - 16, 300); x = (width - w) / 2; y = (height - h) / 2;
        cx = x + 102; cy = y + 30; cw = w - 110; ch = h - 30 - 56;
        int by = y + h - 50;
        for (int i = 0; i < TABS.length; i++) { final int ti = i; tabBtn[i] = btn(null, TABS[i], x + 8, y + 32 + i * 22, 84, 20, b -> setTab(ti)); }
        btn(null, "STOP", x + w - 52, y + 4, 44, 16, b -> Tasks.stopAll("button")).setMessage(Component.literal("STOP").withStyle(ChatFormatting.RED));
        prov = btn(null, "", x + 100, y + 4, 150, 16, b -> cycleProvider());
        search = box(gAct, x + w - 204, y + 4, 148, 16, "Search actions...");
        search.setResponder(s -> { scroll = 0; filter(); buildRows(); });
        desc = add(new MultiLineTextWidget(cx, by, Component.literal(""), font), gAct); desc.setMaxWidth(cw - 176);
        amount = box(gAct, x + w - 168, by + 14, 56, 16, "endless"); amount.setValue("16");
        run = btn(gAct, "RUN", x + w - 108, by + 13, 100, 18, b -> runSel());
        chatLog = add(new MultiLineTextWidget(cx + 6, cy + 6, Component.literal(""), font), gChat); chatLog.setMaxWidth(cw - 12);
        chatIn = box(gChat, cx, by + 13, cw - 84, 18, "Ask the AI or give it a goal..."); chatIn.setMaxLength(300);
        send = btn(gChat, "SEND", x + w - 84, by + 13, 76, 18, b -> send());
        guide = add(new MultiLineTextWidget(cx + 6, cy + 6, Component.literal(GUIDE), font), gGuide); guide.setMaxWidth(cw - 14);
        key = box(gSet, cx, cy + 14, cw - 4, 18, "paste your API key here"); key.setMaxLength(300);
        model = box(gSet, cx, cy + 46, cw - 4, 18, "model name");
        panic = box(gSet, cx, cy + 78, 56, 18, "6");
        eat = btn(gSet, "", cx + 62, cy + 78, 120, 18, b -> { Cfg.I.autoEat = !Cfg.I.autoEat; b.setMessage(Component.literal("Auto-eat: " + (Cfg.I.autoEat ? "ON" : "OFF"))); });
        radius = box(gSet, cx + 190, cy + 78, 70, 18, "0");
        save = btn(gSet, "SAVE SETTINGS", cx, cy + 106, 130, 18, b -> { storeSettings(); Cfg.save(); Brain.log("# Settings saved"); });
        note = add(new MultiLineTextWidget(cx, cy + 132, Component.literal(""), font), gSet); note.setMaxWidth(cw - 8);
        loadSettings(); applyTheme(); setTab(tab);
    }

    void storeSettings() {
        String id = Cfg.I.provider;
        Cfg.I.keys.put(id, key.getValue().trim()); Cfg.I.models.put(id, model.getValue().trim());
        try { Cfg.I.panicHealth = Integer.parseInt(panic.getValue().trim()); } catch (Exception ignored) {}
        try { Cfg.I.searchRadius = Math.max(0, Integer.parseInt(radius.getValue().trim())); } catch (Exception ignored) {}
    }
    void loadSettings() {
        key.setValue(Cfg.I.key()); model.setValue(Cfg.I.model());
        panic.setValue("" + Cfg.I.panicHealth); radius.setValue("" + Cfg.I.searchRadius);
    }
    void cycleProvider() {
        storeSettings(); Cfg.I.provider = Providers.next(Cfg.I.provider).id(); Cfg.save();
        loadSettings(); applyTheme(); logKey = "";
    }
    void applyTheme() {
        Providers.P p = Providers.get(Cfg.I.provider);
        acc = p.accent(); acc2 = p.accent2(); bgc = p.bg();
        prov.setMessage(Component.literal("AI: " + p.name() + (p.free() ? " (FREE)" : " (paid)")));
        note.setMessage(Component.literal(p.name() + ": " + p.note() + " Get a key at " + p.signup() + ". Chat uses your key; the action tabs never use AI and are always free. Only use this on servers that allow automation."));
    }
    static int mix(int a, int b, float t) {
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t), gr = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t), bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return 0xFF000000 | (r << 16) | (gr << 8) | bl;
    }

    void setTab(int t) {
        tab = t; scroll = 0; sel = null;
        for (List<AbstractWidget> g : List.of(gAct, gChat, gGuide, gSet)) for (AbstractWidget wd : g) { ws.remove(wd); removeWidget(wd); }
        List<AbstractWidget> cur = tab >= 1 && tab <= 5 ? gAct : tab == 0 ? gChat : tab == 6 ? gGuide : gSet;
        for (AbstractWidget wd : cur) { ws.add(wd); addRenderableWidget(wd); }
        filter();
        eat.setMessage(Component.literal("Auto-eat: " + (Cfg.I.autoEat ? "ON" : "OFF")));
        for (int i = 0; i < TABS.length; i++)
            tabBtn[i].setMessage(i == tab ? Component.literal("> " + TABS[i]).withStyle(ChatFormatting.AQUA) : Component.literal(TABS[i]));
        refreshDesc(); buildRows(); logKey = "";
    }

    void filter() {
        view.clear(); if (tab < 1 || tab > 5) return;
        String c = TABS[tab].toUpperCase(), q = search.getValue().toLowerCase().trim();
        for (Actions.Act a : Actions.ALL) if (a.cat().equals(c) && (q.isEmpty() || a.label().toLowerCase().contains(q))) view.add(a);
    }

    void buildRows() {
        for (AbstractWidget r : rows) removeWidget(r);
        rows.clear();
        if (tab < 1 || tab > 5) return;
        rowsN = (ch - 18) / 20;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, view.size() - rowsN)));
        for (int i = 0; i < rowsN && scroll + i < view.size(); i++) {
            final Actions.Act a = view.get(scroll + i);
            Component label = a == sel ? Component.literal("> " + a.label()).withStyle(ChatFormatting.AQUA) : Component.literal(a.label());
            Button b = Button.builder(label, bt -> { sel = a; refreshDesc(); buildRows(); }).bounds(cx, cy + 18 + i * 20, cw - 12, 18).build();
            rows.add(b); addRenderableWidget(b);
        }
    }

    void refreshDesc() {
        desc.setMessage(Component.literal(sel == null ? "Click an action in the list to see what it does, then press RUN. Amount blank = keep going until you press STOP." : describe(sel)));
    }

    static String describe(Actions.Act a) {
        String n = a.label();
        return switch (a.cat()) {
            case "BLOCKS" -> n + ": finds the nearest one within 24 blocks, walks there (digging through anything in the way), mines it and picks up the drop. Repeats until Amount is reached. Needs a suitable tool in your hotbar.";
            case "WOOD" -> n + ": chops every log of this tree type nearby and collects the drops. Amount = number of logs.";
            case "ORES" -> n + ": mines this ore (deepslate version too). If none is close it digs to the best depth and tunnels around to find some. Needs a good enough pickaxe in the hotbar.";
            case "MOBS" -> n + ": walks to the nearest one within 40 blocks and attacks it with a sword or axe from your hotbar. Amount = kills.";
            default -> switch (a.arg()) {
                case "stop" -> "Cancels everything Claude Hands is doing right now.";
                case "collect" -> "Walks to dropped items nearby (up to 24 blocks) and picks them up.";
                case "follow" -> "Follows the nearest other player until you press STOP.";
                case "go:down" -> "Digs a safe staircase down. Amount = how many blocks down (default 16).";
                case "go:up" -> "Digs a staircase up. Amount = how many blocks up (default 16).";
                default -> n + ": travels in that direction, digging through obstacles. Amount = blocks (default 16).";
            };
        };
    }

    static final String GUIDE = "WHAT IS THIS?\nYou stay in control of your own player. Claude Hands walks, mines and fights for you using the game's normal controls, client side only.\n\n"
            + "AI BUTTON (top bar): switches between Gemini, Groq and OpenRouter (free tiers) and GPT, Grok and Claude (paid). The whole menu changes color per AI, and each AI keeps its own key.\n\nCHAT: type a goal like 'get me 3 stacks of oak logs'. The AI picks steps, the mod runs them, then the AI sees the result and your inventory and continues.\n\n"
            + "BLOCKS / WOOD / ORES / MOBS / UTILITY: pick an action, set Amount, press RUN. No AI, no cost. Blank Amount = endless.\n\n"
            + "SAFETY: STOP button, J key, low-health auto stop, auto-eat, never digs into water or lava, never breaks chests or furnaces.\n\n"
            + "LIMITS: no crafting, smelting or building. Only uses tools in your hotbar. Servers with anti-cheat may flag it.\n\nSEARCH DISTANCE (Settings): how far to look for blocks and mobs. 0 = infinite, looks through every loaded chunk.\n\nKEYS: K opens this menu, J = emergency stop.";

    void runSel() {
        if (sel == null) { Brain.log("! Pick an action in the list first."); return; }
        String am = amount.getValue().trim(); int n = -1;
        if (!am.isEmpty()) { try { n = Integer.parseInt(am); } catch (Exception ignored) { n = 16; } }
        try {
            Tasks.Task t = Actions.make(sel, n);
            if (t == null) Tasks.stopAll("button"); else Tasks.run(t);
        } catch (Exception e) { Brain.log("! " + e.getMessage()); }
    }

    void send() {
        String s = chatIn.getValue().trim();
        if (!s.isEmpty()) { chatIn.setValue(""); chatScroll = 0; Brain.ask(s); }
    }

    // ---------- drawing ----------
    void tx(GuiGraphicsExtractor g, String s, int px, int py, int c) { g.text(font, s, px, py, c); }
    void frame(GuiGraphicsExtractor g, int bx, int by, int bw, int bh, int c) {
        g.fill(bx, by, bx + bw, by + 1, c); g.fill(bx, by + bh - 1, bx + bw, by + bh, c);
        g.fill(bx, by, bx + 1, by + bh, c); g.fill(bx + bw - 1, by, bx + bw, by + bh, c);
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
    void updateChat() {
        String k = Brain.LOG.size() + ":" + (Brain.LOG.isEmpty() ? 0 : Brain.LOG.get(Brain.LOG.size() - 1).hashCode()) + ":" + chatScroll;
        if (k.equals(logKey)) return; logKey = k;
        List<L> lines = new ArrayList<>();
        if (Brain.LOG.isEmpty()) wrap("Tell the AI a goal: 'get me 3 stacks of oak logs', 'mine diamonds until I say stop', 'hunt cows'. Open the Guide tab to see what everything does.", cw - 24, DIM, lines);
        for (String s : Brain.LOG) wrap(s, cw - 24, s.startsWith("You:") ? 0xE0B0FF : (s.startsWith("Claude:") || s.startsWith("AI:")) ? (acc & 0xFFFFFF) : s.startsWith("!") ? 0xFF4D6A : 0x8A9AB8, lines);
        int rowsC = (ch - 12) / 10, n = lines.size();
        chatScroll = Math.max(0, Math.min(chatScroll, Math.max(0, n - rowsC)));
        int start = Math.max(0, n - rowsC - chatScroll);
        MutableComponent c = Component.empty();
        for (int i = start; i < Math.min(n, start + rowsC); i++) { final int col = lines.get(i).c() & 0xFFFFFF; c.append(Component.literal(lines.get(i).s() + "\n").withStyle(st -> st.withColor(col))); }
        chatLog.setMessage(c);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        long t = System.currentTimeMillis();
        int accent = (((int) (150 + 90 * Math.sin(t / 400.0))) << 24) | (acc & 0xFFFFFF);
        g.fill(0, 0, width, height, 0xCC04060C);
        g.fill(x, y, x + w, y + h, bgc);
        for (int i = 0; i < 24; i++) g.fill(x, y + i, x + w, y + i + 1, mix(mix(bgc, acc2, 0.35f), bgc, i / 24f));
        g.fill(x, y + 24, x + w, y + 25, accent);
        g.fill(x, y + 25, x + 98, y + h, mix(bgc, 0xFF000000, 0.25f)); g.fill(x + 98, y + 25, x + 99, y + h, mix(bgc, acc, 0.25f));
        g.fill(x + 99, y + 25, x + w, y + h, mix(bgc, 0xFFFFFFFF, 0.04f));
        g.fill(x + 99, y + h - 56, x + w, y + h, mix(bgc, 0xFF000000, 0.3f)); g.fill(x + 99, y + h - 56, x + w, y + h - 55, mix(bgc, acc, 0.25f));
        int sy = y + (int) ((t / 25) % h); g.fill(x, sy, x + w, sy + 1, 0x22000000 | (acc & 0xFFFFFF));
        frame(g, x, y, w, h, accent);
        tx(g, "AI HANDS", x + 9, y + 9, acc2); tx(g, "AI HANDS", x + 8, y + 8, acc);

        // sidebar status
        String s = Tasks.status(); boolean idle = s.equals("Idle");
        tx(g, idle ? (Brain.thinking ? "THINKING" : "IDLE") : "RUNNING", x + 8, y + h - 34, idle ? DIM : acc);
        tx(g, font.plainSubstrByWidth(idle ? "ready" : s, 84), x + 8, y + h - 22, TXT);
        tx(g, "K menu   J stop", x + 8, y + h - 11, DIM);

        // content header + extras per tab
        if (tab >= 1 && tab <= 5) {
            tx(g, TABS[tab].toUpperCase() + "  (" + view.size() + ")", cx, cy + 4, acc);
            g.fill(cx, cy + 14, cx + cw - 12, cy + 15, 0xFF1B2B4A);
            if (view.size() > rowsN && rowsN > 0) {
                int th = Math.max(12, rowsN * rowsN * 20 / view.size()), area = rowsN * 20 - th;
                int tp = cy + 18 + (int) (area * (scroll / (double) (view.size() - rowsN)));
                g.fill(x + w - 8, cy + 18, x + w - 6, cy + 18 + rowsN * 20, 0xFF16213A); g.fill(x + w - 8, tp, x + w - 6, tp + th, acc);
            }
            tx(g, "Amount", x + w - 168, y + h - 50 + 3, DIM);
        } else if (tab == 0) { updateChat(); g.fill(cx, cy, cx + cw - 4, cy + ch, 0xFF060912); frame(g, cx, cy, cw - 4, ch, 0xFF1B2B4A); }
        else if (tab == 6) { tx(g, "GUIDE", cx, cy - 22 + 4, acc); }
        else if (tab == 7) {
            tx(g, Providers.get(Cfg.I.provider).name().toUpperCase() + " API KEY", cx, cy + 4, acc); tx(g, "MODEL", cx, cy + 36, acc);
            tx(g, "PANIC STOP AT HP", cx, cy + 68, acc); tx(g, "SEARCH DISTANCE (0 = infinite)", cx + 190, cy + 68, acc);
        }
        for (AbstractWidget wd : ws) wd.extractRenderState(g);
        for (AbstractWidget wd : rows) wd.extractRenderState(g);
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (tab == 0 && chatIn.isFocused() && (e.key() == 257 || e.key() == 335)) { send(); return true; }
        return super.keyPressed(e);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        int d = (int) Math.signum(sy) * 3;
        if (tab == 0) { chatScroll = Math.max(0, chatScroll + d); }
        else if (tab >= 1 && tab <= 5) { scroll = Math.max(0, scroll - d); buildRows(); }
        return true;
    }
}
