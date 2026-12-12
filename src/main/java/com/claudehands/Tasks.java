package com.claudehands;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;

public class Tasks {
    static final Minecraft mc = Minecraft.getInstance();
    static final ArrayDeque<Task> queue = new ArrayDeque<>();
    static Task cur; static int eating, tickN;
    static final Set<String> BAD_FOOD = Set.of("rotten_flesh", "spider_eye", "poisonous_potato", "pufferfish",
            "suspicious_stew", "chorus_fruit", "golden_apple", "enchanted_golden_apple");

    public static abstract class Task {
        public String name = "task"; public String result = "done"; public Consumer<String> onDone = s -> {};
        abstract boolean tick();
    }

    // ---------- manager ----------
    public static String status() { return cur == null ? "Idle" : cur.name + (queue.isEmpty() ? "" : " (+" + queue.size() + " queued)"); }
    public static boolean busy() { return cur != null || !queue.isEmpty(); }
    public static void enqueue(Task t) { queue.add(t); }
    public static void run(Task t) { if (busy()) stopAll("replaced"); queue.add(t); }
    public static void cancel() { cur = null; queue.clear(); Nav.release(); }

    public static void stopAll(String why) {
        Brain.aborted = true;
        List<Task> l = new ArrayList<>(); if (cur != null) l.add(cur); l.addAll(queue);
        cur = null; queue.clear(); Nav.release(); eating = 0;
        if (!l.isEmpty()) Brain.log("# Stopped (" + why + ")");
        for (Task t : l) { t.result = "stopped: " + why; t.onDone.accept(t.result); }
    }

    public static void tick() {
        var pl = mc.player;
        if (pl == null || mc.level == null) { if (busy()) stopAll("disconnected"); return; }
        if (!busy()) return;
        if (pl.getHealth() <= Cfg.I.panicHealth) { stopAll("low health (" + (int) pl.getHealth() + " HP)"); return; }
        if (eat(pl)) return;
        if (cur == null) { cur = queue.poll(); Brain.log("> " + cur.name); }
        boolean fin;
        try { fin = cur.tick(); } catch (Exception e) { cur.result = "error: " + e; fin = true; }
        if (fin) { Task t = cur; cur = null; Nav.release(); Brain.log("# " + t.name + ": " + t.result); t.onDone.accept(t.result); }
    }

    static boolean eat(Player pl) {
        if (!Cfg.I.autoEat) return false;
        if (eating > 0) {
            Nav.release(); eating--;
            mc.options.keyUse.setDown(eating > 0);
            return true;
        }
        if (pl.getFoodData().getFoodLevel() > 14) return false;
        var inv = pl.getInventory();
        for (int i = 0; i < 9; i++) {
            var s = inv.getItem(i);
            if (s.has(DataComponents.FOOD) && !BAD_FOOD.contains(BuiltInRegistries.ITEM.getKey(s.getItem()).getPath())) {
                inv.setSelectedSlot(i); mc.gameMode.useItem(pl, InteractionHand.MAIN_HAND); eating = 38; return true;
            }
        }
        return false;
    }

    static ItemEntity nearestDrop(double r) {
        var pl = mc.player; ItemEntity best = null; double bd = 1e18;
        for (ItemEntity e : mc.level.getEntitiesOfClass(ItemEntity.class, pl.getBoundingBox().inflate(r))) {
            double d = pl.distanceToSqr(e); if (d < bd) { bd = d; best = e; }
        }
        return best;
    }

    // ---------- tasks ----------
    /** Time-sliced nearest-block search over loaded chunks (radius 0 = every loaded chunk). */
    static final class Scan {
        static List<int[]> OFFS;
        final int pcx, pcz, px, py, pz, rc, yMin, yMax; int i; BlockPos best; double bd = 1e18;
        Scan(int radius) {
            BlockPos p = mc.player.blockPosition(); px = p.getX(); py = p.getY(); pz = p.getZ(); pcx = px >> 4; pcz = pz >> 4;
            rc = radius <= 0 ? 96 : Math.min(96, (radius + 15) / 16);
            int vy = radius <= 0 ? 400 : Math.max(16, radius);
            yMin = Math.max(-64, py - vy); yMax = Math.min(320, py + vy);
            if (OFFS == null) {
                ArrayList<int[]> l = new ArrayList<>();
                for (int dx = -96; dx <= 96; dx++) for (int dz = -96; dz <= 96; dz++) l.add(new int[]{dx, dz});
                l.sort(Comparator.comparingInt(o -> o[0] * o[0] + o[1] * o[1]));
                OFFS = l;
            }
        }
        boolean step(Predicate<BlockState> m, Set<Long> bad) {
            int budget = 4;
            while (i < OFFS.size() && budget > 0) {
                int[] o = OFFS.get(i); int d2 = o[0] * o[0] + o[1] * o[1];
                if (d2 > rc * rc) { i = OFFS.size(); break; }
                if (best != null) { double lb = Math.max(0, Math.sqrt(d2) - 1.5) * 16; if (lb * lb > bd) { i = OFFS.size(); break; } }
                i++;
                int cx = pcx + o[0], cz = pcz + o[1];
                if (!mc.level.hasChunk(cx, cz)) continue;
                budget--;
                BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
                for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = yMin; y <= yMax; y++) {
                    mp.set((cx << 4) + x, y, (cz << 4) + z);
                    if (!m.test(mc.level.getBlockState(mp)) || bad.contains(mp.asLong())) continue;
                    double ddx = mp.getX() - px, ddz = mp.getZ() - pz, ddy = y - py, d = ddx * ddx + ddz * ddz + ddy * ddy * 2;
                    if (d < bd) { bd = d; best = mp.immutable(); }
                }
            }
            return i >= OFFS.size();
        }
    }

    /** Find + mine blocks matching a predicate. Walks, digs through obstacles, collects drops, explores when nothing is near. */
    public static class Gather extends Task {
        final Predicate<BlockState> m; final int need; final String label; final Integer oreY;
        int got, scanCd, legs, collect, tgtTicks, replans; boolean mining, init; double bearing;
        Scan scan; BlockPos tgt; final Nav.Walker w = new Nav.Walker(), cw = new Nav.Walker(); final Set<Long> bad = new HashSet<>();

        public Gather(String label, Predicate<BlockState> m, int need, Integer oreY) {
            this.label = label; this.m = m; this.need = need <= 0 ? -1 : need; this.oreY = oreY;
            name = "Mine " + (this.need < 0 ? "until stopped: " : this.need + " x ") + label;
        }

        BlockPos find() {
            BlockPos c = mc.player.blockPosition(), best = null; double bd = 1e18;
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            for (int dx = -24; dx <= 24; dx++) for (int dz = -24; dz <= 24; dz++) for (int dy = -16; dy <= 16; dy++) {
                mp.set(c.getX() + dx, c.getY() + dy, c.getZ() + dz);
                if (!m.test(mc.level.getBlockState(mp)) || bad.contains(mp.asLong())) continue;
                double d = dx * dx + dz * dz + dy * dy * 2.0;
                if (d < bd) { bd = d; best = mp.immutable(); }
            }
            return best;
        }

        void explore() {
            var pl = mc.player;
            if (!init) { bearing = Math.toRadians(pl.getYRot() + 90); init = true; }
            legs++;
            if (legs % 3 == 0) bearing += Math.PI / 2 * (legs % 2 == 0 ? 1 : -1) + 0.4;
            final int gx = (int) (pl.getX() + Math.cos(bearing) * 24), gz = (int) (pl.getZ() + Math.sin(bearing) * 24);
            int py = pl.blockPosition().getY();
            final boolean deep = oreY != null && Math.abs(py - oreY) > 2;
            final int gy = deep ? oreY : py;
            Predicate<BlockPos> goal = p -> Math.abs(p.getX() - gx) <= 2 && Math.abs(p.getZ() - gz) <= 2 && (!deep || Math.abs(p.getY() - gy) <= 1);
            w.set(Nav.path(pl.blockPosition(), goal, new Vec3(gx, gy, gz), 3000));
            if (w.p.isEmpty()) bearing += Math.PI / 2;
        }

        boolean tick() {
            if (need >= 0 && got >= need) { result = "mined " + got + " " + label; return true; }
            var pl = mc.player;
            if (collect > 0) {
                collect--; ItemEntity it = nearestDrop(8);
                if (it == null) collect = 0;
                else {
                    if (cw.done() || cw.lost) cw.set(Nav.path(pl.blockPosition(), Nav.at(it.blockPosition(), 1), it.position(), 600));
                    cw.tick(); return false;
                }
            }
            if (tgt != null && !m.test(Nav.st(tgt))) {
                if (mining) got++;
                mining = false; tgt = null; collect = 30; tgtTicks = 0; replans = 0; cw.set(List.of()); return false;
            }
            if (tgt == null) {
                if (scan == null && scanCd-- <= 0) scan = new Scan(Cfg.I.searchRadius);
                if (scan != null) {
                    Nav.release();
                    if (scan.step(m, bad)) { tgt = scan.best; scan = null; scanCd = 60; w.set(List.of()); }
                    if (tgt == null) return false;
                } else {
                    if (legs > 30) { result = "couldn't find " + label + " nearby (mined " + got + ")"; return true; }
                    if (w.done() || w.lost) explore();
                    w.tick(); return false;
                }
            }
            BlockState ts = Nav.st(tgt);
            if (!Nav.hasTool(ts)) { result = "need a better tool in the hotbar for " + label + " (mined " + got + ")"; return true; }
            Vec3 c = Vec3.atCenterOf(tgt);
            if (pl.getEyePosition().distanceToSqr(c) <= 4.2 * 4.2) {
                Nav.release(); mining = true; Nav.mine(tgt);
                if (++tgtTicks > 600) { bad.add(tgt.asLong()); tgt = null; mining = false; tgtTicks = 0; }
            } else {
                if (w.done() || w.lost) {
                    if (++replans > 150) { bad.add(tgt.asLong()); tgt = null; replans = 0; return false; }
                    List<BlockPos> path = Nav.path(pl.blockPosition(), Nav.near(tgt, 4.0), c, 2500);
                    if (path.isEmpty()) { bad.add(tgt.asLong()); tgt = null; return false; }
                    w.set(path);
                }
                w.tick();
            }
            return false;
        }
    }

    public static class Kill extends Task {
        final EntityType<?> type; final int need; int got, cd, idle; LivingEntity tgt; final Nav.Walker w = new Nav.Walker();
        public Kill(String label, EntityType<?> type, int need) {
            this.type = type; this.need = need <= 0 ? -1 : need;
            name = "Hunt " + (this.need < 0 ? "until stopped: " : this.need + " x ") + label;
        }
        boolean tick() {
            if (need >= 0 && got >= need) { result = "killed " + got; return true; }
            var pl = mc.player;
            if (tgt != null && !tgt.isAlive()) { got++; tgt = null; }
            if (tgt == null) {
                double rr = Cfg.I.searchRadius <= 0 ? 160 : Math.min(Cfg.I.searchRadius, 400); double bd = rr * rr;
                for (Entity e : mc.level.entitiesForRendering()) {
                    if (e.getType() != type || !(e instanceof LivingEntity le) || !le.isAlive() || e == pl) continue;
                    double d = pl.distanceToSqr(e); if (d < bd) { bd = d; tgt = le; }
                }
                if (tgt == null) { Nav.release(); if (++idle > 100) { result = "no more found nearby (killed " + got + ")"; return true; } return false; }
                idle = 0;
            }
            if (pl.distanceTo(tgt) <= 3.0f) {
                Nav.release(); Nav.lookAt(tgt.getEyePosition());
                weapon();
                if (pl.getAttackStrengthScale(0f) >= 0.95f) { mc.gameMode.attack(pl, tgt); }
            } else {
                if (w.done() || w.lost || ++cd % 10 == 0) w.set(Nav.path(pl.blockPosition(), Nav.at(tgt.blockPosition(), 2), tgt.position(), 800));
                w.tick();
            }
            return false;
        }
        static void weapon() {
            var inv = mc.player.getInventory(); int sw = -1, ax = -1;
            for (int i = 0; i < 9; i++) {
                String p = BuiltInRegistries.ITEM.getKey(inv.getItem(i).getItem()).getPath();
                if (p.endsWith("sword") && sw < 0) sw = i; else if (p.endsWith("_axe") && ax < 0) ax = i;
            }
            int s = sw >= 0 ? sw : ax; if (s >= 0) inv.setSelectedSlot(s);
        }
    }

    public static class Follow extends Task {
        final String who; final Nav.Walker w = new Nav.Walker(); int t;
        public Follow(String who) { this.who = who == null || who.isBlank() ? null : who; name = "Follow " + (this.who == null ? "nearest player" : this.who); }
        boolean tick() {
            var pl = mc.player; Player tg = null; double bd = 1e18;
            for (Player p : mc.level.players()) {
                if (p == pl || (who != null && !p.getName().getString().equalsIgnoreCase(who))) continue;
                double d = pl.distanceToSqr(p); if (d < bd) { bd = d; tg = p; }
            }
            if (tg == null) { result = "player not found"; return true; }
            if (bd <= 9) { Nav.release(); Nav.face(tg.getX(), tg.getZ()); return false; }
            if (w.done() || w.lost || t++ % 20 == 0) w.set(Nav.path(pl.blockPosition(), Nav.at(tg.blockPosition(), 2), tg.position(), 1200));
            w.tick(); return false;
        }
    }

    public static class Collect extends Task {
        final Nav.Walker w = new Nav.Walker(); int n;
        public Collect() { name = "Collect nearby drops"; }
        boolean tick() {
            ItemEntity it = nearestDrop(24);
            if (it == null || ++n > 600) { result = "collected nearby drops"; return true; }
            if (w.done() || w.lost) w.set(Nav.path(mc.player.blockPosition(), Nav.at(it.blockPosition(), 1), it.position(), 800));
            w.tick(); return false;
        }
    }

    public static class GoTo extends Task {
        final Predicate<BlockPos> goal; final Vec3 hint; final Nav.Walker w = new Nav.Walker(); int tries;
        public GoTo(String name, Predicate<BlockPos> goal, Vec3 hint) { this.name = name; this.goal = goal; this.hint = hint; }
        boolean tick() {
            BlockPos me = mc.player.blockPosition();
            if (goal.test(me)) { result = "arrived"; return true; }
            if (w.done() || w.lost) {
                if (++tries > 30) { result = "couldn't reach it (blocked)"; return true; }
                List<BlockPos> p = Nav.path(me, goal, hint, 3000);
                if (p.isEmpty()) { result = "no route"; return true; }
                w.set(p);
            }
            w.tick(); return false;
        }
    }

    // ---------- builders ----------
    public static Task go(int x, int y, int z) {
        BlockPos t = new BlockPos(x, y, z);
        return new GoTo("Go to " + x + " " + y + " " + z, p -> p.distSqr(t) <= 2, Vec3.atCenterOf(t));
    }
    /** travel/dig len blocks: north/south/east/west/forward/back/up/down */
    public static Task travel(String dir, int len) {
        var pl = mc.player; BlockPos s = pl.blockPosition(); len = Math.max(1, Math.min(len, 200));
        Direction f = pl.getDirection();
        Direction d = switch (dir) {
            case "north" -> Direction.NORTH; case "south" -> Direction.SOUTH; case "east" -> Direction.EAST;
            case "west" -> Direction.WEST; case "back" -> f.getOpposite(); default -> f;
        };
        if (dir.equals("up") || dir.equals("down")) {
            final int ty = s.getY() + (dir.equals("up") ? len : -len);
            BlockPos far = s.relative(f, len).atY(ty);
            boolean up = dir.equals("up");
            return new GoTo("Dig " + dir + " " + len, p -> up ? p.getY() >= ty : p.getY() <= ty, Vec3.atCenterOf(far));
        }
        final BlockPos dest = s.relative(d, len);
        return new GoTo("Go " + dir + " " + len, p -> p.getX() == dest.getX() && p.getZ() == dest.getZ(), Vec3.atCenterOf(dest));
    }
}
