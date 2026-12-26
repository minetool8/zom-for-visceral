package com.example.zombieai.ai;

import net.minecraft.util.Mth;

/**
 * The body shape the scream animation is described in (pure math, no client classes).
 * Side view of the body in the "L frame" (origin = where the zombie stands, y up, z BACK, the zombie looks to -z).
 * A part's angle a is how far its top leans backwards (0 upright); an arm's angle is how far it swings forward (0 hanging).
 */
public final class PoseRig {
    private PoseRig() {}

    public static final float LEG = 0.75F, TORSO = 0.75F, SHOULDER = 0.625F;

    /** Pose, meters / degrees, L frame. Index 0 = right side, 1 = left side. */
    public static final class Out {
        public float hipY, hipZ, torso, head, headYaw, headRoll, neckY, neckZ;
        public final float[] armRoll = new float[2];
        public final float[] leg = new float[2], arm = new float[2], armSplay = new float[2], legSplay = new float[2];
        public final float[] shoulderY = new float[2], shoulderZ = new float[2];
    }

    public static float sm(float u) { u = Math.max(0.0F, Math.min(1.0F, u)); return u * u * (3.0F - 2.0F * u); }
    public static float c01(float u) { return Mth.clamp(u, 0.0F, 1.0F); }
    public static float rad(float d) { return d * Mth.DEG_TO_RAD; }
    public static float acosDeg(float v) { return (float) Math.toDegrees(Math.acos(Mth.clamp(v, -1.0F, 1.0F))); }

    /** Key frames time,value,time,value,... eased between (so the movement never snaps). */
    public static float k(float t, float... kv) {
        if (t <= kv[0]) return kv[1];
        for (int i = 0; i + 3 < kv.length; i += 2) {
            if (t < kv[i + 2]) return Mth.lerp(sm((t - kv[i]) / (kv[i + 2] - kv[i])), kv[i + 1], kv[i + 3]);
        }
        return kv[kv.length - 1];
    }

    /** Neck and shoulders follow from the hips and the torso angle. */
    public static void chain(Out o) {
        float tr = rad(o.torso);
        o.neckY = o.hipY + TORSO * Mth.cos(tr);
        o.neckZ = o.hipZ + TORSO * Mth.sin(tr);
        for (int i = 0; i < 2; i++) {
            o.shoulderY[i] = o.hipY + SHOULDER * Mth.cos(tr);
            o.shoulderZ[i] = o.hipZ + SHOULDER * Mth.sin(tr);
        }
    }
}
