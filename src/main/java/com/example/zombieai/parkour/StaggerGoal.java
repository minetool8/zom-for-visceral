package com.example.zombieai.parkour;

import java.util.EnumSet;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;

/** Holds the zombie's own walking still while it reels, so the knockback is not cancelled out. */
public final class StaggerGoal extends Goal {
    private final Mob mob;

    public StaggerGoal(Mob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
    }

    @Override public boolean canUse() { return HitReactions.staggering(mob); }
    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override
    public void tick() {
        mob.getNavigation().stop();
        mob.getMoveControl().setWantedPosition(mob.getX(), mob.getY(), mob.getZ(), 0.0D);
        mob.setZza(0.0F);
        mob.setSpeed(0.0F);
    }
}
