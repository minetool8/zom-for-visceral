package com.example.zombieai.ai;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Where a hit lands: it decides head-only health ({@link HeadHealth}), only a hit on the head counts against the zombie.
 *
 * The hit point is the projectile's entry point into the hitbox (bullets, arrows) or where the attacker's line of
 * sight meets it (melee, hitscan guns); the height inside the hitbox gives the zone.
 */
public final class HitReaction {
    private HitReaction() {}

    /** Where a hit landed, relative to the zombie. */
    /** @param conf how reliably the horizontal direction (dF, dR) is known: 0 = not at all, 1 = a real flight / attack direction */
    public record Hit(double h, double dF, double dR, double lateral, int zone, double conf) {
        public Hit(double h, double dF, double dR, double lateral) { this(h, dF, dR, lateral, -1, 1.0); }

        /** True when the hit was on the head: the top of the hitbox. */
        public boolean head(Mob mob) {
            return zone >= 0 ? zone == 1 : h >= HeadHealth.headStart(mob);
        }
    }

    /**
     * Works out where a located hit (projectile, melee, hitscan) landed.
     * @return null when the damage has no place on the body (fire, explosion, drowning, fall, magic...)
     */
    public static Hit locate(Mob mob, DamageSource src) {
        if (!(mob.level() instanceof ServerLevel)) return null;
        if (src.is(DamageTypeTags.IS_EXPLOSION) || src.is(DamageTypeTags.IS_FIRE) || src.is(DamageTypeTags.IS_DROWNING)
                || src.is(DamageTypeTags.IS_FALL) || src.is(DamageTypeTags.IS_FREEZING) || src.is(DamageTypeTags.WITCH_RESISTANT_TO)) {
            return null;
        }
        Entity direct = src.getDirectEntity();
        Entity owner = src.getEntity();
        boolean projectile = direct instanceof Projectile;
        boolean melee = owner instanceof LivingEntity && (direct == owner || direct == null);
        if (!projectile && !melee) return null;   // thorns, magic clouds, TNT...: no place on the body

        AABB box = mob.getBoundingBox();
        int zone = -1;
        Vec3 hit;
        Vec3 dir;
        double conf = 1.0;   // how reliable the horizontal direction is
        if (projectile) {
            Projectile proj = (Projectile) direct;
            Vec3 v = proj.getDeltaMovement();
            Vec3 p = proj.position();
            Vec3 eye = owner != null ? owner.getEyePosition() : null;
            Vec3 mid = new Vec3(mob.getX(), mob.getY() + mob.getBbHeight() * 0.5, mob.getZ());
            if (v.lengthSqr() > 1.0E-6) {
                dir = v.normalize();
            } else if (eye != null) {
                dir = mid.subtract(eye).normalize();
            } else {
                dir = mob.getLookAngle();
                conf = 0.0;   // a made-up direction: nobody knows where it came from
            }
            // Fast bullets (TACZ) report a position that can be many blocks before the target when the hit is handled,
            // so the whole line of flight is traced, not just a block or two around the reported position.
            AABB big = box.inflate(0.1);
            Vec3 found = big.clip(p.subtract(dir.scale(8.0)), p.add(dir.scale(96.0))).orElse(null);
            if (found == null && eye != null) {
                found = big.clip(eye, eye.add(owner.getLookAngle().scale(96.0))).orElse(null);
            }
            hit = found != null ? found : mid;   // never the stale bullet position: that gave heights above the zombie
        } else {
            LivingEntity attacker = (LivingEntity) owner;
            Vec3 eye = attacker.getEyePosition();
            Vec3 look = attacker.getLookAngle();
            hit = box.inflate(0.05).clip(eye, eye.add(look.scale(8.0))).orElse(null);
            Vec3 flat = mob.position().subtract(attacker.position());
            dir = new Vec3(flat.x, 0.0, flat.z);
            if (dir.lengthSqr() < 1.0E-6) { dir = new Vec3(look.x, 0.0, look.z); conf = 0.0; }
            if (hit == null) {
                // The ray missed (area attack, sweep) or the attacker's eye is inside the box.
                hit = box.contains(eye) ? eye : new Vec3(mob.getX(), mob.getY() + mob.getBbHeight() * 0.6, mob.getZ());
            }
        }

        double h = (hit.y - mob.getY()) / Math.max(0.1, mob.getBbHeight());
        double fx = dir.x;
        double fz = dir.z;
        double len = Math.sqrt(fx * fx + fz * fz);
        double dl = dir.length();
        if (dl > 1.0E-6) conf = Math.min(conf, len / dl);   // a near-vertical shot has no reliable horizontal direction
        if (len < 1.0E-6) {
            conf = 0.0;
            fx = 0.0;
            fz = 0.0;
        } else {
            fx /= len;
            fz /= len;
        }
        double rad = Math.toRadians(mob.yBodyRot);
        double forwardX = -Math.sin(rad), forwardZ = Math.cos(rad);   // the way the zombie faces
        double rightX = -Math.cos(rad), rightZ = -Math.sin(rad);      // its right hand
        double dF = fx * forwardX + fz * forwardZ;                    // < 0: the hit travels toward its back (shot from the front)
        double dR = fx * rightX + fz * rightZ;
        double lateral = (hit.x - mob.getX()) * rightX + (hit.z - mob.getZ()) * rightZ;   // > 0: right side was hit
        // prone / sliding: the body lies flat, so the head is the FRONT of the low hitbox, not its top
        com.example.zombieai.parkour.Anim anim = com.example.zombieai.parkour.Anim.get(mob);
        if (anim != null && anim.action().low()) {
            double front = (hit.x - mob.getX()) * forwardX + (hit.z - mob.getZ()) * forwardZ;
            zone = front > 0.05 ? 1 : 0;
        }
        return new Hit(h, dF, dR, lateral, zone, conf);
    }
}
