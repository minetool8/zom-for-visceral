package com.example.zombieai.parkour;

import com.example.zombieai.ZombieAIMod;
import com.example.zombieai.ai.HeadHealth;
import com.example.zombieai.ai.HitReaction;
import com.example.zombieai.ai.PerceptionGoal;
import com.example.zombieai.ai.ZombieScale;
import com.example.zombieai.config.ZombieAIConfig;
import com.example.zombieai.net.ParkourPacket;
import com.example.zombieai.net.ZombieNet;
import java.util.UUID;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Body hits shove the zombie, leg hits drop it to a crawl. Damage stays head-only (HeadHealth). */
@Mod.EventBusSubscriber(modid = ZombieAIMod.MODID)
public final class HitReactions {
    private static final String LEG_HITS = "zombieai_leg_hits";
    private static final String BROKEN = "zombieai_legs_broken";
    private static final String LAST_SHOVE = "zombieai_last_shove";
    private static final UUID CRAWL_SPEED = UUID.fromString("5d0b6f3a-7a53-4f1e-9a41-3c1f0a6b7e05");
    private static final int STAGGER_TICKS = 12;

    private HitReactions() {}

    public static boolean crawling(Mob mob) {
        return mob.getPersistentData().getBoolean(BROKEN);
    }

    public static boolean staggering(Mob mob) {
        Anim a = Anim.get(mob);
        return a != null && a.action() == Action.STAGGER;
    }

    /** Called for every located hit, with the damage it carried before the head-only filter. */
    public static void onHit(Mob mob, HitReaction.Hit hit, float damage) {
        if (hit == null || damage <= 0.0F || !mob.isAlive() || hit.head(mob)) return;
        boolean low = crawling(mob);
        if (!low && ZombieAIConfig.LEG_CRAWL_ENABLED.get() && hit.h() < ZombieAIConfig.LEG_ZONE_FRACTION.get()) {
            Anim a = Anim.get(mob);
            // while sliding or prone the hitbox is flat, so height says nothing about legs
            if (a == null || !a.action().low()) {
                int hits = mob.getPersistentData().getInt(LEG_HITS) + 1;
                mob.getPersistentData().putInt(LEG_HITS, hits);
                if (hits >= ZombieAIConfig.LEG_HITS_TO_CRAWL.get()) {
                    cripple(mob);
                    shove(mob, hit, 0.6);
                    return;
                }
            }
        }
        if (shove(mob, hit, 1.0) && !low) stagger(mob, hit);
    }

    /** Push along the direction the hit was travelling. */
    private static boolean shove(Mob mob, HitReaction.Hit hit, double scale) {
        PerceptionGoal g = PerceptionGoal.of(mob);
        if (g != null && g.isScreaming()) return false;           // the scream keeps its position lock
        double strength = ZombieAIConfig.BODY_KNOCKBACK.get() * scale;
        if (strength <= 0.0) return false;
        long now = mob.level().getGameTime();
        if (now - mob.getPersistentData().getLong(LAST_SHOVE) < 6) return false;   // automatic fire must not launch it
        mob.getPersistentData().putLong(LAST_SHOVE, now);

        double rad = Math.toRadians(mob.yBodyRot);
        double x = hit.dF() * -Math.sin(rad) + hit.dR() * -Math.cos(rad);
        double z = hit.dF() * Math.cos(rad) + hit.dR() * -Math.sin(rad);
        double len = Math.sqrt(x * x + z * z);
        if (len < 1.0E-4) return false;
        Vec3 v = mob.getDeltaMovement();
        mob.setDeltaMovement(x / len * strength, mob.onGround() ? 0.08 : v.y, z / len * strength);
        mob.hasImpulse = true;
        mob.hurtMarked = true;
        return true;
    }

    private static void stagger(Mob mob, HitReaction.Hit hit) {
        // the yaw field carries the lean direction, relative to where the zombie faces
        float lean = (float) Math.toDegrees(Math.atan2(hit.dR(), hit.dF()));
        mob.getNavigation().stop();
        Anim.set(mob, Action.STAGGER, lean, STAGGER_TICKS, hit.lateral() > 0);
        send(mob);
    }

    private static void cripple(Mob mob) {
        mob.getPersistentData().putBoolean(BROKEN, true);
        PerceptionGoal g = PerceptionGoal.of(mob);
        if (g != null && g.isScreaming()) g.cancelScream();
        mob.setNoGravity(false);
        applyCrawl(mob);
        send(mob);
    }

    private static void applyCrawl(Mob mob) {
        Anim.set(mob, Action.CRAWL, 0, 0, false);
        AttributeInstance speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && speed.getModifier(CRAWL_SPEED) == null) {
            speed.addTransientModifier(new AttributeModifier(CRAWL_SPEED, "zombieai crawl",
                    ZombieAIConfig.CRAWL_SPEED_FACTOR.get() - 1.0, AttributeModifier.Operation.MULTIPLY_TOTAL));
        }
    }

    private static void send(Mob mob) {
        ZombieNet.sendToTracking(mob, ParkourPacket.of(mob));
    }

    /** A crippled zombie stays crippled after a reload. */
    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof Mob mob
                && ZombieScale.applies(mob) && crawling(mob)) {
            applyCrawl(mob);
        }
    }

    @SubscribeEvent
    public static void onTick(LivingEvent.LivingTickEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || mob.level().isClientSide() || !ZombieScale.applies(mob)) return;
        Anim a = Anim.get(mob);
        if (a != null && a.action() == Action.STAGGER && mob.tickCount - a.startTick() >= a.duration()) {
            Anim.set(mob, Action.NONE, 0, 0, false);
            send(mob);
        } else if (crawling(mob) && (a == null || a.action() != Action.CRAWL)) {
            applyCrawl(mob);
            send(mob);
        }
    }

    @SubscribeEvent
    public static void onJump(LivingEvent.LivingJumpEvent event) {
        if (event.getEntity() instanceof Mob mob && ZombieScale.applies(mob) && crawling(mob)) {
            Vec3 v = mob.getDeltaMovement();
            mob.setDeltaMovement(v.x, 0.0, v.z);   // no legs to jump with
        }
    }
}
