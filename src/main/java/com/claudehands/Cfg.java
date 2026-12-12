package com.claudehands;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import java.nio.file.Files;
import java.nio.file.Path;

public class Cfg {
    public String apiKey = "";
    public String model = "claude-haiku-5-5";
    public int panicHealth = 6;      // stop everything at or below this many HP (20 = 10 hearts)
    public boolean autoEat = true;

    public static Cfg I = new Cfg();
    static final Path P = FabricLoader.getInstance().getConfigDir().resolve("claudehands.json");

    public static void load() {
        try {
            if (Files.exists(P)) { Cfg c = new Gson().fromJson(Files.readString(P), Cfg.class); if (c != null) I = c; }
        } catch (Exception ignored) {}
    }
    public static void save() {
        try { Files.writeString(P, new GsonBuilder().setPrettyPrinting().create().toJson(I)); } catch (Exception ignored) {}
    }
}
