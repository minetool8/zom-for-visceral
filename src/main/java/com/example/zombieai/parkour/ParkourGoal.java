package com.example.zombieai.parkour;

import com.example.zombieai.ai.PerceptionGoal;
import com.example.zombieai.ai.ZombieScale;
import com.example.zombieai.config.ZombieAIConfig;
import com.example.zombieai.net.ParkourPacket;
import com.example.zombieai.net.ZombieNet;

import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class ParkourGoal extends Goal {
    public static final String NO_GRAVITY = "zombieai_parkour_nograv";

    private static final int CLING_TICKS = 14, CLIMB_TICKS = 11, VAULT_TICKS = 11;

    private final Mob mob;
    private final PerceptionGoal perception;
    private float startHealth;
    private Action action = Action.NONE;
    private Action planned = Action.NONE;
    private Direction dir = Direction.NORTH;
    private Vec3 from = Vec3.ZERO, to = Vec3.ZERO, ledge = Vec3.ZERO;
    private double arc;
    private int t, duration, cooldown, attackCooldown, stuck;

    public ParkourGoal(Mob mob, PerceptionGoal perception) {
        this.mob = mob;
        this.perception = perception;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
    }

    @Override
    public boolean requiresUpdateEveryTick() { return true; }

    /** True while a parkour move is running: the other movement helpers must keep their hands off. */
    public static boolean busy(Mob mob) { return Anim.get(mob) != null; }

    /** Who or what the zombie is hunting: the player it sees, else the sound it is tracking. */
    private Vec3 goalPoint() {
        LivingEntity target = mob.getTarget();
        if (target != null) return target.position();
        return perception.hasInvestigation() ? perception.investigatePos() : null;
    }

    @Override
    public boolean canUse() {
        if (cooldown > 0) { cooldown--; return false; }
        if (!ZombieAIConfig.PARKOUR_ENABLED.get() || !able() || !mob.onGround()) return false;
        if (perception.isScreaming() || perception.isBreaking() || perception.isFrozen()) return false;
        Vec3 goal = goalPoint();
        if (goal == null) return false;
        planned = plan(goal);
        return planned != Action.NONE;
    }

    private boolean able() {
        return mob.isAlive() && !mob.isBaby() && !mob.isInWater() && !mob.isPassenger() && !mob.isNoAi()
                && mob.getPersistentData().getInt("visceral_legs_ruined") == 0 // Visceral broken legs
                && !HitReactions.crawling(mob) && !HitReactions.staggering(mob);
    }

    @Override
    public void start() {
        mob.getNavigation().stop();
        stuck = 0;
        startHealth = mob.getHealth();
        switch (planned) {
            case CAT_LEAP, CLING -> begin(Action.CAT_LEAP, duration);
            case VAULT -> begin(Action.VAULT, VAULT_TICKS);
            case SLIDE -> begin(Action.SLIDE, 18);
            case PRONE -> begin(Action.PRONE, 0);
            default -> { }
        }
    }

    @Override
    public boolean canContinueToUse() {
        if (action == Action.NONE || !able() || perception.isScreaming()) return false;
        // only a hit that really hurts (the head) knocks a zombie off a climb or leap
        return action.low() || mob.getHealth() >= startHealth;
    }

    @Override
    public void stop() {
        setGravity(true);
        action = Action.NONE;
        planned = Action.NONE;
        Anim now = Anim.get(mob);
        if (now != null && !now.action().reaction()) {   // never wipe a stagger or crawl caused by a hit
            Anim.set(mob, Action.NONE, 0, 0, false);
            broadcast();
        }
        cooldown = 15;
    }

    private void begin(Action next, int ticks) {
        action = next;
        t = 0;
        duration = ticks;
        from = mob.position();
        setGravity(next.low());
        Anim.set(mob, next, dir.toYRot(), ticks, mob.getRandom().nextBoolean());
        broadcast();
    }

    private void setGravity(boolean on) {
        mob.setNoGravity(!on);
        if (on) mob.getPersistentData().remove(NO_GRAVITY);
        else mob.getPersistentData().putBoolean(NO_GRAVITY, true);
    }

    @Override
    public void tick() {
        if (HitReactions.crawling(mob) || HitReactions.staggering(mob)) {
            action = Action.NONE;
            return;
        }
        t++;
        mob.fallDistance = 0;
        mob.getNavigation().stop();
        mob.setZza(0);
        if (!action.low()) mob.setDeltaMovement(Vec3.ZERO);
        face(dir.toYRot());
        double p = duration > 0 ? Math.min(1.0, (double) t / duration) : 0;

        switch (action) {
            case CAT_LEAP -> {
                place(from.lerp(to, p).add(0, Math.sin(Math.PI * p) * arc, 0));
                if (t >= duration) {
                    if (planned == Action.CLING) begin(Action.CLING, CLING_TICKS);
                    else action = Action.NONE;
                }
            }
            case CLING -> {
                if (t >= duration) begin(Action.CLIMB_UP, CLIMB_TICKS);
            }
            case CLIMB_UP -> {
                // first push straight up with the arms, then step onto the ledge
                double up = Math.min(1.0, t / 6.0);
                double forward = Math.max(0.0, (t - 5) / 6.0);
                Vec3 at = from.add(0, (ledge.y - from.y) * up, 0);
                place(at.add((ledge.x - from.x) * forward, 0, (ledge.z - from.z) * forward));
                if (t >= duration) {
                    place(ledge);
                    if (canStand(ledge)) action = Action.NONE;
                    else begin(Action.PRONE, 0);
                }
            }
            case VAULT -> {
                double y = from.y + (to.y - from.y) * p + Math.sin(Math.PI * p) * arc;
                place(new Vec3(from.x + (to.x - from.x) * p, y, from.z + (to.z - from.z) * p));
                if (t >= duration) action = Action.NONE;
            }
            case SLIDE -> {
                double speed = 0.42 - 0.016 * t;
                mob.move(MoverType.SELF, new Vec3(dir.getStepX() * speed, -0.1, dir.getStepZ() * speed));
                attack(1.6);
                if (t >= duration || mob.horizontalCollision) {
                    if (canStand(mob.position())) action = Action.NONE;
                    else begin(Action.PRONE, 0);
                }
            }
            case PRONE -> crawl();
            default -> { }
        }
    }

    private void crawl() {
        Vec3 goal = goalPoint();
        if (goal == null) stuck = 0;
        if (t > 10 && canStand(mob.position()) && canStand(mob.position().add(dir.getStepX(), 0, dir.getStepZ()))) {
            action = Action.NONE;
            return;
        }
        if (mob.horizontalCollision) stuck++; else stuck = 0;
        if (stuck > 10 && goal != null) {
            Vec3 d = goal.subtract(mob.position());
            // try the axis pointing at the target first, then the other one
            dir = stuck % 40 < 20 ? Direction.getNearest(d.x, 0, d.z)
                    : (Math.abs(d.x) > Math.abs(d.z) ? Direction.getNearest(0, 0, d.z) : Direction.getNearest(d.x, 0, 0));
            Anim a = Anim.get(mob);
            if (a != null && a.yaw() != dir.toYRot()) {
                Anim.set(mob, Action.PRONE, dir.toYRot(), 0, a.right());
                broadcast();
            }
        }
        mob.move(MoverType.SELF, new Vec3(dir.getStepX() * 0.09, -0.1, dir.getStepZ() * 0.09));
        attack(1.3);
    }

    private void attack(double reach) {
        LivingEntity target = mob.getTarget();
        if (attackCooldown > 0) attackCooldown--;
        else if (target != null && mob.distanceToSqr(target) < reach * reach) {
            mob.doHurtTarget(target);
            attackCooldown = 20;
        }
    }

    private void broadcast() {
        ZombieNet.sendToTracking(mob, ParkourPacket.of(mob));
    }

    private void face(float yaw) {
        mob.setYRot(yaw);
        mob.yBodyRot = yaw;
        mob.yHeadRot = yaw;
    }

    private void place(Vec3 v) { mob.setPos(v.x, v.y, v.z); }

    // ---------------------------------------------------------------- planning

    private double size() { return ZombieScale.of(mob); }

    private boolean free(Vec3 at, double height) {
        double r = 0.29 * size(); // this mod's zombies come in different sizes
        return mob.level().noCollision(mob, new AABB(at.x - r, at.y + 0.01, at.z - r,
                at.x + r, at.y + height * size(), at.z + r));
    }

    private boolean canStand(Vec3 at) { return free(at, 1.95); }

    /** Height of the collision box in this block, or 0 if nothing solid. */
    private double solid(BlockPos pos) {
        BlockState s = mob.level().getBlockState(pos);
        VoxelShape shape = s.getCollisionShape(mob.level(), pos);
        return shape.isEmpty() ? 0 : shape.max(Direction.Axis.Y);
    }

    private boolean floor(Vec3 at) {
        return solid(BlockPos.containing(at.x, at.y - 0.2, at.z)) > 0;
    }

    private static Vec3 center(BlockPos pos, double y) {
        return new Vec3(pos.getX() + 0.5, y, pos.getZ() + 0.5);
    }

    private Action plan(Vec3 goal) {
        Vec3 d = goal.subtract(mob.position());
        double dist = Math.sqrt(d.x * d.x + d.z * d.z);
        if (dist < 1.6 || dist > 64 || d.y < -3) return Action.NONE;
        // the axis that points most at the goal first, then the other (players are rarely in a straight line)
        boolean xFirst = Math.abs(d.x) > Math.abs(d.z);
        Direction main = Direction.getNearest(xFirst ? d.x : 0, 0, xFirst ? 0 : d.z);
        Action a = planDir(main, d, dist);
        double other = xFirst ? d.z : d.x;
        if (a == Action.NONE && Math.abs(other) > 1.0) {
            a = planDir(Direction.getNearest(xFirst ? 0 : d.x, 0, xFirst ? d.z : 0), d, Math.abs(other));
        }
        return a;
    }

    private Action planDir(Direction way, Vec3 d, double dist) {
        dir = way;
        BlockPos feet = BlockPos.containing(mob.getX(), mob.getY() + 0.1, mob.getZ());
        BlockPos front = feet.relative(dir);
        double y0 = mob.getY();
        Vec3 near = center(front, y0);

        // low gap: the zombie does not fit standing, but does lying down
        if (ZombieAIConfig.PARKOUR_PRONE.get() && !canStand(near) && free(near, 0.6)
                && solid(front) == 0 && floor(near)) return Action.PRONE;

        for (int reach = 1; reach <= 2; reach++) {
            BlockPos wall = feet.relative(dir, reach);
            int n = 0;
            while (n < 4 && solid(wall.above(n)) > 0) n++;
            if (n == 0) continue;
            double top = feet.getY() + n - 1 + solid(wall.above(n - 1));
            double h = top - y0;
            if (h > 3.05 || h <= 0.6) return Action.NONE;
            return h > 1.55 ? planClimb(feet, wall, reach, top) : planVault(wall, reach, h);
        }

        if (ZombieAIConfig.PARKOUR_LEAP.get()) {
            Action leap = planLeap(feet, dist);
            if (leap != Action.NONE) return leap;
        }
        if (ZombieAIConfig.PARKOUR_SLIDE.get() && dist > 4.5 && dist < 14 && Math.abs(d.y) < 1) {
            boolean clear = true;
            boolean tunnel = false;
            for (int i = 1; i <= 4; i++) {
                Vec3 at = center(feet.relative(dir, i), y0);
                clear &= floor(at) && free(at, 0.6);
                if (i >= 2) tunnel |= !canStand(at);
            }
            if (clear && (tunnel || mob.getRandom().nextDouble() < ZombieAIConfig.PARKOUR_SLIDE_CHANCE.get())) {
                return Action.SLIDE;
            }
        }
        return Action.NONE;
    }

    private Action planClimb(BlockPos feet, BlockPos wall, int reach, double top) {
        if (!ZombieAIConfig.PARKOUR_CLIMB.get()) return Action.NONE;
        double y0 = mob.getY();
        ledge = center(wall, top);
        if (!free(ledge, 0.6)) return Action.NONE;
        // stand just off the wall face with the hands on the edge
        double off = 0.5 + 0.31 * size();
        Vec3 hang = new Vec3(wall.getX() + 0.5 - dir.getStepX() * off,
                Math.max(y0 + 0.05, top - 1.95 * size()), // hands on the edge, whatever its height
                wall.getZ() + 0.5 - dir.getStepZ() * off);
        // room to rise next to the wall
        if (!free(hang, (top + 0.6 - hang.y) / size())) return Action.NONE;
        if (reach == 2 && !canStand(center(feet.relative(dir), y0))) return Action.NONE;
        to = hang;
        arc = reach == 2 ? 0.35 : 0.1;
        duration = reach == 2 ? 10 : 7;
        return Action.CLING;
    }

    private Action planVault(BlockPos wall, int reach, double h) {
        if (!ZombieAIConfig.PARKOUR_VAULT.get() || reach != 1) return Action.NONE;
        double y0 = mob.getY();
        BlockPos beyond = wall.relative(dir);
        Vec3 land = center(beyond, y0);
        if (!canStand(land) || !free(center(wall, y0 + h), 1.0)) return Action.NONE;
        if (!floor(land)) {
            land = land.add(0, -1, 0);
            if (!canStand(land) || !floor(land)) return Action.NONE;
        }
        to = land;
        arc = h + 0.15;
        return Action.VAULT;
    }

    private Action planLeap(BlockPos feet, double dist) {
        double y0 = mob.getY();
        BlockPos first = feet.relative(dir);
        // only a real gap, not a step down
        for (int depth = 1; depth <= 3; depth++) {
            if (solid(first.below(depth)) > 0) return Action.NONE;
        }
        for (int n = 2; n <= 4 && n <= dist + 1; n++) {
            for (int dy = 0; dy >= -1; dy--) {
                Vec3 land = center(feet.relative(dir, n), y0 + dy);
                if (!floor(land) || !canStand(land)) continue;
                for (int i = 1; i < n; i++) {
                    Vec3 mid = center(feet.relative(dir, i), y0 + Math.sin(Math.PI * i / n));
                    if (!canStand(mid)) return Action.NONE;
                }
                to = land;
                arc = 1.0;
                duration = 6 + n * 2;
                return Action.CAT_LEAP;
            }
        }
        return Action.NONE;
    }
}
