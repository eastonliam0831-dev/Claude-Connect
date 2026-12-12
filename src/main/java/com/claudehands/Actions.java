package com.claudehands;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;
import java.util.function.Predicate;

/** Builds 1000+ actions straight from the game registries: every block, every wood type, every ore, every mob, plus utilities. */
public class Actions {
    public record Act(String cat, String label, String arg) {}
    public static final List<Act> ALL = new ArrayList<>();
    public static final String[] CATS = {"ALL", "BLOCKS", "WOOD", "ORES", "MOBS", "UTILITY"};
    static final Map<String, Block> BLOCKS = new LinkedHashMap<>();
    static final Map<Block, String> ORE = new HashMap<>();
    static final Map<String, Set<Block>> WOOD = new TreeMap<>();
    static final Map<String, EntityType<?>> MOBS = new TreeMap<>();
    static final Map<String, Integer> ORE_Y = Map.of("diamond_ore", -58, "redstone_ore", -58, "lapis_ore", 0, "gold_ore", -16,
            "iron_ore", 15, "coal_ore", 45, "copper_ore", 45, "ancient_debris", 15);

    static String pretty(String s) { s = s.replace('_', ' '); return Character.toUpperCase(s.charAt(0)) + s.substring(1); }

    public static void init() {
        if (!ALL.isEmpty()) return;
        for (Block b : BuiltInRegistries.BLOCK) {
            String p = BuiltInRegistries.BLOCK.getKey(b).getPath();
            BlockState d = b.defaultBlockState();
            if (d.isAir() || d.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) < 0) continue;
            BLOCKS.put(p, b);
            if (p.endsWith("_ore") || p.equals("ancient_debris")) ORE.put(b, p.startsWith("deepslate_") ? p.substring(10) : p);
            String w = null;
            if (p.endsWith("_log") || p.endsWith("_wood")) w = p.replace("stripped_", "").replaceAll("_(log|wood)$", "");
            else if ((p.contains("crimson") || p.contains("warped")) && (p.endsWith("_stem") || p.endsWith("_hyphae")))
                w = p.replace("stripped_", "").replaceAll("_(stem|hyphae)$", "");
            if (w != null && !w.isEmpty()) WOOD.computeIfAbsent(w, k -> new HashSet<>()).add(b);
        }
        for (var e : BLOCKS.entrySet()) ALL.add(new Act("BLOCKS", pretty(e.getKey()), e.getKey()));
        for (String w : WOOD.keySet()) ALL.add(new Act("WOOD", pretty(w) + " wood (all logs)", "wood:" + w));
        for (String o : new TreeSet<>(ORE.values())) ALL.add(new Act("ORES", pretty(o) + " (+deepslate)", o));
        for (EntityType<?> t : BuiltInRegistries.ENTITY_TYPE) {
            if (t.getCategory() == MobCategory.MISC) continue;
            MOBS.put(BuiltInRegistries.ENTITY_TYPE.getKey(t).getPath(), t);
        }
        for (String k : MOBS.keySet()) ALL.add(new Act("MOBS", "Hunt " + k.replace('_', ' '), k));
        String[][] u = {{"Stop everything", "stop"}, {"Collect nearby drops", "collect"}, {"Follow nearest player", "follow"},
                {"Go north (amount = blocks)", "go:north"}, {"Go south", "go:south"}, {"Go east", "go:east"}, {"Go west", "go:west"},
                {"Walk forward", "go:forward"}, {"Walk backward", "go:back"},
                {"Dig staircase down", "go:down"}, {"Dig staircase up", "go:up"}};
        for (String[] a : u) ALL.add(new Act("UTILITY", a[0], a[1]));
    }

    /** UI entry. Returns null for "stop". n <= 0 means until stopped. */
    public static Tasks.Task make(Act a, int n) {
        return switch (a.cat()) {
            case "BLOCKS", "ORES" -> gather(a.arg(), n);
            case "WOOD" -> gather(a.arg().substring(5), n);
            case "MOBS" -> kill(a.arg(), n);
            default -> util(a.arg(), n);
        };
    }

    static Tasks.Task util(String arg, int n) {
        if (arg.equals("stop")) return null;
        if (arg.equals("collect")) return new Tasks.Collect();
        if (arg.equals("follow")) return new Tasks.Follow(null);
        if (arg.startsWith("go:")) return Tasks.travel(arg.substring(3), n <= 0 ? 16 : n);
        throw new IllegalArgumentException("unknown action");
    }

    /** name can be a block id, an ore, or a wood type ("oak"). Used by the UI and by Claude's tools. */
    public static Tasks.Task gather(String name, int n) {
        String k = name.toLowerCase().trim().replace("minecraft:", "").replace(' ', '_');
        if (!BLOCKS.containsKey(k) && BLOCKS.containsKey(k + "_ore")) k = k + "_ore";
        Block b = BLOCKS.get(k);
        if (b != null) {
            String ok = ORE.get(b);
            if (ok != null) return new Tasks.Gather(ok, s -> ok.equals(ORE.get(s.getBlock())), n, ORE_Y.get(ok));
            return new Tasks.Gather(k, s -> s.getBlock() == b, n, null);
        }
        String w = k.replaceAll("_(log|logs|wood|planks|stem|hyphae)$", "");
        Set<Block> set = WOOD.get(w);
        if (set != null) return new Tasks.Gather(w + " wood", s -> set.contains(s.getBlock()), n, null);
        String best = null;
        for (String key : BLOCKS.keySet()) if (key.contains(k) && (best == null || key.length() < best.length())) best = key;
        if (best == null) throw new IllegalArgumentException("unknown block '" + name + "'");
        return gather(best, n);
    }

    public static Tasks.Task kill(String mob, int n) {
        String k = mob.toLowerCase().trim().replace("minecraft:", "").replace(' ', '_');
        EntityType<?> t = MOBS.get(k);
        if (t == null) for (var e : MOBS.entrySet()) if (e.getKey().contains(k)) { t = e.getValue(); k = e.getKey(); break; }
        if (t == null) throw new IllegalArgumentException("unknown mob '" + mob + "'");
        return new Tasks.Kill(k, t, n);
    }
}
