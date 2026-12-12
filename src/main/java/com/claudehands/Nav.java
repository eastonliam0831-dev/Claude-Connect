package com.claudehands;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import java.util.function.Predicate;

/** Dig-through A* pathfinding + the tiny "hands" layer (look, mine, walk). Kept deliberately small. */
public class Nav {
    static final Minecraft mc = Minecraft.getInstance();
    static final float INF = 1e9f;
    static final Set<Block> BAD = Set.of(Blocks.FIRE, Blocks.SOUL_FIRE, Blocks.MAGMA_BLOCK, Blocks.CACTUS,
            Blocks.SWEET_BERRY_BUSH, Blocks.CAMPFIRE, Blocks.SOUL_CAMPFIRE, Blocks.LAVA, Blocks.WITHER_ROSE,
            Blocks.POWDER_SNOW, Blocks.COBWEB);
    static final Direction[] H = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};

    // ---------- world queries ----------
    static BlockState st(BlockPos p) { return mc.level.getBlockState(p); }

    static boolean passable(BlockPos p) {
        BlockState s = st(p);
        return s.getCollisionShape(mc.level, p).isEmpty() && s.getFluidState().isEmpty() && !BAD.contains(s.getBlock());
    }
    static boolean solid(BlockPos p) {
        BlockState s = st(p);
        return !s.getCollisionShape(mc.level, p).isEmpty() && s.getFluidState().isEmpty() && !BAD.contains(s.getBlock());
    }
    /** cost to clear a tile: 0 if free, 3+hardness if we can safely mine it, INF if not allowed. */
    static float tile(BlockPos p) {
        if (passable(p)) return 0;
        BlockState s = st(p);
        if (!s.getFluidState().isEmpty() || s.hasBlockEntity()) return INF;
        float h = s.getDestroySpeed(mc.level, p);
        if (h < 0) return INF;
        for (Direction d : Direction.values()) if (!mc.level.getFluidState(p.relative(d)).isEmpty()) return INF; // never open a wall to water/lava
        return 3 + h;
    }

    // ---------- A* ----------
    static final class N { long k; N par; float g, f; BlockPos p; }
    interface Out { void add(BlockPos p, float cost); }

    static float h(BlockPos p, Vec3 t) {
        return (float) (Math.abs(p.getX() + .5 - t.x) + Math.abs(p.getY() + .5 - t.y) + Math.abs(p.getZ() + .5 - t.z));
    }

    static void neighbors(BlockPos c, Out out) {
        for (Direction d : H) for (int dy = 1; dy >= -1; dy--) {
            BlockPos n = c.relative(d).above(dy);
            float cost = 1 + tile(n) + tile(n.above());
            if (dy == 1) cost += tile(c.above(2));
            if (cost >= INF) continue;
            if (solid(n.below())) out.add(n, cost + (dy == 1 ? 0.5f : 0));
            else if (dy == 0) { // walk off an edge: allow drops of up to 3
                for (int k = 1; k <= 3; k++) {
                    BlockPos L = n.below(k);
                    if (!passable(L)) break;
                    if (solid(L.below())) { out.add(L, cost + k); break; }
                }
            }
        }
    }

    public static List<BlockPos> path(BlockPos start, Predicate<BlockPos> goal, Vec3 hint, int max) {
        PriorityQueue<N> open = new PriorityQueue<>(Comparator.comparingDouble(n -> n.f));
        HashMap<Long, N> seen = new HashMap<>();
        N s = mk(start, null, 0, hint);
        open.add(s); seen.put(s.k, s);
        N best = s; int it = 0;
        while (!open.isEmpty() && it++ < max) {
            N c = open.poll();
            if (c.g > seen.get(c.k).g) continue;
            if (goal.test(c.p)) return build(c);
            if (h(c.p, hint) < h(best.p, hint)) best = c;
            neighbors(c.p, (np, cost) -> {
                long k = np.asLong(); float g = c.g + cost; N o = seen.get(k);
                if (o == null || g < o.g) { N nn = mk(np, c, g, hint); seen.put(k, nn); open.add(nn); }
            });
        }
        return build(best);
    }
    static N mk(BlockPos p, N par, float g, Vec3 hint) {
        N n = new N(); n.p = p; n.k = p.asLong(); n.par = par; n.g = g; n.f = g + 1.5f * h(p, hint); return n;
    }
    static List<BlockPos> build(N n) {
        ArrayList<BlockPos> l = new ArrayList<>();
        while (n != null && n.par != null) { l.add(n.p); n = n.par; }
        Collections.reverse(l); return l;
    }

    // ---------- goals ----------
    /** standing spot from which the target block is inside reach (eye distance) */
    public static Predicate<BlockPos> near(BlockPos t, double r) {
        Vec3 c = Vec3.atCenterOf(t);
        return p -> new Vec3(p.getX() + .5, p.getY() + 1.62, p.getZ() + .5).distanceToSqr(c) <= r * r;
    }
    /** standing within r blocks of a spot */
    public static Predicate<BlockPos> at(BlockPos t, double r) { return p -> p.distSqr(t) <= r * r; }

    // ---------- hands ----------
    public static void release() {
        var o = mc.options;
        o.keyUp.setDown(false); o.keyJump.setDown(false); o.keySprint.setDown(false);
        o.keyUse.setDown(false); o.keyAttack.setDown(false);
    }
    public static void lookAt(Vec3 t) {
        var pl = mc.player; Vec3 e = pl.getEyePosition();
        double dx = t.x - e.x, dy = t.y - e.y, dz = t.z - e.z, hh = Math.sqrt(dx * dx + dz * dz);
        pl.setYRot((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90));
        pl.setXRot((float) -Math.toDegrees(Math.atan2(dy, hh)));
    }
    public static void face(double x, double z) {
        var pl = mc.player;
        pl.setYRot((float) (Math.toDegrees(Math.atan2(z - pl.getZ(), x - pl.getX())) - 90));
        pl.setXRot(0);
    }
    public static boolean hasTool(BlockState s) {
        if (!s.requiresCorrectToolForDrops()) return true;
        Inventory inv = mc.player.getInventory();
        for (int i = 0; i < 9; i++) if (inv.getItem(i).isCorrectToolForDrops(s)) return true;
        return false;
    }
    static void pickTool(BlockState s) {
        Inventory inv = mc.player.getInventory(); int best = -1; float bs = 1f;
        for (int i = 0; i < 9; i++) { ItemStack it = inv.getItem(i); float sp = it.getDestroySpeed(s); if (sp > bs) { bs = sp; best = i; } }
        if (best >= 0) inv.setSelectedSlot(best);
    }
    /** keep mining one block (call every tick) */
    public static void mine(BlockPos p) {
        var pl = mc.player; BlockState s = st(p);
        Vec3 c = Vec3.atCenterOf(p); lookAt(c); pickTool(s);
        Vec3 e = pl.getEyePosition();
        Direction d = Direction.getApproximateNearest(e.x - c.x, e.y - c.y, e.z - c.z);
        mc.gameMode.continueDestroyBlock(p, d);
        pl.swing(InteractionHand.MAIN_HAND);
    }

    /** follows a path: mines whatever blocks the next step, walks, jumps, detects being stuck */
    public static class Walker {
        public List<BlockPos> p = List.of(); int i, still; BlockPos last; public boolean lost;
        public boolean done() { return i >= p.size(); }
        public void set(List<BlockPos> l) { p = l; i = 0; still = 0; lost = false; last = null; }
        public void tick() {
            var pl = mc.player; BlockPos me = pl.blockPosition();
            while (i < p.size() && me.equals(p.get(i))) i++;
            if (i >= p.size()) { release(); return; }
            BlockPos nx = p.get(i);
            if (nx.distSqr(me) > 20) { lost = true; release(); return; }
            ArrayList<BlockPos> block = new ArrayList<>(List.of(nx, nx.above()));
            if (nx.getY() > me.getY()) block.add(me.above(2));
            for (BlockPos b : block) if (!passable(b)) {
                if (tile(b) >= INF) { lost = true; release(); return; }
                release(); mine(b); still = 0; return;
            }
            face(nx.getX() + .5, nx.getZ() + .5);
            var o = mc.options;
            o.keyUp.setDown(true);
            o.keySprint.setDown(nx.getY() == me.getY());
            o.keyJump.setDown((nx.getY() > me.getY() || pl.horizontalCollision) && pl.onGround());
            if (me.equals(last)) { if (++still > 60) lost = true; } else { still = 0; last = me; }
        }
    }
}
