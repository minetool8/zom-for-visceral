package com.example.zombieai.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.example.zombieai.parkour.Action;
import com.example.zombieai.parkour.Anim;
import net.minecraft.client.model.AnimationUtils;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;

/** ParCool 3.4.3.3 animators (alRex_U, LGPL-3.0), ported from the player model.
 * Works on one joint at a time so it can be drawn through PartPoseRender (no mixins needed). */
final class ParkourPoses {
    /** Order matches PartPoseRender: right leg, left leg, body, right arm, left arm, head, hat. */
    private static final class Rig {
        final ModelPart rightLeg = scratch(), leftLeg = scratch(), body = scratch(),
                rightArm = scratch(), leftArm = scratch(), head = scratch();
        final ModelPart[] all = { rightLeg, leftLeg, body, rightArm, leftArm, head };
    }

    private static Rig rig;

    private static ModelPart scratch() {
        return new ModelPart(java.util.List.of(), java.util.Map.of());
    }

    /** base = x, y, z, xRot, yRot, zRot of the vanilla pose; the result is written into out. */
    static void apply(LivingEntity e, Anim a, float partial, int index, float[] base, ModelPart out) {
        if (rig == null) rig = new Rig();
        int joint = Math.min(index, 5); // the hat follows the head
        for (ModelPart p : rig.all) {
            p.x = base[0]; p.y = base[1]; p.z = base[2];
            p.xRot = base[3]; p.yRot = base[4]; p.zRot = base[5];
        }
        Rig m = rig;
        float tick = a.ticks(e, partial);
        float age = e.tickCount + partial;
        float headPitch = e.getViewXRot(partial);
        switch (a.action()) {
            case PRONE -> prone(m, e.walkAnimation.position(partial), 0, headPitch);
            case SLIDE -> slide(m, tick, age, 0);
            case CAT_LEAP -> catLeap(m, tick, a.duration(), age);
            case CLING -> cling(m, age);
            case CLIMB_UP -> climbUp(m, tick, age);
            case VAULT -> vault(m, tick, a.right());
            case CRAWL -> prone(m, e.walkAnimation.position(partial), 0, headPitch);
            case STAGGER -> stagger(m, reel(tick, a.duration()));
            default -> { }
        }
        float blend = Math.min(1F, (tick + 1F) / (a.action() == Action.CRAWL ? 10F : 3F));
        ModelPart p = m.all[joint];
        out.x = p.x; out.y = p.y; out.z = p.z;
        out.xRot = lerp(base[3], p.xRot, blend);
        out.yRot = lerp(base[4], p.yRot, blend);
        out.zRot = lerp(base[5], p.zRot, blend);
    }

    // ------------------------------------------------------------ limb poses

    /** 0 -> 1 fast, then eases back to 0 as the zombie finds its balance. */
    private static float reel(float tick, int duration) {
        float p = Math.min(1F, tick / Math.max(1, duration));
        return p < 0.25F ? sinInOut(p / 0.25F) : 1F - sinInOut((p - 0.25F) / 0.75F);
    }

    private static void stagger(Rig m, float w) {
        m.head.xRot -= 0.45F * w;
        m.rightArm.xRot -= 0.5F * w;
        m.leftArm.xRot -= 0.3F * w;
        m.rightArm.zRot += 0.7F * w;
        m.leftArm.zRot -= 0.7F * w;
        m.rightLeg.xRot += 0.35F * w;
        m.leftLeg.xRot -= 0.25F * w;
    }

    private static void prone(Rig m, float limbSwing, float headYaw, float headPitch) {
        float s = (float) Math.sin(limbSwing / 10F * Math.PI);
        float c = (float) Math.cos(limbSwing / 10F * Math.PI);
        float r = c, l = -c;
        if (r < 0) r /= 5F;
        if (l < 0) l /= 5F;
        move(m.leftLeg, 0, -0.1F + 0.8F * s, -0.6F + 0.6F * s);
        move(m.rightLeg, 0, -0.1F - 0.8F * s, -0.6F - 0.6F * s);
        rot(m.leftArm, rad(-15 + 45 * r), 0, rad(-130 - 30 * s));
        rot(m.rightArm, rad(-15 + 45 * l), 0, rad(130 - 30 * s));
        rot(m.leftLeg, rad(-11 + 7 * s), 0, rad(-5 + 5 * s));
        rot(m.rightLeg, rad(-11 - 7 * s), 0, rad(5 + 5 * s));
        rot(m.head, rad(headPitch - 55), rad(headYaw), 0); // body is flat: lift the face
    }

    private static void slide(Rig m, float tick, float age, float headYaw) {
        float e = sinInOut(Math.min(1F, tick / 5F));
        move(m.leftLeg, 0, -1.2F * e, -2F * e);
        move(m.rightArm, 0, 1.2F * e, 1.2F * e);
        move(m.head, 0, 0, -e);
        rot(m.head, rad(50 * e), rad(50 * e + headYaw), rad(-10 * e));
        blendRot(m.rightArm, rad(50), rad(-40), 0, e);
        blendRot(m.leftArm, rad(20), 0, rad(-100), e);
        blendRot(m.rightLeg, rad(-30), rad(40), 0, e);
        blendRot(m.leftLeg, rad(40), rad(-30), rad(15), e);
        AnimationUtils.bobArms(m.rightLeg, m.leftLeg, age);
        AnimationUtils.bobArms(m.rightArm, m.leftArm, age);
    }

    private static void catLeap(Rig m, float tick, int duration, float age) {
        float phase = Math.min(1F, tick / Math.max(1, duration));
        float moving = phase > 0.2F ? 1F - cubicInOut((phase - 0.2F) * 1.25F)
                : 1F - 25F * (phase - 0.2F) * (phase - 0.2F);
        float weight = 1F - phase * phase * phase * phase;
        float ay = 1.2F * moving * weight, az = 0.8F * moving * weight;
        move(m.leftArm, 0, -ay, -az);
        move(m.rightArm, 0, -ay, -az);
        float legZ;
        if (phase < 0.1F) legZ = out(phase, 0, 0.1F, 0, -1.2F);
        else if (phase < 0.25F) legZ = io(phase, 0.1F, 0.25F, -1.2F, 0.6F);
        else legZ = io(phase, 0.25F, 1F, 0.6F, 0);
        move(m.leftLeg, 0, 0, -legZ);
        move(m.rightLeg, 0, 0, legZ);

        float armX = -rad(lerp(-25, 170, moving)), armZ = rad(lerp(24, -4, moving));
        blendRot(m.leftArm, armX, 0, -armZ, weight);
        blendRot(m.rightArm, armX, 0, armZ, weight);
        AnimationUtils.bobArms(m.rightArm, m.leftArm, age);

        float left, right;
        if (phase < 0.1F) { left = out(phase, 0, 0.1F, -5, 65); right = out(phase, 0, 0.1F, 10, -40); }
        else if (phase < 0.25F) { left = io(phase, 0.1F, 0.25F, 65, -40); right = io(phase, 0.1F, 0.25F, -40, 65); }
        else if (phase < 0.65F) { left = io(phase, 0.25F, 0.65F, -40, 20); right = io(phase, 0.25F, 0.65F, 65, -15); }
        else { left = io(phase, 0.65F, 1F, 20, 0); right = io(phase, 0.65F, 1F, -15, 0); }
        blendRot(m.leftLeg, rad(-15 + left), 0, 0, weight);
        blendRot(m.rightLeg, rad(-15 + right), 0, 0, weight);
    }

    private static void cling(Rig m, float age) {
        float spread = rad(10);
        rot(m.leftArm, rad(-155), 0, spread);
        rot(m.rightArm, rad(-155), 0, -spread);
        AnimationUtils.bobArms(m.rightArm, m.leftArm, age);
        rot(m.rightLeg, 0, 0, 0);
        rot(m.leftLeg, 0, 0, 0);
        AnimationUtils.bobArms(m.rightLeg, m.leftLeg, age);
    }

    private static void climbUp(Rig m, float tick, float age) {
        float p = tick / 10F;
        float arm = p <= 0.3F ? lerp(0, -170, 11.1F * (p - 0.3F) * (p - 0.3F)) : 0;
        float body = climbBody(p);
        rot(m.rightArm, rad(arm), 0, 0);
        rot(m.leftArm, rad(arm), 0, 0);
        m.leftLeg.xRot += rad(body * -50);
        m.rightLeg.xRot += rad(body * -50);
        AnimationUtils.bobArms(m.rightArm, m.leftArm, age);
    }

    private static float climbBody(float p) {
        return p <= 0.3F ? 1F - 11.1F * (p - 0.3F) * (p - 0.3F) : 1F - sinInOut(Math.min(1F, (p - 0.3F) * 1.45F));
    }

    private static void vault(Rig m, float tick, boolean right) {
        float p = Math.min(1F, tick / 11F);
        float hold = p < 0.25F ? io(p, 0, 0.25F, 0, 1) : p < 0.75F ? 1F : io(p, 0.75F, 1F, 1, 0);
        float swing = p < 0.65F ? out(p, 0, 0.65F, 1, -1) : io(p, 0.65F, 1F, -1, 0);
        float side = p < 0.4F ? out(p, 0, 0.4F, 0, 1) : p < 0.65F ? io(p, 0.4F, 0.65F, 1, -0.3F)
                : io(p, 0.65F, 1F, -0.3F, 0);
        float f = vaultFactor(p);
        float sweep = rad(lerp(-45, 45, p));
        if (right) {
            rot(m.leftArm, sweep, 0, -rad(f * 70));
            blendRot(m.rightArm, rad(20 + swing * 50), 0, rad(side * 40), hold);
            m.rightLeg.zRot += rad(f * 30);
            m.leftLeg.zRot += rad(f * 20);
            m.head.zRot = rad(f * -15);
        } else {
            rot(m.rightArm, sweep, 0, rad(f * 70));
            blendRot(m.leftArm, rad(20 + swing * 50), 0, rad(side * -40), hold);
            m.rightLeg.zRot += rad(f * -20);
            m.leftLeg.zRot += rad(f * -30);
            m.head.zRot = rad(f * 35);
        }
    }

    private static float vaultFactor(float p) {
        return sinInOut(p < 0.5F ? p * 2F : 2F - p * 2F);
    }

    // ------------------------------------------------------- whole-body turns

    /** Expects the body yaw to be applied already. */
    static void body(LivingEntity e, PoseStack s, float partial) {
        Anim a = Anim.get(e);
        if (a == null) return;
        float tick = a.ticks(e, partial);
        double half = 0.975; // unscaled model units: the zombie's own size scale is already on the stack
        if (a.action() == Action.STAGGER) {
            double dir = Math.toRadians(a.yaw());
            float px = (float) Math.sin(dir), pz = (float) -Math.cos(dir);   // local: forward is -z, right is +x
            s.mulPose(Axis.of(new org.joml.Vector3f(pz, 0, -px)).rotationDegrees(16F * reel(tick, a.duration())));
        } else if (a.action() == Action.PRONE || a.action() == Action.CRAWL) {
            float k = a.action() == Action.CRAWL ? sinInOut(Math.min(1F, (tick + 1F) / 10F))
                    : Math.min(1F, (tick + 1F) / 4F);
            s.mulPose(Axis.XP.rotationDegrees(-90F * k));
            s.translate(0, -1.0 * k, 0.3 * k);
        } else if (a.action() == Action.SLIDE) {
            float k = sinInOut(Math.min(1F, tick / 5F));
            s.mulPose(Axis.XN.rotationDegrees(-55F * k));
            s.translate(0.35 * k, 0, 0);
            s.mulPose(Axis.YN.rotationDegrees(-55F * k));
            s.translate(0, -0.7 * k, -0.3 * k);
        } else if (a.action() == Action.CLIMB_UP) {
            s.translate(0, half, 0);
            s.mulPose(Axis.XN.rotationDegrees(climbBody(tick / 10F) * 50F));
            s.translate(0, -half, 0);
        } else if (a.action() == Action.VAULT) {
            float p = Math.min(1F, tick / 11F);
            float lift = p < 0.5F ? out(p, 0, 0.5F, 0, 1) : lerp(1, 0, ((p - 0.5F) * 2F) * ((p - 0.5F) * 2F));
            s.translate(0, half - lift * 0.39F, 0);
            s.mulPose(Axis.ZN.rotationDegrees(vaultFactor(p) * 60F * (a.right() ? -1 : 1)));
            s.mulPose(Axis.XN.rotationDegrees(30F * ((float) Math.sin(p * 2 * Math.PI) + 0.5F)));
            s.translate(0, -half, 0);
        }
    }

    // ---------------------------------------------------------------- maths

    private static void rot(ModelPart p, float x, float y, float z) {
        p.xRot = x;
        p.yRot = y;
        p.zRot = z;
    }

    private static void blendRot(ModelPart p, float x, float y, float z, float f) {
        rot(p, lerp(p.xRot, x, f), lerp(p.yRot, y, f), lerp(p.zRot, z, f));
    }

    private static void move(ModelPart p, float x, float y, float z) {
        p.x += x;
        p.y += y;
        p.z += z;
    }

    private static float rad(float deg) { return (float) Math.toRadians(deg); }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    private static float sinInOut(float x) { // ParCool SinInOutBySquare
        return x < 0.5F ? 2 * x * x : 1 - 2 * (x - 1) * (x - 1);
    }

    private static float cubicInOut(float x) {
        return x < 0.5F ? 4 * x * x * x : 1 - 4 * (1 - x) * (1 - x) * (1 - x);
    }

    private static float io(float p, float t0, float t1, float a, float b) {
        return lerp(a, b, sinInOut((p - t0) / (t1 - t0)));
    }

    private static float out(float p, float t0, float t1, float a, float b) {
        float x = 1 - (p - t0) / (t1 - t0);
        return lerp(a, b, 1 - x * x);
    }
}
