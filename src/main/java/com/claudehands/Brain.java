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
 * The agent loop: you talk -> Claude picks a tool -> the mod runs it locally -> the result (+ your inventory)
 * goes back to Claude -> it decides the next step, until the goal is done. Buttons never touch this class (free).
 */
public class Brain {
    static final Minecraft mc = Minecraft.getInstance();
    static final HttpClient H = HttpClient.newHttpClient();
    public static final List<String> LOG = new ArrayList<>();
    static final JsonArray hist = new JsonArray();
    public static boolean aborted, thinking; static int pending; static JsonArray results = new JsonArray();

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
        if (thinking) { log("! Claude is still thinking, one sec."); return; }
        if (pending > 0) Tasks.stopAll("new message");
        aborted = false;
        log("You: " + text);
        JsonObject m = new JsonObject(); m.addProperty("role", "user"); m.addProperty("content", text + "\n[STATE] " + state());
        hist.add(m); call();
    }

    static void trim() {
        while (hist.size() > 30) hist.remove(0);
        while (hist.size() > 0) {
            JsonObject f = hist.get(0).getAsJsonObject();
            if (f.get("role").getAsString().equals("user") && f.get("content").isJsonPrimitive()) break;
            hist.remove(0);
        }
    }

    static void call() {
        if (Cfg.I.apiKey.isBlank()) { log("! Add your Anthropic API key in the Settings tab first."); return; }
        thinking = true; trim();
        JsonObject b = new JsonObject();
        b.addProperty("model", Cfg.I.model); b.addProperty("max_tokens", 700); b.addProperty("system", SYS);
        b.add("tools", TOOLS);
        JsonObject tc = new JsonObject(); tc.addProperty("type", "auto"); tc.addProperty("disable_parallel_tool_use", true);
        b.add("tool_choice", tc); b.add("messages", hist);
        HttpRequest rq = HttpRequest.newBuilder(URI.create("https://api.anthropic.com/v1/messages"))
                .header("x-api-key", Cfg.I.apiKey).header("anthropic-version", "2023-06-01").header("content-type", "application/json")
                .timeout(Duration.ofSeconds(60)).POST(BodyPublishers.ofString(b.toString())).build();
        H.sendAsync(rq, BodyHandlers.ofString()).whenComplete((r, e) -> mc.execute(() -> {
            thinking = false;
            if (e != null) { log("! Network error: " + e.getMessage()); return; }
            try { handle(r.body()); } catch (Exception ex) { log("! " + ex); }
        }));
    }

    static void handle(String body) {
        JsonObject r = JsonParser.parseString(body).getAsJsonObject();
        if (r.has("error")) { log("! API: " + r.getAsJsonObject("error").get("message").getAsString()); return; }
        JsonArray content = r.getAsJsonArray("content");
        if (content == null || content.isEmpty()) return;
        JsonObject am = new JsonObject(); am.addProperty("role", "assistant"); am.add("content", content); hist.add(am);
        List<JsonObject> tools = new ArrayList<>();
        for (JsonElement el : content) {
            JsonObject blk = el.getAsJsonObject(); String type = blk.get("type").getAsString();
            if (type.equals("text") && !blk.get("text").getAsString().isBlank()) log("Claude: " + blk.get("text").getAsString().trim());
            else if (type.equals("tool_use")) tools.add(blk);
        }
        if (tools.isEmpty()) return;
        pending = tools.size(); results = new JsonArray();
        for (JsonObject t : tools) exec(t.get("id").getAsString(), t.get("name").getAsString(), t.getAsJsonObject("input"));
    }

    static String str(JsonObject o, String k) { return o.has(k) ? o.get(k).getAsString() : ""; }
    static int num(JsonObject o, String k, int d) { return o.has(k) ? o.get(k).getAsInt() : d; }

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
        JsonObject tr = new JsonObject(); tr.addProperty("type", "tool_result"); tr.addProperty("tool_use_id", id);
        tr.addProperty("content", result + " | " + state()); results.add(tr);
        if (--pending > 0) return;
        JsonObject m = new JsonObject(); m.addProperty("role", "user"); m.add("content", results); hist.add(m);
        if (!aborted) call();
    }
}
