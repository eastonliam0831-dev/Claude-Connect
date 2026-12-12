package com.claudehands;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

public class Cfg {
    public String provider = "gemini";
    public Map<String, String> keys = new HashMap<>();
    public Map<String, String> models = new HashMap<>();
    public int searchRadius = 0;     // blocks to search for targets; 0 = infinite (every loaded chunk)
    public int panicHealth = 6;      // stop everything at or below this many HP (20 = 10 hearts)
    public boolean autoEat = true;
    public String apiKey = "";       // old single-key field, migrated to keys.claude

    public static Cfg I = new Cfg();
    static final Path P = FabricLoader.getInstance().getConfigDir().resolve("claudehands.json");

    public String key() { String k = keys.get(provider); return k == null ? "" : k; }
    public String model() { String m = models.get(provider); return m == null || m.isBlank() ? Providers.get(provider).model() : m; }

    public static void load() {
        try {
            if (Files.exists(P)) { Cfg c = new Gson().fromJson(Files.readString(P), Cfg.class); if (c != null) I = c; }
        } catch (Exception ignored) {}
        if (I.keys == null) I.keys = new HashMap<>();
        if (I.models == null) I.models = new HashMap<>();
        if (I.provider == null) I.provider = "gemini";
        if (I.apiKey != null && !I.apiKey.isBlank()) { I.keys.putIfAbsent("claude", I.apiKey); I.provider = "claude"; I.apiKey = ""; }
    }
    public static void save() {
        try { Files.writeString(P, new GsonBuilder().setPrettyPrinting().create().toJson(I)); } catch (Exception ignored) {}
    }
}
