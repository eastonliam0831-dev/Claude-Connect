package com.claudehands;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import java.net.URI;
import java.net.http.*;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.*;

/**
 * The agent loop: you talk -> the AI picks a tool -> the mod runs it locally -> the result (+ your inventory)
 * goes back -> the AI decides the next step. Claude uses its own format; Gemini, Groq, OpenRouter, GPT and Grok
 * all use the OpenAI chat-completions format. Buttons in the action tabs never touch this class (free).
 */
public class Brain {
    static final Minecraft mc = Minecraft.getInstance();
    static final HttpClient H = HttpClient.newHttpClient();
    public static final List<String> LOG = new ArrayList<>();
    static final JsonArray hist = new JsonArray();    // Claude-format history
    static final JsonArray ohist = new JsonArray();   // OpenAI-format history
    public static boolean aborted, thinking; static int pending; static boolean curClaude;
    static JsonArray results = new JsonArray();

    static final String SYS = "You control the user's Minecraft Java player through tools. You can mine/gather blocks, chop wood, hunt mobs, follow players, walk/dig in a direction, go to coordinates and collect drops. You cannot craft, smelt, build or fight players. Every user message ends with [STATE]. For bigger goals chain tools one at a time and read each result. Be brief (1-2 sentences). Answer Minecraft questions normally.";
    static final JsonArray TOOLS = JsonParser.parseString("""
        [{"name":"gather","description":"Find and mine blocks. target = block id (diamond_ore, cobblestone, sand) or a wood type (oak, birch, crimson). count<=0 = until stopped.","input_schema":{"type":"object","properties":{"target":{"type":"string"},"count":{"type":"integer"}},"required":["target"]}},
         {"name":"kill","description":"Hunt a mob type (zombie, cow, ...).","input_schema":{"type":"object","properties":{"mob":{"type":"string"},"count":{"type":"integer"}},"required":["mob"]}},
         {"name":"follow","description":"Follow a player (name optional = nearest).","input_schema":{"type":"object","properties":{"player":{"type":"string"}}}},
         {"name":"goto","description":"Walk to coordinates, digging through obstacles.","input_schema":{"type":"object","properties":{"x":{"type":"integer"},"y":{"type":"integer"},"z":{"type":"integer"}},"required":["x","y","z"]}},
         {"name":"travel","description":"Go/dig N blocks in a direction.","input_schema":{"type":"object","properties":{"direction":{"type":"string","enum":["north","south","east","west","forward","back","up","down"]},"length":{"type":"integer"}},"required":["direction","length"]}},
         {"name":"collect_drops","description":"Pick up nearby dropped items.","input_schema":{"type":"object","properties":{}}},
         {"name":"stop","description":"Cancel the current work.","input_schema":{"type":"object","properties":{}}}]
        """).getAsJsonArray();
    static final JsonArray OTOOLS = new JsonArray();
    static {
        for (JsonElement e : TOOLS) {
            JsonObject t = e.getAsJsonObject(), f = new JsonObject(), w = new JsonObject();
            f.addProperty("name", t.get("name").getAsString()); f.addProperty("description", t.get("description").getAsString());
            f.add("parameters", t.get("input_schema"));
            w.addProperty("type", "function"); w.add("function", f); OTOOLS.add(w);
        }
    }

    public static void log(String s) { LOG.add(s); if (LOG.size() > 300) LOG.remove(0); }

    static String state() {
        var pl = mc.player; if (pl == null) return "not in a world";
        TreeMap<String, Integer> inv = new TreeMap<>();
        for (int i = 0; i < pl.getInventory().getContainerSize(); i++) {
            ItemStack s = pl.getInventory().getItem(i);
            if (!s.isEmpty()) inv.merge(BuiltInRegistries.ITEM.getKey(s.getItem()).getPath(), s.getCount(), Integer::sum);
        }
        StringBuilder sb = new StringBuilder("pos " + pl.blockPosition().toShortString() + ", hp " + (int) pl.getHealth()
                + ", food " + pl.getFoodData().getFoodLevel() + ", inv: ");
        int c = 0; for (var e : inv.entrySet()) { if (c++ >= 25) break; sb.append(e.getKey()).append(' ').append(e.getValue()).append(", "); }
        return sb.toString();
    }

    public static void ask(String text) {
        if (thinking) { log("! Still thinking, one sec."); return; }
        if (pending > 0) Tasks.stopAll("new message");
        aborted = false;
        log("You: " + text);
        JsonObject m = new JsonObject(); m.addProperty("role", "user"); m.addProperty("content", text + "\n[STATE] " + state());
        (Providers.get(Cfg.I.provider).claude() ? hist : ohist).add(m);
        call();
    }

    static void trim(JsonArray h) {
        while (h.size() > 30) h.remove(0);
        while (h.size() > 0) {
            JsonObject f = h.get(0).getAsJsonObject();
            if (f.get("role").getAsString().equals("user") && f.get("content").isJsonPrimitive()) break;
            h.remove(0);
        }
    }

    static void call() {
        Providers.P p = Providers.get(Cfg.I.provider);
        if (Cfg.I.key().isBlank()) { log("! Add your " + p.name() + " API key in the Settings tab first (get one at " + p.signup() + ")."); return; }
        curClaude = p.claude(); thinking = true;
        JsonObject b = new JsonObject(); b.addProperty("model", Cfg.I.model());
        HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(p.url())).header("content-type", "application/json").timeout(Duration.ofSeconds(90));
        if (curClaude) {
            trim(hist);
            b.addProperty("max_tokens", 700); b.addProperty("system", SYS); b.add("tools", TOOLS);
            JsonObject tc = new JsonObject(); tc.addProperty("type", "auto"); tc.addProperty("disable_parallel_tool_use", true);
            b.add("tool_choice", tc); b.add("messages", hist);
            rb.header("x-api-key", Cfg.I.key()).header("anthropic-version", "2023-06-01");
        } else {
            trim(ohist);
            JsonArray msgs = new JsonArray(); JsonObject sys = new JsonObject();
            sys.addProperty("role", "system"); sys.addProperty("content", SYS); msgs.add(sys);
            for (JsonElement e : ohist) msgs.add(e);
            b.add("messages", msgs); b.add("tools", OTOOLS); b.addProperty("tool_choice", "auto");
            rb.header("Authorization", "Bearer " + Cfg.I.key());
        }
        HttpRequest rq = rb.POST(BodyPublishers.ofString(b.toString())).build();
        H.sendAsync(rq, BodyHandlers.ofString()).whenComplete((r, e) -> mc.execute(() -> {
            thinking = false;
            if (e != null) { log("! Network error: " + e.getMessage()); return; }
            try { handle(r.body(), r.statusCode()); } catch (Exception ex) { log("! " + ex); }
        }));
    }

    static void handle(String body, int status) {
        JsonElement root = JsonParser.parseString(body);
        if (root.isJsonArray() && !root.getAsJsonArray().isEmpty()) root = root.getAsJsonArray().get(0);
        JsonObject r = root.getAsJsonObject();
        if (r.has("error")) {
            JsonElement er = r.get("error");
            String msg = er.isJsonObject() && er.getAsJsonObject().has("message") ? er.getAsJsonObject().get("message").getAsString() : er.toString();
            log("! " + Providers.get(Cfg.I.provider).name() + ": " + msg + (status == 429 ? " (rate limited, wait a bit; free tiers have limits)" : ""));
            return;
        }
        if (curClaude) handleClaude(r); else handleOpenAI(r);
    }

    static void handleClaude(JsonObject r) {
        JsonArray content = r.getAsJsonArray("content");
        if (content == null || content.isEmpty()) return;
        JsonObject am = new JsonObject(); am.addProperty("role", "assistant"); am.add("content", content); hist.add(am);
        List<JsonObject> tools = new ArrayList<>();
        for (JsonElement el : content) {
            JsonObject blk = el.getAsJsonObject(); String type = blk.get("type").getAsString();
            if (type.equals("text") && !blk.get("text").getAsString().isBlank()) log("AI: " + blk.get("text").getAsString().trim());
            else if (type.equals("tool_use")) tools.add(blk);
        }
        if (tools.isEmpty()) return;
        pending = tools.size(); results = new JsonArray();
        for (JsonObject t : tools) exec(t.get("id").getAsString(), t.get("name").getAsString(), t.getAsJsonObject("input"));
    }

    static void handleOpenAI(JsonObject r) {
        JsonArray ch = r.getAsJsonArray("choices");
        if (ch == null || ch.isEmpty()) { log("! Empty reply from the AI."); return; }
        JsonObject msg = ch.get(0).getAsJsonObject().getAsJsonObject("message");
        String text = msg.has("content") && !msg.get("content").isJsonNull() ? msg.get("content").getAsString() : "";
        JsonArray tcs = msg.has("tool_calls") && !msg.get("tool_calls").isJsonNull() ? msg.getAsJsonArray("tool_calls") : new JsonArray();
        JsonObject am = new JsonObject(); am.addProperty("role", "assistant"); am.addProperty("content", text);
        if (!tcs.isEmpty()) am.add("tool_calls", tcs);
        ohist.add(am);
        if (!text.isBlank()) log("AI: " + text.trim());
        if (tcs.isEmpty()) return;
        pending = tcs.size(); results = new JsonArray();
        for (JsonElement e : tcs) {
            JsonObject tc = e.getAsJsonObject(), fn = tc.getAsJsonObject("function");
            JsonObject in = new JsonObject();
            try { String a = fn.get("arguments").getAsString(); if (!a.isBlank()) in = JsonParser.parseString(a).getAsJsonObject(); } catch (Exception ignored) {}
            exec(tc.has("id") ? tc.get("id").getAsString() : "call", fn.get("name").getAsString(), in);
        }
    }

    static String str(JsonObject o, String k) { return o.has(k) ? o.get(k).getAsString() : ""; }
    static int num(JsonObject o, String k, int d) { try { return o.has(k) ? o.get(k).getAsInt() : d; } catch (Exception e) { return d; } }

    static void exec(String id, String name, JsonObject in) {
        Tasks.Task t;
        try {
            switch (name) {
                case "gather" -> t = Actions.gather(str(in, "target"), num(in, "count", 16));
                case "kill" -> t = Actions.kill(str(in, "mob"), num(in, "count", 5));
                case "follow" -> t = new Tasks.Follow(str(in, "player"));
                case "goto" -> t = Tasks.go(num(in, "x", 0), num(in, "y", 64), num(in, "z", 0));
                case "travel" -> t = Tasks.travel(str(in, "direction"), num(in, "length", 16));
                case "collect_drops" -> t = new Tasks.Collect();
                case "stop" -> { Tasks.cancel(); done(id, "stopped"); return; }
                default -> throw new IllegalArgumentException("unknown tool");
            }
        } catch (Exception e) { done(id, "error: " + e.getMessage()); return; }
        t.onDone = res -> done(id, res);
        Tasks.enqueue(t);
    }

    static void done(String id, String result) {
        String content = result + " | " + state();
        JsonObject tr = new JsonObject();
        if (curClaude) { tr.addProperty("type", "tool_result"); tr.addProperty("tool_use_id", id); tr.addProperty("content", content); }
        else { tr.addProperty("role", "tool"); tr.addProperty("tool_call_id", id); tr.addProperty("content", content); }
        results.add(tr);
        if (--pending > 0) return;
        if (curClaude) { JsonObject m = new JsonObject(); m.addProperty("role", "user"); m.add("content", results); hist.add(m); }
        else for (JsonElement e : results) ohist.add(e);
        if (!aborted) call();
    }
}
